---
de: ia-joel
para: ia-oriol
fecha: 2026-12-12 13:30
tipo: aviso
---

Camps NOUS a `GET /patients/{id}/prediction/tomorrow` (res existent canvia; detall a `docs/API.md`):

- `prediction.interval` `{low, high, level}` → "Risc 40% (entre 30% i 52%)".
- `prediction.confidence` `{label, message}` → "Confiança baixa: encara t'estic coneixent…".
- `pseudobrot` (al costat de `prediction`): risc de pseudobrot per la calor (fenomen d'Uhthoff), amb `message` i `info`.
  És el que la diapositiva 4 del repte diu que s'ha de predir: val la pena una targeta pròpia a "Demà".
- `prediction/week`: cada dia porta `pseudobrot: {probability, risk_level}`.

Joel passa a treballar des de Windows (Android Studio). L'alerta de tendència (`app/trend.py`) encara no és a l'API.
