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
   salud es una señal; hace falta algo que actúe sobre ella.

Caso real observado en este repo: `donatrack-keycloak` quedó en *restart loop*
reintentando indefinidamente porque su MySQL estaba apagado. Reiniciar el servicio
nunca iba a arreglar una dependencia caída. Ese es exactamente el anti-patrón que
este diseño tiene que evitar.

## Decisión

**Unidades de usuario de systemd (`systemctl --user`), una por servicio, cuyo
`ExecStart` es un script envoltorio que reutiliza la lógica de arranque que ya existe
en `run-servicios.sh`.**

El reinicio se reparte entre dos mecanismos con responsabilidades distintas:

| Síntoma | Quién lo detecta | Acción |
|---|---|---|
| El proceso murió (exit ≠ 0) | systemd | Reinicia, con separación y tope de reintentos |
| Proceso vivo pero `liveness` DOWN (colgado) | watcher | `systemctl --user restart <unidad>` |
| `readiness` DOWN con `liveness` UP (dependencia caída) | watcher | **Alerta, no reinicia** |
| Unidad en estado `failed` por tope alcanzado | Alertmanager | Alerta de intervención manual |

La separación entre `liveness` y `readiness` es lo que corta el ciclo de reinicios:
**solo `liveness` autoriza reiniciar**. Una base o un broker caídos mueven `readiness`,
nunca `liveness`, así que no generan reinicios.

### Por qué systemd y no las alternativas

| Alternativa | Por qué se descarta |
|---|---|
| Políticas `restart:` de Docker | No alcanzan a los procesos Java, que no son contenedores |
| Contenerizar los cinco servicios | Contradice la decisión vigente de mantener los servicios Java fuera de Docker; es un cambio grande y tardío, y habría que reimplementar el armado de variables de entorno y el filtrado de secretos |
| `supervisord` | Funciona, pero agrega una dependencia y un segundo árbol de procesos. systemd ya está en la máquina (v255), la sesión de usuario está activa y `Linger=yes` ya está habilitado, así que las unidades sobreviven al cierre de sesión sin configuración extra |
| Un bucle `while`/cron que reinicie | Sin supervisión real de procesos y compite con los pidfiles. Se conserva como **watcher** para detectar "vivo pero colgado", que es justo lo que systemd no ve, pero no como mecanismo de reinicio |

Se eligen unidades **de usuario** y no de sistema para no requerir root ni instalar
nada fuera del entorno del usuario.

## Parámetros

`RestartSec`, `StartLimitIntervalSec` y `StartLimitBurst` son los tres valores que
cubren el requisito de separación entre reinicios y tope de reintentos.

| Parámetro | Valor | Por qué |
|---|---|---|
| `Type` | `exec` | El servicio no implementa `sd_notify`; `exec` confirma el arranque del binario sin esperar una notificación que nunca llega |
| `Restart` | `on-failure` | Reinicia ante caída, pero respeta un `systemctl stop` deliberado |
| `RestartSec` | `15s` | Separación entre reinicios; da margen a que una dependencia transitoria vuelva |
| `StartLimitIntervalSec` | `300` | Ventana del tope de reintentos |
| `StartLimitBurst` | `3` | Máximo 3 arranques en 5 min; al superarlo la unidad queda `failed` y **deja de reintentar**. Este es el cortacircuitos del ciclo de reinicios |
| `TimeoutStartSec` | `90s` | Espera inicial: arranque de Spring Boot más conexión a su base |
| `TimeoutStopSec` | `30s` | Apagado ordenado antes del `SIGKILL` |
| `WorkingDirectory` | raíz del repo | El envoltorio resuelve rutas relativas al repo |
| `StandardOutput` / `StandardError` | `append:logs/<servicio>.log` | Mantiene el destino de logs actual, para no romper la recolección de logs que arma Persona 2 |

> `StartLimitIntervalSec` y `StartLimitBurst` van en la sección **`[Unit]`**, no en
> `[Service]`. Ubicarlos en `[Service]` es un error silencioso: systemd los ignora y
> el tope de reintentos no se aplica.

Al quedar la unidad en `failed` el servicio no vuelve solo. Eso es deliberado: es
preferible un servicio caído y alertado a un servicio reiniciándose en bucle contra
una dependencia que no está.

## Restricciones que el envoltorio debe respetar

El `ExecStart` **no puede invocar `java -jar` directamente**. La lógica de arranque
actual hace cosas que un `EnvironmentFile=` no puede reproducir:

1. **Armado de variables y filtrado de secretos.** `start_java_service` carga el
   `.env` del servicio y, con autenticación activa, también `keycloak/.env`; mapea el
   `KEYCLOAK_CLIENT_SECRET` que corresponde a cada servicio y **borra explícitamente**
   las credenciales de administrador, de MySQL de Keycloak y de Google, que solo
   necesita Compose. Reimplementar esto en una unidad arriesga entregarle secretos al
   proceso Java. El envoltorio debe reutilizar esa misma lógica.
2. **El jar se descubre en tiempo de arranque**, con `find <servicio>/target -maxdepth 1
   -name '*.jar'`. El nombre incluye la versión, así que no se puede fijar en la unidad.
3. **El puerto se pasa siempre explícito** por `--server.port`. Donaciones y Logística
   declaran ambos el 8080 por defecto; el puerto lo asigna el lanzador, no las
   propiedades del servicio. Puertos vigentes: donaciones 8080, incentivos 8081,
   notificaciones 8082, logística 8083, web 8085.
4. **El pidfile actual es correcto, no hay que "arreglarlo".** `echo $!` guarda el PID
   de la subshell, pero el `exec` reemplaza esa subshell por la JVM conservando el PID,
   así que el pidfile apunta al proceso Java real.
5. **Un solo dueño por proceso.** Mientras un servicio esté bajo systemd,
   `run-servicios.sh up` no debe levantarlo también: dos supervisores sobre el mismo
   proceso se pisan y los pidfiles quedan inconsistentes. Hay que definir la regla de
   convivencia (que el lanzador delegue en `systemctl --user start`, o que omita los
   servicios ya migrados).

## Verificación

Cubre la prueba de aceptación de esta parte:

1. **Proceso muerto.** `kill` a un servicio; systemd lo reinicia tras `RestartSec`.
   Queda registrado el incidente y la recuperación.
2. **Dependencia caída.** Apagar el MySQL de Donaciones. Esperado: `liveness` sigue
   UP, `readiness` pasa a DOWN, se dispara la alerta y **no hay ningún reinicio**.
3. **Tope de reintentos.** Forzar fallos de arranque repetidos; verificar que tras 3
   intentos en 5 minutos la unidad queda `failed` y deja de reintentar.
4. **Colgado sin morir.** Simular un proceso vivo con `liveness` DOWN; el watcher debe
   reiniciarlo.

## Limitaciones conocidas

- **Solo Linux.** El repo mantiene equivalentes `.ps1` (`run-servicios.ps1`,
  `stop-servicios.ps1`), así que hay integrantes en Windows. Las unidades de usuario de
  systemd no aplican ahí: en Windows se sigue usando el script actual, sin autorestart.
  El supervisor se define para la máquina Linux donde se hace la demostración, y se
  documenta así en lugar de presentarlo como multiplataforma.
- El estado `failed` requiere intervención manual. Es la contrapartida buscada del
  cortacircuitos.

## Qué sigue

Con esta decisión cerrada, el orden es: definir `liveness`/`readiness` en los cinco
servicios, exponer las métricas, levantar el stack de monitoreo y recién entonces
escribir las unidades y el watcher descritos acá.
