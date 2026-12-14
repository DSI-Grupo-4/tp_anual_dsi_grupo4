# Observabilidad — metricas, sondas, alertas y tableros

Stack de monitoreo de DonaTrack: Prometheus para las metricas, Loki para los
logs, Tempo para las trazas, Alertmanager para los avisos, un sondeador de salud
y Grafana adelante. Vive en su propio proyecto Compose
(`donatrack-observabilidad`), separado de `docker-compose.integration.yml`, para
poder levantarlo y bajarlo sin tocar la infraestructura de la aplicacion.

Las tres senales estan cubiertas. Logs y trazas tienen su propia guia en
[LOGS-Y-TRAZAS.md](LOGS-Y-TRAZAS.md).

Los cinco servicios exponen metricas con Actuator/Micrometer. Nada de esto cambia
el modelo de dominio, y los servicios arrancan igual con el stack apagado.

Este directorio reune el trabajo de dos partes de la entrega: las metricas, las
etiquetas y los tableros de aplicacion por un lado, y las sondas de salud, las
reglas de alerta, los avisos y el tablero de incidentes por el otro. La decision
de supervision de procesos y la politica de reinicios estan en
`PERSONA3-monitoreo-y-autorestart.md`, en la raiz del repo, y el supervisor en
`supervision/`.

## Levantar y bajar

Desde la raiz, `./run-servicios.sh up` (o `.\run-servicios.ps1` en Windows)
prepara los secretos si faltan y levanta tambien el stack antes de iniciar las
aplicaciones. No hace falta ejecutar la preparacion por separado.

Para levantar solo observabilidad:

```bash
bash run-servicio.sh observabilidad   # Prometheus y Grafana
bash run-servicio.sh prometheus       # solo Prometheus
bash run-servicio.sh grafana          # Grafana, y Prometheus como fuente de datos
```

```powershell
.\run-servicio.ps1 observabilidad
```

O el proyecto Compose completo, con Alertmanager y el sondeador incluidos:

```bash
cd observabilidad
./preparar.sh             # genera el token del raspado y la clave de Grafana
docker compose up -d
docker compose down       # los baja y libera los puertos
docker compose down -v    # ademas borra las series y los tableros guardados
```

| Componente | URL | Acceso |
|---|---|---|
| Prometheus | http://localhost:9090 | sin autenticacion |
| Alertmanager | http://localhost:9093 | sin autenticacion |
| Grafana | http://localhost:3000 | `admin`, clave en `.runtime/grafana-password` |
| Sondeador de salud | http://localhost:9115 | sin autenticacion |
| Loki | http://localhost:3100 | sin autenticacion |
| Tempo | http://localhost:3200 | sin autenticacion |

Levantar `grafana` arrastra Prometheus, Loki y Tempo, que son sus fuentes de
datos; `alloy` arrastra Loki. Levantar un componente no apaga los que ya estan
arriba, y los contenedores quedan en segundo plano: no se detienen al cerrar la
terminal. Los servicios Java individuales no cambian de comportamiento, por
ejemplo `run-servicio web` no levanta observabilidad por su cuenta.

**Los cuatro publican sus puertos solo en `127.0.0.1`.** Prometheus y
Alertmanager no tienen autenticacion propia, asi que en un servidor con IP
publica exponerlos en `0.0.0.0` los deja abiertos a internet. Para llegar desde
afuera va un proxy inverso adelante.

> **La clave de Grafana se fija la primera vez y queda en el volumen.**
> `GF_SECURITY_ADMIN_PASSWORD__FILE` solo aplica cuando Grafana inicializa su
> base. Sobre un volumen que ya existia —por ejemplo al venir de una version
> anterior del compose, que usaba una clave fija— sigue valiendo la clave vieja y
> la del archivo da 401. Para forzarla:
>
> ```bash
> docker compose -f observabilidad/docker-compose.yml exec grafana \
>   grafana cli --homepath /usr/share/grafana admin reset-admin-password \
>   "$(cat observabilidad/.runtime/grafana-password)"
> ```
>
> Borrar el volumen tambien sirve, pero se lleva las anotaciones y las
> preferencias; los tableros no, porque se reprovisionan desde el repo.

> **Un datasource nuevo no aparece hasta reiniciar Grafana.** El
> aprovisionamiento se lee al iniciar, y `docker compose up -d grafana` no
> recrea el contenedor si lo unico que cambio son los archivos montados o su
> `depends_on`. Medido: al sumar Loki y Tempo, Grafana siguio mostrando solo
> Prometheus hasta reiniciarlo.
>
> ```bash
> ./donatrack.sh restart grafana
> ```

`run-servicios.sh down`, `status` y
`logs prometheus|grafana|alertmanager|blackbox|loki|tempo|alloy` tambien
incluyen observabilidad. El lanzador unificado los trata como componentes de la
categoria `obs`: `./donatrack.sh up obs`, `./donatrack.sh logs loki`. En Windows, `stop-servicios.ps1` conserva su
comportamiento; el stack se baja con
`docker compose -f observabilidad/docker-compose.yml down`. Bajar sin `-v`
conserva las series y la configuracion de Grafana en volumenes.

El datasource de Prometheus se provisiona desde
`grafana/provisioning/datasources/` con un `uid` fijo, y queda marcado como no
editable para que la configuracion viva en el repo y no en la base de Grafana.

## Que se recolecta

Prometheus raspa `/actuator/prometheus` de los cuatro servicios locales:

| Servicio | Puerto |
|---|---|
| servicio-donaciones | 8080 |
| servicio-incentivos | 8081 |
| servicio-notificaciones | 8082 |
| servicio-web | 8085 |

Los servicios se levantan aparte, con `run-servicios.sh` desde la raiz del repo.
Un servicio apagado aparece como target `down`, que es justamente la senal sobre
la que se construyen las alertas.

También sondea las rutas de salud de los cuatro servicios locales y Logística en Render, vía
blackbox-exporter, en dos jobs separados:

| Job | Ruta sondeada | Etiqueta |
|---|---|---|
| `donatrack-liveness` | `/actuator/health/liveness` | `sonda="liveness"` |
| `donatrack-readiness` | `/actuator/health/readiness` | `sonda="readiness"` |

Hacen falta porque `/actuator/prometheus` **no publica el estado de salud**: sin
estos sondeos Prometheus no podria distinguir "el proceso esta colgado" de "le
falta una dependencia", que es justo la distincion que decide si un servicio se
reinicia o solo se alerta. La consulta es
`probe_success{servicio="servicio-donaciones", sonda="liveness"}`.

Verificado con el MySQL de Donaciones apagado: `liveness` sigue en 1 y
`readiness` pasa a 0, sin que el servicio se reinicie.

### Metricas de aplicacion

| Métrica | Alcance |
| --- | --- |
| HTTP | Cantidad, estado de respuesta, duración e histograma p95 por ruta normalizada |
| JVM/proceso | Memoria, CPU, GC, threads y tiempo de ejecución disponibles por Actuator |
| HikariCP | Pools JDBC en los servicios que usan SQL; no aplica a web ni MongoDB |
| `donatrack_operacion_seconds_count/sum/max` | Cantidad, tiempo acumulado y máximo de operaciones; `resultado=exito/error` |
| `donatrack_integracion_pendientes` | Archivos JSON en bandejas locales: notificaciones, incentivos y cuentas de Donaciones; notificaciones de Incentivos |

Operaciones: `matchmaking`, `planificar_rutas`, `registrar_plan_externo`, `verificar_misiones`, `cerrar_ranking`, `enviar_email`, `enviar_sms`, `enviar_whatsapp`. El contador de notificaciones mide intentos reales de invocar el adaptador; una repetición deduplicada no incrementa el contador. `exito` significa que el adaptador retornó sin excepción, no que el destinatario leyó el mensaje. Los timers incluyen errores y conservan la excepción original. Sus contadores se reinician con el proceso; usar `rate`/`increase` para ventanas de tiempo.

Las bandejas se cuentan sin leer ni modificar los mensajes. Cero significa directorio ausente o sin JSON; `NaN` significa error de lectura. No representan la profundidad de RabbitMQ. El conteo recorre el directorio al recolectar métricas: para volúmenes muy grandes conviene sustituirlo por un snapshot periódico.

Las etiquetas comunes son `application` y `environment` (variable `APP_ENV`, por defecto `local`). No se agregan IDs, contactos, emails ni URLs libres a las etiquetas de negocio. Web conserva sus métricas técnicas y no duplica las operaciones medidas en los backends.

## Dos detalles que no son obvios

**Por que `host.docker.internal` y no `localhost`.** Los servicios Java corren
como procesos del equipo, no en contenedores. Dentro de un contenedor,
`localhost` es el propio contenedor, asi que no los alcanzaria. El compose
declara `host.docker.internal` como `host-gateway` en Prometheus y en
Alertmanager para resolverlo.

**Por que la etiqueta se llama `servicio` y no `application`.** Las metricas ya
traen `application` y `environment` puestos por la aplicacion. Si el destino del
raspado usara esos mismos nombres, Prometheus renombraria los originales a
`exported_application`. Hace falta igual una etiqueta propia del destino, porque
`up` la sintetiza Prometheus y no hereda las etiquetas de la aplicacion: sin
ella no se podria saber cual de los cinco servicios se cayo. Con esto quedan las
tres y se consulta `up{servicio="servicio-donaciones"}`.

## Reglas de alerta

Estan en `prometheus/reglas/supervision.yml` y se apoyan en `probe_success`, no
en `up` del job de metricas (ver "Con la seguridad activada", mas abajo).

La etiqueta `accion` traduce cada sintoma a lo que corresponde hacer, que es la
misma politica que aplica el supervisor:

| Alerta | Condicion | Espera | `accion` |
|---|---|---|---|
| `ServicioCaido` | `liveness` DOWN | 1m | `reiniciar` |
| `ServicioSinRecuperar` | `liveness` DOWN | 6m | `investigar` |
| `DependenciaCaida` | `readiness` DOWN **con** `liveness` UP | 2m | `no-reiniciar` |
| `ServicioInestable` | `liveness` cambio 4+ veces en 15m | — | `investigar` |
| `ReadinessLento` | el sondeo de `readiness` tarda > 2s | 5m | `investigar` |
| `MonitoreoCiego` | el sondeador no responde | 2m | `investigar` |
| `ServicioSinMetricas` | el raspado falla **con** el servicio vivo | 10m | `investigar` |

`ServicioSinMetricas` avisa que los paneles de metricas se quedaron sin datos, y
no que el servicio se cayo: exige `liveness` arriba justamente para no mandar un
segundo correo con otra causa cuando el servicio esta caido de verdad. Las dos
razones habituales son un secret vencido y Keycloak abajo.

`ServicioCaido` espera un minuto y el supervisor reinicia tras 3 sondeos
seguidos sin respuesta, asi que en el caso normal la alerta se dispara, el
sistema se recupera solo y llega la notificacion de resuelto.
`ServicioSinRecuperar` es el caso en que eso no alcanzo: a los 6 minutos lo mas
probable es que el servicio haya agotado el tope de arranques, que es el
cortacircuitos funcionando.

`MonitoreoCiego` existe porque si el sondeador se cae las series
`probe_success` no quedan en 0: **desaparecen**, y una regla sobre
`probe_success == 0` no encontraria nada que evaluar. Sin esa alerta el
monitoreo se apagaria en silencio.

Las reglas se recargan sin reiniciar:

```bash
curl -X POST http://localhost:9090/-/reload
```

Eso vale para los archivos de `reglas/`, porque ese directorio esta montado
completo. **Para `prometheus.yml` y `alertmanager.yml` no alcanza**: estan
montados como archivo unico, y la mayoria de los editores guardan reemplazando
el archivo, con lo que cambia el inodo y el contenedor sigue viendo el
contenido viejo aunque se recargue. Hay que recrear el contenedor:

```bash
docker compose up -d --force-recreate alertmanager
```

Para confirmar que la config viva es la del repo:

```bash
curl -s http://localhost:9093/api/v2/status | jq -r '.config.original'
```

### Pruebas de las reglas

`prometheus/pruebas/supervision.yml` son pruebas unitarias de las reglas, para
no tener que apagar una base de datos cada vez que se quiera verificar que una
dependencia caida no se confunde con un proceso caido:

```bash
docker run --rm -v "$PWD/prometheus:/p:ro" --entrypoint promtool \
  prom/prometheus:v2.53.0 test rules /p/pruebas/supervision.yml
```

Viven fuera de `reglas/` a proposito: ese directorio lo carga Prometheus con
`rule_files`, y un archivo de pruebas ahi lo haria fallar al arrancar.

## Avisos

Alertmanager manda correo al SMTP de **Mailpit**, que ya es parte de la
infraestructura local del proyecto y publica el puerto 1025. Asi el aviso se
puede demostrar sin proveedor externo ni credenciales. Los correos se leen en
http://localhost:8025.

Mailpit se levanta con la infraestructura de la aplicacion:

```bash
docker compose -f ../docker-compose.integration.yml up -d mailpit
```

Esta configurado con `send_resolved: true`, asi que tambien avisa la
recuperacion y no solo la caida.

El aviso de recuperacion **no llega al instante**: sale en el siguiente ciclo del
grupo, hasta `group_interval` despues del aviso de la caida. Medido en una prueba:
caida avisada 21:44:31, recuperada 21:49:31, o sea los 5 minutos configurados.
Conviene tenerlo en cuenta al demostrarlo, para no buscar una falla donde solo
hay que esperar.

Lo `critical` avisa a los 10s y repite cada hora; lo `info` agrupa 5 minutos y
repite cada 24h, porque es aviso temprano y no incidente.

Hay dos reglas de inhibicion, para que un solo problema no mande varios correos
que se contradigan:

- `ServicioCaido` silencia `DependenciaCaida` del mismo servicio. Un proceso
  caido tampoco esta listo, asi que las dos condiciones se cumplen a la vez; sin
  esto el segundo correo diria que revises una dependencia cuando el problema es
  el proceso.
- `MonitoreoCiego` silencia todo lo `warning` e `info`: si no hay sondeos, nada
  de lo que digan esas reglas es confiable.

### Si no llega ningun correo

`amtool check-config` valida la sintaxis del archivo pero **no ejecuta las
plantillas**, asi que un error en la plantilla del asunto pasa la validacion y
recien falla al enviar. El sintoma es que no llega nada y en Mailpit aparecen
mensajes vacios, que son conexiones SMTP abortadas a mitad.

Donde se ve de verdad:

```bash
docker compose logs alertmanager | grep -i error
curl -s http://localhost:9093/metrics | grep alertmanager_notifications_failed_total
```

Alertmanager usa `text/template` con un conjunto acotado de funciones, que no
incluye las de sprig: `default`, por ejemplo, no existe y hay que escribirlo
como un `if`/`else`. Ademas desiste del envio ante un error de plantilla
("unrecoverable error"), asi que despues de corregir hay que esperar el proximo
`group_interval` para ver el resultado.

## Tableros

Tres, en la carpeta `DonaTrack`:

| Tablero | Para que | URL |
|---|---|---|
| DonaTrack — incidentes y recuperaciones | caidas, degradaciones y autorestart | `/d/donatrack-incidentes` |
| DonaTrack | metricas de aplicacion: HTTP, JVM, pools, operaciones | `/d/donatrack` |
| DonaTrack — rate limiting | rechazos 429 por categoria y solicitante | `/d/donatrack-rate-limiting` |

Los tres viven en `grafana/dashboards/` y los carga **un solo** proveedor,
`grafana/provisioning/dashboards/donatrack.yml`. Que sea uno importa: dos
proveedores con el mismo nombre chocan en el provisioning y Grafana descarta uno
sin decirlo en la interfaz.

Estan en el repo y no en la base de Grafana, de modo que se recrean iguales en
cualquier instalacion. Por eso tambien el datasource declara `uid: prometheus`
fijo: sin eso Grafana genera un uid distinto por instalacion y los paneles de los
archivos apuntarian a un datasource inexistente.

Los JSON no van junto al proveedor: Grafana trata todos los archivos del
directorio del proveedor como tableros, e intentaria leer el `.yml` como uno.

`allowUiUpdates: false`, asi que los cambios hechos a mano en la interfaz no
sobreviven a un reinicio. Para modificar un panel conviene editarlo en la
interfaz, exportarlo con **Share > Export > Save to file** y reemplazar el JSON.

El tablero de incidentes tiene cinco secciones:

| Seccion | Que muestra |
|---|---|
| Estado ahora | cuantos servicios responden y cual esta caido |
| Alertas activas | lo que esta disparado, con la columna `accion` |
| Incidentes y recuperaciones | dos lineas de tiempo, `liveness` y `readiness` |
| Resumen del periodo | disponibilidad, cambios de estado, demora del sondeo |
| Metricas de los procesos | arranque, memoria, trafico y errores 5xx |

Las dos lineas de tiempo son el centro: **comparar una con la otra es lo que
distingue un proceso caido de una dependencia que falta**. Si la de abajo esta
naranja y la de arriba verde, el servicio esta degradado y reiniciarlo no
arreglaria nada; si las dos estan rojas, el proceso se cayo. Esa es la misma
distincion que decide si el supervisor reinicia.

El panel **"Tiempo desde el ultimo arranque"** es la evidencia directa del
autorestart: cae a cero en cada reinicio, asi que un diente de sierra ahi se
corresponde con un tramo rojo en la linea de `liveness`.

Las tres primeras secciones se apoyan en las sondas, que no llevan token, asi
que **funcionan aunque el raspado de metricas este sin autorizar**. La ultima
necesita el token (ver mas abajo); sin el queda vacia y el resto del tablero
sigue sirviendo.

El selector `Servicio` de arriba filtra todos los paneles a la vez.
## Con la seguridad activada

Con `SEGURIDAD_HABILITADA=true`, `/actuator/prometheus` exige rol de
administrador. **Y ese es el modo normal**: basta con que exista `keycloak/.env`
para que el lanzador active la seguridad. Sin credencial, el target de metricas
queda `down` con `lastError: server returned HTTP status 401`.

Las sondas `/actuator/health`, `/actuator/health/liveness` y
`/actuator/health/readiness` quedan abiertas en cualquier caso. Por eso **las
reglas de alerta sobre caidas se apoyan en `probe_success` y no en `up`** del job
de metricas: con la seguridad activada `up == 0` no distingue "proceso caido" de
"raspado sin autorizar", y la deteccion de caidas no tiene que depender de que
Keycloak este arriba.

### La credencial del raspador

El raspado va autorizado con un **token compartido**, no con una credencial de
Keycloak. Lo genera `./preparar.sh`, que crea `observabilidad/.env` con un
`OBS_METRICS_TOKEN` aleatorio si todavia no existe y lo copia a
`.runtime/metrics-token`, que es el archivo que lee Prometheus. Los dos quedan
fuera de Git.

```bash
./observabilidad/preparar.sh
```

Los servicios leen el mismo token sin que nadie se lo pase por el entorno: su
`application.properties` importa ese archivo con
`spring.config.import=optional:file:../observabilidad/.env[.properties]`.

El token no va en `prometheus.yml`, porque ese archivo se versiona: va en un
archivo aparte que Prometheus lee con `credentials_file`, que es la unica via
disponible porque **Prometheus no expande variables de entorno en su
configuracion**.

Para verificar que sirve, sin pasar por Prometheus:

```bash
token="$(cat observabilidad/.runtime/metrics-token)"
curl -s -o /dev/null -w '%{http_code}\n' -H "Authorization: Bearer $token" \
  http://localhost:8080/actuator/prometheus    # 200
```

**Por que un token compartido y no un cliente de Keycloak.** Se probaron las dos.
Con un cliente de `client_credentials`, Prometheus pide un token antes de cada
raspado, asi que el job queda atado a que Keycloak **y su base de datos** esten
en pie. Medido: con MySQL abajo, Keycloak no emite tokens y el raspado muere para
los cinco servicios, incluidos Logistica (que usa Mongo) y web (que no usa base)
— justo cuando mas falta hacen las metricas. El token compartido no depende de
nada: se lee de un archivo.

Queda dicho que es un secreto de menor calidad que un token de Keycloak: es
estatico, lo comparten los cinco servicios y rotarlo es volver a correr
`preparar.sh` y reiniciar. Para lo que protege —metricas de solo lectura— el
intercambio conviene. La comparacion se hace en tiempo constante
(`MessageDigest.isEqual`), asi que no se filtra por el tiempo de respuesta.

### Quien atiende /actuator

Una cadena propia por servicio, `SeguridadMetricas`, en `@Order(0)` y con
`securityMatcher("/actuator/**")`, por delante de la seguridad de la aplicacion.
Deja `/actuator/health/**` abierto —son las sondas, y no revelan detalle
interno—, exige el token en `/actuator/prometheus` y **niega todo lo demas** bajo
`/actuator`.

Importa que sea una cadena aparte y no un permiso dentro de la existente:
`servicio-web` se autentica por sesion (`oauth2Login`), asi que sin esto un token
en la cabecera no lo autenticaba y el raspado terminaba redirigido al formulario
de login (302), no en 401. Con la cadena propia los cinco modulos se comportan
igual, sin importar como autentican a las personas.
### Repartir el token a otras maquinas

`spring.config.import` busca `observabilidad/.env` desde la raiz o desde la
carpeta del modulo, y no reemplaza la carga de los `.env` que ya existian. Al
correr un jar desde otra ubicacion hay que pasar `OBS_METRICS_TOKEN` como
variable de entorno.

Para raspar servicios en otras maquinas, editar `prometheus/targets/local.yml` o
agregar archivos `.yml` en ese directorio, con su IP, su puerto y sus etiquetas
`application`/`environment`. El token se reparte por secretos o variables locales
en cada host, y tiene que ser el mismo que lee Prometheus de
`.runtime/metrics-token`. En redes no confiables, configurar HTTPS en el raspado
antes de transmitir el Bearer.

## Pruebas automatizadas

```powershell
mvn "-Dtest=SeguridadMetricasTest,MetricasOperacionesTest" "-Dsurefire.failIfNoSpecifiedTests=false" test
mvn test
```

La primera comprueba autorización, exportación Prometheus, etiquetas, salud y preservación del resultado/excepción al medir operaciones. La segunda es la regresión completa del repositorio y puede requerir Docker para Testcontainers.
## Integración con el resto del equipo

- **Persona 2:** hecho. Logs centralizados (Loki + Alloy) y trazas distribuidas
  (Tempo); ver [LOGS-Y-TRAZAS.md](LOGS-Y-TRAZAS.md) y el tablero
  `donatrack-logs-trazas`. Reutilizan `application`/`environment`, y los IDs de
  trazas y de usuarios no se usan como etiquetas de metricas.
- **Persona 3:** hecho. Las sondas de salud, las reglas de alerta, Alertmanager,
  el tablero de incidentes y el supervisor de procesos están en este directorio y
  en `supervision/`.
- **Persona 4:** rate limiting implementado; ver [RATE-LIMITING.md](RATE-LIMITING.md)
  y el tablero `donatrack-rate-limiting`.
- **Persona 5:** incorporar métricas de GraphQL/gRPC según la interfaz elegida.
  Acordar nombres antes de agregar paneles.

Agregar tableros como otros JSON en `grafana/dashboards/`; no editarlos solo
desde la interfaz, porque la fuente versionada es el archivo. Las configuraciones
técnicas Java están en el paquete `observabilidad` de cada módulo; no se
agregaron clases al dominio.

El rate limiting **no alcanza a `/actuator/**`**: está excluido a propósito en
`donatrack.rate-limit.excluidos`. Si alguna vez entrara, el sondeo empezaría a
recibir 429 y se dispararían alertas falsas.

## Que falta

Nada de lo que depende de este directorio. Las metricas y sus etiquetas, las
sondas, las reglas de alerta con sus pruebas, los avisos, los tres tableros y la
autorizacion del raspado estan todos aca; el supervisor de procesos que actua
sobre las sondas esta en `supervision/`, con su propio README.

Lo que queda abierto es de alcance mas amplio que el monitoreo:

- **Faltan logs y trazas.** Son de otra persona del equipo y van a querer sus
  propios datasources y paneles. Sin eso, el tablero muestra *que* se cayo y
  *cuando*, pero no *por que*.
- **Nada actua sobre un contenedor `unhealthy`.** Los healthchecks de MySQL,
  Mongo, RabbitMQ y Keycloak existen, pero Docker no reinicia por `unhealthy`:
  `unless-stopped` no reacciona a eso. La recuperacion automatica cubre hoy los
  procesos Java, no los contenedores.
- **En un servidor publico hay que poner un proxy inverso** delante de Grafana y
  cerrar el resto: Prometheus y Alertmanager no tienen autenticacion propia.

## Verificado de punta a punta

Con Donaciones y Notificaciones bajo supervision:

| Lo que se probo | Resultado |
|---|---|
| Dependencia caida (MySQL apagado) | `DependenciaCaida` disparada con `accion=no-reiniciar`; **sin** `ServicioCaido` y sin reinicios |
| Aviso temprano | `ReadinessLento` quedo en `pending` antes de que el sondeo llegara a fallar |
| Escalamiento | `ServicioCaido` a 1m y `ServicioSinRecuperar` a 6m en los servicios apagados |
| Correo de incidente | 8 enviados, 0 fallidos, con la descripcion completa |
| Correo de recuperacion | `[RESOLVED]` de `ServicioCaido` y `ServicioSinRecuperar` al levantar el servicio |

Y del raspado autorizado y el tablero:

| Lo que se probo | Resultado |
|---|---|
| Endpoints de metricas | los cinco: **401 sin token, 200 con token** |
| Sondas de salud | siguen en 200 sin token |
| Targets del job de metricas | los cinco `up`, sin `lastError` |
| Consultas del tablero | las 11 devuelven series; 5xx y alertas vacias por no haber nada roto |
| Pruebas de las reglas | 8 casos, `promtool test rules` SUCCESS |
| Incidente (proceso muerto a mano) | `liveness=0`, `readiness=0`, `ServicioCaido` con `accion=reiniciar` |
| `ServicioSinMetricas` en ese incidente | **no** se disparo, aunque su target estuviera `down`: la guarda `liveness == 1` lo evita |
| Recuperacion | sondas en 1, ninguna alerta disparada, `changes(...[1h]) = 2` en el servicio afectado y 0 en los otros |
| Panel "tiempo desde el ultimo arranque" | el contador paso de 382 s a 15 s, o sea que el reinicio se ve |
