"""API REST per a l'app mòbil (FastAPI).

Arrencar:  uvicorn app.main:app --reload --host 0.0.0.0 --port 8000
Documentació interactiva: http://localhost:8000/docs
Des de l'emulador d'Android, el backend és a http://10.0.2.2:8000
"""
from __future__ import annotations

import copy
import datetime as dt
import hashlib
import json
import threading
from datetime import date, timedelta
from functools import lru_cache
from typing import Literal

import pandas as pd
from fastapi import FastAPI, HTTPException, Query
from pydantic import BaseModel, Field

from . import config, cost, db, demo, feedback, perceived, trend, uhthoff
from .features import build_prediction_row, build_training_table
from .model import PersonalModel, PopulationModel, _with, explain, what_if
from .weather import get_weather, tomorrow_forecast
from .week import predict_week

app = FastAPI(title="El meu dia amb EM — API", version="0.1.0")


# ---------------------------------------------------------------- arrencada
def bootstrap() -> None:
    """Si no hi ha BD ni model, genera el dataset sintètic i entrena."""
    if not config.DB_PATH.exists():
        from . import synth
        tables = synth.generate()
        synth.save(tables)
        db.load_synthetic(tables)
        demo.apply_scenario()  # mala ratxa guionitzada de P001 (abans del backfill de prediccions)
        demo.apply_trend_scenario()  # empitjorament gradual de P003 (alerta de tendència per al metge)
    db.init_db()
    if not config.MODEL_PATH.exists():
        train_population().save()
    if not uhthoff.MODEL_PATH.exists():  # model de pseudobrot (fenomen d'Uhthoff)
        logs = db.query_df("SELECT * FROM daily_logs")
        uhthoff.train_population(uhthoff.build_table(logs, weather_for(logs))).save(uhthoff.MODEL_PATH)
    if db.query_df("SELECT COUNT(*) AS n FROM prediction_log")["n"].iloc[0] == 0:
        # Historial de prediccions (honest) perquè la demo ja tingui "encert" acumulat
        logs = db.query_df("SELECT * FROM daily_logs")
        feedback.backfill(logs, weather_for(logs), days=30)


def train_population() -> PopulationModel:
    """Model poblacional + efecte del perfil (EDSS, comorbiditats, PHQ-2, GAD-2) sobre la fatiga de base."""
    logs = db.query_df("SELECT * FROM daily_logs")
    return PopulationModel.train(build_training_table(logs, weather_for(logs)), profiles=db.patient_profiles())


def weather_for(logs: pd.DataFrame) -> pd.DataFrame:
    dates = pd.to_datetime(logs["date"]).dt.date
    return get_weather(min(dates) - timedelta(days=4), max(dates) + timedelta(days=1))


@lru_cache(maxsize=1)
def population() -> PopulationModel:
    return PopulationModel.load()


# Columnes de daily_logs que entren als models (la resta, p. ex. perceived_triggers, no hi compten)
_KEY_COLS = ["date", "fatigue", "sleep_hours", "stress", "activity", "symptoms", "new_symptom_over_24h"]


def _logs_key(logs: pd.DataFrame) -> str:
    """Empremta del contingut dels registres (per a la clau de la caché dels models).

    Canvia si canvia QUALSEVOL valor, encara que el nombre de dies i l'última data siguin els mateixos:
    tornar a registrar el mateix dia (INSERT OR REPLACE) o el demo_reset que reescriu l'escenari.
    """
    if logs.empty:
        return ""
    cols = [c for c in _KEY_COLS if c in logs.columns]
    df = logs.sort_values("date")[cols].astype(str)
    h = pd.util.hash_pandas_object(df, index=False).to_numpy()
    return hashlib.blake2b(h.tobytes(), digest_size=12).hexdigest()


def _model_key(patient_id: str, logs: pd.DataFrame) -> tuple:
    """Arguments de personal_model / uhthoff_model per a aquests registres (ja filtrats per as_of si cal).

    Inclou el perfil: si la persona l'actualitza, el model personal es torna a calcular.
    """
    profile_key = tuple(db.patient_profile(patient_id).values())
    return patient_id, len(logs), str(logs["date"].max()) if len(logs) else "", _logs_key(logs), profile_key


@lru_cache(maxsize=256)
def personal_model(patient_id: str, n_logs: int, last_date: str, logs_key: str,
                   profile_key: tuple = ()) -> PersonalModel:
    """Es re-entrena automàticament quan canvien els registres o el perfil (clau de la caché: _model_key).

    Només fa servir registres fins a last_date: així el mode demo (?as_of=) no veu dades del futur.
    El perfil ajusta el punt de partida (sobretot útil els primers dies).
    """
    profile = db.patient_profile(patient_id)
    logs = db.query_df("SELECT * FROM daily_logs WHERE patient_id = ? AND date <= ?", (patient_id, last_date))
    if len(logs) < 2:
        return PersonalModel.train(population(), pd.DataFrame(), profile=profile)
    table = build_training_table(logs, weather_for(logs))
    return PersonalModel.train(population(), table, profile=profile)


@lru_cache(maxsize=1)
def uhthoff_population() -> PopulationModel:
    return uhthoff.load_population()


@lru_cache(maxsize=256)
def uhthoff_model(patient_id: str, n_logs: int, last_date: str, logs_key: str,
                  profile_key: tuple = ()) -> PersonalModel:
    """Model personal de pseudobrot (mateixa idea que personal_model, també fins a last_date)."""
    logs = db.query_df("SELECT * FROM daily_logs WHERE patient_id = ? AND date <= ?", (patient_id, last_date))
    if len(logs) < 2:
        return uhthoff.personal(uhthoff_population(), pd.DataFrame())
    return uhthoff.personal(uhthoff_population(), uhthoff.build_table(logs, weather_for(logs)))


@lru_cache(maxsize=512)
def _trend_cached(patient_id: str, window: int, logs_key: tuple, today: date) -> dict:
    """Alerta de canvi de tendència (app/trend.py). logs_key canvia si canvia qualsevol registre.

    today forma part de la clau: si la persona deixa de registrar, l'alerta caduca (trend.STALE_DAYS).
    """
    logs = db.query_df("SELECT * FROM daily_logs WHERE patient_id = ? ORDER BY date", (patient_id,))
    if len(logs) < 2:
        return trend.detect(logs, pd.DataFrame(), population(), window=window)  # "encara no hi ha prou dades"
    return trend.detect(logs, weather_for(logs), population(), window=window, now=today)


def trend_for(patient_id: str, window: int = 21) -> dict:
    """Mateix dict que trend.detect; en caché per pacient i estat dels seus registres (~40 ms la primera vegada)."""
    k = db.query_df(
        "SELECT COUNT(*) AS n, MAX(date) AS last, SUM(fatigue) AS f, SUM(sleep_hours) AS s, SUM(stress) AS st,"
        " SUM(activity) AS a FROM daily_logs WHERE patient_id = ?", (patient_id,)).iloc[0]
    key = tuple(None if pd.isna(v) else (str(v) if i == 1 else round(float(v), 2)) for i, v in enumerate(k))
    return copy.deepcopy(_trend_cached(patient_id, int(window), key, date.today()))


@app.on_event("startup")
def _startup() -> None:
    bootstrap()
    # La llista del metge calcula l'alerta de tendència de cada pacient: l'escalfem en segon pla
    threading.Thread(target=_warm_trend_cache, daemon=True).start()


def _warm_trend_cache() -> None:
    try:
        for pid in db.query_df("SELECT patient_id FROM consents WHERE share_with_clinician = 1")["patient_id"]:
            trend_for(pid)
    except Exception as exc:  # només és una optimització
        print(f"[trend] no s'ha pogut escalfar la caché: {exc}")


# ---------------------------------------------------------------- esquemes
class DailyLogIn(BaseModel):
    date: dt.date = Field(default_factory=dt.date.today)
    fatigue: int = Field(ge=0, le=10, description="0 = gens, 10 = extrema")
    sleep_hours: float = Field(ge=0, le=14)
    stress: int = Field(ge=0, le=10)
    activity: int = Field(ge=0, le=10)
    symptoms: list[str] = []
    new_symptom_over_24h: bool = False
    # "Què creus que t'ha afectat avui?" (no entra al model: es compara amb el que aprèn)
    perceived_triggers: list[Literal["calor", "son", "estres", "activitat", "canvi_temps", "altres"]] = []


class ExpenseIn(BaseModel):
    date: dt.date = Field(default_factory=dt.date.today)
    category: Literal["fisioterapia", "desplacaments", "adaptacions", "material", "cures_informals", "altres"]
    amount_eur: float | None = Field(default=None, ge=0)
    hours: float | None = Field(default=None, ge=0, description="Només per a cures_informals")
    description: str = ""
    # Qui l'afegeix: la persona des de l'app o el metge (es guarda a expenses.source: 'pacient' / 'metge')
    added_by: Literal["patient", "clinician"] = "patient"


class AidIn(BaseModel):
    aid_type: Literal["dependencia", "discapacitat", "altres"] = "dependencia"
    request_date: dt.date
    resolution_date: dt.date | None = None
    monthly_amount_eur: float | None = None


class ProfileIn(BaseModel):
    """Perfil (opcional): ajusta les prediccions des del primer dia (veure docs/DADES.md)."""
    edss: float | None = Field(None, ge=0, le=10, description="Discapacitat (EDSS), normalment la posa l'equip")
    comorbidities: int | None = Field(None, ge=0, le=20, description="Nombre d'altres malalties cròniques")
    phq2: int | None = Field(None, ge=0, le=6, description="Cribratge d'ànim PHQ-2 (2 preguntes, 0-3 cadascuna)")
    gad2: int | None = Field(None, ge=0, le=6, description="Cribratge d'ansietat GAD-2 (2 preguntes, 0-3 cadascuna)")


class ConsentIn(BaseModel):
    personal_use: bool = True
    share_with_clinician: bool = False
    research_anonymized: bool = False
    environmental_location: bool = True


# ---------------------------------------------------------------- utilitats
def _require_patient(patient_id: str) -> dict:
    df = db.query_df("SELECT * FROM patients WHERE patient_id = ?", (patient_id,))
    if df.empty:
        raise HTTPException(404, f"Pacient {patient_id} no trobat")
    return df.iloc[0].to_dict()


def _consent(patient_id: str) -> dict:
    df = db.query_df("SELECT * FROM consents WHERE patient_id = ?", (patient_id,))
    if df.empty:
        return ConsentIn().model_dump()
    row = df.iloc[0].to_dict()
    return {k: bool(row[k]) for k in ConsentIn.model_fields}


def _require_clinician_consent(patient_id: str, viewer: str) -> None:
    """El metge només hi accedeix si la persona ha consentit compartir dades amb l'equip clínic."""
    if viewer == "clinician" and not _consent(patient_id)["share_with_clinician"]:
        raise HTTPException(403, "La persona no ha donat consentiment per compartir dades amb l'equip clínic")


def _records(df: pd.DataFrame) -> list[dict]:
    """DataFrame -> llista de dicts JSON-segura (NaN -> null)."""
    return df.astype(object).where(df.notna(), None).to_dict(orient="records")


def _clinical_alert(logs: pd.DataFrame, today: date | None = None) -> dict | None:
    """Límit clínic: un símptoma nou que dura >24 h pot ser un brot real -> no predim, derivem."""
    today = today or date.today()
    recent = logs[pd.to_datetime(logs["date"]).dt.date >= today - timedelta(days=2)]
    if (recent["new_symptom_over_24h"] == 1).any():
        return {
            "type": "possible_brot",
            "message": "Has indicat un símptoma nou que dura més de 24 hores. Això pot ser un brot i "
                       "no és una cosa que l'app pugui valorar: contacta amb el teu equip d'EM.",
        }
    return None


def _streak(dates: list[str], today: date) -> int:
    have = {date.fromisoformat(d) for d in dates}
    d = today if today in have else today - timedelta(days=1)
    n = 0
    while d in have:
        n += 1
        d -= timedelta(days=1)
    return n


# ---------------------------------------------------------------- endpoints
@app.get("/health")
def health():
    return {"status": "ok"}


@app.get("/patients/{patient_id}")
def get_patient(patient_id: str):
    p = _require_patient(patient_id)
    logs = db.query_df("SELECT date FROM daily_logs WHERE patient_id = ?", (patient_id,))
    return {**p, "n_logs": len(logs), "streak_days": _streak(logs["date"].tolist(), date.today())}


def _profile_response(patient_id: str) -> dict:
    prof = db.patient_profile(patient_id)
    notes = []
    if prof["phq2"] is not None and prof["phq2"] >= 3:
        notes.append("Les teves respostes sobre l'ànim indiquen que potser estàs passant una època difícil. "
                     "Val la pena comentar-ho amb el teu equip d'EM: té tractament i també ajuda amb la fatiga.")
    if prof["gad2"] is not None and prof["gad2"] >= 3:
        notes.append("Les teves respostes sobre l'ansietat són altes. En pots parlar amb el teu equip d'EM.")
    model = personal_model(*_model_key(patient_id, db.query_df(
        "SELECT * FROM daily_logs WHERE patient_id = ? ORDER BY date", (patient_id,))))
    complete = all(v is not None for v in prof.values())
    return {**prof, "complete": complete,
            "baseline_shift": round(model.profile_offset, 3),
            "notes": notes,
            "message": ("El teu perfil ajusta les prediccions des del primer dia; amb els teus registres, "
                        "el model aprèn el teu propi nivell i el perfil hi pesa cada cop menys.")}


@app.get("/patients/{patient_id}/profile")
def get_profile(patient_id: str, viewer: Literal["patient", "clinician"] = "patient"):
    """Perfil del pacient (EDSS, comorbiditats, PHQ-2, GAD-2). El metge el veu si hi ha consentiment."""
    _require_patient(patient_id)
    _require_clinician_consent(patient_id, viewer)
    return _profile_response(patient_id)


@app.put("/patients/{patient_id}/profile")
def set_profile(patient_id: str, p: ProfileIn):
    """Desa el perfil. Només s'actualitzen els camps enviats (els que són null es deixen com estaven)."""
    _require_patient(patient_id)
    fields = {k: v for k, v in p.model_dump().items() if v is not None}
    if fields:
        sets = ", ".join(f"{k} = ?" for k in fields)
        db.execute(f"UPDATE patients SET {sets} WHERE patient_id = ?", (*fields.values(), patient_id))
    return _profile_response(patient_id)


@app.post("/patients/{patient_id}/logs")
def add_log(patient_id: str, log: DailyLogIn):
    """Registre diari (<30 s a l'app). Si ja n'hi ha un aquell dia, el substitueix."""
    _require_patient(patient_id)
    db.execute(
        "INSERT OR REPLACE INTO daily_logs (patient_id, date, fatigue, sleep_hours, stress, activity, symptoms,"
        " new_symptom_over_24h, perceived_triggers) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
        (patient_id, log.date.isoformat(), log.fatigue, log.sleep_hours, log.stress, log.activity,
         ",".join(log.symptoms), int(log.new_symptom_over_24h), ",".join(log.perceived_triggers)),
    )
    dates = db.query_df("SELECT date FROM daily_logs WHERE patient_id = ?", (patient_id,))["date"].tolist()
    n = len(dates)
    return {
        "saved": True,
        "streak_days": _streak(dates, date.today()),
        "total_logs": n,
        # Gamificació: el teu registre fa el model més teu
        "model_personalization_pct": min(100, round(100 * n / 60)),
        "message": "Gràcies! Cada registre fa que la predicció s'assembli més a tu.",
        # "Ahir et vam dir... i com t'has trobat?" (null si no hi havia predicció per a avui)
        "feedback": feedback.feedback_for_log(patient_id, log.date.isoformat(), log.fatigue),
    }


@app.get("/patients/{patient_id}/logs")
def list_logs(patient_id: str, days: int = 30):
    _require_patient(patient_id)
    since = (date.today() - timedelta(days=days)).isoformat()
    df = db.query_df("SELECT * FROM daily_logs WHERE patient_id = ? AND date >= ? ORDER BY date",
                     (patient_id, since))
    return _records(df)


@app.get("/patients/{patient_id}/prediction/tomorrow")
def predict_tomorrow(
    patient_id: str,
    sleep_tonight: float | None = Query(None, ge=0, le=14, description="Simulador: hores de son previstes aquesta nit"),
    activity_today: int | None = Query(None, ge=0, le=10, description="Simulador: activitat d'avui (0-10)"),
    stress_today: int | None = Query(None, ge=0, le=10, description="Simulador: estrès d'avui (0-10)"),
    viewer: Literal["patient", "clinician"] = "patient",
):
    """Risc de fatiga alta demà + motius + escenaris "I si...?" (sense caixes negres).

    Sense paràmetres: suposa el son habitual de la persona aquesta nit.
    Amb paràmetres: funciona com a simulador per planificar el dia.
    viewer=clinician: cal consentiment i no es guarda a prediction_log (no altera el feedback de la persona).
    """
    _require_patient(patient_id)
    _require_clinician_consent(patient_id, viewer)
    logs = db.query_df("SELECT * FROM daily_logs WHERE patient_id = ? ORDER BY date", (patient_id,))
    if logs.empty:
        raise HTTPException(409, "Encara no hi ha cap registre. Fes el registre d'avui per obtenir la predicció.")

    alert = _clinical_alert(logs)
    if alert:
        return {"prediction": None, "clinical_alert": alert}

    last = logs.iloc[-1].to_dict()
    w = tomorrow_forecast().sort_values("date").reset_index(drop=True)
    today, tomorrow = date.today(), date.today() + timedelta(days=1)
    w_today = w[w["date"] == today].iloc[0].to_dict()
    w_tomorrow = w[w["date"] == tomorrow].iloc[0].to_dict()
    last3 = w[(w["date"] < tomorrow) & (w["date"] >= tomorrow - timedelta(days=3))]["tmax"].tolist()
    usual_sleep = round(float(logs["sleep_hours"].tail(30).median()) * 2) / 2  # son habitual (arrodonit a 0,5 h)
    row = build_prediction_row(last, w_today, w_tomorrow, last3,
                               sleep_tonight=sleep_tonight if sleep_tonight is not None else usual_sleep)
    overrides = {k: float(v) for k, v in {"activity": activity_today, "stress": stress_today}.items() if v is not None}
    if overrides:
        row = _with(row, **overrides)

    mkey = _model_key(patient_id, logs)
    model = personal_model(*mkey)
    # Si l'últim registre no és d'avui, els motius personals no poden dir "avui"
    result = explain(model, row, log_is_today=str(last["date"]) == today.isoformat())
    result["what_if"] = what_if(model, row)
    if sleep_tonight is None and not overrides and viewer == "patient":  # només la predicció "oficial", no les simulacions
        feedback.record_prediction(patient_id, tomorrow.isoformat(), result["probability"], result["risk_level"],
                                   [r["text"] for r in result["reasons"]], result["personalization_days"])
    return {
        "date": tomorrow.isoformat(),
        "based_on_log_date": last["date"],
        "prediction": result,
        # Risc de pseudobrot (fenomen d'Uhthoff): empitjorament temporal amb la calor (<24 h)
        "pseudobrot": uhthoff.predict(uhthoff_model(*mkey), row),
        "weather_tomorrow": {k: (round(w_tomorrow[k], 1) if k != "source" else w_tomorrow[k])
                             for k in ["tmax", "tmin", "humidity", "pressure", "daylight_h", "source"]},
        "assumptions": {
            "sleep_tonight": row["sleep_tonight"],
            "sleep_tonight_is_usual": sleep_tonight is None,
            "activity_today": row["activity"],
            "stress_today": row["stress"],
        },
        "clinical_alert": None,
        "disclaimer": "Orientatiu. No substitueix el criteri del teu equip clínic.",
    }


@app.get("/patients/{patient_id}/prediction/week")
def predict_week_endpoint(
    patient_id: str,
    days: int = Query(7, ge=1, le=7),
    as_of: dt.date | None = Query(None, description="Mode demo: fes com si avui fos aquesta data "
                                                     "(meteo històrica real), p. ex. 2026-07-10"),
    viewer: Literal["patient", "clinician"] = "patient",
):
    """Semàfor dels propers dies amb la previsió meteo real, per planificar la setmana.

    Demà es calcula amb el registre d'avui; la resta de dies, amb el dia habitual de la persona.
    viewer=clinician: cal consentiment (403 si no n'hi ha).
    """
    _require_patient(patient_id)
    _require_clinician_consent(patient_id, viewer)
    logs = db.query_df("SELECT * FROM daily_logs WHERE patient_id = ? ORDER BY date", (patient_id,))
    if as_of is not None:
        logs = logs[pd.to_datetime(logs["date"]).dt.date <= as_of]
    if logs.empty:
        raise HTTPException(409, "Encara no hi ha cap registre. Fes el registre d'avui per obtenir la predicció.")
    alert = _clinical_alert(logs, today=as_of)
    if alert:
        return {"days": [], "clinical_alert": alert}
    mkey = _model_key(patient_id, logs)
    model = personal_model(*mkey)
    model_u = uhthoff_model(*mkey)
    if as_of is None:
        weather = tomorrow_forecast(days_ahead=days)
    else:
        weather = get_weather(as_of - timedelta(days=3), as_of + timedelta(days=days))
    result = predict_week(model, logs, weather, days=days, today=as_of, uhthoff_model=model_u)
    return {**result, "as_of": (as_of or date.today()).isoformat(), "demo_mode": as_of is not None,
            "clinical_alert": None,
            "disclaimer": "Orientatiu. Els dies llunyans depenen de la previsió meteo, que és menys fiable."}


@app.get("/patients/{patient_id}/triggers")
def triggers(patient_id: str, viewer: Literal["patient", "clinician"] = "patient"):
    """Els teus desencadenants: com t'afecta cada factor, comparat amb la mitjana."""
    _require_patient(patient_id)
    _require_clinician_consent(patient_id, viewer)
    logs = db.query_df("SELECT * FROM daily_logs WHERE patient_id = ? ORDER BY date", (patient_id,))
    model = personal_model(*_model_key(patient_id, logs))
    return {"personalization_days": model.n_days, "triggers": model.sensitivities()}


@app.get("/patients/{patient_id}/accuracy")
def accuracy(patient_id: str, days: int = Query(30, ge=1, le=365)):
    """Com encerta l'app amb aquesta persona: prediccions guardades vs com s'ha sentit."""
    _require_patient(patient_id)
    return feedback.accuracy(patient_id, days=days)


@app.get("/patients/{patient_id}/perceived-triggers")
def perceived_triggers(patient_id: str):
    """El que la persona creu que l'afecta vs el que diuen les seves dades (no entra al model)."""
    _require_patient(patient_id)
    logs = db.query_df("SELECT * FROM daily_logs WHERE patient_id = ? ORDER BY date", (patient_id,))
    model = personal_model(*_model_key(patient_id, logs))
    return perceived.compare(logs, model.sensitivities())


@app.get("/patients/{patient_id}/trend")
def trend_endpoint(
    patient_id: str,
    viewer: Literal["patient", "clinician"] = "patient",
    window: int = Query(21, ge=7, le=56, description="Dies de la finestra que es compara (per defecte, 3 setmanes)"),
):
    """Canvi de tendència: les últimes setmanes, et trobes pitjor del que esperaria el teu model?

    Compara els dies dolents observats amb els que el model personal (entrenat només amb els dies
    d'ABANS de la finestra) espera pel temps, el son, l'estrès i l'activitat (CUSUM dels residus).
    Nivells: consultar / observar / cap. No és un diagnòstic. viewer=clinician: cal consentiment.
    """
    _require_patient(patient_id)
    _require_clinician_consent(patient_id, viewer)
    return trend_for(patient_id, window)


@app.get("/patients/{patient_id}/expenses")
def list_expenses(patient_id: str):
    _require_patient(patient_id)
    return _records(db.query_df("SELECT * FROM expenses WHERE patient_id = ? ORDER BY date DESC",
                                (patient_id,)))


@app.post("/patients/{patient_id}/expenses")
def add_expense(patient_id: str, e: ExpenseIn):
    _require_patient(patient_id)
    _require_clinician_consent(patient_id, e.added_by)
    amount = e.amount_eur
    if e.category == "cures_informals" and amount is None:
        if e.hours is None:
            raise HTTPException(422, "Per a cures informals cal indicar hores o import")
        amount = e.hours * config.INFORMAL_CARE_EUR_PER_HOUR
    if amount is None:
        raise HTTPException(422, "Cal indicar l'import")
    new_id = db.execute(
        "INSERT INTO expenses (patient_id, date, category, amount_eur, hours, description, source)"
        " VALUES (?, ?, ?, ?, ?, ?, ?)",
        (patient_id, e.date.isoformat(), e.category, round(amount, 2), e.hours, e.description,
         "metge" if e.added_by == "clinician" else "pacient"),
    )
    return {"id": new_id, "amount_eur": round(amount, 2)}


@app.get("/patients/{patient_id}/aid")
def get_aid(patient_id: str):
    _require_patient(patient_id)
    return _records(db.query_df("SELECT * FROM aid_applications WHERE patient_id = ? ORDER BY request_date",
                                (patient_id,)))


@app.post("/patients/{patient_id}/aid")
def add_aid(patient_id: str, a: AidIn):
    _require_patient(patient_id)
    new_id = db.execute(
        "INSERT INTO aid_applications (patient_id, aid_type, request_date, resolution_date, monthly_amount_eur)"
        " VALUES (?, ?, ?, ?, ?)",
        (patient_id, a.aid_type, a.request_date.isoformat(),
         a.resolution_date.isoformat() if a.resolution_date else None, a.monthly_amount_eur),
    )
    return {"id": new_id}


def _hidden_cost_for(patient_id: str) -> dict:
    exp = db.query_df("SELECT * FROM expenses WHERE patient_id = ?", (patient_id,))
    aids = db.query_df("SELECT * FROM aid_applications WHERE patient_id = ? ORDER BY request_date DESC",
                       (patient_id,))
    aid = aids.iloc[0].to_dict() if len(aids) else None
    return cost.hidden_cost(exp, aid)


@app.get("/patients/{patient_id}/hidden-cost")
def hidden_cost(patient_id: str, viewer: Literal["patient", "clinician"] = "patient"):
    """Cost assumit de la pròpia butxaca abans que arribi l'ajut."""
    _require_patient(patient_id)
    _require_clinician_consent(patient_id, viewer)
    return _hidden_cost_for(patient_id)


@app.get("/patients/{patient_id}/consent")
def get_consent(patient_id: str, viewer: Literal["patient", "clinician"] = "patient"):
    _require_patient(patient_id)
    _require_clinician_consent(patient_id, viewer)
    return _consent(patient_id)


@app.put("/patients/{patient_id}/consent")
def set_consent(patient_id: str, c: ConsentIn):
    _require_patient(patient_id)
    db.execute(
        "INSERT OR REPLACE INTO consents (patient_id, personal_use, share_with_clinician, research_anonymized,"
        " environmental_location, updated_at) VALUES (?, ?, ?, ?, ?, datetime('now'))",
        (patient_id, int(c.personal_use), int(c.share_with_clinician), int(c.research_anonymized),
         int(c.environmental_location)),
    )
    return _consent(patient_id)


@app.get("/patients/{patient_id}/clinician-summary")
def clinician_summary(patient_id: str, days: int = Query(90, ge=1, le=730),
                      viewer: Literal["patient", "clinician"] = "clinician"):
    """Resum per a la consulta. El metge només el veu si la persona ho ha consentit.

    Transparència: la persona sempre pot veure el seu propi resum (viewer=patient), el mateix que veu el metge.
    """
    _require_patient(patient_id)
    if viewer == "clinician" and not _consent(patient_id)["share_with_clinician"]:
        raise HTTPException(403, "La persona no ha donat consentiment per compartir dades amb l'equip clínic")
    since = (date.today() - timedelta(days=days - 1)).isoformat()   # exactament `days` dies, avui inclòs
    logs = db.query_df("SELECT * FROM daily_logs WHERE patient_id = ? AND date >= ? ORDER BY date",
                       (patient_id, since))
    weekly = []
    if len(logs):
        l = logs.assign(week=pd.to_datetime(logs["date"]).dt.to_period("W").astype(str))
        weekly = (l.groupby("week")[["fatigue", "sleep_hours", "stress", "activity"]].mean().round(1)
                  .reset_index().to_dict(orient="records"))
    symptoms = logs["symptoms"].fillna("").str.split(",").explode()
    return {
        "period_days": days,
        "n_logs": len(logs),
        "adherence_pct": round(100 * len(logs) / days, 1),
        "high_fatigue_days": int((logs["fatigue"] >= config.HIGH_FATIGUE_THRESHOLD).sum()) if len(logs) else 0,
        "weekly": weekly,
        "symptom_counts": symptoms[symptoms != ""].value_counts().to_dict(),
        "triggers": triggers(patient_id)["triggers"],
        "perceived_vs_model": perceived_triggers(patient_id),
        "accuracy": feedback.accuracy(patient_id, days=30),
        # Canvi de tendència de les últimes 3 setmanes (el mateix que GET /patients/{id}/trend)
        "trend": trend_for(patient_id),
    }


@app.get("/model/learning-curve")
def learning_curve():
    """Com millora l'encert amb els dies de registre (per a la gamificació i el pitch).

    Es genera amb: python -m scripts.learning_curve
    """
    path = config.DATA_DIR / "learning_curve.json"
    if not path.exists():
        raise HTTPException(404, "Encara no s'ha calculat: executa python -m scripts.learning_curve")
    return json.loads(path.read_text())


@app.get("/research/cost-summary")
def research_cost_summary():
    """Mètrica agregada i anònima per a polítiques públiques (només amb consentiment)."""
    ids = db.query_df("SELECT patient_id FROM consents WHERE research_anonymized = 1")["patient_id"].tolist()
    return cost.aggregate([_hidden_cost_for(pid) for pid in ids])


# ---------------------------------------------------------------- visor de dades + export per a IA externa
from .routes_data import router as data_router  # noqa: E402  (ia-oriol, tasques 11-12)

app.include_router(data_router)
