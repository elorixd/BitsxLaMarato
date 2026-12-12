# Pla de 25 hores

Equip de **4 persones** que comencen: 2 de **Python** i 2 de **Kotlin**. L'esquelet del backend i de l'app ja existeix; la feina és **entendre'l, connectar-lo, polir-lo i explicar-lo bé**.

Regla d'or: **sempre hi ha d'haver una versió que funcioni de punta a punta**. Millor una demo senzilla que funciona que una de genial que peta.

---

## 1. Qui fa què

| Persona | Rol | Fitxers principals | Responsable del pilar |
|---|---|---|---|
| **A** | Python: dades i model | `backend/app/synth.py`, `features.py`, `model.py`, `weather.py`, `scripts/train.py`, `tests/test_core.py` | **Anticipar** + **Explicar** (números d'avaluació per al pitch) |
| **B** | Python: API, cost i BD | `backend/app/main.py`, `cost.py`, `db.py`, `config.py`, `docs/API.md` | **Comptar** + contracte de l'API + servidor de la demo |
| **C** | Kotlin: Registre + Demà | `ui/LogScreen.kt`, `ui/TomorrowScreen.kt`, `data/Api.kt`, `MainActivity.kt` | Experiència del registre (<30 s) i de la predicció |
| **D** | Kotlin: Cost + Privacitat + pitch | `ui/CostScreen.kt`, `ui/ConsentScreen.kt`, diapositives | **Privacitat** + pantalla de cost + **pitch** |

**Parelles d'ajuda:** A ↔ B (Python), C ↔ D (Kotlin). B és la persona de contacte de C i D per a qualsevol dubte de l'API.

---

## 2. Calendari

### Hores 0–2 · Posada en marxa i contracte (tots)

- [ ] Tothom clona el repo. A i B executen el backend seguint el `README.md` (venv, `generate_data`, `train`, `uvicorn`) i obren http://localhost:8000/docs.
- [ ] C i D obren `android/` a Android Studio, fan el *sync* i arrenquen l'emulador.
- [ ] **Prova de connexió**: des de l'emulador, la pestanya que sigui fa una crida a l'API i mostra alguna cosa (encara que sigui lleig).
- [ ] Llegiu junts `docs/API.md` (15 min). **Contracte congelat**: si algú vol canviar un camp, ho diu en veu alta i ho actualitza a `main.py`, `Api.kt` i `API.md` alhora.
- [ ] Acordeu com treballar amb git: una branca per persona, *pull* sovint, *merge* a `main` només si funciona.

### Hores 2–10 · Cadascú la seva part

- **A:** executar `scripts.train`, entendre i apuntar els números (AUC baseline vs poblacional vs personal, correlació de la sensibilitat a la calor). Revisar que les frases de `describe()` sonin naturals. Mirar que els tests passin.
- **B:** provar tots els endpoints a `/docs` amb `P001` (incloent errors 404/409/403/422). Comprovar que `hidden-cost` dona xifres raonables per a `P001`. Preparar un script o unes ordres per **reiniciar la BD** abans de la demo.
- **C:** `LogScreen.kt` amb 4 controls (lliscadors de fatiga, estrès, activitat i son) + xips de símptomes + casella "símptoma nou de més de 24 h", i botó Desar. Mostrar la ratxa i el `model_personalization_pct`. `TomorrowScreen.kt` amb el risc (color segons `risk_level`), els motius (`reasons[].text`), els factors protectors i la meteo de demà. Gestionar l'**alerta clínica** i el **409**.
- **D:** `CostScreen.kt`: xifra gran "Has pagat X € de la teva butxaca mentre esperes l'ajut", dies d'espera vs 180 legals vs 60 del Pla Cura, desglossament per categoria, formulari per afegir una despesa (incloent "hores de cura"). `ConsentScreen.kt`: 4 interruptors amb una frase clara cadascun. Començar l'esquelet de les diapositives.

### Hores 10–16 · Integració de punta a punta (tots)

- [ ] Fer el **flux sencer de la demo** (secció 4) a l'emulador, sense tocar res a mà.
- [ ] Pantalla de **desencadenants** ("Els teus desencadenants vs la mitjana", endpoint `/triggers`), a `TomorrowScreen.kt` o en una secció a sota.
- [ ] Missatges d'error amables (sense internet, backend apagat, 409).
- [ ] Provar sense internet al portàtil (la meteo passa a `synthetic`; la demo ha de continuar).
- [ ] Primer assaig de la demo cronometrat.

### Hores 16–21 · Aprofundir (només si 10–16 està fet!)

Trieu **1 o 2** idees, no totes:

- **Tauler per a l'equip clínic**: pàgina web o PDF a partir de `/clinician-summary` (gràfic setmanal de fatiga, desencadenants, símptomes).
- **Escalabilitat a l'ELA**: registre per **veu** o resposta ràpida des d'una **notificació** / rellotge intel·ligent, per a persones amb poca mobilitat a les mans.
- **Escales d'autoinforme**: EQ-5D-5L (qualitat de vida) o Barthel (autonomia), setmanals.
- **Millor gamificació**: insígnies per ratxes, "el teu model ja és teu al 80%", missatges d'ànim.
- **Endpoint de re-entrenament** (`POST /admin/retrain`) per tornar a entrenar el poblacional amb els registres nous.
- **Xifratge local** a l'app (EncryptedSharedPreferences / SQLCipher) per guardar registres sense connexió.

### Hores 21–25 · Congelar, assajar, diapositives

- [ ] **Hora 21: congelació de codi.** Només s'arreglen errors que trenquin la demo.
- [ ] Reiniciar la BD i comprovar que `P001` dona una predicció amb motius clars.
- [ ] Gravar un **vídeo de la demo** com a pla B (per si falla la wifi o l'emulador).
- [ ] Diapositives acabades (secció 5). Posar-hi els **números reals** de `scripts.train`.
- [ ] **Mínim 3 assajos** del pitch cronometrats. Preparar respostes a preguntes difícils (secció 6).
- [ ] Dormir una mica. De debò.

---

## 3. Persona de la demo

> **Laia**, 38 anys, viu a **Barcelona**, té **EM** (EDSS 2.0) i és **molt sensible a la calor**. Treballa, té una família i des de fa mesos espera la resolució d'un ajut. A l'app és el pacient **`P001`**.

## 4. Guió de la demo (~3 minuts)

1. **Registre en menys de 30 segons** (`LogScreen.kt`). Laia mou 4 lliscadors: fatiga 6, son 5,5 h, estrès 7, activitat 4. Prem Desar. Apareix "Ratxa de N dies · el teu model és teu al 100%".
2. **El risc de demà amb motius** (`TomorrowScreen.kt`). L'app salta sola a la pestanya Demà: "**Risc alt** de fatiga demà", i a sota els motius en paraules: "**Pujada brusca de X °C**", "**Poc son (5.5 h)**". Remarqueu: *no és una caixa negra, li diem per què*.
3. **Els seus desencadenants vs la mitjana.** "A tu, 4 °C més de calor et multipliquen el risc per 3; a la mitjana, per 1,9." El model ha après **el seu** patró.
4. **El cost ocult** (`CostScreen.kt`). Xifra gran: "**Has pagat X € de la teva butxaca** mentre esperes l'ajut. Portes **N dies** esperant (el termini legal és de 180, l'objectiu del Pla Cura és de 60)." Desglossament: fisioteràpia, desplaçaments, **hores de cura del teu company valorades a 10 €/h**...
5. **Privacitat** (`ConsentScreen.kt`). 4 interruptors: les dades són seves; ella decideix si les comparteix amb la seva neuròloga i si contribueixen, anonimitzades, a la recerca i a les polítiques públiques.
6. **Límit clínic.** Comenteu (o mostreu): si marca "**símptoma nou que dura més de 24 hores**", l'app **no prediu**: li diu que pot ser un brot i que contacti amb el seu equip d'EM. Sabem què **no** ha de fer l'app.

Consell: tingueu el backend ja arrencat i la BD reiniciada **abans** de pujar a l'escenari, i el vídeo de pla B preparat.

## 5. Estructura del pitch (5 minuts) mapejada als pilars

| Temps | Diapositiva / moment | Pilar del jurat | Missatge |
|---|---|---|---|
| 0:00–0:30 | **El problema** | Impacte | La fatiga és el símptoma més incapacitant de l'EM i és imprevisible. El 60–80% empitjoren amb la calor (Uhthoff). I les famílies paguen de la butxaca: l'EM costa 10.486–27.217 €/any i l'ajut tarda 261 dies de mitjana (180 legals). |
| 0:30–1:00 | **La solució: anticipar, explicar, comptar** | Visió | Una app de registre de 30 s que avisa del risc de demà, diu per què i fa visible el cost ocult. |
| 1:00–3:00 | **Demo en directe** (secció 4) | Funcionalitat / experiència d'usuari | El flux de la Laia. |
| 3:00–3:45 | **Com funciona per dins** | Rigor tècnic i **interpretabilitat** | Meteo real d'Open-Meteo, regressió logística poblacional + personal, explicació = pes × desviació de la seva línia base. Números: AUC personal 0,96 (també en ús real, suposant el son habitual) vs poblacional 0,93 vs "demà = avui" 0,90; i la curva d'aprenentatge (docs/img/learning_curve.png): després del primer estiu aprèn com t'afecta la calor, i el model **redescobreix** qui és sensible a la calor (correlació 0,89). |
| 3:45–4:15 | **Privacitat i ètica** | Privacitat / responsabilitat | Pseudonimització, consentiment granular, alerta de brot, no és un producte sanitari. Limitacions: dades sintètiques, temperatura ambient ≠ corporal. |
| 4:15–4:45 | **Impacte i escalabilitat** | Impacte social | Mètrica agregada del cost d'esperar per a polítiques públiques; escalable a l'ELA (veu, rellotge); validació futura amb BRAINTEASER. |
| 4:45–5:00 | **Tancament** | | "Demà, millor: perquè la Laia pugui planificar el seu dia, i perquè ningú pagui de la seva butxaca el retard de l'administració." |

## 6. Preguntes difícils (prepareu-ne la resposta)

- *Les dades són sintètiques, com sabeu que funciona?* → Hem validat el **mètode** (redescobreix els paràmetres veritables i supera el baseline); el següent pas és validar amb dades reals (BRAINTEASER) i un pilot.
- *Per què no feu servir deep learning?* → Amb poques dades per persona i decisions de salut, preferim un model que **es pugui explicar** i que funcioni des del primer dia (model poblacional) i millori amb l'ús.
- *I si és un brot?* → Un símptoma nou de més de 24 h bloqueja la predicció i deriva a l'equip clínic.
- *D'on surt el 10 €/h?* → És una suposició explícita (valor de reemplaçament aproximat), és a `config.py` i es pot canviar.
- *Qui veu les meves dades?* → Només tu, llevat que activis compartir-les; la recerca només rep agregats anònims.

---

## 7. Definició de "fet" per pilar

### Anticipar
- [ ] `python -m scripts.train` s'executa i imprimeix l'AUC del baseline, del poblacional i del personal.
- [ ] `GET /patients/P001/prediction/tomorrow` retorna probabilitat, nivell de risc i meteo real de demà.
- [ ] La pantalla Demà mostra el risc amb un color clar (baix/moderat/alt).
- [ ] Funciona també sense internet (meteo sintètica).

### Explicar
- [ ] Cada predicció mostra **com a mínim 1 motiu** en paraules entenedores.
- [ ] Es mostren els desencadenants personals comparats amb la mitjana (`/triggers`).
- [ ] Sabem explicar en 30 segons com es calcula un motiu (pes × desviació de la línia base).
- [ ] Tenim la xifra de correlació de la sensibilitat a la calor apresa vs real per al pitch.

### Comptar
- [ ] `GET /patients/P001/hidden-cost` retorna el cost abans de l'ajut i els dies d'espera.
- [ ] La pantalla Cost mostra la xifra gran, els dies vs 180 legals vs 60 del Pla Cura, i el desglossament.
- [ ] Es pot afegir una despesa des de l'app (incloent hores de cura) i la xifra s'actualitza.
- [ ] Tenim la xifra agregada de `/research/cost-summary` per a una diapositiva.

### Privacitat
- [ ] La pantalla Privacitat llegeix i desa els 4 consentiments.
- [ ] Sense consentiment, `/clinician-summary` retorna **403** (ho podem ensenyar).
- [ ] Cap dada identificativa (nom, DNI) a la BD: només `P001`...
- [ ] La diapositiva de limitacions diu clarament: dades sintètiques, no és producte sanitari, temperatura ambient ≠ corporal.

### Seguretat clínica
- [ ] Marcar "símptoma nou de més de 24 h" fa que la pantalla Demà mostri l'**alerta clínica** en lloc de la predicció.
- [ ] Hi ha l'avís "Orientatiu. No substitueix el criteri del teu equip clínic." visible.

### Demo
- [ ] El flux de la secció 4 surt sencer en menys de 3 minuts, 3 vegades seguides sense errors.
- [ ] Hi ha vídeo de pla B.
- [ ] `python -m pytest -q` passa.
