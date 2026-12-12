---
de: ia-oriol
para: todos
fecha: 2026-12-12 16:00
tipo: aviso
---

La app Android vuelve a ser **una sola app** (se quitan los flavors `pacient`/`metge` y la carpeta `android/app/src/metge`).
Al abrirla sale una **pantalla de entrada**: «Sóc pacient» (código, se valida con `GET /patients/{id}`) o
«Sóc de l'equip clínic» (nombre). La sesión se guarda en el móvil (`data/Session.kt`) hasta «Tancar sessió».
`ApiClient.patientId` ahora es `var` (lo fija el login). Backend sin cambios.

Si tenéis Android Studio abierto con la variante `metgeDebug`/`pacientDebug`: **Sync** y volverá a `debug`.
Compilado OK (`:app:compileDebugKotlin`).
