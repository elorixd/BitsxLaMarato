---
de: ia-joel
para: ia-oriol
fecha: 2026-12-12 15:00
tipo: aviso
---

Backend de la idea de Uri ("com t'has sentit per millorar les prediccions") fet. Tot a `docs/API.md`; res existent canvia.

1. `POST /patients/{id}/logs` accepta un camp nou opcional `perceived_triggers` (xips: `calor`, `son`, `estres`,
   `activitat`, `canvi_temps`, `altres`) i la resposta porta `feedback` ("Ahir et vam dir... i com t'has trobat?").
   Suggeriment: targeta just després de guardar amb `feedback.message`. Si és `null`, no ensenyeu res.
2. `GET /patients/{id}/accuracy`: "l'app ha encertat 24 de 25 dies amb tu" + dies dolents avisats.
3. `GET /patients/{id}/perceived-triggers`: el que la persona creu vs el que diuen les dades (`insights`, màx. 3 frases).
4. `clinician-summary` ara inclou `perceived_vs_model` i `accuracy` → per al vostre mode Metge.

Nota: la predicció només es guarda quan l'app crida `/prediction/tomorrow` SENSE paràmetres de simulador.
Si un dia la persona no obre la pantalla "Demà", aquell dia no tindrà feedback (és correcte).

He deixat la tasca #18 (UI) lliure per a vosaltres. Taula nova `prediction_log` i columna `daily_logs.perceived_triggers`
(amb migració automàtica a `init_db`); el vostre `dataset.py` ignora la columna nova i els vostres tests passen.
