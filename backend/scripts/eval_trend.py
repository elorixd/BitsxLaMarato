"""Avaluació de l'alerta de canvi de tendència (app/trend.py) amb les dades sintètiques.

Ús (des de backend/):  python -m scripts.eval_trend [--step 1] [--workers 8] [--cache fitxer.pkl]

Per a cada pacient lliscem el dia "avui" al llarg dels 2 anys i calculem la finestra de
WINDOW dies (model personal entrenat NOMÉS amb els dies anteriors a la finestra, com a l'API).
Les sèries (y, p) no depenen de k/h, així que es calculen un cop (en paral·lel) i després es
proven totes les combinacions de paràmetres de GRID. Amb --step 1 tarda ~1,5 min amb 8 processos.
Resultats i paràmetres triats: docstring de app/trend.py.

Dues veritats de terreny:
 1. Brots sintètics (dies amb new_symptom_over_24h = 1, que el detector NO fa servir):
    detecció = alerta "consultar" en els DETECT_DAYS dies des de l'inici del brot.
    N'hi ha pocs (~18 en 60 pacients x 2 anys): xifra orientativa.
 2. Progressions injectades (estudi d'injecció, PROG_PER_PATIENT per pacient, llavor fixa):
    a partir d'un dia s, cada dia que no era dolent passa a ser-ho amb probabilitat
    q(d) = PROG_MAX * min(1, (d - s + 1) / PROG_RAMP): un empitjorament gradual que temps, son,
    estrès i activitat NO expliquen. Com que el detector substitueix la fatiga d'avui pel valor
    habitual, p no depèn dels dies injectats i n'hi ha prou amb canviar y. Detecció = alerta en
    els PROG_DETECT_DAYS dies des de s (< WINDOW: el model personal no veu mai dies injectats).
    Les injeccions eviten els brots reals i no compten si ja hi havia alerta el dia abans de s.
Mesures:
  - detecció i retard (mediana, en dies) des de l'inici
  - falses alarmes: episodis d'alerta (sense injeccions) que comencen fora de
    [inici brot, final brot + finestra], per pacient-any de temps sense brot. Una alerta que
    torna a aparèixer abans de WINDOW dies compta com el mateix episodi (és la mateixa
    conversa a la consulta). També el % de dies sense brot amb alerta.
  - % de dies en nivell "observar" (sense injeccions)
Nota: el model poblacional s'entrena amb totes les dades (petita fuita, irrellevant
per al model personal, que és el que compta per als residus).
"""
from __future__ import annotations

import argparse
import os
import pickle
import time
from concurrent.futures import ProcessPoolExecutor
from datetime import timedelta
from pathlib import Path

import numpy as np
import pandas as pd

from app import db
from app.features import build_training_table
from app.main import weather_for
from app.model import PopulationModel
from app.trend import DEFAULT_H, DEFAULT_H_WATCH, DEFAULT_K, DEFAULT_MIN_BAD, MIN_HISTORY, decide, expected_series

WINDOW = 21
DETECT_DAYS = 14        # brots: alerta en <= 14 dies des de l'inici
PROG_DETECT_DAYS = 20   # progressions injectades (< WINDOW)
PROG_MAX = 0.5          # probabilitat extra de dia dolent al final de la rampa
PROG_RAMP = 14          # dies de rampa fins a PROG_MAX
PROG_PER_PATIENT = 4
SEED = 7
GRID = [  # (k, h, h_watch, min_bad)
    (0.20, 2.0, 1.0, 4),
    (0.20, 2.5, 1.25, 4),
    (0.20, 3.0, 1.5, 4),
    (0.20, 3.5, 1.75, 4),
    (0.25, 2.5, 1.25, 4),
    (0.25, 3.0, 1.5, 4),
    (0.30, 2.0, 1.0, 4),
    (0.30, 2.5, 1.25, 4),
    (0.30, 3.0, 1.5, 4),
    (0.30, 3.0, 1.5, 6),
    (0.40, 2.0, 1.0, 5),
]


def relapse_episodes(logs: pd.DataFrame, gap: int = 3) -> list[tuple]:
    """Episodis (inici, final) a partir dels dies marcats; ajuntem forats curts (dies sense registre)."""
    days = sorted(pd.to_datetime(logs.loc[logs["new_symptom_over_24h"] == 1, "date"]).dt.date)
    eps = []
    for d in days:
        if eps and (d - eps[-1][1]).days <= gap:
            eps[-1][1] = d
        else:
            eps.append([d, d])
    return [tuple(e) for e in eps]


def _patient_cases(args):
    """Sèries (avui, dates, y, p) d'un pacient per a cada dia avaluat (corre en un procés a part)."""
    pid, g, pop, step = args
    g = g.reset_index(drop=True)
    days = pd.date_range(min(g["target_date"]), max(g["target_date"]), freq=f"{step}D").date
    evals = []
    for today in days:
        res = expected_series(g, pop, WINDOW, today, MIN_HISTORY)
        if res is not None:
            evals.append((today, res[0], res[1], res[2]))
    return pid, evals


def compute_cases(step: int, workers: int):
    logs = db.query_df("SELECT * FROM daily_logs")
    weather = weather_for(logs)
    table = build_training_table(logs, weather)
    pop = PopulationModel.train(table)
    t0 = time.time()
    jobs = [(pid, g, pop, step) for pid, g in table.groupby("patient_id")]
    with ProcessPoolExecutor(max_workers=workers) as ex:
        results = dict(ex.map(_patient_cases, jobs))
    cases, n_calls = [], 0
    for pid, _, _, _ in jobs:
        pl = logs[logs["patient_id"] == pid].assign(d=lambda x: pd.to_datetime(x["date"]).dt.date)
        eps = relapse_episodes(pl)
        # brot "visible": amb >= 3 dies de fatiga alta registrats (si no, la fatiga sola no el pot veure)
        visible = [int(((pl["d"] >= s) & (pl["d"] <= e) & (pl["fatigue"] >= 7)).sum()) >= 3 for s, e in eps]
        cases.append((pid, list(zip(eps, visible)), results[pid]))
        n_calls += len(results[pid])
    dt = time.time() - t0
    print(f"{n_calls} finestres avaluades en {dt:.1f} s amb {workers} processos")
    return cases


def make_injections(cases, step: int) -> list[tuple]:
    """(índex del cas, s, {data: u}) amb u ~ U(0,1) fix per dia: totes les configuracions veuen el mateix."""
    rng = np.random.default_rng(SEED)
    out = []
    for ci, (pid, eps, evals) in enumerate(cases):
        if not evals:
            continue
        blocked = [(s - timedelta(days=WINDOW), e + timedelta(days=WINDOW)) for (s, e), _ in eps]
        first = evals[0][0]
        cands = [today for today, *_ in evals
                 if today > first + timedelta(days=step)
                 and not any(a <= today <= b or a <= today + timedelta(days=PROG_DETECT_DAYS) <= b
                             for a, b in blocked)]
        if not cands:
            continue
        for s in rng.choice(np.array(cands, dtype=object), size=min(PROG_PER_PATIENT, len(cands)), replace=False):
            u = {s + timedelta(days=i): float(rng.random()) for i in range(PROG_DETECT_DAYS + 1)}
            out.append((ci, s, u))
    return out


def _inject(dates, y, s, u):
    y = y.copy()
    for i, d in enumerate(dates):
        if d >= s and u[d] < PROG_MAX * min(1.0, ((d - s).days + 1) / PROG_RAMP):
            y[i] = 1.0
    return y


def evaluate(cases, injections, k, h, hw, mb, step):
    detected, det_vis, n_vis, delays, false_eps, free_days, watch_days, all_days, total_eps = 0, 0, 0, [], 0, 0, 0, 0, 0
    false_days = 0
    for pid, eps, evals in cases:
        if not evals:
            continue
        eps = [(e, v) for e, v in eps if e[0] >= evals[0][0]]
        total_eps += len(eps)
        zones = [(s, e + timedelta(days=WINDOW)) for (s, e), _ in eps]
        alert_days, last_alert = set(), None
        for today, _, y, p in evals:
            level, _, _ = decide(y, p, k, h, hw, mb)
            alert = level == "consultar"
            all_days += 1
            watch_days += level == "observar"
            if alert:
                alert_days.add(today)
            if not any(s <= today <= e for s, e in zones):
                free_days += 1
                if alert:
                    false_days += 1
                    # un episodi nou si no hi havia hagut cap alerta les WINDOW dies anteriors
                    if last_alert is None or (today - last_alert).days > WINDOW:
                        false_eps += 1
            if alert:
                last_alert = today
        for (s, _), vis in eps:
            n_vis += vis
            hits = [d for d in alert_days if s <= d <= s + timedelta(days=DETECT_DAYS)]
            if hits:
                detected += 1
                det_vis += vis
                delays.append((min(hits) - s).days)
    # progressions injectades
    inj_n, inj_det, inj_delays = 0, 0, []
    for ci, s, u in injections:
        evals = cases[ci][2]
        before = [e for e in evals if s - timedelta(days=step) <= e[0] < s]
        if before and decide(before[-1][2], before[-1][3], k, h, hw, mb)[0] == "consultar":
            continue  # ja hi havia alerta: no la comptem com a detecció
        inj_n += 1
        for today, dates, y, p in evals:
            if s <= today <= s + timedelta(days=PROG_DETECT_DAYS):
                if decide(_inject(dates, y, s, u), p, k, h, hw, mb)[0] == "consultar":
                    inj_det += 1
                    inj_delays.append((today - s).days)
                    break
    return {"det": detected / max(1, total_eps), "det_vis": det_vis / max(1, n_vis), "n": total_eps,
            "n_vis": n_vis, "delay": float(np.median(delays)) if delays else float("nan"),
            "prog": inj_det / max(1, inj_n), "prog_n": inj_n,
            "prog_delay": float(np.median(inj_delays)) if inj_delays else float("nan"),
            "fa": false_eps / (free_days * step / 365), "fa_days": false_days / max(1, free_days),
            "watch": watch_days / all_days}


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--step", type=int, default=1, help="cada quants dies avaluem (1 = cada dia)")
    ap.add_argument("--workers", type=int, default=min(8, os.cpu_count() or 1))
    ap.add_argument("--cache", type=Path, help="desa/llegeix les sèries (per provar paràmetres ràpid)")
    args = ap.parse_args()
    if args.cache and args.cache.exists():
        cases = pickle.loads(args.cache.read_bytes())
    else:
        cases = compute_cases(args.step, args.workers)
        if args.cache:
            args.cache.write_bytes(pickle.dumps(cases))
    injections = make_injections(cases, args.step)
    r0 = evaluate(cases, injections, *GRID[0], args.step)
    print(f"Brots sintètics: {r0['n']} (visibles en la fatiga: {r0['n_vis']}). "
          f"Progressions injectades: {len(injections)} (rampa de {PROG_RAMP} dies fins a +{PROG_MAX:.0%} "
          f"de probabilitat de dia dolent)\n")
    print(f"{'k':>5} {'h':>5} {'h_obs':>6} {'min':>4} | {'brots':>6} {'(visib.)':>8} {'retard':>7} | "
          f"{'progr.':>6} {'retard':>7} | {'falses/pac-any':>14} {'% dies':>6} | {'% observar':>10}")
    for k, h, hw, mb in GRID:
        r = evaluate(cases, injections, k, h, hw, mb, args.step)
        mark = "  <- per defecte" if (k, h, hw, mb) == (DEFAULT_K, DEFAULT_H, DEFAULT_H_WATCH, DEFAULT_MIN_BAD) else ""
        print(f"{k:5.2f} {h:5.2f} {hw:6.2f} {mb:4d} | {r['det']:6.0%} {r['det_vis']:8.0%} {r['delay']:5.1f} d | "
              f"{r['prog']:6.0%} {r['prog_delay']:5.1f} d | {r['fa']:14.2f} {r['fa_days']:6.1%} | {r['watch']:10.1%}{mark}")


if __name__ == "__main__":
    main()
