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

## Con la seguridad activada

Con `SEGURIDAD_HABILITADA=true`, `/actuator/prometheus` exige rol de
administrador. **Y ese es el modo normal**: basta con que exista `keycloak/.env`
para que el lanzador active la seguridad. Medido: el target de metricas queda
`down` con `lastError: server returned HTTP status 401`.

De ahi dos cosas:

- Las **reglas de alerta sobre caidas se apoyan en `probe_success`**, no en `up`
  del job de metricas. Con seguridad activada `up=0` no distingue "proceso
  caido" de "raspado sin autorizar".
- Para que los **paneles de metricas** tengan datos hay que darle una credencial
  al raspador: un cliente de Keycloak con rol de administrador y el bloque
  `oauth2` que `prometheus/prometheus.yml` deja indicado como comentario.

Las sondas `/actuator/health`, `/actuator/health/liveness` y
`/actuator/health/readiness` quedan abiertas en cualquier caso, de modo que la
deteccion de caidas y los reinicios no dependen de que Keycloak este arriba ni de
resolver esa credencial.

## Todavia no esta aca

- Las reglas de alerta. `prometheus/reglas/` esta montado y Prometheus ya lo
  carga (`rule_files`), pero todavia no hay reglas; se agregan sin reiniciar con
  `curl -X POST http://localhost:9090/-/reload`.
- Los tableros. `grafana/provisioning/dashboards/` esta listo para recibirlos.
- La credencial del raspador para `/actuator/prometheus` con la seguridad
  activada (ver mas arriba).

El supervisor de procesos y el vigia que actua sobre las sondas ya estan: viven
en `supervision/`, con su propio README. Las reglas de alerta tambien, en
`prometheus/reglas/`.

## Verificado de punta a punta

Con Donaciones y Notificaciones bajo supervision:

| Lo que se probo | Resultado |
|---|---|
| Dependencia caida (MySQL apagado) | `DependenciaCaida` disparada con `accion=no-reiniciar`; **sin** `ServicioCaido` y sin reinicios |
| Aviso temprano | `ReadinessLento` quedo en `pending` antes de que el sondeo llegara a fallar |
| Escalamiento | `ServicioCaido` a 1m y `ServicioSinRecuperar` a 6m en los servicios apagados |
| Correo de incidente | 8 enviados, 0 fallidos, con la descripcion completa |
| Correo de recuperacion | `[RESOLVED]` de `ServicioCaido` y `ServicioSinRecuperar` al levantar el servicio |
