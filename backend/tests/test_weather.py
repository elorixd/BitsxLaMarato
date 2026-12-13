"""Tests de la caché de meteo i del clima sintètic (sense internet: Open-Meteo simulat)."""
from datetime import date, timedelta

import pandas as pd
import pytest
import requests

from app import config, weather
from app.weather import get_weather, synthetic_weather, tomorrow_forecast


class FakeOpenMeteo:
    """Substitut d'Open-Meteo: valors "reals" (sintètics amb una altra llavor) i comptador de crides."""

    def __init__(self, offline: bool = False):
        self.offline = offline
        self.calls = []

    def _rows(self, start, end):
        df = synthetic_weather(start, end, seed=7)
        return df

    def archive(self, start, end, lat, lon):
        self.calls.append(("archive", start, end))
        if self.offline:
            raise requests.ConnectionError("sense xarxa")
        return self._rows(start, end)

    def recent(self, lat, lon, past_days=10, forecast_days=3):
        self.calls.append(("recent", past_days, forecast_days))
        if self.offline:
            raise requests.ConnectionError("sense xarxa")
        today = date.today()
        return self._rows(today - timedelta(days=past_days), today + timedelta(days=forecast_days - 1))


@pytest.fixture
def fake(monkeypatch, tmp_path):
    monkeypatch.setattr(config, "WEATHER_CACHE", tmp_path / "weather_cache.csv")
    f = FakeOpenMeteo()
    monkeypatch.setattr(weather, "fetch_archive", f.archive)
    monkeypatch.setattr(weather, "fetch_recent_and_forecast", f.recent)
    return f


def _cache() -> pd.DataFrame:
    df = pd.read_csv(config.WEATHER_CACHE)
    df["date"] = pd.to_datetime(df["date"]).dt.date
    return df


def test_cache_merges_ranges_instead_of_overwriting(fake):
    jan = get_weather(date(2025, 1, 1), date(2025, 1, 31))
    mar = get_weather(date(2025, 3, 1), date(2025, 3, 10))
    assert len(jan) == 31 and len(mar) == 10
    assert len(_cache()) == 41  # les dues peticions hi són
    n = len(fake.calls)
    again = get_weather(date(2025, 1, 5), date(2025, 1, 10))  # ja és a la caché: cap crida
    assert len(fake.calls) == n
    assert again["tmax"].tolist() == jan["tmax"].iloc[4:10].tolist()


def test_future_range_does_not_wipe_cache(fake):
    get_weather(date(2025, 1, 1), date(2025, 1, 31))
    far = date.today() + timedelta(days=60)
    out = get_weather(far, far + timedelta(days=7))  # massa lluny: Open-Meteo no en té previsió
    assert out.empty
    assert len(_cache()) == 31  # la caché no s'ha buidat
    assert len(get_weather(date(2025, 1, 1), date(2025, 1, 31))) == 31


def test_empty_cache_file_is_a_miss(fake):
    config.WEATHER_CACHE.write_text("date,tmax,tmin,tmean,humidity,pressure,daylight_h,source\n")
    out = get_weather(date(2025, 1, 1), date(2025, 1, 10))
    assert len(out) == 10 and (out["source"] == "open-meteo").all()
    config.WEATHER_CACHE.write_text("")  # fitxer totalment buit
    assert len(get_weather(date(2025, 2, 1), date(2025, 2, 3))) == 3


def test_offline_uses_cache_and_never_caches_synthetic(fake):
    get_weather(date(2025, 1, 1), date(2025, 1, 31))
    before = _cache()
    fake.offline = True
    out = get_weather(date(2025, 1, 25), date(2025, 2, 5))
    assert len(out) == 12 and out["date"].tolist() == sorted(out["date"])
    assert (out[out["date"] <= date(2025, 1, 31)]["source"] == "open-meteo").all()  # dies que ja teníem: reals
    assert (out[out["date"] > date(2025, 1, 31)]["source"] == "synthetic").all()
    after = _cache()
    assert len(after) == len(before) and "synthetic" not in set(after["source"])


def test_old_poisoned_cache_ignores_synthetic_rows(fake):
    synth = synthetic_weather(date(2025, 1, 1), date(2025, 1, 10))
    synth["source"] = "synthetic"
    synth.to_csv(config.WEATHER_CACHE, index=False)
    out = get_weather(date(2025, 1, 1), date(2025, 1, 10))
    assert fake.calls, "les files sintètiques no compten com a caché"
    assert (out["source"] == "open-meteo").all()
    assert set(_cache()["source"]) == {"open-meteo"}


def test_synthetic_weather_is_deterministic_per_date():
    a = synthetic_weather(date(2025, 6, 1), date(2025, 6, 30))
    b = synthetic_weather(date(2024, 1, 1), date(2026, 12, 31))
    b = b[b["date"].isin(set(a["date"]))].reset_index(drop=True)
    pd.testing.assert_frame_equal(a, b)
    # valors plausibles per a Barcelona i sense deriva de la pressió
    assert 980 < b["pressure"].min() and b["pressure"].max() < 1050


def test_tomorrow_forecast_is_cached(fake, monkeypatch):
    monkeypatch.setattr(weather, "_forecast_cache", {})
    a = tomorrow_forecast()
    b = tomorrow_forecast()
    assert len(fake.calls) == 1
    pd.testing.assert_frame_equal(a, b)
    a.loc[0, "tmax"] = -99  # el que retorna és una còpia: no pot espatllar la caché
    assert tomorrow_forecast().loc[0, "tmax"] != -99
    tomorrow_forecast(days_ahead=7)  # una altra clau
    assert len(fake.calls) == 2


def test_offline_forecast_falls_back_quickly(monkeypatch):
    monkeypatch.setattr(weather, "_forecast_cache", {})
    seen = {}

    def fake_get(url, params=None, timeout=None):
        seen["timeout"] = timeout
        raise requests.ConnectionError("sense xarxa")

    monkeypatch.setattr(weather.requests, "get", fake_get)
    df = tomorrow_forecast()
    assert (df["source"] == "synthetic").all()
    assert date.today() + timedelta(days=1) in set(df["date"])
    assert seen["timeout"] == weather.TIMEOUT and max(weather.TIMEOUT) <= 5
