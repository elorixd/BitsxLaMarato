"""Base de dades SQLite (un fitxer, zero configuració).

Privacitat per disseny (prototip):
 - Identificadors pseudonimitzats (P001...), sense nom ni DNI.
 - Consentiment granular per a cada ús de les dades (taula consents).
 - Les vistes de recerca només inclouen qui ha dit que sí.
 - En producció: xifratge en repòs (SQLCipher / EncryptedFile a Android) i HTTPS.
"""
from __future__ import annotations

import sqlite3
from contextlib import contextmanager

import pandas as pd

from . import config

SCHEMA = """
CREATE TABLE IF NOT EXISTS patients (
    patient_id TEXT PRIMARY KEY,
    sex TEXT, age INTEGER, edss REAL,
    latitude REAL, longitude REAL,
    comorbidities INTEGER,   -- nombre d'altres malalties cròniques (perfil, opcional)
    phq2 INTEGER,            -- cribratge d'ànim PHQ-2 (0-6, opcional)
    gad2 INTEGER             -- cribratge d'ansietat GAD-2 (0-6, opcional)
);
CREATE TABLE IF NOT EXISTS daily_logs (
    patient_id TEXT NOT NULL,
    date TEXT NOT NULL,
    fatigue INTEGER NOT NULL,      -- 0-10
    sleep_hours REAL NOT NULL,     -- hores
    stress INTEGER NOT NULL,       -- 0-10
    activity INTEGER NOT NULL,     -- 0-10
    symptoms TEXT DEFAULT '',      -- llista separada per comes
    new_symptom_over_24h INTEGER DEFAULT 0,
    perceived_triggers TEXT DEFAULT '',  -- què creu la persona que l'ha afectat (separat per comes)
    PRIMARY KEY (patient_id, date)
);
CREATE TABLE IF NOT EXISTS expenses (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    patient_id TEXT NOT NULL,
    date TEXT NOT NULL,
    category TEXT NOT NULL,
    amount_eur REAL NOT NULL,
    hours REAL,
    description TEXT,
    source TEXT DEFAULT 'sintetic'  -- qui l'ha afegit: 'pacient' (app) / 'metge' / 'sintetic' (exemple)
);
CREATE TABLE IF NOT EXISTS aid_applications (
    id INTEGER PRIMARY KEY AUTOINCREMENT,
    patient_id TEXT NOT NULL,
    aid_type TEXT,
    request_date TEXT NOT NULL,
    resolution_date TEXT,
    monthly_amount_eur REAL
);
CREATE TABLE IF NOT EXISTS consents (
    patient_id TEXT PRIMARY KEY,
    personal_use INTEGER NOT NULL DEFAULT 1,
    share_with_clinician INTEGER NOT NULL DEFAULT 0,
    research_anonymized INTEGER NOT NULL DEFAULT 0,
    environmental_location INTEGER NOT NULL DEFAULT 1,
    updated_at TEXT
);
-- Prediccions que retorna una IA/algoritme extern (routes_data.py, docs/DADES_IA.md)
CREATE TABLE IF NOT EXISTS external_predictions (
    patient_id TEXT NOT NULL,
    target_date TEXT NOT NULL,     -- dia que es prediu
    model TEXT NOT NULL,
    model_version TEXT,
    probability REAL NOT NULL,     -- 0-1, fatiga alta aquell dia
    reasons TEXT,                  -- JSON
    received_at TEXT,
    PRIMARY KEY (patient_id, target_date, model)
);
-- Prediccions que ha fet el NOSTRE model (per comparar-les amb com s'ha sentit la persona)
CREATE TABLE IF NOT EXISTS prediction_log (
    patient_id TEXT NOT NULL,
    target_date TEXT NOT NULL,     -- dia que es prediu
    made_on TEXT NOT NULL,         -- dia que es va fer la predicció
    probability REAL NOT NULL,     -- 0-1, fatiga alta aquell dia
    risk_level TEXT NOT NULL,
    reasons TEXT,                  -- JSON: llista de textos
    personalization_days INTEGER,
    PRIMARY KEY (patient_id, target_date)
);
"""

# Columnes afegides després de la primera versió: s'afegeixen a les BD antigues
MIGRATIONS = [("daily_logs", "perceived_triggers", "TEXT DEFAULT ''"),
              ("expenses", "source", "TEXT DEFAULT 'sintetic'"),
              ("patients", "comorbidities", "INTEGER"),
              ("patients", "phq2", "INTEGER"),
              ("patients", "gad2", "INTEGER")]


@contextmanager
def connect(path=None):
    con = sqlite3.connect(path or config.DB_PATH)
    con.row_factory = sqlite3.Row
    try:
        yield con
        con.commit()
    finally:
        con.close()


def init_db(path=None) -> None:
    config.DATA_DIR.mkdir(parents=True, exist_ok=True)
    with connect(path) as con:
        con.executescript(SCHEMA)
        for table, column, decl in MIGRATIONS:
            cols = {r["name"] for r in con.execute(f"PRAGMA table_info({table})")}
            if column not in cols:
                con.execute(f"ALTER TABLE {table} ADD COLUMN {column} {decl}")
        # Valor antic: 'app' (afegit des de l'app) ara és 'pacient'
        con.execute("UPDATE expenses SET source = 'pacient' WHERE source = 'app'")


def load_synthetic(tables: dict[str, pd.DataFrame], path=None, seed_consents: bool = True) -> None:
    """Carrega el dataset sintètic a la BD (esborra el que hi hagués)."""
    init_db(path)
    with connect(path) as con:
        for t in ["patients", "daily_logs", "expenses", "aid_applications", "consents", "prediction_log",
                  "external_predictions"]:
            con.execute(f"DELETE FROM {t}")
        cols = [c for c in ["patient_id", "sex", "age", "edss", "comorbidities", "phq2", "gad2"]
                if c in tables["patients"].columns]
        p = tables["patients"][cols].copy()
        p["latitude"], p["longitude"] = config.DEFAULT_LAT, config.DEFAULT_LON
        p.to_sql("patients", con, if_exists="append", index=False)
        for name in ["daily_logs", "expenses", "aid_applications"]:
            df = tables[name].copy()
            for c in ["date", "request_date", "resolution_date"]:
                if c in df:
                    df[c] = df[c].map(lambda x: None if pd.isna(x) else str(x)[:10])
            df.to_sql(name, con, if_exists="append", index=False)
        if seed_consents:
            # Simulem que ~70% han acceptat compartir dades anonimitzades per a recerca
            ids = tables["patients"]["patient_id"].tolist()
            con.executemany(
                "INSERT INTO consents (patient_id, personal_use, share_with_clinician, research_anonymized,"
                " environmental_location, updated_at) VALUES (?, 1, ?, ?, 1, datetime('now'))",
                [(pid, int(i % 2 == 0), int(i % 10 < 7)) for i, pid in enumerate(ids)],
            )


def query_df(sql: str, params=(), path=None) -> pd.DataFrame:
    with connect(path) as con:
        return pd.read_sql_query(sql, con, params=params)


def execute(sql: str, params=(), path=None) -> int:
    with connect(path) as con:
        cur = con.execute(sql, params)
        return cur.lastrowid


PROFILE_COLS = ["edss", "comorbidities", "phq2", "gad2"]


def patient_profiles(path=None) -> pd.DataFrame:
    """Perfil de tots els pacients (patient_id + EDSS, comorbiditats, PHQ-2, GAD-2; pot tenir buits)."""
    return query_df("SELECT patient_id, " + ", ".join(PROFILE_COLS) + " FROM patients", path=path)


def patient_profile(patient_id: str, path=None) -> dict:
    """Perfil d'un pacient com a dict (valors None si no s'han informat)."""
    df = query_df("SELECT " + ", ".join(PROFILE_COLS) + " FROM patients WHERE patient_id = ?", (patient_id,), path=path)
    if df.empty:
        return {c: None for c in PROFILE_COLS}
    row = df.iloc[0]
    return {c: (None if pd.isna(row[c]) else float(row[c]) if c == "edss" else int(row[c])) for c in PROFILE_COLS}
