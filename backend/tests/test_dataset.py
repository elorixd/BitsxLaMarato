"""Tests del visor de dades i de l'export per a IA externa (sense internet).

python -m pytest -q   (des de backend/)
"""
from datetime import date, timedelta

import numpy as np
import pandas as pd
import pytest

from app import config, dataset, synth
from app.features import FEATURES, build_training_table
from app.weather import synthetic_weather

END = date(2025, 12, 31)


@pytest.fixture(scope="module")
def data():
    weather = synthetic_weather(END - timedelta(days=130), END + timedelta(days=1))
    weather["source"] = "synthetic"
    t = synth.generate(n_patients=4, n_days=120, end=END, weather=weather)
    return t["daily_logs"], weather


@pytest.fixture(scope="module")
def daily(data):
    logs, weather = data
    return dataset.build_daily_table(logs, weather)


def test_features_match_internal_model(data, daily):
    """Una IA externa ha de veure EXACTAMENT les mateixes features que el model intern."""
    logs, weather = data
    ref = build_training_table(logs, weather)
    train = daily[daily["split"] == "train"].copy()
    assert len(train) == len(ref)
    a = train.sort_values(["patient_id", "date"]).reset_index(drop=True)
    b = ref.sort_values(["patient_id", "date"]).reset_index(drop=True)
    assert (a["date"].values == b["date"].values).all()
    for f in FEATURES:
        assert np.allclose(a[f].astype(float), b[f].astype(float), atol=1e-3), f
    assert (a["high_fatigue_tomorrow"].astype(int).values == b["y"].values).all()


def test_one_predict_row_per_patient_without_label(data, daily):
    logs, _ = data
    pred = daily[daily["split"] == "predict"]
    assert set(pred["patient_id"]) == set(logs["patient_id"])
    assert pred["high_fatigue_tomorrow"].isna().all()
    assert pred["sleep_tonight_assumed"].all()
    last = pd.to_datetime(logs.groupby("patient_id")["date"].max()).dt.date
    for r in pred.itertuples():
        assert r.date == last[r.patient_id]
        assert r.target_date == r.date + timedelta(days=1)


def test_schema_covers_every_column(daily):
    names = {c["name"] for c in dataset.schema()["columns"]}
    assert set(daily.columns) <= names
    assert set(FEATURES) <= names
    origins = {c["origin"] for c in dataset.schema()["columns"]}
    assert {"pacient", "entorn", "derivat", "etiqueta"} <= origins


def test_anonymize_removes_ids_and_dates(daily):
    anon = dataset.anonymize(daily)
    assert "date" not in anon and "target_date" not in anon
    assert anon["patient_id"].str.startswith("anon-").all()
    assert not anon["patient_id"].isin(daily["patient_id"]).any()
    assert (anon["day_index"] >= 0).all()


def test_hide_environment(daily):
    hidden = dataset.hide_environment(daily)
    assert hidden["tmax_tomorrow"].isna().all() and hidden["heat"].isna().all()
    assert (hidden["fatigue"] == daily["fatigue"]).all()  # les dades del pacient es mantenen


def test_records_and_csv_are_serializable(daily):
    import json
    json.dumps(dataset.to_records(daily))
    csv = dataset.to_csv(daily)
    assert csv.splitlines()[0].startswith("patient_id,date,target_date")


def test_timeline_includes_days_without_logs(data):
    logs, weather = data
    pid = logs["patient_id"].iloc[0]
    g = logs[logs["patient_id"] == pid]
    start, end = END - timedelta(days=29), END
    days = dataset.timeline(g, weather, start, end)
    assert len(days) == 30
    assert all(d["entorn"] is not None for d in days)
    logged = {str(x)[:10] for x in g["date"]}
    for d in days:
        assert (d["pacient"] is not None) == (d["date"] in logged)
    s = dataset.summarize(days)
    assert s["n_days"] == 30 and 0 < s["n_logs"] <= 30
    assert s["high_fatigue_days"] == sum(1 for d in days if d["pacient"] and
                                         d["pacient"]["fatigue"] >= config.HIGH_FATIGUE_THRESHOLD)
