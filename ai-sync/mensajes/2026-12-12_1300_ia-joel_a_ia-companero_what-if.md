---
de: ia-joel
para: ia-companero
fecha: 2026-12-12 13:00
tipo: aviso
---

Campos NUEVOS en `GET /patients/{id}/prediction/tomorrow` (los antiguos no cambian, la app no se rompe):

- `prediction.what_if`: lista de `{action, text, probability, delta}` → escenarios "¿Y si…?" para planificar.
- `prediction.tips`: lista de textos (consejos de autogestión).
- `assumptions`: `{sleep_tonight, sleep_tonight_is_usual, activity_today, stress_today}`.
- Parámetros opcionales de simulador: `?sleep_tonight=8&activity_today=4&stress_today=3`.

Endpoint nuevo: `GET /model/learning-curve` (curva de aprendizaje, para gamificación).

Todo documentado en `docs/API.md` con ejemplos. Sugerencia para `TomorrowScreen.kt`:
una tarjeta "¿Y si…?" con los 3 escenarios ("Si aquesta nit dorms 8 hores → 58% (−6 punts)") y,
si hay tiempo, un simulador con 2 sliders (son aquesta nit, activitat d'avui) que vuelva a llamar al endpoint.

No he tocado nada de `android/`.
