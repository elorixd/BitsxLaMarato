"""Tests de la vista del metge (viewer=clinician) i de l'autoria de les despeses.

BD temporal (config.DB_PATH apunta a tmp_path) i meteo sintètica: no toca data/app.db ni internet.
"""
from datetime import date, timedelta

import pytest
from fastapi.testclient import TestClient

from app import config, db, main, synth
from app.weather import synthetic_weather

MSG = "La persona no ha donat consentiment per compartir dades amb l'equip clínic"


@pytest.fixture
def client(tmp_path, monkeypatch):
    monkeypatch.setattr(config, "DB_PATH", tmp_path / "t.db")
    monkeypatch.setattr(config, "WEATHER_CACHE", tmp_path / "weather_cache.csv")
    db.init_db()
    yesterday = date.today() - timedelta(days=1)
    weather = synthetic_weather(yesterday - timedelta(days=90), date.today() + timedelta(days=8))
    tables = synth.generate(n_patients=2, n_days=60, end=yesterday, weather=weather)
    db.load_synthetic(tables, seed_consents=False)
    db.execute("UPDATE daily_logs SET new_symptom_over_24h = 0")  # sense alerta clínica
    # Sense internet: la meteo surt del clima sintètic
    monkeypatch.setattr(main, "weather_for", lambda logs: weather)
    monkeypatch.setattr(main, "tomorrow_forecast", lambda *a, **k: synthetic_weather(
        date.today() - timedelta(days=3), date.today() + timedelta(days=k.get("days_ahead", 1))).assign(
        source="synthetic"))
    main.personal_model.cache_clear()
    main.uhthoff_model.cache_clear()
    yield TestClient(main.app)  # sense "with": no s'executa el bootstrap de l'arrencada
    main.personal_model.cache_clear()
    main.uhthoff_model.cache_clear()


def _set_share(c, pid, share):
    r = c.put(f"/patients/{pid}/consent", json={"share_with_clinician": share})
    assert r.status_code == 200 and r.json()["share_with_clinician"] is share


EXP = {"category": "fisioterapia", "amount_eur": 40, "description": "Sessió"}


def _sources(c, pid):
    return {e["id"]: e["source"] for e in c.get(f"/patients/{pid}/expenses").json()}


def test_patient_expense_source_pacient(client):
    r = client.post("/patients/P001/expenses", json=EXP)
    assert r.status_code == 200
    assert _sources(client, "P001")[r.json()["id"]] == "pacient"


def test_clinician_expense_with_consent(client):
    _set_share(client, "P001", True)
    r = client.post("/patients/P001/expenses", json=EXP | {"added_by": "clinician"})
    assert r.status_code == 200
    assert _sources(client, "P001")[r.json()["id"]] == "metge"


def test_clinician_expense_without_consent(client):
    _set_share(client, "P001", False)
    n = len(client.get("/patients/P001/expenses").json())
    r = client.post("/patients/P001/expenses", json=EXP | {"added_by": "clinician"})
    assert r.status_code == 403 and r.json()["detail"] == MSG
    assert len(client.get("/patients/P001/expenses").json()) == n


def test_expense_invalid_added_by(client):
    assert client.post("/patients/P001/expenses", json=EXP | {"added_by": "altres"}).status_code == 422


def test_legacy_app_source_migrated(client):
    db.execute("INSERT INTO expenses (patient_id, date, category, amount_eur, source)"
               " VALUES ('P001', '2025-01-01', 'material', 10, 'app')")
    db.init_db()
    db.init_db()  # idempotent
    df = db.query_df("SELECT source, COUNT(*) AS n FROM expenses GROUP BY source")
    assert "app" not in set(df["source"])
    assert db.query_df("SELECT source FROM expenses WHERE date = '2025-01-01'")["source"].tolist() == ["pacient"]


@pytest.mark.parametrize("path", ["triggers", "hidden-cost", "consent"])
def test_read_endpoints_viewer(client, path):
    _set_share(client, "P001", False)
    url = f"/patients/P001/{path}"
    assert client.get(url).status_code == 200                       # per defecte: la persona
    assert client.get(url, params={"viewer": "patient"}).status_code == 200
    r = client.get(url, params={"viewer": "clinician"})
    assert r.status_code == 403 and r.json()["detail"] == MSG
    _set_share(client, "P001", True)
    assert client.get(url, params={"viewer": "clinician"}).status_code == 200


def _n_log():
    return int(db.query_df("SELECT COUNT(*) AS n FROM prediction_log")["n"].iloc[0])


def test_prediction_clinician_no_consent(client):
    _set_share(client, "P001", False)
    r = client.get("/patients/P001/prediction/tomorrow", params={"viewer": "clinician"})
    assert r.status_code == 403 and r.json()["detail"] == MSG
    assert _n_log() == 0


def test_prediction_clinician_does_not_log(client):
    _set_share(client, "P001", True)
    r = client.get("/patients/P001/prediction/tomorrow", params={"viewer": "clinician"})
    assert r.status_code == 200, r.text
    body = r.json()
    assert body["prediction"] is not None and body["clinical_alert"] is None
    assert _n_log() == 0  # el metge mirant no altera el feedback de la persona

    # La persona (per defecte) sí que la desa, i la resposta és la mateixa
    r2 = client.get("/patients/P001/prediction/tomorrow")
    assert r2.status_code == 200
    assert _n_log() == 1
    assert r2.json()["prediction"]["probability"] == body["prediction"]["probability"]
    tomorrow = (date.today() + timedelta(days=1)).isoformat()
    assert db.query_df("SELECT target_date FROM prediction_log")["target_date"].tolist() == [tomorrow]
