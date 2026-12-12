"""Avaluació de l'alerta de canvi de tendència (app/trend.py) amb les dades sintètiques.

Ús (des de backend/):  python -m scripts.eval_trend [--step 1]

Per a cada pacient lliscem el dia "avui" al llarg dels 2 anys i fem detect()
(model personal entrenat només amb els dies anteriors a la finestra).
Veritat de terreny: els brots sintètics (dies amb new_symptom_over_24h = 1,
que el detector NO fa servir). Mesurem:
  - detecció: % de brots amb alerta "consultar" en els DETECT_DAYS dies des de l'inici
  - retard mitjà (mediana) entre l'inici del brot i la primera alerta
  - falses alarmes: episodis d'alerta que comencen fora de [inici brot, final brot + finestra],
    per pacient-any de temps sense brot.
Nota: el model poblacional s'entrena amb totes les dades (petita fuita, irrellevant
per al model personal, que és el que compta per als residus).
"""
from __future__ import annotations

import argparse
import pickle
import time
from pathlib import Path
from datetime import timedelta

import numpy as np
import pandas as pd

from app import db
from app.features import build_training_table
from app.main import weather_for
from app.model import PopulationModel
from app.trend import DEFAULT_H, DEFAULT_H_WATCH, DEFAULT_K, DEFAULT_MIN_BAD, MIN_HISTORY, decide, expected_series

WINDOW = 21
DETECT_DAYS = 14
GRID = [  # (k, h, h_watch, min_bad)
    (0.25, 3.5, 1.75, 5),
    (0.30, 3.5, 1.75, 6),
    (0.35, 3.0, 1.5, 6),
    (0.20, 4.0, 2.0, 6),
    (0.15, 2.0, 1.0, 4),
    (0.20, 2.0, 1.0, 4),
    (0.20, 2.5, 1.25, 4),
    (0.25, 2.0, 1.0, 4),
    (0.25, 2.5, 1.25, 4),
    (0.25, 3.0, 1.5, 4),
    (0.30, 2.5, 1.25, 4),
    (0.30, 3.0, 1.5, 5),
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


def compute_cases(step: int):
    """Sèries (y, p) per pacient i dia avaluat. No depenen de k/h, així que les calculem un cop."""
    logs = db.query_df("SELECT * FROM daily_logs")
    weather = weather_for(logs)
    table = build_training_table(logs, weather)
    pop = PopulationModel.train(table)
    t0 = time.time()
    cases, n_calls = [], 0
    for pid, g in table.groupby("patient_id"):
        g = g.reset_index(drop=True)
        eps = relapse_episodes(logs[logs["patient_id"] == pid])
        # brot "visible": amb >= 3 dies de fatiga alta registrats (si no, la fatiga sola no el pot veure)
        pl = logs[logs["patient_id"] == pid].assign(d=lambda x: pd.to_datetime(x["date"]).dt.date)
        visible = [int(((pl["d"] >= s) & (pl["d"] <= e) & (pl["fatigue"] >= 7)).sum()) >= 3 for s, e in eps]
        days = pd.date_range(min(g["target_date"]), max(g["target_date"]), freq=f"{step}D").date
        evals = []
        for today in days:
            res = expected_series(g, pop, WINDOW, today, MIN_HISTORY)
            if res is not None:
                evals.append((today, res[1], res[2]))
                n_calls += 1
        cases.append((pid, list(zip(eps, visible)), evals))
    dt = time.time() - t0
    print(f"{n_calls} finestres avaluades en {dt:.1f} s ({1000 * dt / max(1, n_calls):.1f} ms per finestra)")
    return cases


def evaluate(cases, k, h, hw, mb, step):
    detected, det_vis, n_vis, delays, false_eps, free_days, watch_days, all_days, total_eps = 0, 0, 0, [], 0, 0, 0, 0, 0
    for pid, eps, evals in cases:
        if not evals:
            continue
        eps = [(e, v) for e, v in eps if e[0] >= evals[0][0]]
        total_eps += len(eps)
        zones = [(s, e + timedelta(days=WINDOW)) for (s, e), _ in eps]
        alert_days, prev_alert = set(), False
        for today, y, p in evals:
            level, _, _ = decide(y, p, k, h, hw, mb)
            alert = level == "consultar"
            all_days += 1
            watch_days += level == "observar"
            if alert:
                alert_days.add(today)
            if not any(s <= today <= e for s, e in zones):
                free_days += 1
                if alert and not prev_alert:
                    false_eps += 1
            prev_alert = alert
        for (s, _), vis in eps:
            n_vis += vis
            hits = [d for d in alert_days if s <= d <= s + timedelta(days=DETECT_DAYS)]
            if hits:
                detected += 1
                det_vis += vis
                delays.append((min(hits) - s).days)
    return {"det": detected / total_eps, "det_vis": det_vis / max(1, n_vis), "n": total_eps, "n_vis": n_vis,
            "delay": float(np.median(delays)) if delays else float("nan"),
            "fa": false_eps / (free_days * step / 365), "watch": watch_days / all_days}


def main() -> None:
    ap = argparse.ArgumentParser()
    ap.add_argument("--step", type=int, default=1, help="cada quants dies avaluem (1 = cada dia)")
    ap.add_argument("--cache", type=Path, help="desa/llegeix les sèries (per provar paràmetres ràpid)")
    args = ap.parse_args()
    if args.cache and args.cache.exists():
        cases = pickle.loads(args.cache.read_bytes())
    else:
        cases = compute_cases(args.step)
        if args.cache:
            args.cache.write_bytes(pickle.dumps(cases))
    r0 = evaluate(cases, *GRID[0], args.step)
    print(f"Brots sintètics: {r0['n']} (visibles en la fatiga: {r0['n_vis']})\n")
    print(f"{'k':>5} {'h':>5} {'h_obs':>6} {'min':>4} | {'detecció':>9} {'(visibles)':>10} {'retard med.':>11} | "
          f"{'falses/pac-any':>14} {'% dies observar':>15}")
    for k, h, hw, mb in GRID:
        r = evaluate(cases, k, h, hw, mb, args.step)
        mark = "  <- per defecte" if (k, h, hw, mb) == (DEFAULT_K, DEFAULT_H, DEFAULT_H_WATCH, DEFAULT_MIN_BAD) else ""
        print(f"{k:5.2f} {h:5.2f} {hw:6.2f} {mb:4d} | {r['det']:9.0%} {r['det_vis']:10.0%} {r['delay']:9.1f} d | "
              f"{r['fa']:14.2f} {r['watch']:15.1%}{mark}")


if __name__ == "__main__":
    main()
