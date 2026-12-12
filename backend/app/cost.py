"""Mòdul de cost ocult.

Converteix despeses + dates d'ajuts en una xifra:
  "Cost assumit de la pròpia butxaca abans que arribi l'ajut".

Mètrica per persona, agregable per a polítiques públiques.
"""
from __future__ import annotations

from datetime import date

import pandas as pd

from . import config


def _to_date(x):
    if x is None or (isinstance(x, float) and pd.isna(x)) or x == "":
        return None
    return x if isinstance(x, date) else date.fromisoformat(str(x)[:10])


def hidden_cost(expenses: pd.DataFrame, aid: dict | None, today: date | None = None) -> dict:
    """Resum del cost ocult d'una persona.

    expenses: columnes date, category, amount_eur, hours
    aid: {request_date, resolution_date (o None si encara s'espera), ...}
    """
    today = today or date.today()
    exp = expenses.copy()
    exp["date"] = exp["date"].map(_to_date)
    total = float(exp["amount_eur"].sum()) if len(exp) else 0.0
    by_cat = exp.groupby("category")["amount_eur"].sum().round(2).to_dict() if len(exp) else {}
    care_hours = float(exp.loc[exp["category"] == "cures_informals", "hours"].fillna(0).sum()) if len(exp) else 0.0

    result = {
        "total_eur": round(total, 2),
        "by_category": by_cat,
        "informal_care_hours": round(care_hours, 1),
        "informal_care_eur_per_hour": config.INFORMAL_CARE_EUR_PER_HOUR,
        "aid": None,
    }
    if not aid:
        return result

    req = _to_date(aid.get("request_date"))
    res = _to_date(aid.get("resolution_date"))
    end = res or today
    waiting_days = (end - req).days
    during_wait = exp[(exp["date"] >= req) & (exp["date"] <= end)] if len(exp) else exp
    before_aid = exp[exp["date"] <= end] if len(exp) else exp
    wait_cost = float(during_wait["amount_eur"].sum()) if len(during_wait) else 0.0
    daily_rate = wait_cost / waiting_days if waiting_days > 0 else 0.0
    beyond_legal = max(0, waiting_days - config.LEGAL_MAX_WAIT_DAYS)

    result["aid"] = {
        "aid_type": aid.get("aid_type"),
        "request_date": req.isoformat(),
        "resolution_date": res.isoformat() if res else None,
        "status": "resolt" if res else "en_espera",
        "waiting_days": waiting_days,
        "legal_max_days": config.LEGAL_MAX_WAIT_DAYS,
        "pla_cura_target_days": config.PLA_CURA_TARGET_DAYS,
        "days_beyond_legal": beyond_legal,
        "out_of_pocket_before_aid_eur": round(float(before_aid["amount_eur"].sum()) if len(before_aid) else 0.0, 2),
        "out_of_pocket_during_wait_eur": round(wait_cost, 2),
        "cost_per_waiting_day_eur": round(daily_rate, 2),
        # Estimació: què s'hauria estalviat si s'hagués resolt dins del termini legal / Pla Cura
        "cost_of_delay_beyond_legal_eur": round(daily_rate * beyond_legal, 2),
        "cost_of_delay_beyond_pla_cura_eur": round(daily_rate * max(0, waiting_days - config.PLA_CURA_TARGET_DAYS), 2),
    }
    return result


def aggregate(per_person: list[dict]) -> dict:
    """Resum agregat i anònim (només persones que han consentit recerca)."""
    with_aid = [p["aid"] for p in per_person if p.get("aid")]
    if not with_aid:
        return {"n_people": len(per_person)}
    s = pd.DataFrame(with_aid)
    return {
        "n_people": len(per_person),
        "median_waiting_days": float(s["waiting_days"].median()),
        "pct_beyond_legal": round(float((s["days_beyond_legal"] > 0).mean() * 100), 1),
        "median_out_of_pocket_during_wait_eur": round(float(s["out_of_pocket_during_wait_eur"].median()), 2),
        "total_out_of_pocket_during_wait_eur": round(float(s["out_of_pocket_during_wait_eur"].sum()), 2),
        "still_waiting": int((s["status"] == "en_espera").sum()),
    }
