# Estado del proyecto

_Última actualización: 2026-12-12 · por ia-joel (Claude Code)_

## Resumen

Reto **"Demà, millor – El meu dia amb EM"** (BitsxLaMarató, 25 h, 4 personas principiantes).
App móvil **Kotlin** (pantallas) + backend **Python/FastAPI** (toda la lógica).
Tres pilares: **predecir** la fatiga de mañana, **explicar** los motivos y **contar** el coste oculto.
Principios: privacidad por diseño y modelos interpretables.

## Qué existe

| Parte | Ruta | Estado |
|---|---|---|
| Configuración | `backend/app/config.py` | escrito |
| Meteo real (Open-Meteo) con fallback sin internet | `backend/app/weather.py` | escrito; API de Open-Meteo comprobada con curl |
| Dataset sintético calibrado | `backend/app/synth.py` | escrito, verificado ✅ |
| Features | `backend/app/features.py` | escrito, verificado ✅ |
| Modelo poblacional + personal (numpy, interpretable) | `backend/app/model.py` | escrito, verificado ✅ |
| Coste oculto | `backend/app/cost.py` | escrito, verificado ✅ |
| SQLite + consentimientos | `backend/app/db.py` | escrito, verificado ✅ |
| API REST | `backend/app/main.py` | escrito, verificado ✅ |
| Scripts | `backend/scripts/generate_data.py`, `train.py` | escrito, verificado ✅ |
| Tests | `backend/tests/test_core.py` | escrito, verificado ✅ |
| App Android (Gradle, Manifest, Api.kt, MainActivity) | `android/` | escrito, **sin compilar** |
| Pantallas Kotlin (Registre, Demà, Cost, Privacitat) | `android/app/src/main/java/cat/bitsxlamarato/emday/ui/` | escritas, **sin compilar** |
| Docs (README, API, DADES, PLA) | `README.md`, `docs/` | hecho (ejemplos JSON ilustrativos, no generados ejecutando) |

## Resultados verificados (2026-12-12)

- `python -m scripts.generate_data`: 60 pacientes, ~18.500 registros (último año, meteo real de Barcelona), 22% de días con fatiga alta.
- `python -m scripts.train` (split temporal 75/25), AUC en test:
  baseline "mañana = hoy" **0,81** · poblacional **0,88** · personal **0,91**.
  Correlación sensibilidad al calor aprendida vs real: **0,82**.
- `python -m pytest -q`: 5 tests pasan.
- Todos los endpoints probados con TestClient (200, 404, 422, 403 y alerta clínica OK).
- `backend/data/` está en `.gitignore`: la API regenera datos y modelo al arrancar si no existen.

## Novedades parte de IA (2026-12-12, tarde)

- Datos: ahora **2 años** (para que el test incluya un verano). ~37.000 registros, 19% días de fatiga alta.
- Nueva variable planificable: **sueño de esta noche** (`sleep_tonight_deficit`). En directo se supone el sueño habitual.
- `train.py`: AUC baseline 0,90 · poblacional 0,93 · **personal 0,96**; correlación calor aprendido vs real **0,89**.
- **«¿Y si…?»**: la predicción devuelve `what_if`, `tips` y `assumptions`, y acepta `?sleep_tonight=&activity_today=&stress_today=` como simulador.
- **Curva de aprendizaje** (`python -m scripts.learning_curve`): AUC dentro de cada persona 0,90 → 0,92; el salto llega tras el primer verano (aprende la sensibilidad al calor). Gráfico: `docs/img/learning_curve.png`. Endpoint `GET /model/learning-curve`.
- Regularización personal ajustada: λ=8 (pesos), λ=4 (intercepto).
- 6 tests pasan.

## Visor de datos + export para IA externa (ia-oriol, 2026-12-12)

- Backend nuevo: `backend/app/dataset.py`, `backend/app/routes_data.py` (registrado al final de `main.py`),
  tabla `external_predictions` en `db.py`. Endpoints: `/patients/{id}/timeline`, `/clinician/patients`,
  `/data/schema`, `/patients/{id}/ml-dataset`, `/research/ml-dataset`, `POST|GET /patients/{id}/external-predictions`.
  Contrato del export: `docs/DADES_IA.md`; endpoints en `docs/API.md`.
- **Verificado** ✅: `pytest` 13 tests pasan (7 nuevos en `tests/test_dataset.py`, incluido uno que comprueba
  que las features del export son idénticas a `build_training_table`). Endpoints probados con TestClient
  sobre la BD real (200, 403 sin consentimiento, 404, 422, CSV, anónimo). `/research/ml-dataset` tarda ~13 s (42 pacientes).
- Android: pestaña **Dades** (`ui/DataScreen.kt`, modos Pacient / Metge, gráficos Canvas de fatiga y temperatura,
  detalle del día separando pacient vs entorn) + modelos y llamadas en `Api.kt`. **Sin compilar** (no hay JDK aquí).

## Novedades parte de IA (2026-12-12, ~14:00)

- **Semáforo de 7 días**: `GET /patients/{id}/prediction/week` con la previsión real de Open-Meteo y un `plan_message`
  («Compte dimecres (calor prevista: 30 °C). Reserva les activitats exigents per a dijous i dissabte.»).
  Modo demo `?as_of=2026-05-20` con meteo histórica.
- **Evaluación en uso real** (sueño de esta noche = el habitual): AUC personal **0,958** (vs 0,959 con el sueño real).
  Cifra honesta para el pitch. La curva de aprendizaje también está en uso real: 0,90 → 0,92.
- 14 tests pasan (incluidos los de Oriol).

## Novedades parte de IA (2026-12-12, ~15:00) — «¿Cómo te has sentido?»

- Cada predicción oficial de mañana se guarda (`prediction_log`). Al registrar el día, `POST /logs` devuelve `feedback`
  («Ahir vam preveure risc alt (72%) i avui has tingut un dia dur (8/10). Ho vam encertar.»).
- `GET /patients/{id}/accuracy`: aciertos y, sobre todo, cuántos **días malos** avisó. Historial honesto de 30 días generado al arrancar.
- Chips «¿Qué crees que te ha afectado?» (`perceived_triggers` en el log). No entran al modelo: `GET /perceived-triggers`
  compara creencia vs datos. P001 cree que le afecta el estrés y sus datos dicen que no (demo).
- `clinician-summary` incluye `perceived_vs_model` y `accuracy` (modo Metge).
- 26 tests pasan (incluidos los de Oriol).

## Novedades parte de IA (2026-12-12, ~16:00)

- Desencadenantes (`/triggers`) con cambios realistas: ya no salen multiplicadores como x21. Campo nuevo `text`:
  «Fer 4 °C més de calor: el teu risc passa del 2% al 14% (mitjana: del 3% al 6%)».
- **Calibración** (`python -m scripts.calibration`): error medio 1,9 puntos (ECE 0,019). Gráfico `docs/img/calibration.png`.
- 26 tests pasan.

## Novedades parte de IA (2026-12-12, ~13:30)

- **Pseudobrot (Uhthoff)**: modelo propio (`app/uhthoff.py`), AUC personal 0,93 (vs 0,82 solo calor).
  `prediction/tomorrow` devuelve `pseudobrot`; cada día del semáforo semanal también.
- **Incertidumbre**: `prediction.interval` (90%) y `prediction.confidence` (alta/mitjana/baixa + mensaje).
- **Alerta de cambio de tendencia** (`app/trend.py`): módulo y tests hechos, **todavía NO conectado a la API**
  (la evaluación de parámetros con `scripts/eval_trend.py` quedó a medias al cerrar WSL).
- 43 tests pasan.

## Dos apps pacient / metge (ia-oriol, 2026-12-12 ~15:30)

- Android: flavors `pacient` ("El meu dia amb EM", todo) y `metge` ("EM · Equip clínic": lista de pacientes con
  consentimiento → mismas pestañas que el paciente menos Registre; puede añadir gastos; privacidad solo lectura).
- Backend: `viewer=clinician` en prediction/tomorrow (no escribe en `prediction_log`), triggers, hidden-cost, consent
  y clinician-summary (403 sin consentimiento); `POST /expenses` con `added_by` → `source` `pacient`/`metge`/`sintetic`.
- **Verificado** ✅: 53 tests; flujo del médico probado contra el servidor real; **las dos variantes compilan**
  (Gradle 8.9 + JBR 21 desde terminal). Sin probar todavía en emulador.

## Novedades parte de IA (2026-12-12, ~15:30) — escenario de demo de P001

- `app/demo.py`: **mala racha guionizada de P001** hace ~10 días (sobreesfuerzo varios días + poco sueño → 2 días malos).
  Se aplica al generar la BD (antes del backfill). Las **predicciones siguen siendo honestas**: se recalculan con `feedback.backfill`.
- Resultado en `/accuracy`: «ha encertat 25 de 26 dies. Dels 3 dies dolents, en va avisar 2» (antes: el único día malo, sin avisar).
- BD existente: `python -m scripts.demo_reset` (no hace falta borrar `data/`).
  **Antes de la demo**: `demo_reset` también limpia lo añadido probando la app (registros y gastos de prueba, consentimientos) de P001.

## Rediseño visual de la app (ia-joel, 2026-12-12 ~15:40)

- Tema común `ui/theme/EmTheme.kt` y todas las pantallas rediseñadas (Login, Registre, Demà, Dades, Cost, Privacitat).
- `Api.kt` completo con interval/confidence/tips/what_if/pseudobrot y feedback/perceived_triggers del registro.
- El ajut de P001 queda pendiente (240 días) en `app/demo.py`.
- **Verificado** ✅: compila, instalado en el emulador y revisado con capturas.

## Semáforo, alerta de tendencia y revisión completa (ia-joel, 2026-12-12 ~17:00)

- **Semáforo semanal en la app** (pestaña Demà): «La setmana» (detallado, toca un día para ver motivos) y «Aquesta setmana»
  (modo simple). Pulsación larga en el título «La setmana» = modo demo con la semana de calor del 10/07/2026.
  `/prediction/week` acepta `viewer` (403 sin consentimiento).
- **Alerta de tendencia**: `GET /patients/{id}/trend`, `trend` en `clinician-summary`, `trend_level` en `/clinician/patients`
  (ordenada: posible brote > consultar > observar). Parámetros elegidos con `scripts/eval_trend.py`: k=0,30, h=2,0:
  detecta el 65% de empeoramientos graduales (mediana 15 días) y el 61% de brotes, ~1 falsa alarma por paciente-año.
  Demo: **P003** con empeoramiento guionizado (sale «consultar»). Tarjeta «Evolució» en Dades y píldora en la lista del médico.
- **Revisión completa** con subagentes y fallos corregidos: caché de meteo (ya no se sobreescribe ni se envenena sin internet),
  previsión cacheada con timeouts cortos, crash con registros no consecutivos, «I si…?» solo en la dirección correcta,
  umbral de feedback = nivel «alt» (≥ 0,6), modelos del modo `as_of` sin datos del futuro, login atascado al girar,
  textos del médico en 3ª persona, accesibilidad (TalkBack), HTTP permitido para móvil real, confirmación al cerrar sesión.
- Curva de aprendizaje sin fuga temporal: AUC personal 0,899 → 0,916 → 0,920 (0/180/540 días); sin cambios relevantes.
- **Ojo**: el `--reload` de uvicorn en Windows no recarga bien. Después de `demo_reset` o de cambiar código, **reiniciad el servidor**.

## Validación de la IA y restricciones de signo (ia-joel, 2026-12-13)

- Validación con subagentes (detalle en `docs/DADES.md` §6.1): cifras reproducibles, sin fugas.
  **Para el pitch: AUC dentro de cada persona 0,92 vs 0,82** del baseline (el 0,96 es agrupado).
- Más datos sintéticos no mejoran (60→480 pacientes: 0; 2→4 años: +0,01). Lo que aportaría: datos reales, mejor medida, sensores.
- **Restricciones de signo clínicas** en `model.py` (`NONNEG_FEATURES`): el simulador «I si…?» ya es coherente para los 60 pacientes.
  Mismas cifras (AUC 0,957, ECE 0,019). Modelos poblacionales reentrenados.
- Segunda ronda de correcciones del backend: caché de modelos por contenido (ya no queda vieja tras `demo_reset`),
  modo offline de la meteo, tendencia caducada si no hay registros recientes, textos «últim registre». 107 tests.
- **Antes de la demo**: `python -m scripts.demo_reset` y **reiniciar el servidor**.

## Perfil del paciente (ia-joel, 2026-12-13)

- Basado en Berrigan 2016 (Neurology): depresión > ansiedad > EDSS > comorbilidades como determinantes de la fatiga.
- Generador: cada paciente tiene comorbilidades, PHQ-2 y GAD-2 (y latentes) que explican parte de su fatiga de base.
  **Datos regenerados** (13/12): mismas sensibilidades, P001 igual; números nuevos en `docs/DADES.md` §6.1.
- Modelo: el perfil ajusta el punto de partida del modelo personal (usuario nuevo AUC 0,922 → 0,927).
- API: `GET/PUT /patients/{id}/profile` (docs/API.md). App: tarjeta «El meu perfil» en Privacitat (PHQ-2/GAD-2).
- Demo tras regenerar: P001 avisa 2 de 4 días malos; P003 «consultar».

## Bloqueos conocidos

- El venv de Joel se creó con `--without-pip` + get-pip.py porque faltaba `python3-venv`.
- No hay JDK/Android SDK en el entorno de la IA: el proyecto Android se tiene que abrir
  y compilar en Android Studio.

## Cómo arrancar

Ver `README.md`. Resumen: `cd backend` → crear venv → `pip install -r requirements.txt`
→ `python -m scripts.generate_data` → `python -m scripts.train` → `uvicorn app.main:app --reload --host 0.0.0.0`.
