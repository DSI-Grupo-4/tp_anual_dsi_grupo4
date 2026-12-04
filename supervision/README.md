# Supervisión y autorestart de los servicios Java

Los cinco servicios corren como procesos del equipo, no en contenedores, así que
ninguna política `restart:` de Docker los alcanza. La supervisión la hace
**`Supervisor.java`**, un programa propio de un solo archivo que corre igual en
Windows y en Linux. Además vigila la salud de los contenedores de
infraestructura, porque Docker define `healthcheck` pero **no reinicia por
`unhealthy`**.

La decisión, las alternativas descartadas y el detalle de cada parámetro están en
[`PERSONA3-monitoreo-y-autorestart.md`](../PERSONA3-monitoreo-y-autorestart.md).

## Usarlo

Lo normal es no invocarlo a mano: el lanzador lo trata como un componente más.

```bash
./donatrack.sh up supervisor      # lo levanta en segundo plano
./donatrack.sh down supervisor    # lo baja, y con él los servicios que gobierna
./donatrack.sh up                 # los 17 componentes, el supervisor al final
```

Igual se puede correr directo, que es lo que hace el lanzador por detrás. No hay
nada que instalar ni compilar: Java admite ejecutar un archivo fuente directo, y
Java 17 ya es requisito del proyecto.

```bash
java supervision/Supervisor.java                  # arranca los servicios y los supervisa
java supervision/Supervisor.java estado           # informa y termina
java supervision/Supervisor.java --sin-keycloak   # arranca con la seguridad desactivada
```

Un detalle que confunde: al ejecutar el fuente, Java lo **compila en el
arranque**. Editar `Supervisor.java` no afecta al supervisor que ya está
corriendo; hay que reiniciarlo (`./donatrack.sh restart supervisor`).

En Windows es la misma línea, en PowerShell:

```powershell
java supervision\Supervisor.java
```

El supervisor **no levanta la infraestructura** (MySQL, Mongo, RabbitMQ,
Keycloak, n8n, Mailpit): eso lo sigue haciendo el lanzador. Solo reinicia un
contenedor que ya está corriendo y quedó `unhealthy` (ver más abajo). El orden
habitual es levantar la infraestructura una vez y después dejar el supervisor a
cargo de los procesos Java:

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
| Un contenedor queda `unhealthy` sin morir | `docker inspect` de su `State.Health` | Reinicia el contenedor, con la misma separación y tope |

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

## Los contenedores de infraestructura

Docker tiene dos huecos distintos, y una política `restart:` cubre solo uno:

| Qué pasa | ¿Lo cubre `restart:`? | Quién actúa |
|---|---|---|
| El proceso del contenedor termina | Sí: `unless-stopped` lo vuelve a levantar | Docker |
| El contenedor sigue vivo pero su `healthcheck` da `unhealthy` | **No**: ninguna política de reinicio reacciona al healthcheck | El supervisor |

El supervisor lee `State.Health` de los contenedores que declaran `healthcheck`
y, cuando uno lleva tres pasadas seguidas en `unhealthy`, lo reinicia con
`docker restart`. Para un contenedor la acción correcta **sí** es reiniciar: el
contenedor es la dependencia, no el dependiente. Es la diferencia con un
servicio cuyo `readiness` cae, donde reiniciar no arregla la base que falta.

Tres límites deliberados:

- **No crea contenedores.** Si uno no existe, avisa y lo deja: levantarlo es
  tarea de `run-servicios.sh up`, que conoce los perfiles y el orden de arranque.
- **No arranca uno parado a propósito.** Si alguien hizo `docker stop` para
  probar algo, levantarlo sería pelearle. Que falte la dependencia ya lo avisa
  el `readiness` de los servicios.
- **No los detiene al salir.** `Ctrl+C` baja los cinco procesos Java y nada más;
  la infraestructura sigue como estaba.

Los contenedores se pueden cambiar por entorno, porque en el servidor la base de
Logística puede ser un servicio administrado y no un contenedor:

| Variable | Por defecto | Qué controla |
|---|---|---|
| `DONATRACK_SUP_CONTENEDORES` | `1` | `0` apaga la vigilancia de contenedores |
| `DONATRACK_SUP_CONTENEDORES_LISTA` | `donatrack-mysql,donatrack-mongo,donatrack-rabbitmq,donatrack-keycloak` | Nombres separados por coma |

Si no hay `docker` en el `PATH`, el supervisor lo dice y sigue con los cinco
procesos Java; no falla por eso.

> **El healthcheck de RabbitMQ mira la aplicación, no solo el nodo.**
> `rabbitmq-diagnostics -q ping` responde OK con la aplicación del broker
> detenida (`rabbitmqctl stop_app`), así que el contenedor nunca se marcaba
> `unhealthy`. El healthcheck usa `check_running`, que sale con código 69 en ese
> caso.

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

## Bajar un servicio a propósito: la marca

Con un supervisor que repone todo lo que se cae, "apagar un servicio" se vuelve
ambiguo: puede querer decir *que se quede abajo* o *ver si se recupera*. Si el
supervisor no pudiera distinguirlas, bajar un servicio para trabajar sin él sería
imposible, y probar la recuperación exigiría apagar el supervisor —con lo cual no
se probaría nada.

La distinción es un archivo. `./donatrack.sh down <servicio>` escribe
`.pids/servicio-<nombre>.detenido`; el supervisor lo lee en cada pasada y, si
está, baja el servicio una vez y **no lo vuelve a levantar**. `up` borra la marca,
y ahí el supervisor lo arranca.

```bash
./donatrack.sh down incentivos    # queda abajo; informe: "detenido a proposito"
./donatrack.sh up incentivos      # borra la marca y lo levanta
./donatrack.sh probar incentivos  # lo mata SIN marcar: debe recuperarse solo
```

Dos cosas que importan en el orden y que no son obvias:

- **La marca se escribe antes de matar el proceso.** Al revés, el supervisor
  podría ver el proceso muerto en una pasada previa a la marca y reponerlo, que
  es exactamente lo que se quería evitar.
- **Mientras está detenido se le limpia la historia:** contador de arranques,
  fallos de `liveness` y estado de cortacircuitos. Así, un servicio que estuvo
  detenido a propósito vuelve con la cuenta en cero en lugar de arrastrar los
  reintentos de antes. Bajarlo y levantarlo a mano *es* la intervención manual
  que rearma el cortacircuitos.

El informe (`java supervision/Supervisor.java estado`) muestra esos servicios
como `detenido a proposito`, y `./donatrack.sh status` como `[DETENIDO]`,
distinto de `[abajo]`, que es una caída no querida.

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

Las siete pruebas, con el resultado medido:

```bash
# 1. Proceso muerto -> reinicio tras la espera
kill -9 $(cat .pids/servicio-donaciones.pid)

# 2. Vivo pero colgado -> reinicio tras 3 pasadas sin liveness
kill -STOP $(cat .pids/servicio-donaciones.pid)

# 3. Dependencia caída -> readiness cae, liveness sigue, CERO reinicios
docker stop donatrack-mysql

# 4. Cortacircuitos -> 3 kills seguidos y deja de reintentar
# 5. Parada deliberada -> Ctrl+C baja los cinco y libera los puertos
# 6. Contenedor unhealthy -> se reinicia (sin tocar los servicios)
docker exec donatrack-rabbitmq rabbitmqctl stop_app
# 7. Cortacircuitos de contenedores -> con DONATRACK_SUP_TOPE=1 deja de reiniciar
```

| Prueba | Resultado |
|---|---|
| 1. Proceso muerto | `el proceso no esta vivo. Reinicia en 15s` → PID nuevo 20s después, pidfile actualizado |
| 2. Vivo pero colgado | Bitácora `1/3` → `2/3` → `liveness no responde en 3 pasadas seguidas. Reiniciando`; `no termino en 30s: se fuerza el cierre`; PID nuevo con `liveness` 200 |
| 3. Dependencia caída | `liveness` 200, `readiness` caído, estado `degradado`, **ningún reinicio**, mismo PID |
| 4. Cortacircuitos | `arranque 1/3` → `2/3` → `3/3` → `agoto el tope de 3 arranques en 300s y NO se reinicia automaticamente` |
| 5. Parada deliberada | Los cinco detenidos, los cinco puertos libres, pidfiles borrados |
| 6. Contenedor `unhealthy` | `stop_app` deja el contenedor vivo pero sin broker: el `readiness` de donaciones, incentivos y notificaciones cae y **ningún servicio se reinicia**. A los ~50s el healthcheck da `unhealthy`; tras 3 pasadas: `unhealthy en 3 pasadas seguidas. Reiniciando el contenedor` → `reiniciado (1/3 de la ventana)`. `StartedAt` nuevo y los PIDs de los cinco servicios sin cambios |
| 7. Cortacircuitos de contenedores | Con el tope bajado a 1: `reiniciado (1/1)` y en el siguiente `unhealthy`, `agoto el tope de 1 reinicios en 120s y NO se reinicia automaticamente`. El contenedor queda vivo, `unhealthy` y con el mismo `StartedAt` |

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
- **Un contenedor sin `healthcheck` no se puede vigilar**: no hay señal que leer.
  Los que importan lo declaran en `docker-compose.integration.yml`.
- **Un contenedor que agotó su tope queda vivo y `unhealthy`**. Reiniciar el
  supervisor limpia el contador; si el problema es de fondo, hay que revisar el
  contenedor, no reiniciarlo.
- **La vigilancia de contenedores necesita Docker en el `PATH`**. Sin Docker los
  cinco procesos Java se supervisan igual.
- Si el supervisor se corre a mano, **muere con su terminal**. En el servidor eso
  lo resuelve la unidad de systemd; en un equipo de desarrollo es lo esperable.
