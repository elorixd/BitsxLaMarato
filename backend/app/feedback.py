"""Tancar el cercle: "Ahir et vam dir... i com t'has trobat?"

Desem cada predicció que fa el NOSTRE model (taula prediction_log) i, quan la
persona registra la fatiga d'aquell dia, la comparem amb el que vam preveure.
També calculem un resum d'encerts personal (quantes vegades l'app l'encerta amb tu).

  - Dia dolent previst: risc "alt" (probabilitat >= HIGH_RISK_PROB = límit inferior de "alt"
    a config.RISK_LEVELS, 0,60). Així el missatge ("vam preveure risc moderat") i el resultat
    (encert / falsa alarma) no es contradiuen mai.
  - Dia dolent real:    fatiga >= config.HIGH_FATIGUE_THRESHOLD.

backfill() omple l'historial amb prediccions HONESTES (només amb la informació
que es coneixia aquell dia) perquè la demo tingui un historial d'encerts.
"""
from __future__ import annotations

import json
from datetime import date, timedelta

import pandas as pd

from . import config, db
from .features import build_training_table, with_assumed_sleep
from .model import PersonalModel, PopulationModel, explain

def _level_lower_bound(level: str) -> float:
    """Probabilitat a partir de la qual model.risk_level() retorna `level` (config.RISK_LEVELS)."""
    lower = 0.0
    for upper, name in config.RISK_LEVELS:
        if name == level:
            return lower
        lower = upper
    raise ValueError(f"Nivell de risc desconegut: {level}")


# A partir d'aquí comptem que vam preveure un "dia dolent": el mateix llindar que el nivell "alt"
HIGH_RISK_PROB = _level_lower_bound("alt")
PERSONAL_RETRAIN_EVERY = 1  # backfill: re-entrenem el model personal cada N dies (1 = cada dia)


# ---------------------------------------------------------------- desar
def record_prediction(patient_id: str, target_date: str, probability: float, risk_level: str,
                      reasons: list[str], personalization_days: int, made_on: str | None = None,
                      path=None) -> None:
    """Desa (o substitueix) la predicció per a (pacient, dia previst)."""
    db.execute(
        "INSERT OR REPLACE INTO prediction_log (patient_id, target_date, made_on, probability, risk_level,"
        " reasons, personalization_days) VALUES (?, ?, ?, ?, ?, ?, ?)",
        (patient_id, str(target_date), made_on or date.today().isoformat(), float(probability), risk_level,
         json.dumps(list(reasons), ensure_ascii=False), int(personalization_days)),
        path=path,
    )


# ---------------------------------------------------------------- comparar
def compare(pred: dict, fatigue: int) -> dict:
    """Compara una predicció amb la fatiga que ha registrat la persona (funció pura)."""
    p = float(pred["probability"])
    level = pred["risk_level"]
    fatigue = int(fatigue)
    predicted_bad = p >= HIGH_RISK_PROB
    actual_bad = fatigue >= config.HIGH_FATIGUE_THRESHOLD
    pct = f"{round(p * 100)}%"
    if predicted_bad and actual_bad:
        outcome = "encert_dolent"
        message = f"Ahir vam preveure risc {level} ({pct}) i avui has tingut un dia dur ({fatigue}/10). Ho vam encertar."
    elif not predicted_bad and not actual_bad:
        outcome = "encert_bo"
        message = f"Ahir vam preveure risc {level} ({pct}) i t'has trobat bé ({fatigue}/10). Ho vam encertar."
    elif predicted_bad:
        outcome = "fals_alarma"
        message = (f"Ahir vam preveure risc {level} ({pct}), però t'has trobat bé ({fatigue}/10). "
                   "Millor així! El model n'aprèn.")
    else:
        outcome = "no_previst"
        message = (f"No vam veure venir aquest dia dur (risc previst {pct}, fatiga {fatigue}/10). "
                   "Gràcies per registrar-ho: el model n'aprèn.")
    return {
        "predicted_probability": round(p, 3),
        "predicted_risk_level": level,
        "predicted_reasons": list(pred.get("reasons") or []),
        "actual_fatigue": fatigue,
        "actual_high_fatigue": actual_bad,
        "hit": predicted_bad == actual_bad,
        "outcome": outcome,
        "message": message,
    }


def feedback_for_log(patient_id: str, log_date: str, fatigue: int, path=None) -> dict | None:
    """Retroacció per al registre d'un dia: None si no vam fer cap predicció per a aquell dia."""
    df = db.query_df("SELECT * FROM prediction_log WHERE patient_id = ? AND target_date = ?",
                     (patient_id, str(log_date)), path=path)
    if df.empty:
        return None
    r = df.iloc[0]
    pred = {"probability": float(r["probability"]), "risk_level": str(r["risk_level"]),
            "reasons": json.loads(r["reasons"]) if r["reasons"] else []}
    return compare(pred, fatigue)


# ---------------------------------------------------------------- resum d'encerts
def accuracy(patient_id: str, days: int = 30, today: str | None = None, path=None) -> dict:
    """Com encerta l'app amb aquesta persona els últims `days` dies (dies previstes en (avui-days, avui])."""
    end = date.fromisoformat(str(today)) if today else date.today()
    start = end - timedelta(days=days)
    df = db.query_df(
        "SELECT p.target_date AS date, p.probability, p.risk_level, l.fatigue AS actual_fatigue"
        " FROM prediction_log p JOIN daily_logs l ON l.patient_id = p.patient_id AND l.date = p.target_date"
        " WHERE p.patient_id = ? AND p.target_date > ? AND p.target_date <= ? ORDER BY p.target_date",
        (patient_id, start.isoformat(), end.isoformat()), path=path,
    )
    out_days, hits, sq = [], 0, 0.0
    bad_days = bad_anticipated = 0
    for r in df.itertuples(index=False):
        p, fat = float(r.probability), int(r.actual_fatigue)
        actual = fat >= config.HIGH_FATIGUE_THRESHOLD
        hit = (p >= HIGH_RISK_PROB) == actual
        hits += int(hit)
        sq += (p - float(actual)) ** 2
        if actual:  # els dies dolents són els que importen: els vam avisar?
            bad_days += 1
            bad_anticipated += int(p >= HIGH_RISK_PROB)
        out_days.append({"date": str(r.date), "probability": round(p, 3), "risk_level": str(r.risk_level),
                         "actual_fatigue": fat, "hit": bool(hit)})
    n = len(out_days)
    if n == 0:
        return {"n_days": 0, "hits": 0, "hit_rate": None, "brier": None, "bad_days": 0,
                "bad_days_anticipated": 0, "days": [],
                "message": "Encara no hi ha prou dies per saber com encerta l'app amb tu."}
    hit_rate = hits / n
    msg = f"Els últims {days} dies, l'app ha encertat {hits} de {n} dies amb tu."
    if bad_days == 1:
        msg += " Del dia dolent, " + ("en va avisar." if bad_anticipated else "no en va avisar.")
    elif bad_days > 1:
        msg += f" Dels {bad_days} dies dolents, en va avisar {bad_anticipated}."
    return {
        "n_days": n,
        "hits": hits,
        "hit_rate": round(hit_rate, 3),
        "brier": round(sq / n, 3),
        # Amb pocs dies dolents, el % d'encert global sembla molt alt; aquesta és la xifra exigent
        "bad_days": bad_days,
        "bad_days_anticipated": bad_anticipated,
        "days": out_days,
        "message": msg,
    }


# ---------------------------------------------------------------- historial honest (demo)
def _usual_sleep(known: pd.DataFrame) -> float:
    """Son habitual: mediana dels últims 30 dies coneguts, arrodonida a 0,5 h (com predict_tomorrow)."""
    return round(float(known["sleep_hours"].tail(30).median()) * 2) / 2


def backfill(logs: pd.DataFrame, weather: pd.DataFrame, days: int = 30,
             patient_ids: list[str] | None = None, path=None) -> int:
    """Omple prediction_log amb prediccions que l'app HAURIA fet els últims `days` dies.

    Honest: el dia t (el vespre) només fem servir el que es coneixia aquell dia.
      - Model poblacional: entrenat un cop amb les files amb target_date <= el primer
        dia t que reconstruïm (compartit per a tothom).
      - Model personal: files de la persona amb target_date <= t (re-entrenat cada
        PERSONAL_RETRAIN_EVERY dies).
      - Son d'aquesta nit desconegut: suposem el son habitual (com fa l'app en directe).
    Retorna el nombre de prediccions desades.
    """
    table = build_training_table(logs, weather)
    wanted = set(patient_ids) if patient_ids is not None else set(table["patient_id"])
    # Files a reconstruir: les últimes `days` de cada pacient
    targets = {pid: g.tail(days) for pid, g in table.groupby("patient_id") if pid in wanted}
    targets = {pid: g for pid, g in targets.items() if len(g)}
    if not targets:
        return 0
    first_date = min(g["date"].min() for g in targets.values())
    # El vespre del primer dia t ja es coneix la fatiga d'aquell dia: target_date <= t és honest
    pop_train = table[table["target_date"] <= first_date]
    if pop_train.empty or pop_train["y"].nunique() < 2:
        return 0
    pop = PopulationModel.train(pop_train)

    n = 0
    for pid, rows in targets.items():
        g = table[table["patient_id"] == pid]
        pers = None
        for i, (_, r) in enumerate(rows.iterrows()):
            t = r["date"]
            known = g[g["target_date"] <= t]
            if pers is None or i % PERSONAL_RETRAIN_EVERY == 0:
                pers = PersonalModel.train(pop, known)
            sleep = _usual_sleep(known) if len(known) else float(r["sleep_hours"])
            row = with_assumed_sleep(rows.loc[[r.name]], sleep).iloc[0].to_dict()
            out = explain(pers, row)
            record_prediction(pid, (t + timedelta(days=1)).isoformat(), out["probability"], out["risk_level"],
                              [x["text"] for x in out["reasons"]], out["personalization_days"],
                              made_on=t.isoformat(), path=path)
            n += 1
    return n
