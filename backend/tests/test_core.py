"""Tests ràpids (sense internet): python -m pytest -q   (des de backend/)"""
from datetime import date, timedelta

import numpy as np
import pandas as pd
import pytest

from app import config, cost, synth
from app.features import FEATURES, build_training_table
from app.model import PersonalModel, PopulationModel, auc, explain, what_if
from app.weather import synthetic_weather

END = date(2025, 12, 31)


@pytest.fixture(scope="module")
def tables():
    weather = synthetic_weather(END - timedelta(days=200), END)
    return synth.generate(n_patients=15, n_days=180, end=END, weather=weather) | {"weather": weather}


@pytest.fixture(scope="module")
def table(tables):
    return build_training_table(tables["daily_logs"], tables["weather"])


def test_synthetic_shapes(tables):
    logs = tables["daily_logs"]
    assert set(logs["patient_id"]) <= set(tables["patients"]["patient_id"])
    assert logs["fatigue"].between(0, 10).all()
    assert 0.05 < (logs["fatigue"] >= config.HIGH_FATIGUE_THRESHOLD).mean() < 0.6


def test_training_table(table):
    assert set(FEATURES) <= set(table.columns)
    assert not table[FEATURES].isna().any().any()
    assert set(table["y"].unique()) <= {0, 1}


def test_model_beats_chance_and_explains(table):
    pop = PopulationModel.train(table)
    assert auc(table["y"].to_numpy(), pop.predict(table)) > 0.65
    pid = table["patient_id"].iloc[0]
    pers = PersonalModel.train(pop, table[table["patient_id"] == pid])
    row = table[table["patient_id"] == pid].iloc[-1].to_dict()
    row.update(tmax=30.0, temp_delta=8.0, heat=6.0, temp_jump=5.0)
    out = explain(pers, row)
    assert 0 <= out["probability"] <= 1
    assert out["risk_level"] in {"baix", "moderat", "alt"}
    assert all("text" in r for r in out["reasons"])


def test_personal_model_starts_as_population(table):
    pop = PopulationModel.train(table)
    cold = PersonalModel.train(pop, pd.DataFrame())
    assert np.allclose(cold.w, pop.w)


def test_hidden_cost():
    exp = pd.DataFrame([
        {"date": "2025-01-10", "category": "fisioterapia", "amount_eur": 50.0, "hours": None},
        {"date": "2025-03-01", "category": "cures_informals", "amount_eur": 100.0, "hours": 10},
        {"date": "2025-12-01", "category": "material", "amount_eur": 30.0, "hours": None},
    ])
    aid = {"aid_type": "dependencia", "request_date": "2025-02-01", "resolution_date": "2025-11-01"}
    r = cost.hidden_cost(exp, aid)
    assert r["total_eur"] == 180.0
    assert r["aid"]["waiting_days"] == 273
    assert r["aid"]["out_of_pocket_during_wait_eur"] == 100.0
    assert r["aid"]["out_of_pocket_before_aid_eur"] == 150.0
    assert r["aid"]["days_beyond_legal"] == 273 - config.LEGAL_MAX_WAIT_DAYS


def test_what_if_scenarios(table):
    pop = PopulationModel.train(table)
    pid = table["patient_id"].iloc[0]
    pers = PersonalModel.train(pop, table[table["patient_id"] == pid])
    row = table[table["patient_id"] == pid].iloc[-1].to_dict()
    row.update(activity=9.0, overexertion=3.0, sleep_tonight=7.0, sleep_tonight_deficit=0.0, tmax=20.0, temp_delta=0.0)
    scenarios = what_if(pers, row)
    assert scenarios, "hi hauria d'haver almenys un escenari"
    actions = {s["action"]: s for s in scenarios}
    # Només escenaris en el sentit esperat: menys activitat / més son / menys estrès baixen el risc;
    # dormir menys / més activitat el pugen
    for s in scenarios:
        if s["action"] in {"activity_less", "sleep_more", "stress_less"}:
            assert s["delta"] < 0
        else:
            assert s["delta"] > 0
    assert all(0 <= s["probability"] <= 1 for s in scenarios)


def test_week_plan(tables, table):
    from app.week import predict_week
    pop = PopulationModel.train(table)
    pid = table["patient_id"].iloc[0]
    logs = tables["daily_logs"]
    logs = logs[logs["patient_id"] == pid].sort_values("date")
    pers = PersonalModel.train(pop, table[table["patient_id"] == pid])
    today = END - timedelta(days=10)
    res = predict_week(pers, logs[logs["date"] <= today], tables["weather"], days=7, today=today)
    assert len(res["days"]) == 7
    assert res["days"][0]["based_on"] == "registre d'avui"
    assert all(d["based_on"] == "dia habitual" for d in res["days"][1:])
    assert all(0 <= d["probability"] <= 1 for d in res["days"])
    assert len(res["best_days"]) == 2 and res["plan_message"]
