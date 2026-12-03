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
en `supervision/`, con su propio README.
