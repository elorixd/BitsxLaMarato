"""Perfil del pacient: ajusta el punt de partida del model personal i es pot llegir/desar per l'API."""
import numpy as np
import pandas as pd

from app import synth
from app.model import PROFILE_FEATURES, PersonalModel, PopulationModel


def _table(n_pat=6, n_days=120, seed=0):
    rng = np.random.default_rng(seed)
    rows, profiles = [], []
    for i in range(n_pat):
        phq2 = i % 7
        base = -2.0 + 0.5 * phq2
        for d in range(n_days):
            x = {f: rng.normal() for f in ["heat", "temp_jump", "cold_drop", "humidity", "pressure_change",
                                          "daylight", "sleep_deficit", "sleep_tonight_deficit", "stress",
                                          "overexertion", "fatigue_today"]}
            p = 1 / (1 + np.exp(-(base + 0.8 * x["fatigue_today"])))
            rows.append({"patient_id": f"P{i}", "target_date": d, "y": int(rng.random() < p), **x})
        profiles.append({"patient_id": f"P{i}", "edss": 2.0, "comorbidities": 1, "phq2": phq2, "gad2": 2})
    return pd.DataFrame(rows), pd.DataFrame(profiles)


def test_profile_learned_and_shifts_cold_start():
    table, profiles = _table()
    pop = PopulationModel.train(table, profiles=profiles)
    assert pop.profile_w is not None and len(pop.profile_w) == len(PROFILE_FEATURES)
    assert pop.profile_w[PROFILE_FEATURES.index("phq2")] > 0
    low = PersonalModel.train(pop, table.iloc[0:0], profile={"phq2": 0})
    high = PersonalModel.train(pop, table.iloc[0:0], profile={"phq2": 6})
    row = table.iloc[0].to_dict()
    assert high.predict(row)[0] > low.predict(row)[0]
    # Sense perfil = comportament d'abans
    none = PersonalModel.train(pop, table.iloc[0:0])
    assert none.profile_offset == 0.0


def test_population_without_profiles_still_works(tmp_path):
    table, _ = _table(n_pat=3, n_days=60)
    pop = PopulationModel.train(table)
    assert pop.profile_w is None and pop.profile_offset({"phq2": 6}) == 0.0
    path = tmp_path / "m.json"
    pop.save(path)
    assert PopulationModel.load(path).profile_w is None


def test_profile_saved_and_loaded(tmp_path):
    table, profiles = _table(n_pat=4, n_days=60)
    pop = PopulationModel.train(table, profiles=profiles)
    path = tmp_path / "m.json"
    pop.save(path)
    pop2 = PopulationModel.load(path)
    assert np.allclose(pop.profile_w, pop2.profile_w)


def test_synth_profile_columns_and_demo():
    p = synth.make_patients(60, np.random.default_rng(42))
    for c in ["comorbidities", "phq2", "gad2"]:
        assert c in p and p[c].between(0, 6).all()
    demo = p[p.patient_id == "P001"].iloc[0]
    assert demo.true_intercept == -0.9 and demo.comorbidities == 0
