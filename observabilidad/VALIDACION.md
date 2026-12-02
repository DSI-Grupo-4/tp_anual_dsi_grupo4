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
