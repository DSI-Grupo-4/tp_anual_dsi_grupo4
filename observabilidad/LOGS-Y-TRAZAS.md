# Logs centralizados y trazas distribuidas — Entrega 7, persona 2

Permite investigar **una operación completa**: desde el pedido que hace el front hasta el mensaje que procesa Notificaciones, y ver los logs de todos los servicios que pertenecen a esa operación. Se apoya en lo que dejó la persona 1 (Prometheus, Grafana, `application`/`environment`).

## Qué se agregó

| Pieza | Para qué | Dónde |
| --- | --- | --- |
| **Loki** | Guarda los logs (7 días) | `loki/loki.yaml`, servicio `loki` del Compose |
| **Tempo** | Guarda las trazas (7 días); recibe OTLP en `localhost:4318` | `tempo/tempo.yaml`, servicio `tempo` |
| **Grafana Alloy** | Lee los logs JSON de los servicios y los manda a Loki | `alloy/config.alloy`, servicio `alloy` |
| Datasources de Grafana | Loki y Tempo, enlazados entre sí | `grafana/provisioning/datasources/loki.yml` y `tempo.yml` |
| Dashboard «DonaTrack - Logs y trazas» | Logs por nivel, errores, logs de una operación y su traza | `grafana/dashboards/donatrack-logs-trazas.json` |
| Logs JSON por servicio | Fecha, servicio, nivel, mensaje, `traceId`, `spanId` | `application.properties` de cada módulo (`logging.*`) |
| Trazas por servicio | `micrometer-tracing-bridge-otel` + `opentelemetry-exporter-otlp` | `pom.xml` y `application.properties` de cada módulo |
| Propagación por RabbitMQ | El mensaje lleva `traceparent`; el consumidor continúa la traza | `spring.rabbitmq.*.observation-enabled`, `ContextoTraza`, `BandejaNotificaciones` |
| Encabezado `X-Trace-Id` | Cada respuesta HTTP informa su traza | `TrazaEnRespuestaFilter` (en los cinco servicios) |
| «Código de seguimiento» | La página de error del front muestra el `traceId` | `servicio-web/.../templates/error.html`, `TrazaActual` |
| Depuración de datos personales | Emails, teléfonos, textos y tokens fuera de los logs | `DatosSensibles` (Donaciones y Notificaciones), `verificar-logs-sensibles.sh` |

## Cómo circula la información

```
servicio-* (Java) ──log JSON──▶ observabilidad/.runtime/logs/<servicio>.log ──▶ Alloy ──▶ Loki ─┐
servicio-* (Java) ──trazas OTLP/HTTP (localhost:4318)──────────────────────────────▶ Tempo ─────┼─▶ Grafana
servicio-* (Java) ──/actuator/prometheus──▶ Prometheus (ya existente) ─────────────────────────────┘
```

- **Logs por archivo** y no por red: si Loki está caído, el servicio sigue escribiendo y Alloy retoma desde donde quedó (guarda su posición en el volumen `alloy-data`). Un servicio nunca se frena por el sistema de logs.
- **Trazas directo a Tempo** por OTLP/HTTP. Si Tempo está apagado el servicio sigue andando; solo se pierden las trazas de ese rato (el exportador reintenta y avisa de forma espaciada).
- Etiquetas de Loki: `application`, `environment` y `level`. El `traceId` **no** es etiqueta (tendría un valor distinto por operación y rompería el índice): queda dentro de la línea JSON y Grafana lo enlaza con Tempo.

## Levantar y abrir

Todo queda integrado en los scripts que ya existen. Desde la raíz del repositorio:

```bash
# Git Bash / Linux
bash run-servicios.sh up                 # levanta observabilidad completa y los servicios
bash run-servicio.sh observabilidad      # solo Prometheus + Loki + Tempo + Alloy + Grafana
bash run-servicio.sh logs                # solo Loki + Alloy
bash run-servicio.sh trazas              # solo Tempo
bash run-servicio.sh donaciones          # un servicio; escribe su log JSON y manda trazas
```

```powershell
# PowerShell
.\run-servicios.ps1
.\run-servicio.ps1 observabilidad        # o: logs | trazas | grafana | prometheus
.\run-servicio.ps1 donaciones
```

- Grafana: http://localhost:3000 (usuario `admin`; clave en `observabilidad/.runtime/grafana-password`). Dashboard: **DonaTrack → Logs y trazas** (`/d/donatrack-logs-trazas`).
- Los servicios tienen que **reiniciarse** después de este cambio: antes no escribían el log JSON ni mandaban trazas.
- Los scripts definen `DONATRACK_LOG_FILE`. Si se inicia un servicio desde el IDE (sin esa variable) no se escribe archivo JSON: la consola queda como siempre y esa instancia no aparece en Loki. Las trazas sí se envían.
- Para iniciar un servicio sin trazas: `TRACING_HABILITADO=false`.

## Formato de los logs

Una línea JSON por evento (formato `logstash` de Spring Boot 3.5), por ejemplo:

```json
{"@timestamp":"2026-12-03T15:20:31.482Z","@version":"1","message":"Notificación del evento 4f1c… publicada en RabbitMQ","logger_name":"ar.edu.utn.frba.dds.donaciones.config.BandejaNotificaciones","thread_name":"scheduling-1","level":"INFO","level_value":20000,"application":"servicio-donaciones","environment":"local","traceId":"4bf92f3577b34da6a3ce929d0e0e4736","spanId":"00f067aa0ba902b7"}
```

| Requisito | Campo |
| --- | --- |
| Fecha | `@timestamp` |
| Servicio | `application` (y etiqueta `application` en Loki) |
| Nivel | `level` (y etiqueta `level`) |
| Mensaje | `message` (más `stack_trace` si hay excepción) |
| Correlación | `traceId`, `spanId` |

Los archivos rotan a los 20 MB y se conservan 3 (`logging.logback.rollingpolicy.*`); están en `observabilidad/.runtime/logs/`, ignorado por Git. La consola de cada servicio sigue en texto plano.

## Qué se instrumentó y por qué hizo falta tocar código

Agregar las dependencias **no alcanza**: Spring solo traza los clientes creados desde su `RestClient.Builder` inyectado. En el repo había clientes que usaban `RestClient.builder()` estático y un `new RestTemplate()`: esos no generan spans ni mandan `traceparent`, y la llamada aparecería como una traza aparte.

| Punto | Estado | Cómo |
| --- | --- | --- |
| Solicitudes entrantes (los cinco servicios) | Automático | Observación MVC de Spring + puente OpenTelemetry |
| Web → Donaciones / Incentivos / Logística | Automático | `ClientesApiConfig` usa el `RestClient.Builder` inyectado (`clone()` conserva la observación) |
| Donaciones → Logística (`LogisticaClient`, vía `LogisticaBroker`) | **Corregido** | Usaba `RestClient.builder()`; ahora recibe el `ObservationRegistry` |
| Donaciones → Incentivos (`IncentivosClient`), incluidos los reintentos desde archivo | **Corregido** | Ídem, y el `traceparent` se guarda en el archivo pendiente |
| Donaciones → Keycloak (`TokenServicio`, `CuentasKeycloak`) | **Corregido** | Ídem |
| Incentivos → Donaciones (`IncentivosController`) y Keycloak (`TokenServicio`) | **Corregido** | Ídem |
| Incentivos → webhook de n8n (`Consultor`, `new RestTemplate()`) | **Corregido** | `WebhookN8nConfigurer` le asigna el `ObservationRegistry` |
| Productores RabbitMQ (Donaciones, Incentivos) | Configurado | `spring.rabbitmq.template.observation-enabled=true` |
| Consumidor RabbitMQ (Notificaciones) | Configurado | `spring.rabbitmq.listener.simple.observation-enabled=true` |
| **Bandeja de notificaciones** (Donaciones, Incentivos) | **Corregido** | Ver abajo |

### Por qué la bandeja necesitó un arreglo propio

Las notificaciones no se publican durante la solicitud: se guardan en un archivo (`BandejaNotificaciones.guardar`) y una tarea programada las publica en RabbitMQ unos segundos después, **en otro hilo y sin traza**. Sin tratamiento, el mensaje arrancaría una traza nueva y la operación de negocio quedaría cortada en dos. Ahora `guardar` captura el `traceparent` de la solicitud y lo guarda en el archivo pendiente; al publicar, la tarea abre un span `reenvio-notificacion-pendiente` hijo de esa traza y, dentro de él, `RabbitTemplate` mete el `traceparent` en el mensaje. El campo se quita del cuerpo antes de enviar, así que el contrato del mensaje no cambia, y los archivos pendientes anteriores (sin el campo) se siguen publicando como antes.

### Ruido que se evita

- No se exportan los spans de `/actuator`, `/swagger-ui`, `/v3/api-docs` (y, en el front, `/css`, `/js`, `/img`, `/fonts`): Prometheus consulta cada 15 s y llenaría Tempo. Configurable con `donatrack.trazas.omitir-rutas`.
- No se observan las tareas de sondeo (`publicarPendientes`, `procesarPendientes`, `consumirEventos`, `enviarPendientes`): corren cada pocos segundos aunque no haya trabajo. Configurable con `donatrack.trazas.tareas-silenciadas`. Las llamadas HTTP que hagan sí quedan registradas, como trazas propias.

## Datos personales y secretos

Regla: en los logs van **identificadores internos** (id de donación, de evento, de cuenta), nunca emails, teléfonos, textos de mensajes, contraseñas ni tokens.

- Notificaciones registraba el destinatario completo y, al simular WhatsApp/SMS, el texto del mensaje. Ahora imprime `a***@dominio.org` / `***34` y solo el largo del texto (`DatosSensibles.contacto`).
- El recuperador por defecto de Spring AMQP escribía el comienzo del cuerpo del mensaje cuando se agotaban los reintentos, y ese cuerpo empieza con el texto de la notificación. Se reemplazó por uno propio (`RabbitNotificacionesConfig.recuperadorDeMensajes`) que registra un `ERROR` sin el cuerpo y manda el mensaje a la cola de fallidos igual que antes.
- Los mensajes de error de terceros (Keycloak, SMTP, Twilio) pasan por `DatosSensibles.depurar`, que oculta emails, teléfonos, JWT y valores de `password`/`token`/`secret`.
- Los encabezados `Authorization` no se registran en ningún lado. El token de métricas y los secretos de Keycloak no aparecen en trazas porque no se agregan atributos personalizados a los spans.
- Residual conocido: el contenedor de Spring AMQP escribe una advertencia con el stack trace de la excepción en cada reintento. Ese texto viene de `NotificacionService` y no incluye el contacto salvo que el proveedor (SMTP/Twilio) lo repita en su mensaje.

**Comprobarlo** después de usar el sistema:

```bash
bash observabilidad/verificar-logs-sensibles.sh
```

Falla (código de salida 1) si encuentra emails completos, JWT, `Bearer`, contraseñas o secretos en `observabilidad/.runtime/logs/`. Es una ayuda, no una garantía: revisá a mano cualquier mensaje nuevo que incluya datos del usuario.

## Prueba de aceptación

Objetivo: ejecutar un flujo del front que llegue a Donaciones y genere una notificación; identificar sus llamadas, el procesamiento del mensaje y sus logs; provocar un fallo controlado y ubicarlo.

### 1. Flujo completo

1. Levantar todo (`bash run-servicios.sh up`), esperar a que Grafana abra y que en Prometheus haya cinco targets `UP`.
2. Entrar al front como administrador (http://localhost:8085) y crear un donante con email (**Administración → Donantes → Nuevo**). Eso genera la notificación `BIENVENIDA_DONANTE`. Otra opción: confirmar una asignación en **Administración → Donaciones**.
3. Anotar el `traceId`: en las herramientas de desarrollo del navegador, pestaña *Network*, abrir la respuesta del `POST` y copiar el encabezado `X-Trace-Id`. Por consola:
   ```bash
   curl -s -D - -o /dev/null http://localhost:8080/api/donantes | grep -i x-trace-id
   ```
4. En Grafana abrir **DonaTrack → Logs y trazas**, pegar el valor en la variable **traceId**. Esperar unos 10 segundos si la notificación recién se envió (la bandeja publica cada 5 s).
5. Debe verse, en el panel de la traza, el recorrido completo:
   - `servicio-web`: la solicitud entrante y, debajo, la llamada HTTP a Donaciones.
   - `servicio-donaciones`: la solicitud entrante que crea el donante.
   - `servicio-donaciones`: el span `reenvio-notificacion-pendiente` y la publicación en RabbitMQ (exchange `donatrack.notificaciones`).
   - `servicio-notificaciones`: la recepción y el procesamiento del mensaje, con el envío por email.
6. En el panel **Logs de la operación** aparecen las líneas de los tres servicios con ese `traceId`. Cada línea del panel de errores tiene el enlace **Ver traza**; en Tempo, cada span tiene el botón de logs que vuelve a Loki.
7. El correo se ve en Mailpit: http://localhost:8025.

### 2. Fallo controlado: Notificaciones no puede enviar el email

1. Apagar el servidor de correo: `docker compose -f docker-compose.integration.yml stop mailpit`.
2. Repetir el paso 2 anterior (crear otro donante) y anotar su `traceId`.
3. En el dashboard, con ese `traceId`:
   - la traza muestra el span de `servicio-notificaciones` en **error**: ahí falló;
   - los logs muestran el `WARN` «Falló el envío de la notificación … intento 1/2/3» y, al final, el `ERROR` «Reintentos agotados … pasa a la cola de fallidos», todos con el mismo `traceId` que la solicitud original del front.
4. El mensaje queda en la cola `donatrack.notificaciones.fallidas` (RabbitMQ: http://localhost:15672). Para volver a la normalidad: `docker compose -f docker-compose.integration.yml start mailpit`.

### 3. Fallo controlado: un servicio caído

Detener Incentivos (`Ctrl+C` en su terminal o `bash stop-servicios.sh`) y abrir el panel del donante en el front. La página de error muestra el **Código de seguimiento**; pegarlo en la variable `traceId`: el span de la llamada de `servicio-web` a `servicio-incentivos` aparece en error y los logs del front (`WebExceptionHandler`) traen el mismo identificador.

## Variables de entorno

| Variable | Por defecto | Efecto |
| --- | --- | --- |
| `DONATRACK_LOG_FILE` | (la define cada script) | Archivo del log JSON; vacía = no se escribe |
| `TRACING_HABILITADO` | `true` | `false` apaga las trazas y el `traceId` en los logs (Render lo usa así: no hay Tempo) |
| `TRACING_MUESTREO` | `1.0` | Fracción de operaciones que se trazan (1.0 = todas) |
| `OTLP_TRACES_ENDPOINT` | `http://localhost:4318/v1/traces` | A dónde se exportan las trazas |
| `TRAZAS_OMITIR_RUTAS` | ver `application.properties` | Rutas cuyos spans no se exportan |
| `APP_ENV` | `local` | Etiqueta `environment` (logs, trazas y métricas) |

Los tests desactivan el tracing (`management.tracing.enabled=false` en el Surefire de la raíz): no hace falta Tempo para `mvn test`.

## Decisiones de diseño

- **Loki + Tempo + Alloy**: propuesta del enunciado y de la entrega anterior; se integran con el Grafana existente y comparten el modelo de etiquetas de Prometheus.
- **Micrometer Tracing con puente OpenTelemetry** y no el agente Java de OpenTelemetry: el agente instrumentaría hasta los `RestClient.builder()` sin tocar código, pero obliga a descargar un JAR y a cambiar los scripts, el `spring-boot:run` y los Docker de Render; la instrumentación de Spring es parte del proyecto y se versiona con él. A cambio hubo que corregir a mano los clientes que no usan el builder inyectado.
- **Muestreo 100 %**: es una aplicación académica con poco tráfico; en producción convendría bajarlo (`TRACING_MUESTREO`).
- **Logs a archivo + Alloy**: desacopla los servicios de Loki y no pierde líneas si Loki se reinicia.
- **Un solo formato de correlación**: `traceId`/`spanId` en MDC; no se agregan IDs de usuario ni de donación como etiquetas de Loki ni como atributos de spans.
- **Contexto en la bandeja**: se guarda `traceparent` en el archivo pendiente (W3C Trace Context) en lugar de cambiar el mensaje, para no tocar el contrato con Notificaciones.
- **Puertos solo en loopback** (`127.0.0.1`), igual que Prometheus y Grafana. Loki y Tempo corren como root dentro de su contenedor solo para escribir en sus volúmenes.

## Límites conocidos y coordinación

- **Cuentas de Keycloak pendientes** (`CuentasKeycloak`): la bandeja son archivos vacíos que se reintentan desde una tarea programada; esos reintentos aparecen como trazas propias, sin la solicitud original. Los perfiles y la actividad que Donaciones manda a Incentivos **sí** conservan la traza (`reenvio-perfil-pendiente`, `reenvio-actividad-pendiente`), con el mismo mecanismo que la bandeja de notificaciones.
- **JDBC, MongoDB, SMTP y Twilio** no tienen spans propios: se ven dentro del tiempo del span que los contiene.
- **Persona 3 (supervisión)**: los logs se escriben en modo append y rotan, así que un reinicio del proceso no pierde ni pisa el historial. Si el supervisor reinicia por una caída, la primera línea del log nuevo es el arranque de Spring.
- **Persona 4 (rate limiting)**: las respuestas 429 también incluyen `X-Trace-Id` si el filtro de límites corre después del de trazas, y quedan en Tempo como solicitudes normales con estado 429.
- **Persona 5 (GraphQL)**: Spring GraphQL se observa solo; con este cambio sus consultas deberían aparecer en la traza sin trabajo extra. Falta confirmarlo cuando exista `/graphql`.

## Solución de problemas

- **No aparecen logs en Loki**: `ls observabilidad/.runtime/logs/` debe tener un `.log` por servicio iniciado con los scripts; después `docker compose -f observabilidad/docker-compose.yml logs alloy`. En Docker Desktop de Windows el seguimiento del archivo puede tardar unos segundos.
- **No aparecen trazas**: `curl -i http://localhost:3200/ready` (Tempo) y verificar que el servicio no tenga `TRACING_HABILITADO=false`.
- **El enlace «Ver traza» no aparece**: la línea tiene que ser el JSON del servicio (`"traceId":"…"`); las líneas de la consola de texto no se usan.
- **Un servicio iniciado desde el IDE no figura en Loki**: definir `DONATRACK_LOG_FILE` a mano o iniciarlo con `run-servicio`.
- **Empezar de cero**: `docker compose -f observabilidad/docker-compose.yml down` conserva los volúmenes; `down -v` borra también el historial de métricas, logs y trazas (y la configuración de Grafana).

## Integración de los lanzadores y Traces Drilldown

`donatrack.ps1` y `donatrack.sh` también definen `DONATRACK_LOG_FILE` al arrancar
cada servicio: `observabilidad/.runtime/logs/servicio-<nombre>.log`. Alloy lee esos
archivos desde el primer arranque, sin esperar a que el supervisor reinicie el proceso.
La consola de arranque sigue disponible en `logs/`. Un proceso que ya estaba vivo
necesita reiniciarse para recibir la variable corregida.

Tempo 2.7.2 habilita el procesador `local-blocks` del metrics-generator para
las consultas TraceQL como `{} | rate()` que usa Traces Drilldown. El WAL y los
bloques se guardan bajo `/var/tempo/generator/`, en el volumen existente de Tempo;
`flush_to_storage` permite consultar también bloques históricos generados desde
esta configuración. No hace falta habilitar remote-write en Prometheus para esto.
Se mantiene el envío OTLP y la consulta de trazas individuales.

Después de cambiar la configuración, ejecutar desde la raíz:

```sh
docker compose -f observabilidad/docker-compose.yml restart tempo
```

Probar en Grafana, Explore, fuente Tempo: `{resource.service.name="servicio-web"} | rate()`.
Generar primero pedidos al servicio y seleccionar un intervalo reciente que los incluya.
Las trazas anteriores a la habilitación no se convierten retroactivamente en bloques
para métricas. El detalle de configuración corresponde a Tempo 2.7, no a Tempo 3.x.
