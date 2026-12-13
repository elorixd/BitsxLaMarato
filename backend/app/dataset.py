"""Dades diàries llestes per revisar (pacient / metge) i per enviar a una IA externa.

Separa clarament D'ON ve cada dada:
  - pacient  : el que la persona registra a l'app (fatiga, son, estrès, activitat, símptomes)
  - entorn   : el que NO ve del pacient (meteo d'Open-Meteo al lloc on viu)
  - derivat  : variables calculades a partir de les anteriors (les features del model)
  - etiqueta : el que es vol predir (fatiga de l'endemà)

Cada fila = el vespre del dia t (date) i prediu el dia t+1 (target_date).
Les features es calculen amb les MATEIXES funcions que el model intern
(features.py), així una IA externa i el model propi veuen exactament el mateix.

Contracte del format: docs/DADES_IA.md
"""
from __future__ import annotations

import hashlib
import os
from datetime import date, timedelta

import numpy as np
import pandas as pd

from . import config
from .features import FEATURES, personal_features, weather_features
from .weather import get_weather

SCHEMA_VERSION = "1.0"

# Sal per pseudonimitzar els identificadors a l'export anònim. En producció: secret fora del codi.
ANON_SALT = os.environ.get("EMDAY_ANON_SALT", "bitsxlamarato-demo-salt")

TASK = {
    "target": "high_fatigue_tomorrow",
    "definition": f"fatigue(t+1) >= {config.HIGH_FATIGUE_THRESHOLD} (escala 0-10)",
    "row_meaning": "Cada fila és el vespre del dia `date` i prediu el dia `target_date` (= date + 1).",
    "expected_output": "Una probabilitat (0-1) de fatiga alta per a cada `target_date` de les files amb split = 'predict' "
                       "(i opcionalment també per a les de 'train', per avaluar). Retornar-les a "
                       "POST /patients/{id}/external-predictions.",
    "exclusions": "Les files amb possible_brot = true no s'han de fer servir ni per entrenar ni per predir: "
                  "un símptoma nou de més de 24 h pot ser un brot real i cal derivar a l'equip clínic.",
}

# Fonts de cada camp. (nom, origen, tipus, unitat, descripció)
_COLUMNS = [
    # --- meta
    ("patient_id", "meta", "string", None, "Identificador pseudonimitzat (P001...). A l'export anònim, un hash."),
    ("date", "meta", "date", None, "Dia t (el vespre en què es fa la predicció). No hi és a l'export anònim."),
    ("target_date", "meta", "date", None, "Dia que es prediu (t+1). No hi és a l'export anònim."),
    ("day_index", "meta", "int", "dies", "Només a l'export anònim: dies des de la primera fila de la persona."),
    ("month", "meta", "int", None, "Mes de target_date (1-12), per a l'estacionalitat."),
    ("split", "meta", "string", None, "'train' (té etiqueta) o 'predict' (demà, encara sense etiqueta)."),
    ("possible_brot", "meta", "bool", None, "Símptoma nou > 24 h a t o t+1: excloure (cal valoració clínica)."),
    # --- pacient (dia t)
    ("fatigue", "pacient", "int", "0-10", "Fatiga registrada el dia t."),
    ("sleep_hours", "pacient", "float", "h", "Hores dormides la nit abans del dia t."),
    ("stress", "pacient", "int", "0-10", "Estrès del dia t."),
    ("activity", "pacient", "int", "0-10", "Activitat física del dia t."),
    ("symptoms", "pacient", "list[string]", None, "Símptomes marcats el dia t (a CSV: separats per '|')."),
    ("new_symptom_over_24h", "pacient", "bool", None, "La persona indica un símptoma nou que dura > 24 h."),
    # --- entorn (no ve del pacient)
    ("tmax_today", "entorn", "float", "°C", "Temperatura màxima del dia t."),
    ("tmin_today", "entorn", "float", "°C", "Temperatura mínima del dia t."),
    ("humidity_today", "entorn", "float", "%", "Humitat relativa mitjana del dia t."),
    ("pressure_today", "entorn", "float", "hPa", "Pressió en superfície mitjana del dia t."),
    ("daylight_today", "entorn", "float", "h", "Hores de llum del dia t."),
    ("tmax_tomorrow", "entorn", "float", "°C", "Temperatura màxima prevista per a t+1."),
    ("tmin_tomorrow", "entorn", "float", "°C", "Temperatura mínima prevista per a t+1."),
    ("humidity_tomorrow", "entorn", "float", "%", "Humitat mitjana prevista per a t+1."),
    ("pressure_tomorrow", "entorn", "float", "hPa", "Pressió mitjana prevista per a t+1."),
    ("daylight_tomorrow", "entorn", "float", "h", "Hores de llum de t+1."),
    ("weather_source", "entorn", "string", None, "'open-meteo' (real) o 'synthetic' (sense internet)."),
    # --- derivades (= features del model intern, features.py)
    ("heat", "derivat", "float", "°C", "Graus de tmax de t+1 per sobre de 24 °C."),
    ("temp_jump", "derivat", "float", "°C", "Canvi brusc de tmax t -> t+1, més enllà de 3 °C."),
    ("cold_drop", "derivat", "float", "°C", "Baixada de tmax de t+1 respecte a la mitjana dels 3 dies anteriors (primers freds)."),
    ("pressure_change", "derivat", "float", "hPa", "Canvi de pressió t -> t+1."),
    ("daylight", "derivat", "float", "h", "Hores de llum de t+1 (= daylight_tomorrow)."),
    ("sleep_deficit", "derivat", "float", "h", "Hores per sota de 7 h la nit abans de t."),
    ("sleep_tonight_deficit", "derivat", "float", "h",
     "Hores per sota de 7 h la nit entre t i t+1. A 'predict' se suposa el son habitual (sleep_tonight_assumed)."),
    ("sleep_tonight_assumed", "derivat", "bool", None, "true si sleep_tonight_deficit és una suposició (son habitual)."),
    ("overexertion", "derivat", "float", "0-4", "Activitat de t per sobre de 6 (sobreesforç)."),
    ("fatigue_today", "derivat", "float", "0-10", "Fatiga de t (= fatigue)."),
    # --- etiqueta
    ("fatigue_tomorrow", "etiqueta", "int", "0-10", "Fatiga registrada a t+1. Buit a 'predict'."),
    ("high_fatigue_tomorrow", "etiqueta", "int", "0/1",
     f"1 si fatigue_tomorrow >= {config.HIGH_FATIGUE_THRESHOLD}. Buit a 'predict'. ÉS L'OBJECTIU."),
]

ENV_COLUMNS = [c[0] for c in _COLUMNS if c[1] == "entorn"]
ENV_FEATURES = ["heat", "temp_jump", "cold_drop", "humidity", "pressure_change", "daylight"]
# KPI del visor "dies de calor (≥ 28 °C)" (calor intensa). No és el mateix llindar que el model:
# la variable "heat" comença a comptar a partir de features.HEAT_BASE_C (24 °C).
HOT_DAY_C = 28.0
_EXPORT_ORDER = [c[0] for c in _COLUMNS if c[0] not in ("day_index",)] + [
    f for f in FEATURES if f not in {c[0] for c in _COLUMNS}]  # p. ex. "humidity" (feature de demà)


def schema() -> dict:
    """Diccionari de dades (GET /data/schema)."""
    cols = [{"name": n, "origin": o, "type": t, "unit": u, "description": d} for n, o, t, u, d in _COLUMNS]
    known = {c["name"] for c in cols}
    for f in FEATURES:  # si l'equip del model afegeix una feature nova, apareix aquí automàticament
        if f not in known:
            cols.append({"name": f, "origin": "derivat", "type": "float", "unit": None,
                         "description": "Feature del model intern (veure backend/app/features.py)."})
    return {
        "schema_version": SCHEMA_VERSION,
        "task": TASK,
        "model_features": FEATURES,
        "origins": {
            "pacient": "Ho registra la persona a l'app.",
            "entorn": "No ve del pacient: meteo (Open-Meteo) al lloc on viu.",
            "derivat": "Calculat a partir de pacient + entorn (features del model).",
            "etiqueta": "El que es vol predir.",
            "meta": "Identificadors i control.",
        },
        "columns": cols,
    }


# ---------------------------------------------------------------- meteo
def weather_for_logs(logs: pd.DataFrame) -> pd.DataFrame:
    """Meteo per al rang dels registres (mateix rang que fa servir main.weather_for, així la caché no es trepitja)."""
    dates = pd.to_datetime(logs["date"]).dt.date
    return get_weather(min(dates) - timedelta(days=4), max(dates) + timedelta(days=1))


def _weather_by_date(weather: pd.DataFrame) -> pd.DataFrame:
    w = weather.copy()
    w["date"] = pd.to_datetime(w["date"]).dt.date
    if "source" not in w:
        w["source"] = "unknown"
    return w.drop_duplicates("date", keep="last").set_index("date")


# ---------------------------------------------------------------- taula diària
def build_daily_table(logs: pd.DataFrame, weather: pd.DataFrame, usual_sleep: float | None = None) -> pd.DataFrame:
    """Una fila per registre diari, amb dades del pacient, entorn, features i etiqueta.

    logs: files de daily_logs d'UNA o VÀRIES persones.
    usual_sleep: hores de son suposades per a la fila 'predict' (per defecte, la mediana dels últims 30 registres).
    """
    if logs.empty:
        return pd.DataFrame(columns=_EXPORT_ORDER)
    wraw = _weather_by_date(weather)
    wf = weather_features(weather)

    out = []
    for pid, g in logs.groupby("patient_id", sort=True):
        g = g.copy()
        g["date"] = pd.to_datetime(g["date"]).dt.date
        g = g.sort_values("date").reset_index(drop=True)
        by_date = g.set_index("date")
        sleep_default = usual_sleep if usual_sleep is not None else (
            round(float(g["sleep_hours"].tail(30).median()) * 2) / 2)
        last_date = g["date"].iloc[-1]

        for _, r in g.iterrows():
            t = r["date"]
            t1 = t + timedelta(days=1)
            nxt = by_date.loc[t1] if t1 in by_date.index else None
            if nxt is not None:
                split = "train"
            elif t == last_date:
                split = "predict"
            else:
                continue  # forat al registre: no hi ha etiqueta i no és la fila de demà
            if t1 not in wf.index:
                continue  # sense meteo per a demà no es pot construir la fila

            symptoms = [s for s in str(r.get("symptoms") or "").split(",") if s]
            row = {
                "patient_id": pid, "date": t, "target_date": t1, "month": t1.month, "split": split,
                "possible_brot": bool(r["new_symptom_over_24h"]) or bool(nxt is not None and nxt["new_symptom_over_24h"]),
                "fatigue": int(r["fatigue"]), "sleep_hours": float(r["sleep_hours"]),
                "stress": int(r["stress"]), "activity": int(r["activity"]),
                "symptoms": symptoms, "new_symptom_over_24h": bool(r["new_symptom_over_24h"]),
            }
            for suffix, d in (("today", t), ("tomorrow", t1)):
                wd = wraw.loc[d] if d in wraw.index else None
                for col, src in (("tmax", "tmax"), ("tmin", "tmin"), ("humidity", "humidity"),
                                 ("pressure", "pressure"), ("daylight", "daylight_h")):
                    row[f"{col}_{suffix}"] = None if wd is None else round(float(wd[src]), 2)
            row["weather_source"] = str(wraw.loc[t1]["source"]) if t1 in wraw.index else None

            wft = wf.loc[t1]
            for f in ENV_FEATURES:
                row[f] = round(float(wft[f]), 4)
            row.update({k: v for k, v in personal_features(r).items() if k != "stress"})  # stress ja hi és (int)
            sleep_tonight = float(nxt["sleep_hours"]) if nxt is not None else sleep_default
            row["sleep_tonight_deficit"] = max(0.0, 7.0 - sleep_tonight)
            row["sleep_tonight_assumed"] = nxt is None
            row["fatigue_tomorrow"] = int(nxt["fatigue"]) if nxt is not None else None
            row["high_fatigue_tomorrow"] = (int(nxt["fatigue"] >= config.HIGH_FATIGUE_THRESHOLD)
                                            if nxt is not None else None)
            out.append(row)

    df = pd.DataFrame(out)
    if df.empty:
        return pd.DataFrame(columns=_EXPORT_ORDER)
    return df[[c for c in _EXPORT_ORDER if c in df.columns]]


def hide_environment(df: pd.DataFrame) -> pd.DataFrame:
    """Sense consentiment d'ubicació (environmental_location = false): buidem tot el que en depèn."""
    df = df.copy()
    for c in ENV_COLUMNS + ENV_FEATURES:
        if c in df:
            df[c] = None
    return df


def anonymize(df: pd.DataFrame) -> pd.DataFrame:
    """Export per a recerca: id -> hash amb sal, dates -> índex de dia relatiu (es manté el mes)."""
    df = df.copy()
    if df.empty:
        return df.drop(columns=["date", "target_date"], errors="ignore")
    first = df.groupby("patient_id")["date"].transform("min")
    df.insert(1, "day_index", [(d - f).days for d, f in zip(df["date"], first)])
    df["patient_id"] = df["patient_id"].map(
        lambda p: "anon-" + hashlib.sha256((ANON_SALT + str(p)).encode()).hexdigest()[:10])
    return df.drop(columns=["date", "target_date"])


def to_records(df: pd.DataFrame) -> list[dict]:
    """DataFrame -> llista JSON-segura (NaN -> null, dates -> text)."""
    recs = df.astype(object).where(df.notna(), None).to_dict(orient="records")
    for r in recs:
        for k, v in r.items():
            if isinstance(v, date):
                r[k] = v.isoformat()
            elif isinstance(v, (np.integer,)):
                r[k] = int(v)
            elif isinstance(v, (np.floating,)):
                r[k] = float(v)
            elif isinstance(v, np.bool_):
                r[k] = bool(v)
    return recs


def to_csv(df: pd.DataFrame) -> str:
    df = df.copy()
    if "symptoms" in df:
        df["symptoms"] = df["symptoms"].map(lambda s: "|".join(s) if isinstance(s, list) else "")
    return df.to_csv(index=False)


# ---------------------------------------------------------------- visor (timeline)
def timeline(logs: pd.DataFrame, weather: pd.DataFrame, start: date, end: date,
             external: pd.DataFrame | None = None, show_environment: bool = True) -> list[dict]:
    """Un element per dia del calendari [start, end], amb les dades agrupades per origen.

    Els dies sense registre surten amb "pacient": null (així el metge veu l'adherència).
    """
    wraw = _weather_by_date(weather) if show_environment and not weather.empty else pd.DataFrame()
    lg = logs.copy()
    if not lg.empty:
        lg["date"] = pd.to_datetime(lg["date"]).dt.date
        lg = lg.set_index("date")
    ext = {}
    if external is not None and not external.empty:
        for r in external.itertuples():
            ext.setdefault(r.target_date, []).append(
                {"model": r.model, "probability": round(float(r.probability), 3)})

    days = []
    d = start
    while d <= end:
        p = None
        if not lg.empty and d in lg.index:
            r = lg.loc[d]
            p = {
                "fatigue": int(r["fatigue"]), "sleep_hours": float(r["sleep_hours"]),
                "stress": int(r["stress"]), "activity": int(r["activity"]),
                "symptoms": [s for s in str(r.get("symptoms") or "").split(",") if s],
                "new_symptom_over_24h": bool(r["new_symptom_over_24h"]),
            }
        e = None
        if show_environment and not wraw.empty and d in wraw.index:
            w = wraw.loc[d]
            e = {"tmax": round(float(w["tmax"]), 1), "tmin": round(float(w["tmin"]), 1),
                 "humidity": round(float(w["humidity"]), 0), "pressure": round(float(w["pressure"]), 1),
                 "daylight_h": round(float(w["daylight_h"]), 1), "source": str(w["source"])}
        days.append({
            "date": d.isoformat(),
            "pacient": p,
            "entorn": e,
            "high_fatigue": None if p is None else p["fatigue"] >= config.HIGH_FATIGUE_THRESHOLD,
            "external_predictions": ext.get(d.isoformat(), []),
        })
        d += timedelta(days=1)
    return days


def summarize(days: list[dict]) -> dict:
    logged = [d for d in days if d["pacient"]]
    n = len(days)
    if not logged:
        return {"n_days": n, "n_logs": 0, "adherence_pct": 0.0}

    def mean(k):
        return round(float(np.mean([d["pacient"][k] for d in logged])), 1)

    env = [d["entorn"] for d in days if d["entorn"]]
    return {
        "n_days": n,
        "n_logs": len(logged),
        "adherence_pct": round(100 * len(logged) / n, 1) if n else 0.0,
        "high_fatigue_days": sum(1 for d in logged if d["high_fatigue"]),
        "mean_fatigue": mean("fatigue"),
        "mean_sleep_hours": mean("sleep_hours"),
        "mean_stress": mean("stress"),
        "mean_activity": mean("activity"),
        "possible_brot_days": sum(1 for d in logged if d["pacient"]["new_symptom_over_24h"]),
        "hot_days": sum(1 for e in env if e["tmax"] >= HOT_DAY_C),  # dies amb tmax >= 28 °C
    }
