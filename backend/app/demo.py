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

DEMO_PATIENT = config.DEMO_PATIENT_ID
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


# ---------------------------------------------------------------- segon escenari: canvi de tendència
# Perquè la demo del metge tingui un cas clar d'alerta "consultar" (app/trend.py), un altre pacient
# (que ha consentit compartir dades amb l'equip clínic) empitjora a poc a poc les últimes ~2,5 setmanes:
# NOMÉS li canvia la fatiga. El son, l'estrès i l'activitat són els que ja tenia i el temps és el real,
# així que el seu model no ho pot explicar. L'alerta la calcula el detector honest, sense trampes.
TREND_PATIENT = "P003"

# (dies abans d'avui, fatiga): pujada gradual de ~5 a ~7-8 (9 dies dolents de 18)
TREND_SCENARIO = [
    (18, 5), (17, 4), (16, 5), (15, 6), (14, 5), (13, 6), (12, 7), (11, 6), (10, 7),
    (9, 6), (8, 7), (7, 7), (6, 6), (5, 7), (4, 8), (3, 7), (2, 7), (1, 8),
]


def restore_synthetic_logs(patient_id: str, path=None, synthetic_dir=None) -> int:
    """Torna a posar els registres sintètics originals d'un pacient (data/synthetic/daily_logs.csv)."""
    csv = (synthetic_dir or config.DATA_DIR / "synthetic") / "daily_logs.csv"
    if not csv.exists():
        return 0
    logs = pd.read_csv(csv, dtype={"symptoms": str, "perceived_triggers": str})
    logs = logs[logs["patient_id"] == patient_id].fillna({"symptoms": "", "perceived_triggers": ""})
    db.execute("DELETE FROM daily_logs WHERE patient_id = ?", (patient_id,), path=path)
    with db.connect(path) as con:
        logs.to_sql("daily_logs", con, if_exists="append", index=False)
    return len(logs)


def apply_trend_scenario(today: date | None = None, path=None) -> int:
    """Escriu l'empitjorament gradual de TREND_PATIENT. Retorna quants dies ha escrit.

    Si el dia ja té registre, només se'n canvia la fatiga (i es treu el "símptoma nou": això seria
    l'alerta clínica, una altra cosa). Si no en té, es crea amb el son, l'estrès i l'activitat
    habituals de la persona (medianes dels 60 dies anteriors a l'escenari).
    """
    today = today or date.today()
    pid = TREND_PATIENT
    first = (today - timedelta(days=max(d for d, _ in TREND_SCENARIO))).isoformat()
    hist = db.query_df("SELECT sleep_hours, stress, activity FROM daily_logs WHERE patient_id = ? AND date < ?"
                       " AND date >= ?", (pid, first, (date.fromisoformat(first) - timedelta(days=60)).isoformat()),
                       path=path)
    usual = {"sleep_hours": 7.0, "stress": 4, "activity": 5}
    if len(hist):
        usual = {"sleep_hours": round(float(hist["sleep_hours"].median()) * 2) / 2,
                 "stress": int(round(hist["stress"].median())), "activity": int(round(hist["activity"].median()))}
    for days_ago, fatigue in TREND_SCENARIO:
        d = (today - timedelta(days=days_ago)).isoformat()
        exists = not db.query_df("SELECT 1 FROM daily_logs WHERE patient_id = ? AND date = ?", (pid, d),
                                 path=path).empty
        if exists:
            db.execute("UPDATE daily_logs SET fatigue = ?, new_symptom_over_24h = 0 WHERE patient_id = ? AND date = ?",
                       (fatigue, pid, d), path=path)
        else:
            db.execute(
                "INSERT INTO daily_logs (patient_id, date, fatigue, sleep_hours, stress, activity, symptoms,"
                " new_symptom_over_24h, perceived_triggers) VALUES (?, ?, ?, ?, ?, ?, '', 0, '')",
                (pid, d, fatigue, usual["sleep_hours"], usual["stress"], usual["activity"]), path=path,
            )
    return len(TREND_SCENARIO)


def reset_trend_scenario(today: date | None = None, path=None, synthetic_dir=None) -> int:
    """Per a scripts/demo_reset: registres sintètics originals + escenari + consentiment per al metge.

    Idempotent (es pot executar cada dia abans de la demo). Retorna quants dies ha escrit l'escenari.
    """
    restore_synthetic_logs(TREND_PATIENT, path=path, synthetic_dir=synthetic_dir)
    n = apply_trend_scenario(today, path=path)
    if db.query_df("SELECT 1 FROM consents WHERE patient_id = ?", (TREND_PATIENT,), path=path).empty:
        db.execute("INSERT INTO consents (patient_id, personal_use, share_with_clinician, research_anonymized,"
                   " environmental_location, updated_at) VALUES (?, 1, 1, 0, 1, datetime('now'))",
                   (TREND_PATIENT,), path=path)
    else:
        db.execute("UPDATE consents SET share_with_clinician = 1 WHERE patient_id = ?", (TREND_PATIENT,), path=path)
    db.execute("DELETE FROM prediction_log WHERE patient_id = ?", (TREND_PATIENT,), path=path)
    return n
