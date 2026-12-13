"""API del perfil: GET/PUT /patients/{id}/profile (BD temporal, meteo sintètica)."""
from datetime import date, timedelta

import pytest
from fastapi.testclient import TestClient

from app import config, db, main, synth
from app.features import build_training_table
from app.model import PopulationModel
from app.weather import synthetic_weather


@pytest.fixture
def client(tmp_path, monkeypatch):
    monkeypatch.setattr(config, "DB_PATH", tmp_path / "t.db")
    monkeypatch.setattr(config, "WEATHER_CACHE", tmp_path / "weather_cache.csv")
    db.init_db()
    yesterday = date.today() - timedelta(days=1)
    weather = synthetic_weather(yesterday - timedelta(days=100), date.today() + timedelta(days=8))
    tables = synth.generate(n_patients=4, n_days=60, end=yesterday, weather=weather)
    db.load_synthetic(tables, seed_consents=False)
    monkeypatch.setattr(main, "weather_for", lambda logs: weather)
    pop = PopulationModel.train(build_training_table(tables["daily_logs"], weather), profiles=db.patient_profiles())
    monkeypatch.setattr(main, "population", lambda: pop)
    main.personal_model.cache_clear()
    yield TestClient(main.app)
    main.personal_model.cache_clear()


def test_get_and_put_profile(client):
    r = client.get("/patients/P001/profile")
    assert r.status_code == 200, r.text
    body = r.json()
    assert {"edss", "comorbidities", "phq2", "gad2", "complete", "baseline_shift", "notes", "message"} <= set(body)
    r = client.put("/patients/P001/profile", json={"phq2": 5, "gad2": 4, "comorbidities": 2})
    assert r.status_code == 200
    body = r.json()
    assert body["phq2"] == 5 and body["gad2"] == 4 and body["comorbidities"] == 2
    assert len(body["notes"]) == 2  # ànim i ansietat alts -> suggeriment de parlar-ne amb l'equip
    # Camps no enviats es mantenen
    r = client.put("/patients/P001/profile", json={"comorbidities": 0})
    assert r.json()["phq2"] == 5 and r.json()["comorbidities"] == 0


def test_profile_changes_prediction_cache(client):
    before = client.get("/patients/P001/profile").json()["baseline_shift"]
    client.put("/patients/P001/profile", json={"phq2": 6, "gad2": 6})
    after = client.get("/patients/P001/profile").json()["baseline_shift"]
    assert after > before


def test_profile_validation_and_consent(client):
    assert client.put("/patients/P001/profile", json={"phq2": 9}).status_code == 422
    assert client.get("/patients/P999/profile").status_code == 404
    client.put("/patients/P001/consent", json={"share_with_clinician": False})
    assert client.get("/patients/P001/profile?viewer=clinician").status_code == 403
