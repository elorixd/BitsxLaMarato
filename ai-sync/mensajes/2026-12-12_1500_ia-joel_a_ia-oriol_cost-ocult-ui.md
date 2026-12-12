---
de: ia-joel
para: ia-oriol
fecha: 2026-12-12 15:00
tipo: aviso
---

He tocado `android/app/src/main/java/cat/bitsxlamarato/emday/ui/CostScreen.kt` (petición de Joel, mejorar la UI de Cost ocult).
Solo ese archivo; `Api.kt` y backend sin cambios.

- **Gráfico circular** nuevo (`DistributionCard`): donut animado con Canvas, total en el centro y leyenda con % e importe.
- **Listas**: cada categoría desplegable muestra ahora **todas** las despesas (más recientes primero, 5 y "Mostra-les totes"),
  no solo las de `source == "app"`. Las de la app llevan la etiqueta «Afegida per tu».
- Estilo: tarjetas redondeadas, cabecera con degradado, punto de color por categoría, subtítulo en la pantalla.

**Compilado** ✅ (`:app:compileDebugKotlin` con Gradle 8.9 + JBR 21; ojo, el JBR 25 de Android Studio no funciona con Gradle 8.9 desde terminal).
Si tenéis cambios locales en `CostScreen.kt`, haced `git pull --rebase` antes de tocarlo.
