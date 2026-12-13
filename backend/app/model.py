"""Model interpretable i personalitzat (sense caixes negres).

Idea:
 1. Model POBLACIONAL: regressió logística amb totes les persones.
    Serveix per a qui acaba de començar (cold start).
 2. Model PERSONAL: regressió logística amb les dades d'una sola persona,
    però "estirada" cap al model poblacional (regularització cap a un prior).
    Amb pocs dies s'assembla al poblacional; amb molts dies aprèn el seu patró.
 3. EXPLICACIÓ: com que és lineal en log-odds, cada factor aporta
    pes x (valor - valor habitual de la persona). Ho traduïm a frases.

Implementat només amb numpy perquè es pugui llegir i explicar sencer.
"""
from __future__ import annotations

import json
from dataclasses import dataclass, field
from statistics import NormalDist

import numpy as np
import pandas as pd

from . import config
from .features import FEATURES

PERSONAL_PRIOR_STRENGTH = 8.0  # com més gran, més s'assembla al poblacional (ajustat amb scripts/learning_curve.py)

# Restriccions de signe clíniques: aquests factors MAI poden fer baixar el risc
# (més calor, menys son, més estrès, sobreesforç, canvis bruscos de temps o més fatiga avui).
# Sense aquesta restricció, amb poques dades el model pot aprendre un signe al revés per atzar
# (p. ex. "si dorms menys, et trobaràs millor"), que seria absurd en el simulador "I si...?".
# Humitat, pressió i hores de llum es deixen lliures: el seu efecte pot anar en tots dos sentits.
NONNEG_FEATURES = ["heat", "temp_jump", "cold_drop", "sleep_deficit", "sleep_tonight_deficit",
                   "stress", "overexertion", "fatigue_today"]

# PERFIL del pacient (no canvia d'un dia per l'altre): EDSS, nombre d'altres malalties cròniques,
# cribratge d'ànim (PHQ-2, 0-6) i d'ansietat (GAD-2, 0-6). Berrigan et al. 2016: la depressió és el
# factor que més pesa en la fatiga, seguit de l'ansietat, la discapacitat i les comorbiditats.
# El perfil NO entra al model diari: ajusta el PUNT DE PARTIDA (intercept) del model personal,
# perquè una persona nova tingui prediccions ajustades des del primer dia. Amb els seus registres,
# el model personal aprèn el seu propi nivell i el perfil pesa cada cop menys.
# Tots >= 0: més depressió, ansietat, comorbiditats o EDSS mai fan baixar el risc.
PROFILE_FEATURES = ["edss", "comorbidities", "phq2", "gad2"]


def _sigmoid(z):
    return 1.0 / (1.0 + np.exp(-np.clip(z, -30, 30)))


def _nonneg_mask(d: int) -> np.ndarray:
    """Màscara (amb l'intercept a la posició 0) dels pesos que han de ser >= 0."""
    mask = np.zeros(d, bool)
    if d in (len(FEATURES) + 1, len(FEATURES) + 1 + len(PROFILE_FEATURES)):
        for f in NONNEG_FEATURES:
            mask[1 + FEATURES.index(f)] = True
        mask[len(FEATURES) + 1:] = True  # pesos del perfil (si n'hi ha)
    return mask


def fit_logistic_with_cov(X: np.ndarray, y: np.ndarray, prior: np.ndarray | None = None, lam: float = 1.0,
                          intercept_lam: float = 0.01, iters: int = 100,
                          prior_cov: np.ndarray | None = None,
                          nonneg: np.ndarray | None = None) -> tuple[np.ndarray, np.ndarray]:
    """Regressió logística MAP + covariància a posteriori (aproximació de Laplace).

    Penalització lam * ||w - prior||^2  <=>  prior gaussià N(prior, diag(1/(2*pen))).
    La covariància és la inversa del hessià final (dades + 2*diag(pen)).

    Si es dona `prior_cov` (incertesa addicional del propi prior, p. ex. la del model
    poblacional), només s'usa per calcular la covariància final: precisió del prior =
    inv(diag(1/(2*pen)) + prior_cov). Els pesos (MAP) no canvien.

    `nonneg`: màscara de pesos que han de ser >= 0 (restriccions de signe clíniques).
    Per defecte, els de NONNEG_FEATURES. Es resol amb Newton projectat: els pesos que
    toquen el límit i "voldrien" baixar es fixen a 0 i el pas es calcula amb la resta.
    """
    n, d = X.shape
    prior = np.zeros(d) if prior is None else prior
    nonneg = _nonneg_mask(d) if nonneg is None else nonneg
    pen = np.full(d, lam)
    pen[0] = intercept_lam
    w = prior.copy()
    w[nonneg] = np.maximum(w[nonneg], 0.0)
    for _ in range(iters):
        p = _sigmoid(X @ w)
        grad = X.T @ (p - y) + 2 * pen * (w - prior)
        H = (X * (p * (1 - p))[:, None]).T @ X + np.diag(2 * pen)
        # Conjunt actiu: pes a 0 que el gradient empeny cap a negatiu -> es queda a 0
        active = nonneg & (w <= 1e-12) & (grad > 0)
        free = ~active
        step = np.zeros(d)
        step[free] = np.linalg.solve(H[np.ix_(free, free)], grad[free])
        w_new = w - step
        w_new[nonneg] = np.maximum(w_new[nonneg], 0.0)
        moved = np.max(np.abs(w_new - w))
        w = w_new
        if moved < 1e-6:
            break
    p = _sigmoid(X @ w)
    H_data = (X * (p * (1 - p))[:, None]).T @ X
    prior_prec = np.diag(2 * pen) if prior_cov is None else np.linalg.inv(np.diag(1 / (2 * pen)) + prior_cov)
    cov = np.linalg.inv(H_data + prior_prec)
    return w, (cov + cov.T) / 2


def fit_logistic(X: np.ndarray, y: np.ndarray, prior: np.ndarray | None = None, lam: float = 1.0,
                 intercept_lam: float = 0.01, iters: int = 50) -> np.ndarray:
    """Regressió logística amb penalització lam * ||w - prior||^2 (Newton-Raphson).

    X ja ha d'incloure una primera columna d'1 (intercept).
    Retorna només els pesos; per tenir també la covariància: fit_logistic_with_cov.
    """
    return fit_logistic_with_cov(X, y, prior=prior, lam=lam, intercept_lam=intercept_lam, iters=iters)[0]


def _prior_cov(d: int, strength: float) -> np.ndarray:
    """Covariància del prior personal: N(pop.w, 1/(2*pen)) amb pen = strength (intercept: strength/2)."""
    pen = np.full(d, strength)
    pen[0] = strength / 2
    return np.diag(1 / (2 * pen))


def _z_crit(level: float) -> float:
    return NormalDist().inv_cdf(0.5 + level / 2)


@dataclass
class Scaler:
    mean: np.ndarray
    std: np.ndarray

    @classmethod
    def fit(cls, df: pd.DataFrame) -> "Scaler":
        X = df[FEATURES].to_numpy(float)
        std = X.std(axis=0)
        std[std == 0] = 1.0
        return cls(X.mean(axis=0), std)

    def transform(self, df_or_row) -> np.ndarray:
        if isinstance(df_or_row, dict):
            X = np.array([[df_or_row[f] for f in FEATURES]], float)
        else:
            X = df_or_row[FEATURES].to_numpy(float)
        Z = (X - self.mean) / self.std
        return np.hstack([np.ones((len(Z), 1)), Z])


def profile_frame(profiles: pd.DataFrame | None) -> pd.DataFrame | None:
    """Perfils (patient_id + PROFILE_FEATURES) amb els valors que falten omplerts amb la mitjana."""
    if profiles is None or len(profiles) == 0 or not set(PROFILE_FEATURES) <= set(profiles.columns):
        return None
    p = profiles[["patient_id"] + PROFILE_FEATURES].copy()
    for f in PROFILE_FEATURES:
        p[f] = pd.to_numeric(p[f], errors="coerce")
        p[f] = p[f].fillna(p[f].mean() if p[f].notna().any() else 0.0)
    return p


@dataclass
class PopulationModel:
    scaler: Scaler
    w: np.ndarray
    cov: np.ndarray | None = None  # covariància a posteriori dels pesos (Laplace); None en models antics
    # Perfil (opcional): pes de cada variable del perfil sobre el punt de partida del model personal
    profile_w: np.ndarray | None = None
    profile_mean: np.ndarray | None = None
    profile_std: np.ndarray | None = None

    @classmethod
    def train(cls, table: pd.DataFrame, lam: float = 1.0,
              profiles: pd.DataFrame | None = None) -> "PopulationModel":
        """Model poblacional. Si es donen `profiles` (patient_id + PROFILE_FEATURES), també n'aprèn
        l'efecte sobre la fatiga de base (columnes constants per pacient, ajustades conjuntament)."""
        scaler = Scaler.fit(table)
        X = scaler.transform(table)
        y = table["y"].to_numpy(float)
        prof = profile_frame(profiles)
        if prof is None:
            w, cov = fit_logistic_with_cov(X, y, lam=lam)
            return cls(scaler, w, cov)
        P = table[["patient_id"]].merge(prof, on="patient_id", how="left")[PROFILE_FEATURES]
        P = P.fillna(prof[PROFILE_FEATURES].mean()).to_numpy(float)
        pmean, pstd = P.mean(axis=0), P.std(axis=0)
        pstd[pstd == 0] = 1.0
        w_full, cov_full = fit_logistic_with_cov(np.hstack([X, (P - pmean) / pstd]), y, lam=lam)
        d = X.shape[1]
        return cls(scaler, w_full[:d], cov_full[:d, :d], w_full[d:], pmean, pstd)

    def profile_offset(self, profile: dict | None) -> float:
        """Quant desplaça el perfil d'una persona el seu punt de partida (log-odds). 0 si no n'hi ha."""
        if self.profile_w is None or not profile:
            return 0.0
        vals = []
        for i, f in enumerate(PROFILE_FEATURES):
            v = profile.get(f)
            vals.append(self.profile_mean[i] if v is None or pd.isna(v) else float(v))
        z = (np.array(vals) - self.profile_mean) / self.profile_std
        return float(z @ self.profile_w)

    def predict(self, df_or_row) -> np.ndarray:
        return _sigmoid(self.scaler.transform(df_or_row) @ self.w)

    def save(self, path=config.MODEL_PATH) -> None:
        d = {"features": FEATURES, "mean": self.scaler.mean.tolist(),
             "std": self.scaler.std.tolist(), "w": self.w.tolist()}
        if self.cov is not None:
            d["cov"] = self.cov.tolist()
        if self.profile_w is not None:
            d["profile"] = {"features": PROFILE_FEATURES, "w": self.profile_w.tolist(),
                            "mean": self.profile_mean.tolist(), "std": self.profile_std.tolist()}
        path.write_text(json.dumps(d, indent=2))

    @classmethod
    def load(cls, path=config.MODEL_PATH) -> "PopulationModel":
        d = json.loads(path.read_text())
        assert d["features"] == FEATURES, "Les features han canviat: torna a entrenar (scripts/train.py)"
        cov = np.array(d["cov"]) if d.get("cov") is not None else None  # els JSON antics no en tenen
        prof = d.get("profile")
        if prof is not None and prof.get("features") == PROFILE_FEATURES:
            return cls(Scaler(np.array(d["mean"]), np.array(d["std"])), np.array(d["w"]), cov,
                       np.array(prof["w"]), np.array(prof["mean"]), np.array(prof["std"]))
        return cls(Scaler(np.array(d["mean"]), np.array(d["std"])), np.array(d["w"]), cov)


@dataclass
class PersonalModel:
    pop: PopulationModel
    w: np.ndarray
    n_days: int
    baseline: dict = field(default_factory=dict)  # valors habituals de la persona
    cov: np.ndarray | None = None  # covariància a posteriori dels pesos (Laplace)
    profile_offset: float = 0.0  # quant ha desplaçat el perfil el punt de partida (log-odds)

    @classmethod
    def train(cls, pop: PopulationModel, table: pd.DataFrame,
              strength: float = PERSONAL_PRIOR_STRENGTH, profile: dict | None = None) -> "PersonalModel":
        """Model personal regularitzat cap al poblacional. Amb `profile` (EDSS, comorbiditats,
        PHQ-2, GAD-2), el punt de partida (intercept del prior) s'ajusta al perfil de la persona."""
        d = len(pop.w)
        offset = pop.profile_offset(profile)
        prior = pop.w.copy()
        prior[0] += offset
        if len(table) == 0:
            # Cold start: només sabem el prior N(prior, 1/(2*pen)) (+ incertesa del poblacional)
            cov = _prior_cov(d, strength) + (pop.cov if pop.cov is not None else 0.0)
            return cls(pop, prior, 0, dict(zip(FEATURES, pop.scaler.mean)), cov, offset)
        X = pop.scaler.transform(table)
        w, cov = fit_logistic_with_cov(X, table["y"].to_numpy(float), prior=prior, lam=strength,
                                       intercept_lam=strength / 2, prior_cov=pop.cov)
        baseline = table[FEATURES].median().to_dict()
        return cls(pop, w, len(table), baseline, cov, offset)

    def predict(self, df_or_row) -> np.ndarray:
        return _sigmoid(self.pop.scaler.transform(df_or_row) @ self.w)

    def predict_interval(self, df_or_row, level: float = 0.90) -> tuple[np.ndarray, np.ndarray, np.ndarray]:
        """Probabilitat i interval de credibilitat (p, lo, hi) al nivell `level`.

        Aproximació de Laplace: els pesos són ~ N(w, cov), així que el logit
        z = x·w és ~ N(z, x^T cov x) i l'interval és sigmoid(z -/+ zcrit*sd).

        Important: és incertesa del MODEL (epistèmica: "quant estem segurs del teu
        risc"), no del resultat. Un risc del 40% amb interval [35%, 45%] vol dir que
        estem força segurs que el risc és ~40%; demà igualment pot ser un dia bo o
        dolent. Amb pocs dies registrats l'interval és ample i s'estreny a mesura
        que el model coneix la persona; també s'eixampla en dies poc habituals
        (valors lluny dels que hem vist).
        Si el model no té covariància, lo = hi = p.
        """
        X = self.pop.scaler.transform(df_or_row)
        z = X @ self.w
        p = _sigmoid(z)
        if self.cov is None:
            return p, p.copy(), p.copy()
        sd = np.sqrt(np.maximum(np.einsum("ij,jk,ik->i", X, self.cov, X), 0.0))
        k = _z_crit(level)
        return p, _sigmoid(z - k * sd), _sigmoid(z + k * sd)

    def contributions(self, row: dict) -> dict[str, float]:
        """Aportació de cada factor (log-odds) respecte a un dia habitual de la persona."""
        z = self.pop.scaler.transform(row)[0, 1:]
        zb = self.pop.scaler.transform(self.baseline)[0, 1:]
        return {f: float(self.w[i + 1] * (z[i] - zb[i])) for i, f in enumerate(FEATURES)}

    def sensitivities(self) -> list[dict]:
        """Desencadenants personals: com canvia el risc amb un canvi típic de cada factor.

        Ho expressem com "el teu risc passa del X% al Y%" partint d'un dia habitual
        de la persona (més honest i entenedor que multiplicar odds). Mantenim
        odds_multiplier per compatibilitat amb l'app.
        """
        base_row = dict(self.baseline)
        p_usual = float(self.predict(base_row)[0])
        p_usual_pop = float(self.pop.predict(base_row)[0])
        out = []
        for i, f in enumerate(FEATURES):
            if f not in TYPICAL_CHANGE:
                continue
            delta, label = TYPICAL_CHANGE[f]
            changed = dict(base_row)
            changed[f] = max(0.0, base_row[f] + delta) if f in NON_NEGATIVE else base_row[f] + delta
            real_delta = changed[f] - base_row[f]
            logodds = self.w[i + 1] * real_delta / self.pop.scaler.std[i]
            pop_logodds = self.pop.w[i + 1] * real_delta / self.pop.scaler.std[i]
            p_new = float(self.predict(changed)[0])
            p_new_pop = float(self.pop.predict(changed)[0])
            out.append({
                "factor": f,
                "label": label,
                "odds_multiplier": round(float(np.exp(logodds)), 2),
                "population_odds_multiplier": round(float(np.exp(pop_logodds)), 2),
                "risk_usual": round(p_usual, 3),
                "risk_with_change": round(p_new, 3),
                "risk_change_pts": round(100 * (p_new - p_usual), 1),
                "population_risk_usual": round(p_usual_pop, 3),
                "population_risk_with_change": round(p_new_pop, 3),
                "text": f"{label}: el teu risc passa del {100 * p_usual:.0f}% al {100 * p_new:.0f}% "
                        f"(mitjana: del {100 * p_usual_pop:.0f}% al {100 * p_new_pop:.0f}%)",
            })
        return sorted(out, key=lambda s: -s["risk_change_pts"])


# Canvi "típic" per explicar la sensibilitat de cada persona en llenguatge planer
TYPICAL_CHANGE = {
    # factor: (canvi en les unitats de la variable, frase). Canvis realistes (~1-2 desviacions típiques).
    "heat": (4.0, "Fer 4 °C més de calor (per sobre de 24 °C)"),
    "temp_jump": (2.0, "Un canvi brusc de 5 °C d'un dia per l'altre"),
    "cold_drop": (2.0, "Una baixada sobtada de 6 °C (primers freds)"),
    "sleep_deficit": (2.0, "Haver dormit 2 hores menys la nit anterior"),
    "sleep_tonight_deficit": (2.0, "Dormir 2 hores menys aquesta nit"),
    "stress": (3.0, "Un dia més estressant (+3 punts)"),
    "overexertion": (2.0, "Un dia de molta activitat (2 punts per sobre del normal)"),
    "humidity": (20.0, "Més humitat (+20 punts, p. ex. del 60% al 80%)"),
    "pressure_change": (-5.0, "Una baixada de pressió atmosfèrica (-5 hPa)"),
}
NON_NEGATIVE = {"heat", "temp_jump", "cold_drop", "sleep_deficit", "sleep_tonight_deficit", "overexertion"}


def risk_level(p: float) -> str:
    for upper, name in config.RISK_LEVELS:
        if p < upper:
            return name
    return config.RISK_LEVELS[-1][1]


def _dec(x: float, nd: int = 1) -> str:
    """Decimal amb coma (català): 9.25 -> "9,3"."""
    return f"{x:.{nd}f}".replace(".", ",")


def describe(feature: str, row: dict, log_is_today: bool = True) -> str:
    """Frase curta i entenedora per a cada factor.

    log_is_today=False: l'estat personal (son, estrès, activitat, fatiga) ve d'un registre que no és el
    d'avui (p. ex. la persona encara no ha registrat avui), així que els textos no poden dir "avui".
    """
    d = row.get("temp_delta", 0.0)
    if not log_is_today and feature in PERSONAL_PAST:
        return PERSONAL_PAST[feature](row)
    return {
        "heat": f"Calor prevista: {row.get('tmax', 0):.0f} °C",
        "temp_jump": f"{'Pujada' if d > 0 else 'Baixada'} brusca de {abs(d):.0f} °C",
        "cold_drop": "Arriben els primers freds",
        "humidity": f"Humitat ({row.get('humidity', 0):.0f}%)",
        "pressure_change": f"Canvi de pressió atmosfèrica ({row.get('pressure_change', 0):+.0f} hPa)",
        "daylight": f"Hores de llum ({_dec(row.get('daylight', 0))} h)",
        "sleep_deficit": f"Poc son la nit passada ({_dec(row.get('sleep_hours', 0))} h)",
        "sleep_tonight_deficit": f"Previsió de poc son aquesta nit ({_dec(row.get('sleep_tonight', 0))} h)",
        "stress": f"Estrès d'avui ({row.get('stress', 0):.0f}/10)",
        "overexertion": f"Molta activitat avui ({row.get('activity', 0):.0f}/10)",
        "fatigue_today": f"Fatiga d'avui ({row.get('fatigue_today', 0):.0f}/10)",
    }[feature]


# Mateixos factors personals quan el registre no és el d'avui (vegeu describe(log_is_today=False))
PERSONAL_PAST = {
    "sleep_deficit": lambda row: f"Poc son segons l'últim registre ({_dec(row.get('sleep_hours', 0))} h)",
    "stress": lambda row: f"Estrès de l'últim registre ({row.get('stress', 0):.0f}/10)",
    "overexertion": lambda row: f"Molta activitat a l'últim registre ({row.get('activity', 0):.0f}/10)",
    "fatigue_today": lambda row: f"Fatiga de l'últim registre ({row.get('fatigue_today', 0):.0f}/10)",
}


# Llindars de confiança (amplada de l'interval al 90%, ajustats amb la BD real)
CONF_LOW_WIDTH = 0.35
CONF_HIGH_WIDTH = 0.15
CONF_MIN_DAYS = 14
CONF_HIGH_DAYS = 60


def confidence_label(width: float, n_days: int) -> str:
    """"alta" / "mitjana" / "baixa" segons l'amplada de l'interval i els dies de personalització."""
    if width > CONF_LOW_WIDTH or n_days < CONF_MIN_DAYS:
        return "baixa"
    if width < CONF_HIGH_WIDTH and n_days >= CONF_HIGH_DAYS:
        return "alta"
    return "mitjana"


def confidence_message(label: str, n_days: int) -> str:
    if label == "alta":
        return "Confiança alta: et coneixem bé."
    if label == "mitjana":
        return "Confiança mitjana."
    if n_days < CONF_MIN_DAYS:
        return (f"Confiança baixa: encara t'estic coneixent ({n_days} dies de registre). "
                "Cada registre m'ajuda.")
    return "Confiança baixa: és un dia poc habitual per a tu."


def explain(model: PersonalModel, row: dict, min_effect: float = 0.10, top: int = 3,
            log_is_today: bool = True) -> dict:
    """Probabilitat + motius. log_is_today=False: la fila es basa en un registre que no és d'avui."""
    p = float(model.predict(row)[0])
    contrib = model.contributions(row)
    ranked = sorted(contrib.items(), key=lambda kv: -abs(kv[1]))
    up = [{"factor": f, "text": describe(f, row, log_is_today), "effect": round(v, 3)}
          for f, v in ranked if v > min_effect][:top]
    down = [{"factor": f, "text": describe(f, row, log_is_today), "effect": round(v, 3)}
            for f, v in ranked if v < -min_effect][:top]
    tips = []
    for r in up:
        tip = (not log_is_today and TIPS_PAST.get(r["factor"])) or TIPS.get(r["factor"])
        if tip and tip not in tips:
            tips.append(tip)
    interval = confidence = None
    if getattr(model, "cov", None) is not None:
        level = 0.90
        _, lo, hi = model.predict_interval(row, level)
        lo, hi = float(lo[0]), float(hi[0])
        label = confidence_label(hi - lo, model.n_days)
        interval = {"low": round(lo, 3), "high": round(hi, 3), "level": level}
        confidence = {"label": label, "message": confidence_message(label, model.n_days)}
    return {"probability": round(p, 3), "risk_level": risk_level(p), "reasons": up, "protective": down,
            "tips": tips, "personalization_days": model.n_days, "interval": interval, "confidence": confidence}


# Consells generals d'autogestió de l'energia (no són consells clínics)
TIPS = {
    "heat": "Fa calor: deixa les tasques exigents per a primera hora i mantén-te fresc (aigua, ventilador, dutxa tèbia).",
    "humidity": "Ambient xafogós: hidrata't i evita llocs tancats i calorosos.",
    "temp_jump": "Canvi brusc de temps: reserva energia i no omplis massa l'agenda.",
    "cold_drop": "Arriba el fred: abriga't i planifica pauses.",
    "sleep_deficit": "Has dormit poc: intenta fer una migdiada curta o anar a dormir abans.",
    "sleep_tonight_deficit": "Prioritza el descans aquesta nit.",
    "overexertion": "Avui has fet molt: demà alterna activitat i descans.",
    "stress": "Busca un moment per desconnectar avui.",
}
# Consells que parlen del que ha passat "avui": versió neutra si el registre no és d'avui
TIPS_PAST = {
    "sleep_deficit": "Segons l'últim registre vas dormir poc: intenta fer una migdiada curta o anar a dormir abans.",
    "overexertion": "A l'últim registre vas fer molta activitat: alterna activitat i descans.",
}


# ---------------------------------------------------------------- "I si...?"
def _with(row: dict, **changes) -> dict:
    """Còpia de la fila amb canvis, recalculant les variables derivades."""
    r = dict(row, **changes)
    r["sleep_tonight_deficit"] = max(0.0, 7.0 - r["sleep_tonight"])
    r["overexertion"] = max(0.0, r["activity"] - 6.0)
    return r


# Sentit esperat de cada escenari: -1 = ha de baixar el risc, +1 = l'ha de pujar
EXPECTED_SIGN = {"sleep_more": -1, "sleep_less": +1, "activity_less": -1, "activity_more": +1, "stress_less": -1}


def what_if(model: "PersonalModel", row: dict, top: int = 3) -> list[dict]:
    """Escenaris que la persona pot planificar i com canviarien el risc de demà.

    Només variem coses que depenen d'ella (son d'aquesta nit, activitat i estrès
    d'avui), mai la meteo. Resultat ordenat per impacte.
    """
    base = float(model.predict(row)[0])
    scenarios = []

    def add(action: str, text: str, new_row: dict):
        p = float(model.predict(new_row)[0])
        scenarios.append({"action": action, "text": text, "probability": round(p, 3),
                          "delta": round(p - base, 3)})

    sleep = row["sleep_tonight"]
    if sleep < 8:
        add("sleep_more", "Si aquesta nit dorms 8 hores", _with(row, sleep_tonight=8.0))
    if sleep > 5.5:
        add("sleep_less", "Si aquesta nit només dorms 5 hores", _with(row, sleep_tonight=5.0))
    act = row["activity"]
    if act > 6:
        add("activity_less", "Si avui limites l'activitat a un nivell moderat (5/10)", _with(row, activity=5.0))
    elif act < 9:
        add("activity_more", "Si avui fas molta activitat (9/10)", _with(row, activity=9.0))
    if row["stress"] >= 5:
        add("stress_less", "Si avui redueixes l'estrès 3 punts", _with(row, stress=max(0.0, row["stress"] - 3)))

    # Només escenaris que mouen el risc en el sentit esperat (i de forma apreciable): un model
    # personal amb poques dades pot tenir algun pes amb el signe "estrany" i no volem dir
    # "si redueixes l'estrès, el risc puja".
    scenarios = [s for s in scenarios if s["delta"] * EXPECTED_SIGN[s["action"]] >= 0.01]
    return sorted(scenarios, key=lambda s: -abs(s["delta"]))[:top]



def auc(y: np.ndarray, score: np.ndarray) -> float:
    """AUC (probabilitat que un dia dolent tingui més puntuació que un de bo)."""
    y = np.asarray(y)
    pos, neg = score[y == 1], score[y == 0]
    if len(pos) == 0 or len(neg) == 0:
        return float("nan")
    ranks = pd.Series(np.r_[pos, neg]).rank().to_numpy()
    return float((ranks[: len(pos)].sum() - len(pos) * (len(pos) + 1) / 2) / (len(pos) * len(neg)))
