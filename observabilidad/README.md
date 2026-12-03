# Observabilidad — Prometheus, Alertmanager y Grafana

Stack de monitoreo de DonaTrack. Vive en su propio proyecto Compose
(`donatrack-observabilidad`), separado de `docker-compose.integration.yml`, para
poder levantarlo y bajarlo sin tocar la infraestructura de la aplicacion.

La decision de supervision de procesos y la politica de reinicios estan en
`PERSONA3-monitoreo-y-autorestart.md`, en la raiz del repo.

## Levantar y bajar

```bash
cd observabilidad
docker compose up -d      # levanta Prometheus, Alertmanager y Grafana
docker compose down       # los baja y libera los puertos
docker compose down -v    # ademas borra las series y los tableros guardados
```

| Componente | URL | Acceso |
|---|---|---|
| Prometheus | http://localhost:9090 | abierto |
| Alertmanager | http://localhost:9093 | abierto |
| Grafana | http://localhost:3000 | `admin` / `donatrack` |
| Sondeador de salud | http://localhost:9115 | abierto |

Las credenciales de Grafana se pisan con `GRAFANA_USER` y `GRAFANA_PASSWORD`.

El datasource de Prometheus se provisiona solo desde
`grafana/provisioning/datasources/`, y queda marcado como no editable para que la
configuracion viva en el repo y no en la base de Grafana.

## Que se recolecta

Prometheus raspa `/actuator/prometheus` de los cinco servicios:

| Servicio | Puerto |
|---|---|
| servicio-donaciones | 8080 |
| servicio-incentivos | 8081 |
| servicio-notificaciones | 8082 |
| servicio-logistica | 8083 |
| servicio-web | 8085 |

Los servicios se levantan aparte, con `run-servicios.sh` desde la raiz del repo.
Un servicio apagado aparece como target `down`, que es justamente la senal sobre
la que se construyen las alertas.

Y sondea las rutas de salud de esos mismos cinco servicios, via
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

`ServicioCaido` espera un minuto y el vigia reinicia a los 90 segundos, asi que
en el caso normal la alerta se dispara, el sistema se recupera solo y llega la
notificacion de resuelto. `ServicioSinRecuperar` es el caso en que eso no
alcanzo: a los 6 minutos lo mas probable es que la unidad haya agotado el tope
de reintentos y haya quedado en `failed`, que es el cortacircuitos funcionando.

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

Hay uno: **DonaTrack — incidentes y recuperaciones**, en la carpeta `DonaTrack`.

    http://localhost:3000/d/donatrack-incidentes

Vive en `grafana/tableros/incidentes.json` y lo carga el proveedor
`grafana/provisioning/dashboards/tableros.yml`. Esta en el repo y no en la base
de Grafana, de modo que se recrea igual en cualquier instalacion. Por eso tambien
el datasource declara `uid: prometheus` fijo: sin eso Grafana genera un uid
distinto por instalacion y los paneles del archivo apuntarian a un datasource
inexistente.

Los JSON van en `grafana/tableros/` y no junto al proveedor: Grafana trata todos
los archivos del directorio del proveedor como tableros, e intentaria leer el
`.yml` como uno.

`allowUiUpdates: false`, asi que los cambios hechos a mano en la interfaz no
sobreviven a un reinicio. Para modificar un panel conviene editarlo en la
interfaz, exportarlo con **Share > Export > Save to file** y reemplazar el JSON.

El tablero tiene cinco secciones:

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

Las tres primeras secciones se apoyan en las sondas y **funcionan con Keycloak
apagado**. La ultima necesita el raspado autorizado (ver mas abajo); sin
credencial queda vacia y el resto del tablero sigue sirviendo.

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

Prometheus se autentica con el cliente `prometheus` del realm, que pide un token
con `client_credentials` y lo renueva cuando vence. El cliente lo crea
`keycloak/config/configurar-realm.sh` junto con los demas, asi que no hay que
tocar la consola: queda declarado en el repo y se vuelve a aplicar en cada `up`.

Puesta en marcha, una sola vez:

```bash
# 1. Elegir el secret (minimo 16 caracteres: letras, numeros y . _ ~ -)
#    en keycloak/.env:
#      KEYCLOAK_PROMETHEUS_CLIENT_SECRET=...
# 2. Levantar los servicios, para que keycloak-config aplique el cliente:
./run-servicios.sh up
# 3. Copiar el secret al archivo que lee Prometheus:
./observabilidad/secreto-raspador.sh
```

El secret no va en `prometheus.yml`, porque ese archivo se versiona: va en
`observabilidad/secretos/client-secret`, que esta en `.gitignore`. Prometheus lo
lee con `client_secret_file`, que es la unica via disponible porque **Prometheus
no expande variables de entorno en su configuracion**.

Para verificar que la credencial sirve, sin pasar por Prometheus:

```bash
secreto="$(cat observabilidad/secretos/client-secret)"
token="$(curl -s -X POST http://localhost:8180/realms/donatrack/protocol/openid-connect/token \
  -d grant_type=client_credentials -d client_id=prometheus \
  --data-urlencode "client_secret=$secreto" | jq -r .access_token)"
curl -s -o /dev/null -w '%{http_code}\n' -H "Authorization: Bearer $token" \
  http://localhost:8080/actuator/prometheus    # 200
```

Tres cosas que conviene saber:

**El cliente tiene el rol ADMIN del realm**, que es el que ya exigen los
endpoints de metricas. Es mas permiso del que necesita para leer metricas, asi
que su secret se trata como el de cualquier otro cliente confidencial. La
alternativa, si alguna vez molesta, es un rol propio aceptado solo en
`/actuator/prometheus`.

**Este job necesita Keycloak arriba, incluso con la seguridad apagada en los
servicios**, porque el token se pide antes de cada raspado. Es solo este job: las
sondas de salud no llevan token, de modo que la deteccion de caidas, los
reinicios y los tableros de incidentes siguen funcionando con Keycloak apagado.
Lo que se pierde en ese caso son los paneles de metricas de la aplicacion.

**El archivo del secret queda legible por todos en el equipo** (`644`). El
contenedor de Prometheus corre como `nobody`, con un usuario distinto al del
equipo, y con permisos `600` el raspado falla con `permission denied`. La barrera
real del archivo es `.gitignore`; en un equipo compartido con otras personas
conviene en cambio dejarlo con dueño `root` y correr el contenedor con `user:`.

### servicio-web es distinto

Los otros cuatro modulos ya validaban tokens, asi que les alcanzo con dejar las
sondas abiertas. `servicio-web` se autentica **por sesion** (`oauth2Login`): no
tenia resource server, y un token en la cabecera no lo autenticaba, con lo que el
raspado terminaba redirigido al formulario de login (302) en vez de 401.

Por eso tiene una cadena de filtros aparte, `filtroMetricas` en
`SeguridadConfig`, que corre antes que la del navegador y solo cubre
`/actuator/prometheus`. No habilita tokens Bearer en ninguna otra ruta.

## Que falta

Nada de lo que depende de este directorio. Las reglas de alerta estan en
`prometheus/reglas/` con sus pruebas en `prometheus/pruebas/`, el tablero en
`grafana/tableros/`, la credencial del raspador resuelta con el cliente
`prometheus` del realm, y el supervisor de procesos con el vigia que actua sobre
las sondas en `supervision/`, que tiene su propio README.

Lo que queda abierto es de alcance mas amplio que el monitoreo:

- **Un solo tablero.** Alcanza para incidentes y recuperaciones, que es lo que
  este directorio tiene que mostrar. Logs y trazas son de otra persona del
  equipo y van a querer sus propios paneles.
- **Las etiquetas `application` y `environment`** las pone cada servicio y
  todavia no se acordaron con quien centraliza los logs; si se renombran, hay
  que rehacer las consultas del tablero.
- **El rate limiting no debe alcanzar `/actuator/**`.** Si limita esas rutas, el
  sondeo empieza a recibir 429 y se van a disparar alertas falsas.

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
| Rol del token | `azp=prometheus`, `realm_access.roles` incluye `ADMIN` |
| Consultas del tablero | las 11 devuelven series; 5xx y alertas vacias por no haber nada roto |
| Pruebas de las reglas | 8 casos, `promtool test rules` SUCCESS |
| Incidente (proceso muerto a mano) | `liveness=0`, `readiness=0`, `ServicioCaido` con `accion=reiniciar` |
| `ServicioSinMetricas` en ese incidente | **no** se disparo, aunque su target estuviera `down`: la guarda `liveness == 1` lo evita |
| Recuperacion | sondas en 1, ninguna alerta disparada, `changes(...[1h]) = 2` en el servicio afectado y 0 en los otros |
| Panel "tiempo desde el ultimo arranque" | el contador paso de 382 s a 15 s, o sea que el reinicio se ve |
