# El meu dia amb EM

Projecte per a la **BitsxLaMarató** · repte **"Demà, millor – El meu dia amb EM"**.

Una app mòbil (Kotlin) i un backend (Python/FastAPI) que ajuden les persones amb **esclerosi múltiple (EM)** a:

| Pilar | Què fa | On és |
|---|---|---|
| **Anticipar** | Prediu el risc de **fatiga alta demà** a partir del registre diari (son, estrès, activitat, fatiga) i de la **meteo real** (calor, canvis bruscos, primers freds...). També el risc de **pseudobrot** (fenomen d'Uhthoff) i un **semàfor de la setmana** per planificar. | `backend/app/model.py`, `features.py`, `week.py`, `uhthoff.py` · `ui/TomorrowScreen.kt` |
| **Explicar** | Cada predicció ve amb els seus **motius en paraules** ("Pujada brusca de 8 °C", "Poc son (5.0 h)"), un simulador **"I si...?"** i els **desencadenants personals** comparats amb la mitjana. L'app també diu **quant encerta** ("Ahir et vam dir…") i compara el que la persona creu que l'afecta amb el que diuen les seves dades. | `backend/app/model.py`, `feedback.py`, `perceived.py` |
| **Comptar** | Fa visible el **cost ocult**: els diners i les hores de cura que paga la família de la seva butxaca mentre espera l'ajut públic (dependència/discapacitat). | `backend/app/cost.py` · `ui/CostScreen.kt` |

I unes quantes idees transversals:

- **Privacitat per disseny**: identificadors pseudonimitzats (`P001`), consentiment granular per a cada ús de les dades (ús personal, compartir amb l'equip clínic, recerca anonimitzada, ubicació per a la meteo). L'equip clínic només veu les dades d'una persona si ella ho ha consentit, i veu **exactament el mateix** que ella. `backend/app/db.py` · `ui/ConsentScreen.kt`
- **Interpretabilitat**: models lineals (regressió logística) escrits només amb `numpy`, que es poden llegir i explicar sencers. Un model **personal** per a cada persona que comença igual que el poblacional (ajustat pel seu **perfil**: EDSS, comorbiditats, PHQ-2 i GAD-2) i es va adaptant amb cada registre.
- **Seguiment entre visites**: una **alerta de canvi de tendència** avisa quan, durant unes setmanes, la persona es troba pitjor del que el seu model esperaria (per comentar-ho a la propera visita, no és un diagnòstic). `backend/app/trend.py`
- **Accessibilitat**: **mode simple** amb lletra gran, més contrast i només l'essencial.

> **Important:** és un prototip de hackató amb **dades sintètiques**. No és un producte sanitari i no substitueix l'equip clínic. Si una persona indica un **símptoma nou que dura més de 24 h** (possible brot), l'app **no prediu**: li recomana contactar amb el seu equip d'EM.

---

## L'app

En obrir-la surt la **pantalla d'entrada**: *Sóc pacient* (amb el codi, p. ex. `P001`) o *Sóc de l'equip clínic* (amb el nom). Prototip: sense contrasenya; la sessió queda desada al mòbil fins que es prem **Tancar sessió**.

| Pestanya | Pacient | Equip clínic |
|---|---|---|
| **Registre** | Fatiga, son, estrès, activitat i símptomes en menys de 30 s; si el dia ha estat dur, "Què creus que t'ha afectat?". Després de desar: "Ahir et vam dir…" (què vam preveure i com t'has trobat). | — |
| **Demà** | Risc de fatiga alta amb motius, factors protectors, confiança de la predicció, "I si...?", consells, risc de pseudobrot, meteo, **semàfor de la setmana** i desencadenants personals vs la mitjana. | El mateix (no es desa a l'historial del pacient) |
| **Dades** | Visor dia a dia (el que registra la persona vs l'entorn), resum per a la consulta, encert de l'app, **Evolució** (alerta de tendència). | El mateix |
| **Cost ocult** | Cost assumit abans de l'ajut, dies d'espera vs 180 legals vs 60 del Pla Cura, desglossament i formulari per afegir despeses. | El mateix; les despeses que afegeix queden marcades com a *Afegida pel metge* |
| **Privacitat** | 4 consentiments i la targeta **El meu perfil** (EDSS, comorbiditats, PHQ-2, GAD-2). | Només lectura |

- **Equip clínic**: primer tria el pacient en una llista (només hi surten els que han donat consentiment; primer els que tenen un possible brot i després els que tenen l'evolució a *consultar* o *observar*). Pot canviar de pacient en qualsevol moment.
- **Mode simple** (només pacient): interruptor a la capçalera. Lletra gran, més contrast, frases curtes i només 3 pestanyes (Registre, Demà, Cost ocult).

---

## Arquitectura

```mermaid
flowchart LR
    subgraph Mobil["App Android (Kotlin + Jetpack Compose)"]
        E[Entrada<br/>LoginScreen.kt]
        L[Registre<br/>LogScreen.kt]
        T[Demà<br/>TomorrowScreen.kt]
        D[Dades<br/>DataScreen.kt]
        C[Cost ocult<br/>CostScreen.kt]
        P[Privacitat + perfil<br/>ConsentScreen.kt]
        A[data/Api.kt<br/>Retrofit + Gson]
        E & L & T & D & C & P --> A
    end

    A -- "HTTP/JSON<br/>10.0.2.2:8000" --> API

    subgraph Backend["Backend Python"]
        API[FastAPI<br/>app/main.py + routes_data.py]
        M[Models interpretables<br/>model.py, features.py, week.py,<br/>uhthoff.py, trend.py]
        F[Encert i percepció<br/>feedback.py, perceived.py]
        CO[Cost ocult<br/>cost.py]
        W[Meteo<br/>weather.py]
        S[Dades sintètiques + demo<br/>synth.py, demo.py]
        DB[(SQLite<br/>data/app.db)]
        API --> M & F & CO
        API --> DB
        M --> W
        S --> DB
        S --> W
    end

    W -- "archive + forecast<br/>(sense API key)" --> OM[(Open-Meteo<br/>Barcelona)]
```

Si no veus el diagrama (Mermaid), aquesta és la versió en text:

```
 App Android (Kotlin)                Backend (Python)                     Fonts externes
 ┌────────────────────┐   HTTP     ┌────────────────────────────────┐
 │ Entrada / Registre │  JSON      │ FastAPI (main.py, routes_data) │
 │ Demà / Dades /     │──────────▶ │  ├─ model, features, week,     │
 │ Cost / Privacitat  │ 10.0.2.2   │  │  uhthoff, trend             │──────▶ Open-Meteo
 │ data/Api.kt        │   :8000    │  ├─ feedback, perceived, cost  │        (meteo real BCN)
 └────────────────────┘            │  └─ db.py ──▶ SQLite           │
                                   │ synth.py + demo.py             │
                                   └────────────────────────────────┘
```

**Decisions de disseny**

- **Tota la lògica és al backend Python**; l'app Kotlin només mostra pantalles i crida l'API. La frontera és el contracte de [`docs/API.md`](docs/API.md), que ha de coincidir amb `backend/app/main.py` i `android/.../data/Api.kt`.
- **Dades sintètiques calibrades amb la literatura + meteo real** d'Open-Meteo: no hi ha cap dataset obert amb diari de fatiga + meteo (vegeu [`docs/DADES.md`](docs/DADES.md) §1).
- **Model poblacional + model personal regularitzat cap al poblacional** (numpy, sense scikit-learn). Explicació = pes × desviació respecte al dia habitual de la persona.
- **Límit clínic**: amb un símptoma nou de més de 24 h no es prediu; es deriva a l'equip d'EM.
- Totes les suposicions i llindars (fatiga alta ≥ 7, 10 €/h de cura informal, 180 dies de termini legal, 60 del Pla Cura...) són a `backend/app/config.py`.

---

## Resultats (dades sintètiques)

Detall i validació a [`docs/DADES.md`](docs/DADES.md) §6.1. Split temporal per pacient (75% entrenament / 25% test final).

- **AUC dins de cada persona** (distingir els seus dies bons dels dolents): **0,92** vs **0,82** del baseline "demà = avui". És la xifra honesta per al pitch.
- AUC agrupat: personal **0,960** (0,958 en ús real, sense saber el son d'aquesta nit) · poblacional 0,922 · baseline 0,897.
- **Calibratge**: el percentatge que mostra l'app es desvia uns 2–3 punts de la realitat (ECE 0,025). Gràfic: `docs/img/calibration.png`.
- El model **redescobreix** qui és sensible a la calor: correlació 0,88 entre la sensibilitat apresa i la real.
- **Pseudobrot**: AUC 0,935 (només amb la calor: 0,823).
- **Corba d'aprenentatge** dins de cada persona: 0,896 (dia 0) → 0,918 (1 any). Gràfic: `docs/img/learning_curve.png`.
- **Alerta de tendència**: detecta el 65% dels empitjoraments graduals (mediana 15 dies), amb ~1 falsa alarma per pacient i any.

---

## Estructura del repositori

```
BitsxLaMarato/
├── README.md                ← aquest fitxer
├── docs/
│   ├── API.md               ← contracte de l'API (tots els endpoints, amb exemples JSON)
│   ├── DADES.md             ← fonts de dades, dades sintètiques, model, avaluació, referències
│   ├── DADES_IA.md          ← format de l'export per a una IA externa i del retorn de prediccions
│   ├── PLA.md               ← guió de la demo i estructura del pitch
│   └── img/                 ← corba d'aprenentatge i calibratge
├── backend/
│   ├── requirements.txt
│   ├── app/
│   │   ├── config.py        ← TOTES les suposicions i llindars en un sol lloc
│   │   ├── weather.py       ← meteo d'Open-Meteo (amb caché i pla B sintètic sense internet)
│   │   ├── synth.py         ← generador del dataset sintètic (pacients, perfil, registres, despeses, ajuts)
│   │   ├── demo.py          ← escenaris de demo (P001 i P003)
│   │   ├── features.py      ← variables per predir la fatiga de demà
│   │   ├── model.py         ← regressió logística poblacional + personal, explicacions, "I si...?"
│   │   ├── week.py          ← semàfor de la setmana
│   │   ├── uhthoff.py       ← model de pseudobrot (fenomen d'Uhthoff)
│   │   ├── trend.py         ← alerta de canvi de tendència (CUSUM)
│   │   ├── feedback.py      ← "Ahir et vam dir…" i encert de l'app
│   │   ├── perceived.py     ← el que la persona creu que l'afecta vs les dades
│   │   ├── cost.py          ← càlcul del cost ocult abans de l'ajut
│   │   ├── dataset.py       ← dades per al visor i export per a una IA externa
│   │   ├── db.py            ← esquema SQLite i consentiments
│   │   ├── main.py          ← endpoints de l'API REST
│   │   └── routes_data.py   ← endpoints del visor de dades i de l'export
│   ├── scripts/
│   │   ├── generate_data.py ← genera les dades i les carrega a la BD
│   │   ├── train.py         ← entrena el model poblacional i l'avalua
│   │   ├── train_uhthoff.py, calibration.py, learning_curve.py, eval_trend.py  ← avaluacions
│   │   └── demo_reset.py    ← prepara la BD per a la demo
│   ├── tests/               ← tests (funcionen sense internet)
│   └── data/                ← es crea sola: app.db, CSV sintètics, models, caché de meteo
└── android/
    ├── settings.gradle.kts, build.gradle.kts, gradle.properties
    ├── gradle/wrapper/gradle-wrapper.properties   ← Gradle 8.9
    └── app/
        ├── build.gradle.kts                       ← API_BASE_URL
        └── src/main/
            ├── AndroidManifest.xml
            ├── res/xml/network_security_config.xml ← permet HTTP cap al portàtil
            └── java/cat/bitsxlamarato/emday/
                ├── MainActivity.kt                 ← entrada, capçalera i pestanyes (pacient / equip clínic)
                ├── data/                           ← Api.kt (models JSON + Retrofit), Session.kt, DisplayPrefs.kt (mode simple)
                └── ui/                             ← Login, Log, Tomorrow, Data, Cost, Consent, ProfileCard, theme/
```

---

## Posada en marxa ràpida

### 1. Backend (Python 3.10 o superior)

Entra a la carpeta del backend:

```bash
cd backend
```

Crea un entorn virtual (així les llibreries no es barregen amb les del sistema):

```bash
python3 -m venv .venv            # Linux / macOS / WSL
python -m venv .venv             # Windows (o bé: py -m venv .venv)
```

> **Debian / Ubuntu / WSL:** si aquesta ordre falla amb un error de `ensurepip`, instal·la el paquet de venv de la teva versió de Python (per exemple `python3.12-venv`) i torna-ho a provar:
>
> ```bash
> sudo apt install python3.12-venv
> ```
>
> (Canvia `3.12` per la versió que et digui `python3 --version`.)

Activa l'entorn (cal fer-ho cada cop que obris un terminal nou):

```bash
source .venv/bin/activate        # Linux / macOS / WSL
.venv\Scripts\Activate.ps1       # Windows (PowerShell)
.venv\Scripts\activate.bat       # Windows (cmd)
```

> **Windows (PowerShell):** si surt "l'execució de scripts està desactivada en aquest sistema", executa una vegada `Set-ExecutionPolicy -Scope CurrentUser RemoteSigned` i torna-ho a provar.

Instal·la les dependències:

```bash
pip install -r requirements.txt
```

Genera el dataset sintètic (60 pacients, 2 anys, meteo real de Barcelona) i carrega'l a la base de dades:

```bash
python -m scripts.generate_data
```

Entrena el model poblacional i mira'n l'avaluació (AUC, comparació amb "demà = avui"...):

```bash
python -m scripts.train
```

Prepara els pacients de demo (`P001` i `P003`):

```bash
python -m scripts.demo_reset
```

Arrenca l'API:

```bash
uvicorn app.main:app --host 0.0.0.0 --port 8000
```

Obre la documentació interactiva al navegador: **http://localhost:8000/docs** (hi pots provar tots els endpoints amb el pacient de demo `P001`).

Executa els tests (no necessiten internet):

```bash
python -m pytest -q
```

**Bo de saber:**

- Si arrenques l'API i **no existeix** `data/app.db`, l'API **genera les dades sintètiques i entrena els models automàticament** a la primera arrencada (~40 s, ja amb els escenaris de demo de `P001` i `P003`). Els scripts són útils per veure què passa i per tornar a començar de zero. Després dels scripts, la primera arrencada també triga ~30 s (calcula l'historial de prediccions): espera abans d'obrir l'app.
- Si no hi ha internet, `weather.py` fa servir un **clima sintètic de Barcelona** perquè la demo no es pengi (ho veuràs a `"source": "synthetic"`).
- Per començar de zero: esborra la carpeta `backend/data/` (`rm -rf data`, o a PowerShell `Remove-Item -Recurse -Force data`) i torna a executar els scripts. `GET /model/learning-curve` torna `404` fins que executis `python -m scripts.learning_curve` (que també reescriu `docs/img/learning_curve.png`).
- Les dades sintètiques acaben el dia abans de generar-les: si la demo és un altre dia, torna a generar-les (o fes el registre d'avui en directe) perquè "demà" quadri.
- Després de canviar codi o de fer `demo_reset`, **reinicia el servidor** (a Windows, el `--reload` d'uvicorn no recarrega bé).

### 2. App Android (Kotlin)

1. Obre **Android Studio** → *Open* → tria la carpeta **`android/`** (no l'arrel del repo).
2. Deixa que faci el *Gradle sync*. La primera vegada es descarrega **Gradle 8.9** i les dependències (pot trigar uns minuts).
   - Al repo **no hi ha el `gradlew` ni el `gradle-wrapper.jar`**, per això cal fer servir Android Studio. Si tens Gradle instal·lat i vols compilar des del terminal, executa una vegada `gradle wrapper` dins de `android/`.
3. Crea un emulador (*Device Manager*) i prem ▶ *Run*.
4. Assegura't que el backend està en marxa al portàtil. **L'emulador veu el portàtil a l'adreça `10.0.2.2:8000`** (ja està configurat).

**Amb un mòbil real** (mateixa wifi que el portàtil):

1. Busca la IP local del portàtil (p. ex. `192.168.1.42`).
2. A `android/app/build.gradle.kts`, canvia `API_BASE_URL` per `"http://192.168.1.42:8000/"`. (L'HTTP sense xifrar ja està permès a `network_security_config.xml`; en producció caldria HTTPS.)
3. Arrenca el backend amb `--host 0.0.0.0` (com a dalt) i comprova que el tallafoc deixa passar el port 8000. A WSL potser cal redirigir el port des de Windows.

---

## Demo

### Preparar-la

1. Amb el backend ja configurat, des de `backend/`:

   ```bash
   python -m scripts.demo_reset
   ```

   Neteja el que s'ha afegit provant l'app (registres i despeses de prova, consentiments canviats), aplica els escenaris de demo de `P001` i `P003` i en recalcula les prediccions. No cal esborrar `data/`.
2. **Reinicia el servidor** (Ctrl+C i torna a executar `uvicorn ...`) perquè recarregui els models.
3. Obre l'app a l'emulador.

### Pacients de demo

- **`P001` — demo del pacient** (*Sóc pacient* → `P001`). La Laia: 38 anys, EDSS 2.0, molt sensible a la calor i al son. Fa ~10 dies va tenir una mala ratxa guionitzada (sobreesforç + poc son), que es veu a *Dades* i a l'encert de l'app, i el seu ajut encara està pendent (*Cost ocult*).
- **`P003` — demo de l'equip clínic** (*Sóc de l'equip clínic* → qualsevol nom). A la llista de pacients, `P003` surt amb **Evolució: consultar** (empitjorament gradual les últimes ~2,5 setmanes). A *Dades* hi ha la targeta d'evolució.

### Trucs

- **Setmana de calor (demo amagada)**: a *Demà*, **mantén premut el títol "La setmana"** ("Aquesta setmana" en mode simple). El semàfor passa a mostrar la setmana del 10/07/2026 (onada de calor, meteo real històrica). Torna-ho a fer per tornar a la setmana real.
- **Mode simple**: interruptor **"Mode simple"** a la capçalera (només pacient).
- **Límit clínic**: al *Registre*, marca "Tinc un símptoma nou que dura més de 24 hores" i desa; *Demà* mostra l'alerta en lloc de la predicció. (`demo_reset` ho deixa com estava.)
- Sense internet la demo continua: la meteo passa a ser sintètica.

Guió de la demo i estructura del pitch: [`docs/PLA.md`](docs/PLA.md).

---

## Documentació

- [docs/API.md](docs/API.md) — contracte de l'API: tots els endpoints amb exemples JSON i codis d'error.
- [docs/DADES.md](docs/DADES.md) — per què dades sintètiques, com es generen, variables, model, avaluació, referències i limitacions.
- [docs/DADES_IA.md](docs/DADES_IA.md) — export de dades per a una IA externa i retorn de les seves prediccions.
- [docs/PLA.md](docs/PLA.md) — guió de la demo, estructura del pitch i preguntes difícils.

## Limitacions

- **Dades sintètiques**: demostren que el mètode funciona i és interpretable, no que sigui clínicament vàlid. Cal validar-ho amb dades reals.
- La temperatura ambient és només un indicador de la temperatura corporal, i la meteo és d'una sola ubicació (Barcelona).
- **No és un producte sanitari**: és orientatiu i no substitueix el criteri de l'equip clínic.
- Prototip: entrada sense contrasenya i backend en HTTP a la xarxa local. En producció caldria autenticació i HTTPS.

Més detall a [`docs/DADES.md`](docs/DADES.md) §7.
