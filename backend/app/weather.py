"""Dades meteorològiques reals d'Open-Meteo (gratis, sense API key).

- Històric: archive-api.open-meteo.com
- Últims dies + previsió: api.open-meteo.com/v1/forecast

Si no hi ha internet, es genera un clima sintètic de Barcelona perquè la
demo no es quedi penjada.
"""
from __future__ import annotations

import os
import threading
import time
from datetime import date, timedelta
from functools import lru_cache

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


# (connexió, lectura) en segons: amb una wifi dolenta (p. ex. la del recinte) volem caure aviat al pla B
TIMEOUT = (3, 5)
FORECAST_TTL_S = 30 * 60      # previsió en directe: es reaprofita 30 minuts
FORECAST_TTL_OFFLINE_S = 120  # sense internet: no tornem a esperar el timeout a cada petició
_forecast_cache: dict[tuple, tuple[float, pd.DataFrame]] = {}
FORECAST_MAX_DAYS = 16        # màxim de forecast_days que accepta Open-Meteo (avui inclòs)

# Memòria de "sense internet": després d'una fallada de xarxa, durant FORECAST_TTL_OFFLINE_S no tornem a
# provar Open-Meteo (cada petició esperaria el timeout sencer): caché + clima sintètic directament.
_offline_until = 0.0
# Lectura-fusió-escriptura de la caché CSV dins del procés (peticions concurrents de FastAPI)
_cache_lock = threading.RLock()


def _is_offline() -> bool:
    return time.monotonic() < _offline_until


def _mark_offline() -> None:
    global _offline_until
    _offline_until = time.monotonic() + FORECAST_TTL_OFFLINE_S

# Clima sintètic determinista: la sèrie es genera sempre des de la mateixa data d'ancoratge,
# així una data té sempre els mateixos valors, sigui quin sigui el rang demanat.
SYNTH_ANCHOR = date(2000, 1, 1)
SYNTH_HORIZON = date(2040, 12, 31)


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
        timeout=TIMEOUT,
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
        timeout=TIMEOUT,
    )
    r.raise_for_status()
    return _to_df(r.json())


@lru_cache(maxsize=4)
def _synthetic_series(first: date, last: date, seed: int) -> pd.DataFrame:
    """Sèrie sintètica sencera [first, last] (en caché: es genera un sol cop)."""
    rng = np.random.default_rng(seed)
    days = pd.date_range(first, last, freq="D")
    n = len(days)
    doy = days.day_of_year.to_numpy()
    season = np.sin(2 * np.pi * (doy - 110) / 365)
    eps_t, eps_p = rng.normal(0, 1.6, n), rng.normal(0, 0.36, n)
    noise, press = np.zeros(n), np.zeros(n)
    for i in range(1, n):
        noise[i] = 0.75 * noise[i - 1] + eps_t[i]  # anomalia persistent (AR1) -> onades de calor/fred
        press[i] = 0.98 * press[i - 1] + eps_p[i]  # pressió: oscil·la al voltant de 1014 hPa (no deriva)
    tmax = 20 + 8.5 * season + noise
    tmin = tmax - 7 + rng.normal(0, 1, n)
    return pd.DataFrame(
        {
            "date": days.date,
            "tmax": tmax.round(1),
            "tmin": tmin.round(1),
            "tmean": ((tmax + tmin) / 2).round(1),
            "humidity": np.clip(68 + 10 * rng.standard_normal(n), 30, 98).round(0),
            "pressure": (1014 + press).round(1),
            "daylight_h": (12.2 + 2.9 * np.sin(2 * np.pi * (doy - 80) / 365)).round(2),
        }
    )


def synthetic_weather(start: date, end: date, seed: int = 0) -> pd.DataFrame:
    """Clima aproximat de Barcelona (només per treballar sense internet).

    Determinista per data: el mateix dia té sempre els mateixos valors, sigui quin sigui el rang.
    """
    full = _synthetic_series(min(SYNTH_ANCHOR, start), max(SYNTH_HORIZON, end), seed)
    return full[(full["date"] >= start) & (full["date"] <= end)].reset_index(drop=True).copy()


def _load_cache() -> tuple[pd.DataFrame | None, bool]:
    """(caché de meteo REAL o None, es pot sobreescriure?). Mai conté files sintètiques.

    La caché és None si no n'hi ha, si és buida o si no s'ha pogut llegir. El segon valor és False
    NOMÉS quan el fitxer existeix però no s'ha pogut llegir (p. ex. bloquejat a Windows o malmès):
    llavors no l'hem de sobreescriure amb només les files noves (perdríem tot l'històric).
    """
    with _cache_lock:
        if not config.WEATHER_CACHE.exists():
            return None, True
        try:
            cached = pd.read_csv(config.WEATHER_CACHE)
        except pd.errors.EmptyDataError:  # fitxer totalment buit: no hi ha res a perdre
            return None, True
        except (pd.errors.ParserError, UnicodeDecodeError, OSError) as exc:
            print(f"[weather] no he pogut llegir la caché ({exc}); no la sobreescriuré")
            return None, False
    if cached.empty or "date" not in cached:
        return None, True
    cached["date"] = pd.to_datetime(cached["date"], errors="coerce").dt.date
    cached = cached.dropna(subset=["date"])
    if "source" in cached:  # caches antigues on s'hi havia colat el clima sintètic
        cached = cached[cached["source"] != "synthetic"]
    return (cached.reset_index(drop=True) if len(cached) else None), True


def _read_cache() -> pd.DataFrame | None:
    """Caché de meteo REAL (None si no n'hi ha o és buida/il·legible). Mai conté files sintètiques."""
    return _load_cache()[0]


def _write_cache(new: pd.DataFrame) -> pd.DataFrame:
    """Afegeix les files noves a la caché (les noves guanyen) i la desa. Retorna la caché fusionada.

    Tot sota _cache_lock i tornant a llegir la caché just abans de fusionar: si una altra petició l'ha
    ampliada mentrestant, no en perdem les files. Si el fitxer no s'ha pogut llegir, no s'hi escriu.
    """
    with _cache_lock:
        cached, writable = _load_cache()
        merged = new if cached is None else pd.concat([cached, new], ignore_index=True)
        merged = merged.drop_duplicates("date", keep="last").sort_values("date").reset_index(drop=True)
        if len(merged) and writable:  # mai escrivim una caché buida ni trepitgem una d'il·legible
            config.WEATHER_CACHE.parent.mkdir(parents=True, exist_ok=True)
            # Escriptura atòmica: una altra petició (o un altre procés) mai llegeix un fitxer a mig escriure
            tmp = config.WEATHER_CACHE.with_name(
                f".{config.WEATHER_CACHE.name}.{os.getpid()}.{threading.get_ident()}.tmp")
            try:
                merged.to_csv(tmp, index=False)
                os.replace(tmp, config.WEATHER_CACHE)
            except OSError as exc:  # p. ex. fitxer bloquejat a Windows: la caché és només una optimització
                print(f"[weather] no he pogut desar la caché ({exc})")
                tmp.unlink(missing_ok=True)
    return merged


def _between(df: pd.DataFrame, start: date, end: date) -> pd.DataFrame:
    return df[(df["date"] >= start) & (df["date"] <= end)].sort_values("date").reset_index(drop=True)


def _fill_synthetic(have: pd.DataFrame | None, start: date, end: date) -> pd.DataFrame:
    """Files reals de [start, end] + clima sintètic (source="synthetic") per als dies que faltin. No es desa."""
    synth = synthetic_weather(start, end)
    synth["source"] = "synthetic"
    if have is None or not len(have):
        return synth
    synth = synth[~synth["date"].isin(set(have["date"]))]
    if synth.empty:
        return have
    return _between(pd.concat([have, synth], ignore_index=True), start, end)


def get_weather(start: date, end: date, lat: float = config.DEFAULT_LAT, lon: float = config.DEFAULT_LON,
                use_cache: bool = True) -> pd.DataFrame:
    """Meteo diària [start, end] (end pot ser demà: s'usa la previsió).

    Combina històric + últims dies/previsió. Guarda una caché CSV que només creix
    (cada petició hi afegeix els dies nous) i que només conté dades reals.
    Sense internet: dies en caché + clima sintètic per als que faltin (no es desa). Després d'una fallada,
    durant FORECAST_TTL_OFFLINE_S ni es prova la xarxa (no esperem el timeout a cada petició).
    Amb internet, els dies de previsió (avui ... avui + 15) que Open-Meteo no retorni també s'omplen amb
    clima sintètic; més enllà de l'horitzó no n'hi ha (no inventem previsions).
    use_cache=False: no es llegeix la caché com a resposta (es demana tot de nou), però sí que s'hi afegeix.
    """
    cached = _read_cache()
    needed = {start + timedelta(days=i) for i in range((end - start).days + 1)}
    if use_cache and cached is not None and needed <= set(cached["date"]):
        return _between(cached, start, end)

    def offline() -> pd.DataFrame:
        return _fill_synthetic(_between(cached, start, end) if cached is not None else None, start, end)

    if _is_offline():
        return offline()
    today = date.today()
    try:
        parts = []
        archive_end = min(end, today - timedelta(days=7))
        if start <= archive_end:
            parts.append(fetch_archive(start, archive_end, lat, lon))
        if end > archive_end:
            # Prou dies de previsió per cobrir el rang (abans, sempre 3: es perdien dies d'una setmana)
            forecast_days = min(FORECAST_MAX_DAYS, max(3, (end - today).days + 1))
            parts.append(fetch_recent_and_forecast(lat, lon, past_days=10, forecast_days=forecast_days))
        df = pd.concat(parts).drop_duplicates("date", keep="last")
        df = _between(df, start, end).dropna().reset_index(drop=True)
        df["source"] = "open-meteo"
    except (requests.RequestException, KeyError, ValueError) as exc:  # sense internet
        print(f"[weather] Open-Meteo no disponible ({exc}); faig servir clima sintètic per als dies que falten "
              f"(no ho tornaré a provar en {FORECAST_TTL_OFFLINE_S} s)")
        _mark_offline()
        return offline()

    # Fusionem amb la caché: si la xarxa no ha retornat algun dia que ja teníem, el conservem
    out = _between(_write_cache(df), start, end)
    # Dies de previsió (avui ... horitzó) que Open-Meteo no ha retornat: sintètic, sense desar-lo.
    # Els forats del passat es deixen (features.py interpola) i més enllà de l'horitzó no n'inventem.
    f_start, f_end = max(start, today), min(end, today + timedelta(days=FORECAST_MAX_DAYS - 1))
    if f_start <= f_end and out["date"].between(f_start, f_end).sum() < (f_end - f_start).days + 1:
        filled = _fill_synthetic(_between(out, f_start, f_end), f_start, f_end)
        out = _between(pd.concat([out[~out["date"].between(f_start, f_end)], filled], ignore_index=True),
                       start, end)
    return out


def tomorrow_forecast(lat: float = config.DEFAULT_LAT, lon: float = config.DEFAULT_LON,
                      days_ahead: int = 1) -> pd.DataFrame:
    """Els 3 últims dies, avui i els propers `days_ahead` dies (previsió en directe).

    days_ahead=1 -> fins demà; days_ahead=7 -> setmana sencera (Open-Meteo en dona fins a 15).
    En memòria durant 30 minuts (2 minuts si no hi ha internet) per no repetir la petició.
    """
    today = date.today()
    key = (today, days_ahead, lat, lon)
    hit = _forecast_cache.get(key)
    if hit is not None and time.monotonic() < hit[0]:
        return hit[1].copy()
    try:
        if _is_offline():  # fa poc que la xarxa ha fallat: no tornem a esperar el timeout
            raise requests.ConnectionError("sense xarxa (recent)")
        df = fetch_recent_and_forecast(lat, lon, past_days=3, forecast_days=days_ahead + 1)
        df["source"] = "open-meteo"
        ttl = FORECAST_TTL_S
    except (requests.RequestException, KeyError, ValueError):
        _mark_offline()
        df = synthetic_weather(today - timedelta(days=3), today + timedelta(days=days_ahead))
        df["source"] = "synthetic"
        ttl = FORECAST_TTL_OFFLINE_S
    for k in [k for k in list(_forecast_cache) if k[0] != today]:  # entrades d'altres dies
        _forecast_cache.pop(k, None)
    _forecast_cache[key] = (time.monotonic() + ttl, df)
    return df.copy()
