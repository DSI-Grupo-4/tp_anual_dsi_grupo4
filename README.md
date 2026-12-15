# Trabajo Práctico Anual Diseño de Sistemas de Información Grupo 4


## Integrantes:
- Annetta, Dante
- Basile, Bautista
- Bravo Arreyes, Matías
- Durruty, Tomás
- Farret, Felipe
- Fuentes, Agustina
- González, Paula Nicole
- Quenallata Cruz, Brandon Carlos

## Tree
<!-- TREE_START -->
```text
.
├── Dockerfile
├── GUIA-LEVANTAR-SERVICIOS.md
├── NOTIFICACIONES.md
├── PERSONA3-monitoreo-y-autorestart.md
├── PERSONA5-parte3.md
├── PERSONA5-parte4.md
├── PERSONA5-parte5.md
├── PERSONA5.md
├── README.md
├── assets_md
│   └── Diagrama_de_Despliegue_Inicial.png
├── cli.py
├── consigna
│   ├── DDS-TP-Anual-2026 (1).pdf
│   ├── Entrega Final TP Integrador DDS.pdf
│   ├── entrega4-requerimientos.md
│   └── entrega5-requerimientos.md
├── contrato-ubicacion-para-persona4.md
├── db
│   ├── README.md
│   ├── armar-script-completo.sh
│   ├── cargar-datos-prueba.ps1
│   ├── cargar-datos-prueba.py
│   ├── cargar-datos-prueba.sh
│   ├── datos-prueba-logistica.js
│   ├── datos-prueba.sql
│   └── donatrack-mysql.sql
├── decisiones-persona5-borrador-parte5.md
├── decisiones-persona5-borrador.md
├── decisiones.md
├── diagramas
│   ├── SERVICIOS.json
│   ├── arquitectura
│   │   ├── componentes.puml
│   │   └── img
│   ├── casos-de-uso
│   │   ├── casos-de-uso.puml
│   │   └── img
│   ├── ddc
│   │   ├── donaciones.puml
│   │   ├── img
│   │   ├── incentivos.puml
│   │   ├── logistica.puml
│   │   └── notificaciones.puml
│   └── der
│       ├── donaciones.txt
│       ├── incentivos.txt
│       ├── img
│       ├── logistica-documentos.puml
│       ├── logistica.puml
│       ├── notificaciones.txt
│       └── pdf
├── docker-compose.integration.yml
├── docs
│   ├── api
│   │   ├── README.md
│   │   ├── exportar-api.sh
│   │   ├── graphql
│   │   └── openapi
│   └── casos-de-prueba
│       ├── README.md
│       ├── armar-docx.py
│       └── casos-de-prueba.md
├── donatrack.ps1
├── donatrack.sh
├── endpoints.md
├── keycloak
│   ├── config
│   │   └── configurar-realm.sh
│   ├── import
│   │   └── donatrack-realm.json
│   └── themes
│       └── donatrack
├── mockups
│   ├── administrador
│   │   ├── asignar-donaciones-admin.png
│   │   ├── beneficiarias-admin.png
│   │   ├── dashboard-admin.png
│   │   ├── donantes-admin.png
│   │   ├── gestion-donaciones-admin.png
│   │   ├── reporte-y-estadisticas-admin.png
│   │   └── seguimiento-admin.png
│   ├── donante
│   │   ├── beneficiarios-donante.png
│   │   ├── dashboard-donante.png
│   │   ├── donaciones-donante.png
│   │   ├── incentivos-donante.png
│   │   └── seguimiento-donantes.png
│   ├── entidad-beneficiaria
│   │   ├── dashboard-beneficiaria.png
│   │   ├── donaciones-asignadas-beneficiaria.png
│   │   ├── necesidades-beneficiaria.png
│   │   └── seguimiento-beneficiaria.png
│   ├── login
│   │   ├── crear-cuenta-beneficiario.png
│   │   ├── crear-cuenta-donante.png
│   │   └── iniciar-sesion.png
│   └── principal.png
├── observabilidad
│   ├── LOGS-Y-TRAZAS.md
│   ├── RATE-LIMITING.md
│   ├── README.md
│   ├── VALIDACION.md
│   ├── alertmanager
│   │   └── alertmanager.yml
│   ├── alloy
│   │   └── config.alloy
│   ├── blackbox
│   │   └── blackbox.yml
│   ├── docker-compose.yml
│   ├── grafana
│   │   ├── dashboards
│   │   └── provisioning
│   ├── loki
│   │   └── loki.yaml
│   ├── preparar.ps1
│   ├── preparar.sh
│   ├── prometheus
│   │   ├── prometheus.yml
│   │   ├── pruebas
│   │   ├── reglas
│   │   └── targets
│   ├── tempo
│   │   └── tempo.yaml
│   └── verificar-logs-sensibles.sh
├── pom.xml
├── proxy
│   ├── Caddyfile
│   ├── README.md
│   └── docker-compose.yml
├── render.yaml
├── run-servicio.ps1
├── run-servicio.sh
├── run-servicios.ps1
├── run-servicios.sh
├── servicio-donaciones
│   ├── pom.xml
│   └── src
│       ├── data
│       ├── main
│       └── test
├── servicio-incentivos
│   ├── Makefile
│   ├── README.md
│   ├── credentials.env.example
│   ├── docker-compose.yml
│   ├── pom.xml
│   ├── src
│   │   ├── main
│   │   └── test
│   └── workflows
│       ├── Workflow-Ranking.json
│       ├── servicio-incentivos-difusion.json
│       ├── servicio-incentivos.json
│       └── servicio-insignias.json
├── servicio-logistica
│   ├── pom.xml
│   └── src
│       ├── main
│       └── test
├── servicio-notificaciones
│   ├── pom.xml
│   └── src
│       ├── main
│       └── test
├── servicio-web
│   ├── README.md
│   ├── herramientas
│   │   └── accesibilidad
│   ├── pom.xml
│   └── src
│       ├── main
│       └── test
├── stop-servicios.ps1
├── stop-servicios.sh
└── supervision
    ├── README.md
    ├── Supervisor.java
    ├── instalar.sh
    └── systemd
        └── donatrack-supervisor.service

68 directories, 112 files
```
<!-- TREE_END -->


## Diagrama de Despliegue inicial
![Diagrama de Despliegue Inicial](./assets_md/Diagrama_de_Despliegue_Inicial.png)

## Levantar el sistema en tu equipo

Para una VM nueva, [cargá los datos de prueba](db/README.md) antes del primer arranque. Logística se consume desde Render.

Un solo comando para los componentes locales (infraestructura, observabilidad, los
cuatro servicios y el supervisor):

```bash
./donatrack.sh up        # Linux / macOS
```

```powershell
.\donatrack.ps1 up       # Windows
```

También acepta una categoría (`infra`, `obs`, `core`, `super`) o componentes
sueltos, y tiene `down`, `status`, `logs` y `probar` (que tira un servicio para
verificar que el supervisor lo recupera). Los detalles, en
[`GUIA-LEVANTAR-SERVICIOS.md`](GUIA-LEVANTAR-SERVICIOS.md#lanzador-único-donatrack);
la supervisión, en [`supervision/README.md`](supervision/README.md); la
observabilidad, en [`observabilidad/README.md`](observabilidad/README.md).

## Despliegue
Servicio de Logística: https://tp-anual-dsi-grupo4-1.onrender.com

## Cliente web (Entrega 6)
El cliente liviano está en [`servicio-web`](servicio-web/README.md) (Spring Boot + Thymeleaf, puerto 8085). Consume las APIs REST de los servicios y se levanta junto con ellos con `run-servicios`. Su README explica cómo sumar pantallas, el sistema de diseño, el componente de mapa, el tema de login de Keycloak ([`keycloak/themes/donatrack`](keycloak/themes/donatrack)) y el trabajo pendiente de cada integrante.




## Pruebas rápidas con Swagger: categorías y segmentación

Desde PowerShell, en la raíz del proyecto:

```powershell
mvn test
.\run-servicios.ps1
```

Swagger: Donaciones `http://localhost:8080/swagger-ui.html`, Incentivos `http://localhost:8081/swagger-ui/index.html`, Notificaciones `http://localhost:8082/swagger-ui/index.html` y Logística `https://tp-anual-dsi-grupo4-1.onrender.com/swagger-ui/index.html`.

Los cuerpos de entrada tienen ejemplos completos en `@Schema`; los parámetros de URL también tienen ejemplos. Los IDs de ejemplo son `1`: reemplazarlos por los que devuelve cada alta. Las entidades se guardan en memoria y se pierden al reiniciar. Para probar eventos por cola debe estar RabbitMQ disponible; las pruebas Testcontainers se omiten si Docker no está disponible.

1. Crear un donante: `POST /api/donantes/humanos` o `/juridicos`. Guardar su ID.
2. Crear una entidad con dirección completa: `POST /api/entidades`. Guardar su ID.
3. Crear necesidades en `POST /api/entidades/{entidadId}/necesidades/extraordinarias` (SILLA/UNIDAD) y `/recurrentes` (ARROZ/KILOGRAMO). El ID de entidad se toma de la URL.
4. Crear la carga con `POST /api/donaciones`, cambiando `donanteId`. El ejemplo incluye sillas usadas y 2,5 kg de arroz, y genera dos donaciones. Duplicar el renglón de sillas con otra descripción/foto mantiene una sola donación de sillas que conserva ambos renglones.
5. Consultar `GET /api/donaciones/{id}` y `/{id}/candidatas`. Para simular un ítem sin registrarlo, usar `POST /api/asignaciones/candidatas` con el mismo formato que un ítem.
6. Editar en depósito con `PUT /api/donaciones/{id}` y `{ "items": [...] }`. El grupo debe compartir subcategoría, unidad, condición y vencimiento. No se permite editar después de asignar. La carga original y el historial se conservan.
7. Asignar con `POST /api/donaciones/{id}/asignar`. Peso y volumen corresponden al total del renglón, no a cada unidad; altura es la máxima del renglón. Deben estar completos antes de asignar.
8. Probar Logística mediante `POST /api/logistica/enviar-pendientes` con Logística levantada, luego planificar/iniciar/confirmar en sus endpoints y consumir eventos desde Donaciones. Para una prueba manual de estados, después de asignar usar PATCH `/{id}/estado` en orden: LISTA_PARA_ENTREGAR, EN_TRASLADO, ENTREGADA.
9. Al entregar se informa a Incentivos. Consultar sus métricas/misiones con el ID del donante. El endpoint de actividad también tiene un ejemplo independiente; ejecutarlo manualmente además de entregar registraría otra actividad.

Validaciones rápidas: `ALIMENTOS + SILLA`, una silla sin condición, arroz sin vencimiento, cantidad cero, media silla o una unidad incompatible devuelven 400. Una carga inválida no registra los renglones anteriores. Kilos y paquetes de un mismo alimento se segmentan por separado, sin conversiones implícitas. Fechas de vencimiento distintas y condiciones NUEVO/USADO también generan grupos separados. Los ejemplos de alimentos vencen en 2030; actualizar esa fecha si fuera necesario.

Para detener los servicios:

```powershell
.\stop-servicios.ps1
```

El diseño acordado y sus cambios están detallados en `decisiones.md`, D-016. El diagrama actualizado está en `diagramas/SERVICIOS.json` y el draw.io nativo en `diagramas/ddc/DONACIONES.drawio.xml`.


Para configurar RabbitMQ, destinatarios administradores y probar avisos desde Swagger, consultar [NOTIFICACIONES.md](NOTIFICACIONES.md). Incluye disparadores, reintentos, cambios de clases y limitaciones de persistencia y seguimiento.
