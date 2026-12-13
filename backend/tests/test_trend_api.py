"""Tests de l'API de l'alerta de canvi de tendència (/trend, clinician-summary, /clinician/patients).

BD temporal (config.DB_PATH apunta a tmp_path) i meteo sintètica: no toca data/app.db ni internet.
"""
from datetime import date, timedelta

import pytest
from fastapi.testclient import TestClient

from app import config, db, main, synth
from app.features import build_training_table
from app.model import PopulationModel
from app.weather import synthetic_weather

MSG = "La persona no ha donat consentiment per compartir dades amb l'equip clínic"
FIELDS = {"alert", "level", "days_worse", "expected_bad_days", "excess_bad_days", "since", "window_days",
          "series", "message"}


@pytest.fixture
def client(tmp_path, monkeypatch):
    monkeypatch.setattr(config, "DB_PATH", tmp_path / "t.db")
    monkeypatch.setattr(config, "WEATHER_CACHE", tmp_path / "weather_cache.csv")
    db.init_db()
    yesterday = date.today() - timedelta(days=1)
    weather = synthetic_weather(yesterday - timedelta(days=160), date.today() + timedelta(days=8))
    tables = synth.generate(n_patients=2, n_days=120, end=yesterday, weather=weather)
    db.load_synthetic(tables, seed_consents=False)
    db.execute("UPDATE daily_logs SET new_symptom_over_24h = 0")  # sense brots: cas "normal"
    # Dies dolents normals (sense mala ratxa) per tenir un punt de partida tranquil
    db.execute("UPDATE daily_logs SET fatigue = MIN(fatigue, 6)")
    monkeypatch.setattr(main, "weather_for", lambda logs: weather)
    pop = PopulationModel.train(build_training_table(tables["daily_logs"], weather))
    monkeypatch.setattr(main, "population", lambda: pop)  # no depèn de data/population_model.json
    main.personal_model.cache_clear()
    main._trend_cached.cache_clear()
    yield TestClient(main.app)  # sense "with": no s'executa el bootstrap de l'arrencada
    main.personal_model.cache_clear()
    main._trend_cached.cache_clear()


def _set_share(c, pid, share):
    r = c.put(f"/patients/{pid}/consent", json={"share_with_clinician": share})
    assert r.status_code == 200 and r.json()["share_with_clinician"] is share


def _worsen(pid, days=14, fatigue=9):
    """Mala ratxa al final que ni el temps, ni el son, ni l'estrès, ni l'activitat expliquen."""
    since = (date.today() - timedelta(days=days)).isoformat()
    db.execute("UPDATE daily_logs SET fatigue = ? WHERE patient_id = ? AND date >= ?", (fatigue, pid, since))


def test_trend_fields_and_calm_default(client):
    r = client.get("/patients/P001/trend")
    assert r.status_code == 200, r.text
    body = r.json()
    assert set(body) == FIELDS
    assert body["alert"] is False and body["level"] == "cap"
    assert body["window_days"] == 21 and body["message"]
    assert body["series"] and set(body["series"][0]) == {"date", "expected", "observed_high", "cusum"}


def test_trend_window_param(client):
    body = client.get("/patients/P001/trend", params={"window": 14}).json()
    assert body["window_days"] == 14 and len(body["series"]) <= 14
    assert client.get("/patients/P001/trend", params={"window": 3}).status_code == 422


def test_trend_unknown_patient(client):
    assert client.get("/patients/P999/trend").status_code == 404


def test_trend_viewer_consent(client):
    _set_share(client, "P001", False)
    assert client.get("/patients/P001/trend", params={"viewer": "patient"}).status_code == 200
    r = client.get("/patients/P001/trend", params={"viewer": "clinician"})
    assert r.status_code == 403 and r.json()["detail"] == MSG
    _set_share(client, "P001", True)
    assert client.get("/patients/P001/trend", params={"viewer": "clinician"}).status_code == 200


def test_trend_detects_worsening_and_cache_refreshes(client):
    before = client.get("/patients/P001/trend").json()
    assert before["level"] == "cap"
    _worsen("P001")  # canvia registres existents (mateix nombre de dies): la caché s'ha d'invalidar
    after = client.get("/patients/P001/trend").json()
    assert after["alert"] is True and after["level"] == "consultar"
    assert after["days_worse"] > after["expected_bad_days"]
    assert after["since"] is not None
    assert "equip" in after["message"]


def test_clinician_summary_includes_trend(client):
    _worsen("P001")
    _set_share(client, "P001", True)
    s = client.get("/patients/P001/clinician-summary", params={"viewer": "clinician"})
    assert s.status_code == 200, s.text
    t = client.get("/patients/P001/trend").json()
    assert s.json()["trend"] == t
    # transparència: la persona veu exactament el mateix
    assert client.get("/patients/P001/clinician-summary", params={"viewer": "patient"}).json()["trend"] == t


def test_clinician_patients_trend_level_first(client):
    _set_share(client, "P001", True)
    _set_share(client, "P002", True)
    _worsen("P002")
    rows = client.get("/clinician/patients").json()
    levels = {r["patient_id"]: r["trend_level"] for r in rows}
    assert levels["P002"] == "consultar"
    assert levels["P001"] in {"cap", "observar"}
    assert rows[0]["patient_id"] == "P002"  # el metge el veu primer
