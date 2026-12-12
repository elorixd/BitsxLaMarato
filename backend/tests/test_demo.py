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
