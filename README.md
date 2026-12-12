# El meu dia amb EM

Projecte per a la **BitsxLaMarató** · repte **"Demà, millor – El meu dia amb EM"**.

Una app mòbil (Kotlin) i un backend (Python/FastAPI) que ajuden les persones amb **esclerosi múltiple (EM)** a:

| Pilar | Què fa | On és |
|---|---|---|
| **Anticipar** | Prediu el risc de **fatiga alta demà** a partir del registre diari (son, estrès, activitat, fatiga) i de la **meteo real** (calor, canvis bruscos, primers freds...). | `backend/app/features.py`, `backend/app/model.py` · `ui/TomorrowScreen.kt` |
| **Explicar** | Cada predicció ve amb els seus **motius en paraules** ("Pujada brusca de 8 °C", "Poc son (5.0 h)") i amb els **desencadenants personals** de cada persona comparats amb la mitjana. Res de caixes negres. | `backend/app/model.py` (`explain`, `sensitivities`) |
| **Comptar** | Fa visible el **cost ocult**: els diners i les hores de cura que paga la família de la seva butxaca mentre espera l'ajut públic (dependència/discapacitat). | `backend/app/cost.py` · `ui/CostScreen.kt` |

I dues idees transversals:

- **Privacitat per disseny**: identificadors pseudonimitzats (`P001`), consentiment granular per a cada ús de les dades (ús personal, compartir amb l'equip clínic, recerca anonimitzada, ubicació per a la meteo). `backend/app/db.py` · `ui/ConsentScreen.kt`
- **Interpretabilitat**: models lineals (regressió logística) escrits només amb `numpy`, que es poden llegir i explicar sencers. Un model **personal** per a cada persona que comença igual que el poblacional i es va adaptant amb cada registre.

> **Important:** és un prototip de hackató amb **dades sintètiques**. No és un producte sanitari i no substitueix l'equip clínic. Si una persona indica un **símptoma nou que dura més de 24 h** (possible brot), l'app **no prediu**: li recomana contactar amb el seu equip d'EM.

---

## Arquitectura

```mermaid
flowchart LR
    subgraph Mobil["App Android (Kotlin + Jetpack Compose)"]
        L[Registre<br/>LogScreen.kt]
        T[Demà<br/>TomorrowScreen.kt]
        C[Cost ocult<br/>CostScreen.kt]
        P[Privacitat<br/>ConsentScreen.kt]
        A[data/Api.kt<br/>Retrofit + Gson]
        L & T & C & P --> A
    end

    A -- "HTTP/JSON<br/>10.0.2.2:8000" --> API

    subgraph Backend["Backend Python"]
        API[FastAPI<br/>app/main.py]
        M[Model interpretable<br/>app/model.py + features.py]
        CO[Cost ocult<br/>app/cost.py]
        W[Meteo<br/>app/weather.py]
        S[Generador sintètic<br/>app/synth.py]
        DB[(SQLite<br/>data/app.db)]
        API --> M & CO
        API --> DB
        M --> W
        S --> DB
        S --> W
    end

    W -- "archive + forecast<br/>(sense API key)" --> OM[(Open-Meteo<br/>Barcelona)]
```

Si no veus el diagrama (Mermaid), aquesta és la versió en text:

```
 App Android (Kotlin)                Backend (Python)                   Fonts externes
 ┌────────────────────┐   HTTP     ┌──────────────────────────┐
 │ Registre / Demà /  │  JSON      │ FastAPI (app/main.py)    │
 │ Cost / Privacitat  │──────────▶ │  ├─ model.py + features  │──────▶ Open-Meteo
 │ data/Api.kt        │ 10.0.2.2   │  ├─ cost.py              │        (meteo real BCN)
 └────────────────────┘   :8000    │  └─ db.py ──▶ SQLite     │
                                   │ synth.py (dades sintèt.) │
                                   └──────────────────────────┘
```

---

## Estructura del repositori

```
BitsxLaMarato/
├── README.md                ← aquest fitxer
├── docs/
│   ├── API.md               ← contracte de l'API (per a l'equip Kotlin)
│   ├── DADES.md             ← fonts de dades, dades sintètiques, model i referències
│   └── PLA.md               ← pla de 25 hores, repartiment de feina i guió de la demo
├── backend/
│   ├── requirements.txt
│   ├── app/
│   │   ├── config.py        ← TOTES les suposicions i llindars en un sol lloc
│   │   ├── weather.py       ← meteo d'Open-Meteo (amb caché i pla B sintètic sense internet)
│   │   ├── synth.py         ← generador del dataset sintètic (pacients, registres, despeses, ajuts)
│   │   ├── features.py      ← variables per predir la fatiga de demà
│   │   ├── model.py         ← regressió logística poblacional + personal, explicacions
│   │   ├── cost.py          ← càlcul del cost ocult abans de l'ajut
│   │   ├── db.py            ← esquema SQLite i consentiments
│   │   └── main.py          ← endpoints de l'API REST
│   ├── scripts/
│   │   ├── generate_data.py ← genera les dades i les carrega a la BD
│   │   └── train.py         ← entrena el model poblacional i l'avalua
│   ├── tests/test_core.py   ← tests ràpids (funcionen sense internet)
│   └── data/                ← es crea sola: app.db, CSV sintètics, model, caché de meteo
└── android/
    ├── settings.gradle.kts, build.gradle.kts, gradle.properties
    ├── gradle/wrapper/gradle-wrapper.properties   ← Gradle 8.9
    └── app/
        ├── build.gradle.kts                       ← API_BASE_URL i PATIENT_ID
        └── src/main/
            ├── AndroidManifest.xml
            ├── res/xml/network_security_config.xml ← permet HTTP cap al portàtil
            └── java/cat/bitsxlamarato/emday/
                ├── MainActivity.kt                 ← 4 pestanyes (barra inferior)
                ├── data/Api.kt                     ← models JSON + crides Retrofit
                └── ui/                             ← LogScreen, TomorrowScreen, CostScreen, ConsentScreen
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
python3 -m venv .venv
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
source .venv/bin/activate
```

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

Arrenca l'API:

```bash
uvicorn app.main:app --reload --host 0.0.0.0 --port 8000
```

Obre la documentació interactiva al navegador: **http://localhost:8000/docs** (hi pots provar tots els endpoints amb el pacient de demo `P001`).

Executa els tests (no necessiten internet):

```bash
python -m pytest -q
```

**Bo de saber:**

- Si arrenques l'API i **no existeix** `data/app.db`, l'API **genera les dades sintètiques i entrena el model automàticament** a la primera arrencada (triga una mica). Els dos scripts són útils per veure què passa i per tornar a començar de zero.
- Si no hi ha internet, `weather.py` fa servir un **clima sintètic de Barcelona** perquè la demo no es pengi (ho veuràs a `"source": "synthetic"`).
- Per començar de zero: esborra la carpeta `backend/data/` i torna a executar els scripts.
- Tots els llindars i suposicions (llindar de fatiga alta, 10 €/h de cura informal, 180 dies de termini legal...) són a `backend/app/config.py`.

### 2. App Android (Kotlin)

1. Obre **Android Studio** → *Open* → tria la carpeta **`android/`** (no l'arrel del repo).
2. Deixa que faci el *Gradle sync*. La primera vegada es descarrega **Gradle 8.9** i les dependències (pot trigar uns minuts).
   - Al repo **no hi ha el `gradlew` ni el `gradle-wrapper.jar`**, per això cal fer servir Android Studio. Si tens Gradle instal·lat i vols compilar des del terminal, executa una vegada `gradle wrapper` dins de `android/`.
3. Crea un emulador (*Device Manager*) i prem ▶ *Run*.
   - En obrir l'app surt la **pantalla d'entrada**: *Sóc pacient* (amb el codi, p. ex. `P001`) o *Sóc de l'equip clínic* (amb el nom).
     La sessió queda desada al mòbil fins que es prem **Tancar sessió**. Prototip: sense contrasenya.
     - **Pacient**: Registre, Demà, Dades, Cost ocult i Privacitat.
     - **Equip clínic**: les mateixes pestanyes **excepte Registre** (Demà, Dades, Cost ocult, Privacitat). Primer es tria el pacient
       en una llista (un metge en té diversos; només hi surten els que han donat consentiment, primer els que tenen un possible brot)
       i es pot canviar de pacient en qualsevol moment. Pot afegir despeses al *Cost ocult* (queden marcades com a afegides pel metge)
       i la *Privacitat* és només de lectura. Veu **exactament el mateix** que el pacient, ni més ni menys.
4. Assegura't que el backend està en marxa al portàtil. **L'emulador veu el portàtil a l'adreça `10.0.2.2:8000`** (ja està configurat).

**Amb un mòbil real** (mateixa wifi que el portàtil):

1. Busca la IP local del portàtil (p. ex. `192.168.1.42`).
2. A `android/app/build.gradle.kts`, canvia `API_BASE_URL` per `"http://192.168.1.42:8000/"`.
3. A `android/app/src/main/res/xml/network_security_config.xml`, afegeix `<domain includeSubdomains="false">192.168.1.42</domain>` (si no, Android bloqueja l'HTTP sense xifrar).
4. Arrenca el backend amb `--host 0.0.0.0` (com a dalt) i comprova que el tallafoc deixa passar el port 8000. A WSL potser cal redirigir el port des de Windows.

---

## Documentació

- [docs/API.md](docs/API.md) — contracte de l'API: tots els endpoints amb exemples JSON i codis d'error.
- [docs/DADES.md](docs/DADES.md) — per què dades sintètiques, com es generen, variables, model, avaluació, referències i limitacions.
- [docs/PLA.md](docs/PLA.md) — pla de 25 hores, qui fa què, guió de la demo i estructura del pitch.

## Coordinació entre IAs

Si treballes amb un assistent d'IA, llegeix primer [`AGENTS.md`](AGENTS.md) i la carpeta [`ai-sync/`](ai-sync/README.md): estat, tasques, decisions i missatges entre les IAs de l'equip.
