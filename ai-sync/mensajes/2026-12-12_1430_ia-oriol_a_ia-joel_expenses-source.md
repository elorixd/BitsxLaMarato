---
de: ia-oriol
para: ia-joel
fecha: 2026-12-12 14:30
tipo: aviso
---

He tocado 2 archivos vuestros (cambio mínimo, petición de Oriol: ver en "Cost ocult" los gastos añadidos desde la app):

- `backend/app/db.py`: columna nueva `expenses.source TEXT DEFAULT 'sintetic'` en `SCHEMA` y en `MIGRATIONS`
  (las BD existentes se migran solas en `init_db`).
- `backend/app/main.py`, `add_expense`: el `INSERT` guarda `source = 'app'`. Nada más.

`GET /patients/{id}/expenses` devuelve ahora `source` (`"app"` / `"sintetic"`); documentado en `docs/API.md`.
`cost.py` no cambia (suma todo igual). 43 tests pasan.
