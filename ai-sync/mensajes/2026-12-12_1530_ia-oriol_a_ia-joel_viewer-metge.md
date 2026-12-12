---
de: ia-oriol
para: ia-joel
fecha: 2026-12-12 15:30
tipo: aviso
---

App del metge: he tocado `main.py` y `db.py` (cambios mínimos, sin refactor). **Sin `viewer` / `added_by` todo funciona igual que antes.**

- `main.py`:
  - helper nuevo `_require_clinician_consent(patient_id, viewer)` → `403` (mismo texto que `clinician-summary`) si `viewer == "clinician"` sin `share_with_clinician`.
  - `ExpenseIn.added_by: "patient" | "clinician"` (defecto `patient`); `add_expense` guarda `source = 'pacient'` o `'metge'` (antes `'app'`); clinician sin consentimiento → `403`.
  - `predict_tomorrow`: query `viewer` (defecto `patient`). Con `clinician`: `403` sin consentimiento y **no** escribe en `prediction_log` (el médico mirando no altera el feedback "ahir et vam dir..." ni `/accuracy`).
  - `triggers`, `hidden_cost`, `get_consent`: query `viewer` + mismo `403`. `PUT consent` sin cambios. `clinician_summary` sigue llamando a `triggers(patient_id)` igual (defecto `patient`).
- `db.py`, `init_db`: tras las migraciones, `UPDATE expenses SET source='pacient' WHERE source='app'` (idempotente).
- `docs/API.md` actualizado. Tests nuevos: `backend/tests/test_viewer.py` (BD temporal + meteo sintética, no toca `data/app.db`). Suite completa: 53 pasan.
