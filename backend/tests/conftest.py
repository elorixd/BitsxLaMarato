"""Configuració comuna dels tests."""
import pytest

from app import weather


@pytest.fixture(autouse=True)
def _weather_online(monkeypatch):
    """Cada test comença "amb xarxa": la memòria de "sense internet" (weather._offline_until) d'un test
    no pot fer que el següent salti Open-Meteo (simulat)."""
    monkeypatch.setattr(weather, "_offline_until", 0.0)
