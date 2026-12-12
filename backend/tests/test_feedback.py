"""Tests del cercle "Ahir et vam dir... i com t'has trobat?" (BD temporal, sense internet)."""
from datetime import date, timedelta

import pytest

from app import db, feedback, synth
from app.weather import synthetic_weather

END = date(2025, 12, 31)


@pytest.fixture
def dbp(tmp_path):
    p = tmp_path / "t.db"
    db.init_db(p)
    return p


def _pred(p, level):
    return {"probability": p, "risk_level": level, "reasons": ["Calor prevista: 31 °C"]}


@pytest.mark.parametrize("p,level,fatigue,outcome,hit", [
    (0.72, "alt", 8, "encert_dolent", True),
    (0.12, "baix", 3, "encert_bo", True),
    (0.65, "alt", 4, "fals_alarma", False),
    (0.20, "baix", 8, "no_previst", False),
])
def test_compare_outcomes(p, level, fatigue, outcome, hit):
    out = feedback.compare(_pred(p, level), fatigue)
    assert out["outcome"] == outcome
    assert out["hit"] is hit
    assert f"{round(p * 100)}%" in out["message"]
    assert f"{fatigue}/10" in out["message"]
    assert out["actual_high_fatigue"] is (fatigue >= 7)
    assert out["predicted_reasons"] == ["Calor prevista: 31 °C"]


def test_record_and_feedback_round_trip(dbp):
    assert feedback.feedback_for_log("P001", "2025-06-02", 8, path=dbp) is None
    feedback.record_prediction("P001", "2025-06-02", 0.72, "alt", ["Calor prevista: 31 °C"], 40,
                               made_on="2025-06-01", path=dbp)
    out = feedback.feedback_for_log("P001", "2025-06-02", 8, path=dbp)
    assert out["outcome"] == "encert_dolent"
    assert out["predicted_reasons"] == ["Calor prevista: 31 °C"]
    # upsert: substitueix la predicció del mateix dia
    feedback.record_prediction("P001", "2025-06-02", 0.10, "baix", [], 41, path=dbp)
    assert feedback.feedback_for_log("P001", "2025-06-02", 8, path=dbp)["outcome"] == "no_previst"


def test_accuracy_hand_made(dbp):
    cases = [  # (dia, prob, fatiga) -> encerts: sí, sí, no, no
        ("2025-06-10", 0.8, 8),
        ("2025-06-11", 0.1, 2),
        ("2025-06-12", 0.6, 3),
        ("2025-06-13", 0.2, 9),
    ]
    for d, p, f in cases:
        feedback.record_prediction("P001", d, p, "alt" if p >= 0.6 else "baix", [], 10, path=dbp)
        db.execute("INSERT INTO daily_logs (patient_id, date, fatigue, sleep_hours, stress, activity)"
                   " VALUES (?, ?, ?, 7, 3, 3)", ("P001", d, f), path=dbp)
    # una predicció fora de la finestra i una sense registre no compten
    feedback.record_prediction("P001", "2025-04-01", 0.9, "alt", [], 10, path=dbp)
    feedback.record_prediction("P001", "2025-06-14", 0.9, "alt", [], 10, path=dbp)

    acc = feedback.accuracy("P001", days=30, today="2025-06-14", path=dbp)
    assert acc["n_days"] == 4 and acc["hits"] == 2 and acc["hit_rate"] == 0.5
    brier = ((0.8 - 1) ** 2 + 0.1 ** 2 + 0.6 ** 2 + (0.2 - 1) ** 2) / 4
    assert acc["brier"] == round(brier, 3)
    assert [d["date"] for d in acc["days"]] == [c[0] for c in cases]
    assert [d["hit"] for d in acc["days"]] == [True, True, False, False]
    assert f"{acc['hits']} de {acc['n_days']} dies" in acc["message"]


def test_accuracy_empty(dbp):
    acc = feedback.accuracy("P001", today="2025-06-14", path=dbp)
    assert acc["n_days"] == 0 and acc["days"] == []
    assert acc["message"] == "Encara no hi ha prou dies per saber com encerta l'app amb tu."


def test_backfill_honest_track_record(dbp):
    weather = synthetic_weather(END - timedelta(days=200), END)
    tables = synth.generate(n_patients=8, n_days=150, end=END, weather=weather)
    db.load_synthetic(tables, path=dbp)
    logs = db.query_df("SELECT * FROM daily_logs", path=dbp)
    n = feedback.backfill(logs, weather, days=20, path=dbp)
    assert n > 0
    preds = db.query_df("SELECT * FROM prediction_log", path=dbp)
    assert len(preds) == n
    assert preds["probability"].between(0, 1).all()
    assert (preds["made_on"] < preds["target_date"]).all()

    pid = preds["patient_id"].iloc[0]
    last = max(preds.loc[preds["patient_id"] == pid, "target_date"])
    acc = feedback.accuracy(pid, days=30, today=last, path=dbp)
    assert acc["n_days"] > 0
    assert acc["hit_rate"] > 0.5
