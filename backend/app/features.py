"""Construcció de variables (features) per predir la fatiga de DEMÀ.

Cada fila = el vespre del dia t. Fem servir:
  - el que la persona ha registrat avui (son, estrès, activitat, fatiga)
  - el son d'AQUESTA NIT (variable planificable: a l'entrenament el coneixem pel
    registre de demà; en directe suposem el son habitual de la persona o el que
    ella planifiqui al simulador "I si...?")
  - la meteo de demà (previsió) i la seva diferència amb avui
Objectiu: fatiga(t+1) >= HIGH_FATIGUE_THRESHOLD.

Tot són variables simples i amb significat clínic, perquè cada predicció
es pugui explicar en paraules ("Pujada de 8 °C", "Poc son").
"""
from __future__ import annotations

from datetime import timedelta

import numpy as np
import pandas as pd

from . import config

HEAT_BASE_C = 24.0  # a partir d'aquí comptem "calor"

FEATURES = [
    "heat",            # graus de tmax de demà per sobre de 24 °C
    "temp_jump",       # canvi brusc de tmax avui -> demà (més enllà de 3 °C)
    "cold_drop",       # baixada sobtada respecte als darrers 3 dies (primers freds)
    "humidity",        # humitat mitjana de demà (%)
    "pressure_change", # canvi de pressió avui -> demà (hPa)
    "daylight",        # hores de llum de demà
    "sleep_deficit",   # hores per sota de 7 h la nit passada
    "sleep_tonight_deficit",  # hores per sota de 7 h aquesta nit (planificable)
    "stress",          # estrès d'avui (0-10)
    "overexertion",    # activitat d'avui per sobre de 6 (sobreesforç)
    "fatigue_today",   # fatiga d'avui (0-10)
]


def weather_features(weather: pd.DataFrame) -> pd.DataFrame:
    """Per a cada data d (= demà), variables de meteo relatives al dia anterior."""
    cols = ["tmax", "tmin", "humidity", "pressure", "daylight_h"]
    w = weather.sort_values("date").set_index("date")[cols].astype(float)
    full = pd.date_range(min(w.index), max(w.index), freq="D").date
    w = w.reindex(full).interpolate(limit_direction="both")
    out = pd.DataFrame(index=w.index)
    out["tmax"] = w["tmax"]
    out["tmax_prev"] = w["tmax"].shift(1)
    out["heat"] = np.clip(w["tmax"] - HEAT_BASE_C, 0, None)
    out["temp_delta"] = w["tmax"] - w["tmax"].shift(1)
    out["temp_jump"] = np.clip(out["temp_delta"].abs() - 3, 0, None)
    prev3 = w["tmax"].shift(1).rolling(3, min_periods=1).mean()
    out["cold_drop"] = np.clip(prev3 - w["tmax"] - 4, 0, None)
    out["humidity"] = w["humidity"]
    out["pressure_change"] = w["pressure"] - w["pressure"].shift(1)
    out["daylight"] = w["daylight_h"]
    return out.dropna()


def personal_features(log_today: pd.Series | dict) -> dict:
    return {
        "sleep_deficit": max(0.0, 7.0 - float(log_today["sleep_hours"])),
        "stress": float(log_today["stress"]),
        "overexertion": max(0.0, float(log_today["activity"]) - 6.0),
        "fatigue_today": float(log_today["fatigue"]),
    }


def build_training_table(logs: pd.DataFrame, weather: pd.DataFrame) -> pd.DataFrame:
    """Una fila per (pacient, dia t) amb registre a t i a t+1."""
    wf = weather_features(weather)
    logs = logs.copy()
    logs["date"] = pd.to_datetime(logs["date"]).dt.date
    nxt = logs[["patient_id", "date", "fatigue", "sleep_hours"]].copy()
    nxt["date"] = nxt["date"] - timedelta(days=1)  # el registre de demà, alineat amb avui
    # el son que es registra demà és el d'aquesta nit
    nxt = nxt.rename(columns={"fatigue": "fatigue_tomorrow", "sleep_hours": "sleep_tonight"})
    df = logs.merge(nxt, on=["patient_id", "date"], how="inner")

    pf = pd.DataFrame([personal_features(r) for _, r in df.iterrows()], index=df.index,
                      columns=["sleep_deficit", "stress", "overexertion", "fatigue_today"])  # columnes encara que sigui buida
    df = pd.concat([df[["patient_id", "date", "fatigue_tomorrow", "sleep_hours", "sleep_tonight", "activity"]], pf],
                   axis=1)
    df["sleep_tonight_deficit"] = np.clip(7.0 - df["sleep_tonight"], 0, None)
    df["target_date"] = df["date"] + timedelta(days=1)
    # rename_axis(None): l'índex de wf es diu "date"; si df és buit (cap parell de dies consecutius),
    # pandas el confon amb la columna "date" ("both an index level and a column label")
    df = df.merge(wf.drop(columns=["tmax_prev"]).rename_axis(None), left_on="target_date", right_index=True,
                  how="inner")
    df["y"] = (df["fatigue_tomorrow"] >= config.HIGH_FATIGUE_THRESHOLD).astype(int)
    return df.sort_values(["patient_id", "date"]).reset_index(drop=True)


def build_prediction_row(log_today: dict, weather_today: dict, weather_tomorrow: dict,
                         tmax_last3: list[float], sleep_tonight: float) -> dict:
    """Fila de features per a la predicció en directe (avui -> demà).

    sleep_tonight: hores que la persona preveu dormir aquesta nit
    (per defecte, el seu son habitual).
    """
    tmax_t, tmax_n = float(weather_today["tmax"]), float(weather_tomorrow["tmax"])
    prev3 = float(np.mean(tmax_last3)) if tmax_last3 else tmax_t
    row = {
        "heat": max(0.0, tmax_n - HEAT_BASE_C),
        "temp_jump": max(0.0, abs(tmax_n - tmax_t) - 3),
        "cold_drop": max(0.0, prev3 - tmax_n - 4),
        "humidity": float(weather_tomorrow["humidity"]),
        "pressure_change": float(weather_tomorrow["pressure"]) - float(weather_today["pressure"]),
        "daylight": float(weather_tomorrow["daylight_h"]),
        # dades crues per redactar les explicacions
        "tmax": tmax_n,
        "temp_delta": tmax_n - tmax_t,
        "sleep_hours": float(log_today["sleep_hours"]),
        "activity": float(log_today["activity"]),
        "sleep_tonight": float(sleep_tonight),
        "sleep_tonight_deficit": max(0.0, 7.0 - float(sleep_tonight)),
    }
    row.update(personal_features(log_today))
    return row


def with_assumed_sleep(table: pd.DataFrame, hours: float) -> pd.DataFrame:
    """Còpia de la taula suposant que AQUESTA NIT es dorm `hours` hores.

    A l'avaluació "en ús real" ho fem servir perquè l'app no sap quant dormirà
    la persona: suposa el seu son habitual (com fa predict_tomorrow).
    """
    out = table.copy()
    out["sleep_tonight"] = hours
    out["sleep_tonight_deficit"] = max(0.0, 7.0 - hours)
    return out
