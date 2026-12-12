# Dades per a una IA externa — contracte d'entrada i de retorn

Per a qui fa (o connecta) un model/algoritme que **prediu quins dies hi haurà fatiga alta**.
El backend prepara les dades i les rep de tornada; la IA pot ser qualsevol cosa (el model intern,
un script, un servei extern) mentre respecti aquest format.

Codi: [`backend/app/dataset.py`](../backend/app/dataset.py) (format) i
[`backend/app/routes_data.py`](../backend/app/routes_data.py) (endpoints). Tests: `backend/tests/test_dataset.py`.

## El flux

```
 1. GET  /research/ml-dataset        -> dades de molts pacients (anònimes) per ENTRENAR
 2. GET  /patients/{id}/ml-dataset   -> dades d'una persona: històric + la fila de DEMÀ
 3. (la IA calcula una probabilitat per dia)
 4. POST /patients/{id}/external-predictions   -> el backend les desa
 5. GET  /patients/{id}/external-predictions   -> l'app/metge les veu, comparades amb la fatiga real
```

## La tasca

- **Cada fila** = el vespre del dia `date`; prediu el dia `target_date` (= `date` + 1).
- **Objectiu**: `high_fatigue_tomorrow` = 1 si la fatiga de demà és **≥ 7** (escala 0-10).
- **Sortida esperada**: una probabilitat 0-1 per a cada `target_date`.
- **`split`**: `train` = té etiqueta (per entrenar/avaluar) · `predict` = la fila de demà, sense etiqueta.
- **Exclusió clínica**: les files amb `possible_brot = true` **no** s'han de fer servir ni per entrenar
  ni per predir. Un símptoma nou de més de 24 h pot ser un brot real: l'app no prediu i deriva a l'equip clínic.

## Origen de cada dada

Cada columna té un `origin` (diccionari complet a `GET /data/schema`):

| Origen | Què és | Columnes |
|---|---|---|
| `pacient` | El que la persona registra a l'app (dia t) | `fatigue`, `sleep_hours`, `stress`, `activity`, `symptoms`, `new_symptom_over_24h` |
| `entorn` | **No ve del pacient**: meteo (Open-Meteo) on viu | `tmax_today`, `tmin_today`, `humidity_today`, `pressure_today`, `daylight_today`, els mateixos amb `_tomorrow`, `weather_source` |
| `derivat` | Calculat a partir dels anteriors = **les features del model intern** | `heat`, `temp_jump`, `cold_drop`, `humidity`, `pressure_change`, `daylight`, `sleep_deficit`, `sleep_tonight_deficit`, `sleep_tonight_assumed`, `overexertion`, `fatigue_today` |
| `etiqueta` | El que es vol predir | `fatigue_tomorrow`, `high_fatigue_tomorrow` |
| `meta` | Control | `patient_id`, `date`, `target_date`, `day_index`, `month`, `split`, `possible_brot` |

Les columnes `derivat` es calculen amb les **mateixes funcions** que el model intern
(`features.py`); un test comprova que coincideixen exactament. Si l'equip del model afegeix
una feature a `FEATURES`, apareix sola a l'export i al diccionari.

> `sleep_tonight_deficit` a la fila `predict` és una **suposició** (el son habitual de la persona,
> `sleep_tonight_assumed = true`). Es pot canviar amb `?sleep_tonight=6.5`.

## Endpoints

### GET `/data/schema`
Diccionari: `schema_version`, `task`, `model_features`, `origins` i `columns`
(cada una amb `name`, `origin`, `type`, `unit`, `description`).

### GET `/patients/{id}/ml-dataset?format=json|csv&anonymize=false&sleep_tonight=`
Dades d'una persona. En JSON:

```json
{
  "schema_version": "1.0",
  "generated_at": "2026-12-12T12:30:00",
  "scope": {"type": "patient", "patient_id": "P001"},
  "task": {"target": "high_fatigue_tomorrow", "definition": "fatigue(t+1) >= 7 (escala 0-10)", "...": "..."},
  "model_features": ["heat", "temp_jump", "..."],
  "n_rows": 652, "n_train": 651, "n_predict": 1,
  "rows": [
    {"patient_id": "P001", "date": "2026-12-11", "target_date": "2026-12-12", "month": 12,
     "split": "predict", "possible_brot": false,
     "fatigue": 5, "sleep_hours": 7.7, "stress": 5, "activity": 5, "symptoms": [], "new_symptom_over_24h": false,
     "tmax_today": 16.1, "tmin_today": 9.4, "humidity_today": 69.0, "pressure_today": 1014.2, "daylight_today": 9.24,
     "tmax_tomorrow": 14.8, "tmin_tomorrow": 8.6, "humidity_tomorrow": 77.0, "pressure_tomorrow": 1017.8,
     "daylight_tomorrow": 9.23, "weather_source": "open-meteo",
     "heat": 0.0, "temp_jump": 0.0, "cold_drop": 0.0, "pressure_change": 3.6, "daylight": 9.23,
     "sleep_deficit": 0.0, "sleep_tonight_deficit": 0.0, "sleep_tonight_assumed": true,
     "overexertion": 0.0, "fatigue_today": 5.0, "humidity": 77.0,
     "fatigue_tomorrow": null, "high_fatigue_tomorrow": null}
  ]
}
```

En CSV (`format=csv`): les mateixes columnes; `symptoms` separats per `|`.

### GET `/research/ml-dataset?format=json|csv`
Totes les persones amb **consentiment de recerca** (`research_anonymized = true`), **sempre anònim**:
`patient_id` passa a ser un hash amb sal (`anon-…`) i les dates se substitueixen per
`day_index` (dies des de la primera fila de la persona) i `month`. És el que cal per entrenar.

### POST `/patients/{id}/external-predictions`

```json
{
  "model": "nom-del-model",
  "model_version": "0.1",
  "predictions": [
    {"date": "2026-12-12", "probability": 0.72,
     "reasons": [{"factor": "heat", "text": "Calor prevista (31 °C)"}]}
  ]
}
```

- `date` = el `target_date` que es prediu. `probability` entre 0 i 1 (si no, `422`). `reasons` és opcional.
- Si ja hi ha una predicció pel mateix dia i model, es substitueix.
- Resposta: `{"saved": 1, "model": "nom-del-model"}`.

### GET `/patients/{id}/external-predictions?viewer=patient|clinician&model=`
Les prediccions rebudes, cadascuna amb `actual_fatigue` i `actual_high_fatigue` si aquell dia ja
s'ha registrat, i una avaluació ràpida: `n_evaluated`, `accuracy_at_0_5`, `brier_score`.
Les prediccions també surten al visor (`/timeline`, camp `external_predictions` de cada dia).

## Privacitat

- Export individual: només dades de la persona; amb `anonymize=true` no surt ni l'id ni cap data.
- Export poblacional: només persones que han dit **sí** a la recerca, i sempre anònim.
- Si la persona ha desactivat la **ubicació per a la meteo** (`environmental_location = false`),
  totes les columnes d'`entorn` i les features que en depenen surten buides (`null`).
- La sal del hash es configura amb la variable d'entorn `EMDAY_ANON_SALT` (en producció, secreta).
