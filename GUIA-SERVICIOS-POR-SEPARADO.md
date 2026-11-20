# Levantar servicios por separado

PowerShell: una terminal por servicio, Docker Desktop abierto y configuración ya completada.

## Desde la raíz del repo

```powershell
cd 'A:\Diseño\nuevo\tp_anual_dsi_grupo4'
```

Cada aplicación carga automáticamente `keycloak/.env` y su propio `servicio-<nombre>/.env` si existen. No hace falta `Cargar-Env` ni copiar secretos a la terminal. Escribí los valores de esos archivos sin comillas exteriores y los comentarios en líneas separadas.

## Keycloak — ejecutar una vez

```powershell
docker compose --env-file keycloak/.env -f docker-compose.integration.yml --profile auth up -d keycloak
docker compose --env-file keycloak/.env -f docker-compose.integration.yml --profile auth run --rm keycloak-config
```

## Donaciones — puerto 8080

```powershell
docker compose --env-file keycloak/.env -f docker-compose.integration.yml up -d mysql rabbitmq
mvn -pl servicio-donaciones spring-boot:run '-Dspring-boot.run.arguments=--donatrack.seguridad.habilitada=true'
```

## Incentivos — puerto 8081

```powershell
docker compose --env-file keycloak/.env -f docker-compose.integration.yml up -d mysql rabbitmq
mvn -pl servicio-incentivos spring-boot:run '-Dspring-boot.run.arguments=--donatrack.seguridad.habilitada=true'
```

## Logística — puerto 8083

```powershell
docker compose --env-file keycloak/.env -f docker-compose.integration.yml up -d mongo
mvn -pl servicio-logistica spring-boot:run '-Dspring-boot.run.arguments=--donatrack.seguridad.habilitada=true'
```

## Notificaciones — puerto 8082

```powershell
docker compose --env-file keycloak/.env -f docker-compose.integration.yml up -d mysql rabbitmq mailpit
mvn -pl servicio-notificaciones spring-boot:run '-Dspring-boot.run.arguments=--donatrack.seguridad.habilitada=true'
```

## Front con login — puerto 8085

Con Keycloak ya iniciado:

```powershell
mvn -pl servicio-web spring-boot:run '-Dspring-boot.run.arguments=--donatrack.web.auth.propagar-token=true'
```

Abrir http://localhost:8085. La autenticación necesita Keycloak; las pantallas que consultan otros servicios necesitan esos backends.

## Alternativa: desde la carpeta del servicio

Si `SEGURIDAD_HABILITADA=true` ya está en el `.env` del módulo o en el entorno, el comando se reduce a:

```powershell
cd servicio-web
mvn spring-boot:run
```

Lo mismo aplica a cada módulo. Sin esa variable, las APIs conservan su configuración predeterminada de seguridad desactivada; en Web sigue existiendo login, pero no se propagan tokens. Los comandos anteriores fuerzan explícitamente la seguridad.

## Secretos de Keycloak

Se resuelven automáticamente desde `keycloak/.env`:

| Servicio | Variable utilizada |
|---|---|
| Web | KEYCLOAK_WEB_CLIENT_SECRET |
| Donaciones | KEYCLOAK_DONACIONES_CLIENT_SECRET |
| Incentivos | KEYCLOAK_INCENTIVOS_CLIENT_SECRET |

Si definís `KEYCLOAK_CLIENT_SECRET` para un módulo o en su entorno, tiene prioridad sobre ese valor compartido. Logística y Notificaciones no necesitan secreto de cliente para validar los tokens recibidos.

Las variables del entorno del proceso y los argumentos de arranque tienen prioridad sobre los archivos. No se cargan los `.env` de otros módulos. La ausencia de un archivo es válida; la ausencia de un secreto requerido hará fallar la operación de autenticación correspondiente.

## Detener

Presionar `Ctrl+C` en la terminal del servicio. La infraestructura Docker queda encendida.
