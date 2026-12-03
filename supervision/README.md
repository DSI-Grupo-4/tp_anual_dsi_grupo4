# Supervisión y autorestart de los servicios Java

Los cinco servicios corren como procesos del equipo, no en contenedores, así que
ninguna política `restart:` de Docker los alcanza. La supervisión la hace
**`Supervisor.java`**, un programa propio de un solo archivo que corre igual en
Windows y en Linux.

La decisión, las alternativas descartadas y el detalle de cada parámetro están en
[`PERSONA3-monitoreo-y-autorestart.md`](../PERSONA3-monitoreo-y-autorestart.md).

## Usarlo

No hay nada que instalar ni compilar: Java admite ejecutar un archivo fuente
directo, y Java 17 ya es requisito del proyecto.

```bash
java supervision/Supervisor.java                  # arranca los servicios y los supervisa
java supervision/Supervisor.java estado           # informa y termina
java supervision/Supervisor.java --sin-keycloak   # arranca con la seguridad desactivada
```

En Windows es la misma línea, en PowerShell:

```powershell
java supervision\Supervisor.java
```

El supervisor **no levanta la infraestructura** (MySQL, Mongo, RabbitMQ,
Keycloak, n8n, Mailpit): eso lo sigue haciendo el lanzador. El orden habitual es
levantar la infraestructura una vez y después dejar el supervisor a cargo de los
procesos Java:

```bash
./run-servicios.sh up     # infraestructura + servicios
# y si se quiere autorestart, con los servicios ya abajo:
java supervision/Supervisor.java
```

Si los servicios ya están corriendo, el supervisor **los adopta** en vez de
reiniciarlos: lee el PID de `.pids/<servicio>.pid` y se queda vigilando ese
proceso. Arrancar el supervisor sobre un sistema ya levantado no causa un corte.

`Ctrl+C` (o `SIGTERM`) para los cinco servicios y recién después sale, así que
una parada deliberada deja todo abajo y limpio.

## Quién reinicia qué

| Síntoma | Cómo lo detecta | Acción |
|---|---|---|
| El proceso murió | el handle del proceso deja de estar vivo | Reinicia a los 15s, con tope de 3 en 5 min |
| Proceso vivo pero `liveness` no responde | sondeo HTTP | Reinicia tras 3 pasadas seguidas |
| `readiness` no responde con `liveness` en pie | sondeo HTTP | **Registra y alerta. No reinicia** |
| Tope de arranques agotado | contador por ventana | Deja de reintentar, registra y alerta |

La regla que corta el ciclo de reinicios es que **solo `liveness` autoriza
reiniciar**. Una base o un broker caídos mueven `readiness`, nunca `liveness`,
así que no generan reinicios: reiniciar un servicio no levanta su base de datos.

Tres detalles que evitan falsos positivos:

- **Período de gracia de 90s** desde que el proceso arrancó. Un Spring Boot
  recién levantado todavía no escucha, y confundir "arrancando" con "colgado"
  sería reiniciarlo en loop justo cuando estaba por estar listo.
- **Umbral de 3 pasadas** consecutivas sin respuesta de `liveness` (30s de caída
  sostenida con el paso por defecto) antes de reiniciar.
- **Un servicio que agotó el tope no se reinicia más.** Reintentarlo sería
  saltear el cortacircuitos. Vuelve a entrar en juego al reiniciar el supervisor,
  que es la intervención manual.

## La bitácora

```bash
tail -f logs/supervisor.log         # incidentes y recuperaciones
tail -f logs/<servicio>.log         # la salida de cada servicio, como siempre
```

Escribe **una línea por evento, no por pasada**, así que queda un registro de
incidentes y recuperaciones en vez de un volcado de sondeos:

```
19:26:24 [servicio-donaciones] iniciado con PID 1827117 en el puerto 8080 (arranque 2/3 de la ventana)
19:26:34 [servicio-donaciones] el proceso no esta vivo. Reinicia en 15s
19:27:25 [servicio-donaciones] agoto el tope de 3 arranques en 300s y NO se reinicia automaticamente. Hace falta revisarlo a mano
```

## Convivencia con el lanzador

Dos dueños sobre el mismo proceso se pisan, así que hay uno solo. Mientras el
supervisor esté vivo (deja su PID en `.pids/supervisor.pid`):

- `run-servicios.sh` y `run-servicios.ps1` **no arrancan** los servicios Java:
  avisan y no tocan nada.
- `stop-servicios.sh` y `stop-servicios.ps1` **no los detienen**: matar el PID
  sería contraproducente, el supervisor lo volvería a levantar en el acto. La
  parada se le pide al supervisor, que al salir baja los cinco.
- `run-servicios.sh status` marca los servicios como `supervisado` y remite a
  `java supervision/Supervisor.java estado` para el detalle de sondas.

El supervisor arma el entorno de cada proceso con las mismas reglas que
`prepare_service_env` de `run-servicios.sh`, incluido el **filtrado de
secretos**: borra las credenciales de administrador, las de la base de Keycloak,
las de Google y el secret del raspador de métricas antes de entregarle el
proceso a la JVM, y le deja a cada servicio solo el `KEYCLOAK_CLIENT_SECRET` que
le corresponde. Si alguna de esas variables sobrevive al filtro, **no arranca el
servicio** y lo dice: es preferible un servicio caído a uno con un secret que no
le toca.

Las dos listas tienen que coincidir. Si se agrega una variable que no debe salir,
va en los dos lugares: `prepare_service_env` y `PROHIBIDAS` de `Supervisor.java`.

## Parámetros

Todos se ajustan por variable de entorno, sin tocar el código:

| Variable | Por defecto | Qué controla |
|---|---|---|
| `DONATRACK_SUP_PASO` | `10` s | Cada cuánto sondea |
| `DONATRACK_SUP_GRACIA` | `90` s | Margen de arranque antes de sondear |
| `DONATRACK_SUP_UMBRAL` | `3` | Fallos seguidos de `liveness` que autorizan reiniciar |
| `DONATRACK_SUP_ESPERA` | `15` s | Separación entre la caída y el reinicio |
| `DONATRACK_SUP_TOPE` | `3` | Arranques permitidos por ventana |
| `DONATRACK_SUP_VENTANA` | `300` s | Ventana del cortacircuitos |
| `DONATRACK_SUP_TIMEOUT` | `5` s | Timeout de cada sondeo |
| `DONATRACK_SUP_APAGADO` | `30` s | Espera tras `SIGTERM` antes de forzar el cierre |

## Verificación

Las cinco pruebas, con el resultado medido:

```bash
# 1. Proceso muerto -> reinicio tras la espera
kill -9 $(cat .pids/servicio-donaciones.pid)

# 2. Vivo pero colgado -> reinicio tras 3 pasadas sin liveness
kill -STOP $(cat .pids/servicio-donaciones.pid)

# 3. Dependencia caída -> readiness cae, liveness sigue, CERO reinicios
docker stop donatrack-mysql

# 4. Cortacircuitos -> 3 kills seguidos y deja de reintentar
# 5. Parada deliberada -> Ctrl+C baja los cinco y libera los puertos
```

| Prueba | Resultado |
|---|---|
| 1. Proceso muerto | `el proceso no esta vivo. Reinicia en 15s` → PID nuevo 20s después, pidfile actualizado |
| 2. Vivo pero colgado | Bitácora `1/3` → `2/3` → `liveness no responde en 3 pasadas seguidas. Reiniciando`; `no termino en 30s: se fuerza el cierre`; PID nuevo con `liveness` 200 |
| 3. Dependencia caída | `liveness` 200, `readiness` caído, estado `degradado`, **ningún reinicio**, mismo PID |
| 4. Cortacircuitos | `arranque 1/3` → `2/3` → `3/3` → `agoto el tope de 3 arranques en 300s y NO se reinicia automaticamente` |
| 5. Parada deliberada | Los cinco detenidos, los cinco puertos libres, pidfiles borrados |

Las mismas pruebas se corren en Windows cambiando el comando de matar el proceso
(`Stop-Process -Id` y `-Force`); el supervisor y su política son los mismos.

## Arrancarlo solo en el servidor

En un servidor Linux conviene que el supervisor arranque con la máquina y que
alguien lo vuelva a levantar si el propio supervisor muere. Para eso hay **una
sola unidad** de systemd:

```bash
./supervision/instalar.sh instalar
./supervision/instalar.sh estado
./supervision/instalar.sh quitar
```

No hay una unidad por servicio, a propósito: la política vive en el supervisor y
corre en los dos sistemas. systemd cumple acá únicamente el papel que ningún
programa puede cumplir sobre sí mismo.

```bash
systemctl --user start donatrack-supervisor.service
journalctl --user -u donatrack-supervisor.service -f
```

Para desarrollar y para correr las pruebas no hace falta instalar nada.

## Limitaciones

- El supervisor **no levanta la infraestructura**. Si un servicio arranca antes
  que su base, el cortacircuitos lo deja detenido y alertado en vez de
  reintentar sin fin; hay que levantar la infraestructura y reiniciar el
  supervisor.
- **Un servicio que agotó el tope requiere intervención manual**, por diseño: es
  preferible un servicio caído y alertado a uno reiniciándose en bucle contra
  una dependencia que no está.
- Si el supervisor se corre a mano, **muere con su terminal**. En el servidor eso
  lo resuelve la unidad de systemd; en un equipo de desarrollo es lo esperable.
