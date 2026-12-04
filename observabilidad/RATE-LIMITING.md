# Rate limiting — Entrega 7, persona 4

Limitación de solicitudes entrantes (requerimiento 3 de la Entrega 7). Cada servicio regula su propio tráfico. Al superar el cupo responde **429 Too Many Requests** con el header `Retry-After`. Los rechazos se cuentan en Prometheus y se ven en el dashboard **DonaTrack - Rate limiting** de Grafana.

## Dónde se aplica

En **cada servicio**, no en un gateway común:

- Hoy no hay un punto de entrada común. Los cinco servicios publican sus puertos (8080-8085) y además se llaman entre sí. Si el límite estuviera solo en un gateway, se podría saltear entrando por el puerto directo. Para evitarlo habría que cerrar esos puertos con firewall o red de Docker, y las aplicaciones Java hoy corren como procesos del equipo.
- Así, cada servicio se protege a sí mismo aunque lo llamen directamente (Swagger, curl, otro servicio).
- `servicio-web` es el punto de entrada de los navegadores: ahí se limita a cada visitante. Las APIs limitan las solicitudes que les llegan, sean de la web, de otro servicio o directas.

El filtro (`LimiteSolicitudesFilter`, paquete `ratelimit` de cada módulo) se registra como filtro de servlet **después de Spring Security**. Por eso:

- Ve la identidad ya validada del token, sin modificar `SeguridadApiConfig`.
- Las solicitudes sin token válido o sin permiso se rechazan antes con 401/403 y no gastan cupo de nadie. Los intentos de login los limita Keycloak con su propia protección contra fuerza bruta.

## Algoritmo

**Token bucket** (balde de fichas), implementado en `BaldeDeTokens` sin librerías externas:

- Cada solicitante tiene un balde por tipo de operación, con `capacidad` fichas.
- Cada solicitud consume una ficha. El balde se recarga de forma continua: `capacidad` fichas por `periodo`.
- Sin fichas → 429. `Retry-After` indica cuántos segundos faltan para la próxima ficha.
- Permite ráfagas cortas (abrir varias pestañas) y limita el promedio sostenido. A diferencia de una ventana fija, no permite el doble de solicitudes justo en el cambio de minuto.

Los baldes viven en memoria (`ConcurrentHashMap`). Crear/consumir y comprobar/eliminar se coordinan mediante operaciones atómicas por clave (`compute` / `computeIfPresent`), para que la limpieza no restituya cupo consumido por una solicitud concurrente. Cada 1.000 solicitudes se descartan los baldes llenos, porque un balde lleno equivale a uno nuevo; así la memoria no crece sin fin.

## Quién es el solicitante

| Caso | Tipo | Clave |
| --- | --- | --- |
| Token de Keycloak de una persona | `usuario` | `sub` del token (id estable; no es el email) |
| Token client_credentials (`service-account-<cliente>`) | `servicio` | `azp` (servicio-web, servicio-incentivos...) |
| Sin token: endpoints públicos o `SEGURIDAD_HABILITADA=false` | `anonimo` | IP de origen (`remoteAddr`) |
| `servicio-web` con sesión iniciada | `usuario` | `sub` del usuario OIDC |
| `servicio-web` sin sesión | `anonimo` | IP de origen |

No se usa `X-Forwarded-For`, porque cualquier cliente puede inventarlo. Si en el futuro se pone un proxy delante, configurar `server.forward-headers-strategy=native` para que `remoteAddr` sea la IP real.

La landing pública de `servicio-web` consulta las APIs con su propia cuenta de servicio. Por eso, en las APIs, todos los visitantes anónimos de la web comparten el cupo `servicio:servicio-web`. Ese cupo es alto porque a cada visitante ya lo limita `servicio-web` por IP.

## Límites por tipo de operación

Configurables en `application.properties` de cada servicio o por variable de entorno. Valores por defecto:

| Categoría | Qué cuenta | Por defecto | Variable |
| --- | --- | --- | --- |
| `lectura` | GET, HEAD, OPTIONS | 120 / minuto | `RATE_LIMIT_LECTURA` |
| `escritura` | POST, PUT, PATCH, DELETE | 30 / minuto | `RATE_LIMIT_ESCRITURA` |
| `graphql` | `/graphql` (cualquier método) | 30 / minuto | `RATE_LIMIT_GRAPHQL` |
| `servicio` | todo lo que hace una cuenta de servicio | 1200 / minuto | `RATE_LIMIT_SERVICIO` |

`servicio-web` solo tiene `lectura` y `escritura`. `RATE_LIMIT_HABILITADO=false` apaga el filtro en ese servicio.

Cada categoría tiene su propio balde: agotar las escrituras no impide seguir navegando. El período se cambia con `donatrack.rate-limit.<categoria>.periodo` (por ejemplo `30s`, `1m`). Los cambios se aplican al reiniciar el servicio.

## Qué no se limita

`/actuator/**` (salud y métricas), `/ping` y `/error` en las APIs. En `servicio-web` tampoco se limitan los recursos estáticos (`/css/**`, `/js/**`, `/img/**`, `/fonts/**`, `/ejemplos/**`, `/favicon.ico`).

- **Salud y métricas:** si Prometheus o el supervisor de la persona 3 recibieran 429, aparecería un servicio caído que en realidad está bien (falsa alarma), o el supervisor podría reiniciarlo sin motivo. Estas rutas ya tienen su propia protección: `/actuator/prometheus` exige el token de métricas y `/actuator/health` no muestra detalles.
- **`/error`:** en la web, el 429 se muestra haciendo un forward a `/error`. Si `/error` también estuviera limitado, la página de error podría fallar.
- **Estáticos:** cada página carga varios archivos. Contarlos agotaría el cupo navegando normalmente.

## Respuesta 429

APIs (JSON, mismo formato `{"error": ...}` que el resto de los errores):

```
HTTP/1.1 429 Too Many Requests
Retry-After: 20
X-RateLimit-Limit: 120
X-RateLimit-Remaining: 0
Content-Type: application/json

{"error":"Demasiadas solicitudes. Reintentá en 20 segundos.","reintentarEnSegundos":20}
```

Las respuestas que pasan también llevan `X-RateLimit-Limit` y `X-RateLimit-Remaining`, para que el cliente sepa cuánto le queda.

## Cómo lo ve el usuario en el front

- Si lo frena `servicio-web`, el navegador ve la página de error con el texto propio del 429 ("Demasiadas solicitudes seguidas… esperá unos segundos") y el botón **Reintentar**.
- Si lo frena una API, `ManejoErroresApi` traduce el 429 a `DemasiadasSolicitudesException` y `WebExceptionHandler` muestra la misma página. Además incluye el detalle del backend ("Reintentá en N segundos"), el servicio afectado, y reenvía `Retry-After`.

En ningún caso aparece la página genérica de "Algo salió mal".

## Métricas y Grafana

Contador `donatrack_rate_limit_rechazos_total`, con etiquetas `application`, `environment`, `categoria` (lectura/escritura/graphql/servicio) y `solicitante` (usuario/servicio/anonimo). No se etiqueta con ids de usuario ni IPs, para no crear series sin límite ni exponer datos personales. Las 12 combinaciones existen en 0 desde el arranque, para que `increase()` tenga una base.

Dashboard `observabilidad/grafana/dashboards/donatrack-rate-limiting.json` (uid `donatrack-rate-limiting`), en un archivo aparte para no pisar el dashboard general:

- Rechazos en el período.
- Rechazos por minuto, por servicio y categoría.
- Rechazos por tipo de solicitante.
- Porcentaje de 429 sobre el total de solicitudes HTTP (a partir de la métrica estándar `http_server_requests`).
- `up` de los servicios, para mostrar que la recolección sigue funcionando mientras hay rechazos.

## Varias instancias

El contador está en memoria, así que **el límite es por instancia, no global**. Con N instancias de un servicio detrás de un balanceador, un usuario podría hacer hasta N veces el límite. Hoy cada servicio corre en una sola instancia, así que alcanza. Si se escala horizontalmente, hay dos opciones:

1. **Repartir el cupo:** configurar cada instancia con `límite / N`. Es simple, pero no es exacto si el balanceador no reparte de forma pareja.
2. **Cupo global:** guardar los baldes en un almacenamiento compartido. Por ejemplo, Bucket4j con su `ProxyManager` sobre Redis, o un script Lua sobre Redis. `LimitadorSolicitudes` es el único punto que habría que reemplazar.

## GraphQL (coordinación con persona 5)

`/graphql` tiene su propio cupo (`graphql`, 30/min), separado de `lectura`. Una sola consulta puede pedir mucho más que un GET. Pero contar solicitudes **no controla el costo de una consulta**: 30 consultas enormes por minuto siguen siendo un abuso. Por eso, del lado de GraphQL hacen falta además límites de profundidad y complejidad (`MaxQueryDepthInstrumentation` / `MaxQueryComplexityInstrumentation`) y un tamaño máximo de página. Las dos protecciones se complementan.

## Prueba de aceptación

Automatizada (`LimiteSolicitudesFilterTest` en cada módulo, con reloj falso, sin esperar):

```bash
mvn -Dtest=LimitadorSolicitudesTest,LimiteSolicitudesFilterTest,SeguimientoDonanteWebTest,ManejoErroresApiTest,PaginasErrorWebTest -Dsurefire.failIfNoSpecifiedTests=false test
```

Cubre:

- Superar el límite devuelve 429 con `Retry-After` y cuenta el rechazo.
- Otro usuario conserva su cupo.
- Al pasar el tiempo se vuelve a aceptar.
- Lectura, escritura y GraphQL tienen cupos separados.
- Los anónimos se identifican por IP.
- Las cuentas de servicio usan su propio cupo.
- Actuator no se limita.
- Limpieza y consumo concurrentes conservan el cupo en los cinco servicios.
- El seguimiento del donante conserva el 429 y `Retry-After`, tanto en la página como en el refresco del mapa; los errores de disponibilidad siguen devolviendo 503.

En la suite completa (`mvn test`), el pom raíz apaga el filtro (`donatrack.rate-limit.habilitado=false` en surefire). Los tests de Spring comparten el contexto y piden todo desde la misma IP, así que con el filtro prendido la suite entera compartiría un único cupo.

Manual, con los servicios levantados (`SEGURIDAD_HABILITADA=false` alcanza; para probar por usuario, usar dos tokens):

```bash
# Bajar el límite para la demo, en la terminal de Donaciones:
RATE_LIMIT_LECTURA=5 bash run-servicio.sh donaciones

# 1) Superar el límite: las primeras 5 dan 200, después 429 con Retry-After
for i in $(seq 1 8); do curl -s -o /dev/null -w "%{http_code} " http://localhost:8080/api/publico/donaciones/destacadas; done; echo
curl -i http://localhost:8080/api/publico/donaciones/destacadas | grep -i "retry-after\|x-ratelimit"

# 2) Otro usuario conserva su cupo (con seguridad habilitada, token de otro usuario):
curl -s -o /dev/null -w "%{http_code}\n" -H "Authorization: Bearer $TOKEN_OTRO_USUARIO" http://localhost:8080/api/donaciones/1

# 3) Esperar los segundos de Retry-After y volver a pedir: 200

# 4) Prometheus sigue recolectando: target UP en http://localhost:9090/targets
#    y en Prometheus:  donatrack_rate_limit_rechazos_total
```

PowerShell:

```powershell
$env:RATE_LIMIT_LECTURA = "5"; .\run-servicio.ps1 donaciones
1..8 | ForEach-Object { try { (Invoke-WebRequest http://localhost:8080/api/publico/donaciones/destacadas).StatusCode } catch { $_.Exception.Response.StatusCode.value__ } }
```

En el front: con `RATE_LIMIT_LECTURA=5` en `servicio-web`, recargar una página seis veces muestra la página 429 con el botón **Reintentar**.

## Aporte a los diagramas de la entrega

- **Componentes:** dentro de cada servicio, un componente `LimiteSolicitudesFilter` entre Spring Security y los controllers. Usa un `LimitadorSolicitudes` (baldes en memoria) y publica `donatrack_rate_limit_rechazos_total` en el `MeterRegistry` que expone `/actuator/prometheus`. En `servicio-web`, además, `ManejoErroresApi` traduce el 429 de las APIs.
- **Conexiones:** Navegador → `servicio-web` [limitado por usuario o IP] → APIs [limitadas por usuario o por cuenta de servicio]. Prometheus → `/actuator/prometheus` de cada servicio [excluido del límite]. Grafana → Prometheus (dashboard `donatrack-rate-limiting`).
- **Despliegue:** no agrega nodos ni contenedores. El límite vive en el proceso de cada servicio (por instancia).
