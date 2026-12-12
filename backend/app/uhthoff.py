"""Segon model: risc de PSEUDOBROT (fenomen d'Uhthoff) demà.

Un pseudobrot és un empitjorament BREU (<24 h) de símptomes neurològics que ja
coneixes (visió borrosa, formigueig, debilitat) quan puja la temperatura del cos.
Afecta el 60-80% de les persones amb EM i és anticipable amb dades d'entorn
(calor, humitat): és el que el repte demana predir.

Un brot real (símptoma nou >24 h) NO és el que prediem: l'app ja mostra una
alerta clínica i deriva a l'equip d'EM. Per això els dies de brot s'exclouen.

Reaprofitem les mateixes variables (FEATURES) i les mateixes classes de model
(PopulationModel / PersonalModel) que el model de fatiga; només canvia
l'objectiu `y` i el fitxer del model poblacional. Així explain() funciona igual.
"""
from __future__ import annotations

from datetime import timedelta

import pandas as pd

from . import config
from .features import FEATURES, build_training_table
from .model import PersonalModel, PopulationModel, explain

MODEL_PATH = config.DATA_DIR / "uhthoff_model.json"

# Símptomes transitoris típics d'Uhthoff que la persona pot marcar al registre diari.
# "simptoma_nou" (brot real, >24 h) NO hi compta.
UHTHOFF_SYMPTOMS = {"visio_borrosa", "formigueig", "debilitat"}

# Escala pròpia. A les dades sintètiques (60 pacients, 2 anys) la taxa base és
# ~11% de dies, però molt estacional: ~3% d'octubre a maig (símptomes esporàdics)
# i ~30% de juny a agost (amb dies de calor forta per sobre del 60% en persones
# termosensibles). Per tant: <10% = baix (nivell d'un dia sense calor),
# 10-30% = moderat (per sobre del normal, típic d'un dia d'estiu),
# >=30% = alt (calor forta i persona sensible). L'escala de fatiga (30%/60%)
# no serveix: gairebé mai diria "moderat" encara que el risc s'hagi multiplicat.
UHTHOFF_LEVELS = [(0.10, "baix"), (0.30, "moderat"), (1.01, "alt")]

# Factors d'entorn: són els que tenen sentit com a motiu d'un pseudobrot
ENV_FACTORS = {"heat", "humidity", "temp_jump", "pressure_change", "daylight", "cold_drop"}

INFO = ("Un pseudobrot (fenomen d'Uhthoff) és un empitjorament temporal de símptomes que ja coneixes "
        "(visió borrosa, formigueig, debilitat) quan la temperatura del cos puja: calor, febre, exercici "
        "o una dutxa calenta. No és un brot ni causa dany nou, i cedeix quan el cos es refreda. "
        "Si un símptoma dura més de 24 hores o és nou, contacta amb el teu equip d'EM.")


def has_uhthoff(symptoms_text) -> bool:
    """True si el text de símptomes (separat per comes) conté algun símptoma d'Uhthoff."""
    if not isinstance(symptoms_text, str):  # None, NaN...
        return False
    return any(s.strip() in UHTHOFF_SYMPTOMS for s in symptoms_text.split(","))


def build_table(logs: pd.DataFrame, weather: pd.DataFrame) -> pd.DataFrame:
    """Taula d'entrenament: mateixes FEATURES que el model de fatiga, però
    y = 1 si DEMÀ (target_date) la persona registra un símptoma d'Uhthoff.

    Les files on demà és un dia de brot real (new_symptom_over_24h = 1) s'eliminen:
    no són pseudobrots i no els volem ni com a positius ni com a negatius.
    """
    table = build_training_table(logs, weather)
    nxt = logs[["patient_id", "date", "symptoms", "new_symptom_over_24h"]].copy()
    nxt["target_date"] = pd.to_datetime(nxt["date"]).dt.date
    nxt = nxt.drop(columns="date").rename(columns={"symptoms": "symptoms_tomorrow",
                                                   "new_symptom_over_24h": "relapse_tomorrow"})
    df = table.merge(nxt, on=["patient_id", "target_date"], how="left")
    df["relapse_tomorrow"] = df["relapse_tomorrow"].fillna(0).astype(int)
    df = df[df["relapse_tomorrow"] == 0].copy()
    df["y"] = df["symptoms_tomorrow"].map(has_uhthoff).astype(int)
    return df.drop(columns=["symptoms_tomorrow", "relapse_tomorrow"]).reset_index(drop=True)


def train_population(table: pd.DataFrame) -> PopulationModel:
    return PopulationModel.train(table)


def load_population(path=MODEL_PATH) -> PopulationModel:
    return PopulationModel.load(path)


def personal(pop: PopulationModel, table_patient: pd.DataFrame) -> PersonalModel:
    """Model personal (amb 0 files = el poblacional)."""
    return PersonalModel.train(pop, table_patient)


def risk_level(p: float) -> str:
    for upper, name in UHTHOFF_LEVELS:
        if p < upper:
            return name
    return UHTHOFF_LEVELS[-1][1]


def _message(level: str, row: dict, heat_reason: bool) -> str:
    tmax = row.get("tmax")
    cause = f"per la calor ({tmax:.0f} °C)" if heat_reason and tmax is not None else "per les condicions de demà"
    if level == "alt":
        return (f"Demà hi ha risc de pseudobrot {cause}: poden aparèixer temporalment símptomes com visió "
                "borrosa o formigueig. Cedeixen quan el cos es refreda. Mantén-te fresc.")
    if level == "moderat":
        return (f"Demà hi ha un risc moderat de pseudobrot {cause}. Evita la calor a les hores centrals, "
                "hidrata't i tingues a mà maneres de refrescar-te.")
    return "Risc baix de pseudobrot."


def predict(model: PersonalModel, row: dict) -> dict:
    """Risc de pseudobrot demà a partir de la mateixa fila que predict_tomorrow (build_prediction_row)."""
    exp = explain(model, row, top=len(FEATURES))
    p = exp["probability"]
    level = risk_level(p)
    reasons = [r for r in exp["reasons"] if r["effect"] > 0 and r["factor"] in ENV_FACTORS][:3]
    heat_reason = any(r["factor"] == "heat" for r in reasons)
    return {
        "probability": p,
        "risk_level": level,
        "reasons": reasons,
        "message": _message(level, row, heat_reason),
        "info": INFO,
        "personalization_days": model.n_days,
    }
