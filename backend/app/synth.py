"""Generador del dataset sintètic.

No tenim dades reals de diari de fatiga, així que en generem de sintètiques
calibrades amb la literatura (veure docs/DADES.md):

- 60-80% de les persones amb EM empitjoren amb la calor (fenomen d'Uhthoff).
- Canvis bruscos de temperatura i primers freds també influeixen.
- Son, estrès i sobreesforç (patró "boom-bust") afecten la fatiga de l'endemà.
- Els dies dolents la persona marca "Què creus que t'ha afectat avui?"
  (perceived_triggers). Ho fa guiada pel que realment ha passat, però amb
  biaixos: ~40% creu en un factor concret encara que les dades no ho diguin.

Cada pacient té la SEVA sensibilitat a cada factor (paràmetres "veritables"
guardats a patients.csv). Així podem comprovar si el model les redescobreix.

PERFIL del pacient (Berrigan et al., Neurology 2016; n = 949): la fatiga de base
depèn dels símptomes de depressió (β estandarditzat 0,45), d'ansietat (0,18), de la
discapacitat EDSS (0,13) i del nombre d'altres malalties cròniques (0,12). Ho
simulem així: cada pacient té una depressió/ansietat latents (correlacionades
entre elles i amb l'EDSS i les comorbiditats, com al model de camins de l'article)
que desplacen la seva fatiga base. El que la persona respon a l'app (PHQ-2 i GAD-2,
0-6) és una mesura sorollosa i discreta d'aquests latents.

Sortida (backend/data/synthetic/):
  patients.csv, daily_logs.csv, expenses.csv, aid_applications.csv
"""
from __future__ import annotations

from datetime import date, timedelta

import numpy as np
import pandas as pd

from . import config
from .weather import get_weather


def _sigmoid(x):
    return 1.0 / (1.0 + np.exp(-x))


# Factors que la persona pot marcar al registre diari (claus de perceived.TRIGGERS)
PERCEIVED_KEYS = ["calor", "son", "estres", "activitat", "canvi_temps"]
BELIEF_BIAS_P = 0.40  # fracció de pacients amb una creença fixa
BELIEF_BIAS_BOOST = 0.35  # +probabilitat de marcar el factor en què creu, els dies dolents
PERCEIVED_MIN_FATIGUE = 6  # només es pregunta (i es marca) els dies de fatiga >= 6
PERCEIVED_ANSWER_P = 0.7  # els dies dolents, probabilitat de marcar algun xip


def make_patients(n: int, rng: np.random.Generator) -> pd.DataFrame:
    # RNG fill (spawn no avança l'estat de rng): així els paràmetres de sempre no canvien
    brng = rng.spawn(1)[0]
    rows = []
    for i in range(n):
        heat_sensitive = rng.random() < 0.70
        edss = float(np.clip(rng.gamma(2.0, 1.2), 0, 8))
        rows.append(
            {
                "patient_id": f"P{i + 1:03d}",
                "sex": "F" if rng.random() < 2 / 3 else "M",
                "age": int(np.clip(rng.normal(42, 10), 20, 70)),
                "edss": round(edss * 2) / 2,
                "adherence": rng.uniform(0.72, 0.97),
                # --- paràmetres veritables (el model NO els veu) ---
                "true_heat_sensitive": heat_sensitive,
                "true_heat_threshold": rng.uniform(23, 27),
                "true_b_heat": rng.lognormal(np.log(0.32), 0.35) if heat_sensitive else abs(rng.normal(0, 0.02)),
                "true_b_jump": abs(rng.normal(0.18, 0.10)),
                "true_b_cold": abs(rng.normal(0.12, 0.08)),
                "true_b_sleep": abs(rng.normal(0.45, 0.20)),
                "true_b_stress": abs(rng.normal(0.35, 0.18)),
                "true_b_overexertion": abs(rng.normal(0.35, 0.15)),
                "true_intercept": rng.normal(-1.5, 0.45) + 0.18 * edss,
                # creença fixa: marca aquest factor sovint, digui el que digui la dada
                "true_belief_bias": str(brng.choice(PERCEIVED_KEYS)) if brng.random() < BELIEF_BIAS_P else "",
            }
        )
    df = pd.DataFrame(rows)
    _add_profile(df, rng.spawn(1)[0])  # RNG fill: no canvia els paràmetres de sempre
    # Pacient de la demo: molt sensible a la calor i al son, perquè l'exemple sigui clar
    demo = df["patient_id"] == config.DEMO_PATIENT_ID
    df.loc[demo, ["sex", "age", "edss", "adherence"]] = ["F", 38, 2.0, 0.95]
    df.loc[demo, ["true_heat_sensitive", "true_heat_threshold", "true_b_heat", "true_b_sleep", "true_intercept"]] = [
        True, 24.0, 0.45, 0.6, -0.9]
    # ...i creu que el que l'afecta és l'estrès (la demo mostra el desajust: la dada diu calor)
    # (en realitat l'estrès gairebé no l'afecta)
    df.loc[demo, ["true_belief_bias", "true_b_stress"]] = ["estres", 0.05]
    # Perfil de la demo: cap altra malaltia crònica, ànim i ansietat lleus (fatiga base fixada a dalt)
    df.loc[demo, ["comorbidities", "phq2", "gad2"]] = [0, 1, 2]
    return df


# Efecte del perfil sobre la fatiga de base, en log-odds per desviació estàndard
# (proporcional als β estandarditzats de Berrigan 2016 sobre la fatiga diària, D-FIS)
PROFILE_EFFECTS = {"depression": 0.45, "anxiety": 0.18, "comorbidity": 0.12}
# Distribució del nombre de comorbiditats físiques (Berrigan 2016, taula 2: 0, 1, 2, 3, >=4)
COMORBIDITY_P = [0.427, 0.294, 0.157, 0.080, 0.042]


def _z(x) -> np.ndarray:
    """Estandarditza (mitjana 0, desviació 1); amb 1 sol pacient o sense variació, tot 0."""
    x = np.asarray(x, float)
    sd = x.std()
    return (x - x.mean()) / sd if len(x) > 1 and sd > 0 else np.zeros_like(x)


def _add_profile(df: pd.DataFrame, prof: np.random.Generator) -> None:
    """Afegeix el perfil (comorbiditats, PHQ-2, GAD-2) i el seu efecte a true_intercept."""
    n = len(df)
    com = prof.choice(len(COMORBIDITY_P), size=n, p=COMORBIDITY_P).astype(float)
    z_edss = _z(df["edss"])
    z_com = _z(com)
    # Depressió i ansietat latents: depenen de l'EDSS i les comorbiditats (camins de l'article)
    # i estan correlacionades entre elles (~0,5)
    shared = prof.normal(size=n)
    z_dep = 0.27 * z_edss + 0.14 * z_com + 0.65 * shared + 0.70 * prof.normal(size=n)
    z_anx = -0.15 * z_edss + 0.08 * z_com + 0.65 * shared + 0.75 * prof.normal(size=n)
    z_dep, z_anx = _z(z_dep), _z(z_anx)
    df["comorbidities"] = com.astype(int)
    # Respostes a l'app (0-6). ~21% PHQ-2 >= 3 i ~39% GAD-2 >= 3, com a l'article
    df["phq2"] = np.clip(np.round(1.3 + 1.6 * z_dep + prof.normal(0, 0.6, n)), 0, 6).astype(int)
    df["gad2"] = np.clip(np.round(2.0 + 1.8 * z_anx + prof.normal(0, 0.6, n)), 0, 6).astype(int)
    df["true_z_depression"], df["true_z_anxiety"] = z_dep, z_anx
    # El perfil EXPLICA part de les diferències de fatiga de base entre persones, però no les fa més
    # grans: reescalem perquè la dispersió total sigui la mateixa que sense perfil.
    old = df["true_intercept"].to_numpy(float)
    dev = (old - old.mean()) + (PROFILE_EFFECTS["depression"] * z_dep + PROFILE_EFFECTS["anxiety"] * z_anx
                                + PROFILE_EFFECTS["comorbidity"] * z_com)
    scale = old.std() / dev.std() if len(old) > 1 and dev.std() > 0 else 1.0
    df["true_intercept"] = old.mean() + dev * scale


def _perceived_triggers(p, fatigue: int, contrib: dict[str, float], prng: np.random.Generator) -> str:
    """Xips "Què creus que t'ha afectat avui?" que marca la persona (text separat per comes)."""
    if fatigue < PERCEIVED_MIN_FATIGUE or prng.random() >= PERCEIVED_ANSWER_P:
        return ""
    bias = getattr(p, "true_belief_bias", "")
    ticked = []
    for key in PERCEIVED_KEYS:
        prob = _sigmoid(-1.5 + 2.5 * contrib[key] + prng.normal(0, 0.3))
        if key == bias:
            prob += BELIEF_BIAS_BOOST
        if prng.random() < prob:
            ticked.append(key)
    if prng.random() < 0.1:
        ticked.append("altres")
    return ",".join(ticked)


def make_daily_logs(patients: pd.DataFrame, weather: pd.DataFrame, rng: np.random.Generator) -> pd.DataFrame:
    w = weather.sort_values("date").reset_index(drop=True)
    tmax = w["tmax"].to_numpy()
    tmin = w["tmin"].to_numpy()
    dates = w["date"].to_numpy()
    n = len(w)
    jump = np.r_[0, np.abs(np.diff(tmax))]
    prev3 = pd.Series(tmax).shift(1).rolling(3, min_periods=1).mean().bfill().to_numpy()
    cold_drop = np.clip(prev3 - tmax - 4, 0, None)  # "primers freds": baixada respecte als 3 dies anteriors
    weekday = pd.to_datetime(pd.Series(dates)).dt.day_of_week.to_numpy()

    prng = rng.spawn(1)[0]  # RNG propi per als xips: no altera la resta de la generació
    rows = []
    for p in patients.itertuples():
        heat = np.clip(tmax - p.true_heat_threshold, 0, None)
        sleep_noise = stress_noise = 0.0
        fatigue_prev, activity_prev, sleep_prev = 4.0, 5.0, 7.0
        relapse_left = 0
        for t in range(n):
            # Comportament diari (variables que la persona registra)
            sleep_noise = 0.5 * sleep_noise + rng.normal(0, 0.8)
            hot_night = max(0.0, tmin[t - 1] - 20) if t > 0 else 0.0
            sleep = np.clip(7.1 + sleep_noise - 0.15 * hot_night - 0.08 * (fatigue_prev - 5), 3, 10)
            stress_noise = 0.6 * stress_noise + rng.normal(0, 1.2)
            stress = np.clip(4 + (0.8 if weekday[t] < 5 else -0.8) + stress_noise, 0, 10)
            overexertion = max(0.0, activity_prev - 6)
            sleep_debt = max(0.0, 7 - (sleep + sleep_prev) / 2)  # deute de son de les 2 últimes nits

            # Contribució real de cada factor (en log-odds) aquest dia
            contrib = {
                "calor": p.true_b_heat * heat[t],
                "son": p.true_b_sleep * sleep_debt,
                "estres": p.true_b_stress * max(0.0, (stress - 5) / 2),
                "activitat": p.true_b_overexertion * overexertion,
                "canvi_temps": p.true_b_jump * max(0.0, jump[t] - 3) + p.true_b_cold * cold_drop[t],
            }
            logit = (
                p.true_intercept
                + p.true_b_heat * heat[t]
                + p.true_b_jump * max(0.0, jump[t] - 3)
                + p.true_b_cold * cold_drop[t]
                + p.true_b_sleep * sleep_debt
                + p.true_b_stress * (stress - 5) / 2
                + p.true_b_overexertion * overexertion
                + 0.25 * (fatigue_prev - 5) / 2
                + rng.normal(0, 0.45)
            )

            # Brot real (rar, independent del temps): >24h, cal derivar a clínica
            if relapse_left == 0 and rng.random() < 0.15 / 365:
                relapse_left = int(rng.integers(5, 15))
            in_relapse = relapse_left > 0
            if in_relapse:
                logit += 2.0
                relapse_left -= 1

            fatigue = int(np.clip(np.round(10 * _sigmoid(logit) + rng.normal(0, 0.6)), 0, 10))
            # Pseudobrot (Uhthoff): símptoma transitori amb la calor
            uhthoff = p.true_heat_sensitive and rng.random() < _sigmoid(-3 + 0.6 * heat[t])
            symptoms = []
            if uhthoff:
                symptoms.append(rng.choice(["visio_borrosa", "formigueig", "debilitat"]))
            if in_relapse:
                symptoms.append("simptoma_nou")

            perceived = _perceived_triggers(p, fatigue, contrib, prng)

            activity = np.clip(6.5 - 0.45 * (fatigue - 5) + (1.0 if weekday[t] >= 5 else 0) + rng.normal(0, 1.5), 0, 10)

            if rng.random() < p.adherence:  # dies sense registre (adherència realista)
                rows.append(
                    {
                        "patient_id": p.patient_id,
                        "date": dates[t],
                        "fatigue": fatigue,
                        "sleep_hours": round(float(sleep), 1),
                        "stress": int(round(stress)),
                        "activity": int(round(activity)),
                        "symptoms": ",".join(symptoms),
                        "new_symptom_over_24h": int(in_relapse),
                        "perceived_triggers": perceived,
                    }
                )
            fatigue_prev, activity_prev, sleep_prev = fatigue, activity, sleep
    return pd.DataFrame(rows)


CATEGORIES = {
    # categoria: (probabilitat que el pacient la tingui, generador d'import)
    "fisioterapia": 0.7,
    "desplacaments": 0.9,
    "adaptacions": 0.35,
    "material": 0.5,
    "cures_informals": 0.6,
}


def make_costs(patients: pd.DataFrame, start: date, end: date, rng: np.random.Generator):
    expenses, aids = [], []
    eid = aid_id = 1
    for p in patients.itertuples():
        severity = p.edss / 8
        request = start + timedelta(days=int(rng.integers(0, 120)))
        wait = int(np.clip(rng.normal(261, 70), 60, 500))  # mitjana 261 dies (Observatori Dependència)
        resolution = request + timedelta(days=wait)
        aids.append(
            {
                "id": aid_id,
                "patient_id": p.patient_id,
                "aid_type": "dependencia" if p.edss >= 4 else "discapacitat",
                "request_date": request,
                "resolution_date": resolution if resolution <= end else None,
                "monthly_amount_eur": round(float(rng.uniform(150, 600) * (0.5 + severity)), 0)
                if resolution <= end else None,
            }
        )
        aid_id += 1

        d = start
        while d <= end:
            if d.weekday() == 0:  # setmanalment
                if rng.random() < CATEGORIES["fisioterapia"] * (0.5 + severity):
                    expenses.append((p.patient_id, d, "fisioterapia", round(rng.uniform(35, 60), 2), None, "Sessió de fisioteràpia"))
                    expenses.append((p.patient_id, d, "desplacaments", round(rng.uniform(4, 25), 2), None, "Desplaçament a teràpia"))
                if rng.random() < CATEGORIES["cures_informals"] and p.edss >= 2:
                    hours = round(float(rng.uniform(2, 6) * (1 + 3 * severity)), 1)
                    expenses.append((p.patient_id, d, "cures_informals",
                                     round(hours * config.INFORMAL_CARE_EUR_PER_HOUR, 2), hours,
                                     "Hores de cura d'un familiar"))
            if d.day == 1 and rng.random() < CATEGORIES["material"]:
                expenses.append((p.patient_id, d, "material", round(rng.uniform(15, 120), 2), None, "Material i productes"))
            if rng.random() < CATEGORIES["adaptacions"] * severity / 180:
                expenses.append((p.patient_id, d, "adaptacions", round(rng.uniform(300, 3500), 2), None, "Adaptació de la llar"))
            d += timedelta(days=1)

    exp_df = pd.DataFrame(expenses, columns=["patient_id", "date", "category", "amount_eur", "hours", "description"])
    exp_df.insert(0, "id", range(eid, eid + len(exp_df)))
    return exp_df, pd.DataFrame(aids)


def generate(n_patients: int = config.N_PATIENTS, n_days: int = config.N_DAYS, seed: int = config.RANDOM_SEED,
             end: date | None = None, weather: pd.DataFrame | None = None) -> dict[str, pd.DataFrame]:
    rng = np.random.default_rng(seed)
    end = end or (date.today() - timedelta(days=1))  # fins ahir: avui ho registra l'usuari a l'app
    start = end - timedelta(days=n_days - 1)
    if weather is None:
        weather = get_weather(start - timedelta(days=3), end)
    weather = weather[(weather["date"] >= start) & (weather["date"] <= end)]

    patients = make_patients(n_patients, rng)
    logs = make_daily_logs(patients, weather, rng)
    expenses, aids = make_costs(patients, start, end, rng)
    return {"patients": patients, "daily_logs": logs, "expenses": expenses, "aid_applications": aids}


def save(tables: dict[str, pd.DataFrame]) -> None:
    config.SYNTH_DIR.mkdir(parents=True, exist_ok=True)
    for name, df in tables.items():
        df.to_csv(config.SYNTH_DIR / f"{name}.csv", index=False)
