"""Tests de la incertesa de les prediccions (aproximació de Laplace)."""
import json
from datetime import date, timedelta

import numpy as np
import pandas as pd
import pytest

from app import synth
from app.features import FEATURES, build_training_table
from app.model import (PersonalModel, PopulationModel, confidence_label, confidence_message, explain,
                       fit_logistic, fit_logistic_with_cov)
from app.weather import synthetic_weather

END = date(2025, 12, 31)


@pytest.fixture(scope="module")
def table():
    weather = synthetic_weather(END - timedelta(days=200), END)
    t = synth.generate(n_patients=15, n_days=180, end=END, weather=weather)
    return build_training_table(t["daily_logs"], weather)


@pytest.fixture(scope="module")
def pop(table):
    return PopulationModel.train(table)


def _patient(table):
    pid = table["patient_id"].iloc[0]
    return table[table["patient_id"] == pid]


def test_fit_logistic_unchanged_and_cov_shape(table):
    X = np.hstack([np.ones((len(table), 1)), table[FEATURES].to_numpy(float)])
    X[:, 1:] = (X[:, 1:] - X[:, 1:].mean(0)) / (X[:, 1:].std(0) + 1e-9)
    y = table["y"].to_numpy(float)
    w = fit_logistic(X, y)
    w2, cov = fit_logistic_with_cov(X, y)
    assert np.allclose(w, w2)
    assert cov.shape == (X.shape[1], X.shape[1])
    assert np.allclose(cov, cov.T) and np.all(np.linalg.eigvalsh(cov) > 0)


def test_interval_contains_probability(pop, table):
    g = _patient(table)
    pers = PersonalModel.train(pop, g.iloc[:120])
    p, lo, hi = pers.predict_interval(g.iloc[120:])
    assert np.all(lo <= p + 1e-12) and np.all(p <= hi + 1e-12)
    assert np.all((lo >= 0) & (hi <= 1))
    assert np.allclose(p, pers.predict(g.iloc[120:]))
    # nivell més alt => interval més ample
    _, lo99, hi99 = pers.predict_interval(g.iloc[120:], level=0.99)
    assert np.all(hi99 - lo99 >= hi - lo - 1e-12)


def test_interval_narrower_with_more_data(pop, table):
    g = _patient(table)
    test_rows = g.iloc[150:]
    few = PersonalModel.train(pop, g.iloc[140:150])
    many = PersonalModel.train(pop, g.iloc[:150])
    _, lo_f, hi_f = few.predict_interval(test_rows)
    _, lo_m, hi_m = many.predict_interval(test_rows)
    assert (hi_m - lo_m).mean() < (hi_f - lo_f).mean()


def test_cold_start_has_cov_and_wider_intervals(pop, table):
    g = _patient(table)
    cold = PersonalModel.train(pop, pd.DataFrame())
    assert cold.cov is not None and cold.n_days == 0
    warm = PersonalModel.train(pop, g.iloc[:150])
    _, lo_c, hi_c = cold.predict_interval(g.iloc[150:])
    _, lo_w, hi_w = warm.predict_interval(g.iloc[150:])
    assert (hi_c - lo_c).mean() > (hi_w - lo_w).mean()
    # sense covariància poblacional també funciona (prior sol)
    old_pop = PopulationModel(pop.scaler, pop.w)
    assert PersonalModel.train(old_pop, pd.DataFrame()).cov is not None
    assert PersonalModel.train(old_pop, g.iloc[:30]).cov is not None


def test_population_cov_saved_and_old_json_loads(pop, tmp_path):
    path = tmp_path / "pop.json"
    pop.save(path)
    loaded = PopulationModel.load(path)
    assert loaded.cov is not None and np.allclose(loaded.cov, pop.cov)

    d = json.loads(path.read_text())
    del d["cov"]
    old = tmp_path / "old.json"
    old.write_text(json.dumps(d))
    loaded_old = PopulationModel.load(old)
    assert loaded_old.cov is None and np.allclose(loaded_old.w, pop.w)


def test_explain_includes_interval_and_confidence(pop, table):
    g = _patient(table)
    pers = PersonalModel.train(pop, g)
    out = explain(pers, g.iloc[-1].to_dict())
    assert out["interval"]["level"] == 0.9
    assert out["interval"]["low"] <= out["probability"] <= out["interval"]["high"]
    assert out["confidence"]["label"] in {"alta", "mitjana", "baixa"}
    assert out["confidence"]["message"].startswith("Confiança")
    # model sense covariància: claus presents però buides
    no_cov = PersonalModel(pop, pers.w, pers.n_days, pers.baseline)
    out2 = explain(no_cov, g.iloc[-1].to_dict())
    assert out2["interval"] is None and out2["confidence"] is None
    assert "probability" in out2 and "reasons" in out2


def test_explain_cold_start_says_low_confidence(pop, table):
    cold = PersonalModel.train(pop, pd.DataFrame())
    out = explain(cold, _patient(table).iloc[-1].to_dict())
    assert out["confidence"]["label"] == "baixa"
    assert "encara t'estic coneixent (0 dies" in out["confidence"]["message"]


def test_confidence_label_thresholds():
    assert confidence_label(0.10, 5) == "baixa"      # pocs dies
    assert confidence_label(0.40, 200) == "baixa"    # interval molt ample
    assert confidence_label(0.10, 100) == "alta"
    assert confidence_label(0.10, 30) == "mitjana"   # estret però encara pocs dies
    assert confidence_label(0.25, 100) == "mitjana"
    assert confidence_message("baixa", 5).startswith("Confiança baixa: encara t'estic coneixent (5 dies")
    assert confidence_message("baixa", 200) == "Confiança baixa: és un dia poc habitual per a tu."
    assert confidence_message("alta", 200) == "Confiança alta: et coneixem bé."
    assert confidence_message("mitjana", 30) == "Confiança mitjana."
