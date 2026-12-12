"""Tests del model de pseudobrot (Uhthoff), sense internet."""
from datetime import date, timedelta

import numpy as np
import pytest

from app import synth, uhthoff
from app.features import FEATURES, build_training_table
from app.model import auc
from app.weather import synthetic_weather

END = date(2025, 9, 30)  # el període inclou l'estiu: hi ha d'haver pseudobrots


@pytest.fixture(scope="module")
def tables():
    weather = synthetic_weather(END - timedelta(days=220), END)
    return synth.generate(n_patients=15, n_days=200, end=END, weather=weather) | {"weather": weather}


@pytest.fixture(scope="module")
def table(tables):
    return uhthoff.build_table(tables["daily_logs"], tables["weather"])


def test_has_uhthoff():
    assert uhthoff.has_uhthoff("visio_borrosa")
    assert uhthoff.has_uhthoff("simptoma_nou,formigueig")
    assert uhthoff.has_uhthoff(" debilitat ")
    assert not uhthoff.has_uhthoff("simptoma_nou")
    assert not uhthoff.has_uhthoff("")
    assert not uhthoff.has_uhthoff(None)
    assert not uhthoff.has_uhthoff(float("nan"))


def test_build_table(tables, table):
    assert set(FEATURES) <= set(table.columns)
    assert not table[FEATURES].isna().any().any()
    assert set(table["y"].unique()) == {0, 1}
    assert 0.02 < table["y"].mean() < 0.5
    # Un dia de brot real (encara que porti un símptoma d'Uhthoff) no compta i s'elimina
    logs = tables["daily_logs"].copy()
    pid, day = table.loc[len(table) // 2, ["patient_id", "target_date"]]  # dia amb registre l'anterior
    i = logs.index[(logs["patient_id"] == pid) & (logs["date"] == day)][0]
    logs.loc[i, ["symptoms", "new_symptom_over_24h"]] = ["simptoma_nou,visio_borrosa", 1]
    t2 = uhthoff.build_table(logs, tables["weather"])
    assert not ((t2["patient_id"] == pid) & (t2["target_date"] == day)).any()
    assert len(t2) == len(table) - 1
    # La taula de fatiga sí que té aquesta fila
    base = build_training_table(logs, tables["weather"])
    assert len(base) >= len(t2) + 1

def test_model_auc_and_predict(tables, table):
    pop = uhthoff.train_population(table)
    assert auc(table["y"].to_numpy(), pop.predict(table)) > 0.7

    patients = tables["patients"]
    pid = patients[patients["true_heat_sensitive"].astype(bool)]["patient_id"].iloc[0]
    pers = uhthoff.personal(pop, table[table["patient_id"] == pid])
    row = table[table["patient_id"] == pid].iloc[-1].to_dict()
    hot = dict(row, tmax=34.0, heat=10.0, temp_delta=2.0)
    cool = dict(row, tmax=18.0, heat=0.0, temp_delta=0.0)
    out_hot, out_cool = uhthoff.predict(pers, hot), uhthoff.predict(pers, cool)
    for out in (out_hot, out_cool):
        assert set(out) >= {"probability", "risk_level", "reasons", "message", "info"}
        assert 0 <= out["probability"] <= 1
        assert out["risk_level"] in {"baix", "moderat", "alt"}
        assert out["message"] and out["info"]
        assert all(r["effect"] > 0 and r["text"] for r in out["reasons"])
    assert out_hot["probability"] > out_cool["probability"]
    assert any(r["factor"] == "heat" for r in out_hot["reasons"])
    assert out_cool["message"] == "Risc baix de pseudobrot." or out_cool["risk_level"] != "baix"


def test_cold_start_and_levels(table):
    pop = uhthoff.train_population(table)
    cold = uhthoff.personal(pop, table.iloc[0:0])
    assert np.allclose(cold.w, pop.w)
    assert uhthoff.risk_level(0.05) == "baix"
    assert uhthoff.risk_level(0.2) == "moderat"
    assert uhthoff.risk_level(0.9) == "alt"
