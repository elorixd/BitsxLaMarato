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

from . import db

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
