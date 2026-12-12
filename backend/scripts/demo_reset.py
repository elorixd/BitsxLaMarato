"""Prepara P001 per a la demo sobre la BD que ja existeix (no cal esborrar data/).

  python -m scripts.demo_reset

1. Escriu l'escenari de demo (app/demo.py): una mala ratxa fa ~10 dies.
2. Esborra l'historial de prediccions de P001 fins avui i el torna a calcular
   honestament (feedback.backfill), de manera que la targeta d'encert hi és coherent.
La predicció en directe per a demà (si n'hi ha) no es toca.
"""
from datetime import date

from app import db, demo, feedback
from app.main import weather_for


def main() -> None:
    n = demo.apply_scenario()
    today = date.today().isoformat()
    db.execute("DELETE FROM prediction_log WHERE patient_id = ? AND target_date <= ?", (demo.DEMO_PATIENT, today))
    logs = db.query_df("SELECT * FROM daily_logs")
    saved = feedback.backfill(logs, weather_for(logs), days=30, patient_ids=[demo.DEMO_PATIENT])
    print(f"Escenari aplicat ({n} dies) i {saved} prediccions recalculades per a {demo.DEMO_PATIENT}.")
    print(feedback.accuracy(demo.DEMO_PATIENT)["message"])


if __name__ == "__main__":
    main()
