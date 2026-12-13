"""Tests de regressió de la segona revisió (caché de models, meteo sense xarxa, tendència, textos).

BD temporal (config.DB_PATH apunta a tmp_path) i meteo sintètica / Open-Meteo simulat: no toca data/app.db
ni internet.
"""
from datetime import date, timedelta

import numpy as np
import pandas as pd
import pytest
import requests
from fastapi.testclient import TestClient

from app import config, db, main, synth, trend, weather
from app.features import FEATURES, build_training_table
from app.model import PersonalModel, PopulationModel, Scaler, describe, explain
from app.weather import get_weather, synthetic_weather, tomorrow_forecast
from app.week import predict_week


# ---------------------------------------------------------------- API amb BD temporal
@pytest.fixture
def client(tmp_path, monkeypatch):
    monkeypatch.setattr(config, "DB_PATH", tmp_path / "t.db")
    monkeypatch.setattr(config, "WEATHER_CACHE", tmp_path / "weather_cache.csv")
    db.init_db()
    yesterday = date.today() - timedelta(days=1)
    w = synthetic_weather(yesterday - timedelta(days=160), date.today() + timedelta(days=8))
    tables = synth.generate(n_patients=2, n_days=120, end=yesterday, weather=w)
    db.load_synthetic(tables, seed_consents=False)
    db.execute("UPDATE daily_logs SET new_symptom_over_24h = 0")
    db.execute("UPDATE daily_logs SET fatigue = MIN(fatigue, 6)")
    monkeypatch.setattr(main, "weather_for", lambda logs: w)
    monkeypatch.setattr(main, "tomorrow_forecast", lambda *a, **k: synthetic_weather(
        date.today() - timedelta(days=3), date.today() + timedelta(days=k.get("days_ahead", 1))).assign(
        source="synthetic"))
    pop = PopulationModel.train(build_training_table(tables["daily_logs"], w))
    monkeypatch.setattr(main, "population", lambda: pop)
    for f in (main.personal_model, main.uhthoff_model, main._trend_cached):
        f.cache_clear()
    yield TestClient(main.app)
    for f in (main.personal_model, main.uhthoff_model, main._trend_cached):
        f.cache_clear()


def _share(c, pid):
    assert c.put(f"/patients/{pid}/consent", json={"share_with_clinician": True}).status_code == 200


def _logs(pid):
    return db.query_df("SELECT * FROM daily_logs WHERE patient_id = ? ORDER BY date", (pid,))


# ---------------------------------------------------------------- 1. caché dels models personals
def test_model_cache_key_changes_with_content(client):
    """Mateix nombre de registres i mateixa última data, però contingut diferent: model nou."""
    k1 = main._model_key("P001", _logs("P001"))
    m1 = main.personal_model(*k1)
    # demo_reset / re-registre: es reescriuen dies existents (sense afegir-ne cap)
    since = (date.today() - timedelta(days=20)).isoformat()
    db.execute("UPDATE daily_logs SET fatigue = 9, stress = 9 WHERE patient_id = 'P001' AND date >= ?", (since,))
    k2 = main._model_key("P001", _logs("P001"))
    assert k1[:3] == k2[:3] and k1 != k2
    m2 = main.personal_model(*k2)
    assert m2 is not m1 and not np.allclose(m1.w, m2.w)
    assert main.personal_model(*main._model_key("P001", _logs("P001"))) is m2  # i torna a ser caché


def test_relogging_same_day_retrains(client):
    last = _logs("P001")["date"].iloc[-1]
    body = {"date": last, "fatigue": 2, "sleep_hours": 8, "stress": 1, "activity": 3}
    k1 = main._model_key("P001", _logs("P001"))
    assert client.post("/patients/P001/logs", json=body).status_code == 200
    k2 = main._model_key("P001", _logs("P001"))
    body["fatigue"] = 9  # el torna a registrar el mateix dia (INSERT OR REPLACE)
    assert client.post("/patients/P001/logs", json=body).status_code == 200
    k3 = main._model_key("P001", _logs("P001"))
    assert k1[:3] == k2[:3] == k3[:3] and len({k1, k2, k3}) == 3


def test_endpoints_using_models_still_work(client):
    _share(client, "P001")
    for url in ("/patients/P001/triggers", "/patients/P001/perceived-triggers",
                "/patients/P001/prediction/tomorrow", "/patients/P001/prediction/week",
                f"/patients/P001/prediction/week?as_of={(date.today() - timedelta(days=5)).isoformat()}"):
        r = client.get(url)
        assert r.status_code == 200, (url, r.text)


# ---------------------------------------------------------------- 2. clinician-summary days
@pytest.mark.parametrize("days", [0, -5, 731])
def test_clinician_summary_days_out_of_range(client, days):
    r = client.get("/patients/P001/clinician-summary", params={"days": days, "viewer": "patient"})
    assert r.status_code == 422


def test_clinician_summary_days_one(client):
    r = client.get("/patients/P001/clinician-summary", params={"days": 1, "viewer": "patient"})
    assert r.status_code == 200, r.text
    assert r.json()["period_days"] == 1


# ---------------------------------------------------------------- 5. tendència: registres antics
def test_trend_stale_when_no_recent_logs(client):
    since = (date.today() - timedelta(days=14)).isoformat()
    db.execute("UPDATE daily_logs SET fatigue = 9 WHERE patient_id = 'P001' AND date >= ?", (since,))
    assert client.get("/patients/P001/trend").json()["level"] == "consultar"
    # Deixa de registrar: l'últim registre és de fa 10 dies
    cut = (date.today() - timedelta(days=10)).isoformat()
    db.execute("DELETE FROM daily_logs WHERE patient_id = 'P001' AND date > ?", (cut,))
    body = client.get("/patients/P001/trend").json()
    assert body["alert"] is False and body["level"] == "cap" and body["series"] == []
    assert body["message"] == "Fa 10 dies que no hi ha registres: no podem valorar l'evolució."


def test_trend_cache_ages_with_today(client, monkeypatch):
    since = (date.today() - timedelta(days=14)).isoformat()
    db.execute("UPDATE daily_logs SET fatigue = 9 WHERE patient_id = 'P001' AND date >= ?", (since,))
    assert main.trend_for("P001")["level"] == "consultar"
    real_today = date.today()

    class Later(date):
        @classmethod
        def today(cls):
            return real_today + timedelta(days=9)

    monkeypatch.setattr(main, "date", Later)  # cap registre nou, però han passat 9 dies
    out = main.trend_for("P001")
    assert out["level"] == "cap" and out["message"].startswith("Fa 10 dies")


def test_detect_now_param():
    logs = pd.DataFrame({"date": ["2025-01-01", "2025-01-02"], "fatigue": [5, 5]})
    out = trend.detect(logs, pd.DataFrame(), None, now=date(2025, 1, 20))
    assert out["level"] == "cap" and out["message"].startswith("Fa 18 dies")


# ---------------------------------------------------------------- 6. "L'última setmana"
def test_consultar_message_one_week():
    msg = trend.MESSAGES["consultar"].format(period=trend._period(7), bad=4, exp=1)
    assert msg.startswith("L'última setmana t'has trobat pitjor")
    assert trend.MESSAGES["consultar"].format(period=trend._period(21), bad=9, exp=4).startswith(
        "Les últimes 3 setmanes t'has trobat")


# ---------------------------------------------------------------- 7. llista del metge robusta
def test_clinician_patients_survives_trend_error(client, monkeypatch):
    _share(client, "P001")
    _share(client, "P002")

    def boom(pid, window=21):
        raise ValueError("dades estranyes")

    monkeypatch.setattr(main, "trend_for", boom)
    r = client.get("/clinician/patients")
    assert r.status_code == 200, r.text
    assert {row["trend_level"] for row in r.json()} == {"cap"}


# ---------------------------------------------------------------- 9. detect amb today i <2 registres
def test_detect_today_filter_leaves_too_few_logs():
    d0 = date(2025, 3, 1)
    logs = pd.DataFrame({"date": [(d0 + timedelta(days=i)).isoformat() for i in range(5)],
                         "fatigue": [5] * 5, "sleep_hours": [7.0] * 5, "stress": [3] * 5, "activity": [4] * 5,
                         "symptoms": [""] * 5, "new_symptom_over_24h": [0] * 5})
    w = synthetic_weather(d0 - timedelta(days=5), d0 + timedelta(days=10))
    for today in (d0 - timedelta(days=1), d0):  # 0 i 1 registres després del filtre
        out = trend.detect(logs, w, None, today=today)
        assert out["level"] == "cap" and out["message"] == trend.MESSAGES["sense_dades"]


# ---------------------------------------------------------------- 10. textos si el registre no és d'avui
def _hand_model(**weights) -> PersonalModel:
    d = len(FEATURES) + 1
    w = np.zeros(d)
    w[0] = -3.0
    for f, v in weights.items():
        w[FEATURES.index(f) + 1] = v
    pop = PopulationModel(Scaler(np.zeros(d - 1), np.ones(d - 1)), w)
    return PersonalModel(pop, w.copy(), 30, {f: 0.0 for f in FEATURES})


def test_describe_past_log_texts():
    row = {"fatigue_today": 8, "activity": 9, "stress": 7, "sleep_hours": 5.5}
    assert describe("fatigue_today", row) == "Fatiga d'avui (8/10)"
    assert describe("fatigue_today", row, log_is_today=False) == "Fatiga de l'últim registre (8/10)"
    assert describe("overexertion", row, log_is_today=False) == "Molta activitat a l'últim registre (9/10)"
    assert describe("stress", row, log_is_today=False) == "Estrès de l'últim registre (7/10)"
    for f in ("fatigue_today", "overexertion", "stress", "sleep_deficit"):
        assert "avui" not in describe(f, row, log_is_today=False)
        assert "passada" not in describe(f, row, log_is_today=False)
    assert describe("heat", {"tmax": 31}, log_is_today=False) == "Calor prevista: 31 °C"  # meteo: igual


def test_explain_past_log_reasons_and_tips():
    model = _hand_model(fatigue_today=0.5, overexertion=0.6)
    row = {f: 0.0 for f in FEATURES} | {"fatigue_today": 8.0, "activity": 9.0, "overexertion": 3.0}
    today = explain(model, row)
    past = explain(model, row, log_is_today=False)
    assert "Fatiga d'avui (8/10)" in [r["text"] for r in today["reasons"]]
    assert "Fatiga de l'últim registre (8/10)" in [r["text"] for r in past["reasons"]]
    assert not any("avui" in r["text"] for r in past["reasons"])
    assert not any("Avui" in t for t in past["tips"])
    assert past["probability"] == today["probability"]


def test_week_first_day_reasons_neutral_when_log_is_old():
    model = _hand_model(fatigue_today=0.5)
    d0 = date(2025, 6, 1)
    logs = pd.DataFrame({"date": [d0 - timedelta(days=i) for i in range(30, -1, -1)],
                         "fatigue": [3] * 30 + [8], "sleep_hours": [7.0] * 31, "stress": [3] * 31,
                         "activity": [4] * 31})
    w = synthetic_weather(d0 - timedelta(days=40), d0 + timedelta(days=12))
    same_day = predict_week(model, logs, w, days=3, today=d0)
    assert "Fatiga d'avui (8/10)" in same_day["days"][0]["reasons"]
    later = predict_week(model, logs, w, days=3, today=d0 + timedelta(days=2))
    assert "Fatiga de l'últim registre (8/10)" in later["days"][0]["reasons"]
    assert not any("avui" in r for d in later["days"] for r in d["reasons"])


def test_tomorrow_reasons_neutral_when_log_is_yesterday(client):
    # Les dades acaben ahir: cap motiu pot dir "avui"
    body = client.get("/patients/P001/prediction/tomorrow").json()
    assert body["based_on_log_date"] == (date.today() - timedelta(days=1)).isoformat()
    assert not any("avui" in r["text"].lower() for r in body["prediction"]["reasons"])


# ---------------------------------------------------------------- 3, 4, 8. meteo
class FakeOpenMeteo:
    def __init__(self, offline=False, forecast_cap=None):
        self.offline, self.calls, self.forecast_cap = offline, [], forecast_cap
        self.on_archive = None

    def archive(self, start, end, lat, lon):
        self.calls.append(("archive", start, end))
        if self.offline:
            raise requests.ConnectionError("sense xarxa")
        if self.on_archive:
            self.on_archive()
        return synthetic_weather(start, end, seed=7)

    def recent(self, lat, lon, past_days=10, forecast_days=3):
        self.calls.append(("recent", past_days, forecast_days))
        if self.offline:
            raise requests.ConnectionError("sense xarxa")
        today = date.today()
        n = forecast_days if self.forecast_cap is None else min(forecast_days, self.forecast_cap)
        return synthetic_weather(today - timedelta(days=past_days), today + timedelta(days=n - 1), seed=7)


@pytest.fixture
def fake(monkeypatch, tmp_path):
    monkeypatch.setattr(config, "WEATHER_CACHE", tmp_path / "weather_cache.csv")
    monkeypatch.setattr(weather, "_forecast_cache", {})
    f = FakeOpenMeteo()
    monkeypatch.setattr(weather, "fetch_archive", f.archive)
    monkeypatch.setattr(weather, "fetch_recent_and_forecast", f.recent)
    return f


def _cache() -> pd.DataFrame:
    df = pd.read_csv(config.WEATHER_CACHE)
    df["date"] = pd.to_datetime(df["date"]).dt.date
    return df


def test_offline_memory_skips_network(fake, monkeypatch):
    get_weather(date(2025, 1, 1), date(2025, 1, 31))
    fake.offline = True
    out = get_weather(date(2025, 3, 1), date(2025, 3, 10))  # 1a fallada: prova la xarxa
    assert len(out) == 10 and (out["source"] == "synthetic").all()
    n = len(fake.calls)
    out = get_weather(date(2025, 4, 1), date(2025, 4, 5))  # en memòria: ni ho prova
    assert len(fake.calls) == n and len(out) == 5 and (out["source"] == "synthetic").all()
    assert len(get_weather(date(2025, 1, 10), date(2025, 1, 12))) == 3  # la caché real continua servint
    tomorrow_forecast()  # la previsió tampoc espera el timeout
    assert len(fake.calls) == n
    assert "synthetic" not in set(_cache()["source"])
    # Passat el temps (2 min), es torna a provar
    monkeypatch.setattr(weather, "_offline_until", 0.0)
    fake.offline = False
    out = get_weather(date(2025, 4, 1), date(2025, 4, 5))
    assert len(fake.calls) > n and (out["source"] == "open-meteo").all()


def test_forecast_days_cover_the_range(fake):
    today = date.today()
    out = get_weather(today - timedelta(days=4), today + timedelta(days=6))  # setmana amb as_of = ahir
    assert ("recent", 10, 7) in fake.calls
    assert len(out) == 11 and (out["source"] == "open-meteo").all()
    get_weather(today, today + timedelta(days=30))
    assert fake.calls[-1] == ("recent", 10, weather.FORECAST_MAX_DAYS)  # mai més de 16


def test_missing_forecast_days_filled_with_synthetic_not_cached(fake):
    fake.forecast_cap = 3  # Open-Meteo només en retorna 3 dies
    today = date.today()
    out = get_weather(today - timedelta(days=2), today + timedelta(days=6))
    assert out["date"].tolist() == [today + timedelta(days=i) for i in range(-2, 7)]
    assert (out[out["date"] <= today + timedelta(days=2)]["source"] == "open-meteo").all()
    assert (out[out["date"] > today + timedelta(days=2)]["source"] == "synthetic").all()
    assert "synthetic" not in set(_cache()["source"])


def test_unreadable_cache_is_not_overwritten(fake, monkeypatch):
    get_weather(date(2025, 1, 1), date(2025, 1, 31))
    raw = config.WEATHER_CACHE.read_bytes()
    real_read_csv = pd.read_csv

    def locked(*a, **k):
        raise PermissionError("fitxer bloquejat")

    monkeypatch.setattr(weather.pd, "read_csv", locked)
    out = get_weather(date(2025, 3, 1), date(2025, 3, 10))
    assert len(out) == 10 and (out["source"] == "open-meteo").all()
    monkeypatch.setattr(weather.pd, "read_csv", real_read_csv)
    assert config.WEATHER_CACHE.read_bytes() == raw  # no s'ha trepitjat amb només els 10 dies nous


def test_cache_write_rereads_under_lock(fake):
    """Si una altra petició amplia la caché mentre aquesta baixa dades, no se'n perden les files."""
    get_weather(date(2025, 1, 1), date(2025, 1, 31))

    def other_request():
        fake.on_archive = None
        weather._write_cache(synthetic_weather(date(2025, 6, 1), date(2025, 6, 10), seed=7).assign(
            source="open-meteo"))

    fake.on_archive = other_request
    get_weather(date(2025, 3, 1), date(2025, 3, 10))
    dates = set(_cache()["date"])
    assert date(2025, 1, 15) in dates and date(2025, 3, 5) in dates and date(2025, 6, 5) in dates
    assert len(dates) == 31 + 10 + 10
