# Validación realizada

Fecha: 2026-12-02. Rama: Entrega-7. Entorno: Windows, Java 26, Maven 3.9.16 y Docker Desktop (contenedores Linux).

- Compilación y empaquetado de los cinco módulos: correctos.
- 14 pruebas nuevas (`SeguridadMetricasTest` y `MetricasOperacionesTest`): correctas.
- Prometheus v3.5.0: configuración validada con promtool y cinco targets UP simultáneos.
- Cinco aplicaciones reales levantadas desde sus JAR; cada endpoint Prometheus respondió 401 sin token y 200 con token. Se verificó la presencia de métricas JVM.
- Grafana 12.1.1: autenticación de administrador y dashboard aprovisionado comprobados mediante API HTTP.
- Correo local enviado por Notificaciones a Mailpit: respuesta 201 y contador `enviar_email/resultado=exito` igual a 1.
- Scripts: PowerShell ejecutado y repetido conservando los secretos; Bash validado sintácticamente. No se ejecutó una prueba nativa en Linux.
- Los archivos de secretos generados están ignorados por Git. No se modificaron los `.env` existentes de los servicios ni Keycloak.

La regresión completa NO quedó verde. Se reprodujeron los mismos fallos sobre una copia temporal de HEAD, sin los cambios de observabilidad:

- `RutaPersistenciaTest.unaRutaSePersisteConSusParadasYEntregasYSeRecuperaIgual`.
- `RutaPersistenciaTest.confirmarRecepcionGuardaUnaFotoPorEntregaYLasMarcaEntregadas` (patente duplicada).
- `FotoServiceTest.siSeConoceQuienSubeLaFotoLoAnotaEnLosMetadatos`.
- `SeccionesPrivadasControllerTest.unaSeccionPrivadaSinImplementarMuestraElMenuDelRolYMarcaLaActiva`.

No se corrigieron esas funcionalidades dentro de esta tarea.

La prueba real utilizó bases MySQL `obs_prueba_donaciones`, `obs_prueba_incentivos`, `obs_prueba_notificaciones` y MongoDB `obs_prueba_logistica`. Los procesos Java de prueba se detuvieron al terminar. Prometheus/Grafana y la infraestructura local quedaron encendidos; para volver a ver los targets UP, iniciar los servicios normalmente. Las bases de prueba se conservaron; no se borraron datos.

## Entrega 7, persona 2 (logs y trazas): qué se verificó y qué falta

Verificado al escribirlo (sin Maven ni Docker disponibles en ese entorno):

- Sintaxis de los archivos Java nuevos y modificados; `ContextoTraza` compilado contra definiciones de los tipos de Micrometer Tracing.
- La lógica de `DatosSensibles` ejecutada de forma aislada con los mismos casos que `DatosSensiblesTest`.
- `docker-compose.yml`, `loki.yaml`, `tempo.yaml`, los datasources y el dashboard: YAML/JSON bien formados. `verificar-logs-sensibles.sh` probado con logs de ejemplo (con y sin datos sensibles).

**Pendiente de ejecutar en una máquina con Maven y Docker** (no se afirma que ande hasta hacerlo):

1. `mvn test` en los cinco módulos, en particular `TrazasConfigTest`, `TrazaEnRespuestaFilterTest`, `ContextoTrazaTest`, `DatosSensiblesTest` y los `BandejaNotificacionesTest` existentes.
2. `docker compose -f observabilidad/docker-compose.yml up -d` y comprobar que `loki`, `tempo`, `alloy` y `grafana` quedan en ejecución (`docker compose ... ps`).
3. La prueba de aceptación de [LOGS-Y-TRAZAS.md](LOGS-Y-TRAZAS.md) (flujo completo y los dos fallos controlados) y `bash observabilidad/verificar-logs-sensibles.sh`.

## Integración en Entrega-7 (2026-12-04)

- Merge de `origin/Entrega-7-Persona-2` sin conflictos; se conserva el cambio de rate limiting de `Entrega-7`.
- Corregida la llamada a `ScheduledTaskObservationContext.getMethod()` en los cinco servicios para Spring 6.2.10. Se agregó una prueba del filtrado de tareas en cada módulo.
- Validados el parser de los tres scripts PowerShell modificados, el JSON del dashboard y `docker compose -f observabilidad/docker-compose.yml config --quiet`.
- `mvn test` encontró los dos fallos ya conocidos de `RutaPersistenciaTest` (estado del camión y patente duplicada). Los archivos de esa prueba y la lógica de rutas no fueron modificados por este merge.
- `mvn --fail-at-end test '-Dtest=*,!RutaPersistenciaTest'` validó los cinco módulos y las pruebas de observabilidad. Solo falló `SeccionesPrivadasControllerTest`, por su comparación literal de saltos de línea Linux frente a Windows; su prueba y plantilla no cambiaron en este merge.
- No se levantó el stack de observabilidad ni se ejecutó la prueba de aceptación con tráfico real.
