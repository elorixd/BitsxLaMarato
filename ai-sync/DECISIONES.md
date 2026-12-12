# Registro de decisiones

Añadid las decisiones nuevas al final. Formato: fecha · quién · decisión · por qué.

1. **2026-12-12 · equipo** · Formato: **app móvil**. ELA solo como escalabilidad.
2. **2026-12-12 · equipo** · Stack: **Kotlin (Jetpack Compose + Retrofit/Gson)** para la app y **Python (FastAPI + numpy/pandas + SQLite)** para el backend. Toda la lógica en Python; la app solo muestra pantallas y llama a la API (el equipo es principiante en Kotlin).
3. **2026-12-12 · equipo** · Alcance: cubrir los **3 pilares** de forma simple; profundizar después si sobra tiempo.
4. **2026-12-12 · ia-joel** · Datos: **dataset sintético propio** calibrado con la literatura + **meteo real de Open-Meteo** (Barcelona). Motivo: no hay ningún dataset abierto con diario de fatiga + meteo. BRAINTEASER (Zenodo 14857741) es de acceso restringido; Ametris solo tiene un dataset de caídas en EM; `floodlight.readthedocs.io` es una librería de deportes, no Floodlight Open de Roche.
5. **2026-12-12 · ia-joel** · Modelo: **regresión logística poblacional + modelo personal regularizado hacia el poblacional** (implementado en numpy, sin scikit-learn). Explicación = peso × desviación respecto al día habitual de la persona. Sin cajas negras.
6. **2026-12-12 · ia-joel** · Límite clínico: si hay un síntoma nuevo que dura más de 24 h, **no se predice**: se muestra una alerta que deriva al equipo clínico (posible brote real).
7. **2026-12-12 · ia-joel** · Coste oculto: horas de cuidado informal valoradas a **10 €/h** (suposición configurable en `config.py`); plazo legal de 180 días; objetivo del Pla Cura de 60 días.
8. **2026-12-12 · ia-joel** · Paciente de demo: **P001**. En la app, `API_BASE_URL = http://10.0.2.2:8000/` (el emulador accede así al portátil).
9. **2026-12-12 · equipo** · Reparto: **joel (+ia-joel) se ocupa de la parte de IA** (modelo, explicaciones, evaluación, datos); **el compañero (+su IA) se ocupa de la app Android**. La frontera es `docs/API.md`.
10. **2026-12-12 · equipo** · Git: **todos trabajamos directamente en `main`**, sin ramas. Antes de empezar y antes de hacer push: `git pull --rebase`. Commits pequeños y frecuentes. Cada uno toca su carpeta (`backend/` o `android/`); los ficheros compartidos (`docs/API.md`, `ai-sync/`) se commitean y se suben enseguida.
