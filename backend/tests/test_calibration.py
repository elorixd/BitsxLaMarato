"""IC per bootstrap de pacients de la calibració (funció pura, sense BD)."""
import numpy as np

from scripts.calibration import bootstrap_ci, reliability


def test_bootstrap_ci_contains_point_estimate():
    rng = np.random.default_rng(1)
    per = {}
    for i in range(20):
        p = rng.uniform(0, 1, 100)
        per[f"P{i}"] = (p, (rng.uniform(0, 1, 100) < p).astype(float))
    point = reliability(np.concatenate([v[0] for v in per.values()]), np.concatenate([v[1] for v in per.values()]))
    ci = bootstrap_ci(per, n_boot=200)
    lo, hi = ci["ece_ci95"]
    assert lo <= point["ece"] <= hi + 0.02 and lo < hi
    assert ci["brier_ci95"][0] < ci["brier_ci95"][1]
