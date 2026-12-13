# Dades, model i referències

Aquest document explica **d'on surten les dades**, **com hem construït el dataset sintètic**, **quines variables fa servir el model**, **com funciona el model** i **com l'avaluem**. Tot el que hi ha aquí correspon al codi de `backend/app/` i `backend/scripts/`.

---

## 1. Per què dades sintètiques?

Per predir la fatiga de demà necessitem, per a moltes persones amb EM, **un diari de fatiga dia a dia + son/estrès/activitat + la meteo d'aquell dia**. Hem buscat datasets oberts i **no n'hi ha cap que ho tingui**:

| Font | Què té | Per què no ens serveix (ara) |
|---|---|---|
| **Floodlight Open** (Roche) | Proves al mòbil (prova de dits, marxa, equilibri...) de persones amb EM. Es distribueix per **Synapse** amb registre. | Són tests funcionals, **no un diari de fatiga**, i no hi ha accés immediat durant una hackató. |
| **BRAINTEASER ALS & MS datasets** (Zenodo, registre 14857741; article a *Scientific Data*, 2025; https://zenodo.org/records/23600219) | Dades clíniques longitudinals d'ELA i EM, incloses variables ambientals. | **Accés restringit** (cal sol·licitud). El citem com a **treball relacionat** i com a **possible validació futura** del nostre model. |
| **Ametris** (biblioteca de datasets digitals) | Només un dataset d'EM de **caigudes amb wearables**. | No té fatiga diària. |

> Atenció: **https://floodlight.readthedocs.io** és una llibreria d'analítica esportiva que **no té res a veure** amb Floodlight Open de Roche. No us confongueu en buscar-ho.

**Solució:** generem dades **sintètiques** amb un model que es basa en la literatura (fenomen d'Uhthoff, etc.) i, això és clau, amb **meteo real** de Barcelona. Avantatge extra: com que sabem els paràmetres "veritables" de cada pacient sintètic, podem **comprovar si el model els redescobreix** (cosa impossible amb dades reals).

## 2. Meteo real: Open-Meteo

`backend/app/weather.py` descarrega meteo **diària** d'[Open-Meteo](https://open-meteo.com) (gratis, sense clau d'API) per a **Barcelona** (lat 41.39, lon 2.17, zona horària Europe/Madrid; configurable a `config.py`):

- **Històric:** `https://archive-api.open-meteo.com/v1/archive` (fins fa 7 dies).
- **Últims dies + previsió:** `https://api.open-meteo.com/v1/forecast` (`past_days`, `forecast_days`).

Variables: temperatura màxima, mínima i mitjana (`tmax`, `tmin`, `tmean`), humitat relativa mitjana (`humidity`), pressió en superfície (`pressure`) i hores de llum (`daylight_h`).

- Es guarda una **caché** a `backend/data/weather_cache.csv`.
- **Sense internet**, es genera un **clima sintètic de Barcelona** (estacionalitat + anomalies persistents que simulen onades de calor/fred). Les respostes ho indiquen amb `"source": "synthetic"`. Els tests fan servir sempre aquest clima sintètic.

## 3. El generador sintètic (`backend/app/synth.py`)

Per defecte: **60 pacients × 730 dies** (2 anys fins ahir, perquè el període de test inclogui un estiu), llavor aleatòria 42 (`config.py`). Sortida a `backend/data/synthetic/`: `patients.csv`, `daily_logs.csv`, `expenses.csv`, `aid_applications.csv`, i també es carrega a la BD SQLite.

### 3.1 Pacients i paràmetres "veritables"

Cada pacient té dades demogràfiques (2/3 dones, edat ~N(42, 10), EDSS entre 0 i 8) i **la seva pròpia sensibilitat a cada factor**. Aquests paràmetres `true_*` es guarden a `patients.csv` però **el model no els veu mai**:

| Paràmetre | Com es genera | Base a la literatura |
|---|---|---|
| Sensible a la calor | **70%** dels pacients | El fenomen d'Uhthoff afecta el **60–80%** de les persones amb EM |
| Llindar de calor | Uniforme entre **23 i 27 °C** | Varia entre persones |
| Efecte de la calor | Lognormal (~0.32 per °C sobre el llindar) si és sensible; ~0 si no | |
| Efecte dels **canvis bruscos** de temperatura | Per cada °C de salt per sobre de 3 °C d'un dia a l'altre | Disfunció termoreguladora |
| Efecte dels **primers freds** | Baixada respecte a la mitjana dels 3 dies anteriors, per sobre de 4 °C | |
| Efecte del **deute de son** | Mitjana de les **2 últimes nits** per sota de 7 h | |
| Efecte de l'**estrès** | Estrès del dia (més alt entre setmana) | |
| Efecte del **sobreesforç** | Activitat d'ahir per sobre de 6/10 → patró **"boom-bust"** (un dia que et passes, l'endemà ho pagues) | |
| **Arrossegament** de fatiga | La fatiga d'ahir influeix en la d'avui | |
| Nivell basal | Més alt com més alt és l'EDSS, la **depressió**, l'**ansietat** i el nombre d'**altres malalties cròniques** (perfil, vegeu sota) | Berrigan et al. 2016 |

**Perfil del pacient** (Berrigan et al., *Neurology* 2016, n = 949): la fatiga en EM s'associa sobretot amb els símptomes de **depressió** (β estandarditzat 0,45), després l'**ansietat** (0,18), la **discapacitat** EDSS (0,13) i el nombre d'**altres malalties cròniques** (0,12). Cada pacient sintètic té una depressió i una ansietat latents (correlacionades entre elles i amb l'EDSS i les comorbiditats, com al model de camins de l'article) que expliquen part de les diferències de fatiga de base entre persones (la dispersió total no canvia). El que la persona respon a l'app és una mesura breu i sorollosa: **PHQ-2** (ànim, 0-6) i **GAD-2** (ansietat, 0-6), qüestionaris de domini públic; ~20% i ~40% puntuen ≥ 3, com a l'article. Les comorbiditats segueixen la distribució de l'article (43% cap, 29% una, 16% dues...).

El **pacient de demo `P001`** està fixat perquè l'exemple sigui clar: dona, 38 anys, EDSS 2.0, adherència 95%, **molt sensible a la calor** (llindar 24 °C) i **al son**.

### 3.2 Registres diaris

Cada dia es calcula una puntuació (log-odds) sumant els efectes anteriors + soroll, i es converteix a **fatiga 0–10**. També es simulen les variables que la persona registraria:

- **Son**: ~7.1 h, pitjor després de **nits càlides** (tmin > 20 °C) i quan la fatiga és alta.
- **Estrès**: més alt de dilluns a divendres.
- **Activitat**: més baixa quan hi ha fatiga, més alta el cap de setmana.
- **Símptomes de pseudobrot (Uhthoff)**: en persones sensibles, amb probabilitat creixent amb la calor apareixen `visio_borrosa`, `formigueig` o `debilitat`. Són **transitoris**.
- **Brots reals** (rars, ~0.15 per any i persona, durada 5–15 dies): **no depenen del temps**, pugen molt la fatiga i es marquen amb `simptoma_nou` i `new_symptom_over_24h = 1`. **No es poden predir amb la meteo**, i per això l'app, quan veu un símptoma nou de més de 24 h, **no fa predicció i deriva a l'equip d'EM**.
- **Adherència** realista: cada pacient registra entre el **72% i el 97%** dels dies (hi ha forats, com a la vida real).

### 3.3 Costos i ajuts

| Concepte | Com es genera |
|---|---|
| **Fisioteràpia** | Setmanal (dilluns), 35–60 €, més probable com més EDSS |
| **Desplaçaments** | Associats a cada sessió de teràpia, 4–25 € |
| **Cures informals** | Setmanals si EDSS ≥ 2: 2–6 h × (1 + 3·EDSS/8), **valorades a 10 €/h** (valor de reemplaçament aproximat) |
| **Material** | Mensual (dia 1), 15–120 € |
| **Adaptacions de la llar** | Rares, 300–3.500 € |
| **Sol·licitud d'ajut** | Una per pacient (`dependencia` si EDSS ≥ 4, si no `discapacitat`), en els primers 120 dies; **espera ~N(261, 70) dies** (entre 60 i 500). Si la resolució cau en el futur, queda **en espera**. |

`backend/app/cost.py` converteix això en la xifra "**cost assumit de la pròpia butxaca abans que arribi l'ajut**", el cost per dia d'espera i el cost estimat del retard respecte al termini legal (180 dies) i a l'objectiu del Pla Cura (60 dies). Vegeu `docs/API.md` → `hidden-cost`.

## 4. Variables del model (`backend/app/features.py`)

Cada fila és **el vespre del dia t**: el que la persona ha registrat avui + la **previsió de demà**. L'objectiu és **fatiga(t+1) ≥ 7** (`HIGH_FATIGUE_THRESHOLD` a `config.py`).

| Variable (`FEATURES`) | Significat | Exemple de frase a l'app |
|---|---|---|
| `heat` | Graus de tmax de demà **per sobre de 24 °C** | "Calor prevista per demà: 31 °C" |
| `temp_jump` | Canvi brusc de tmax avui → demà, **més enllà de 3 °C** | "Pujada brusca de 8 °C" |
| `cold_drop` | Baixada sobtada de demà respecte als **3 dies anteriors**, més enllà de 4 °C (primers freds) | "Arriben els primers freds" |
| `humidity` | Humitat mitjana de demà (%) | "Humitat (85%)" |
| `pressure_change` | Canvi de pressió avui → demà (hPa) | "Canvi de pressió atmosfèrica (-9 hPa)" |
| `daylight` | Hores de llum de demà | "Hores de llum (9.2 h)" |
| `sleep_deficit` | Hores per sota de 7 h la nit passada | "Poc son (5.0 h)" |
| `stress` | Estrès d'avui (0–10) | "Estrès alt avui (8/10)" |
| `overexertion` | Activitat d'avui per sobre de 6 (sobreesforç) | "Molta activitat avui (9/10)" |
| `fatigue_today` | Fatiga d'avui (0–10) | "Fatiga d'avui (6/10)" |

Hem triat a propòsit variables **simples i amb significat clínic**, perquè cada predicció es pugui explicar en una frase.

## 5. El model (`backend/app/model.py`)

Tot implementat amb **numpy** (unes 200 línies), sense caixes negres.

1. **Model poblacional.** Regressió logística amb **totes** les persones (variables estandarditzades, petita regularització L2, ajust per Newton-Raphson). Serveix per a qui acaba de començar (*cold start*). Es desa a `backend/data/population_model.json`.
2. **Model personal.** Regressió logística amb **les dades d'una sola persona**, però **regularitzada cap al model poblacional** (penalització `λ·‖w − w_poblacional‖²`, amb `λ = 8`, `PERSONAL_PRIOR_STRENGTH`, ajustat amb la corba d'aprenentatge). Amb pocs dies s'assembla al poblacional; amb molts dies aprèn el seu propi patró. Amb 0 dies és **exactament** el poblacional (hi ha un test que ho comprova). A l'API es **re-entrena sol** cada vegada que hi ha un registre nou.
3. **Explicació.** Com que el model és lineal en log-odds, l'aportació de cada factor és:

   **aportació = pes personal × (valor de demà − valor habitual de la persona)**

   on el *valor habitual* és la **mediana** de la persona (la seva línia base). Els 3 factors amb aportació positiva més gran (> 0.10) són els **motius**; els 3 amb aportació negativa més gran són els **factors protectors**. Cada un es tradueix a una frase (`describe`).
4. **Nivell de risc.** `baix` si p < 0.30, `moderat` si 0.30 ≤ p < 0.60, `alt` si p ≥ 0.60 (`RISK_LEVELS` a `config.py`).
5. **Desencadenants personals** (`sensitivities`). Per a cada factor, quant **multiplica les odds** un canvi típic ("fer 4 °C més de calor", "dormir 2 hores menys"...), per a la persona i per a la mitjana. Això és el que veu la persona com "els teus desencadenants vs la mitjana".
6. **Perfil del pacient** (`PROFILE_FEATURES`: EDSS, comorbiditats, PHQ-2, GAD-2). No entra al model diari: el model poblacional n'aprèn l'efecte sobre la fatiga de base (pesos ≥ 0) i, per a cada persona, **desplaça el punt de partida** (intercept del prior) del seu model personal. Així una persona nova té prediccions ajustades **des del primer dia**; amb els seus registres, el model aprèn el seu propi nivell i el perfil hi pesa cada cop menys. Pesos apresos (log-odds per desviació estàndard): ànim PHQ-2 +0,31, EDSS +0,25, ansietat GAD-2 +0,15, comorbiditats ~0, el mateix ordre que l'article. Usuari nou (0 dies): AUC 0,922 → **0,927** amb perfil. La millora és modesta perquè la fatiga d'avui ja reflecteix molt el nivell de la persona; amb dades reals l'efecte podria ser més gran.
7. **Restriccions de signe clíniques** (`NONNEG_FEATURES`). Calor, canvis bruscos de temps, poc son, estrès, sobreesforç i fatiga d'avui **mai** poden fer baixar el risc: el seu pes ha de ser ≥ 0 (Newton projectat). Sense això, amb poques dades el model personal podia aprendre un signe al revés per atzar i el simulador deia coses absurdes ("si dorms menys, et trobaràs millor"). Humitat, pressió i hores de llum es deixen lliures. La restricció **no canvia** l'AUC, ni la calibració, ni la corba d'aprenentatge (comprovat abans i després), i el simulador passa a ser coherent per als 60 pacients.

## 6. Avaluació (`backend/scripts/train.py`)

Avaluació honesta amb **split temporal**: per a cada pacient, entrenem amb el **75% inicial** dels dies i provem amb el **25% final** (mai fem servir el futur per predir el passat). Comparem amb **AUC** (1.0 = perfecte, 0.5 = a l'atzar):

1. **Baseline ingenu "demà = avui"**: fer servir la fatiga d'avui com a predicció. És el rival a batre: si no el superem, el model no aporta res.
2. **Model poblacional.**
3. **Model personal** (poblacional + ajust a la persona).

A més, calculem la **correlació entre la sensibilitat a la calor apresa** pel model personal **i la veritable** (`true_b_heat`). Si és alta, vol dir que el model **redescobreix** qui és sensible a la calor. Això només es pot fer amb dades sintètiques i és un bon argument per al pitch.

Finalment s'entrena el model poblacional amb **totes** les dades, es desa i s'imprimeixen els pesos (log-odds per desviació estàndard).

Executeu `python -m scripts.train` i apunteu els números reals per a les diapositives (canvien segons la meteo descarregada).

### 6.1 Validació (12/12/2026)

- **Reproduïble** (dades amb perfil, 13/12/2026): baseline 0,897 · poblacional 0,922 · personal 0,960 (0,958 en ús real, sense saber el son d'aquesta nit) · ECE 0,025 (IC 95%: 0,017–0,036, bootstrap per pacient) · correlació calor apresa vs real 0,88 · pseudobrot 0,935 (només calor: 0,823) · usuari nou 0,922 → 0,927 amb perfil. Corba d'aprenentatge dins de cada persona: 0,896 (dia 0) → 0,918 (1 any). Sense fuites de dades.
- **Calibratge** (`scripts/calibration.py`, gràfic `docs/img/calibration.png`): de mitjana, el percentatge que mostra l'app es desvia **uns 2–3 punts** de la realitat. L'interval és ample perquè amb 60 pacients l'ECE canvia segons quins pacients i dies caiguin al test (amb les dades del 12/12 sortia 0,019, dins del mateix interval). El model es queda una mica curt als riscos intermedis perquè el període de test (estiu inclòs) té més dies dolents (33%) que el d'entrenament: és un desajust d'estació, no de quantitat de dades.
- **Xifra honesta per al pitch: l'AUC dins de cada persona** (distingeix els seus dies bons dels dolents): **0,92 vs 0,82** del baseline. L'AUC "agrupat" (0,96) també premia distingir persones i estacions.
- Avís de risc **alt** (p ≥ 0,6): precisió 0,90, sensibilitat 0,73. 9 de 60 persones, de risc baix, gairebé mai arriben a "alt".
- **Més dades sintètiques no ajuden**: de 60 a 480 pacients, 0 de millora; de 2 a 4 anys d'història, +0,01. El model ja és a ~0,01 del sostre teòric d'aquestes dades. Un model més complex (interaccions, boosting) no millora.
- **El que més aportaria**: dades **reals** (30-60 pacients ja servirien), **millor mesura** (un error de ±2 punts a la fatiga costa 10 vegades més que perdre la meitat dels dies), **sensors** (son, passos, temperatura corporal) i saber què té **previst demà** la persona.

### 6.2 Alerta de canvi de tendència (`backend/app/trend.py`)

Mira si, durant les últimes setmanes (finestra de 21 dies per defecte), la persona té **més dies dolents dels que el seu model personal esperaria** pel temps, el son, l'estrès i l'activitat. No és un diagnòstic: és un suggeriment per comentar-ho a la propera visita.

- **Mètode**: model personal entrenat **només amb els dies d'abans de la finestra**; per a cada dia, residu = (dia dolent? 1 : 0) − probabilitat esperada, i un **CUSUM** d'un sol costat. La "fatiga d'avui" se substitueix pel valor habitual de la persona (si no, el model explicaria la mala ratxa amb la mateixa mala ratxa). No fa servir el símptoma nou > 24 h (això ja és l'alerta clínica).
- **Paràmetres** (`k = 0,30`, `h = 2,0`, mínim 4 dies dolents), triats amb `python -m scripts.eval_trend` sobre ~40.000 finestres sintètiques:
  - empitjoraments graduals injectats: **65%** surten com a *consultar* en ≤ 20 dies (mediana 15 dies);
  - brots sintètics (només 18, xifra orientativa): 61% en ≤ 14 dies, sense fer servir el símptoma nou;
  - falses alarmes: ~**1 episodi per pacient i any**.
- Nivells: `consultar`, `observar` o `cap`. A l'app surt a *Dades* (targeta "Evolució") i a la llista de pacients de l'equip clínic. Contracte: `docs/API.md` → `/trend`.

## 7. Limitacions (cal dir-les al pitch)

- **Dades sintètiques.** Els resultats demostren que el **mètode** funciona i és interpretable, **no** que la predicció sigui clínicament vàlida. Cal validar-ho amb dades reals (p. ex. BRAINTEASER) i amb un estudi prospectiu.
- **La temperatura ambient és només un indicador** (proxy) de la **temperatura corporal**, que és la que de debò desencadena el fenomen d'Uhthoff. Aire condicionat, exercici, dutxes calentes o febre no hi surten. Un wearable amb temperatura cutània milloraria el model.
- **Meteo d'una sola ubicació** (Barcelona) per a tothom al prototip.
- **No és un producte sanitari.** És orientatiu i no substitueix el criteri de l'equip clínic.
- **No distingeix un brot real d'un pseudobrot.** Per això, davant d'un símptoma nou de més de 24 h, l'app **no prediu i deriva** a l'equip d'EM.
- **Autoregistre**: la fatiga és subjectiva i hi ha dies sense registre (adherència 72–97%).
- **Estrès**: al generador, l'estrès afecta la fatiga **del mateix dia**, però per predir demà només coneixem l'estrès d'avui. Per això el model hi veu poc efecte l'endemà per a la majoria de persones (correlació amb el real 0,52). Amb dades reals caldria preguntar per l'estrès o l'esforç **previst** per a demà.
- **Costos**: les quantitats i el valor de 10 €/h de les cures informals són **suposicions** (a `config.py`), basades en ordres de magnitud de la literatura, no en dades de famílies reals.

## 8. Referències

- **Uhthoff Phenomenon.** *StatPearls* (NCBI Bookshelf). Prevalença de l'empitjorament amb la calor en EM (60–80%).
- **Davis SL, et al.** Disfunció termoreguladora en l'esclerosi múltiple. PubMed **30459034**.
- **Moebus S, et al.** *iScience* **27**:108965 (2024). Relació entre condicions ambientals/meteorològiques i símptomes.
- **Ministeri de Sanitat (2025).** Cost de l'EM: entre **10.486 i 27.217 € per persona i any**, segons l'EDSS.
- **Observatori Estatal de la Dependència (octubre 2026).** Espera mitjana de **261 dies** per a la resolució de la dependència, davant d'un termini legal de **180 dies**.
- **Pla Cura (Govern, 2026).** Objectiu de resolució en **60 dies**.
- **BRAINTEASER ALS & MS datasets.** Zenodo, registre 14857741; *Scientific Data* (2025); https://zenodo.org/records/23600219 — treball relacionat i possible validació futura.
- **Floodlight Open** (Roche), via Synapse — proves funcionals amb mòbil en EM.
- **Open-Meteo** — https://open-meteo.com (Historical Weather API i Forecast API).
- **Berrigan LI, et al.** Health-related quality of life in multiple sclerosis: direct and indirect effects of comorbidity. *Neurology* 2016;86:1–8. Determinants de la fatiga (depressió, ansietat, EDSS, comorbiditats) i escala de fatiga diària validada (D-FIS).
- **Zhang T, et al.** Effects of physical comorbidities on disability progression in multiple sclerosis. *Neurology* 2018;90:e1–9. Cada comorbiditat afegeix +0,18 punts d'EDSS (cardiopatia isquèmica +0,31, epilèpsia +0,68): context per a l'equip clínic.
- **Calabrese M, et al.** "Better explanations" in multiple sclerosis diagnostic workup. *Neurology* 2019;92:e1–11. Malalties que imiten l'EM: per això l'app parteix d'un diagnòstic confirmat i deriva qualsevol símptoma nou.
- **Kroenke K, et al.** PHQ-2 (2003) i GAD-2 (2007): cribratges breus d'ànim i ansietat, de domini públic.
