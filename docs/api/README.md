# Documentación de API — DonaTrack

DonaTrack expone cuatro servicios con API REST, documentados con OpenAPI 3 (Swagger) mediante springdoc. El servicio de Donaciones expone además una API GraphQL. `servicio-web` es el cliente MVC que consume estas APIs y no expone una API propia.

## Servicios

| Servicio | Puerto | Swagger UI | Especificación OpenAPI | Colección de Postman |
|---|---|---|---|---|
| Donaciones | 8080 | http://localhost:8080/swagger-ui.html | [openapi/donaciones.json](openapi/donaciones.json) | [postman/donaciones.postman_collection.json](postman/donaciones.postman_collection.json) |
| Incentivos | 8081 | http://localhost:8081/swagger-ui/index.html | [openapi/incentivos.json](openapi/incentivos.json) | [postman/incentivos.postman_collection.json](postman/incentivos.postman_collection.json) |
| Notificaciones | 8082 | http://localhost:8082/swagger-ui/index.html | [openapi/notificaciones.json](openapi/notificaciones.json) | [postman/notificaciones.postman_collection.json](postman/notificaciones.postman_collection.json) |
| Logística | 8083 | http://localhost:8083/swagger-ui/index.html | [openapi/logistica.json](openapi/logistica.json) | [postman/logistica.postman_collection.json](postman/logistica.postman_collection.json) |

La tabla de arriba es para trabajar en local. El sistema también está desplegado y cada servicio tiene su subdominio, todos por HTTPS detrás del proxy inverso:

| Servicio | Swagger UI desplegado |
|---|---|
| Donaciones | https://donaciones.donatrack-grupo4.duckdns.org/swagger-ui/index.html |
| Incentivos | https://incentivos.donatrack-grupo4.duckdns.org/swagger-ui/index.html |
| Notificaciones | https://notificaciones.donatrack-grupo4.duckdns.org/swagger-ui/index.html |
| Logística | https://logistica.donatrack-grupo4.duckdns.org/swagger-ui/index.html |

Logística es el único que no corre en esa máquina: está desplegado en Render y el proxy reenvía su subdominio a https://tp-anual-dsi-grupo4-1.onrender.com, que también responde directamente. Corre con la seguridad desactivada, así que su Swagger se recorre sin iniciar sesión.

Cada especificación también se puede leer como página HTML en `html/<servicio>.html`, que se abre con cualquier navegador sin levantar nada.

## Qué cubre cada API

- **Donaciones**: personas donantes (humanas y jurídicas, con importación masiva por CSV), entidades beneficiarias y sus necesidades, carga y segmentación de donaciones, estados y su historial, cálculo de entidades candidatas y asignación, integración con Logística, cuentas de usuario, portales del donante y de la entidad, consultas del panel de administración y datos públicos.
- **Incentivos**: métricas de actividad de cada donante, misiones, insignias y su visibilidad, ranking mensual y métricas generales del sistema.
- **Notificaciones**: envío y consulta de notificaciones por email, SMS y WhatsApp. Los demás servicios le envían los eventos de forma asincrónica por RabbitMQ; la API REST permite además enviar y consultar notificaciones directamente.
- **Logística**: camiones y choferes, recepción de lotes de donaciones, planificación de rutas con un servicio externo (incluida la URL de callback), inicio de rutas, confirmación de entregas por parada con fotos, ubicación de los camiones en tiempo real, seguimiento y eventos logísticos.

En Swagger UI las operaciones están agrupadas por tag (Donantes, Donaciones, Camiones, Rutas, etc.), y cada una tiene un resumen y una descripción de lo que hace.

## Autenticación

Las APIs son *resource servers* de Keycloak (realm `donatrack`). Con `SEGURIDAD_HABILITADA=true`, que es lo que configuran `run-servicios.sh` y `donatrack.sh`, cada request debe llevar un access token en el header `Authorization: Bearer <token>`.

Roles:

| Rol | Quién lo tiene |
|---|---|
| `ADMIN` | Personas administradoras de la plataforma |
| `DONANTE` | Personas donantes, humanas o representantes de una persona jurídica |
| `BENEFICIARIA` | Representantes de una entidad beneficiaria |
| `SERVICIO` | Los propios servicios, cuando se llaman entre sí con un token de *client credentials* |

Además del rol, muchos endpoints verifican que el recurso sea del usuario: un donante solo ve sus donaciones y una entidad solo las suyas. Las reglas de cada endpoint están en la clase `SeguridadApiConfig` de cada servicio.

Endpoints públicos (sin token): Swagger y `/v3/api-docs`, `/actuator/health`, `/ping` y `/api/publico/**` de Donaciones, `GET /api/ranking/**` de Incentivos, y el link de seguimiento `GET /api/rutas/{id}/seguimiento` y el callback del planificador de Logística.

Para probar desde Swagger UI: **Authorize** → cliente `swagger-ui`, scope `openid` → iniciar sesión en Keycloak. Swagger envía el token en cada request. El detalle está en [GUIA-LEVANTAR-SERVICIOS.md](../../GUIA-LEVANTAR-SERVICIOS.md#autenticación-en-swagger).

## API GraphQL (Donaciones)

| | |
|---|---|
| Endpoint | `POST http://localhost:8080/graphql` |
| Explorador | http://localhost:8080/graphiql |
| Esquema | [graphql/donaciones.graphqls](graphql/donaciones.graphqls) |

Las consultas `donaciones` y `entidadesBeneficiarias` requieren rol `ADMIN`, y `misDonaciones` requiere rol `DONANTE`. En GraphiQL el token se carga a mano en la pestaña *Headers*.

Cada consulta tiene un presupuesto de costo, para que una sola petición no pueda pedir media base. Antes de ejecutarla se suma el costo de los campos pedidos —100 por cada campo que devuelve una colección, 1 por cada campo simple— y si supera el máximo se rechaza sin tocar la base de datos. El límite se configura con `donatrack.graphql.max-query-cost` y vale 3000 por defecto.

## Cómo regenerar esta documentación

La especificación la genera springdoc a partir de las anotaciones del código (`@Tag`, `@Operation`, `@Parameter`, `@Schema`), así que después de cambiar un endpoint hay que volver a exportarla:

```bash
./donatrack.sh up core
./docs/api/exportar-api.sh
```

El script baja la especificación de cada servicio a `openapi/`, copia el esquema GraphQL y, si hay Node.js instalado, genera las colecciones de Postman (`postman/`) y las páginas HTML (`html/`). Con `--sin-extras` solo baja las especificaciones.

Para usar la colección en Postman: **Import** → elegir el `.postman_collection.json` (o directamente el `.json` de `openapi/`). La URL base queda en la variable `baseUrl` de la colección.
