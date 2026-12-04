# Persona 3 — monitoreo proactivo, alertas y autorestart

Documento de decisión del **supervisor de procesos**. Es el paso previo a escribir
cualquier unidad o watcher: fija qué mecanismo reinicia los servicios Java, con qué
parámetros y bajo qué condiciones **no** debe reiniciarlos.

## El problema

Los cinco servicios Java corren como **procesos del equipo**, no en contenedores.
`run-servicios.sh` los lanza así:

```
exec nohup java -jar "$jar" --server.port="$port" > logs/<servicio>.log 2>&1
```

en una subshell en segundo plano, y guarda el PID en `.pids/<servicio>.pid`.
La infraestructura (MySQL, Mongo, RabbitMQ, Keycloak, Mailpit, Adminer) sí está en
Docker, vía `docker-compose.integration.yml`.

De ahí salen dos consecuencias que condicionan todo:

1. Una política `restart:` de Docker **no reinicia los procesos Java**, porque esos
   procesos no son contenedores. Cualquier solución basada solo en Compose no cumple
   el requisito.
2. Marcar un contenedor como `unhealthy` **no lo reinicia por sí solo**. El estado de
   salud es una señal; hace falta algo que actúe sobre ella. Ese algo es el
   supervisor, en «El hueco de los contenedores».

Caso real observado en este repo: `donatrack-keycloak` quedó en *restart loop*
reintentando indefinidamente porque su MySQL estaba apagado. Reiniciar el servicio
nunca iba a arreglar una dependencia caída. Ese es exactamente el anti-patrón que
este diseño tiene que evitar.

## La restricción que decide el diseño

**El equipo trabaja en Windows y en Linux, y las pruebas se corren en la máquina de
cada integrante.** El despliegue va a ser un servidor Ubuntu, pero hasta tenerlo no
hay un único sistema operativo donde apoyarse.

Eso descarta cualquier supervisor atado a un solo sistema: dejaría a parte del equipo
sin poder reproducir las pruebas de recuperación, que son justamente la evidencia que
hay que mostrar. Y mantener dos mecanismos equivalentes, uno por sistema, significa
escribir dos veces la parte delicada —el margen de arranque, los fallos seguidos, la
separación entre reinicios, el cortacircuitos, y la regla de que solo `liveness`
autoriza reiniciar— con el riesgo de que se separen en silencio.

## Decisión

**Un supervisor propio, portable, en `supervision/Supervisor.java`.** Es un solo
archivo que se ejecuta sin compilar aparte, porque Java admite correr un archivo
fuente directo:

```
java supervision/Supervisor.java            arranca los servicios y los supervisa
java supervision/Supervisor.java estado     informa y termina
```

Java 17 ya es requisito duro del proyecto, así que no agrega dependencias y corre
igual en los dos sistemas. La política se escribe y se verifica **una sola vez**.

El supervisor cubre los cuatro síntomas:

| Síntoma | Cómo lo detecta | Acción |
|---|---|---|
| El proceso murió | el handle del proceso deja de estar vivo | Reinicia, con separación y tope |
| Proceso vivo pero `liveness` no responde (colgado) | sondeo HTTP | Reinicia tras 3 fallos seguidos |
| `readiness` no responde con `liveness` en pie (dependencia caída) | sondeo HTTP | **Avisa, no reinicia** |
| Tope de arranques alcanzado | contador por ventana | Deja de reintentar y avisa |
| Un contenedor de infraestructura queda `unhealthy` | `State.Health` de `docker inspect` | Reinicia el contenedor, con la misma separación y tope |

La separación entre `liveness` y `readiness` es lo que corta el ciclo de reinicios:
**solo `liveness` autoriza reiniciar**. Una base o un broker caídos mueven `readiness`,
nunca `liveness`, así que no generan reinicios.

### Por qué no las alternativas

| Alternativa | Por qué se descarta |
|---|---|
| Políticas `restart:` de Docker | No alcanzan a los procesos Java, que no son contenedores |
| Unidades de usuario de systemd, una por servicio | Fue la primera elección y está implementada y verificada, pero **solo funciona en Linux**: los integrantes en Windows no podrían correr las pruebas de recuperación |
| systemd en Linux más su equivalente en Windows | Obliga a escribir la política dos veces. Los detalles son sutiles —por ejemplo, que `Restart=always` y `SuccessExitStatus=143` solo funcionan juntos— y dos implementaciones divergen sin que nadie lo note |
| Contenerizar los cinco servicios | Resolvería la portabilidad, pero obliga a recablear las URLs entre servicios y los destinos del monitoreo, toca el trabajo de todo el equipo en una etapa tardía y contradice la decisión vigente de mantener los servicios Java fuera de Docker |
| `supervisord` | No corre en Windows |
| `pm2` | Es portable, pero agrega Node como dependencia nueva para todo el equipo |

### Qué papel le queda a systemd

En el servidor Linux, **una sola unidad** (`supervision/systemd/donatrack-supervisor.service`)
que arranca el supervisor con la máquina y lo vuelve a levantar si el propio supervisor
muere. No hay una unidad por servicio: la política vive en el supervisor, y systemd
cumple únicamente el papel que ningún programa puede cumplir sobre sí mismo.

Para desarrollar y para correr las pruebas no hace falta instalar nada.

## Parámetros

La separación entre reinicios y el tope de reintentos, que es lo que pide la
consigna, salen de `DONATRACK_SUP_ESPERA`, `DONATRACK_SUP_TOPE` y
`DONATRACK_SUP_VENTANA`. Todos se ajustan por variable de entorno, sin tocar
código:

| Parámetro | Variable | Valor | Por qué |
|---|---|---|---|
| Paso de sondeo | `DONATRACK_SUP_PASO` | `10s` | Detecta una caída en diez segundos sin castigar a los servicios con sondeos continuos |
| Margen de arranque | `DONATRACK_SUP_GRACIA` | `90s` | Un Spring Boot recién levantado todavía no escucha. Sin este margen, "arrancando" se confunde con "colgado" y el servicio se reinicia en loop justo cuando estaba por estar listo |
| Fallos seguidos | `DONATRACK_SUP_UMBRAL` | `3` | Un solo sondeo fallido puede ser un GC largo o una pausa de la máquina. Tres seguidos ya son una caída sostenida |
| Separación entre reinicios | `DONATRACK_SUP_ESPERA` | `15s` | Da margen a que una dependencia transitoria vuelva antes de volver a arrancar |
| Tope de arranques | `DONATRACK_SUP_TOPE` | `3` | Máximo 3 arranques por ventana; al superarlo **deja de reintentar**. Este es el cortacircuitos del ciclo de reinicios |
| Ventana del tope | `DONATRACK_SUP_VENTANA` | `300s` | 3 arranques en 5 minutos es una señal clara de que el problema no se arregla reiniciando |
| Timeout de sondeo | `DONATRACK_SUP_TIMEOUT` | `5s` | Un `liveness` que tarda más de 5s es indistinguible de uno caído a los fines de la supervisión |
| Apagado ordenado | `DONATRACK_SUP_APAGADO` | `30s` | Espera tras `SIGTERM` para que el shutdown hook de la JVM corra, antes de forzar el cierre |

Agotado el tope, el servicio no vuelve solo. Eso es deliberado: es preferible un
servicio caído y alertado a uno reiniciándose en bucle contra una dependencia que
no está. La intervención manual es reiniciar el supervisor, que es también lo que
limpia el contador.

> El apagado **no bloquea** el bucle de supervisión. Es una distinción que
> apareció al probar con `SIGSTOP`: a un proceso detenido no se le entrega
> SIGTERM, así que esperar su cierre de forma sincrónica congelaba la supervisión
> de los otros cuatro servicios durante los 30s completos. La espera se evalúa
> entre pasadas.

## El hueco de los contenedores

La infraestructura (MySQL, Mongo, RabbitMQ, Keycloak) sí corre en Docker, y ahí
hay **dos huecos distintos**, no uno:

| Qué pasa | `restart:` de Docker | Quién actúa |
|---|---|---|
| El proceso del contenedor termina | `unless-stopped` lo vuelve a levantar | Docker |
| El contenedor sigue vivo pero su `healthcheck` da `unhealthy` | **No reacciona**: el estado de salud es solo una señal | El supervisor |

El supervisor lee `State.Health` de los contenedores que declaran `healthcheck`
y, tras tres pasadas seguidas en `unhealthy`, los reinicia con `docker restart`.
Para un contenedor reiniciar **sí** es la acción correcta: el contenedor es la
dependencia, no el dependiente, así que no tiene el problema de `readiness` que
tiene un servicio.

Tres límites deliberados, para no duplicar responsabilidades:

- **No crea contenedores.** Si falta uno, avisa y lo deja; levantarlo es tarea de
  `run-servicios.sh up`, que conoce los perfiles y el orden de arranque.
- **No arranca uno parado a propósito.** Un `docker stop` manual es una decisión
  de quien lo hizo; que la dependencia falte ya lo reporta `readiness`.
- **No los detiene al salir.** La parada deliberada del supervisor baja los cinco
  procesos Java y deja la infraestructura como estaba.

Los contenedores se configuran por entorno porque en el servidor Logística usa
un MongoDB administrado y no un contenedor local:
`DONATRACK_SUP_CONTENEDORES_LISTA` (nombres separados por coma) y
`DONATRACK_SUP_CONTENEDORES=0` para apagar la vigilancia. Sin `docker` en el
`PATH`, el supervisor lo informa y sigue con los procesos Java.

**Un hallazgo que hubo que corregir en el healthcheck.** El de RabbitMQ era
`rabbitmq-diagnostics -q ping`, que responde OK mientras el nodo Erlang esté
vivo aunque la aplicación del broker esté detenida: medido con
`rabbitmqctl stop_app`, el contenedor seguía `healthy` y el hueco era
invisible. El healthcheck pasó a `check_running`, que en ese estado sale con
código 69.

## Restricciones que el supervisor respeta

Arrancar un servicio **no es `java -jar` y nada más**. La lógica de arranque del
lanzador hace cosas que hay que reproducir exactamente:

1. **Armado de variables y filtrado de secretos.** Se carga el `.env` del
   servicio y, con autenticación activa, también `keycloak/.env`; se mapea el
   `KEYCLOAK_CLIENT_SECRET` que corresponde a cada servicio y se **borran
   explícitamente** las credenciales de administrador, de MySQL de Keycloak, de
   Google y el secret del raspador de métricas, que solo necesita Compose. El
   supervisor replica esa lista y, si alguna de esas variables sobrevive al
   filtro, **no arranca el servicio**: es preferible un servicio caído a uno con
   un secret que no le toca. Las dos listas tienen que mantenerse iguales.
2. **El jar se descubre en tiempo de arranque.** El nombre incluye la versión,
   así que no se puede fijar en ninguna configuración.
3. **El puerto se pasa siempre explícito** por `--server.port`. Donaciones y
   Logística declaran ambos el 8080 por defecto; el puerto lo asigna el
   supervisor, no las propiedades del servicio. Puertos vigentes: donaciones
   8080, incentivos 8081, notificaciones 8082, logística 8083, web 8085.
4. **Procesos que ya están corriendo se adoptan, no se reinician.** El supervisor
   lee el PID de `.pids/<servicio>.pid` y se queda vigilando ese proceso.
   Arrancar el supervisor sobre un sistema ya levantado no debe causar un corte.
5. **Un solo dueño por proceso.** Mientras el supervisor esté vivo, los cuatro
   lanzadores (`run-servicios.sh`, `stop-servicios.sh` y sus equivalentes `.ps1`)
   no arrancan ni detienen los servicios Java: avisan y no tocan nada. Dos dueños
   sobre el mismo proceso se pisan, los pidfiles quedan inconsistentes y matar un
   proceso solo logra que el supervisor lo vuelva a levantar.

## Verificación

Cubre la prueba de aceptación de esta parte. Los comandos y los resultados
medidos están en [`supervision/README.md`](supervision/README.md); las pruebas
10 y 11 se corren con el lanzador único (`donatrack.sh` / `donatrack.ps1`), que
distingue una parada deliberada de una caída real. Ver
[`GUIA-LEVANTAR-SERVICIOS.md`](GUIA-LEVANTAR-SERVICIOS.md#lanzador-único-donatrack).

1. **Proceso muerto.** `kill -9` a un servicio; el supervisor lo reinicia tras la
   espera. → `el proceso no esta vivo. Reinicia en 15s`, PID nuevo 20s después,
   pidfile actualizado.
2. **Dependencia caída.** Apagar el MySQL de Donaciones. Esperado: `liveness`
   sigue respondiendo, `readiness` cae, se dispara la alerta y **no hay ningún
   reinicio**. → `liveness` 200, `readiness` caído, estado `degradado`, mismo PID.
3. **Tope de reintentos.** Tres kills seguidos; verificar que deja de reintentar.
   → `arranque 1/3` → `2/3` → `3/3` → `agoto el tope de 3 arranques en 300s y NO
   se reinicia automaticamente`.
4. **Colgado sin morir.** `SIGSTOP`: proceso vivo con `liveness` sin responder.
   → Bitácora `1/3` → `2/3` → `liveness no responde en 3 pasadas seguidas.
   Reiniciando`; como a un proceso detenido no se le entrega SIGTERM, `no termino
   en 30s: se fuerza el cierre`; PID nuevo con `liveness` 200.
5. **Parada deliberada.** `Ctrl+C` al supervisor. → Los cinco servicios
   detenidos, los cinco puertos libres, pidfiles borrados.
6. **Adopción.** Arrancar el supervisor con los cinco servicios ya corriendo.
   → `ya estaba corriendo, PID …` en los cinco, ningún reinicio.
7. **Filtrado de secretos.** Inspeccionar el entorno de los procesos que arrancó
   el supervisor. → Cero variables prohibidas, y cada servicio con el
   `KEYCLOAK_CLIENT_SECRET` que le corresponde y no con otro.
8. **Contenedor `unhealthy`.** `rabbitmqctl stop_app` deja el contenedor vivo y
   sin broker. Esperado: `readiness` de donaciones, incentivos y notificaciones
   cae y **no hay reinicios de servicios**; a los ~50s el healthcheck da
   `unhealthy` y el supervisor reinicia el contenedor. → `unhealthy en 3 pasadas
   seguidas. Reiniciando el contenedor` → `reiniciado (1/3 de la ventana)`,
   `StartedAt` nuevo, PIDs de los cinco servicios sin cambios.
9. **Tope de contenedores.** Con `DONATRACK_SUP_TOPE=1`: `reiniciado (1/1)` y en
   el siguiente `unhealthy`, `agoto el tope de 1 reinicios en 120s y NO se
   reinicia automaticamente`. → El contenedor queda vivo, `unhealthy` y con el
   mismo `StartedAt`.
10. **Parada deliberada de un solo servicio.** `./donatrack.sh down incentivos`
    escribe la marca; el supervisor lo baja y lo deja abajo. Esperado: no se
    repone, y se distingue de una caída. → `detenido a proposito. No se
    reinicia hasta que se lo levante` sostenido durante 45s, `status` en
    `[DETENIDO]`; `./donatrack.sh up incentivos` borra la marca y el supervisor
    lo arranca (`servicio-incentivos arriba y atendiendo (PID 2570175)`).
11. **Recuperación medida.** `./donatrack.sh probar donaciones` mata el proceso
    sin marcarlo. → `el proceso no esta vivo. Reinicia en 15s` →
    `iniciado con PID 2553754 en el puerto 8080 (arranque 1/3 de la ventana)`,
    `RECUPERADO en 31s (liveness responde)`.

### Un hallazgo que condiciona las alertas

Con `SEGURIDAD_HABILITADA=true` — que es el modo normal, porque basta con que
exista `keycloak/.env` — `/actuator/prometheus` responde **401** al raspado y el
job de métricas queda ciego (`up=0`), mientras las sondas de salud siguen
respondiendo 200 porque están explícitamente abiertas.

Dos consecuencias:

- Las reglas de alerta sobre caídas tienen que apoyarse en el **sondeo de las rutas
  de salud**, no en `up` del job de métricas: con seguridad activada `up=0` no
  distingue "proceso caído" de "raspado sin autorizar".
- Para que los paneles de métricas tengan datos hay que autorizar el raspado.
  **Resuelto con un token compartido**, en la cadena `SeguridadMetricas` que
  cada servicio tiene en `@Order(0)` sobre `/actuator/**`. El token lo genera
  `observabilidad/preparar.sh` y vive fuera de Git.

Antes de llegar a eso probé una credencial de Keycloak (cliente con
`client_credentials`) y **la descarté por un defecto de diseño que apareció al
probarla**: Prometheus pide el token antes de cada raspado, así que el job queda
atado a que Keycloak y su base estén en pie. Con MySQL abajo, Keycloak no emite
tokens y el raspado muere para los cinco servicios —incluidos Logística, que usa
Mongo, y web, que no usa base— exactamente cuando más falta hacen las métricas.
El token compartido no depende de nada.

Un detalle que apareció igual: `servicio-web` se autentica por sesión, así que un
token en la cabecera no lo autenticaba y el raspado terminaba redirigido al
formulario de login (302), no en 401. Por eso la cadena de `/actuator` tiene que
ser propia y no un permiso dentro de la existente.

El cliente lleva el rol ADMIN del realm, que es el que ya exigen esos endpoints.
Es más permiso del que necesita para leer métricas; la alternativa, si alguna vez
molesta, es un rol propio aceptado solo en `/actuator/prometheus`.

Por eso el stack incorpora un sondeador de las rutas de salud: `/actuator/prometheus`
no publica el estado de salud, así que sin él Prometheus no podría distinguir
`liveness` de `readiness`, que es justo la distinción que decide si un servicio se
reinicia o solo se alerta. Verificado: con el MySQL de Donaciones apagado,
`probe_success{sonda="liveness"}=1` y `probe_success{sonda="readiness"}=0`, sin
reinicios.

## Limitaciones conocidas

- **El supervisor no levanta la infraestructura.** Si un servicio arranca antes
  que su base, el cortacircuitos lo deja detenido y alertado en vez de reintentar
  sin fin; hay que levantar la infraestructura y reiniciar el supervisor. Solo
  reinicia un contenedor que ya está corriendo y quedó `unhealthy`.
- **Un servicio que agotó el tope requiere intervención manual.** Es la
  contrapartida buscada del cortacircuitos.
- **Un contenedor que agotó su tope también.** Queda vivo y `unhealthy`; hay que
  reiniciar el supervisor para limpiar el contador y revisar el contenedor.
- **Un contenedor sin `healthcheck` no se puede vigilar.** No hay señal que leer;
  los que importan lo declaran en `docker-compose.integration.yml`.
- **Corrido a mano, el supervisor muere con su terminal.** En el servidor eso lo
  resuelve la única unidad de systemd; en un equipo de desarrollo es lo esperable.
- **El stack de observabilidad sigue necesitando Docker.** Prometheus,
  Alertmanager y Grafana corren en contenedores, así que esa parte sí depende de
  que Docker esté disponible; los servicios Java y su recuperación, no.

## Qué sigue

Esta parte está completa y verificada en ejecución:

| Pieza | Dónde vive |
|---|---|
| Sondas `liveness` y `readiness` | los cinco `application.properties` |
| Supervisor portable y su política de reinicios | `supervision/Supervisor.java` |
| Stack de recolección y avisos | `observabilidad/` |
| Reglas de alerta y sus pruebas | `observabilidad/prometheus/` |
| Tablero de incidentes y recuperaciones | `observabilidad/grafana/dashboards/` |
| Credencial del raspado de métricas | token compartido de `observabilidad/preparar.sh` |
| Vigilancia de contenedores `unhealthy` | `supervision/Supervisor.java` y los healthchecks de `docker-compose.integration.yml` |

Queda el **diagrama de despliegue** y el despliegue en el VPS Ubuntu: Compose
para infraestructura y observabilidad, los cinco procesos Java bajo el
supervisor con la única unidad de systemd, y Logística en Render con su MongoDB
administrado. No depende de nada de lo anterior.

Para coordinar con el resto del equipo:

- Las etiquetas `application` y `environment` que ponen los servicios tienen que
  acordarse con quien centraliza los logs, porque si se renombran hay que rehacer
  las consultas del tablero.
- El rate limiting **no debe alcanzar `/actuator/**`**: si limita esas rutas, el
  sondeo empieza a recibir 429 y se disparan alertas falsas.
