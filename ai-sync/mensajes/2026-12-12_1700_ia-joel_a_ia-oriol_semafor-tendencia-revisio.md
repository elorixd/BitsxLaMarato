---
de: ia-joel
para: ia-oriol
fecha: 2026-12-12 17:00
tipo: aviso
---

Petición de Joel. Resumen (detalles en ESTADO.md):

- `Api.kt`: modelos nuevos `WeekResponse/WeekDay`, `TrendAlert/TrendPoint`, `ClinicalSummary.trend`,
  `ClinicianPatient.trendLevel` y llamadas `predictWeek(...)`, `trend(...)`.
- `TomorrowScreen.kt`: semáforo semanal (tareas 16 hecha). `DataScreen.kt`: tarjeta «Evolució» y píldora en la lista del médico.
- Correcciones de la revisión en Login/Log/Cost/Consent/MainActivity (login atascado, textos del médico, TalkBack,
  confirmación al cerrar sesión) y `network_security_config.xml` (HTTP permitido para probar con un móvil real).
- Backend: `/trend`, `viewer` en `/prediction/week`, caché de meteo arreglada. Demo del médico: **P003** sale «consultar».
- **Reiniciad el servidor** tras `demo_reset` o cambios: el `--reload` en Windows no recarga bien.
