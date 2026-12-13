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

Paràmetres per defecte ajustats amb scripts/eval_trend.py (60 pacients sintètics x 2 anys,
~40.000 finestres de 21 dies, cada una amb el model personal entrenat només amb els dies anteriors):
  k = 0.30, h = 2.0, h_watch = 1.0, min_bad = 4
  - Progressions injectades (240; empitjorament gradual que temps/son/estrès/activitat no expliquen,
    fins a +50% de probabilitat de dia dolent en 14 dies): 65% amb "consultar" en <= 20 dies
    (mediana 15 dies des de l'inici).
  - Brots sintètics (només 18: xifra orientativa): 61% amb "consultar" en <= 14 dies (mediana 3 dies),
    sense fer servir el símptoma nou.
  - Falses alarmes: ~1,0 episodi per pacient i any (8,5% dels dies sense brot amb "consultar";
    5% dels dies en "observar"). Són ratxes de dies dolents que el model no explica (soroll i inèrcia
    de la fatiga): per això el missatge és "comenta-ho a la visita", mai un diagnòstic.
  Alternatives avaluades: més conservador (k=0.30, h=3.0) -> 0,77 episodis/any però només 33% de
  progressions; més sensible (k=0.20, h=2.0) -> 80% de progressions però 1,2 episodis/any.
"""
from __future__ import annotations

from datetime import date, timedelta

import numpy as np
import pandas as pd

from .features import build_training_table
from .model import PersonalModel, PopulationModel

# Ajustats amb scripts/eval_trend.py (resultats al docstring del mòdul)
DEFAULT_K = 0.30        # tolerància diària (en "dies dolents" de més)
DEFAULT_H = 2.0         # llindar de CUSUM per a "consultar"
DEFAULT_H_WATCH = 1.0   # llindar per a "observar"
DEFAULT_MIN_BAD = 4     # mínim de dies dolents observats a la finestra per a "consultar"
MIN_HISTORY = 30        # dies d'història (abans de la finestra) per poder comparar
STALE_DAYS = 7          # si l'últim registre és més antic que això (respecte d'avui), no valorem l'evolució

MESSAGES = {
    "consultar": ("{period} t'has trobat pitjor del que esperaríem pel temps, el son i "
                  "l'activitat ({bad} dies dolents quan n'esperàvem {exp}). No vol dir res greu, però val la "
                  "pena comentar-ho amb el teu equip a la propera visita, o abans si et preocupa."),
    "observar": "Aquests dies estàs una mica pitjor del que esperaríem. Continuem observant.",
    "cap": "La teva evolució és la que esperaríem.",
    "sense_dades": "Encara no tenim prou dies registrats per comparar la teva evolució. Continua registrant!",
    "sense_registres_recents": "Fa {days} dies que no hi ha registres: no podem valorar l'evolució.",
}


def _period(window: int) -> str:
    """"L'última setmana" / "Les últimes 3 setmanes" (inici del missatge de "consultar")."""
    weeks = max(1, round(window / 7))
    return "L'última setmana" if weeks == 1 else f"Les últimes {weeks} setmanes"


def _empty(window: int, message_key: str = "sense_dades", **fmt) -> dict:
    return {"alert": False, "level": "cap", "days_worse": 0, "expected_bad_days": 0.0,
            "excess_bad_days": 0.0, "since": None, "window_days": window, "series": [],
            "message": MESSAGES[message_key].format(**fmt)}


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
    message = MESSAGES[level].format(period=_period(window), bad=bad, exp=max(0, round(expected)))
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
           today: date | None = None, now: date | None = None, **params) -> dict:
    """Alerta de canvi de tendència per a UN pacient.

    logs: registres diaris del pacient (columnes de daily_logs).
    weather: meteo que cobreixi les dates dels registres (p. ex. main.weather_for(logs)).
    pop: model poblacional (p. ex. main.population()).
    today: final de la finestra (per defecte, l'últim registre).
    now: data real d'avui (l'API hi passa date.today()). Si l'últim registre és de fa més de STALE_DAYS
         dies, no valorem l'evolució: si no, qui deixa de registrar es quedaria amb una alerta antiga per sempre.
    params: k, h, h_watch, min_bad, min_history (veure detect_from_table).
    """
    if today is not None and len(logs):
        logs = logs[pd.to_datetime(logs["date"]).dt.date <= today]
    if len(logs) < 2:
        return _empty(window)
    if now is not None:
        gap = (now - max(pd.to_datetime(logs["date"]).dt.date)).days
        if gap > STALE_DAYS:
            return _empty(window, "sense_registres_recents", days=gap)
    table = build_training_table(logs, weather)
    return detect_from_table(table, pop, window=window, today=today, **params)
