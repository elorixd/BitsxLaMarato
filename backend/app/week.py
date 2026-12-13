"""Semàfor de la setmana: risc de fatiga per als propers dies, per planificar.

Per a cada dia d (demà ... d'aquí a 7 dies) necessitem "com estarà la persona
el dia anterior". Només el coneixem per a avui (el seu registre). Per als dies
següents suposem un DIA HABITUAL seu (mediana de l'últim any de registres), així
que les diferències entre dies vénen de la meteo prevista. Fem servir un any
sencer i no l'últim mes perquè, en ple estiu, l'últim mes ja està "carregat" de
calor i es comptaria dues vegades.
Ho diem clarament a la resposta (camp `based_on`).
"""
from __future__ import annotations

from datetime import date, timedelta

import pandas as pd

from .features import build_prediction_row
from . import uhthoff
from .model import PersonalModel, explain

WEEKDAYS_CA = ["dilluns", "dimarts", "dimecres", "dijous", "divendres", "dissabte", "diumenge"]
WEATHER_FACTORS = {"heat", "temp_jump", "cold_drop", "humidity", "pressure_change", "daylight"}


def usual_day(logs: pd.DataFrame) -> dict:
    """Dia habitual de la persona (mediana de l'últim any de registres)."""
    recent = logs.tail(365)
    return {
        "sleep_hours": round(float(recent["sleep_hours"].median()) * 2) / 2,
        "stress": float(recent["stress"].median()),
        "activity": float(recent["activity"].median()),
        "fatigue": float(recent["fatigue"].median()),
    }


def predict_week(model: PersonalModel, logs: pd.DataFrame, weather: pd.DataFrame,
                 days: int = 7, today: date | None = None,
                 uhthoff_model: PersonalModel | None = None) -> dict:
    today = today or date.today()
    w = weather.copy()
    w["date"] = pd.to_datetime(w["date"]).dt.date
    w = w.set_index("date").sort_index()
    usual = usual_day(logs)
    last_log = logs.iloc[-1].to_dict()
    last_date = pd.to_datetime(last_log["date"]).date()
    # Demà es calcula amb l'últim registre: diem si és el d'avui o un de més antic
    last_label = "registre d'avui" if last_date == today else f"últim registre ({last_date:%d/%m})"

    out = []
    for k in range(1, days + 1):
        d = today + timedelta(days=k)
        prev = d - timedelta(days=1)
        if d not in w.index or prev not in w.index:
            break  # no hi ha previsió tan llunyana
        if k == 1:
            state, based_on = last_log, last_label
        else:
            state, based_on = usual, "dia habitual"
        last3 = [float(w.loc[x, "tmax"]) for x in (d - timedelta(days=i) for i in (1, 2, 3)) if x in w.index]
        row = build_prediction_row(state, w.loc[prev].to_dict(), w.loc[d].to_dict(), last3,
                                   sleep_tonight=usual["sleep_hours"])
        # Només el primer dia fa servir el registre: si no és d'avui, els motius no poden dir "avui"
        e = explain(model, row, top=2, log_is_today=k > 1 or last_date == today)
        out.append({
            "date": d.isoformat(),
            "weekday": WEEKDAYS_CA[d.weekday()],
            "probability": e["probability"],
            "risk_level": e["risk_level"],
            # dies >= 2: l'estat personal és el "dia habitual", així que només té sentit explicar la meteo
            "reasons": [r["text"] for r in e["reasons"] if k == 1 or r["factor"] in WEATHER_FACTORS],
            "weather_reasons": [r["text"] for r in e["reasons"] if r["factor"] in WEATHER_FACTORS],
            "tmax": round(float(w.loc[d, "tmax"]), 1),
            "tmin": round(float(w.loc[d, "tmin"]), 1),
            "based_on": based_on,
        })
        if uhthoff_model is not None:  # risc de pseudobrot (calor) per a aquell dia
            u = uhthoff.predict(uhthoff_model, row)
            out[-1]["pseudobrot"] = {"probability": u["probability"], "risk_level": u["risk_level"]}
    return {"days": out, **plan(out)}


def plan(days: list[dict]) -> dict:
    """Recomanació de planificació en llenguatge planer."""
    if not days:
        return {"best_days": [], "risky_days": [], "plan_message": "No hi ha previsió disponible."}
    ranked = sorted(days, key=lambda d: d["probability"])
    best = [d["date"] for d in ranked[:2]]
    risky = [d for d in days if d["risk_level"] != "baix"]
    best_names = " i ".join(d["weekday"] for d in ranked[:2])
    if not risky:
        msg = f"Setmana tranquil·la: no es preveu cap dia de risc alt. Els millors dies: {best_names}."
    else:
        worst = max(risky, key=lambda d: d["probability"])
        # Primer la meteo (és el que canvia d'un dia a l'altre); si no n'hi ha, el motiu personal
        # (només el primer dia, que es calcula amb el registre: p. ex. "fatiga d'avui alta")
        why = (worst["weather_reasons"] or worst["reasons"] or ["el teu patró habitual"])[0]
        why = why[0].lower() + why[1:]
        if len(risky) == len(days):  # tota la setmana és de risc (p. ex. onada de calor)
            msg = (f"Setmana exigent: tots els dies tenen risc. El pitjor, {worst['weekday']} ({why}). "
                   f"Si has de fer alguna cosa exigent, els dies menys dolents són {best_names}; "
                   "planifica pauses i descans.")
        else:
            msg = (f"Compte {worst['weekday']} ({why}). "
                   f"Reserva les activitats exigents per a {best_names}.")
    return {"best_days": best, "risky_days": [d["date"] for d in risky], "plan_message": msg}
