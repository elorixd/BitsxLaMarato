"""L'escenari de demo de P001 s'escriu a la BD (substituint els dies que ja hi havia)."""
from datetime import date, timedelta

from app import db, demo


def test_apply_scenario_writes_and_replaces(tmp_path):
    p = tmp_path / "t.db"
    db.init_db(p)
    today = date(2026, 12, 12)
    d = (today - timedelta(days=10)).isoformat()
    db.execute("INSERT INTO daily_logs (patient_id, date, fatigue, sleep_hours, stress, activity)"
               " VALUES ('P001', ?, 2, 8, 2, 2)", (d,), path=p)
    n = demo.apply_scenario(today=today, path=p)
    logs = db.query_df("SELECT * FROM daily_logs WHERE patient_id = 'P001' ORDER BY date", path=p)
    assert n == len(demo.SCENARIO) == len(logs)
    bad = logs[logs["fatigue"] >= 7]
    assert len(bad) == 2 and d in set(bad["date"])


def test_aid_left_pending(tmp_path):
    p = tmp_path / "t.db"
    db.init_db(p)
    today = date(2026, 12, 12)
    demo.apply_scenario(today=today, path=p)
    aid = db.query_df("SELECT * FROM aid_applications WHERE patient_id = 'P001'", path=p)
    assert len(aid) == 1 and aid["resolution_date"].isna().all()
    assert aid["request_date"].iloc[0] == (today - timedelta(days=demo.AID_PENDING_DAYS)).isoformat()


def test_clean_test_data(tmp_path):
    p = tmp_path / "t.db"
    db.init_db(p)
    syn = tmp_path / "synthetic"
    syn.mkdir()
    (syn / "daily_logs.csv").write_text(
        "patient_id,date,fatigue,sleep_hours,stress,activity,symptoms,new_symptom_over_24h,perceived_triggers\n"
        "P001,2026-12-10,3,7.5,4,5,,0,\nP001,2026-12-11,4,7.0,5,6,,0,\n", encoding="utf-8")
    db.execute("INSERT INTO daily_logs (patient_id, date, fatigue, sleep_hours, stress, activity)"
               " VALUES ('P001', '2026-12-12', 9, 11.5, 8, 5)", path=p)   # registre de prova
    db.execute("INSERT INTO expenses (patient_id, date, category, amount_eur, source)"
               " VALUES ('P001', '2026-12-12', 'desplacaments', 50000, 'pacient')", path=p)
    db.execute("INSERT INTO expenses (patient_id, date, category, amount_eur, source)"
               " VALUES ('P001', '2026-12-01', 'fisioterapia', 60, 'sintetic')", path=p)
    out = demo.clean_test_data(path=p, synthetic_dir=syn)
    assert out == {"logs_restored": 2, "expenses_removed": 1}
    logs = db.query_df("SELECT date FROM daily_logs WHERE patient_id = 'P001'", path=p)
    assert set(logs["date"]) == {"2026-12-10", "2026-12-11"}
    exp = db.query_df("SELECT source FROM expenses WHERE patient_id = 'P001'", path=p)
    assert list(exp["source"]) == ["sintetic"]
    c = db.query_df("SELECT share_with_clinician FROM consents WHERE patient_id = 'P001'", path=p)
    assert c["share_with_clinician"].iloc[0] == 1
