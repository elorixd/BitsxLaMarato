"""Què creu la persona que l'afecta vs. què ha après el seu model personal.

Al registre diari la persona pot marcar "Què creus que t'ha afectat avui?"
(daily_logs.perceived_triggers, claus separades per comes). Aquestes dades NO
entren al model: les COMPAREM amb les sensibilitats apreses
(PersonalModel.sensitivities()) per generar missatges per al pacient i el metge:

- coincideix   : la persona ho marca sovint i el model també hi veu efecte
- infravalorat : el model hi veu efecte però la persona ho marca poc (< OFTEN_PCT dels dies dolents)
- sobrevalorat : la persona ho marca sovint però el model no hi veu gaire efecte
- poc_rellevant: ni una cosa ni l'altra
"""
from __future__ import annotations

import pandas as pd

from . import config

# clau: (etiqueta, factors del model). Si n'hi ha diversos, s'agafa el multiplicador més alt.
TRIGGERS: dict[str, tuple[str, list[str]]] = {
    "calor": ("Calor", ["heat"]),
    "son": ("Dormir poc", ["sleep_deficit", "sleep_tonight_deficit"]),
    "estres": ("Estrès", ["stress"]),
    "activitat": ("Massa activitat", ["overexertion"]),
    "canvi_temps": ("Canvis de temps", ["temp_jump", "cold_drop"]),
    "altres": ("Altres", []),
}

# Dia dolent per a aquesta comparació: fatiga >= 6 (= HIGH_FATIGUE_THRESHOLD - 1). És el mateix
# llindar a partir del qual l'app (i el generador sintètic) pregunta pels desencadenants: una mica
# més baix que el del model per tenir prou dies per comparar.
BAD_DAY_THRESHOLD = config.HIGH_FATIGUE_THRESHOLD - 1

OFTEN_PCT = 30.0  # "ho marca sovint": >= 30% dels dies dolents
RARELY_PCT = 10.0  # "gairebé mai": < 10% dels dies dolents (entre 10% i 30% donem el % exacte)
STRONG_EFFECT = 1.5  # el model hi veu efecte clar: multiplica el risc x1,5 o més
WEAK_EFFECT = 1.5  # per sota d'això, l'efecte és feble (mateix llindar que STRONG_EFFECT: no hi ha zona grisa)

# Frases en català (amb article / forma de nom)
_NOUN = {
    "calor": "la calor",
    "son": "la falta de son",
    "estres": "l'estrès",
    "activitat": "l'excés d'activitat",
    "canvi_temps": "els canvis de temps",
}
_PLURAL = {"canvi_temps"}
_ORDER = {"infravalorat": 0, "sobrevalorat": 1, "coincideix": 2}


def parse(text: str | None) -> list[str]:
    """'calor, estres,xyz' -> ['calor', 'estres']. Robust a None/NaN/buit; sense duplicats."""
    if text is None or not isinstance(text, str):
        return []
    out = []
    for t in text.split(","):
        t = t.strip().lower()
        if t in TRIGGERS and t not in out:
            out.append(t)
    return out


def _fmt_mult(x: float) -> str:
    return f"x{x:.1f}".replace(".", ",")


def _sentence(item: dict) -> str:
    key, agree = item["trigger"], item["agreement"]
    noun = _NOUN[key]
    afecta = "t'afecten" if key in _PLURAL else "t'afecta"
    if agree == "infravalorat":
        pron = "els assenyales" if key in _PLURAL else "l'assenyales"
        if item.get("risk_usual") is not None:
            effect = f"el teu risc passa del {100 * item['risk_usual']:.0f}% al {100 * item['risk_with_change']:.0f}%"
        else:
            effect = f"{_fmt_mult(item['model_odds_multiplier'])} el risc"
        pct = float(item.get("perceived_pct") or 0.0)
        if pct <= 0:
            freq = f"no {pron} mai"
        elif pct < RARELY_PCT:
            freq = f"gairebé mai {pron} ({pct:.0f}% dels dies dolents)"
        else:
            freq = f"només {pron} el {pct:.0f}% dels dies dolents"
        return f"Les teves dades diuen que {noun} {afecta} força ({effect}), però {freq}."
    if agree == "sobrevalorat":
        hi = "hi tenen" if key in _PLURAL else "hi té"
        return (f"Sovint assenyales {noun} ({item['perceived_pct']:.0f}% dels dies dolents), "
                f"però a les teves dades no {hi} gaire efecte en com et trobes l'endemà.")
    return f"Coincidim: {noun} {afecta} i tu també ho notes."


def compare(logs: pd.DataFrame, sensitivities: list[dict], min_days: int = 5) -> dict:
    """Compara els desencadenants marcats els dies dolents amb les sensibilitats del model personal.

    logs: columnes fatigue, perceived_triggers (d'UNA persona).
    sensitivities: sortida de PersonalModel.sensitivities().
    """
    if logs is None or len(logs) == 0 or "fatigue" not in logs:
        bad = pd.DataFrame(columns=["fatigue", "perceived_triggers"])
    else:
        bad = logs[pd.to_numeric(logs["fatigue"], errors="coerce") >= BAD_DAY_THRESHOLD]
    col = bad["perceived_triggers"] if "perceived_triggers" in bad else pd.Series([], dtype=object)
    ticked = [parse(t) for t in col]
    n_bad = int(len(bad))
    with_triggers = [t for t in ticked if t]
    n_with = len(with_triggers)

    mult = {s["factor"]: float(s["odds_multiplier"]) for s in sensitivities or []}
    risk = {s["factor"]: (s.get("risk_usual"), s.get("risk_with_change")) for s in sensitivities or []}
    items = []
    for key, (label, factors) in TRIGGERS.items():
        # % sobre els dies dolents en què la persona ha marcat algun xip (si no respon, no compta com a "no")
        pct = 100.0 * sum(key in t for t in with_triggers) / n_with if n_with else 0.0
        found = [f for f in factors if f in mult]
        top = max(found, key=lambda f: mult[f]) if found else None
        m = mult[top] if top else None
        if key == "altres" or m is None:
            agreement = "poc_rellevant"
        elif pct >= OFTEN_PCT and m >= STRONG_EFFECT:
            agreement = "coincideix"
        elif m >= STRONG_EFFECT:
            agreement = "infravalorat"
        elif pct >= OFTEN_PCT and m < WEAK_EFFECT:
            agreement = "sobrevalorat"
        else:
            agreement = "poc_rellevant"
        items.append({
            "trigger": key,
            "label": label,
            "perceived_pct": round(pct, 1),
            "model_odds_multiplier": round(m, 2) if m is not None else None,
            "risk_usual": risk[top][0] if top else None,
            "risk_with_change": risk[top][1] if top else None,
            "agreement": agreement,
        })
    items.sort(key=lambda i: -(i["model_odds_multiplier"] or 0.0))

    enough = n_with >= min_days
    if not enough:
        insights = ["Encara no hi ha prou dies per comparar el que notes amb les teves dades. "
                    "Continua marcant què creus que t'ha afectat els dies dolents."]
    else:
        ranked = [i for i in items if i["agreement"] in _ORDER]
        # dins de cada classe: primer el que més pesa (efecte del model o, si sobrevalorat, el % marcat)
        ranked.sort(key=lambda i: (_ORDER[i["agreement"]],
                                   -(i["perceived_pct"] if i["agreement"] == "sobrevalorat"
                                     else i["model_odds_multiplier"] or 0.0)))
        insights = [_sentence(i) for i in ranked[:3]]
    return {
        "n_bad_days": n_bad,
        "n_days_with_triggers": int(n_with),
        "items": items,
        "insights": insights,
        "enough_data": bool(enough),
    }
