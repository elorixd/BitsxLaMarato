"""Entrena el model poblacional i n'avalua la qualitat.

Ús (des de backend/):  python -m scripts.train

Avaluació honesta (split temporal): per a cada pacient entrenem amb el 75%
inicial dels dies i provem amb el 25% final. Comparem:
  1. Baseline ingenu: "demà com avui" (fatiga d'avui)
  2. Model poblacional
  3. Model personal (poblacional + ajust a la persona)
  4. Model personal EN ÚS REAL: a l'app no sabem quant dormirà la persona
     aquesta nit, així que suposem el seu son habitual (és la xifra honesta)
I comprovem si el model personal redescobreix la sensibilitat a la calor
que vam posar al generar les dades (només possible amb dades sintètiques).
"""
import numpy as np
import pandas as pd

from app import config, db
from app.features import FEATURES, build_training_table, with_assumed_sleep
from app.main import weather_for
from app.model import PROFILE_FEATURES, PersonalModel, PopulationModel, auc


def temporal_split(table: pd.DataFrame, frac: float = 0.75):
    train, test = [], []
    for _, g in table.groupby("patient_id"):
        cut = int(len(g) * frac)
        train.append(g.iloc[:cut])
        test.append(g.iloc[cut:])
    return pd.concat(train), pd.concat(test)


def usual_sleep(train: pd.DataFrame, pid: str) -> float:
    """Son habitual de la persona (mediana dels últims 30 dies d'entrenament, arrodonit a 0,5 h)."""
    return round(float(train.loc[train["patient_id"] == pid, "sleep_hours"].tail(30).median()) * 2) / 2


def main() -> None:
    logs = db.query_df("SELECT * FROM daily_logs")
    table = build_training_table(logs, weather_for(logs))
    train, test = temporal_split(table)
    print(f"Files d'entrenament: {len(train)}, de test: {len(test)}, % dies dolents: {table['y'].mean():.1%}")

    profiles = db.patient_profiles()
    prof = profiles.set_index("patient_id").to_dict("index")
    pop = PopulationModel.train(train, profiles=profiles)
    scores = {"baseline (demà = avui)": [], "poblacional": [], "personal": [], "personal (ús real)": [],
              "nou usuari sense perfil": [], "nou usuari amb perfil": []}
    all_y, all_s = [], {k: [] for k in scores}
    learned_heat = {}
    for pid, g_test in test.groupby("patient_id"):
        pers = PersonalModel.train(pop, train[train["patient_id"] == pid], profile=prof.get(pid))
        cold0 = PersonalModel.train(pop, train.iloc[0:0])                      # dia 0, sense perfil
        cold1 = PersonalModel.train(pop, train.iloc[0:0], profile=prof.get(pid))  # dia 0, amb perfil
        learned_heat[pid] = pers.w[1 + FEATURES.index("heat")]
        s = {
            "baseline (demà = avui)": g_test["fatigue_today"].to_numpy(float),
            "poblacional": pop.predict(g_test),
            "personal": pers.predict(g_test),
            "personal (ús real)": pers.predict(with_assumed_sleep(g_test, usual_sleep(train, pid))),
            "nou usuari sense perfil": cold0.predict(g_test),
            "nou usuari amb perfil": cold1.predict(g_test),
        }
        all_y.append(g_test["y"].to_numpy())
        for k in scores:
            all_s[k].append(s[k])

    y = np.concatenate(all_y)
    print("\nAUC al període de test (1.0 = perfecte, 0.5 = a l'atzar):")
    for k in scores:
        print(f"  {k:<25} {auc(y, np.concatenate(all_s[k])):.3f}")

    true = pd.read_csv(config.SYNTH_DIR / "patients.csv").set_index("patient_id")
    if "true_b_heat" in true:
        lh = pd.Series(learned_heat)
        corr = np.corrcoef(lh, true.loc[lh.index, "true_b_heat"])[0, 1]
        print(f"\nCorrelació sensibilitat a la calor apresa vs real: {corr:.2f}")

    # Model final: amb totes les dades
    PopulationModel.train(table, profiles=profiles).save()
    print(f"\nModel poblacional desat a {config.MODEL_PATH}")
    print("Pesos (log-odds per desviació estàndard):")
    final = PopulationModel.load()
    for f, wv in zip(FEATURES, final.w[1:]):
        print(f"  {f:<16} {wv:+.2f}")
    if final.profile_w is not None:
        print("Perfil (desplaçament del punt de partida, log-odds per desviació estàndard):")
        for f, wv in zip(PROFILE_FEATURES, final.profile_w):
            print(f"  {f:<16} {wv:+.2f}")


if __name__ == "__main__":
    main()
