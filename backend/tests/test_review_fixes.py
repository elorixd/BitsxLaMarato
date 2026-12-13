"""Tests de regressió de la revisió de codi (features, "I si...?", setmana, percepció, retroacció, BD)."""
from datetime import date, timedelta

import numpy as np
import pandas as pd
import pytest

from app import config, db, feedback, synth, uhthoff
from app.features import FEATURES, build_training_table
from app.model import PersonalModel, PopulationModel, Scaler, describe, risk_level, what_if
from app.perceived import _sentence
from app.weather import synthetic_weather
from app.week import plan, predict_week

END = date(2025, 12, 31)


def _logs(dates, fatigue=None):
    n = len(dates)
    return pd.DataFrame({
        "patient_id": ["P1"] * n, "date": [d.isoformat() for d in dates],
        "fatigue": fatigue or [5] * n, "sleep_hours": [7.0] * n, "stress": [3] * n, "activity": [4] * n,
        "symptoms": [""] * n, "new_symptom_over_24h": [0] * n,
    })


# ---------------------------------------------------------------- features
def test_training_table_without_consecutive_days():
    """>= 2 registres però cap parell de dies consecutius: taula buida, no ValueError."""
    weather = synthetic_weather(date(2025, 1, 1), date(2025, 2, 1))
    logs = _logs([date(2025, 1, 10), date(2025, 1, 15), date(2025, 1, 20)])
    table = build_training_table(logs, weather)
    assert table.empty and set(FEATURES) <= set(table.columns)
    assert uhthoff.build_table(logs, weather).empty
    # amb un parell consecutiu sí que hi ha una fila
    logs2 = _logs([date(2025, 1, 10), date(2025, 1, 11), date(2025, 1, 20)])
    assert len(build_training_table(logs2, weather)) == 1


# ---------------------------------------------------------------- "I si...?"
def _hand_model(**weights) -> PersonalModel:
    """Model lineal fet a mà (escala identitat) amb els pesos indicats per feature."""
    d = len(FEATURES) + 1
    w = np.zeros(d)
    w[0] = -1.0
    for f, v in weights.items():
        w[FEATURES.index(f) + 1] = v
    pop = PopulationModel(Scaler(np.zeros(d - 1), np.ones(d - 1)), w)
    return PersonalModel(pop, w.copy(), 30, {f: 0.0 for f in FEATURES})


def _row(**kw):
    row = {f: 0.0 for f in FEATURES}
    row.update(sleep_tonight=7.0, sleep_tonight_deficit=0.0, activity=4.0, stress=8.0)
    row.update(kw)
    return row


def test_what_if_drops_scenarios_with_wrong_sign():
    # Pes "estrany": més estrès -> menys risc. "Si redueixes l'estrès" pujaria el risc: no s'ha de proposar.
    model = _hand_model(stress=-0.4, sleep_tonight_deficit=0.8, overexertion=0.5)
    actions = {s["action"]: s for s in what_if(model, _row(), top=10)}
    assert "stress_less" not in actions
    assert actions["sleep_less"]["delta"] > 0 and actions["activity_more"]["delta"] > 0
    # Amb el pes en el sentit esperat, sí
    model = _hand_model(stress=0.4)
    actions = {s["action"]: s for s in what_if(model, _row(), top=10)}
    assert actions["stress_less"]["delta"] < 0


def test_what_if_signs_always_expected():
    rng = np.random.default_rng(0)
    for _ in range(30):
        model = _hand_model(**{f: rng.normal(0, 1) for f in FEATURES})
        for row in (_row(), _row(sleep_tonight=6.0, sleep_tonight_deficit=1.0, activity=8.0, overexertion=2.0)):
            for s in what_if(model, row, top=10):
                if s["action"] in {"sleep_more", "activity_less", "stress_less"}:
                    assert s["delta"] < 0, s
                else:
                    assert s["delta"] > 0, s


def test_reason_texts_use_decimal_comma():
    assert describe("sleep_deficit", {"sleep_hours": 5.5}) == "Poc son la nit passada (5,5 h)"
    assert "9,2 h" in describe("daylight", {"daylight": 9.2})


# ---------------------------------------------------------------- setmana
@pytest.fixture(scope="module")
def week_data():
    weather = synthetic_weather(END - timedelta(days=200), END)
    tables = synth.generate(n_patients=6, n_days=180, end=END, weather=weather)
    table = build_training_table(tables["daily_logs"], weather)
    pid = table["patient_id"].iloc[0]
    pop = PopulationModel.train(table)
    pers = PersonalModel.train(pop, table[table["patient_id"] == pid])
    logs = tables["daily_logs"]
    logs = logs[logs["patient_id"] == pid].sort_values("date")
    logs = logs.assign(date=pd.to_datetime(logs["date"]).dt.date)
    return pers, logs, weather


def test_week_first_day_label_depends_on_last_log_date(week_data):
    pers, logs, weather = week_data
    known = logs[logs["date"] <= END - timedelta(days=10)]
    last = known["date"].iloc[-1]
    # avui = el dia de l'últim registre
    res = predict_week(pers, known, weather, days=3, today=last)
    assert res["days"][0]["based_on"] == "registre d'avui"
    # l'últim registre és de fa 3 dies
    res = predict_week(pers, known, weather, days=3, today=last + timedelta(days=3))
    assert res["days"][0]["based_on"] == f"últim registre ({last:%d/%m})"
    assert all(d["based_on"] == "dia habitual" for d in res["days"][1:])


def _day(d, wd, p, level, reasons=(), weather_reasons=()):
    return {"date": d, "weekday": wd, "probability": p, "risk_level": level,
            "reasons": list(reasons), "weather_reasons": list(weather_reasons)}


def test_plan_message_uses_personal_reason_when_no_weather_reason():
    days = [_day("2026-06-01", "dilluns", 0.65, "alt", reasons=["Fatiga d'avui (8/10)"]),
            _day("2026-06-02", "dimarts", 0.10, "baix"),
            _day("2026-06-03", "dimecres", 0.12, "baix")]
    msg = plan(days)["plan_message"]
    assert "Compte dilluns (fatiga d'avui (8/10))" in msg and "patró habitual" not in msg
    # la meteo té prioritat
    days[0]["weather_reasons"] = ["Calor prevista: 31 °C"]
    assert "Compte dilluns (calor prevista: 31 °C)" in plan(days)["plan_message"]
    # sense cap motiu, el missatge per defecte
    days[0]["weather_reasons"], days[0]["reasons"] = [], []
    assert "el teu patró habitual" in plan(days)["plan_message"]


# ---------------------------------------------------------------- percepció
@pytest.mark.parametrize("pct,expected,not_expected", [
    (0.0, "no l'assenyales mai", "gairebé"),
    (5.0, "gairebé mai l'assenyales (5% dels dies dolents)", "només"),
    (28.3, "només l'assenyales el 28% dels dies dolents", "gairebé"),
])
def test_infravalorat_sentence_matches_percentage(pct, expected, not_expected):
    s = _sentence({"trigger": "calor", "agreement": "infravalorat", "perceived_pct": pct,
                   "model_odds_multiplier": 3.0, "risk_usual": 0.1, "risk_with_change": 0.3})
    assert expected in s and not_expected not in s


# ---------------------------------------------------------------- retroacció
def test_predicted_bad_day_is_risk_level_alt():
    alt_lower = dict((name, lo) for (lo, _), (_, name) in zip([(0.0, None)] + config.RISK_LEVELS,
                                                               config.RISK_LEVELS))["alt"]
    assert feedback.HIGH_RISK_PROB == alt_lower == 0.60
    for p in np.linspace(0, 1, 101):
        p = float(p)
        out = feedback.compare({"probability": p, "risk_level": risk_level(p)}, 3)
        # "vam preveure risc moderat" mai pot ser una falsa alarma
        assert (out["outcome"] == "fals_alarma") == (risk_level(p) == "alt")
    out = feedback.compare({"probability": 0.55, "risk_level": "moderat"}, 3)
    assert out["outcome"] == "encert_bo" and out["hit"] is True


# ---------------------------------------------------------------- BD
def test_load_synthetic_clears_external_predictions(tmp_path):
    p = tmp_path / "t.db"
    db.init_db(p)
    db.execute("INSERT INTO external_predictions (patient_id, target_date, model, probability)"
               " VALUES ('P001', '2025-06-01', 'x', 0.5)", path=p)
    weather = synthetic_weather(END - timedelta(days=20), END)
    tables = synth.generate(n_patients=2, n_days=10, end=END, weather=weather)
    db.load_synthetic(tables, path=p, seed_consents=False)
    assert db.query_df("SELECT COUNT(*) AS n FROM external_predictions", path=p)["n"].iloc[0] == 0
