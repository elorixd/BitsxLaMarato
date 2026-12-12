"""Escenari de demo per al pacient P001.

Les dades són sintètiques; aquí només en "guionitzem" un tros perquè la demo expliqui una
història clara: fa uns 10 dies P001 va tenir una mala ratxa (sobreesforç uns quants dies
seguits + dormir poc) que va acabar en dos dies dolents. Són els desencadenants que el model
ha après per a P001, i la persona també els marca com a "el que creu que l'ha afectat".

També deixa l'ajut de P001 PENDENT (sol·licitat fa AID_PENDING_DAYS dies, per sobre del termini
legal de 180): així cada despesa nova que s'afegeix a la demo puja el "Has pagat mentre esperaves".

Les PREDICCIONS no es toquen: després d'aplicar l'escenari, feedback.backfill() les
recalcula honestament (només amb el que se sabia cada dia). Si el model no hagués avisat,
la targeta d'encert ho diria igual.
"""
from __future__ import annotations

from datetime import date, timedelta

import pandas as pd

from . import config, db

DEMO_PATIENT = "P001"
AID_PENDING_DAYS = 240  # ~8 mesos esperant: 60 dies més que el termini legal

# (dies abans d'avui, fatiga, hores de son, estrès, activitat, desencadenants percebuts)
SCENARIO = [
    (13, 4, 6.5, 5, 8, ""),
    (12, 5, 5.8, 6, 9, ""),
    (11, 6, 4.9, 7, 10, "activitat"),
    (10, 8, 4.6, 7, 9, "son,activitat"),   # dia dolent
    (9, 7, 5.2, 6, 4, "son"),              # dia dolent
    (8, 5, 7.2, 5, 5, ""),
    (7, 4, 7.8, 4, 6, ""),
]


def apply_scenario(today: date | None = None, path=None) -> int:
    """Escriu l'escenari a daily_logs (substitueix o crea els dies). Retorna quants dies ha escrit."""
    today = today or date.today()
    n = 0
    for days_ago, fatigue, sleep, stress, activity, perceived in SCENARIO:
        d = (today - timedelta(days=days_ago)).isoformat()
        db.execute("DELETE FROM daily_logs WHERE patient_id = ? AND date = ?", (DEMO_PATIENT, d), path=path)
        db.execute(
            "INSERT INTO daily_logs (patient_id, date, fatigue, sleep_hours, stress, activity, symptoms,"
            " new_symptom_over_24h, perceived_triggers) VALUES (?, ?, ?, ?, ?, ?, '', 0, ?)",
            (DEMO_PATIENT, d, fatigue, sleep, stress, activity, perceived),
            path=path,
        )
        n += 1
    set_aid_pending(today, path=path)
    return n


def set_aid_pending(today: date | None = None, path=None) -> None:
    """L'ajut de P001 encara s'espera: sol·licitat fa AID_PENDING_DAYS dies i sense resoldre."""
    today = today or date.today()
    req = (today - timedelta(days=AID_PENDING_DAYS)).isoformat()
    db.execute("DELETE FROM aid_applications WHERE patient_id = ?", (DEMO_PATIENT,), path=path)
    db.execute(
        "INSERT INTO aid_applications (patient_id, aid_type, request_date, resolution_date, monthly_amount_eur)"
        " VALUES (?, 'dependencia', ?, NULL, NULL)",
        (DEMO_PATIENT, req),
        path=path,
    )


def clean_test_data(path=None, synthetic_dir=None) -> dict:
    """Treu de P001 el que s'ha afegit provant l'app, per deixar la demo neta.

    - Registres diaris: es tornen a posar els sintètics originals (data/synthetic/daily_logs.csv),
      de manera que desapareixen els registres de prova i els dies modificats.
    - Despeses afegides des de l'app (source != 'sintetic'): s'esborren.
    - Consentiments: tots activats (cal 'compartir amb l'equip clínic' per a la demo del metge).
    - Historial de prediccions: s'esborra (scripts/demo_reset el torna a calcular).
    Retorna quantes files s'han tocat de cada cosa.
    """
    out = {"logs_restored": 0, "expenses_removed": 0}
    csv = (synthetic_dir or config.DATA_DIR / "synthetic") / "daily_logs.csv"
    if csv.exists():
        logs = pd.read_csv(csv, dtype={"symptoms": str, "perceived_triggers": str})
        logs = logs[logs["patient_id"] == DEMO_PATIENT].fillna({"symptoms": "", "perceived_triggers": ""})
        db.execute("DELETE FROM daily_logs WHERE patient_id = ?", (DEMO_PATIENT,), path=path)
        with db.connect(path) as con:
            logs.to_sql("daily_logs", con, if_exists="append", index=False)
        out["logs_restored"] = len(logs)
    n = db.query_df("SELECT COUNT(*) AS n FROM expenses WHERE patient_id = ? AND source != 'sintetic'",
                    (DEMO_PATIENT,), path=path)["n"].iloc[0]
    db.execute("DELETE FROM expenses WHERE patient_id = ? AND source != 'sintetic'", (DEMO_PATIENT,), path=path)
    out["expenses_removed"] = int(n)
    db.execute(
        "INSERT OR REPLACE INTO consents (patient_id, personal_use, share_with_clinician, research_anonymized,"
        " environmental_location, updated_at) VALUES (?, 1, 1, 1, 1, datetime('now'))",
        (DEMO_PATIENT,), path=path,
    )
    db.execute("DELETE FROM prediction_log WHERE patient_id = ?", (DEMO_PATIENT,), path=path)
    return out
