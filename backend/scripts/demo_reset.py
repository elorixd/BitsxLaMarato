"""Prepara P001 per a la demo sobre la BD que ja existeix (no cal esborrar data/).

  python -m scripts.demo_reset

1. Neteja el que s'ha afegit provant l'app: registres de prova, despeses de prova
   i consentiments canviats (demo.clean_test_data).
2. Escriu l'escenari de demo (app/demo.py): una mala ratxa fa ~10 dies i l'ajut pendent.
3. Torna a calcular honestament l'historial de prediccions de P001 (feedback.backfill),
   de manera que la targeta d'encert hi és coherent.
"""
from app import db, demo, feedback
from app.main import weather_for


def main() -> None:
    cleaned = demo.clean_test_data()
    print(f"Neteja: {cleaned['logs_restored']} registres sintètics restaurats, "
          f"{cleaned['expenses_removed']} despeses de prova esborrades, consentiments activats.")
    n = demo.apply_scenario()
    logs = db.query_df("SELECT * FROM daily_logs")
    saved = feedback.backfill(logs, weather_for(logs), days=30, patient_ids=[demo.DEMO_PATIENT])
    print(f"Escenari aplicat ({n} dies) i {saved} prediccions recalculades per a {demo.DEMO_PATIENT}.")
    print(feedback.accuracy(demo.DEMO_PATIENT)["message"])


if __name__ == "__main__":
    main()
