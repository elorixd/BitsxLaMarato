"""Canvi de tendència entre visites: "et trobes pitjor del que esperaríem?"

El repte demana informació longitudinal útil per compartir amb l'equip clínic.
Aquí mirem si, durant 1-3 setmanes, la persona té més dies dolents dels que el
SEU model explica pel temps, el son, l'estrès i l'activitat. Pot ser una
progressió lenta, un brot que no ha marcat o qualsevol altra cosa: NO és un
diagnòstic, només un suggeriment amable de comentar-ho a la propera visita.

Mètode (interpretable, només numpy):
 1. Model personal entrenat NOMÉS amb dades d'abans de la finestra (honest).
 2. Per a cada dia t de la finestra: p_t = probabilitat esperada de dia dolent
    i y_t = 1 si ho ha estat. Fem servir el son real (ja el coneixem a posteriori)
    però substituïm "fatiga d'avui" pel valor habitual de la persona: si no,
    el model "explicaria" una mala ratxa amb la mateixa mala ratxa.
 3. Residu r_t = y_t - p_t i CUSUM d'un sol costat:
        S_t = max(0, S_{t-1} + r_t - k)
    k = marge de tolerància per dia; S_t >= h vol dir excés persistent.
 4. A més, demanem un mínim de dies dolents observats a la finestra.
No fem servir new_symptom_over_24h: això ja ho cobreix l'alerta clínica de main.py.

Paràmetres per defecte ajustats amb scripts/eval_trend.py.
"""
from __future__ import annotations

from datetime import date, timedelta

import numpy as np
import pandas as pd

from .features import build_training_table
from .model import PersonalModel, PopulationModel

# Ajustats amb scripts/eval_trend.py (veure docstring d'aquell script)
DEFAULT_K = 0.25        # tolerància diària (en "dies dolents" de més)
DEFAULT_H = 2.5         # llindar de CUSUM per a "consultar"
DEFAULT_H_WATCH = 1.25  # llindar per a "observar"
DEFAULT_MIN_BAD = 4     # mínim de dies dolents observats a la finestra per a "consultar"
MIN_HISTORY = 30        # dies d'història (abans de la finestra) per poder comparar

MESSAGES = {
    "consultar": ("Les últimes {weeks} setmanes t'has trobat pitjor del que esperaríem pel temps, el son i "
                  "l'activitat ({bad} dies dolents quan n'esperàvem {exp}). No vol dir res greu, però val la "
                  "pena comentar-ho amb el teu equip a la propera visita, o abans si et preocupa."),
    "observar": "Aquests dies estàs una mica pitjor del que esperaríem. Continuem observant.",
    "cap": "La teva evolució és la que esperaríem.",
    "sense_dades": "Encara no tenim prou dies registrats per comparar la teva evolució. Continua registrant!",
}


def _empty(window: int, message_key: str = "sense_dades") -> dict:
    return {"alert": False, "level": "cap", "days_worse": 0, "expected_bad_days": 0.0,
            "excess_bad_days": 0.0, "since": None, "window_days": window, "series": [],
            "message": MESSAGES[message_key]}


def expected_series(table: pd.DataFrame, pop: PopulationModel, window: int = 21, today: date | None = None,
                    min_history: int = MIN_HISTORY):
    """(dates, y, p) de la finestra (today - window, today], o None si no hi ha prou història.

    El model personal s'entrena NOMÉS amb els dies anteriors a la finestra.
    """
    if len(table) == 0:
        return None
    today = today or max(table["target_date"])
    start = today - timedelta(days=window - 1)
    hist = table[table["target_date"] < start]
    win = table[(table["target_date"] >= start) & (table["target_date"] <= today)].sort_values("target_date")
    if len(hist) < min_history or len(win) == 0:
        return None
    model = PersonalModel.train(pop, hist)
    X = win.copy()
    # "Un dia habitual teu" quant a fatiga: el model només pot explicar el residu amb factors externs
    X["fatigue_today"] = float(hist["fatigue_today"].median())
    return list(win["target_date"]), win["y"].to_numpy(float), model.predict(X)


def cusum(y: np.ndarray, p: np.ndarray, k: float = DEFAULT_K):
    """CUSUM d'un sol costat dels residus y - p. Retorna (sèrie, índex d'inici de la deriva actual o None)."""
    s, out, run_start = 0.0, [], None
    for i, r in enumerate(y - p):
        s = max(0.0, s + r - k)
        if s == 0:
            run_start = None
        elif run_start is None:
            run_start = i
        out.append(s)
    return out, (run_start if s > 0 else None)


def decide(y: np.ndarray, p: np.ndarray, k: float = DEFAULT_K, h: float = DEFAULT_H,
           h_watch: float = DEFAULT_H_WATCH, min_bad: int = DEFAULT_MIN_BAD) -> tuple[str, list, int | None]:
    series, start = cusum(y, p, k)
    s = series[-1] if series else 0.0
    bad, excess = int(y.sum()), float(y.sum() - p.sum())
    if s >= h and bad >= min_bad:
        return "consultar", series, start
    if s >= h_watch and excess > 0:
        return "observar", series, start
    return "cap", series, start


def detect_from_table(table: pd.DataFrame, pop: PopulationModel, window: int = 21, today: date | None = None,
                      k: float = DEFAULT_K, h: float = DEFAULT_H, h_watch: float = DEFAULT_H_WATCH,
                      min_bad: int = DEFAULT_MIN_BAD, min_history: int = MIN_HISTORY) -> dict:
    """Com detect(), però amb la taula de build_training_table ja feta (d'UN pacient)."""
    res = expected_series(table, pop, window, today, min_history)
    if res is None:
        return _empty(window)
    dates, y, p = res
    level, series, start = decide(y, p, k, h, h_watch, min_bad)
    bad, expected = int(y.sum()), float(p.sum())
    message = MESSAGES[level].format(weeks=max(1, round(window / 7)), bad=bad, exp=max(0, round(expected)))
    return {
        "alert": level == "consultar",
        "level": level,
        "days_worse": bad,
        "expected_bad_days": round(expected, 1),
        "excess_bad_days": round(bad - expected, 1),
        "since": dates[start].isoformat() if start is not None else None,
        "window_days": int(window),
        "series": [{"date": d.isoformat(), "expected": round(float(pi), 3), "observed_high": int(yi),
                    "cusum": round(float(ci), 3)} for d, pi, yi, ci in zip(dates, p, y, series)],
        "message": message,
    }


def detect(logs: pd.DataFrame, weather: pd.DataFrame, pop: PopulationModel, window: int = 21,
           today: date | None = None, **params) -> dict:
    """Alerta de canvi de tendència per a UN pacient.

    logs: registres diaris del pacient (columnes de daily_logs).
    weather: meteo que cobreixi les dates dels registres (p. ex. main.weather_for(logs)).
    pop: model poblacional (p. ex. main.population()).
    params: k, h, h_watch, min_bad, min_history (veure detect_from_table).
    """
    if len(logs) < 2:
        return _empty(window)
    if today is not None:
        logs = logs[pd.to_datetime(logs["date"]).dt.date <= today]
    table = build_training_table(logs, weather)
    return detect_from_table(table, pop, window=window, today=today, **params)
