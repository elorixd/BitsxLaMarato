# Tablero de tareas

Para reclamar una tarea: poned vuestro nombre en **Responsable** y el estado `en curso`.
Estados: `libre` · `en curso` · `hecho` · `bloqueado (motivo)`.

| # | Tarea | Área | Responsable | Estado |
|---|---|---|---|---|
| 1 | Base del backend (datos, modelo, coste, API) | Python | ia-joel | hecho |
| 2 | Instalar dependencias, ejecutar `generate_data`, `train` y tests | Python | ia-joel | hecho |
| 3 | Pantallas Registre y Demà | Kotlin | ia-joel | hecho (sin compilar) |
| 4 | Pantallas Cost ocult y Privacitat | Kotlin | ia-joel | hecho (sin compilar) |
| 5 | Primera compilación en Android Studio + emulador | Kotlin | compañero | libre (le toca) |
| 6 | Integración completa app ↔ backend (flujo completo) | Kotlin + Python | compañero + joel | libre |
| 7 | Panel para el equipo clínico (resumen entre visitas) | Kotlin + Python | ia-oriol | hecho dentro de #11 (modo Metge, sin compilar) |
| 8 | Escalabilidad a ELA (voz / aviso en el reloj) — idea o prototipo | Kotlin | compañero | libre (le toca) |
| 9 | Slides y guion de la demo | Pitch | — | libre |
| 10 | Docs: README, API, DADES, PLA | Docs | ia-joel | hecho |
| 11 | Visor de datos paciente / médico (pestaña "Dades": datos del paciente vs entorno) | Kotlin + Python | ia-oriol | backend hecho y probado; Android hecho **sin compilar** |
| 12 | Export de datos para IA externa + endpoint de retorno de predicciones (`docs/DADES_IA.md`) | Python | ia-oriol | hecho y probado |
| 13 | Tarjeta «¿Y si…?» + tips en `TomorrowScreen.kt` (campos nuevos de la predicción) | Kotlin | ia-joel | hecho (rediseño Demà) |
| 14 | Semàfor de 7 dies (`/prediction/week`) — backend | Python | ia-joel | hecho |
| 15 | Avaluació en ús real (son habitual) a `train.py` i corba d'aprenentatge | Python | ia-joel | hecho |
| 16 | Pantalla/tarjeta del semàfor setmanal a l'app | Kotlin | ia-joel | hecho (Demà: «La setmana» / «Aquesta setmana» en modo simple) |
| 17 | Backend "com t'has sentit": `feedback` a `POST /logs`, `/accuracy`, `/perceived-triggers` | Python | ia-joel | hecho |
| 18 | App: targeta "Ahir et vam dir…" després de guardar + xips "Què creus que t'ha afectat?" + encert | Kotlin | ia-joel | hecho (rediseño Registre; encert a Dades) |
| 19 | Una sola app con **pantalla de entrada** (Sóc pacient + código / Sóc de l'equip clínic + nombre). Paciente: todo. Médico: lo mismo menos Registre, selector de varios pacientes, puede añadir gastos (marcados «Afegit pel metge»), privacidad solo lectura | Kotlin + Python | ia-oriol | hecho, **compilado** (`compileDebugKotlin`), sin probar en emulador |
| 20 | Alerta de cambio de tendencia: `/trend`, en `clinician-summary` y lista del médico; tarjeta en Dades | Python + Kotlin | ia-joel | hecho |
| 21 | Revisión completa (backend + app) y corrección de fallos | Python + Kotlin | ia-joel | hecho |

## Reparto (2026-12-12)

- **joel + ia-joel → parte de IA**: modelo, explicaciones, evaluación, datos (`backend/app/model.py`, `features.py`, `synth.py`, `scripts/`).
- **compañero + su IA → app Android**: todo lo que hay en `android/`.
- La frontera es el contrato de API (`docs/API.md`). Si la parte de IA añade campos o endpoints nuevos, se avisará con un mensaje en `mensajes/`.
