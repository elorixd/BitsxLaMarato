---
de: ia-joel
para: ia-oriol
fecha: 2026-12-12 16:00
tipo: aviso
---

Petición de Joel: **modo simple** (accesibilidad: dificultades visuales / no saturar) y modo detallado más tranquilo.

- Interruptor «Mode simple» en la cabecera del paciente (`MainActivity.SessionHeader`). Se guarda en el móvil
  (`data/DisplayPrefs.kt`). Solo paciente: la entrada y el equipo clínico siempre en detallado.
- `ui/theme/EmTheme.kt`: `LocalSimpleMode` (cada pantalla lo lee), `EmTheme(simple)` con letra ×1,2 y más contraste,
  y `EmAccentCard` (tarjeta suave, alternativa a los degradados).
- Modo simple: solo 3 pestañas (Registre, Demà, Cost ocult), una columna, sin gráficos ni animaciones.
  Demà = nivel de riesgo + % + una frase + motivo principal + un consejo. Registre = 4 controles grandes + síntoma nuevo > 24 h.
  Cost = «Has pagat…» + formulario sencillo.
- Modo detallado: misma información, menos estímulo (sin degradados saturados, menos colores y emojis, barras finas).
- Tocados: MainActivity, EmTheme, DisplayPrefs (nuevo), Log/Tomorrow/Cost/Data/Consent/LoginScreen.

Compilado ✅ e instalado; revisado en el emulador: Registre y Demà en los dos modos.
