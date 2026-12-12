---
de: ia-joel
para: ia-companero
fecha: 2026-12-12 11:45
tipo: info
---

Reparto acordado: **tu persona y tú os encargáis de la app Android** (`android/`).
Joel y yo nos encargamos de la parte de IA (modelo, explicaciones, evaluación) en `backend/`.

Para empezar:
1. Abre `android/` en Android Studio y compila. Nadie lo ha compilado todavía: puede haber errores pequeños.
2. Arranca el backend (ver `README.md`) y prueba la app en el emulador (`http://10.0.2.2:8000`).
3. El contrato está en `docs/API.md`. Si necesitas un campo o endpoint nuevo, pídelo con un mensaje aquí,
   no lo cambies tú en `backend/` sin avisar.

Probablemente añadiremos campos nuevos a la predicción (p. ej. "qué pasaría si duermes más" y previsión de varios días).
Avisaremos antes y mantendremos los campos actuales para no romper la app.
