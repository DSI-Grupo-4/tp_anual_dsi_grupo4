# DonaTrack — Casos de prueba

Diseño de Sistemas de Información · UTN FRBA · Grupo 4 · 15 de diciembre de 2026

## Introducción

DonaTrack se verifica con **732 pruebas automatizadas en 143 clases**, que se ejecutan con
Maven en cada servicio. Este documento describe los casos de prueba funcionales que cubren
los requerimientos del enunciado y, para cada uno, indica qué prueba automatizada lo
verifica.

**Alcance.** Se cubren los cuatro servicios de dominio (Donaciones, Incentivos,
Notificaciones y Logística) y el cliente web, incluidos los requerimientos transversales de
seguridad, limitación de solicitudes y observabilidad.

**Niveles de prueba.**

- *Unitarias*: prueban el dominio y los servicios aislados, sin base de datos ni red. Por
  ejemplo, la máquina de estados de la donación o los algoritmos de asignación.
- *De integración*: levantan el contexto de Spring con la persistencia real. Usan H2 en
  memoria para los servicios con JPA, y MongoDB y RabbitMQ en contenedores
  (Testcontainers) para Logística y Notificaciones.
- *Web*: ejercitan los endpoints REST y las pantallas del cliente con MockMvc, incluidas
  las reglas de autorización por rol.

**Formato de cada caso.** Cada caso tiene un identificador (`CP-<servicio>-<número>`), el
requerimiento que verifica, el escenario, el resultado esperado y la clase de prueba
automatizada que lo comprueba. Todos los casos de este documento están automatizados y su
resultado es Aprobado en la última ejecución de la suite.

## Suite automatizada

La suite tiene 732 métodos de prueba. El cliente web y Donaciones concentran dos tercios,
porque son los módulos con más pantallas y reglas de negocio.

| Servicio | Clases de prueba | Métodos de prueba | Clases de integración o web | Infraestructura de prueba |
|---|---|---|---|---|
| Donaciones | 40 | 217 | 8 | JUnit 5, Mockito, MockMvc, H2 |
| Incentivos | 17 | 46 | 6 | JUnit 5, Mockito, MockMvc, H2 |
| Notificaciones | 12 | 39 | 3 | JUnit 5, Mockito, H2, RabbitMQ (Testcontainers) |
| Logística | 30 | 155 | 8 | JUnit 5, Mockito, MockMvc, MongoDB (Testcontainers) |
| Cliente web | 44 | 275 | 18 | JUnit 5, Mockito, MockMvc |
| **Total** | **143** | **732** | **43** | |

Los métodos parametrizados (`@ParameterizedTest`) se cuentan una vez, aunque se ejecuten
con varios valores.

**Cómo ejecutarla.** Desde la raíz del repositorio:

```
# toda la suite
mvn verify

# un servicio
mvn -pl servicio-logistica -am test

# una clase de prueba
mvn -pl servicio-donaciones -am test -Dtest=DonacionTest
```

Las pruebas de Logística y Notificaciones que usan Testcontainers necesitan Docker en
ejecución. Las demás no requieren servicios externos: no hace falta levantar MySQL,
Keycloak ni los otros servicios.

<div class="salto"></div>

## Servicio de Donaciones

Los 27 casos cubren donantes, entidades beneficiarias, necesidades, la carga y la
trazabilidad de donaciones, la asignación, el autorregistro de cuentas y la integración con
Incentivos y Logística, incluido el broker que elige el proveedor logístico.

| ID | Requerimiento | Escenario | Resultado esperado | Prueba automatizada |
|---|---|---|---|---|
| CP-DON-01 | Alta de donantes | Se da de alta una persona humana sin email. | Se rechaza el alta: el email es obligatorio. | `DonanteServiceTest` |
| CP-DON-02 | Representantes de donantes | Se agrega un representante a una persona humana y un segundo representante a una persona jurídica. | Ambos se rechazan: la humana no admite representantes y la jurídica admite uno solo. | `DonanteTest` |
| CP-DON-03 | Importación masiva por CSV | Se importa un CSV con un donante cuyo email ya existe y otro nuevo. | El existente se actualiza, el nuevo se crea y los IDs siguen la misma secuencia que el alta manual. | `GestorDonantesTest` |
| CP-DON-04 | Importación masiva por CSV | Se importa un CSV con una fila inválida. | No se registra ningún donante: no hay altas parciales. | `DonanteServiceTest` |
| CP-DON-05 | Importación masiva por CSV | Se importa un archivo de más de 10.000 filas. | Se importan todas sin llamar a servicios externos. | `AdministracionPersistenciaTest` |
| CP-DON-06 | Baja de donantes | Se da de baja un donante con donaciones registradas y luego se lo reactiva. | La baja es lógica (queda inactivo, no se borra) y la reactivación lo habilita de nuevo. | `GestorDonantesTest` |
| CP-DON-07 | Notificación por inactividad | Un donante pasa más de 20 días sin actividad. | Se lo notifica una sola vez; no vuelve a notificarse hasta que registre actividad nueva. Un donante recién creado no se notifica. | `DonanteTest` |
| CP-DON-08 | Entidades beneficiarias | Se agregan representantes a una entidad, se la da de baja con donaciones en curso y se la reactiva. | Admite varios representantes sin límite, la baja es lógica y no se bloquea, y la reactivación la habilita. | `EntidadBeneficiariaTest`, `EntidadBeneficiariaServiceTest` |
| CP-DON-09 | Necesidades recurrentes | Vence el período de una necesidad recurrente. | La cantidad recibida se reinicia para el período nuevo. | `NecesidadRecurrenteTest` |
| CP-DON-10 | Gestión de necesidades | Se elimina una necesidad que ya tiene una donación asignada, o desde una entidad que no es la dueña. | Se rechaza en ambos casos y la necesidad se conserva. | `NecesidadServiceTest` |
| CP-DON-11 | Carga y segmentación | Se carga una solicitud con ítems nuevos y usados, con distintas unidades y vencimientos. | Se genera una donación por cada grupo homogéneo, sin perder fotos, descripciones ni el origen. | `SolicitudDonacionTest`, `DonacionServiceTest` |
| CP-DON-12 | Carga y segmentación | Se carga una solicitud con un ítem inválido (por ejemplo, sin condición). | Se rechaza toda la carga y no se registra ninguna donación. | `FlujoDonacionesTest` |
| CP-DON-13 | Trazabilidad de estados | Se registra una donación y se la avanza por todos sus estados. | Nace "En depósito" con historial inicial, acepta la secuencia completa y rechaza una transición que saltea pasos. | `DonacionTest` |
| CP-DON-14 | Trazabilidad de estados | Se marca una donación como "Entrega fallida" sin justificación y luego con justificación. | Sin justificación se rechaza; con justificación se registra y la donación puede volver al depósito. | `DonacionTest` |
| CP-DON-15 | Trazabilidad de estados | Una donación en depósito vence. | Solo puede pasar a "Vencida". | `DonacionTest` |
| CP-DON-16 | Asignación: compatibilidad semántica | Se ejecuta el algoritmo para una donación de una subcategoría y unidad dadas. | Propone solo entidades con necesidades pendientes de esa subcategoría en la misma unidad. | `CompatibilidadSemanticaTest` |
| CP-DON-17 | Asignación: prioridad a subatendidos | Se ejecuta el algoritmo con entidades que recibieron distintas cantidades en el último trimestre. | Prioriza a la que recibió menos, sin contar donaciones que no llegaron a entregarse. | `PrioridadSubatendidosTest` |
| CP-DON-18 | Confirmación de la asignación | Se confirma una asignación sin haber ejecutado los algoritmos, o hacia una entidad que no fue propuesta. | Se rechaza en ambos casos. | `DonacionServiceTest` |
| CP-DON-19 | Satisfacción de necesidades | Se asigna una donación a una necesidad y luego la entrega se confirma o falla. | La necesidad se vincula al asignar, pero se acredita solo al confirmar la entrega. Una entrega fallida nunca la acredita. | `DonacionServiceTest` |
| CP-DON-20 | Integración con Incentivos | Una donación pasa a "Entregada" con el servicio de Incentivos apagado. | La actividad queda pendiente y se reenvía cuando el servicio vuelve, sin bloquear la operación. | `DonacionServiceTest`, `IncentivosClientTest` |
| CP-DON-21 | Integración con Logística | Falla el procesamiento de un evento recibido de Logística. | El evento no se confirma y se reintenta en la consulta siguiente. | `EventosLogisticaSchedulerTest` |
| CP-DON-22 | Portal del donante | Un donante consulta sus donaciones y el detalle de una donación de otro donante. | Ve solo las propias; la ajena responde como inexistente (404). | `DonacionesDelDonanteControllerTest` |
| CP-DON-23 | API GraphQL | Se consultan `donaciones` y `misDonaciones` con tokens de distintos roles, y se configura el presupuesto de costo de las consultas. | Solo ADMIN consulta `donaciones`; `misDonaciones` usa el donante del token y no acepta uno indicado por el cliente. El presupuesto de costo es obligatorio: sin él la aplicación no arranca. | `DonacionesGraphqlControllerTest`, `GraphqlAutorizacionTest`, `CostoGraphqlConfigTest` |
| CP-DON-24 | Broker de integración con Logística | Con la estrategia FAILOVER falla el proveedor propio; con ROUND_ROBIN se envían tres lotes seguidos. | FAILOVER envía el lote al proveedor alternativo. ROUND_ROBIN alterna propio, alternativo y propio. Si fallan todos los proveedores se informa el error. | `LogisticaBrokerTest` |
| CP-DON-25 | Broker de integración con Logística | Los dos proveedores publican eventos y uno de ellos no responde al consultarlos. | Se leen los eventos del que responde y cada evento se confirma en el proveedor que lo publicó. La ubicación de los camiones se consulta solo al proveedor propio. | `LogisticaBrokerTest` |
| CP-DON-26 | Autorregistro de cuentas | Una persona entra por primera vez con su cuenta de Keycloak y reclama su donante o su entidad; después lo intenta alguien cuyo correo ya pertenece a otro registro. | El registro se vincula por el correo verificado del token, la organización queda con un solo representante, y no se crean duplicados ni se pisa el correo de un registro ajeno. | `RegistroCuentaServiceTest` |
| CP-DON-27 | Catálogo público de entidades | Se consulta el catálogo público de entidades beneficiarias y la ficha de una de ellas. | El listado omite las inactivas, la ficha no expone la calle ni los representantes, y las necesidades que se muestran son solo las abiertas de una entidad activa. | `CatalogoEntidadesTest` |

<div class="salto"></div>

## Servicio de Incentivos

Los 9 casos cubren el catálogo de misiones, el perfil y el progreso de cada donante, las
insignias y el ranking mensual.

| ID | Requerimiento | Escenario | Resultado esperado | Prueba automatizada |
|---|---|---|---|---|
| CP-INC-01 | Catálogo de misiones | Se carga el catálogo de misiones del sistema. | Hay 3 categorías en orden, con 5 misiones cada una, construidas solo con los 4 tipos de misión del enunciado. La dificultad escala entre categorías y no hay insignias repetidas. | `GestorMisionesTest` |
| CP-INC-02 | Perfil del donante | Donaciones da de alta un donante y luego vuelve a enviar su perfil con datos nuevos. | El perfil nace con las misiones iniciales y sin donaciones sumadas; el segundo envío actualiza los datos sin duplicarlo. | `PerfilDonanteTest` |
| CP-INC-03 | Perfil del donante | Se consulta un donante cargado en Donaciones antes de que existiera su perfil, y otro con un ID inexistente. | El primero se recupera desde Donaciones; para el segundo no se inventa un perfil. | `PerfilDonanteTest` |
| CP-INC-04 | Progreso de misiones | Se registran donaciones con cantidades decimales cerca del umbral de una misión. | El progreso no se trunca y la misión no se completa antes de alcanzar el umbral. | `CantidadDecimalTest` |
| CP-INC-05 | Registro de actividad | Llegan el alta y la entrega de una misma donación. | Los bienes no se cuentan dos veces y el contacto del donante se actualiza. | `ActividadIdentificadaTest` |
| CP-INC-06 | Insignias | Un donante oculta una insignia obtenida y luego la vuelve a mostrar. | La insignia sigue en "obtenidas" mientras está oculta y puede volver a mostrarse. Cada misión informa su meta y qué falta para cumplirla. | `InsigniasObtenidasTest` |
| CP-INC-07 | Ranking mensual | Un donante completa una misión durante el mes en curso. | Aparece en el ranking en curso con su nombre. | `RankingEnCursoTest` |
| CP-INC-08 | Ranking mensual | Se cierra el mes. | Se guarda el ranking y solo se conserva la actividad de los donantes que entraron al top 3. | `HistorialRankingPersistenciaTest` |
| CP-INC-09 | Persistencia y envío de avisos | Se guarda el progreso de un donante, y falla el envío de un aviso a la cola de notificaciones. | El progreso se recupera igual desde la base. El aviso queda pendiente, se reenvía tras un reinicio y un duplicado no genera otra entrada. | `IncentivosPersistenciaTest`, `BandejaNotificacionesTest` |

<div class="salto"></div>

## Servicio de Notificaciones

Los 7 casos cubren la integración asincrónica por cola de mensajes, el envío por cada medio
y la garantía de que un mismo evento no se notifique dos veces.

| ID | Requerimiento | Escenario | Resultado esperado | Prueba automatizada |
|---|---|---|---|---|
| CP-NOT-01 | Integración por cola de mensajes | Un servicio publica una solicitud de notificación en RabbitMQ. | El consumidor de Notificaciones la recibe y la delega al servicio de envío. | `RabbitNotificacionesIntegrationTest`, `NotificacionSolicitadaConsumerTest` |
| CP-NOT-02 | Envío sin duplicados | Llega por segunda vez un evento que ya se notificó por los tres medios. | No se reenvía. | `NotificacionServiceTest` |
| CP-NOT-03 | Reintentos | Falla el envío de una notificación. | Se registra el fallo y el reintento actualiza la misma fila, sin crear otra notificación. | `NotificacionServiceTest` |
| CP-NOT-04 | Persistencia | Se intenta guardar dos notificaciones del mismo evento y servicio de origen. | La base lo impide; la notificación guardada se recupera completa. | `NotificacionPersistenciaTest` |
| CP-NOT-05 | Envío por SMS y WhatsApp | Se envía a números en distintos formatos: sin código de país, con prefijo 00 o con el formato del CSV. | Todos se normalizan a E.164; sin código de país se asume Argentina. | `TwilioClienteTest` |
| CP-NOT-06 | Envío por SMS y WhatsApp | Se intenta enviar sin credenciales de Twilio, o con credenciales pero sin número de SMS configurado. | El canal queda deshabilitado y no se intenta el envío. | `TwilioClienteTest` |
| CP-NOT-07 | Contenido de los avisos | Se notifican el inicio de ruta, la entrega confirmada y la entrega fallida de una donación. | El inicio llega a la entidad y al donante con el enlace de seguimiento. La confirmación incluye el comprobante con fecha, hora y patente del camión. El fallo se envía además a las personas administradoras. | `RabbitPublicadorEventosTest` (Donaciones) |

<div class="salto"></div>

## Servicio de Logística

Los 19 casos cubren la recepción de lotes, la planificación propia y la externa por URL de
callback, el ciclo de vida de las rutas, la confirmación de entregas con fotos, la
ubicación de los camiones, el seguimiento y la API pública de entregas.

| ID | Requerimiento | Escenario | Resultado esperado | Prueba automatizada |
|---|---|---|---|---|
| CP-LOG-01 | Recepción de lotes | Donaciones envía un lote de más de 100 donaciones. | Se rechaza: cada lote admite como máximo 100. | `LoteServiceTest` |
| CP-LOG-02 | Recepción de lotes | Se recibe dos veces la misma donación, y una donación cuya entrega ya está en curso. | Se crea una sola entrega por donación; la que está en curso no se modifica. | `LoteServiceTest` |
| CP-LOG-03 | Planificación de rutas | Se planifican paradas que entran juntas en un camión y otras que juntas lo exceden. | Las primeras quedan en la misma ruta; las segundas se reparten entre dos camiones. | `PlanificacionPropiaTest` |
| CP-LOG-04 | Inicio de ruta | Se planifica una ruta y el chofer la inicia. | Al planificarla el camión queda comprometido; al iniciarla pasa a "En ruta" y sus entregas a "En traslado", y la respuesta incluye el enlace de seguimiento. | `RutaTest`, `RutaControllerTest` |
| CP-LOG-05 | Recepción de la entrega | La entidad destinataria confirma una entrega en traslado con fotos. | Las entregas se marcan como entregadas, cada una guarda sus fotos y se genera un evento por entrega con fecha, hora y camión. | `ConfirmacionDeEntregasTest`, `RecepcionServiceTest`, `RutaControllerTest` |
| CP-LOG-06 | Recepción de la entrega | Se confirma una entrega antes de iniciar la ruta, o se confirma dos veces. | Ambas responden 409 y no guardan fotos ni generan eventos. | `ConfirmacionDeEntregasTest` |
| CP-LOG-07 | Recepción de la entrega | Una entidad intenta confirmar la entrega de otra entidad de la misma parada. | Se rechaza; solo se confirman las entregas propias. | `ConfirmacionDeEntregasTest`, `RecepcionServiceTest` |
| CP-LOG-08 | Fin de ruta | Se resuelve la última parada pendiente de una ruta. | La ruta finaliza y el camión queda libre. Si quedan paradas pendientes, la ruta sigue en curso. | `RecepcionServiceTest`, `ParadaControllerResolucionTest` |
| CP-LOG-09 | Entrega no satisfactoria | Se registra una parada como no recibida o con un incidente, con y sin motivo. | Sin motivo se rechaza y no cambia nada; con motivo se marcan solo las entregas que seguían en traslado y se generan sus eventos. | `ResolucionDeParadaTest`, `ParadaControllerResolucionTest` |
| CP-LOG-10 | Replanificación | Se reingresa al depósito una entrega no recibida, una fallida y una entregada. | Las dos primeras vuelven al depósito y quedan replanificables; la entregada no puede reingresar. | `EntregaTest` |
| CP-LOG-11 | Fotos de entrega | Se suben una imagen válida, un archivo disfrazado de imagen y una foto mayor al máximo. | La válida devuelve 201 con su URL. El archivo disfrazado se rechaza por su contenido y la foto grande responde 413. Solo se aceptan JPEG, PNG y WebP. | `FotoServiceTest`, `FotoControllerTest` |
| CP-LOG-12 | Fotos de entrega | Se confirma una recepción con una foto subida por otra cuenta o ya asociada a otra entrega. | Responde 403 y no confirma nada; una foto ya usada no se reutiliza. | `ControlDeFotosTest`, `ConfirmacionConFotosPropiasTest` |
| CP-LOG-13 | Monitoreo de camiones | El chofer informa coordenadas válidas, coordenadas inexistentes y la ubicación de un camión que no existe. | La válida se guarda con la hora del servidor y reemplaza a la anterior. Las coordenadas inexistentes se rechazan y el camión inexistente responde 404. | `CamionUbicacionTest`, `UbicacionCamionServiceTest` |
| CP-LOG-14 | Seguimiento | Una entidad consulta sus envíos en una ruta con paradas de varias entidades. | Ve su parada y el camión, pero no las paradas ni las direcciones de las otras entidades. | `ConsultaSeguimientoTest` |
| CP-LOG-15 | Simulación de recorrido | Se simula un paso del recorrido de una ruta en curso y de una que no está en curso. | En la ruta en curso el camión avanza hacia la próxima parada con entregas en traslado y la ubicación queda marcada como simulada; la otra se rechaza. | `SimuladorRutaServiceTest` |
| CP-LOG-16 | Persistencia en MongoDB | Se guarda una ruta con paradas y entregas, y una foto en GridFS. | Ambas se recuperan iguales, con el tipo de la foto; los IDs son enteros consecutivos por colección. | `RutaPersistenciaTest`, `FotoGridFsIntegracionTest` |
| CP-LOG-17 | Callback del planificador externo | El planificador externo informa por la URL de callback un plan con dos paradas para un camión. | Se registra la ruta con sus paradas, las entregas quedan asignadas al camión, el camión queda comprometido y se emite un evento RUTA_PLANIFICADA por entrega. | `PlanExternoServiceTest`, `PlanificadorCallbackControllerTest` |
| CP-LOG-18 | Callback del planificador externo | El plan trae una entrega no disponible en su última ruta, una entrega repetida o una ruta sin camión. | Responde 409, 400 y 400 respectivamente, y no se registra ninguna ruta del plan. | `PlanExternoServiceTest`, `PlanificadorCallbackControllerTest` |
| CP-LOG-19 | API pública de entregas | Se consultan las entregas públicas para la galería y para el mapa, y se pide un límite fuera de rango. | La galería trae solo las entregadas con al menos una foto segura, de la más reciente a la más antigua; el mapa incluye más de cien entregas aunque no tengan foto y expone coordenadas solo si la dirección las tiene; el límite fuera de rango se rechaza. | `ConsultaEntregasPublicasTest` |

<div class="salto"></div>

## Cliente web, seguridad y observabilidad

Los 18 casos del cliente web cubren el acceso por rol, las páginas públicas y los portales
de cada perfil. Los 7 casos transversales se verifican con las mismas pruebas en cada
servicio.

### Cliente web

| ID | Requerimiento | Escenario | Resultado esperado | Prueba automatizada |
|---|---|---|---|---|
| CP-WEB-01 | Autenticación | Un usuario anónimo entra a una zona privada y a una página pública; un usuario con sesión cierra sesión. | La zona privada redirige al login de Keycloak y la página pública sigue abierta. El cierre de sesión borra la cookie. Al volver del login se conserva la página privada que se había pedido. | `AccesoWebTest`, `AlIngresarTest` |
| CP-WEB-02 | Autorización por rol | Un usuario con un rol entra a la zona de otro rol. | Responde 403. Solo se toman los tres roles del realm de DonaTrack. | `AccesoWebTest`, `RolesKeycloakTest` |
| CP-WEB-03 | Portada pública | Se abre la portada con entregas del último mes. | Muestra el propósito, las cifras, las donaciones destacadas y los tres accesos que pide el enunciado. Las destacadas no muestran datos de quien donó. | `PaginasPublicasWebTest`, `FuentePublicaApisTest` |
| CP-WEB-04 | Administración de donantes y entidades | Se envía un formulario de alta inválido, y otro que el backend rechaza. | El inválido conserva los datos y no llama a la API; el rechazo del backend se muestra sin borrar el formulario. | `AdministracionWebTest` |
| CP-WEB-05 | Asignación desde la administración | Se consultan las candidatas de una donación y luego se ejecutan los algoritmos. | Consultar no ejecuta nada; ejecutar corre los algoritmos y muestra las tres listas de candidatas. | `AdministracionWebTest` |
| CP-WEB-06 | Portal del donante: donaciones | Un donante filtra sus donaciones y abre una donación ajena. | Ve sus donaciones con filtros y paginación; la ajena responde 404. | `MisDonacionesWebTest` |
| CP-WEB-07 | Portal del donante: incentivos | Una persona humana y una jurídica entran a la sección de incentivos. | La humana ve su categoría, misiones e insignias; la jurídica no puede entrar. | `IncentivosDonanteWebTest` |
| CP-WEB-08 | Portal del donante: seguimiento | Un donante con donaciones en traslado abre el seguimiento. | Ve solo los camiones que llevan sus donaciones, sin contar las ajenas. | `SeguimientoDonanteWebTest`, `MarcadoresSeguimientoTest` |
| CP-WEB-09 | Portal de la entidad: necesidades | Una entidad crea una necesidad y trata de editar una de otra entidad. | La creación llega a Donaciones y vuelve a la lista con un aviso; la ajena da "no encontrada". | `BeneficiariaWebTest` |
| CP-WEB-10 | Portal de la entidad: recepción | Una entidad confirma una recepción con más de 5 fotos, y otra intenta confirmar una ruta ajena. | Ambas se rechazan; la parada que se confirma es siempre la de la entidad del usuario. | `RecepcionWebTest` |
| CP-WEB-11 | Logística desde la administración | Se da de alta un camión con datos inválidos y otro con datos válidos. | El inválido vuelve al formulario sin llamar a Logística; el válido normaliza la patente y se crea. | `LogisticaWebTest` |
| CP-WEB-12 | Manejo de errores | Un servicio no responde, devuelve 404, devuelve 429 o falla con un error inesperado. | Se muestran las páginas 503 con reintento, 404, 429 con el tiempo de espera y 500 sin detalles técnicos. | `PaginasErrorWebTest`, `ManejoErroresApiTest` |
| CP-WEB-13 | Galería pública de entregas | Se abre la galería con entregas con foto, y luego sin ninguna y con Logística caída. | Muestra una tarjeta por foto segura, ordenada y paginada, con los botones deshabilitados en los extremos; la galería vacía lo explica y la caída de Logística lleva a la página 503. | `PaginasPublicasWebTest`, `FuentePublicaApisTest` |
| CP-WEB-14 | Mapa público de entregas | Se abre el mapa con entregas con coordenadas, sin ninguna coordenada y con Logística caída. | Con coordenadas pone un marcador por entrega con el nombre de la entidad, escapado y también como lista; sin coordenadas el mapa queda vacío con un aviso, y la caída del servicio se distingue de la falta de coordenadas. | `MapaWebTest`, `MapaPublicoApisTest` |
| CP-WEB-15 | Autorregistro desde la web | Una persona sin cuenta entra a la página de registro y luego completa el alta en Keycloak. | La página explica el proceso y lleva al registro configurado; las pantallas de Keycloak usan los mismos estilos que el cliente web. | `PaginasPublicasWebTest`, `TemaKeycloakTest` |
| CP-WEB-16 | Portal del donante: panel | Un donante entra a su panel, con y sin donaciones, y con Incentivos caído. | Muestra el resumen de donaciones e incentivos con enlace al detalle; sin donaciones muestra el estado vacío sin pedir la lista, con Incentivos caído muestra un aviso, y una persona jurídica no ve incentivos. | `PanelDonanteWebTest` |
| CP-WEB-17 | Portal del donante: entidades | Un donante busca entidades beneficiarias y abre la ficha de una, de una inactiva y de una inexistente. | Lista solo las activas, ordenadas y sin datos de contacto, busca sin importar tildes ni mayúsculas, pagina de a doce, y la inactiva o inexistente da 404. | `EntidadesDonanteWebTest` |
| CP-WEB-18 | Reportes y estadísticas | La administración abre los reportes con ranking en curso e historial, sin datos, y con Incentivos caído. | Muestra las estadísticas, los primeros diez del ranking en curso y el historial con el mes correcto; sin datos muestra estados vacíos y con Incentivos caído, un aviso. | `ReportesAdminWebTest`, `GraficoEvolucionTest` |

<div class="salto"></div>

### Seguridad, límites y observabilidad

| ID | Requerimiento | Escenario | Resultado esperado | Prueba automatizada |
|---|---|---|---|---|
| CP-TRV-01 | Tokens y roles en las APIs | Llega un token de Keycloak con roles de otros clientes, y un token de un donante que carga una donación a nombre de otro. | Solo se toman los roles de DonaTrack; el donante solo puede cargar donaciones a su nombre. | `UsuarioTokenTest` (Donaciones) |
| CP-TRV-02 | Limitación de solicitudes | Un usuario supera su cupo de solicitudes. | Responde 429 con `Retry-After` y se cuenta el rechazo. Otro usuario conserva su cupo, lectura y escritura tienen cupos separados, y al recuperar cupo se vuelve a aceptar. | `LimiteSolicitudesFilterTest` (en los cinco módulos) |
| CP-TRV-03 | Limitación de solicitudes | Llegan solicitudes simultáneas del mismo usuario mientras se limpian los cupos. | Comparten el mismo cupo y no se duplica. | `LimitadorSolicitudesTest` |
| CP-TRV-04 | Protección de métricas | Se consulta el endpoint de métricas sin token y el de salud. | Las métricas requieren token; solo la salud es pública. | `SeguridadMetricasTest` (en los cinco módulos) |
| CP-TRV-05 | Datos sensibles en logs | Se registra en el log un email, un teléfono y un token. | El email conserva solo el dominio, el teléfono solo sus dos últimos dígitos y el token se oculta. | `DatosSensiblesTest` |
| CP-TRV-06 | Trazas distribuidas | Se atiende una solicitud y se ejecuta una tarea asincrónica que falla. | La respuesta incluye el ID de traza; la tarea retoma la traza original y marca el error. | `TrazaEnRespuestaFilterTest`, `ContextoTrazaTest` |
| CP-TRV-07 | Métricas de operaciones | Se ejecuta una operación de negocio que termina bien y otra que lanza una excepción. | Se cuentan el éxito y el error sin cambiar el resultado devuelto ni la excepción propagada. | `MetricasOperacionesTest` (en los cinco módulos) |

<div class="salto"></div>

## Matriz de trazabilidad

Cada requerimiento del enunciado, agrupado por entrega, con los casos de prueba que lo
verifican.

| Entrega | Requerimiento | Casos de prueba |
|---|---|---|
| 1 | Gestión de donantes humanos y jurídicos | CP-DON-01, CP-DON-02, CP-DON-06 |
| 1 | Importación masiva de donantes por CSV | CP-DON-03, CP-DON-04, CP-DON-05 |
| 1 | Entidades beneficiarias y necesidades | CP-DON-08, CP-DON-09, CP-DON-10 |
| 1 | Carga y segmentación de donaciones | CP-DON-11, CP-DON-12 |
| 2 | Trazabilidad de los estados de la donación | CP-DON-13, CP-DON-14, CP-DON-15 |
| 2 | Asignación de donaciones a entidades | CP-DON-16, CP-DON-17, CP-DON-18, CP-DON-19, CP-WEB-05 |
| 2 | Notificación por inactividad del donante | CP-DON-07 |
| 2 | Misiones, insignias y ranking de donantes | CP-INC-01 a CP-INC-08, CP-DON-20 |
| 2 | Envío de notificaciones por distintos medios | CP-NOT-02, CP-NOT-05, CP-NOT-06, CP-NOT-07 |
| 2 y 3 | Exposición REST de los servicios | CP-DON-22, CP-LOG-04, CP-LOG-11, CP-LOG-13 |
| 3 | Recepción de lotes de a 100 donaciones | CP-LOG-01, CP-LOG-02 |
| 3 | Planificación e inicio de rutas | CP-LOG-03, CP-LOG-04 |
| 3 | Recepción de la entrega por la entidad | CP-LOG-05, CP-LOG-06, CP-LOG-07, CP-LOG-08, CP-LOG-12 |
| 3 | Entrega no satisfactoria y replanificación | CP-LOG-09, CP-LOG-10, CP-DON-21 |
| 3 | Monitoreo de camiones en tiempo real | CP-LOG-13, CP-LOG-14, CP-LOG-15 |
| 3 | Planificación externa con URL de callback | CP-LOG-17, CP-LOG-18 |
| 4 | Broker de integración con Logística | CP-DON-24, CP-DON-25 |
| 4 | Cola de mensajes para notificaciones | CP-NOT-01, CP-NOT-03, CP-INC-09 |
| 5 | Persistencia relacional y documental | CP-DON-05, CP-INC-09, CP-NOT-04, CP-LOG-16 |
| 6 | Cliente web desacoplado y autenticación | CP-WEB-01 a CP-WEB-12 |
| 6 y 7 | Autorización en las APIs | CP-DON-22, CP-DON-23, CP-LOG-07, CP-LOG-12, CP-TRV-01 |
| 7 | Limitación de solicitudes | CP-TRV-02, CP-TRV-03 |
| 7 | Observabilidad: métricas, logs y trazas | CP-TRV-04, CP-TRV-05, CP-TRV-06, CP-TRV-07 |
| 7 | Acceso público: portada, galería y mapa | CP-WEB-03, CP-WEB-13, CP-WEB-14, CP-LOG-19, CP-DON-27 |
| 7 | Autorregistro de donantes y entidades | CP-DON-26, CP-WEB-15 |
| 7 | Portales de donante y administración | CP-WEB-16, CP-WEB-17, CP-WEB-18 |
| Adicional | API GraphQL | CP-DON-23 |
