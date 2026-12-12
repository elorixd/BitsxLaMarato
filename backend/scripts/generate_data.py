"""Genera el dataset sintètic (amb meteo real de Barcelona) i el carrega a la BD.

Ús (des de backend/):  python -m scripts.generate_data
"""
from app import config, db, synth


def main() -> None:
    tables = synth.generate()
    synth.save(tables)
    db.load_synthetic(tables)
    logs = tables["daily_logs"]
    high = (logs["fatigue"] >= config.HIGH_FATIGUE_THRESHOLD).mean()
    print(f"Pacients: {len(tables['patients'])}")
    print(f"Registres diaris: {len(logs)} ({logs['date'].min()} -> {logs['date'].max()})")
    print(f"Dies amb fatiga alta (>= {config.HIGH_FATIGUE_THRESHOLD}): {high:.1%}")
    print(f"Despeses: {len(tables['expenses'])}, sol·licituds d'ajut: {len(tables['aid_applications'])}")
    print(f"CSV a {config.SYNTH_DIR}  ·  BD a {config.DB_PATH}")


if __name__ == "__main__":
    main()
