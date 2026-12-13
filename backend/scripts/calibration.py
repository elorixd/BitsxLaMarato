"""Calibració: quan el model diu "60% de risc", passa de veritat el 60% de les vegades?

Ús (des de backend/):  python -m scripts.calibration

Mateixa avaluació honesta que train.py: split temporal 75/25 per pacient i
en ús real (son d'aquesta nit = l'habitual), amb el perfil del pacient com a l'app.
Agrupem les prediccions per trams de probabilitat i comparem la mitjana predita
amb la freqüència observada.

Interval de confiança del 95% de l'ECE i del Brier: bootstrap per PACIENT (es
remostregen persones senceres, perquè els dies d'una mateixa persona no són
independents). Amb 60 pacients, l'ECE varia uns quants punts d'una mostra a l'altra.

Sortides:
  data/calibration.json
  ../docs/img/calibration.png  (per a les diapositives)
"""
import json

import numpy as np

from app import config, db
from app.features import build_training_table, with_assumed_sleep
from app.main import weather_for
from app.model import PersonalModel, PopulationModel
from scripts.train import temporal_split, usual_sleep

BINS = np.array([0, .05, .1, .2, .3, .4, .5, .6, .7, .8, .9, 1.0001])
OUT_JSON = config.DATA_DIR / "calibration.json"
OUT_PNG = config.BACKEND_DIR.parent / "docs" / "img" / "calibration.png"


def reliability(p: np.ndarray, y: np.ndarray) -> dict:
    idx = np.digitize(p, BINS) - 1
    rows, ece = [], 0.0
    for b in range(len(BINS) - 1):
        m = idx == b
        if not m.any():
            continue
        pred, obs = float(p[m].mean()), float(y[m].mean())
        ece += m.sum() / len(p) * abs(pred - obs)
        rows.append({"bin": f"{BINS[b]:.2f}-{min(BINS[b + 1], 1):.2f}", "n": int(m.sum()),
                     "predicted": round(pred, 3), "observed": round(obs, 3)})
    return {"bins": rows, "ece": round(float(ece), 4), "brier": round(float(np.mean((p - y) ** 2)), 4)}


def bootstrap_ci(per_patient: dict, n_boot: int = 1000, seed: int = 0) -> dict:
    """IC 95% de l'ECE i del Brier remostrejant pacients sencers. per_patient: {pid: (p, y)}."""
    rng = np.random.default_rng(seed)
    pids = sorted(per_patient)
    eces, briers = [], []
    for _ in range(n_boot):
        s = rng.choice(pids, size=len(pids), replace=True)
        r = reliability(np.concatenate([per_patient[q][0] for q in s]),
                        np.concatenate([per_patient[q][1] for q in s]))
        eces.append(r["ece"]), briers.append(r["brier"])
    return {"ece_ci95": [round(float(v), 4) for v in np.percentile(eces, [2.5, 97.5])],
            "brier_ci95": [round(float(v), 4) for v in np.percentile(briers, [2.5, 97.5])]}


def evaluate(n_boot: int = 1000) -> dict:
    logs = db.query_df("SELECT * FROM daily_logs")
    table = build_training_table(logs, weather_for(logs))
    train, test = temporal_split(table)
    profiles = db.patient_profiles()
    prof = profiles.set_index("patient_id").to_dict("index")
    pop = PopulationModel.train(train, profiles=profiles)
    per_pers, per_pop = {}, {}
    for pid, g in test.groupby("patient_id"):
        model = PersonalModel.train(pop, train[train["patient_id"] == pid], profile=prof.get(pid))
        g_real = with_assumed_sleep(g, usual_sleep(train, pid))
        y = g["y"].to_numpy(float)
        per_pers[pid] = (model.predict(g_real), y)
        per_pop[pid] = (pop.predict(g_real), y)
    out = {}
    for name, per in [("personal", per_pers), ("population", per_pop)]:
        P = np.concatenate([v[0] for v in per.values()])
        Y = np.concatenate([v[1] for v in per.values()])
        out[name] = {**reliability(P, Y), **bootstrap_ci(per, n_boot)}
    n = sum(len(v[1]) for v in per_pers.values())
    return {**out, "n": int(n), "n_patients": len(per_pers),
            "note": "Split temporal 75/25 per pacient, en ús real (son habitual), amb perfil. "
                    "IC 95% per bootstrap de pacients."}


def plot(res: dict, path) -> None:
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    TEXT, TEXT2, GRID = "#191919", "#666666", "#e6e6e6"
    PERSONAL = "#257de0"

    pers = res["personal"]
    x = [b["predicted"] * 100 for b in pers["bins"]]
    y = [b["observed"] * 100 for b in pers["bins"]]
    fig, ax = plt.subplots(figsize=(6.5, 6), dpi=200)
    ax.plot([0, 100], [0, 100], color=TEXT2, lw=1.5, ls=(0, (4, 3)), zorder=1)
    ax.plot(x, y, color=PERSONAL, lw=2.2, marker="o", ms=7, mec="white", mew=1.5, zorder=3)
    ax.text(62, 52, "Calibratge perfecte", color=TEXT2, fontsize=10, rotation=42)
    ax.text(4, 92, f"Error mitjà: {pers['ece'] * 100:.1f} punts".replace(".", ","), color=TEXT, fontsize=12, fontweight="bold")
    if "ece_ci95" in pers:
        lo, hi = (v * 100 for v in pers["ece_ci95"])
        ax.text(4, 86, f"(interval de confiança 95%: {lo:.1f} a {hi:.1f})".replace(".", ","), color=TEXT2, fontsize=10)
    ax.set_xlim(0, 100)
    ax.set_ylim(0, 100)
    ax.set_xlabel("Risc que diu el model (%)", color=TEXT2, fontsize=11)
    ax.set_ylabel("Dies dolents que hi va haver de veritat (%)", color=TEXT2, fontsize=11)
    ax.set_title("Quan l'app diu 60%, passa el 60% de les vegades", loc="left", color=TEXT, fontsize=13,
                 fontweight="bold", pad=12)
    ax.grid(color=GRID, lw=1)
    for side in ["top", "right"]:
        ax.spines[side].set_visible(False)
    for side in ["left", "bottom"]:
        ax.spines[side].set_color(GRID)
    ax.tick_params(colors=TEXT2, length=0)
    fig.text(0.01, 0.01, f"Model personal · {res['n']} prediccions de test · dades sintètiques · ús real",
             color=TEXT2, fontsize=8)
    fig.subplots_adjust(bottom=0.12)
    path.parent.mkdir(parents=True, exist_ok=True)
    fig.savefig(path)
    plt.close(fig)


def main() -> None:
    res = evaluate()
    OUT_JSON.write_text(json.dumps(res, indent=2, ensure_ascii=False))
    for name in ["personal", "population"]:
        r = res[name]
        print(f"{name:<11} ECE={r['ece']:.4f} IC95%={r['ece_ci95']}  Brier={r['brier']:.4f} IC95%={r['brier_ci95']}")
        for b in r["bins"]:
            print(f"   {b['bin']:<10} n={b['n']:>5}  predit={b['predicted']:.3f}  observat={b['observed']:.3f}")
    plot(res, OUT_PNG)
    print(f"\nJSON: {OUT_JSON}\nGràfic: {OUT_PNG}")


if __name__ == "__main__":
    main()
