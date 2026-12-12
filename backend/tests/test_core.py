"""Tests ràpids (sense internet): python -m pytest -q   (des de backend/)"""
from datetime import date, timedelta

import numpy as np
import pandas as pd
import pytest

from app import config, cost, synth
from app.features import FEATURES, build_training_table
from app.model import PersonalModel, PopulationModel, auc, explain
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
