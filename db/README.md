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
| Donaciones | 7 en todos los estados representativos: una entregada que acreditó su necesidad, cinco en depósito (una de ellas tras una entrega fallida, con su justificación) y una asignada pendiente de planificar |
| Notificaciones | 6 avisos: 5 enviados por la entrega y por el fallo, y uno que no se pudo enviar por SMS |
| Logística | 4 camiones (uno fuera de servicio), 4 choferes (uno no habilitado) y 2 rutas ya terminadas: la entrega confirmada de la donación 1, con foto, y la que falló en el Hogar San José y volvió al depósito |
| Incentivos | El catálogo de 15 misiones y el progreso que dejan esas 7 donaciones: cada donante completó la primera misión y está en la segunda |

Las fechas se calculan a partir del día en que se carga el script. Así, la donación entregada aparece en la portada (últimos 30 días), ningún alimento está vencido y ningún donante figura como inactivo.

Las dos entregas de Logística son las que alimentan la portada pública: la galería y el mapa solo muestran entregas confirmadas y con foto, así que sin ellas quedan vacíos. La donación 3, asignada y pendiente de planificar, queda a propósito sin entrega, para poder mostrar en vivo el envío del lote a Logística y la planificación de la ruta.

Las filas de Incentivos no están escritas a mano: son el volcado de lo que calcula el propio servicio al recibir, en orden, los eventos de esas 7 donaciones. El catálogo de misiones también sale de ahí, porque el servicio lo siembra al arrancar solo si la tabla `categoria` está vacía: si se cambia el catálogo en el código, hay que volver a volcarlo.

## Cómo cargarlos

**En contenedores nuevos, sin tocar la base de trabajo** (así se probaron los scripts):

```bash
docker run -d --name prueba-mysql -e MYSQL_ROOT_PASSWORD=prueba mysql:8
docker run -d --name prueba-mongo mongo:7
sleep 40
docker exec -i prueba-mysql mysql -uroot -pprueba < db/donatrack-mysql.sql
docker cp db/datos-prueba-logistica.js prueba-mongo:/tmp/datos.js
docker exec prueba-mongo mongosh logistica --quiet /tmp/datos.js
docker rm -f prueba-mysql prueba-mongo
```

**En un servidor MySQL vacío** (por ejemplo, para revisar el modelo):

```bash
mysql -u root -p < db/donatrack-mysql.sql
mongosh "mongodb://localhost:27017/logistica" db/datos-prueba-logistica.js
```

**En los contenedores del proyecto.** Al crear el volumen de MySQL, los scripts de estructura corren solos. Sobre esa estructura vacía:

```bash
docker exec -i donatrack-mysql mysql -uroot -p<contraseña> < db/datos-prueba.sql
docker cp db/datos-prueba-logistica.js donatrack-mongo:/tmp/datos-prueba-logistica.js
docker exec donatrack-mongo mongosh logistica --quiet /tmp/datos-prueba-logistica.js
```

La contraseña de root es la que tenía `KEYCLOAK_DB_ROOT_PASSWORD` cuando se creó el volumen de MySQL: cambiarla después en `keycloak/.env` no la cambia en la base.

Los IDs son fijos, así que los scripts requieren tablas y colecciones vacías. El de MongoDB lo verifica y no carga nada si ya hay camiones o choferes.

Dos detalles que dependen del entorno y hay que ajustar si se despliega fuera de `localhost`: la URL de seguimiento y la de la foto que guarda `datos-prueba-logistica.js` apuntan a `http://localhost:8083`, y la galería pública descarta cualquier URL de foto que no sea `http(s)`.

**Cuentas de usuario.** Las personas de los datos de prueba no tienen cuenta en Keycloak hasta que se las crea. Con la seguridad habilitada, una persona administradora puede crearlas con `POST /api/cuentas/sincronizar` en Donaciones (Swagger → Cuentas).
