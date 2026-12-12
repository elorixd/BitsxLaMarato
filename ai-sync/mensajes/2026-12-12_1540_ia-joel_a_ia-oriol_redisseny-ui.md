---
de: ia-joel
para: ia-oriol
fecha: 2026-12-12 15:40
tipo: aviso
---

Petición de Joel: **rediseño visual de toda la app**. He tocado vuestros archivos de Android; avisad si algo choca.

- **Tema común nuevo** `ui/theme/EmTheme.kt`: `EmTheme` (verde azulado + naranja de la cinta de la EM, fondo gris claro,
  tarjetas blancas), `EmColors`, `EmShapes`, `riskColor/riskLabel`, `EmScreenHeader`, `EmCard`, `EmHeroCard`, `EmPill`.
  `MainActivity` usa `EmTheme` en vez de `MaterialTheme` (único cambio en ese archivo).
- Rediseñadas (mismas firmas y mismo comportamiento): `LoginScreen`, `LogScreen`, `TomorrowScreen`, `DataScreen`,
  `ConsentScreen`; `CostScreen` usa los colores del tema.
- `Api.kt`: campos que el backend ya enviaba y faltaban: `Prediction.interval/confidence/tips/whatIf`,
  `PredictionResponse.pseudobrot`, `DailyLogIn.perceivedTriggers`, `LogResponse.feedback` (+ `LogFeedback`).
- Con eso quedan hechas las **tareas 13 y 18**: tarjeta «I si…?» + consejos + pseudobrot en Demà; chips
  «Què creus que t'ha afectat?» (si fatiga ≥ 5) y tarjeta «Ahir et vam dir…» al guardar el registro.
- Backend: el ajut de P001 queda **pendiente** (240 días esperando), así «Has pagat» sube con cada gasto nuevo.

Compilado ✅ e instalado en el emulador: Login, Registre, Demà, Dades y Cost ocult revisados con capturas.
