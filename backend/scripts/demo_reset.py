"""Prepara P001 per a la demo sobre la BD que ja existeix (no cal esborrar data/).

  python -m scripts.demo_reset

1. Neteja el que s'ha afegit provant l'app: registres de prova, despeses de prova
   i consentiments canviats (demo.clean_test_data).
2. Escriu l'escenari de demo (app/demo.py): una mala ratxa fa ~10 dies i l'ajut pendent.
3. Torna a calcular honestament l'historial de prediccions de P001 (feedback.backfill),
   de manera que la targeta d'encert hi és coherent.
4. Segon escenari (app/demo.py): P003 empitjora a poc a poc les últimes ~2,5 setmanes, perquè
   la demo del metge tingui una alerta de canvi de tendència "consultar" (app/trend.py).
   També se'n recalculen les prediccions.
"""
from app import db, demo, feedback, trend
from app.main import population, weather_for


def main() -> None:
    cleaned = demo.clean_test_data()
    print(f"Neteja: {cleaned['logs_restored']} registres sintètics restaurats, "
          f"{cleaned['expenses_removed']} despeses de prova esborrades, consentiments activats.")
    n = demo.apply_scenario()
    logs = db.query_df("SELECT * FROM daily_logs")
    saved = feedback.backfill(logs, weather_for(logs), days=30, patient_ids=[demo.DEMO_PATIENT])
    print(f"Escenari aplicat ({n} dies) i {saved} prediccions recalculades per a {demo.DEMO_PATIENT}.")
    print(feedback.accuracy(demo.DEMO_PATIENT)["message"])

    # Segon escenari: canvi de tendència de P003 (alerta "consultar" per a la demo del metge)
    n = demo.reset_trend_scenario()
    logs = db.query_df("SELECT * FROM daily_logs")
    saved = feedback.backfill(logs, weather_for(logs), days=30, patient_ids=[demo.TREND_PATIENT])
    t = trend.detect(logs[logs["patient_id"] == demo.TREND_PATIENT], weather_for(logs), population())
    print(f"Escenari de tendència aplicat a {demo.TREND_PATIENT} ({n} dies, {saved} prediccions recalculades): "
          f"nivell '{t['level']}' ({t['days_worse']} dies dolents, n'esperàvem {t['expected_bad_days']}).")
    # Els models personals en memòria ja es re-entrenen si canvien els registres, però per si de cas:
    print("\nIMPORTANT: Reinicia el servidor (uvicorn) perquè recarregui els models.")


if __name__ == "__main__":
    main()
