"""Tests de la comparació percepció (xips del registre) vs. model personal."""
import json
from datetime import date, timedelta

import numpy as np
import pandas as pd
import pytest

from app import perceived, synth
from app.perceived import compare, parse
from app.weather import synthetic_weather

END = date(2025, 12, 31)
VALID = set(perceived.TRIGGERS)


def _sens(**mult):
    return [{"factor": f, "label": f, "odds_multiplier": m, "population_odds_multiplier": 1.0} for f, m in mult.items()]


def test_parse():
    assert parse(None) == []
    assert parse(float("nan")) == []
    assert parse(np.nan) == []
    assert parse("") == []
    assert parse(" calor , ESTRES,xyz,,calor") == ["calor", "estres"]
    assert parse("altres") == ["altres"]


def test_compare_classes_and_order():
    # 10 dies dolents amb xips: estrès 8/10, son 6/10, calor 1/10, activitat 4/10
    triggers = ["estres,son", "estres,son", "estres,son", "estres,son", "estres,son,activitat",
                "estres,son,activitat", "estres,activitat", "estres,activitat", "calor", "altres"]
    logs = pd.DataFrame({"fatigue": [8] * 10 + [2, 3], "perceived_triggers": triggers + ["calor", ""]})
    sens = _sens(heat=3.2, temp_jump=1.1, cold_drop=1.05, sleep_deficit=1.3, sleep_tonight_deficit=1.8,
                 stress=1.05, overexertion=1.3, humidity=1.0)
    out = compare(logs, sens)
    json.dumps(out)  # JSON-safe
    assert out["enough_data"] is True
    assert out["n_bad_days"] == 10 and out["n_days_with_triggers"] == 10
    by = {i["trigger"]: i for i in out["items"]}
    assert by["calor"]["agreement"] == "infravalorat" and by["calor"]["perceived_pct"] == 10.0
    assert by["estres"]["agreement"] == "sobrevalorat" and by["estres"]["perceived_pct"] == 80.0
    assert by["son"]["agreement"] == "coincideix" and by["son"]["model_odds_multiplier"] == 1.8  # max dels 2 factors
    assert by["activitat"]["agreement"] == "sobrevalorat"  # 40% i x1,3 (< 1,5): efecte feble, ho marca sovint
    assert by["canvi_temps"]["agreement"] == "poc_rellevant"
    assert by["altres"]["agreement"] == "poc_rellevant" and by["altres"]["model_odds_multiplier"] is None
    mults = [i["model_odds_multiplier"] or 0 for i in out["items"]]
    assert mults == sorted(mults, reverse=True)
    ins = out["insights"]
    assert len(ins) == 3
    assert "calor" in ins[0] and "x3,2" in ins[0]
    assert "estrès" in ins[1] and "80%" in ins[1]
    assert "activitat" in ins[2]  # segon sobrevalorat abans que "coincideix"


def test_compare_not_enough_data():
    logs = pd.DataFrame({"fatigue": [8, 9, 7, 2], "perceived_triggers": ["calor", "", None, "calor"]})
    out = compare(logs, _sens(heat=2.0))
    assert out["enough_data"] is False
    assert out["n_bad_days"] == 3 and out["n_days_with_triggers"] == 1
    assert len(out["insights"]) == 1 and out["insights"][0].startswith("Encara no hi ha prou dies")
    # sense columna ni files
    out = compare(pd.DataFrame(), [])
    assert out["enough_data"] is False and out["n_bad_days"] == 0


@pytest.fixture(scope="module")
def tables():
    weather = synthetic_weather(END - timedelta(days=220), END)
    return synth.generate(n_patients=10, n_days=200, end=END, weather=weather)


def test_synthetic_perceived_triggers(tables):
    logs, patients = tables["daily_logs"], tables["patients"]
    assert "perceived_triggers" in logs.columns
    for t in logs["perceived_triggers"]:
        assert isinstance(t, str)
        assert all(k in VALID for k in t.split(",") if k) and t == ",".join(parse(t))
    # només els dies de fatiga >= 6
    assert (logs.loc[logs["fatigue"] < 6, "perceived_triggers"] == "").all()
    assert (logs.loc[logs["fatigue"] >= 6, "perceived_triggers"] != "").mean() > 0.4
    assert set(patients["true_belief_bias"]) <= VALID | {""}
    p1 = patients.set_index("patient_id").loc["P001"]
    assert p1["true_belief_bias"] == "estres"
    out = compare(logs[logs["patient_id"] == "P001"], _sens(heat=3.0, stress=1.05))
    by = {i["trigger"]: i for i in out["items"]}
    assert out["enough_data"]
    assert by["estres"]["perceived_pct"] >= 50
    assert by["estres"]["agreement"] == "sobrevalorat"
