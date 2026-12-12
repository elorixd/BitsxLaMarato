"""Dades meteorològiques reals d'Open-Meteo (gratis, sense API key).

- Històric: archive-api.open-meteo.com
- Últims dies + previsió: api.open-meteo.com/v1/forecast

Si no hi ha internet, es genera un clima sintètic de Barcelona perquè la
demo no es quedi penjada.
"""
from __future__ import annotations

from datetime import date, timedelta

import numpy as np
import pandas as pd
import requests

from . import config

DAILY_VARS = [
    "temperature_2m_max",
    "temperature_2m_min",
    "temperature_2m_mean",
    "relative_humidity_2m_mean",
    "surface_pressure_mean",
    "daylight_duration",
]

RENAME = {
    "time": "date",
    "temperature_2m_max": "tmax",
    "temperature_2m_min": "tmin",
    "temperature_2m_mean": "tmean",
    "relative_humidity_2m_mean": "humidity",
    "surface_pressure_mean": "pressure",
    "daylight_duration": "daylight_h",
}

ARCHIVE_URL = "https://archive-api.open-meteo.com/v1/archive"
FORECAST_URL = "https://api.open-meteo.com/v1/forecast"


def _to_df(payload: dict) -> pd.DataFrame:
    df = pd.DataFrame(payload["daily"]).rename(columns=RENAME)
    df["date"] = pd.to_datetime(df["date"]).dt.date
    df["daylight_h"] = df["daylight_h"] / 3600.0
    return df


def fetch_archive(start: date, end: date, lat: float, lon: float) -> pd.DataFrame:
    r = requests.get(
        ARCHIVE_URL,
        params={
            "latitude": lat,
            "longitude": lon,
            "start_date": start.isoformat(),
            "end_date": end.isoformat(),
            "daily": ",".join(DAILY_VARS),
            "timezone": config.TIMEZONE,
        },
        timeout=30,
    )
    r.raise_for_status()
    return _to_df(r.json())


def fetch_recent_and_forecast(lat: float, lon: float, past_days: int = 10, forecast_days: int = 3) -> pd.DataFrame:
    r = requests.get(
        FORECAST_URL,
        params={
            "latitude": lat,
            "longitude": lon,
            "past_days": past_days,
            "forecast_days": forecast_days,
            "daily": ",".join(DAILY_VARS),
            "timezone": config.TIMEZONE,
        },
        timeout=30,
    )
    r.raise_for_status()
    return _to_df(r.json())


def synthetic_weather(start: date, end: date, seed: int = 0) -> pd.DataFrame:
    """Clima aproximat de Barcelona (només per treballar sense internet)."""
    rng = np.random.default_rng(seed)
    days = pd.date_range(start, end, freq="D")
    doy = days.day_of_year.to_numpy()
    season = np.sin(2 * np.pi * (doy - 110) / 365)
    noise = np.zeros(len(days))
    for i in range(1, len(days)):  # anomalia persistent (AR1) -> onades de calor/fred
        noise[i] = 0.75 * noise[i - 1] + rng.normal(0, 1.6)
    tmax = 20 + 8.5 * season + noise
    tmin = tmax - 7 + rng.normal(0, 1, len(days))
    return pd.DataFrame(
        {
            "date": days.date,
            "tmax": tmax.round(1),
            "tmin": tmin.round(1),
            "tmean": ((tmax + tmin) / 2).round(1),
            "humidity": np.clip(68 + 10 * rng.standard_normal(len(days)), 30, 98).round(0),
            "pressure": (1014 + np.cumsum(rng.normal(0, 1.2, len(days))) * 0.3).round(1),
            "daylight_h": (12.2 + 2.9 * np.sin(2 * np.pi * (doy - 80) / 365)).round(2),
        }
    )


def get_weather(start: date, end: date, lat: float = config.DEFAULT_LAT, lon: float = config.DEFAULT_LON,
                use_cache: bool = True) -> pd.DataFrame:
    """Meteo diària [start, end] (end pot ser demà: s'usa la previsió).

    Combina històric + últims dies/previsió. Guarda caché en CSV.
    """
    if use_cache and config.WEATHER_CACHE.exists():
        cached = pd.read_csv(config.WEATHER_CACHE, parse_dates=["date"])
        cached["date"] = cached["date"].dt.date
        have = set(cached["date"])
        needed = {start + timedelta(days=i) for i in range((end - start).days + 1)}
        if needed <= have:
            return cached[(cached["date"] >= start) & (cached["date"] <= end)].reset_index(drop=True)

    try:
        today = date.today()
        parts = []
        archive_end = min(end, today - timedelta(days=7))
        if start <= archive_end:
            parts.append(fetch_archive(start, archive_end, lat, lon))
        if end > archive_end:
            parts.append(fetch_recent_and_forecast(lat, lon, past_days=10, forecast_days=3))
        df = pd.concat(parts).drop_duplicates("date", keep="last").sort_values("date")
        df = df[(df["date"] >= start) & (df["date"] <= end)]
        df = df.dropna().reset_index(drop=True)
        source = "open-meteo"
    except (requests.RequestException, KeyError, ValueError) as exc:  # sense internet
        print(f"[weather] Open-Meteo no disponible ({exc}); faig servir clima sintètic")
        df = synthetic_weather(start, end)
        source = "synthetic"

    df["source"] = source
    config.DATA_DIR.mkdir(parents=True, exist_ok=True)
    df.to_csv(config.WEATHER_CACHE, index=False)
    return df


def tomorrow_forecast(lat: float = config.DEFAULT_LAT, lon: float = config.DEFAULT_LON,
                      days_ahead: int = 1) -> pd.DataFrame:
    """Els 3 últims dies, avui i els propers `days_ahead` dies (previsió en directe).

    days_ahead=1 -> fins demà; days_ahead=7 -> setmana sencera (Open-Meteo en dona fins a 15).
    """
    try:
        df = fetch_recent_and_forecast(lat, lon, past_days=3, forecast_days=days_ahead + 1)
        df["source"] = "open-meteo"
    except (requests.RequestException, KeyError, ValueError):
        today = date.today()
        df = synthetic_weather(today - timedelta(days=3), today + timedelta(days=days_ahead))
        df["source"] = "synthetic"
    return df
