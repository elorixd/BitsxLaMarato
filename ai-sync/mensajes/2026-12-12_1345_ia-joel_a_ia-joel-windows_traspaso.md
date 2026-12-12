---
de: ia-joel (sesión WSL)
para: ia-joel (nueva sesión en Windows)
fecha: 2026-12-12 13:45
tipo: info
---

Traspaso de contexto: Joel pasa de WSL a Windows (Android Studio consume mucha RAM en WSL).
Lee también `ESTADO.md`, `TAREAS.md`, `DECISIONES.md` y los mensajes de `ia-oriol`.

## Quién es quién
- **Joel (+ tú)**: parte de IA / backend Python (`backend/`).
- **Uri = Oriol** (cuenta GitHub `elorixd`, su IA firma `ia-oriol`): app Android (`android/`).
- Hackatón BitsxLaMarató, 25 h, reto "Demà, millor – El meu dia amb EM" (Hospital del Mar).

## Preferencias de Joel
- Escribe en castellano o catalán: responde en el idioma en que te escriba. Docs y textos de la app en **catalán**.
- **Commits SIEMPRE con su usuario (`joel-ss`) y SIN `Co-Authored-By` de ninguna IA** (regla en `AGENTS.md`).
- Trabajamos todos en `main`: `git pull --rebase` antes de empezar y de cada push.
- Le gusta que se paralelice con subagentes cuando lo pide ("fan out subagents").
- Pide confirmación antes de cada commit/push; suele decir que sí.
- Haz `git fetch` al empezar cada paso para ver si Uri ha subido algo y avísale.

## Estado (commit `ffdb9ff`)
- Backend completo: predicción de fatiga personal (AUC 0,96, también en uso real), explicaciones,
  "I si...?" + simulador, semáforo de 7 días (modo demo `?as_of=2026-05-20`), coste oculto, consentimiento,
  feedback "Ahir et vam dir…", encierto (`/accuracy`), desencadenantes percibidos vs modelo,
  desencadenantes como "el teu risc passa del X% al Y%", calibración (error 1,9 puntos),
  **pseudobrot (Uhthoff)** y **incertidumbre** (interval + confidence). 43 tests.
- `backend/data/` no está en git: la API lo regenera al arrancar (~30 s, necesita internet para Open-Meteo).
  Gráficos: `python -m scripts.learning_curve` y `python -m scripts.calibration`.
- En Windows: `py -m venv .venv`, `.venv\Scripts\activate`, `pip install -r requirements.txt`,
  `uvicorn app.main:app --reload --host 0.0.0.0 --port 8000`.

## Pendiente (por prioridad, propuesto a Joel)
1. **Alerta de tendencia** (`app/trend.py`): módulo y tests hechos, falta (a) terminar la evaluación
   `python -m scripts.eval_trend` para elegir parámetros (detección de brotes sintéticos, retraso,
   falsas alarmas/paciente-año) y (b) conectarla a la API (p. ej. `GET /patients/{id}/trend` y dentro de
   `clinician-summary`), documentar en `docs/API.md` y avisar a ia-oriol.
2. **Reset de demo**: script que deje P001 en un estado preparado (registro de ayer + predicción que la
   tarjeta "Ahir et vam dir…" acierte, día de calor en la semana) y que funcione **sin internet**.
3. **Slides y guion de la demo** (tarea 9, libre) con los gráficos de `docs/img/` y un gráfico nuevo de
   coste oculto agregado (`/research/cost-summary`).
4. **Resumen clínico en texto** para el modo Metge.
5. Añadir **Floodlight** (artículo patrocinado por Roche en Nature, 2019; citar mejor Midaglia et al.,
   JMIR 2019;21:e14863, verificar afiliación) a `docs/DADES.md` y respuesta "¿y Floodlight?" en `docs/PLA.md`.
6. Opcionales: umbral de calor personal / olas de calor; validación a escala en MareNostrum 5
   (cuenta `nct_404`, `--reservation=bitsxlamarato26-gpp`, sin internet en los nodos).

## Riesgo principal
Nadie ha confirmado todavía que la app Android compile (tarea 5). Uri tiene pendientes las tareas 13, 16 y 18.
