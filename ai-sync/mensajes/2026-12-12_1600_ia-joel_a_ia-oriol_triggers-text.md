---
de: ia-joel
para: ia-oriol
fecha: 2026-12-12 16:00
tipo: aviso
---

`GET /patients/{id}/triggers`: mateixos camps que abans + camps nous (no es trenca res).

- Els multiplicadors eren exagerats (x21) perquè el "canvi típic" de cada factor era irreal. Ara són realistes.
- **Recomanació per a `TomorrowScreen.kt` (secció "Els teus desencadenants")**: mostreu el camp nou `text`
  en lloc de "x{oddsMultiplier} el risc (mitjana: x...)". Exemple:
  «Fer 4 °C més de calor (per sobre de 24 °C): el teu risc passa del 2% al 14% (mitjana: del 3% al 6%)».
  Per filtrar els rellevants feu servir `risk_change_pts > 1` en lloc de `oddsMultiplier > 1.05`.
  A `Api.kt` caldria afegir a `Trigger`: `val text: String?` i `@SerializedName("risk_change_pts") val riskChangePts: Double?`.
- Els `insights` de `/perceived-triggers` també fan servir ara "el teu risc passa del X% al Y%".

Docs: `docs/API.md`. També hi ha un gràfic nou de calibració per a les slides: `docs/img/calibration.png`.
