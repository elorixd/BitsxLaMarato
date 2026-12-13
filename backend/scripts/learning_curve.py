"""Curva d'aprenentatge: com millora la predicció amb els dies de registre.

Ús (des de backend/):  python -m scripts.learning_curve

Disseny honest:
  - Els pacients es divideixen en 2 grups. El model poblacional s'entrena amb un
    grup i s'avalua amb l'altre (així el pacient avaluat és "nou" per al model).
    A més, només amb les files de l'altre grup que ja es coneixien quan comença
    el test del pacient (target_date <= primer dia de test): no veu el mateix
    període de calendari (p. ex. l'estiu) que estem avaluant.
  - Per a cada pacient, el test és sempre el 25% final dels seus dies.
  - El model personal s'entrena només amb els N PRIMERS dies de registre
    (N = 0, 3, 7, 14, ...). N = 0 és el model poblacional (arrencada en fred).
  - Mètrica principal: AUC dins de cada persona (distingeix els SEUS dies bons
    dels dolents), mitjana entre pacients.
  - En ús real: el son d'aquesta nit és desconegut, així que suposem el son
    habitual de la persona segons els seus N primers dies (7 h si N = 0).

Sortides:
  data/learning_curve.json   (el fa servir l'endpoint /model/learning-curve)
  ../docs/img/learning_curve.png  (per a les diapositives)
"""
import json

import numpy as np
import pandas as pd

from app import config, db
from app.main import weather_for
from app.features import build_training_table, with_assumed_sleep
from app.model import PersonalModel, PopulationModel, auc

DAYS = [0, 7, 14, 30, 60, 90, 120, 180, 270, 365, 540]
OUT_JSON = config.DATA_DIR / "learning_curve.json"
OUT_PNG = config.BACKEND_DIR.parent / "docs" / "img" / "learning_curve.png"


def evaluate(table: pd.DataFrame, seed: int = 0) -> dict:
    rng = np.random.default_rng(seed)
    patients = table["patient_id"].unique()
    folds = np.array_split(rng.permutation(patients), 2)

    per_patient = {n: [] for n in DAYS}
    pooled = {n: ([], []) for n in DAYS}
    base_pp, pop_pp, base_pool = [], [], ([], [])
    for k in range(2):
        test_ids, train_ids = folds[k], folds[1 - k]
        others = table[table["patient_id"].isin(train_ids)]
        pops: dict = {}  # model poblacional per data de tall (molts pacients la comparteixen)
        for pid in test_ids:
            g = table[table["patient_id"] == pid]
            cut = int(len(g) * 0.75)
            hist, test = g.iloc[:cut], g.iloc[cut:]
            y = test["y"].to_numpy()
            if y.min() == y.max():
                continue  # sense dies bons i dolents al test, l'AUC no està definida
            t0 = test["date"].min()  # el vespre del primer dia de test només es coneix target_date <= t0
            if t0 not in pops:
                pops[t0] = PopulationModel.train(others[others["target_date"] <= t0])
            pop = pops[t0]
            base = test["fatigue_today"].to_numpy(float)
            base_pp.append(auc(y, base))
            base_pool[0].append(y)
            base_pool[1].append(base)
            pop_pp.append(auc(y, pop.predict(with_assumed_sleep(test, 7.0))))
            for n in DAYS:
                known = hist.iloc[:n]
                usual = round(float(known["sleep_hours"].tail(30).median()) * 2) / 2 if n else 7.0
                model = PersonalModel.train(pop, known)
                s = model.predict(with_assumed_sleep(test, usual))
                per_patient[n].append(auc(y, s))
                pooled[n][0].append(y)
                pooled[n][1].append(s)

    def pooled_auc(pair):
        return auc(np.concatenate(pair[0]), np.concatenate(pair[1]))

    return {
        "days": DAYS,
        "personal_auc": [round(float(np.nanmean(per_patient[n])), 4) for n in DAYS],
        "personal_auc_pooled": [round(pooled_auc(pooled[n]), 4) for n in DAYS],
        "population_auc": round(float(np.nanmean(pop_pp)), 4),
        "baseline_auc": round(float(np.nanmean(base_pp)), 4),
        "baseline_auc_pooled": round(pooled_auc(base_pool), 4),
        "n_patients": len(base_pp),
        "metric": "AUC dins de cada persona (mitjana), test = 25% final dels dies, en ús real (son habitual)",
    }


def plot(res: dict, path) -> None:
    import matplotlib
    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    TEXT, TEXT2, GRID = "#191919", "#666666", "#e6e6e6"
    PERSONAL, POPULATION = "#257de0", "#f47230"  # paleta categòrica validada (slots 1 i 2)

    days, pers = res["days"], res["personal_auc"]
    fig, ax = plt.subplots(figsize=(9, 5), dpi=200)
    fig.patch.set_facecolor("white")
    ax.plot(days, pers, color=PERSONAL, lw=2.2, marker="o", ms=6, mec="white", mew=1.5, zorder=3)
    ax.axhline(res["population_auc"], color=POPULATION, lw=2, zorder=2)
    ax.axhline(res["baseline_auc"], color=TEXT2, lw=1.5, ls=(0, (4, 3)), zorder=1)

    x_end = days[-1] + 6
    ax.text(x_end, pers[-1], f"Model personal  {pers[-1]:.2f}", color=TEXT, va="center", fontsize=11,
            fontweight="bold")
    ax.text(x_end, res["population_auc"], f"Model poblacional  {res['population_auc']:.2f}", color=TEXT,
            va="center", fontsize=11)
    ax.text(x_end, res["baseline_auc"], f"\"Demà com avui\"  {res['baseline_auc']:.2f}", color=TEXT2,
            va="center", fontsize=11)
    # Anotació del punt clau: el model aprèn la sensibilitat a la calor quan ha viscut un estiu
    # amb la persona (els registres comencen al desembre)
    i = days.index(180)
    ax.annotate("Després del primer estiu,\naprèn com t'afecta la calor", xy=(180, pers[i]),
                xytext=(20, pers[i] + 0.01), fontsize=10, color=TEXT,
                arrowprops=dict(arrowstyle="-", color=TEXT2, lw=1))

    ax.set_xlim(-5, days[-1] + 5)
    lo = min(res["baseline_auc"], min(pers)) - 0.03
    hi = max(pers) + 0.02
    ax.set_ylim(lo, hi)
    ax.set_xlabel("Dies de registre de la persona", color=TEXT2, fontsize=11)
    ax.set_ylabel("AUC (encert distingint dies bons i dolents)", color=TEXT2, fontsize=11)
    ax.set_title("Com més registres, més s'assembla la predicció a cada persona",
                 loc="left", color=TEXT, fontsize=14, fontweight="bold", pad=14)
    ax.grid(axis="y", color=GRID, lw=1)
    for side in ["top", "right", "left"]:
        ax.spines[side].set_visible(False)
    ax.spines["bottom"].set_color(GRID)
    ax.tick_params(colors=TEXT2, length=0)
    fig.text(0.01, 0.01, f"Dades sintètiques calibrades amb la literatura · {res['n_patients']} pacients · "
             "test = 25% final dels dies de cada persona · en ús real (son de la nit = l'habitual)", color=TEXT2, fontsize=8)
    fig.subplots_adjust(right=0.74, bottom=0.14)
    path.parent.mkdir(parents=True, exist_ok=True)
    fig.savefig(path)
    plt.close(fig)


def main() -> None:
    logs = db.query_df("SELECT * FROM daily_logs")
    table = build_training_table(logs, weather_for(logs))
    res = evaluate(table)
    OUT_JSON.write_text(json.dumps(res, indent=2, ensure_ascii=False))
    print(f"Pacients avaluats: {res['n_patients']}")
    print(f"Baseline 'demà com avui': {res['baseline_auc']:.3f}   Poblacional: {res['population_auc']:.3f}")
    print("Dies -> AUC personal (dins de cada persona) / (agregat)")
    for n, a, b in zip(res["days"], res["personal_auc"], res["personal_auc_pooled"]):
        print(f"  {n:>4} -> {a:.3f} / {b:.3f}")
    plot(res, OUT_PNG)
    print(f"\nJSON: {OUT_JSON}\nGràfic: {OUT_PNG}")


if __name__ == "__main__":
    main()
