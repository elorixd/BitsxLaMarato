"""Tests de l'alerta de canvi de tendència (app/trend.py)."""
import json
from datetime import date, timedelta

import pandas as pd
import pytest

from app import synth, trend
from app.features import build_training_table
from app.model import PopulationModel
from app.weather import synthetic_weather

END = date(2025, 12, 31)


@pytest.fixture(scope="module")
def data():
    weather = synthetic_weather(END - timedelta(days=200), END)
    tables = synth.generate(n_patients=15, n_days=180, end=END, weather=weather)
    logs = tables["daily_logs"]
    pop = PopulationModel.train(build_training_table(logs, weather))
    # pacient sense brots i amb pocs dies dolents: el cas "normal"
    flagged = set(logs.loc[logs["new_symptom_over_24h"] == 1, "patient_id"])
    rates = logs.assign(bad=logs["fatigue"] >= 7).groupby("patient_id")["bad"].mean()
    pid = rates[~rates.index.isin(flagged)].sort_values().index[0]
    return logs[logs["patient_id"] == pid].copy(), weather, pop


def _injected(logs, days=14):
    """Bloc de dies de fatiga alta al final, sense cap canvi en temps, son, estrès ni activitat."""
    out = logs.copy()
    d = pd.to_datetime(out["date"]).dt.date
    out.loc[d > END - timedelta(days=days), "fatigue"] = 9
    return out


def test_normal_period_no_alert(data):
    logs, weather, pop = data
    out = trend.detect(logs, weather, pop, today=END)
    assert out["alert"] is False
    assert out["level"] in {"cap", "observar"}
    assert out["message"]


def test_unexplained_block_alerts(data):
    logs, weather, pop = data
    out = trend.detect(_injected(logs), weather, pop, today=END)
    assert out["alert"] is True
    assert out["level"] == "consultar"
    assert out["days_worse"] >= 8
    assert out["excess_bad_days"] > 4
    assert out["since"] is not None and date.fromisoformat(out["since"]) >= END - timedelta(days=21)
    assert "equip" in out["message"] and str(out["days_worse"]) in out["message"]


def test_json_safe_and_series(data):
    logs, weather, pop = data
    out = trend.detect(_injected(logs), weather, pop, today=END)
    json.dumps(out)  # tipus natius de Python
    assert set(out) >= {"alert", "level", "days_worse", "expected_bad_days", "excess_bad_days", "since",
                        "series", "message"}
    assert out["series"] and set(out["series"][0]) == {"date", "expected", "observed_high", "cusum"}
    assert all(0 <= s["expected"] <= 1 for s in out["series"])


def test_too_little_history(data):
    logs, weather, pop = data
    out = trend.detect(logs.head(20), weather, pop)
    assert out["alert"] is False and out["level"] == "cap" and out["message"]
    json.dumps(out)


def test_messages_present():
    for key in ("consultar", "observar", "cap", "sense_dades"):
        assert trend.MESSAGES[key]
