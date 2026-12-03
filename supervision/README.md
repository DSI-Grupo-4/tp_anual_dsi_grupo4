# Supervisión y autorestart de los servicios Java

Los cinco servicios corren como procesos del equipo, no en contenedores, así que
ninguna política `restart:` de Docker los alcanza. La supervisión la hacen
**unidades de usuario de systemd**, y un **vigía** cubre el caso que systemd no
puede ver.

La decisión, las alternativas descartadas y el detalle de cada parámetro están en
[`PERSONA3-monitoreo-y-autorestart.md`](../PERSONA3-monitoreo-y-autorestart.md).

## Instalar

```bash
./supervision/instalar.sh            # instala y habilita las 5 unidades + el vigía
./supervision/instalar.sh estado     # qué está habilitado y corriendo
./supervision/instalar.sh quitar     # deshabilita y borra las unidades
```

Las unidades se generan a partir de las plantillas de `supervision/systemd/`,
reemplazando el marcador `__RAIZ__` por la ruta real del repo: systemd exige
rutas absolutas y el repo está en un lugar distinto en cada equipo. El resultado
va a `~/.config/systemd/user/`, así que no hace falta root.

Instalar no arranca los servicios. Para levantarlos, junto con la
infraestructura que necesitan, se sigue usando el lanzador de siempre:

```bash
./run-servicios.sh up
```

## Quién reinicia qué

| Síntoma | Quién lo detecta | Acción |
|---|---|---|
| El proceso murió | systemd | Reinicia a los 15s, con tope de 3 en 5 min |
| Proceso vivo pero `liveness` DOWN | vigía | `systemctl --user restart` tras 3 pasadas |
| `readiness` DOWN con `liveness` UP | vigía | **Registra y alerta. No reinicia** |
| Unidad en `failed` por agotar el tope | vigía | Registra y alerta; requiere intervención manual |

La regla que corta el ciclo de reinicios es que **solo `liveness` autoriza
reiniciar**. Una base o un broker caídos mueven `readiness`, nunca `liveness`,
así que no generan reinicios: reiniciar un servicio no levanta su base de datos.

## Convivencia con el lanzador

Dos supervisores sobre el mismo proceso se pisan, así que hay un solo dueño.
Cuando un servicio tiene su unidad habilitada:

- `run-servicios.sh up` **delega** el arranque en `systemctl --user start`. Si la
  unidad estaba en `failed`, ese arranque explícito es la intervención manual que
  levanta el cortacircuitos.
- `run-servicios.sh down` y `stop-servicios.sh` **delegan** la parada. Matar el
  PID a mano sería contraproducente: la unidad lo volvería a levantar.
- `run-servicios.sh status` muestra además el estado de la unidad.

El `ExecStart` no llama a `java -jar` directamente: ejecuta
`supervision/iniciar-servicio.sh`, que carga `run-servicios.sh` con `source` y
reutiliza su `prepare_service_env`. El motivo es el filtrado de secretos — esa
función borra del entorno las credenciales de administrador, de la base de
Keycloak y de Google antes de entregarle el proceso a la JVM. Duplicar esa
lógica en un `EnvironmentFile=` arriesgaría entregarle secretos al proceso Java.

El pidfile de `.pids/` se sigue escribiendo, así que las herramientas del equipo
funcionan igual. Es correcto: el envoltorio guarda `$$` y después hace `exec`,
que reemplaza el shell por la JVM conservando el PID.

Si se arranca con `./run-servicios.sh up --sin-keycloak`, el lanzador deja escrito
`supervision/modo.env` para que las unidades arranquen en el mismo modo. Sin eso,
arrancar por systemd y arrancar por el script darían configuraciones de
seguridad distintas.

## El vigía

Una pasada cada 30s (`donatrack-vigia.timer`), que termina y vuelve a dispararse;
no es un bucle vivo.

```bash
tail -f logs/vigia.log                      # bitácora de incidentes y recuperaciones
journalctl --user -u donatrack-vigia.service -f
systemctl --user list-timers donatrack-vigia.timer
```

Escribe **una línea por evento, no por pasada**, así que la bitácora queda como
un registro de incidentes y recuperaciones en vez de un volcado de sondeos.

Tres detalles que evitan falsos positivos:

- **Período de gracia de 90s** desde que la unidad arrancó. Un Spring Boot recién
  levantado todavía no escucha, y confundir "arrancando" con "colgado" sería
  reiniciarlo en loop justo cuando estaba por estar listo.
- **Umbral de 3 pasadas** consecutivas con `liveness` DOWN (90s de caída
  sostenida) antes de reiniciar.
- **Una unidad en `failed` no se reinicia.** Agotó el tope: reiniciarla sería
  saltear el cortacircuitos.

Se ajustan con `DONATRACK_VIGIA_GRACIA`, `DONATRACK_VIGIA_UMBRAL` y
`DONATRACK_VIGIA_TIMEOUT`.

## Verificación

Las cuatro pruebas, con el resultado medido en este equipo:

```bash
# 1. Proceso muerto -> systemd reinicia a los 15s
kill $(systemctl --user show -p MainPID --value donatrack@servicio-donaciones.service)

# 2. Dependencia caída -> readiness DOWN, liveness UP, CERO reinicios
docker stop donatrack-mysql

# 3. Tope de reintentos -> tras 3 arranques fallidos la unidad queda failed
#    (se fuerza escondiendo el jar del servicio)

# 4. Vivo pero colgado -> el vigía lo reinicia tras 3 pasadas
kill -STOP $(systemctl --user show -p MainPID --value donatrack@servicio-donaciones.service)
```

| Prueba | Resultado |
|---|---|
| 1. Proceso muerto | Reinicio a los 15s exactos, PID nuevo, pidfile actualizado |
| 2. Dependencia caída | `liveness` 200, `readiness` sin respuesta, `NRestarts=0`, mismo PID |
| 3. Tope de reintentos | `NRestarts=3`, unidad `failed`, *"Start request repeated too quickly"* |
| 4. Vivo pero colgado | Bitácora 1/3 → 2/3 → reinicio; PID nuevo |

## Dos cosas que se midieron y no eran obvias

**`Restart=always` y `SuccessExitStatus=143` van juntos.** La JVM responde a
SIGTERM corriendo su shutdown hook y saliendo con 143. Sin
`SuccessExitStatus=143`, un `systemctl stop` deliberado deja la unidad en
`failed` y una parada a propósito se ve como incidente. Pero declarar 143 como
salida correcta solo es compatible con `Restart=always`: con `on-failure`, matar
el proceso dejaría de provocar reinicio, que es justo lo que hay que garantizar.

**`StartLimitIntervalSec` y `StartLimitBurst` van en `[Unit]`, no en
`[Service]`.** Puestos en `[Service]` systemd los ignora en silencio y el tope de
reintentos no se aplica — el error no avisa, simplemente no hay cortacircuitos.

## Limitaciones

- **Solo Linux.** El repo mantiene los equivalentes `.ps1`, así que hay
  integrantes en Windows; ahí se sigue usando `run-servicios.ps1`, sin
  autorestart. El supervisor se define para el equipo Linux donde se hace la
  demostración.
- Las unidades de usuario no pueden ordenarse contra servicios del sistema como
  `docker.service`, así que la infraestructura se levanta aparte (lo hace
  `run-servicios.sh up`). Si un servicio arranca antes que su base, el
  cortacircuitos lo deja en `failed` en lugar de reintentar sin fin.
- El estado `failed` requiere intervención manual, por diseño: es preferible un
  servicio caído y alertado a uno reiniciándose en bucle contra una dependencia
  que no está.
