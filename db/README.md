# Base de datos — scripts de estructura y datos de prueba

DonaTrack usa MySQL 8 para Donaciones, Incentivos y Notificaciones (una base por servicio) y MongoDB 7 para Logística.

| Archivo | Qué hace |
|---|---|
| [`donatrack-mysql.sql`](donatrack-mysql.sql) | **Script completo**: crea las bases `incentivos`, `donaciones` y `notificaciones` con sus 37 tablas y carga los datos de prueba. |
| [`datos-prueba.sql`](datos-prueba.sql) | Solo los datos de prueba de MySQL, para cargar sobre una estructura ya creada. |
| [`datos-prueba-logistica.js`](datos-prueba-logistica.js) | Datos de prueba de Logística en MongoDB: camiones, choferes, el reparto ya hecho (entregas, rutas y la foto en GridFS) y las secuencias de IDs. |
| [`armar-script-completo.sh`](armar-script-completo.sh) | Regenera `donatrack-mysql.sql` a partir de los scripts de cada servicio. |

La estructura de cada base está en `servicio-<nombre>/src/main/resources/db/<nombre>.sql`. Esos scripts son los que monta `docker-compose.integration.yml` y los que valida Hibernate al arrancar (`ddl-auto=validate`). Después de cambiar un esquema o los datos de prueba, correr `./db/armar-script-completo.sh` para regenerar el script completo.

## Datos de prueba

| Dato | Contenido |
|---|---|
| Donantes | Ana Pérez, Carlos Gómez y Lucía Fernández (personas humanas) y Distribuidora Sur S.A. (empresa, con un representante) |
| Entidades beneficiarias | Comedor Los Pibes (CABA), Hogar San José (La Plata) y Centro Comunitario Barrio Norte (Avellaneda), cada una con su representante |
| Necesidades | 6: recurrentes de arroz, aceite, ropa infantil y sillas; extraordinarias de frazadas (ola polar) y colchones (inundación) |
| Donaciones | 7 en todos los estados representativos: una entregada que acreditó su necesidad, cuatro en depósito, una fallida pendiente de revisión y una asignada pendiente de planificar |
| Notificaciones | 6 avisos: 5 enviados por la entrega y por el fallo, y uno que no se pudo enviar por SMS |
| Logística | 4 camiones (uno fuera de servicio), 4 choferes (uno no habilitado) y 2 rutas ya terminadas: la entrega confirmada de la donación 1, con foto, y la que falló en el Hogar San José y espera revisión |
| Incentivos | El catálogo de 15 misiones y el progreso que dejan esas 7 donaciones: cada donante completó la primera misión y está en la segunda |

El SQL usa fechas relativas. La carga coordinada toma como referencia el día de preparación de Logística.

Las dos entregas de Logística son las que alimentan la portada pública: la galería y el mapa solo muestran entregas confirmadas y con foto, así que sin ellas quedan vacíos. La donación 3, asignada y pendiente de planificar, queda a propósito sin entrega, para poder mostrar en vivo el envío del lote a Logística y la planificación de la ruta.

Las filas de Incentivos no están escritas a mano: son el volcado de lo que calcula el propio servicio al recibir, en orden, los eventos de esas 7 donaciones. El catálogo de misiones también sale de ahí, porque el servicio lo siembra al arrancar solo si la tabla `categoria` está vacía: si se cambia el catálogo en el código, hay que volver a volcarlo.

## Carga inicial en la VM

Usá **una sola VM** para operar contra la Logística compartida. Dos instalaciones independientes pueden generar los mismos IDs y consumir eventos de la otra. La carga es manual, con Docker Compose, Python 3.9+ y conexión HTTPS a Render. No necesita credenciales de Atlas.

Desde la raíz, antes de iniciar Spring o el supervisor, configurá los archivos de entorno de la VM. Si existe `keycloak/.env`, usá ese archivo al crear MySQL para que coincida la contraseña de root. Si no existe, omití `--env-file keycloak/.env`. Con el volumen de MySQL vacío, Docker crea las tablas en el primer arranque.

Linux

```bash
docker compose --env-file keycloak/.env -f docker-compose.integration.yml up -d --wait mysql
bash db/cargar-datos-prueba.sh
bash donatrack.sh up
```

Windows

```powershell
docker compose --env-file keycloak/.env -f docker-compose.integration.yml up -d --wait mysql
.\db\cargar-datos-prueba.ps1
.\donatrack.ps1 up
```

Ejecutá cada paso solo si el anterior terminó bien. En los arranques posteriores usá únicamente el último comando. Si ya iniciaste Incentivos, su catálogo puede ocupar tablas y bloquear la carga. No borres el volumen compartido con Keycloak.

El cargador comprueba que las tablas de las tres bases estén vacías. Consulta por GET las entregas, rutas y eventos de Render y cancela si no coinciden con el escenario inicial. Ejecuta `datos-prueba.sql` en una transacción y usa las fechas de Render para fijar el día de referencia de MySQL. La galería puede dejar de mostrar una entrega cuando supera su ventana temporal. El control inicial no sincroniza cambios posteriores. No ejecutes el cargador mientras otro equipo esté usando la API.

La VM usa `https://tp-anual-dsi-grupo4-1.onrender.com` para `LOGISTICA_PROPIA_URL` y `LOGISTICA_API_URL`. Dejá `LOGISTICA_ALTERNATIVA_URL` vacía. Eliminá valores anteriores que las sobrescriban. La VM no necesita iniciar Mongo ni Logística. El perfil de Compose `logistica-local` queda reservado a pruebas aisladas. Blackbox consulta la salud pública de Render. La VM no reinicia el proceso remoto ni le envía el token de métricas.

No ejecutes `datos-prueba-logistica.js` en la VM. Sirve para preparar una base Mongo vacía de ensayo llamada `logistica`, con enlaces públicos de Render. El SQL completo es una alternativa para un MySQL sin esquemas, no se combina con el cargador. Para regenerarlo tras modificar el esquema o las filas, ejecutá `bash db/armar-script-completo.sh`.

**Cuentas de usuario.** Las personas de los datos de prueba no tienen cuenta en Keycloak hasta que se las crea. Con la seguridad habilitada, una persona administradora puede crearlas con `POST /api/cuentas/sincronizar` en Donaciones (Swagger → Cuentas).
