# Contracte de l'API

Aquest document és el **contracte** entre el backend (Python, `backend/app/main.py`) i l'app (Kotlin, `android/.../data/Api.kt`). Si canvieu un camp en un costat, **canvieu-lo també a l'altre i en aquest fitxer**.

- **URL base (des del portàtil):** `http://localhost:8000`
- **URL base (des de l'emulador d'Android):** `http://10.0.2.2:8000/` (és `BuildConfig.API_BASE_URL`)
- **Documentació interactiva (Swagger):** http://localhost:8000/docs — hi podeu provar tots els endpoints.
- **Pacient de demo:** `P001` (és `BuildConfig.PATIENT_ID`). Els pacients sintètics van de `P001` a `P060`.
- **Format:** JSON. Les dates són text `"AAAA-MM-DD"`. Els noms dels camps són en `snake_case` (a Kotlin es mapegen amb `@SerializedName`).

## Convencions generals

| Codi | Quan |
|---|---|
| `200` | Tot bé. |
| `404` | El pacient no existeix: `{"detail": "Pacient P999 no trobat"}` (a **tots** els endpoints `/patients/{id}/...`). |
| `409` | Predicció demanada sense cap registre diari. |
| `403` | Vista del metge (`viewer=clinician`, o `added_by: "clinician"` en una despesa) sense consentiment per compartir amb l'equip clínic: `{"detail": "La persona no ha donat consentiment per compartir dades amb l'equip clínic"}`. |
| `422` | Dades d'entrada invàlides (FastAPI/Pydantic): camp que falta, valor fora de rang (p. ex. `fatigue: 11`), categoria desconeguda, data mal escrita... També en una despesa sense import. |

Els errors sempre tenen la forma `{"detail": ...}`. En un `422` de validació, `detail` és una llista:

```json
{
  "detail": [
    {"type": "less_than_equal", "loc": ["body", "fatigue"], "msg": "Input should be less than or equal to 10", "input": 11}
  ]
}
```

En un `422` "manual" (despeses), `detail` és un text: `{"detail": "Cal indicar l'import"}`.

> Consell Kotlin: amb Retrofit + `suspend`, un codi que no és 2xx llança `retrofit2.HttpException`. Captureu-la (`try/catch`) i mireu `e.code()` per mostrar un missatge amable (sobretot el `409` a la pantalla Demà).

## Resum d'endpoints

| Mètode | Ruta | Per a què | A `Api.kt`? |
|---|---|---|---|
| GET | `/health` | Comprovar que el backend respon | no |
| GET | `/patients/{id}` | Dades bàsiques + ratxa (l'app el fa servir per comprovar el codi en entrar) | `getPatient` |
| POST | `/patients/{id}/logs` | Desar el registre del dia | `addLog` |
| GET | `/patients/{id}/logs?days=30` | Historial de registres | no |
| GET | `/patients/{id}/prediction/tomorrow?viewer=patient` | Risc de fatiga alta demà + motius + "I si...?" (accepta paràmetres de simulador; `viewer=clinician` exigeix consentiment i no es desa) | `predictTomorrow` |
| GET | `/patients/{id}/prediction/week?days=7&viewer=patient` | Semàfor dels propers dies per planificar (accepta `as_of` per a la demo; `viewer=clinician` exigeix consentiment) | `predictWeek` |
| GET | `/patients/{id}/triggers?viewer=patient` | Desencadenants personals vs mitjana (`viewer=clinician` exigeix consentiment) | `triggers` |
| GET | `/patients/{id}/expenses` | Llista de despeses (camp `source`: `pacient` / `metge` / `sintetic`) | `expenses` |
| POST | `/patients/{id}/expenses` | Afegir una despesa (`added_by`: `patient` / `clinician`) | `addExpense` |
| GET | `/patients/{id}/aid` | Sol·licituds d'ajut | no |
| POST | `/patients/{id}/aid` | Afegir una sol·licitud d'ajut | no |
| GET | `/patients/{id}/hidden-cost?viewer=patient` | Cost ocult abans de l'ajut (`viewer=clinician` exigeix consentiment) | `hiddenCost` |
| GET | `/patients/{id}/consent?viewer=patient` | Llegir consentiments (`viewer=clinician` exigeix consentiment; només la persona els canvia amb el PUT) | `getConsent` |
| PUT | `/patients/{id}/consent` | Desar consentiments | `setConsent` |
| GET | `/patients/{id}/clinician-summary?days=90&viewer=clinician` | Resum per a la consulta (el metge necessita consentiment; el pacient sempre el veu amb `viewer=patient`) | `clinicalSummary` |
| GET | `/research/cost-summary` | Mètrica agregada i anònima | no |
| GET | `/patients/{id}/accuracy?days=30` | Com encerta l'app amb la persona (prediccions vs com s'ha sentit) | no |
| GET | `/patients/{id}/perceived-triggers` | El que la persona creu que l'afecta vs el que diuen les dades | no |
| GET | `/patients/{id}/trend?viewer=patient&window=21` | Canvi de tendència: les últimes setmanes, més dies dolents dels que esperaria el model? (`consultar` / `observar` / `cap`; `viewer=clinician` exigeix consentiment). També ve dins de `clinician-summary` (`trend`) | `trend` |
| GET / PUT | `/patients/{id}/profile` | Perfil (EDSS, comorbiditats, PHQ-2, GAD-2): ajusta les prediccions des del primer dia | `getProfile` / `setProfile` |
| GET | `/model/learning-curve` | Encert del model segons els dies de registre | no |
| GET | `/patients/{id}/timeline?days=60&viewer=patient` | Visor: dades dia a dia, **pacient** vs **entorn** (`viewer=clinician` exigeix consentiment) | `timeline` |
| GET | `/clinician/patients` | Pacients que comparteixen dades amb l'equip clínic (amb `trend_level`) | `clinicianPatients` |
| GET | `/data/schema` | Diccionari de dades per a la IA externa | no |
| GET | `/patients/{id}/ml-dataset` | Export per a una IA externa (veure `docs/DADES_IA.md`) | no |
| GET | `/research/ml-dataset` | Export poblacional anònim (només amb consentiment de recerca) | no |
| POST | `/patients/{id}/external-predictions` | La IA externa retorna prediccions | no |
| GET | `/patients/{id}/external-predictions` | Prediccions rebudes + fatiga real | no |

Els números dels exemples són **il·lustratius**: depenen de les dades sintètiques i de la meteo del dia.

---

## GET `/health`

Resposta:

```json
{"status": "ok"}
```

## GET `/patients/{id}`

Resposta:

```json
{
  "patient_id": "P001",
  "sex": "F",
  "age": 38,
  "edss": 2.0,
  "latitude": 41.39,
  "longitude": 2.17,
  "n_logs": 691,
  "streak_days": 4
}
```

- `streak_days`: dies seguits amb registre fins avui (o fins ahir, si avui encara no s'ha registrat).

Errors: `404`.

## POST `/patients/{id}/logs`

Desa el registre diari (l'objectiu és fer-lo en **menys de 30 segons**). Si ja hi ha un registre aquell dia, **el substitueix**.

Cos de la petició:

```json
{
  "fatigue": 6,
  "sleep_hours": 5.5,
  "stress": 7,
  "activity": 4,
  "symptoms": ["formigueig"],
  "new_symptom_over_24h": false,
  "perceived_triggers": ["son", "estres"],
  "date": "2026-12-12"
}
```

| Camp | Tipus | Obligatori | Rang / notes |
|---|---|---|---|
| `fatigue` | enter | sí | 0 (gens) – 10 (extrema) |
| `sleep_hours` | decimal | sí | 0 – 14 |
| `stress` | enter | sí | 0 – 10 |
| `activity` | enter | sí | 0 – 10 |
| `symptoms` | llista de text | no (defecte `[]`) | Text lliure. L'app ofereix `visio_borrosa`, `formigueig`, `debilitat`, `equilibri`, `dolor` (les dades sintètiques també porten `simptoma_nou`). Els tres primers compten com a símptomes de pseudobrot (fenomen d'Uhthoff) |
| `new_symptom_over_24h` | booleà | no (defecte `false`) | `true` = símptoma nou que dura >24 h → la predicció es bloqueja i es mostra alerta clínica |
| `perceived_triggers` | llista de text | no (defecte `[]`) | **Nou.** "Què creus que t'ha afectat avui?" Valors: `calor`, `son`, `estres`, `activitat`, `canvi_temps`, `altres` (qualsevol altre → `422`). No entra al model: es compara amb el que aprèn (`/perceived-triggers`) |
| `date` | text `AAAA-MM-DD` | no (defecte avui) | A Kotlin, deixeu-lo a `null` i el posa el servidor |

Resposta:

```json
{
  "saved": true,
  "streak_days": 6,
  "total_logs": 348,
  "model_personalization_pct": 100,
  "message": "Gràcies! Cada registre fa que la predicció s'assembli més a tu.",
  "feedback": {
    "predicted_probability": 0.72,
    "predicted_risk_level": "alt",
    "predicted_reasons": ["Calor prevista: 31 °C", "Poc son la nit passada (5,5 h)"],
    "actual_fatigue": 8,
    "actual_high_fatigue": true,
    "hit": true,
    "outcome": "encert_dolent",
    "message": "Ahir vam preveure risc alt (72%) i avui has tingut un dia dur (8/10). Ho vam encertar."
  }
}
```

- `feedback` (**nou**): "Ahir et vam dir… i com t'has trobat?". Compara la predicció que es va fer per a aquest dia (la que va veure la persona a `/prediction/tomorrow`) amb la fatiga que acaba de registrar. És `null` si no hi havia cap predicció per a aquest dia. `outcome`: `encert_dolent`, `encert_bo`, `fals_alarma` o `no_previst`. Es compta com a "dia dolent previst" si el risc era **alt** (`predicted_probability >= 0.6`, el mateix llindar que `risk_level: "alt"`), així el missatge i el resultat no es contradiuen mai ("vam preveure risc moderat" mai és una falsa alarma); dia dolent real = fatiga ≥ 7. Mostreu `message` en una targeta just després de guardar. Si la persona torna a enviar el registre del mateix dia (p. ex. al vespre), el registre se substitueix i el `feedback` es recalcula.
- `model_personalization_pct` = `min(100, round(100 * total_logs / 60))`. És la "barra de progrés" de la gamificació: amb 60 registres el model ja és "teu" al 100%.

Errors: `404`, `422`.

## GET `/patients/{id}/logs?days=30`

Registres dels últims `days` dies (per defecte 30), ordenats per data.

Resposta:

```json
[
  {
    "patient_id": "P001",
    "date": "2026-12-11",
    "fatigue": 5,
    "sleep_hours": 6.8,
    "stress": 4,
    "activity": 6,
    "symptoms": "",
    "new_symptom_over_24h": 0,
    "perceived_triggers": ""
  }
]
```

Compte: aquí `symptoms` i `perceived_triggers` tornen com a **text separat per comes** (`"formigueig,debilitat"`) i `new_symptom_over_24h` com a `0/1`, tal com es guarden a SQLite.

Errors: `404`.

## GET `/patients/{id}/prediction/tomorrow`

El cor de l'app: risc de fatiga alta (≥ 7/10) **demà**, amb els motius. Fa servir **l'últim registre** de la persona, la **previsió meteo de demà** (Open-Meteo, Barcelona) i el **son previst per aquesta nit** (per defecte, el son habitual de la persona).

### Paràmetres opcionals (simulador "I si...?")

Tots són opcionals. Sense cap paràmetre, la predicció és la normal. Amb paràmetres, la persona pot **planificar el dia** movent controls a l'app:

| Paràmetre | Tipus | Rang | Què simula |
|---|---|---|---|
| `sleep_tonight` | decimal | 0 – 14 | Hores que preveu dormir aquesta nit |
| `activity_today` | enter | 0 – 10 | Activitat d'avui |
| `stress_today` | enter | 0 – 10 | Estrès d'avui |

Exemple: `GET /patients/P001/prediction/tomorrow?sleep_tonight=8&activity_today=4`

### Vista del metge (`viewer`)

Paràmetre opcional `viewer`: `patient` (defecte) o `clinician`. Amb `viewer=clinician`:

- si la persona no ha consentit `share_with_clinician` → `403`;
- la predicció **no es desa** a l'historial de prediccions (`prediction_log`): que el metge la miri no canvia el "Ahir et vam dir…" ni l'encert (`/accuracy`) de la persona. La resposta és idèntica.

Sense `viewer` (o amb `viewer=patient`) no canvia res.

### Cas normal

```json
{
  "date": "2026-12-14",
  "based_on_log_date": "2026-12-12",
  "prediction": {
    "probability": 0.37,
    "risk_level": "moderat",
    "reasons": [
      {"factor": "fatigue_today", "text": "Fatiga d'avui (8/10)", "effect": 2.118},
      {"factor": "overexertion", "text": "Molta activitat avui (8/10)", "effect": 1.711}
    ],
    "protective": [
      {"factor": "daylight", "text": "Hores de llum (9,2 h)", "effect": -0.544}
    ],
    "tips": [
      "Avui has fet molt: demà alterna activitat i descans."
    ],
    "personalization_days": 652,
    "interval": {"low": 0.225, "high": 0.542, "level": 0.9},
    "confidence": {"label": "mitjana", "message": "Confiança mitjana."},
    "what_if": [
      {"action": "sleep_less", "text": "Si aquesta nit només dorms 5 hores", "probability": 0.656, "delta": 0.286},
      {"action": "activity_less", "text": "Si avui limites l'activitat a un nivell moderat (5/10)", "probability": 0.096, "delta": -0.274}
    ]
  },
  "pseudobrot": {
    "probability": 0.067,
    "risk_level": "baix",
    "reasons": [],
    "message": "Risc baix de pseudobrot.",
    "info": "Un pseudobrot (fenomen d'Uhthoff) és un empitjorament temporal de símptomes que ja coneixes (visió borrosa, formigueig, debilitat) quan la temperatura del cos puja: calor, febre, exercici o una dutxa calenta. No és un brot ni causa dany nou, i cedeix quan el cos es refreda. Si un símptoma dura més de 24 hores o és nou, contacta amb el teu equip d'EM.",
    "personalization_days": 644
  },
  "weather_tomorrow": {
    "tmax": 16.0,
    "tmin": 8.7,
    "humidity": 68,
    "pressure": 1023.2,
    "daylight_h": 9.2,
    "source": "open-meteo"
  },
  "assumptions": {
    "sleep_tonight": 7.0,
    "sleep_tonight_is_usual": true,
    "activity_today": 8.0,
    "stress_today": 7.0
  },
  "clinical_alert": null,
  "disclaimer": "Orientatiu. No substitueix el criteri del teu equip clínic."
}
```

- `probability`: 0–1. `risk_level`: `"baix"` (< 0.30), `"moderat"` (0.30–0.60), `"alt"` (≥ 0.60).
- `reasons`: fins a 3 factors que **pugen** el risc respecte a un dia habitual de la persona (`effect` > 0, en log-odds). Mostreu el camp `text` tal qual.
- `protective`: fins a 3 factors que el **baixen** (`effect` < 0). El text descriu el valor del factor (p. ex. "Molta activitat avui (4/10)" com a factor protector vol dir que avui l'activitat era 4, més baixa del normal per a ella, i per tant ajuda).
- Factors possibles (`factor`): `heat`, `temp_jump`, `cold_drop`, `humidity`, `pressure_change`, `daylight` (meteo) i `sleep_deficit`, `sleep_tonight_deficit`, `stress`, `overexertion`, `fatigue_today` (persona). Els textos fan servir coma decimal ("Poc son la nit passada (5,5 h)", "Estrès d'avui (7/10)", "Fatiga d'avui (8/10)").
  Si l'últim registre **no és d'avui** (`based_on_log_date` < avui), els textos personals no diuen "avui":
  "Fatiga de l'últim registre (8/10)", "Molta activitat a l'últim registre (9/10)", "Estrès de l'últim registre (7/10)",
  "Poc son segons l'últim registre (5,5 h)". El mateix val per al primer dia de `/prediction/week`.
- `personalization_days`: quants dies ha fet servir el model personal (0 = model poblacional pur).
- `tips` (**nou**): consells generals d'autogestió de l'energia lligats als motius. No són consells clínics.
- `what_if` (**nou**): fins a 3 escenaris que la persona pot **planificar** (son d'aquesta nit, activitat i estrès d'avui; mai la meteo), ordenats per impacte. `probability` = risc si fes això; `delta` = canvi respecte al risc actual (negatiu = baixa). Suggeriment a l'app: "Si aquesta nit dorms 8 hores → 58% (−6 punts)".
  `action`: `sleep_more`, `sleep_less`, `activity_less`, `activity_more`, `stress_less`. **Només es retornen els escenaris que mouen el risc en el sentit esperat** (dormir més, menys activitat o menys estrès → baixa; dormir menys o més activitat → puja) i com a mínim 1 punt (`|delta| >= 0.01`): un model personal amb poques dades pot tenir algun pes amb el signe "estrany" i no volem dir "si redueixes l'estrès, el risc puja". Per tant la llista pot tenir 0, 1, 2 o 3 elements.
- `prediction.interval` (**nou**): `{"low", "high", "level": 0.9}`. Interval del 90% de la probabilitat (incertesa del model, no del resultat). Suggeriment: "Risc 40% (entre 30% i 52%)". Pot ser `null`.
- `prediction.confidence` (**nou**): `{"label": "alta"|"mitjana"|"baixa", "message"}`. Amb pocs dies de registre: "Confiança baixa: encara t'estic coneixent (7 dies de registre). Cada registre m'ajuda."
- `pseudobrot` (**nou**, al nivell superior, al costat de `prediction`): risc de **pseudobrot** (fenomen d'Uhthoff: empitjorament temporal de símptomes coneguts amb la calor, <24 h). Model propi amb les mateixes variables. `{"probability", "risk_level" ("baix" <10%, "moderat" 10–30%, "alt" ≥30%), "reasons" (només meteo), "message", "info", "personalization_days"}`. Exemple amb 34 °C: "Demà hi ha risc de pseudobrot per la calor (34 °C): poden aparèixer temporalment símptomes com visió borrosa o formigueig. Cedeixen quan el cos es refreda. Mantén-te fresc." Mostreu `info` en un "Què és?" desplegable. Amb alerta clínica no hi és.
- `assumptions` (**nou**): amb quins valors s'ha calculat. `sleep_tonight_is_usual = true` vol dir que s'ha suposat el son habitual (mostreu "Suposant que dorms les teves 7,5 h habituals").
- Els factors poden incloure `sleep_tonight_deficit` ("Previsió de poc son aquesta nit (5,0 h)") quan se simula poc son.
- `weather_tomorrow.source`: `"open-meteo"` o `"synthetic"` (sense internet). La previsió es demana amb un timeout curt (3 s de connexió + 5 s de lectura) i es reaprofita en memòria **30 minuts** (2 minuts si no hi ha internet, per no esperar el timeout a cada petició). Sense internet, es fa servir un clima sintètic de Barcelona (determinista: el mateix dia sempre té els mateixos valors). La meteo històrica real es desa a `backend/data/weather_cache.csv`, que només conté dades reals (mai sintètiques).
- `based_on_log_date` no és a `PredictionResponse` d'`Api.kt` (Gson l'ignora); afegiu-lo si el voleu mostrar.

### Cas d'alerta clínica (possible brot)

Si en els **últims 2 dies** hi ha algun registre amb `new_symptom_over_24h = true`, **no es prediu**:

```json
{
  "prediction": null,
  "clinical_alert": {
    "type": "possible_brot",
    "message": "Has indicat un símptoma nou que dura més de 24 hores. Això pot ser un brot i no és una cosa que l'app pugui valorar: contacta amb el teu equip d'EM."
  }
}
```

Els altres camps (`date`, `weather_tomorrow`, `assumptions`, `disclaimer`) **no hi són** → a Kotlin arriben com a `null`. La pantalla `ui/TomorrowScreen.kt` ha de comprovar primer `clinicalAlert != null`.

Errors: `404`; `403` si `viewer=clinician` sense consentiment; `409` si la persona no té cap registre:

```json
{"detail": "Encara no hi ha cap registre. Fes el registre d'avui per obtenir la predicció."}
```

## GET `/patients/{id}/prediction/week?days=7&viewer=patient`

**Semàfor de la setmana** per planificar activitat i descans, amb la **previsió meteo real** dels propers dies.
Demà es calcula amb l'**últim registre** de la persona (normalment el d'avui); la resta de dies, amb el **dia habitual**
de la persona (mediana de l'últim any), de manera que les diferències entre dies vénen de la meteo.

| Paràmetre | Tipus | Notes |
|---|---|---|
| `days` | enter 1–7 | Per defecte 7 |
| `as_of` | data `AAAA-MM-DD` | **Mode demo**: fa com si avui fos aquesta data, amb la meteo històrica real (només es fan servir els registres fins a aquesta data). Bones setmanes per a la demo amb P001: `as_of=2026-05-20` (comença tranquil·la i acaba amb 30 °C), `2026-06-12` (calor) o `2026-07-10` (onada de calor: "Setmana exigent"). |
| `viewer` | `patient` \| `clinician` | Per defecte `patient`. Amb `clinician`, `403` si la persona no ha consentit `share_with_clinician`. La resposta és la mateixa. Qualsevol altre valor → `422` |

Resposta (P001, `as_of=2026-05-20`, real; s'han omès dies):

```json
{
  "days": [
    {"date": "2026-05-21", "weekday": "dijous", "probability": 0.022, "risk_level": "baix",
     "reasons": ["Poc son la nit passada (5,9 h)", "Calor prevista: 25 °C"],
     "weather_reasons": ["Calor prevista: 25 °C"], "tmax": 25.1, "tmin": 14.7, "based_on": "registre d'avui",
     "pseudobrot": {"probability": 0.083, "risk_level": "baix"}},
    {"date": "2026-05-27", "weekday": "dimecres", "probability": 0.347, "risk_level": "moderat",
     "reasons": ["Calor prevista: 30 °C", "Hores de llum (14,9 h)"],
     "weather_reasons": ["Calor prevista: 30 °C", "Hores de llum (14,9 h)"],
     "tmax": 29.9, "tmin": 17.3, "based_on": "dia habitual",
     "pseudobrot": {"probability": 0.468, "risk_level": "alt"}}
  ],
  "best_days": ["2026-05-21", "2026-05-23"],
  "risky_days": ["2026-05-27"],
  "plan_message": "Compte dimecres (calor prevista: 30 °C). Reserva les activitats exigents per a dijous i dissabte.",
  "as_of": "2026-05-20",
  "demo_mode": true,
  "clinical_alert": null,
  "disclaimer": "Orientatiu. Els dies llunyans depenen de la previsió meteo, que és menys fiable."
}
```

- Suggeriment per a l'app: una fila de 7 cercles de colors (baix/moderat/alt) amb el dia de la setmana i la temperatura,
  i a sota `plan_message`. En tocar un dia, `reasons`.
- `based_on` (per dia):
  - `"registre d'avui"`: primer dia, calculat amb el registre fet avui (o el dia `as_of`);
  - `"últim registre (dd/mm)"`: primer dia, però avui encara no hi ha registre i s'ha fet servir el més recent
    (p. ex. `"últim registre (12/12)"`). Suggeriment: "Fes el registre d'avui per afinar demà";
  - `"dia habitual"`: la resta de dies.
- `reasons`: el primer dia, els 2 factors que més pugen el risc (meteo o personals, p. ex. "Fatiga d'avui (8/10)");
  la resta de dies, **només meteo** (l'estat personal és el dia habitual, no té sentit explicar-lo).
  `weather_reasons`: sempre només els motius de meteo. Totes dues llistes poden ser buides.
- `risky_days`: dies amb `risk_level` **moderat o alt**. `best_days`: els 2 dies de risc més baix.
- `plan_message`: el motiu entre parèntesis és el **primer motiu meteo** del pitjor dia; si no n'hi ha, el
  **primer motiu personal** (només el primer dia en té, p. ex. `"Compte dilluns (fatiga d'avui (8/10))."`); i si tampoc,
  `"el teu patró habitual"`. Variants:
  - cap dia de risc: `"Setmana tranquil·la: no es preveu cap dia de risc alt. Els millors dies: dissabte i dilluns."`;
  - alguns dies de risc: `"Compte dimecres (calor prevista: 30 °C). Reserva les activitats exigents per a dijous i dissabte."`;
  - tots els dies de risc (p. ex. P001 amb `as_of=2026-07-10`): `"Setmana exigent: tots els dies tenen risc. El pitjor, dimecres (calor prevista: 35 °C). Si has de fer alguna cosa exigent, els dies menys dolents són dimarts i dilluns; planifica pauses i descans."`;
  - sense previsió meteo: `"No hi ha previsió disponible."` (i `days: []`).
- Cada dia porta també `pseudobrot: {"probability", "risk_level"}` (risc de pseudobrot per la calor aquell dia).
- Si hi ha alerta clínica (símptoma nou > 24 h): **només** `{"days": [], "clinical_alert": {...}}` (com a
  `/prediction/tomorrow`); la resta de camps no hi són (a Kotlin prenen el valor per defecte de `WeekResponse`).

Errors: `404`, `403` (`viewer=clinician` sense consentiment), `409` (sense registres), `422` (`days` fora de 1–7, `as_of` o `viewer` invàlids).

## GET `/patients/{id}/triggers`

Els desencadenants personals: **com canvia el risc** amb un canvi realista de cada factor, partint d'un dia habitual de la persona, comparat amb la mitjana. Ordenat de més a menys important per a la persona (`risk_change_pts`).

Resposta (P001, real):

```json
{
  "personalization_days": 651,
  "triggers": [
    {"factor": "heat", "label": "Fer 4 °C més de calor (per sobre de 24 °C)",
     "odds_multiplier": 7.84, "population_odds_multiplier": 2.28,
     "risk_usual": 0.02, "risk_with_change": 0.137, "risk_change_pts": 11.7,
     "population_risk_usual": 0.028, "population_risk_with_change": 0.061,
     "text": "Fer 4 °C més de calor (per sobre de 24 °C): el teu risc passa del 2% al 14% (mitjana: del 3% al 6%)"},
    {"factor": "overexertion", "label": "Un dia de molta activitat (2 punts per sobre del normal)",
     "odds_multiplier": 5.86, "population_odds_multiplier": 4.91,
     "risk_usual": 0.02, "risk_with_change": 0.106, "risk_change_pts": 8.6,
     "population_risk_usual": 0.028, "population_risk_with_change": 0.122,
     "text": "Un dia de molta activitat (2 punts per sobre del normal): el teu risc passa del 2% al 11% (mitjana: del 3% al 12%)"}
  ]
}
```

- **Nou (recomanat):** mostreu `text` tal qual, o feu-lo servir amb `risk_usual` → `risk_with_change`. És més honest i entenedor que "x7,8": el que es multiplica són les *odds*, no el risc.
- `odds_multiplier` i `population_odds_multiplier` es mantenen per compatibilitat (l'app actual els fa servir). Ara es calculen amb canvis realistes (~1–2 desviacions típiques), així que ja no surten valors com x21.
- `risk_change_pts` < 0 vol dir que aquell factor no l'afecta (o fins i tot la protegeix).
- `viewer`: `patient` (defecte) o `clinician` (el metge; sense consentiment `share_with_clinician` → `403`).

Errors: `404`, `403` (metge sense consentiment).

## GET `/patients/{id}/accuracy?days=30`

Com encerta l'app amb aquesta persona: compara les prediccions guardades (cada vegada que es demana `/prediction/tomorrow` sense paràmetres de simulador) amb la fatiga registrada. Al començar, el backend genera un historial honest dels últims 30 dies (cada predicció feta només amb les dades que es tenien aquell dia) perquè la demo ja tingui dades.

```json
{
  "n_days": 25,
  "hits": 24,
  "hit_rate": 0.96,
  "brier": 0.021,
  "bad_days": 1,
  "bad_days_anticipated": 0,
  "days": [
    {"date": "2026-11-12", "probability": 0.014, "risk_level": "baix", "actual_fatigue": 3, "hit": true}
  ],
  "message": "Els últims 30 dies, l'app ha encertat 24 de 25 dies amb tu. Del dia dolent, no en va avisar."
}
```

- Un dia compta com a "previst dolent" si `probability >= 0.6` (nivell «alt»); dia dolent real = fatiga ≥ 7.
- `bad_days_anticipated` / `bad_days` és la xifra exigent (amb pocs dies dolents, `hit_rate` sempre surt alt).
- `brier`: error quadràtic mitjà de la probabilitat (0 = perfecte). Sense dades: `n_days = 0`, `hit_rate` i `brier` `null`.

## GET `/patients/{id}/perceived-triggers`

El que la persona **creu** que l'afecta (xips de `perceived_triggers` en els dies dolents, fatiga ≥ 6) comparat amb el que el seu **model personal** ha après. Molt útil per a la persona i per al mode Metge.

Resposta (P001, real; s'han omès items):

```json
{
  "n_bad_days": 309,
  "n_days_with_triggers": 208,
  "items": [
    {"trigger": "calor", "label": "Calor", "perceived_pct": 71.2, "model_odds_multiplier": 7.7,
     "risk_usual": 0.021, "risk_with_change": 0.144, "agreement": "coincideix"},
    {"trigger": "canvi_temps", "label": "Canvis de temps", "perceived_pct": 27.9, "model_odds_multiplier": 3.35,
     "risk_usual": 0.021, "risk_with_change": 0.068, "agreement": "infravalorat"},
    {"trigger": "estres", "label": "Estrès", "perceived_pct": 43.3, "model_odds_multiplier": 0.95,
     "risk_usual": 0.021, "risk_with_change": 0.02, "agreement": "sobrevalorat"},
    {"trigger": "altres", "label": "Altres", "perceived_pct": 9.6, "model_odds_multiplier": null,
     "risk_usual": null, "risk_with_change": null, "agreement": "poc_rellevant"}
  ],
  "insights": [
    "Les teves dades diuen que els canvis de temps t'afecten força (el teu risc passa del 2% al 7%), però només els assenyales el 28% dels dies dolents.",
    "Sovint assenyales l'estrès (43% dels dies dolents), però a les teves dades no hi té gaire efecte en com et trobes l'endemà.",
    "Coincidim: la calor t'afecta i tu també ho notes."
  ],
  "enough_data": true
}
```

- `items`: un per xip (`calor`, `son`, `estres`, `activitat`, `canvi_temps`, `altres`), ordenats per `model_odds_multiplier` (de més a menys).
- `agreement`: `coincideix` (ho marca ≥30% i efecte ≥ x1,5), `infravalorat` (efecte ≥ x1,5 però ho marca <30%), `sobrevalorat` (ho marca ≥30% però efecte < x1,5), `poc_rellevant`.
- `perceived_pct`: % dels dies dolents **en què ha marcat algun xip** (`n_days_with_triggers`; els dies sense resposta no compten).
- `risk_usual` → `risk_with_change` (**nou**): el mateix canvi de risc realista que `/triggers` (mateix factor del model); `null` per a `altres` o si el model no té aquell factor. `model_odds_multiplier` es manté per compatibilitat.
- Frases dels `insights` (mostreu-les tal qual, màxim 3: primer `infravalorat`, després `sobrevalorat`, després `coincideix`):
  - `infravalorat`: "Les teves dades diuen que {X} t'afecta força (el teu risc passa del A% al B%), però …", i la freqüència
    segons `perceived_pct`: 0% → "no l'assenyales mai"; < 10% → "gairebé mai l'assenyales (5% dels dies dolents)";
    10–30% → "només l'assenyales el 28% dels dies dolents" (en plural, "els assenyales", per a `canvi_temps`).
    Si no hi ha `risk_usual`, l'efecte surt com a multiplicador: "(x3,4 el risc)".
  - `sobrevalorat`: "Sovint assenyales {X} (43% dels dies dolents), però a les teves dades no hi té gaire efecte en com et trobes l'endemà."
  - `coincideix`: "Coincidim: {X} t'afecta i tu també ho notes."
- Amb menys de 5 dies dolents amb xips: `enough_data: false` i un únic insight "Encara no hi ha prou dies…".


## GET / PUT `/patients/{id}/profile`

Perfil del pacient (opcional): **EDSS**, nombre d'**altres malalties cròniques**, cribratge d'**ànim PHQ-2** (0-6) i d'**ansietat GAD-2** (0-6). Ajusta el **punt de partida** del model personal perquè les prediccions siguin bones des del primer dia (Berrigan et al., *Neurology* 2016: la depressió és el factor que més pesa en la fatiga). Amb els registres, el model aprèn el nivell de la persona i el perfil hi pesa cada cop menys.

- `GET ?viewer=patient|clinician` — el metge necessita consentiment (`403` si no n'hi ha). `404` si el pacient no existeix.
- `PUT` amb cos `{"edss"?: 0-10, "comorbidities"?: 0-20, "phq2"?: 0-6, "gad2"?: 0-6}`. Només s'actualitzen els camps enviats. `422` si un valor és fora de rang.

```json
{
  "edss": 2.0, "comorbidities": 0, "phq2": 1, "gad2": 2,
  "complete": true,
  "baseline_shift": -0.13,
  "notes": [],
  "message": "El teu perfil ajusta les prediccions des del primer dia; amb els teus registres, el model aprèn el teu propi nivell i el perfil hi pesa cada cop menys."
}
```

- `baseline_shift`: quant desplaça el perfil el punt de partida (log-odds; positiu = més risc de base).
- `notes`: missatges amables si PHQ-2 ≥ 3 o GAD-2 ≥ 3 (cribratge positiu): suggereixen parlar-ne amb l'equip d'EM.
- PHQ-2: 2 preguntes ("poc interès o plaer per fer coses", "sentir-se trist/a, deprimit/da o sense esperança"); GAD-2: 2 preguntes ("nerviós/osa o ansiós/osa", "no poder deixar de preocupar-se"). Cada resposta 0-3 (gens / alguns dies / més de la meitat dels dies / gairebé cada dia) sobre les últimes 2 setmanes. L'app envia la suma de cada parell.

## GET `/patients/{id}/trend?viewer=patient&window=21`

**Alerta de canvi de tendència** entre visites: les últimes setmanes, la persona té **més dies dolents** (fatiga ≥ 7)
**dels que esperaria el seu model personal** pel temps, el son, l'estrès i l'activitat? Pot ser una progressió lenta,
un brot que no ha marcat o qualsevol altra cosa: **no és un diagnòstic**, només un suggeriment amable de comentar-ho
a la propera visita. Mètode i avaluació: `backend/app/trend.py` i `python -m scripts.eval_trend`.

- `viewer`: `patient` (per defecte) o `clinician` (`403` si la persona no ha consentit `share_with_clinician`).
  Transparència: tots dos veuen exactament la mateixa resposta.
- `window`: dies de la finestra que es compara (7-56, per defecte 21 = 3 setmanes). Fora de rang: `422`.

```json
{
  "alert": true,
  "level": "consultar",
  "days_worse": 9,
  "expected_bad_days": 3.7,
  "excess_bad_days": 5.3,
  "since": "2026-12-02",
  "window_days": 21,
  "series": [
    {"date": "2026-11-23", "expected": 0.103, "observed_high": 0, "cusum": 0.0},
    {"date": "2026-12-11", "expected": 0.024, "observed_high": 1, "cusum": 3.003}
  ],
  "message": "Les últimes 3 setmanes t'has trobat pitjor del que esperaríem pel temps, el son i l'activitat (9 dies dolents quan n'esperàvem 4). No vol dir res greu, però val la pena comentar-ho amb el teu equip a la propera visita, o abans si et preocupa."
}
```

| Camp | Significat |
|---|---|
| `level` | `consultar` (excés persistent: comentar-ho a la visita), `observar` (una mica pitjor, continuem mirant) o `cap` (l'esperat, o encara no hi ha prou dades) |
| `alert` | `true` només si `level` és `consultar` |
| `days_worse` | dies dolents (fatiga ≥ 7) registrats a la finestra |
| `expected_bad_days` | dies dolents que esperava el model personal (suma de les probabilitats) |
| `excess_bad_days` | `days_worse - expected_bad_days` |
| `since` | primer dia de la deriva actual (on el CUSUM deixa de ser 0); `null` si no n'hi ha |
| `window_days` | mida de la finestra (= `window`) |
| `series` | un punt per dia amb registre: `expected` (probabilitat esperada de dia dolent, 0-1), `observed_high` (1 si ha estat dolent), `cusum` (excés acumulat) |
| `message` | text en català per mostrar tal qual (to tranquil) |

- El model personal s'entrena **només amb els dies d'abans de la finestra** i la "fatiga d'avui" se substitueix pel
  valor habitual de la persona (si no, el model "explicaria" la mala ratxa amb la mateixa mala ratxa).
- Amb menys de 30 dies d'història abans de la finestra: `level: "cap"`, `series` buida i el missatge
  "Encara no tenim prou dies registrats per comparar la teva evolució. Continua registrant!".
- El símptoma nou de més de 24 h **no** entra aquí: això és l'alerta clínica de `/prediction/tomorrow`.
- Si l'**últim registre és de fa més de 7 dies**: `level: "cap"`, `alert: false`, `series` buida i el missatge
  "Fa N dies que no hi ha registres: no podem valorar l'evolució." (qui deixa de registrar no es queda amb una alerta antiga).
- Amb `window` de 7 dies el missatge de `consultar` comença per "L'última setmana…" (si no, "Les últimes N setmanes…").
- La resposta queda en caché fins que canvia algun registre del pacient (o canvia el dia).
- Demo: `P003` (comparteix dades amb l'equip clínic) té un empitjorament gradual guionitzat les últimes ~2,5 setmanes
  (`app/demo.py`, s'aplica amb `python -m scripts.demo_reset`) i surt amb `consultar`.

Errors: `404`, `403` (metge sense consentiment), `422` (`window` fora de rang).

## GET `/patients/{id}/expenses`

Llista de despeses, de la més recent a la més antiga.

```json
[
  {"id": 9252, "patient_id": "P001", "date": "2026-12-12", "category": "fisioterapia", "amount_eur": 45.0, "hours": null, "description": "Sessió extra", "source": "app"},
  {"id": 812, "patient_id": "P001", "date": "2026-12-07", "category": "cures_informals", "amount_eur": 64.0, "hours": 6.4, "description": "Hores de cura d'un familiar", "source": "sintetic"}
]
```

`source` (qui l'ha afegida): `"pacient"` = la persona des de l'app; `"metge"` = el metge (`POST /expenses` amb `added_by: "clinician"`); `"sintetic"` = dades d'exemple. L'antic valor `"app"` es migra sol a `"pacient"` en arrencar el backend.
L'app ho fa servir per mostrar, dins de cada categoria desplegable del desglossament (pantalla Cost ocult), les despeses afegides per la persona.

Errors: `404`.

## POST `/patients/{id}/expenses`

Cos de la petició:

```json
{
  "category": "fisioterapia",
  "amount_eur": 45.0,
  "description": "Sessió setmanal",
  "date": "2026-12-12"
}
```

O bé, per a cures informals, només les hores (el servidor les valora a **10 €/h**):

```json
{"category": "cures_informals", "hours": 3}
```

| Camp | Tipus | Obligatori | Notes |
|---|---|---|---|
| `category` | text | sí | `fisioterapia`, `desplacaments`, `adaptacions`, `material`, `cures_informals`, `altres` |
| `amount_eur` | decimal ≥ 0 | sí, excepte `cures_informals` amb `hours` | |
| `hours` | decimal ≥ 0 | no | Només té sentit per a `cures_informals` |
| `description` | text | no | |
| `date` | `AAAA-MM-DD` | no (defecte avui) | |
| `added_by` | text | no (defecte `"patient"`) | Qui l'afegeix: `"patient"` (es desa amb `source: "pacient"`) o `"clinician"` (`source: "metge"`). Si és `"clinician"` i la persona no ha consentit `share_with_clinician` → `403` (no es desa res). Qualsevol altre valor → `422` |

Resposta:

```json
{"id": 913, "amount_eur": 30.0}
```

Errors: `404`; `403` si `added_by: "clinician"` sense consentiment; `422` si la categoria no és vàlida, o `{"detail": "Cal indicar l'import"}` / `{"detail": "Per a cures informals cal indicar hores o import"}`.

## GET `/patients/{id}/aid`

```json
[
  {"id": 1, "patient_id": "P001", "aid_type": "discapacitat", "request_date": "2026-02-03", "resolution_date": null, "monthly_amount_eur": null}
]
```

`resolution_date: null` = encara en espera.

Errors: `404`.

## POST `/patients/{id}/aid`

Cos de la petició:

```json
{
  "aid_type": "dependencia",
  "request_date": "2026-03-01",
  "resolution_date": null,
  "monthly_amount_eur": null
}
```

- `aid_type`: `dependencia` (defecte), `discapacitat` o `altres`.
- `request_date` obligatori. Els altres, opcionals.
- El càlcul del cost ocult fa servir la sol·licitud amb la `request_date` **més recent**.

Resposta:

```json
{"id": 61}
```

Errors: `404`, `422`.

## GET `/patients/{id}/hidden-cost`

La xifra del pilar **Comptar**: quant ha pagat la família de la seva butxaca abans que arribi l'ajut.

```json
{
  "total_eur": 6234.5,
  "by_category": {
    "cures_informals": 2890.0,
    "desplacaments": 512.3,
    "fisioterapia": 2150.2,
    "material": 682.0
  },
  "informal_care_hours": 289.0,
  "informal_care_eur_per_hour": 10.0,
  "aid": {
    "aid_type": "discapacitat",
    "request_date": "2026-02-03",
    "resolution_date": null,
    "status": "en_espera",
    "waiting_days": 312,
    "legal_max_days": 180,
    "pla_cura_target_days": 60,
    "days_beyond_legal": 132,
    "out_of_pocket_before_aid_eur": 6234.5,
    "out_of_pocket_during_wait_eur": 5311.0,
    "cost_per_waiting_day_eur": 17.02,
    "cost_of_delay_beyond_legal_eur": 2246.64,
    "cost_of_delay_beyond_pla_cura_eur": 4289.04
  }
}
```

| Camp | Significat |
|---|---|
| `total_eur` | Totes les despeses registrades. |
| `by_category` | Total per categoria (per a un gràfic de barres o de pastís). |
| `informal_care_hours` | Hores de cura d'un familiar (valorades a `informal_care_eur_per_hour`). |
| `aid` | `null` si no hi ha cap sol·licitud d'ajut. |
| `aid.status` | `"resolt"` o `"en_espera"`. |
| `aid.waiting_days` | Dies des de la sol·licitud fins a la resolució (o fins avui si encara s'espera). |
| `aid.days_beyond_legal` | Dies d'espera per sobre del termini legal (180). |
| `aid.out_of_pocket_before_aid_eur` | Tot el que s'ha pagat fins que arriba l'ajut (o fins avui). |
| `aid.out_of_pocket_during_wait_eur` | El que s'ha pagat **mentre s'esperava**. |
| `aid.cost_per_waiting_day_eur` | `during_wait / waiting_days`. |
| `aid.cost_of_delay_beyond_legal_eur` | Estimació del cost dels dies d'espera que excedeixen el termini legal. |
| `aid.cost_of_delay_beyond_pla_cura_eur` | Igual, però respecte a l'objectiu del Pla Cura (60 dies). |

Nota: `informal_care_eur_per_hour` no és a la classe `HiddenCost` d'`Api.kt` (Gson l'ignora).

`viewer`: `patient` (defecte) o `clinician` (el metge; sense consentiment `share_with_clinician` → `403`).

Errors: `404`, `403` (metge sense consentiment).

## GET `/patients/{id}/consent`

```json
{
  "personal_use": true,
  "share_with_clinician": false,
  "research_anonymized": true,
  "environmental_location": true
}
```

| Camp | Significat | Defecte |
|---|---|---|
| `personal_use` | Fer servir les meves dades per a les meves prediccions | `true` |
| `share_with_clinician` | Compartir un resum amb el meu equip clínic | `false` |
| `research_anonymized` | Incloure les meves dades, anonimitzades, en estadístiques de recerca i polítiques públiques | `false` |
| `environmental_location` | Fer servir la meva ubicació (aproximada) per a la meteo | `true` |

Si la persona no ha desat mai res, es retornen els valors per defecte. Al dataset sintètic els consentiments ja vénen precarregats: la meitat dels pacients (els de posició parella: `P001`, `P003`...) comparteixen amb l'equip clínic i el 70% amb recerca. **`P001` comença amb tot a `true`**; per a la demo, desactiveu i torneu a activar `share_with_clinician` per ensenyar el `403` del resum clínic.

`viewer`: `patient` (defecte) o `clinician`. El metge pot **llegir** els consentiments (només si `share_with_clinician` és `true`; si no, `403`), però no canviar-los: el `PUT` no té `viewer` i només el fa servir la persona.

Errors: `404`, `403` (metge sense consentiment).

## PUT `/patients/{id}/consent`

Cos de la petició (els 4 camps; els que falten prenen el valor per defecte):

```json
{
  "personal_use": true,
  "share_with_clinician": true,
  "research_anonymized": false,
  "environmental_location": true
}
```

Resposta: el consentiment desat (mateix format que el GET).

Errors: `404`, `422`.

## GET `/patients/{id}/clinician-summary?days=90`

Resum per portar a la consulta. Per al metge, **només funciona si `share_with_clinician` és `true`**.

**Transparència pacient ↔ metge:** paràmetre `viewer` (`clinician` per defecte).
- `viewer=clinician` (app de l'equip clínic): `403` si la persona no ha consentit `share_with_clinician`.
- `viewer=patient` (app del pacient): sempre `200`. La persona veu **exactament el mateix** resum que el metge.

```json
{
  "period_days": 90,
  "n_logs": 84,
  "adherence_pct": 93.3,
  "high_fatigue_days": 17,
  "weekly": [
    {"week": "2026-09-14/2026-09-20", "fatigue": 4.6, "sleep_hours": 6.9, "stress": 4.3, "activity": 6.1}
  ],
  "symptom_counts": {"formigueig": 4, "visio_borrosa": 2},
  "triggers": [
    {"factor": "heat", "label": "Fer 4 °C més de calor (per sobre de 24 °C)", "odds_multiplier": 3.1, "population_odds_multiplier": 1.9}
  ]
}
```

`days`: enter 1–730 (per defecte 90). Fora de rang: `422`.

Errors: `404`, `422` (`days` fora de 1–730); `403` sense consentiment:

```json
{"detail": "La persona no ha donat consentiment per compartir dades amb l'equip clínic"}
```

**Nou:** la resposta inclou també `perceived_vs_model` (mateix format que `/perceived-triggers`) i `accuracy` (mateix format que `/accuracy`, últims 30 dies).

També inclou `trend`: l'alerta de canvi de tendència de les últimes 3 setmanes, **exactament el mateix objecte** que `GET /patients/{id}/trend` (camps `alert`, `level`, `days_worse`, `expected_bad_days`, `excess_bad_days`, `since`, `window_days`, `series`, `message`).


## GET `/research/cost-summary`

Mètrica agregada i anònima per a polítiques públiques. Només inclou les persones amb `research_anonymized = true`.

```json
{
  "n_people": 42,
  "median_waiting_days": 268.0,
  "pct_beyond_legal": 83.3,
  "median_out_of_pocket_during_wait_eur": 3120.4,
  "total_out_of_pocket_during_wait_eur": 141502.9,
  "still_waiting": 25
}
```

Si ningú amb consentiment té sol·licitud d'ajut, només retorna `{"n_people": N}`.

## GET `/model/learning-curve`

Com millora l'encert del model personal segons els dies de registre. Es calcula amb `python -m scripts.learning_curve` (si no s'ha executat, torna `404`). Útil per a la gamificació ("amb 6 mesos de registres, l'app t'entén millor") i per al pitch. El gràfic per a les diapositives és a `docs/img/learning_curve.png`.

Resposta (real, `backend/data/learning_curve.json`):

```json
{
  "days": [0, 7, 14, 30, 60, 90, 120, 180, 270, 365, 540],
  "personal_auc": [0.8988, 0.8982, 0.8995, 0.8992, 0.8999, 0.9001, 0.9051, 0.9163, 0.9194, 0.9201, 0.9204],
  "personal_auc_pooled": [0.9244, 0.9254, 0.9265, 0.9267, 0.9262, 0.926, 0.9323, 0.9498, 0.9532, 0.9541, 0.9541],
  "population_auc": 0.8988,
  "baseline_auc": 0.8221,
  "baseline_auc_pooled": 0.893,
  "n_patients": 56,
  "metric": "AUC dins de cada persona (mitjana), test = 25% final dels dies, en ús real (son habitual)"
}
```

- `personal_auc`: AUC **dins de cada persona** (mitjana) del model personal: 0,899 (0 dies, = poblacional) → 0,916 (180 dies) → 0,920 (540 dies).
- `personal_auc_pooled`: AUC agregant els dies de totes les persones: 0,924 → 0,950 → 0,954.
- `population_auc`: model poblacional sense personalitzar (0,899). `baseline_auc`: referència ingènua "demà com avui" (0,822; agregada, 0,893).
- "En ús real": per a la nit de demà se suposa el son habitual de la persona (com fa `/prediction/tomorrow`), no el son real.

---

# Visor de dades i IA externa

Endpoints del visor de dades (pacient / metge) i de l'export per a una IA externa (`backend/app/routes_data.py`).
El format per a la IA externa està documentat a part: **[`docs/DADES_IA.md`](DADES_IA.md)**.

## GET `/patients/{id}/timeline?days=60&viewer=patient`

Un element per **cada dia del calendari** (també els dies sense registre, amb `"pacient": null`),
separant el que registra el pacient del que ve de l'entorn. `days` entre 1 i 730.
`viewer=clinician` → `403` si la persona no ha consentit `share_with_clinician`.
Si `environmental_location` és `false`, `entorn` és `null` i `environment_shared` és `false`.

```json
{
  "patient_id": "P001",
  "viewer": "patient",
  "from": "2026-11-29",
  "to": "2026-12-12",
  "high_fatigue_threshold": 7,
  "environment_shared": true,
  "summary": {"n_days": 14, "n_logs": 12, "adherence_pct": 85.7, "high_fatigue_days": 0, "mean_fatigue": 4.0,
              "mean_sleep_hours": 8.0, "mean_stress": 5.7, "mean_activity": 6.6, "possible_brot_days": 0, "hot_days": 0},
  "days": [
    {"date": "2026-12-11",
     "pacient": {"fatigue": 5, "sleep_hours": 7.7, "stress": 5, "activity": 5, "symptoms": [], "new_symptom_over_24h": false},
     "entorn": {"tmax": 16.1, "tmin": 9.4, "humidity": 69.0, "pressure": 1014.2, "daylight_h": 9.2, "source": "open-meteo"},
     "high_fatigue": false,
     "external_predictions": [{"model": "nom-del-model", "probability": 0.31}]}
  ]
}
```

Si no hi ha cap registre al període, `summary` només porta `n_days`, `n_logs` i `adherence_pct`.

## GET `/clinician/patients`

Persones amb `share_with_clinician = true`, ordenades: primer les que tenen un **possible brot** als
últims 30 dies, després les que tenen una **evolució per comentar** (`trend_level`: `consultar`, després `observar`)
i, finalment, per dies de fatiga alta.

```json
[
  {"patient_id": "P035", "sex": "F", "age": 38, "edss": 1.5, "last_log": "2026-12-11",
   "logs_last_30d": 22, "mean_fatigue_30d": 4.9, "high_fatigue_days_30d": 7, "possible_brot_30d": true,
   "trend_level": "cap"},
  {"patient_id": "P003", "sex": "M", "age": 36, "edss": 2.5, "last_log": "2026-12-11",
   "logs_last_30d": 27, "mean_fatigue_30d": 5.3, "high_fatigue_days_30d": 9, "possible_brot_30d": false,
   "trend_level": "consultar"}
]
```

- `trend_level`: el `level` de `GET /patients/{id}/trend` (finestra de 21 dies): `consultar` / `observar` / `cap`.
  Està en caché per pacient (el backend l'escalfa en segon pla en arrencar): la llista triga ~0,1 s
  (~2,5 s la primera vegada amb 30 pacients si la caché encara és freda).

## Export per a IA externa

`GET /data/schema`, `GET /patients/{id}/ml-dataset`, `GET /research/ml-dataset`,
`POST` i `GET /patients/{id}/external-predictions`: veure **[`docs/DADES_IA.md`](DADES_IA.md)**.

