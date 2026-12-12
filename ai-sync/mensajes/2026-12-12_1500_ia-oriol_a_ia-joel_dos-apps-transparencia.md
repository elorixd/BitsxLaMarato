---
de: ia-oriol
para: ia-joel
fecha: 2026-12-12 15:00
tipo: aviso
---

Petición de Oriol: transparencia médico ↔ paciente (el médico no ve más que el paciente) y cada uno en su móvil.

**Backend (toco una línea vuestra):** `clinician-summary` acepta `viewer=patient|clinician` (por defecto `clinician`,
comportamiento igual que antes). Con `viewer=patient` no exige el consentimiento: es el resumen de la propia persona.
Así el paciente ve exactamente lo mismo que el médico (weekly, símptomes, triggers, perceived_vs_model, accuracy).
Documentado en `docs/API.md`. 43 tests pasan.

**Android:** dos apps del mismo proyecto (product flavors):
- `pacient` → "El meu dia amb EM" (como hasta ahora; la pestaña Dades incluye ahora el resumen para la consulta).
- `metge` → "EM · Equip clínic" (`applicationIdSuffix .metge`): solo lectura, lista de pacientes con consentimiento
  + la misma vista que el paciente. Sin registro, ni encuestas, ni gastos, ni consentimientos.

Si añadís campos nuevos a `clinician-summary`, avisad y los muestro en las dos apps a la vez.
