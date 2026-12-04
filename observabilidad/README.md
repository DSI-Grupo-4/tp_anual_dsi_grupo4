# Observabilidad — Entrega 7, persona 1

Esta carpeta contiene Prometheus, Grafana, su configuración y un dashboard aprovisionado. Desde la Entrega 7 también incluye Loki, Tempo y Alloy para logs y trazas: ver [LOGS-Y-TRAZAS.md](LOGS-Y-TRAZAS.md). Los cinco servicios exponen métricas con Actuator/Micrometer. No cambia el modelo de dominio ni requiere que el stack esté encendido para ejecutar los servicios.

## Inicio integrado en los scripts del repositorio

Desde la raíz, ` .\run-servicios.ps1 ` (Windows) o `bash run-servicios.sh up` (Linux) prepara los secretos si faltan y levanta también Prometheus y Grafana antes de iniciar las aplicaciones. No hace falta ejecutar la preparación por separado.

Para iniciar solo observabilidad:

```powershell
.\run-servicio.ps1 observabilidad
# O seleccionar un componente:
.\run-servicio.ps1 prometheus
.\run-servicio.ps1 grafana
```

```bash
bash run-servicio.sh observabilidad
bash run-servicio.sh prometheus
bash run-servicio.sh grafana
```

`grafana` inicia también Prometheus, Loki, Tempo y Alloy como fuentes de datos. `logs` inicia Loki y Alloy; `trazas`, solo Tempo. `prometheus` inicia solamente ese componente y no apaga otros contenedores ya iniciados. Los servicios Java individuales mantienen su comportamiento: por ejemplo, `run-servicio web` no inicia observabilidad automáticamente. Los componentes Docker quedan en segundo plano; no se detienen al cerrar la terminal.

En Bash, `run-servicios.sh down`, `status` y `logs grafana`/`logs prometheus` también incluyen observabilidad. En Windows, `stop-servicios.ps1` conserva su comportamiento; detener observabilidad con `docker compose -f observabilidad/docker-compose.yml down`.

## Levantar en Windows (alternativa manual)

Desde la raíz del repositorio, con Docker Desktop iniciado:

```powershell
.\observabilidad\preparar.ps1
docker compose -f observabilidad/docker-compose.yml up -d
```

Después, en una terminal por servicio, usar los scripts existentes (cargan los `.env` de los servicios y sus dependencias):

```powershell
.\run-servicio.ps1 donaciones
.\run-servicio.ps1 incentivos
.\run-servicio.ps1 notificaciones
.\run-servicio.ps1 logistica
.\run-servicio.ps1 web
```

No ejecutar los cinco comandos consecutivos en una misma terminal: cada servicio queda en primer plano. Si ya estaban iniciados antes de preparar observabilidad, reiniciarlos para cargar el token. También se puede seguir usando el script que levanta todos.

## Levantar en Linux

Requiere Docker Compose, Java/Maven y OpenSSL para generar secretos:

```bash
bash observabilidad/preparar.sh
docker compose -f observabilidad/docker-compose.yml up -d
# Una terminal por comando:
bash run-servicio.sh donaciones
bash run-servicio.sh incentivos
bash run-servicio.sh notificaciones
bash run-servicio.sh logistica
bash run-servicio.sh web
```

Los scripts de preparación son idempotentes: conservan los secretos ya creados. No modifican los `.env` de los servicios ni el de Keycloak. Crean `observabilidad/.env` y `.runtime/`, ambos ignorados por Git. La clave de Grafana solo se utiliza para crear el administrador cuando su volumen está vacío; cambiar el archivo después no cambia la contraseña de un administrador existente.

## Abrir y comprobar

- Prometheus: http://localhost:9090/targets . Deben aparecer cinco targets `UP` cuando están iniciados los cinco servicios. Un servicio apagado aparece `DOWN`; no impide usar los demás.
- Grafana: http://localhost:3000 . Usuario `admin`. Consultar la contraseña local con `Get-Content .\observabilidad\.runtime\grafana-password` en PowerShell, o `cat observabilidad/.runtime/grafana-password` en Linux.
- Dashboard: http://localhost:3000/d/donatrack-general . Filtrar por entorno y servicio.
- Esperar al menos 30 segundos tras iniciar/generar actividad: el scraping ocurre cada 15 segundos y los gráficos de tasas necesitan varias muestras. Una duración media sin operaciones puede no tener datos; no significa que el servicio esté caído.

Prueba del endpoint desde PowerShell, en la raíz:

```powershell
$tokenMetricas = (Get-Content .\observabilidad\.env | Where-Object { $_ -match '^OBS_METRICS_TOKEN=' }) -replace '^OBS_METRICS_TOKEN=', ''
Invoke-WebRequest http://localhost:8080/actuator/prometheus -Headers @{ Authorization = "Bearer $tokenMetricas" }
# Sin Authorization debe responder 401:
curl.exe -i http://localhost:8080/actuator/prometheus
```

Consultar en Prometheus:

```promql
up{job="donatrack"}
http_server_requests_seconds_count
jvm_memory_used_bytes
donatrack_operacion_seconds_count
donatrack_integracion_pendientes
```

Para generar actividad, usar el front o Swagger como siempre. Ejecutar matchmaking sobre una donación válida, planificar rutas y enviar una notificación incrementa las series de negocio correspondientes. Las tareas de incentivos se miden al ejecutarse por su scheduler. No se agregaron endpoints para dispararlas artificialmente. Para probar email, usar Mailpit como SMTP de prueba en lugar de un proveedor real.

## Qué se mide

| Métrica | Alcance |
| --- | --- |
| HTTP | Cantidad, estado de respuesta, duración e histograma p95 por ruta normalizada |
| JVM/proceso | Memoria, CPU, GC, threads y tiempo de ejecución disponibles por Actuator |
| HikariCP | Pools JDBC en los servicios que usan SQL; no aplica a web ni MongoDB |
| `donatrack_operacion_seconds_count/sum/max` | Cantidad, tiempo acumulado y máximo de operaciones; `resultado=exito/error` |
| `donatrack_integracion_pendientes` | Archivos JSON en bandejas locales: notificaciones, incentivos y cuentas de Donaciones; notificaciones de Incentivos |

Operaciones: `matchmaking`, `planificar_rutas`, `registrar_plan_externo`, `verificar_misiones`, `cerrar_ranking`, `enviar_email`, `enviar_sms`, `enviar_whatsapp`. El contador de notificaciones mide intentos reales de invocar el adaptador; una repetición deduplicada no incrementa el contador. `exito` significa que el adaptador retornó sin excepción, no que el destinatario leyó el mensaje. Los timers incluyen errores y conservan la excepción original. Sus contadores se reinician con el proceso; usar `rate`/`increase` para ventanas de tiempo.

Las bandejas se cuentan sin leer ni modificar los mensajes. Cero significa directorio ausente o sin JSON; `NaN` significa error de lectura. No representan la profundidad de RabbitMQ. El conteo recorre el directorio al recolectar métricas: para volúmenes muy grandes conviene sustituirlo por un snapshot periódico.

Las etiquetas comunes son `application` y `environment` (variable `APP_ENV`, por defecto `local`). No se agregan IDs, contactos, emails ni URLs libres a las etiquetas de negocio. Web conserva sus métricas técnicas y no duplica las operaciones medidas en los backends.

## Seguridad y configuración distribuida

`/actuator/prometheus` exige `Authorization: Bearer <OBS_METRICS_TOKEN>` incluso si `SEGURIDAD_HABILITADA=false`. Token vacío deniega el acceso. La cadena de seguridad técnica tiene prioridad sobre la de usuarios. `/actuator/health` es público sin detalles; el resto de Actuator no está permitido. No se expone `/env` ni `/configprops`.

El nuevo `spring.config.import` opcional busca `observabilidad/.env` desde la raíz o desde la carpeta del módulo. No reemplaza la carga de los `.env` existentes. Al ejecutar un JAR desde otra ubicación, proporcionar `OBS_METRICS_TOKEN` como variable de entorno. No necesita Keycloak para autorizar el scrape.

Por defecto Prometheus/Grafana solo publican sus puertos en loopback. Los targets usan `host.docker.internal`; Compose agrega `host-gateway` para Docker en Linux. Para desplegar servicios en otras máquinas, editar `prometheus/targets/local.yml` o agregar archivos `.yml` allí; ajustar IP/puerto y etiquetas `application/environment`. Distribuir el token mediante secretos/variables locales en cada host. Mantener igual el token del archivo `.runtime/metrics-token` que lee Prometheus. Para redes no confiables, configurar HTTPS en el scrape y en los servicios/proxy antes de transmitir el Bearer token. No publicar Prometheus sin control de acceso.

## Apagar

```powershell
docker compose -f observabilidad/docker-compose.yml down
```

Conserva métricas y configuración de Grafana en volúmenes. No apaga las aplicaciones, Keycloak ni sus bases: usar Ctrl+C en sus terminales y los comandos de apagado habituales del proyecto. Evitar `down -v` salvo que se quiera borrar el historial.

## Pruebas automatizadas

```powershell
mvn "-Dtest=SeguridadMetricasTest,MetricasOperacionesTest" "-Dsurefire.failIfNoSpecifiedTests=false" test
mvn test
```

La primera comprueba autorización, exportación Prometheus, etiquetas, salud y preservación del resultado/excepción al medir operaciones. La segunda es la regresión completa del repositorio y puede requerir Docker para Testcontainers.

## Integración con el resto del equipo

- Persona 2: logs centralizados (Loki + Alloy) y trazas distribuidas (Tempo) implementados; ver [LOGS-Y-TRAZAS.md](LOGS-Y-TRAZAS.md) y el dashboard `donatrack-logs-trazas`. Reutilizan `application/environment`; los IDs de trazas y usuarios no son etiquetas.
- Persona 3: sumar reglas de Prometheus, Alertmanager y el mecanismo de supervisión acordado. La métrica `up` y las bandejas ya están disponibles. Detectar caídas, readiness, alertar y reiniciar aplicaciones no queda implementado por esta carpeta.
- Persona 4: rate limiting implementado; ver [RATE-LIMITING.md](RATE-LIMITING.md) y el dashboard `donatrack-rate-limiting`.
- Persona 5: incorporar métricas de GraphQL/gRPC según la interfaz elegida. Acordar nombres antes de agregar paneles.

Agregar dashboards como otros JSON en `grafana/dashboards/`; no editar el dashboard solo desde la UI porque la fuente versionada es el archivo. Las configuraciones técnicas Java están en el paquete `observabilidad` de cada módulo; no se agregaron clases al dominio ni se modificaron los diagramas de clases.
