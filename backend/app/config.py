"""Configuració global del backend.

Tot el que és "una suposició" (valors per defecte, llindars) està aquí,
perquè l'equip ho pugui canviar en un sol lloc i explicar-ho al pitch.
"""
from pathlib import Path

BACKEND_DIR = Path(__file__).resolve().parent.parent
DATA_DIR = BACKEND_DIR / "data"
DB_PATH = DATA_DIR / "app.db"
WEATHER_CACHE = DATA_DIR / "weather_cache.csv"
SYNTH_DIR = DATA_DIR / "synthetic"
MODEL_PATH = DATA_DIR / "population_model.json"

# Ubicació per defecte: Barcelona (es pot canviar per pacient)
DEFAULT_LAT = 41.39
DEFAULT_LON = 2.17
TIMEZONE = "Europe/Madrid"

# Dataset sintètic
N_PATIENTS = 60
N_DAYS = 365
DEMO_PATIENT_ID = "P001"
RANDOM_SEED = 42

# Predicció
HIGH_FATIGUE_THRESHOLD = 7  # fatiga >= 7 (escala 0-10) = "dia dolent"
RISK_LEVELS = [(0.30, "baix"), (0.60, "moderat"), (1.01, "alt")]

# Cost ocult (suposicions, cal citar-les al pitch)
INFORMAL_CARE_EUR_PER_HOUR = 10.0  # valor de reemplaçament aproximat d'una hora de cura
LEGAL_MAX_WAIT_DAYS = 180          # termini legal de resolució
PLA_CURA_TARGET_DAYS = 60          # objectiu del Pla Cura (Govern, 2026)
