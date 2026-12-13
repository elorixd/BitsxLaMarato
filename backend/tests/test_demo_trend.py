"""Segon escenari de demo: empitjorament gradual de P003 -> alerta de tendència "consultar".

BD temporal i meteo sintètica (sense internet). L'escenari de P001 (test_demo.py) no es toca.
"""
from datetime import date, timedelta

import pytest

from app import db, demo, synth, trend
from app.features import build_training_table
from app.model import PopulationModel
from app.weather import synthetic_weather

TODAY = date(2026, 12, 12)


@pytest.fixture
def setup(tmp_path):
    p = tmp_path / "t.db"
    weather = synthetic_weather(TODAY - timedelta(days=160), TODAY + timedelta(days=1))
    tables = synth.generate(n_patients=3, n_days=120, end=TODAY - timedelta(days=1), weather=weather)
    db.load_synthetic(tables, path=p)
    db.execute("UPDATE daily_logs SET new_symptom_over_24h = 0, fatigue = MIN(fatigue, 5)", path=p)
    pop = PopulationModel.train(build_training_table(tables["daily_logs"], weather))
    return p, weather, pop


def _logs(p, pid):
    return db.query_df("SELECT * FROM daily_logs WHERE patient_id = ? ORDER BY date", (pid,), path=p)


def test_trend_scenario_only_changes_fatigue(setup):
    p, _, _ = setup
    before = _logs(p, demo.TREND_PATIENT).set_index("date")
    n = demo.apply_trend_scenario(today=TODAY, path=p)
    after = _logs(p, demo.TREND_PATIENT).set_index("date")
    assert n == len(demo.TREND_SCENARIO)
    for days_ago, fatigue in demo.TREND_SCENARIO:
        d = (TODAY - timedelta(days=days_ago)).isoformat()
        assert after.loc[d, "fatigue"] == fatigue
        if d in before.index:  # el son, l'estrès i l'activitat són els que ja tenia
            for c in ("sleep_hours", "stress", "activity"):
                assert after.loc[d, c] == before.loc[d, c]
    # Els dies d'abans de l'escenari no canvien
    first = (TODAY - timedelta(days=max(d for d, _ in demo.TREND_SCENARIO))).isoformat()
    old = before[before.index < first]
    assert (after.loc[old.index, "fatigue"] == old["fatigue"]).all()


def test_trend_scenario_gives_consultar_and_p001_untouched(setup):
    p, weather, pop = setup
    p001 = _logs(p, "P001")
    assert trend.detect(_logs(p, demo.TREND_PATIENT), weather, pop)["level"] == "cap"
    demo.apply_trend_scenario(today=TODAY, path=p)
    out = trend.detect(_logs(p, demo.TREND_PATIENT), weather, pop)
    assert out["level"] == "consultar" and out["alert"] is True
    assert out["days_worse"] >= 8 and out["excess_bad_days"] > 3
    assert _logs(p, "P001").equals(p001)


def test_reset_trend_scenario_idempotent(setup, tmp_path):
    p, _, _ = setup
    syn = tmp_path / "synthetic"
    syn.mkdir()
    _logs(p, demo.TREND_PATIENT).to_csv(syn / "daily_logs.csv", index=False)
    db.execute("UPDATE consents SET share_with_clinician = 0 WHERE patient_id = ?", (demo.TREND_PATIENT,), path=p)
    demo.reset_trend_scenario(today=TODAY, path=p, synthetic_dir=syn)
    first = _logs(p, demo.TREND_PATIENT)
    demo.reset_trend_scenario(today=TODAY, path=p, synthetic_dir=syn)
    assert _logs(p, demo.TREND_PATIENT).equals(first)
    c = db.query_df("SELECT share_with_clinician FROM consents WHERE patient_id = ?", (demo.TREND_PATIENT,), path=p)
    assert c["share_with_clinician"].iloc[0] == 1
