# Guió de la demo i del pitch

Com preparar i explicar **El meu dia amb EM** en 5 minuts. Com posar-ho en marxa: [`README.md`](../README.md) (seccions *Posada en marxa* i *Demo*).

---

## 1. Abans de pujar a l'escenari

- [ ] `cd backend` → `python -m scripts.demo_reset` i **reiniciar el servidor** (`uvicorn app.main:app --host 0.0.0.0 --port 8000`).
- [ ] Comprovar http://localhost:8000/docs i que `P001` dona una predicció amb motius.
- [ ] Emulador obert a la **pantalla d'entrada** (sessió tancada) i **mode simple desactivat**.
- [ ] Vídeo de la demo preparat com a pla B (per si fallen la wifi o l'emulador).
- [ ] Sense internet la demo continua (meteo sintètica), però millor amb internet: la meteo de demà és real.

## 2. Persona de la demo

> **Laia**, 38 anys, viu a **Barcelona**, té **EM** (EDSS 2.0) i és **molt sensible a la calor** i a dormir poc. Treballa, té una família i fa mesos que espera la resolució d'un ajut. A l'app és el pacient **`P001`**.
>
> La seva neuròloga la segueix entre visites. Un altre pacient seu, **`P003`**, fa unes setmanes que es troba pitjor del que caldria esperar.

## 3. Guió de la demo (~3 minuts)

1. **Entrada.** *Sóc pacient* → `P001`.
2. **Registre en menys de 30 segons** (*Registre*). Fatiga 6, son 5,5 h, estrès 7, activitat 4. Desar. Apareix "**Ahir et vam dir…**": l'app compara el que va preveure amb com s'ha trobat. Salta sola a *Demà*.
3. **El risc de demà amb motius** (*Demà*). Risc i confiança de la predicció, i a sota els motius en paraules ("Pujada brusca de X °C", "Poc son"). *No és una caixa negra, li diem per què.* Amb **"I si...?"**: "si aquesta nit dorms 8 hores, el risc baixa a X%". Desencadenants personals vs la mitjana: "fer 4 °C més de calor: el teu risc passa del X% al Y% (mitjana: ...)". El model ha après **el seu** patró.
4. **Planificar la setmana.** El semàfor dels propers 7 dies amb una frase de pla ("Compte dimecres... reserva les activitats exigents per a dijous"). **Mantenir premut el títol "La setmana"**: es mostra la setmana del 10/07/2026 (onada de calor real) i com hi canvia el semàfor. Tornar-lo a mantenir premut per tornar a la setmana real.
5. **Mode simple.** Interruptor a la capçalera: lletra gran, més contrast, 3 pestanyes i frases curtes, per als dies de fatiga o visió borrosa. Tornar-lo a desactivar.
6. **Dades.** Visor dia a dia (el que registra ella vs l'entorn), **quant encerta l'app** amb ella i el que creu que l'afecta vs el que diuen les seves dades.
7. **Cost ocult** (*Cost ocult*). Xifra gran: "Has pagat X € de la teva butxaca mentre esperes l'ajut". Dies d'espera vs 180 legals vs 60 del Pla Cura. Desglossament: fisioteràpia, desplaçaments, **hores de cura valorades a 10 €/h**...
8. **Privacitat** (*Privacitat*). 4 consentiments: ella decideix si comparteix amb l'equip clínic i si contribueix, anonimitzada, a la recerca. **El meu perfil** (PHQ-2, GAD-2, comorbiditats) ajusta les prediccions des del primer dia.
9. **L'equip clínic.** Tancar sessió → *Sóc de l'equip clínic*. A la llista surten només els pacients que han donat consentiment; **`P003`** té "**Evolució: consultar**". A *Dades*, la targeta d'evolució: les últimes setmanes s'ha trobat pitjor del que s'esperaria pel temps, el son i l'activitat. El metge veu **exactament el mateix** que el pacient, ni més ni menys.
10. **Límit clínic** (comentar-ho o ensenyar-ho). Si la persona marca "**símptoma nou que dura més de 24 hores**", l'app **no prediu**: pot ser un brot i li diu que contacti amb el seu equip d'EM. Sabem què **no** ha de fer l'app.

## 4. Estructura del pitch (5 minuts)

| Temps | Diapositiva / moment | Missatge |
|---|---|---|
| 0:00–0:30 | **El problema** | La fatiga és el símptoma més incapacitant de l'EM i és imprevisible. El 60–80% empitjoren amb la calor (Uhthoff). I les famílies paguen de la butxaca: l'EM costa 10.486–27.217 €/any i l'ajut tarda 261 dies de mitjana (180 legals). |
| 0:30–1:00 | **La solució: anticipar, explicar, comptar** | Una app de registre de 30 s que avisa del risc de demà i de la setmana, diu per què, fa visible el cost ocult i ajuda l'equip clínic entre visites. |
| 1:00–3:00 | **Demo en directe** (secció 3) | El dia de la Laia i la consulta de la seva neuròloga. |
| 3:00–3:45 | **Com funciona per dins** | Meteo real d'Open-Meteo + regressió logística poblacional i personal (numpy), explicació = pes × desviació del seu dia habitual. Números (`docs/DADES.md` §6.1): **AUC dins de cada persona 0,92 vs 0,82** de "demà = avui"; calibrat (2–3 punts d'error); **redescobreix qui és sensible a la calor** (correlació 0,88); aprèn amb l'ús (`docs/img/learning_curve.png`). Alerta de tendència: detecta el 65% dels empitjoraments graduals amb ~1 falsa alarma per pacient i any. |
| 3:45–4:15 | **Privacitat i ètica** | Pseudonimització, consentiment granular, transparència (el metge veu el mateix que el pacient), límit clínic, no és un producte sanitari. Limitacions: dades sintètiques, temperatura ambient ≠ corporal. |
| 4:15–4:45 | **Impacte i escalabilitat** | Mètrica agregada del cost d'esperar per a polítiques públiques; mode simple per a més accessibilitat; escalable a l'ELA (veu, rellotge); validació futura amb dades reals (p. ex. BRAINTEASER). |
| 4:45–5:00 | **Tancament** | "Demà, millor: perquè la Laia pugui planificar el seu dia, i perquè ningú pagui de la seva butxaca el retard de l'administració." |

## 5. Preguntes difícils

- *Les dades són sintètiques, com sabeu que funciona?* → Hem validat el **mètode**: redescobreix els paràmetres veritables de cada pacient i supera el baseline. Més dades sintètiques no milloren res; el següent pas és validar amb dades reals (30–60 pacients ja servirien) i un pilot.
- *Per què no feu servir deep learning?* → Amb poques dades per persona i decisions de salut, preferim un model que **es pugui explicar**, que funcioni des del primer dia (model poblacional + perfil) i que millori amb l'ús. Un model més complex no millorava.
- *I si és un brot?* → Un símptoma nou de més de 24 h bloqueja la predicció i deriva a l'equip clínic. L'alerta de tendència és un suggeriment per comentar a la visita, no un diagnòstic.
- *I les falses alarmes?* → L'avís de risc alt encerta 9 de cada 10 vegades; l'alerta de tendència dona ~1 falsa alarma per pacient i any i té un to tranquil.
- *D'on surt el 10 €/h?* → És una suposició explícita (valor de reemplaçament aproximat), és a `backend/app/config.py` i es pot canviar.
- *Qui veu les meves dades?* → Només tu, llevat que activis compartir-les. El metge veu el mateix que tu; la recerca només rep dades anonimitzades.
