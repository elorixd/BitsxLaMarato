"""Entrena i avalua el model de PSEUDOBROT (Uhthoff).

Ús (des de backend/):  python -m scripts.train_uhthoff

Mateixa avaluació honesta que scripts/train.py (split temporal 75/25 per pacient):
  1. Baseline "només calor": puntuació = graus de calor prevista per a demà
  2. Model poblacional
  3. Model personal
  4. Model personal EN ÚS REAL (suposant el son habitual aquesta nit)
I comprovem si el pes personal de la calor redescobreix qui és termosensible
(paràmetres veritables de data/synthetic/patients.csv).
"""
import numpy as np
import pandas as pd

from app import config, db, uhthoff
from app.features import FEATURES, with_assumed_sleep
from app.main import weather_for
from app.model import auc
from scripts.train import temporal_split, usual_sleep


def main() -> None:
    logs = db.query_df("SELECT * FROM daily_logs")
    table = uhthoff.build_table(logs, weather_for(logs))
    train, test = temporal_split(table)
    print(f"Files d'entrenament: {len(train)}, de test: {len(test)}, "
          f"% dies amb pseudobrot (taxa base): {table['y'].mean():.1%}")

    pop = uhthoff.train_population(train)
    keys = ["baseline (només calor)", "poblacional", "personal", "personal (ús real)"]
    all_y, all_s = [], {k: [] for k in keys}
    learned_heat = {}
    i_heat = 1 + FEATURES.index("heat")
    for pid, g_test in test.groupby("patient_id"):
        pers = uhthoff.personal(pop, train[train["patient_id"] == pid])
        learned_heat[pid] = pers.w[i_heat]
        s = {
            "baseline (només calor)": g_test["heat"].to_numpy(float),
            "poblacional": pop.predict(g_test),
            "personal": pers.predict(g_test),
            "personal (ús real)": pers.predict(with_assumed_sleep(g_test, usual_sleep(train, pid))),
        }
        all_y.append(g_test["y"].to_numpy())
        for k in keys:
            all_s[k].append(s[k])

    y = np.concatenate(all_y)
    print(f"\nAUC al període de test ({y.mean():.1%} positius; 1.0 = perfecte, 0.5 = a l'atzar):")
    for k in keys:
        print(f"  {k:<25} {auc(y, np.concatenate(all_s[k])):.3f}")

    true_path = config.SYNTH_DIR / "patients.csv"
    if true_path.exists():
        true = pd.read_csv(true_path).set_index("patient_id")
        lh = pd.Series(learned_heat)
        lh = lh[lh.index.isin(true.index)]
        if "true_b_heat" in true:
            corr = np.corrcoef(lh, true.loc[lh.index, "true_b_heat"])[0, 1]
            print(f"\nCorrelació pes personal de la calor vs true_b_heat: {corr:.2f}")
        if "true_heat_sensitive" in true:
            sens = true.loc[lh.index, "true_heat_sensitive"].astype(bool)
            corr = np.corrcoef(lh, sens.astype(float))[0, 1]
            print(f"Correlació pes personal de la calor vs true_heat_sensitive: {corr:.2f}")
            print(f"  AUC per separar termosensibles amb el pes après: {auc(sens.to_numpy(int), lh.to_numpy()):.3f}")
            print(f"  Pes mitjà: sensibles {lh[sens].mean():+.2f}, no sensibles {lh[~sens].mean():+.2f}")

    # Model final: amb totes les dades
    uhthoff.train_population(table).save(uhthoff.MODEL_PATH)
    print(f"\nModel poblacional de pseudobrot desat a {uhthoff.MODEL_PATH}")
    final = uhthoff.load_population()
    print("Pesos (log-odds per desviació estàndard):")
    for f, wv in zip(FEATURES, final.w[1:]):
        print(f"  {f:<22} {wv:+.2f}")


if __name__ == "__main__":
    main()
