"""Endpoints del visor de dades (pacient / metge) i de l'export per a una IA externa.

Tot aquí és NOU i no canvia cap endpoint existent. Contracte: docs/API.md i docs/DADES_IA.md.
Es registra a main.py amb app.include_router(router).
"""
from __future__ import annotations

import datetime as dt
import json
from datetime import date, timedelta
from typing import Literal

import pandas as pd
from fastapi import APIRouter, HTTPException, Query
from fastapi.responses import PlainTextResponse
from pydantic import BaseModel, Field

from . import config, dataset, db

router = APIRouter(tags=["dades i IA externa"])

Viewer = Literal["patient", "clinician"]


# ---------------------------------------------------------------- utilitats
def _require_patient(patient_id: str) -> None:
    if db.query_df("SELECT 1 FROM patients WHERE patient_id = ?", (patient_id,)).empty:
        raise HTTPException(404, f"Pacient {patient_id} no trobat")


def _consent(patient_id: str) -> dict:
    df = db.query_df("SELECT * FROM consents WHERE patient_id = ?", (patient_id,))
    defaults = {"personal_use": True, "share_with_clinician": False, "research_anonymized": False,
                "environmental_location": True}
    if df.empty:
        return defaults
    row = df.iloc[0].to_dict()
    return {k: bool(row[k]) for k in defaults}


def _check_viewer(patient_id: str, viewer: Viewer) -> dict:
    """El metge només hi accedeix si la persona ho ha consentit. Retorna els consentiments."""
    _require_patient(patient_id)
    c = _consent(patient_id)
    if viewer == "clinician" and not c["share_with_clinician"]:
        raise HTTPException(403, "La persona no ha donat consentiment per compartir dades amb l'equip clínic")
    return c


def _logs(patient_id: str) -> pd.DataFrame:
    return db.query_df("SELECT * FROM daily_logs WHERE patient_id = ? ORDER BY date", (patient_id,))


def _external(patient_id: str) -> pd.DataFrame:
    return db.query_df("SELECT * FROM external_predictions WHERE patient_id = ? ORDER BY target_date, model",
                       (patient_id,))


# ---------------------------------------------------------------- diccionari
@router.get("/data/schema")
def data_schema():
    """Diccionari de dades: cada columna amb el seu origen (pacient / entorn / derivat / etiqueta)."""
    return dataset.schema()


# ---------------------------------------------------------------- visor
@router.get("/patients/{patient_id}/timeline")
def patient_timeline(patient_id: str, days: int = Query(60, ge=1, le=730), viewer: Viewer = "patient"):
    """Dades dia a dia per al visor, separant el que registra el pacient del que ve de l'entorn.

    viewer=clinician exigeix el consentiment share_with_clinician (si no, 403).
    """
    consent = _check_viewer(patient_id, viewer)
    logs = _logs(patient_id)
    end = date.today()
    start = end - timedelta(days=days - 1)
    show_env = consent["environmental_location"]
    weather = dataset.weather_for_logs(logs) if (show_env and not logs.empty) else pd.DataFrame()
    recent = logs[pd.to_datetime(logs["date"]).dt.date >= start] if not logs.empty else logs
    items = dataset.timeline(recent, weather, start, end, external=_external(patient_id),
                             show_environment=show_env)
    return {
        "patient_id": patient_id,
        "viewer": viewer,
        "from": start.isoformat(),
        "to": end.isoformat(),
        "high_fatigue_threshold": config.HIGH_FATIGUE_THRESHOLD,
        "environment_shared": show_env,
        "summary": dataset.summarize(items),
        "days": items,
    }


@router.get("/clinician/patients")
def clinician_patients():
    """Pacients que han consentit compartir dades amb l'equip clínic, amb un resum dels últims 30 dies."""
    ids = db.query_df("SELECT patient_id FROM consents WHERE share_with_clinician = 1 ORDER BY patient_id")
    if ids.empty:
        return []
    since = (date.today() - timedelta(days=29)).isoformat()
    pts = db.query_df("SELECT patient_id, sex, age, edss FROM patients").set_index("patient_id")
    logs = db.query_df(
        "SELECT patient_id, date, fatigue, new_symptom_over_24h FROM daily_logs WHERE date >= ?", (since,))
    last = db.query_df("SELECT patient_id, MAX(date) AS last_log FROM daily_logs GROUP BY patient_id"
                       ).set_index("patient_id")["last_log"]
    out = []
    for pid in ids["patient_id"]:
        g = logs[logs["patient_id"] == pid]
        p = pts.loc[pid] if pid in pts.index else None
        out.append({
            "patient_id": pid,
            "sex": None if p is None else p["sex"],
            "age": None if p is None else int(p["age"]),
            "edss": None if p is None else float(p["edss"]),
            "last_log": last.get(pid),
            "logs_last_30d": int(len(g)),
            "mean_fatigue_30d": round(float(g["fatigue"].mean()), 1) if len(g) else None,
            "high_fatigue_days_30d": int((g["fatigue"] >= config.HIGH_FATIGUE_THRESHOLD).sum()),
            # Avís perquè el metge ho vegi primer: possible brot recent
            "possible_brot_30d": bool((g["new_symptom_over_24h"] == 1).any()),
            # Canvi de tendència de les últimes 3 setmanes (consultar / observar / cap), en caché
            "trend_level": _trend_level(pid),
        })
    order = {"consultar": 0, "observar": 1}
    return sorted(out, key=lambda r: (not r["possible_brot_30d"], order.get(r["trend_level"], 2),
                                      -(r["high_fatigue_days_30d"] or 0)))


def _trend_level(patient_id: str) -> str:
    from .main import trend_for  # import tardà: main.py importa aquest mòdul al final
    try:
        return trend_for(patient_id)["level"]
    except Exception as exc:  # un pacient amb dades estranyes no pot trencar la llista del metge
        print(f"[trend] no s'ha pogut calcular la tendència de {patient_id}: {exc}")
        return "cap"


# ---------------------------------------------------------------- export per a IA
def _ml_frame(patient_ids: list[str], usual_sleep: float | None = None) -> pd.DataFrame:
    frames = []
    for pid in patient_ids:
        logs = _logs(pid)
        if logs.empty:
            continue
        df = dataset.build_daily_table(logs, dataset.weather_for_logs(logs), usual_sleep=usual_sleep)
        if not _consent(pid)["environmental_location"]:
            df = dataset.hide_environment(df)
        frames.append(df)
    return pd.concat(frames, ignore_index=True) if frames else dataset.build_daily_table(pd.DataFrame(), pd.DataFrame())


def _ml_response(df: pd.DataFrame, fmt: str, anon: bool, scope: dict):
    if anon:
        df = dataset.anonymize(df)
    if fmt == "csv":
        return PlainTextResponse(dataset.to_csv(df), media_type="text/csv")
    return {
        "schema_version": dataset.SCHEMA_VERSION,
        "generated_at": dt.datetime.now().isoformat(timespec="seconds"),
        "scope": scope,
        "task": dataset.TASK,
        "model_features": dataset.FEATURES,
        "n_rows": int(len(df)),
        "n_train": int((df["split"] == "train").sum()) if len(df) else 0,
        "n_predict": int((df["split"] == "predict").sum()) if len(df) else 0,
        "rows": dataset.to_records(df),
    }


@router.get("/patients/{patient_id}/ml-dataset")
def patient_ml_dataset(
    patient_id: str,
    format: Literal["json", "csv"] = "json",
    anonymize: bool = False,
    sleep_tonight: float | None = Query(None, ge=0, le=14, description="Hores de son previstes aquesta nit (fila 'predict')"),
):
    """Taula llesta per enviar a una IA/algoritme extern: històric amb etiqueta + fila de demà sense etiqueta."""
    _require_patient(patient_id)
    df = _ml_frame([patient_id], usual_sleep=sleep_tonight)
    return _ml_response(df, format, anonymize, {"type": "patient", "patient_id": None if anonymize else patient_id})


@router.get("/research/ml-dataset")
def research_ml_dataset(format: Literal["json", "csv"] = "json"):
    """Export poblacional per entrenar una IA externa. Sempre anònim i NOMÉS amb consentiment de recerca."""
    ids = db.query_df("SELECT patient_id FROM consents WHERE research_anonymized = 1 ORDER BY patient_id"
                      )["patient_id"].tolist()
    df = _ml_frame(ids)
    return _ml_response(df, format, True, {"type": "research", "n_patients": len(ids)})


# ---------------------------------------------------------------- retorn de prediccions
class ExternalReason(BaseModel):
    factor: str | None = None
    text: str


class ExternalPrediction(BaseModel):
    date: dt.date = Field(description="Dia que es prediu (= target_date de l'export)")
    probability: float = Field(ge=0, le=1, description="Probabilitat de fatiga alta aquell dia")
    reasons: list[ExternalReason] = []


class ExternalPredictionsIn(BaseModel):
    model: str = Field(min_length=1, max_length=60, description="Nom del model/algoritme que prediu")
    model_version: str | None = None
    predictions: list[ExternalPrediction] = Field(min_length=1)


@router.post("/patients/{patient_id}/external-predictions")
def add_external_predictions(patient_id: str, body: ExternalPredictionsIn):
    """La IA externa retorna aquí les seves prediccions. Si ja n'hi ha una pel mateix dia i model, la substitueix."""
    _require_patient(patient_id)
    with db.connect() as con:
        con.executemany(
            "INSERT OR REPLACE INTO external_predictions (patient_id, target_date, model, model_version,"
            " probability, reasons, received_at) VALUES (?, ?, ?, ?, ?, ?, datetime('now'))",
            [(patient_id, p.date.isoformat(), body.model, body.model_version, p.probability,
              json.dumps([r.model_dump() for r in p.reasons], ensure_ascii=False)) for p in body.predictions],
        )
    return {"saved": len(body.predictions), "model": body.model}


@router.get("/patients/{patient_id}/external-predictions")
def list_external_predictions(patient_id: str, viewer: Viewer = "patient", model: str | None = None):
    """Prediccions rebudes, amb la fatiga real d'aquell dia si ja s'ha registrat (per avaluar-les)."""
    _check_viewer(patient_id, viewer)
    ext = _external(patient_id)
    if model:
        ext = ext[ext["model"] == model]
    real = _logs(patient_id).set_index("date")["fatigue"]
    thr = config.HIGH_FATIGUE_THRESHOLD
    items, hits, brier = [], [], []
    for r in ext.itertuples():
        actual = int(real[r.target_date]) if r.target_date in real.index else None
        high = None if actual is None else actual >= thr
        if high is not None:
            hits.append((r.probability >= 0.5) == high)
            brier.append((r.probability - float(high)) ** 2)
        items.append({
            "date": r.target_date, "model": r.model, "model_version": r.model_version,
            "probability": round(float(r.probability), 3),
            "reasons": json.loads(r.reasons) if r.reasons else [],
            "actual_fatigue": actual, "actual_high_fatigue": high,
        })
    return {
        "patient_id": patient_id,
        "evaluation": {
            "n_evaluated": len(hits),
            "accuracy_at_0_5": round(sum(hits) / len(hits), 3) if hits else None,
            "brier_score": round(sum(brier) / len(brier), 3) if brier else None,
        },
        "predictions": items,
    }
