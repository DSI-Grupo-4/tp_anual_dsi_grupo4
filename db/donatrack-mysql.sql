-- =====================================================================
-- DonaTrack - Script completo de base de datos (MySQL 8)
--
-- Crea las bases incentivos, donaciones y notificaciones con todas sus
-- tablas y carga los datos de prueba. Se ejecuta sobre un servidor MySQL
-- sin esas bases (por ejemplo, un contenedor recién creado):
--
--   mysql -u root -p < db/donatrack-mysql.sql
--
-- Archivo generado por db/armar-script-completo.sh a partir de:
--   servicio-incentivos/src/main/resources/db/incentivos.sql
--   servicio-donaciones/src/main/resources/db/donaciones.sql
--   servicio-notificaciones/src/main/resources/db/notificaciones.sql
--   db/datos-prueba.sql
-- No editarlo a mano.
--
-- El Servicio de Logística usa MongoDB: sus datos de prueba están en
-- db/datos-prueba-logistica.js.
-- =====================================================================


-- ---------------------------------------------------------------------
-- Origen: servicio-incentivos/src/main/resources/db/incentivos.sql
-- ---------------------------------------------------------------------

-- =====================================================================
-- DonaTrack - Servicio de Incentivos - esquema físico (MySQL 8)
-- Generado a partir de diagramas/der/incentivos.txt (con el agregado real
-- de datos_donacion.donacion_id, que faltaba en el DER -- ver D-028).
-- Se monta en docker-entrypoint-initdb.d/: solo corre una vez, cuando el
-- volumen de MySQL se crea desde cero (ver docker-compose.integration.yml).
-- spring.jpa.hibernate.ddl-auto=validate: Hibernate valida que las
-- entidades coincidan con este esquema, no lo crea ni lo modifica.
--
-- progreso_asociado <-> progreso_mision (vía progreso_categoria) es una
-- referencia circular real (ProgresoAsociado.misionActual). Se resuelve
-- creando progreso_asociado sin esa FK y agregándola recién al final,
-- cuando progreso_mision ya existe.
-- =====================================================================

CREATE DATABASE IF NOT EXISTS incentivos;
USE incentivos;

-- ---------------------------------------------------------------------
-- Catálogo (GestorMisiones.catalogoCategorias)
-- ---------------------------------------------------------------------

CREATE TABLE categoria (
  id_categoria INT NOT NULL AUTO_INCREMENT,
  nombre       VARCHAR(50) NOT NULL,
  orden        INT NOT NULL,
  PRIMARY KEY (id_categoria),
  UNIQUE KEY uk_categoria_nombre (nombre),
  UNIQUE KEY uk_categoria_orden (orden)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE insignia (
  id_insignia INT NOT NULL AUTO_INCREMENT,
  nombre      VARCHAR(100) NOT NULL,
  imagen_url  VARCHAR(500) NOT NULL,
  PRIMARY KEY (id_insignia),
  UNIQUE KEY uk_insignia_nombre (nombre)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE mision (
  id_mision     INT NOT NULL AUTO_INCREMENT,
  id_categoria  INT NOT NULL,
  orden         INT NOT NULL,
  nombre_mision VARCHAR(100) NOT NULL,
  id_insignia   INT NOT NULL,
  PRIMARY KEY (id_mision),
  UNIQUE KEY uk_mision_nombre (nombre_mision),
  UNIQUE KEY uk_mision_insignia (id_insignia),
  UNIQUE KEY uk_mision_categoria_orden (id_categoria, orden),
  CONSTRAINT fk_mision_categoria FOREIGN KEY (id_categoria) REFERENCES categoria (id_categoria),
  CONSTRAINT fk_mision_insignia FOREIGN KEY (id_insignia) REFERENCES insignia (id_insignia)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Herencia JOINED: una fila en mision + una fila en la subtabla correspondiente.
CREATE TABLE mision_racha (
  id_mision        INT NOT NULL,
  meses_requeridos INT NOT NULL,
  PRIMARY KEY (id_mision),
  CONSTRAINT fk_mision_racha_mision FOREIGN KEY (id_mision) REFERENCES mision (id_mision) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE mision_completitud (
  id_mision             INT NOT NULL,
  categorias_requeridas INT NOT NULL,
  PRIMARY KEY (id_mision),
  CONSTRAINT fk_mision_completitud_mision FOREIGN KEY (id_mision) REFERENCES mision (id_mision) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE mision_habil_donador (
  id_mision                 INT NOT NULL,
  cantidad_bienes_requerida INT NOT NULL,
  PRIMARY KEY (id_mision),
  CONSTRAINT fk_mision_habil_donador_mision FOREIGN KEY (id_mision) REFERENCES mision (id_mision) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE mision_donaciones_exitosas (
  id_mision             INT NOT NULL,
  donaciones_requeridas INT NOT NULL,
  PRIMARY KEY (id_mision),
  CONSTRAINT fk_mision_donaciones_exitosas_mision FOREIGN KEY (id_mision) REFERENCES mision (id_mision) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ---------------------------------------------------------------------
-- Progreso (referencia circular progreso_asociado <-> progreso_mision,
-- resuelta al final de este script -- ver cabecera)
-- ---------------------------------------------------------------------

CREATE TABLE progreso_asociado (
  id_progreso_asociado      INT NOT NULL AUTO_INCREMENT,
  indice_mision_actual      INT NOT NULL DEFAULT 0,
  id_progreso_mision_actual INT NULL,
  PRIMARY KEY (id_progreso_asociado)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE progreso_categoria (
  id_progreso_categoria INT NOT NULL AUTO_INCREMENT,
  id_progreso_asociado  INT NOT NULL,
  orden                 INT NOT NULL,
  nombre                VARCHAR(50) NOT NULL,
  PRIMARY KEY (id_progreso_categoria),
  UNIQUE KEY uk_progreso_categoria_asociado_orden (id_progreso_asociado, orden),
  CONSTRAINT fk_progreso_categoria_asociado FOREIGN KEY (id_progreso_asociado) REFERENCES progreso_asociado (id_progreso_asociado) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE progreso_insignia (
  id_progreso_insignia INT NOT NULL AUTO_INCREMENT,
  id_insignia          INT NOT NULL,
  fecha_obtencion      DATE NOT NULL,
  visible              BOOLEAN NOT NULL DEFAULT TRUE,
  PRIMARY KEY (id_progreso_insignia),
  CONSTRAINT fk_progreso_insignia_insignia FOREIGN KEY (id_insignia) REFERENCES insignia (id_insignia)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE progreso_mision (
  id_progreso_mision    INT NOT NULL AUTO_INCREMENT,
  id_progreso_categoria INT NOT NULL,
  orden                 INT NOT NULL,
  id_mision             INT NOT NULL,
  id_progreso_insignia  INT NULL,
  PRIMARY KEY (id_progreso_mision),
  UNIQUE KEY uk_progreso_mision_insignia (id_progreso_insignia),
  UNIQUE KEY uk_progreso_mision_categoria_orden (id_progreso_categoria, orden),
  CONSTRAINT fk_progreso_mision_categoria FOREIGN KEY (id_progreso_categoria) REFERENCES progreso_categoria (id_progreso_categoria) ON DELETE CASCADE,
  CONSTRAINT fk_progreso_mision_mision FOREIGN KEY (id_mision) REFERENCES mision (id_mision),
  CONSTRAINT fk_progreso_mision_insignia FOREIGN KEY (id_progreso_insignia) REFERENCES progreso_insignia (id_progreso_insignia)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Herencia JOINED: una fila en progreso_mision + una fila en la subtabla correspondiente.
CREATE TABLE progreso_racha (
  id_progreso_mision          INT NOT NULL,
  meses_consecutivos_actuales INT NOT NULL DEFAULT 0,
  ultima_donacion_registrada  DATE NULL,
  PRIMARY KEY (id_progreso_mision),
  CONSTRAINT fk_progreso_racha_progreso_mision FOREIGN KEY (id_progreso_mision) REFERENCES progreso_mision (id_progreso_mision) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE progreso_completitud (
  id_progreso_mision INT NOT NULL,
  PRIMARY KEY (id_progreso_mision),
  CONSTRAINT fk_progreso_completitud_progreso_mision FOREIGN KEY (id_progreso_mision) REFERENCES progreso_mision (id_progreso_mision) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE progreso_completitud_categoria_cubierta (
  id_progreso_mision INT NOT NULL,
  categoria_bien     VARCHAR(50) NOT NULL,
  PRIMARY KEY (id_progreso_mision, categoria_bien),
  CONSTRAINT fk_progreso_completitud_cat_cubierta FOREIGN KEY (id_progreso_mision) REFERENCES progreso_completitud (id_progreso_mision) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE progreso_habil_donador (
  id_progreso_mision        INT NOT NULL,
  mejor_donacion_registrada DECIMAL(12,3) NOT NULL DEFAULT 0,
  PRIMARY KEY (id_progreso_mision),
  CONSTRAINT fk_progreso_habil_donador_progreso_mision FOREIGN KEY (id_progreso_mision) REFERENCES progreso_mision (id_progreso_mision) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE progreso_donaciones_exitosas (
  id_progreso_mision           INT NOT NULL,
  donaciones_exitosas_actuales INT NOT NULL DEFAULT 0,
  PRIMARY KEY (id_progreso_mision),
  CONSTRAINT fk_progreso_donaciones_exitosas_progreso_mision FOREIGN KEY (id_progreso_mision) REFERENCES progreso_mision (id_progreso_mision) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Cierra la referencia circular: progreso_asociado.misionActual -> progreso_mision.
ALTER TABLE progreso_asociado
  ADD CONSTRAINT fk_progreso_asociado_mision_actual FOREIGN KEY (id_progreso_mision_actual) REFERENCES progreso_mision (id_progreso_mision);

-- ---------------------------------------------------------------------
-- Donante y su actividad
-- ---------------------------------------------------------------------

CREATE TABLE beneficiario (
  id_beneficiario BIGINT NOT NULL,
  nombre          VARCHAR(150) NULL,
  PRIMARY KEY (id_beneficiario)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE donante (
  id_donante                  BIGINT NOT NULL,
  nombre                      VARCHAR(100) NULL,
  medio_contacto_preferido    VARCHAR(20) NULL,
  contacto_preferido          VARCHAR(150) NULL,
  solicitudes_donacion_hechas INT NOT NULL DEFAULT 0,
  id_progreso_asociado        INT NOT NULL,
  PRIMARY KEY (id_donante),
  UNIQUE KEY uk_donante_progreso_asociado (id_progreso_asociado),
  CONSTRAINT fk_donante_progreso_asociado FOREIGN KEY (id_progreso_asociado) REFERENCES progreso_asociado (id_progreso_asociado)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE donante_beneficiario (
  id_donante      BIGINT NOT NULL,
  id_beneficiario BIGINT NOT NULL,
  PRIMARY KEY (id_donante, id_beneficiario),
  CONSTRAINT fk_donante_beneficiario_donante FOREIGN KEY (id_donante) REFERENCES donante (id_donante) ON DELETE CASCADE,
  CONSTRAINT fk_donante_beneficiario_beneficiario FOREIGN KEY (id_beneficiario) REFERENCES beneficiario (id_beneficiario)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE datos_donacion (
  id_datos_donacion INT NOT NULL AUTO_INCREMENT,
  -- No está en el DER original: el código la necesita para no duplicar
  -- cantidades si Donaciones reenvía el mismo evento (D-028).
  donacion_id       BIGINT NULL,
  id_donante        BIGINT NOT NULL,
  fecha             DATE NOT NULL,
  categoria_bien    VARCHAR(50) NULL,
  cantidad_bienes   DECIMAL(12,3) NOT NULL,
  donacion_exitosa  BOOLEAN NOT NULL,
  id_beneficiario   BIGINT NULL,
  PRIMARY KEY (id_datos_donacion),
  KEY idx_datos_donacion_donante_fecha (id_donante, fecha),
  CONSTRAINT fk_datos_donacion_donante FOREIGN KEY (id_donante) REFERENCES donante (id_donante) ON DELETE CASCADE,
  CONSTRAINT fk_datos_donacion_beneficiario FOREIGN KEY (id_beneficiario) REFERENCES beneficiario (id_beneficiario)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ---------------------------------------------------------------------
-- Ranking (HistorialRanking)
-- ---------------------------------------------------------------------

CREATE TABLE ranking (
  id_ranking    INT NOT NULL AUTO_INCREMENT,
  fecha_emision DATE NOT NULL,
  PRIMARY KEY (id_ranking)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- id_ranking NULL = contador del mes en curso (HistorialRanking.donantesMisionesMensuales);
-- con valor = ya forma parte de un Ranking.topDonantes cerrado.
CREATE TABLE actividad_mensual_donante (
  id_actividad_mensual_donante INT NOT NULL AUTO_INCREMENT,
  id_donante                   BIGINT NOT NULL,
  cantidad                     INT NOT NULL DEFAULT 0,
  id_ranking                   INT NULL,
  posicion                     INT NULL,
  PRIMARY KEY (id_actividad_mensual_donante),
  UNIQUE KEY uk_actividad_mensual_ranking_posicion (id_ranking, posicion),
  CONSTRAINT fk_actividad_mensual_donante FOREIGN KEY (id_donante) REFERENCES donante (id_donante) ON DELETE CASCADE,
  CONSTRAINT fk_actividad_mensual_ranking FOREIGN KEY (id_ranking) REFERENCES ranking (id_ranking)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ---------------------------------------------------------------------
-- Origen: servicio-donaciones/src/main/resources/db/donaciones.sql
-- ---------------------------------------------------------------------

-- =====================================================================
-- DonaTrack - Servicio de Donaciones - esquema físico (MySQL 8)
-- Generado a partir de diagramas/der/donaciones.txt (con persona.id
-- agregado -- ver D-030: el DER daba identidad propia a Persona pero el
-- código no la tenía, se agregó para poder mapear la herencia JOINED).
-- Se monta en docker-entrypoint-initdb.d/: solo corre una vez, cuando el
-- volumen de MySQL se crea desde cero (ver docker-compose.integration.yml).
-- spring.jpa.hibernate.ddl-auto=validate: Hibernate valida que las
-- entidades coincidan con este esquema, no lo crea ni lo modifica.
--
-- Entrega 5 (persistencia) -- integridad referencial al borrar, alineada
-- con las reglas de negocio de baja/borrado y con diagramas/der/donaciones.txt:
--   - entidad_beneficiaria.activa / donante.activo: baja lógica. Ninguna de
--     las dos tablas se borra NUNCA físicamente desde la aplicación (ver
--     EntidadBeneficiariaService.eliminar(), GestorDonantes.eliminar()) --
--     por eso las FK que referencian a estas dos tablas NO llevan ON DELETE
--     SET NULL/CASCADE: si alguna vez se intentara un borrado físico real
--     (ej. a mano, fuera de la app), MySQL debe rechazarlo por FK (RESTRICT,
--     el comportamiento por defecto sin cláusula ON DELETE) en vez de
--     desvincular donaciones históricas o borrar necesidades en cascada.
--   - donacion.entidad_beneficiaria_id / necesidad_asignada_id: por lo
--     mismo, SIN ON DELETE (RESTRICT). Nunca se desvincula una donación
--     histórica (ENTREGADA/ENTREGA_FALLIDA/VENCIDA incluidas) solo para
--     permitir el borrado de la necesidad o la entidad que referencia --
--     el borrado de una Necesidad referenciada por necesidadAsignada se
--     bloquea a nivel aplicación (ver NecesidadService.eliminar(), en
--     CUALQUIER estado de la donación), y entidad_beneficiaria nunca se
--     borra físicamente.
--   - necesidad.entidad_beneficiaria_id: por lo mismo, SIN ON DELETE
--     (RESTRICT) -- ya no CASCADE: el borrado en cascada de las
--     necesidades de una entidad solo tenía sentido si la entidad se
--     borraba físicamente, y eso ya no ocurre.
--   - candidata_matchmaking.entidad_beneficiaria_id: se mantiene ON DELETE
--     CASCADE -- es una foto descartable del último matchmaking corrido
--     (se puede re-ejecutar), no historial; en la práctica es inalcanzable
--     igual, porque entidad_beneficiaria nunca se borra.
--   - CHECK de cantidades/posición y de columnas por discriminador:
--     documentan en el esquema invariantes que el dominio ya exige en Java
--     (Necesidad.actualizar, ItemDonado.validar, constructores de
--     NecesidadRecurrente/NecesidadExtraordinaria).
-- =====================================================================

CREATE DATABASE IF NOT EXISTS donaciones;
USE donaciones;

-- ---------------------------------------------------------------------
-- Personas (herencia JOINED)
-- ---------------------------------------------------------------------

CREATE TABLE persona (
  id           BIGINT NOT NULL AUTO_INCREMENT,
  tipo_persona VARCHAR(31) NOT NULL,
  PRIMARY KEY (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE persona_humana (
  id        BIGINT NOT NULL,
  nombre    VARCHAR(100) NOT NULL,
  apellido  VARCHAR(100) NOT NULL DEFAULT '',
  edad      INT NULL,
  documento VARCHAR(20) NULL,
  genero    ENUM('MASCULINO','FEMENINO','X') NULL,
  calle VARCHAR(255) NULL,
  numero VARCHAR(255) NULL,
  nombre_ciudad VARCHAR(255) NULL,
  nombre_provincia VARCHAR(255) NULL,
  PRIMARY KEY (id),
  CONSTRAINT fk_persona_humana_persona FOREIGN KEY (id) REFERENCES persona (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE persona_juridica (
  id                BIGINT NOT NULL,
  razon_social      VARCHAR(150) NOT NULL,
  tipo_organizacion ENUM('GUBERNAMENTAL','ONG','EMPRESA','INSTITUCION') NULL,
  rubro             VARCHAR(100) NULL,
  PRIMARY KEY (id),
  CONSTRAINT fk_persona_juridica_persona FOREIGN KEY (id) REFERENCES persona (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE representante (
  persona_juridica_id BIGINT NOT NULL,
  persona_humana_id   BIGINT NOT NULL,
  PRIMARY KEY (persona_juridica_id, persona_humana_id),
  CONSTRAINT fk_representante_juridica FOREIGN KEY (persona_juridica_id) REFERENCES persona_juridica (id) ON DELETE CASCADE,
  CONSTRAINT fk_representante_humana FOREIGN KEY (persona_humana_id) REFERENCES persona_humana (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE medio_contacto (
  id            BIGINT NOT NULL AUTO_INCREMENT,
  persona_id    BIGINT NOT NULL,
  tipo          ENUM('EMAIL','TELEFONO','WHATSAPP') NOT NULL,
  valor         VARCHAR(150) NOT NULL,
  es_preferido  BOOLEAN NOT NULL DEFAULT FALSE,
  PRIMARY KEY (id),
  UNIQUE KEY uk_medio_contacto_persona_tipo_valor (persona_id, tipo, valor),
  KEY idx_medio_contacto_tipo_valor (tipo, valor),
  CONSTRAINT fk_medio_contacto_persona FOREIGN KEY (persona_id) REFERENCES persona (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE donante (
  id                           BIGINT NOT NULL AUTO_INCREMENT,
  persona_id                   BIGINT NOT NULL,
  ultima_actividad             DATE NOT NULL,
  notificado_por_inactividad   BOOLEAN NOT NULL DEFAULT FALSE,
  -- Baja lógica -- nunca se borra físicamente (ver GestorDonantes.eliminar()).
  -- Inactivo: no puede registrar nuevas solicitudes/donaciones ni modificar
  -- sus datos; reactivar() es la única modificación permitida.
  activo                       BOOLEAN NOT NULL DEFAULT TRUE,
  PRIMARY KEY (id),
  UNIQUE KEY uk_donante_persona (persona_id),
  CONSTRAINT fk_donante_persona FOREIGN KEY (persona_id) REFERENCES persona (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE entidad_beneficiaria (
  id                   BIGINT NOT NULL AUTO_INCREMENT,
  persona_juridica_id  BIGINT NOT NULL,
  descripcion          VARCHAR(255) NULL,
  dir_calle            VARCHAR(150) NULL,
  dir_numero           VARCHAR(20) NULL,
  dir_ciudad           VARCHAR(100) NULL,
  dir_provincia        VARCHAR(100) NULL,
  -- Coordenadas de la sede, cargadas con un clic en el mapa. Nulas
  -- hasta que se marquen; nunca se piden para un donante humano.
  dir_latitud          DOUBLE NULL,
  dir_longitud         DOUBLE NULL,
  -- Baja lógica -- nunca se borra físicamente (ver
  -- EntidadBeneficiariaService.eliminar()). Inactiva: no puede iniciar
  -- operaciones nuevas ni modificar sus datos/necesidades, y queda
  -- excluida de nuevas asignaciones y del matchmaking; reactivar() es la
  -- única modificación permitida.
  activa               BOOLEAN NOT NULL DEFAULT TRUE,
  PRIMARY KEY (id),
  UNIQUE KEY uk_entidad_beneficiaria_persona_juridica (persona_juridica_id),
  CONSTRAINT fk_entidad_beneficiaria_persona_juridica FOREIGN KEY (persona_juridica_id) REFERENCES persona_juridica (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ---------------------------------------------------------------------
-- Necesidades (herencia SINGLE_TABLE)
-- ---------------------------------------------------------------------

CREATE TABLE necesidad (
  id                      BIGINT NOT NULL AUTO_INCREMENT,
  tipo_necesidad          VARCHAR(31) NOT NULL,
  entidad_beneficiaria_id BIGINT NULL,
  descripcion             VARCHAR(255) NOT NULL,
  subcategoria            ENUM('SILLA','MESA','BANCO','COLCHON','FIDEOS_SECOS','ARROZ','LEGUMBRES_SECAS','ACEITE_VEGETAL','TOMATE','FRUTA','CAMPERA','REMERA','PANTALON','ROPA_INFANTIL','FRAZADA') NOT NULL,
  unidad_medida           ENUM('UNIDAD','KILOGRAMO','CAJA','PAQUETE','LITRO') NOT NULL,
  cantidad_requerida      DECIMAL(12,3) NOT NULL,
  cantidad_recibida       DECIMAL(12,3) NOT NULL DEFAULT 0,
  periodicidad            ENUM('DIARIA','SEMANAL','MENSUAL','ANUAL') NULL,
  inicio_periodo_actual   DATE NULL,
  tipo_extraordinario     ENUM('INUNDACION','SISMO','OLA_POLAR') NULL,
  PRIMARY KEY (id),
  -- Sin ON DELETE: entidad_beneficiaria nunca se borra físicamente (baja
  -- lógica), así que no hace falta -- y si se intentara, debe rechazarse.
  CONSTRAINT fk_necesidad_entidad_beneficiaria FOREIGN KEY (entidad_beneficiaria_id) REFERENCES entidad_beneficiaria (id),
  CONSTRAINT chk_necesidad_cantidad_requerida CHECK (cantidad_requerida > 0),
  CONSTRAINT chk_necesidad_cantidad_recibida CHECK (cantidad_recibida >= 0),
  -- RECURRENTE exige periodicidad y no admite tipo_extraordinario; EXTRAORDINARIA al revés
  -- (ver constructores de NecesidadRecurrente/NecesidadExtraordinaria, que son obligatorios).
  CONSTRAINT chk_necesidad_discriminador CHECK (
    (tipo_necesidad = 'RECURRENTE' AND periodicidad IS NOT NULL AND tipo_extraordinario IS NULL)
    OR (tipo_necesidad = 'EXTRAORDINARIA' AND tipo_extraordinario IS NOT NULL AND periodicidad IS NULL)
  )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ---------------------------------------------------------------------
-- Donaciones
-- ---------------------------------------------------------------------

CREATE TABLE solicitud_donacion (
  id             BIGINT NOT NULL AUTO_INCREMENT,
  donante_id     BIGINT NOT NULL,
  descripcion    VARCHAR(255) NOT NULL,
  fecha_registro DATETIME NOT NULL,
  PRIMARY KEY (id),
  CONSTRAINT fk_solicitud_donacion_donante FOREIGN KEY (donante_id) REFERENCES donante (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE donacion (
  id                          BIGINT NOT NULL AUTO_INCREMENT,
  solicitud_id                BIGINT NOT NULL,
  donante_id                  BIGINT NOT NULL,
  entidad_beneficiaria_id     BIGINT NULL,
  necesidad_asignada_id       BIGINT NULL,
  fecha_creacion               DATETIME NOT NULL,
  estado_actual                ENUM('EN_DEPOSITO','ASIGNACION_REALIZADA','LISTA_PARA_ENTREGAR','EN_TRASLADO','ENTREGADA','ENTREGA_FALLIDA','VENCIDA') NOT NULL DEFAULT 'EN_DEPOSITO',
  matchmaking_ejecutado_en     DATETIME NULL,
  PRIMARY KEY (id),
  KEY idx_donacion_estado_actual (estado_actual),
  KEY idx_donacion_entidad_beneficiaria (entidad_beneficiaria_id),
  CONSTRAINT fk_donacion_solicitud FOREIGN KEY (solicitud_id) REFERENCES solicitud_donacion (id),
  CONSTRAINT fk_donacion_donante FOREIGN KEY (donante_id) REFERENCES donante (id),
  -- Sin ON DELETE en ninguna de estas dos: nunca se desvincula una
  -- donación histórica (en CUALQUIER estado) solo para permitir el
  -- borrado de la entidad o la necesidad que referencia -- ver
  -- NecesidadService.eliminar() y el comentario de Entrega 5 más arriba.
  CONSTRAINT fk_donacion_entidad_beneficiaria FOREIGN KEY (entidad_beneficiaria_id) REFERENCES entidad_beneficiaria (id),
  CONSTRAINT fk_donacion_necesidad_asignada FOREIGN KEY (necesidad_asignada_id) REFERENCES necesidad (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE item_donado (
  id             BIGINT NOT NULL AUTO_INCREMENT,
  solicitud_id   BIGINT NULL,
  donacion_id    BIGINT NULL,
  descripcion    VARCHAR(255) NOT NULL,
  foto           VARCHAR(500) NULL,
  categoria      ENUM('ALIMENTOS','MOBILIARIO','VESTIMENTA') NOT NULL,
  subcategoria   ENUM('SILLA','MESA','BANCO','COLCHON','FIDEOS_SECOS','ARROZ','LEGUMBRES_SECAS','ACEITE_VEGETAL','TOMATE','FRUTA','CAMPERA','REMERA','PANTALON','ROPA_INFANTIL','FRAZADA') NOT NULL,
  unidad_medida  ENUM('UNIDAD','KILOGRAMO','CAJA','PAQUETE','LITRO') NOT NULL,
  cantidad       DECIMAL(12,3) NOT NULL,
  fecha_vencimiento DATE NULL,
  condicion      ENUM('NUEVO','USADO') NULL,
  peso_kg        INT NULL,
  volumen_m3     INT NULL,
  altura_m       INT NULL,
  PRIMARY KEY (id),
  -- Sin ON DELETE CASCADE a propósito: un item_donado es historial
  -- compartido con su solicitud_donacion original (ver GestorDonaciones.eliminar,
  -- que ahora desvincula donacion_id=null antes de borrar la donación en
  -- vez de dejar que el cascade de JPA borre también estos registros).
  CONSTRAINT fk_item_donado_solicitud FOREIGN KEY (solicitud_id) REFERENCES solicitud_donacion (id),
  CONSTRAINT fk_item_donado_donacion FOREIGN KEY (donacion_id) REFERENCES donacion (id),
  CONSTRAINT chk_item_donado_cantidad CHECK (cantidad > 0),
  CONSTRAINT chk_item_donado_peso_kg CHECK (peso_kg IS NULL OR peso_kg > 0),
  CONSTRAINT chk_item_donado_volumen_m3 CHECK (volumen_m3 IS NULL OR volumen_m3 > 0),
  CONSTRAINT chk_item_donado_altura_m CHECK (altura_m IS NULL OR altura_m > 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE cambio_estado (
  id             BIGINT NOT NULL AUTO_INCREMENT,
  donacion_id    BIGINT NOT NULL,
  estado_nuevo   ENUM('EN_DEPOSITO','ASIGNACION_REALIZADA','LISTA_PARA_ENTREGAR','EN_TRASLADO','ENTREGADA','ENTREGA_FALLIDA','VENCIDA') NOT NULL,
  fecha_cambio   DATETIME NOT NULL,
  justificacion  VARCHAR(255) NULL,
  PRIMARY KEY (id),
  KEY idx_cambio_estado_donacion (donacion_id, id),
  CONSTRAINT fk_cambio_estado_donacion FOREIGN KEY (donacion_id) REFERENCES donacion (id) ON DELETE CASCADE
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE candidata_matchmaking (
  donacion_id              BIGINT NOT NULL,
  lista                    ENUM('COMPATIBILIDAD','SUBATENCION','INTERSECCION') NOT NULL,
  posicion                 INT NOT NULL,
  entidad_beneficiaria_id  BIGINT NOT NULL,
  PRIMARY KEY (donacion_id, lista, posicion),
  CONSTRAINT fk_candidata_matchmaking_donacion FOREIGN KEY (donacion_id) REFERENCES donacion (id) ON DELETE CASCADE,
  -- entidad_beneficiaria_id es NOT NULL acá (a diferencia de donacion.*):
  -- una fila "candidata" sin entidad no tiene sentido, así que ante el
  -- borrado de la entidad se borra esta fila (no la donación ni su
  -- historial). En la práctica hoy es inalcanzable: entidad_beneficiaria
  -- nunca se borra físicamente (baja lógica) -- se deja CASCADE igual
  -- porque esta fila es un snapshot descartable, no historial.
  CONSTRAINT fk_candidata_matchmaking_entidad FOREIGN KEY (entidad_beneficiaria_id) REFERENCES entidad_beneficiaria (id) ON DELETE CASCADE,
  CONSTRAINT chk_candidata_matchmaking_posicion CHECK (posicion >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- Idempotencia de eventos de Logística (antes un Set<String> en memoria en DonacionService).
CREATE TABLE evento_aplicado (
  evento_id   VARCHAR(36) NOT NULL,
  aplicado_en DATETIME NOT NULL,
  PRIMARY KEY (evento_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

-- ---------------------------------------------------------------------
-- Origen: servicio-notificaciones/src/main/resources/db/notificaciones.sql
-- ---------------------------------------------------------------------

-- =====================================================================
-- DonaTrack - Servicio de Notificaciones - esquema físico (MySQL 8)
-- Se monta en docker-entrypoint-initdb.d/: corre solo cuando el volumen
-- de MySQL se crea desde cero. ddl-auto=validate: Hibernate no lo modifica.
-- =====================================================================

CREATE DATABASE IF NOT EXISTS notificaciones;
USE notificaciones;

CREATE TABLE notificacion (
  id              CHAR(36)      NOT NULL,
  mensaje         VARCHAR(2000) NOT NULL,
  medio           ENUM('WHATSAPP','EMAIL','SMS') NOT NULL,
  contacto        VARCHAR(150)  NOT NULL,
  estado          ENUM('PENDIENTE','COMPLETADA','FALLIDA') NOT NULL DEFAULT 'PENDIENTE',
  servicio_origen VARCHAR(50)   NOT NULL,
  tipo_evento     VARCHAR(50)   NOT NULL,
  evento_id       VARCHAR(200)  NOT NULL,
  fecha_creacion  DATETIME      NOT NULL,
  fecha_envio     DATETIME      NULL,
  intentos        INT           NOT NULL DEFAULT 0,
  detalle_error   VARCHAR(500)  NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uk_notificacion_origen_evento (servicio_origen, evento_id),
  KEY idx_notificacion_estado (estado)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
-- ---------------------------------------------------------------------
-- Origen: db/datos-prueba.sql
-- ---------------------------------------------------------------------

-- =====================================================================
-- DonaTrack - Datos de prueba (MySQL 8)
--
-- Carga un conjunto chico y coherente de datos sobre las bases que crean
-- los scripts de estructura de cada servicio (donaciones.sql y
-- notificaciones.sql). Requiere las tablas vacías: los IDs son fijos.
--
-- Las fechas son relativas al día en que se ejecuta el script, para que
-- las donaciones entregadas aparezcan en la portada (últimos 30 días),
-- ningún alimento esté vencido y ningún donante figure como inactivo.
--
-- Incentivos lleva el catálogo de misiones y el progreso que corresponde a
-- esas donaciones. Sin esas filas el servicio siembra el catálogo solo al
-- arrancar y cada donante aparece sin progreso la primera vez que se lo
-- consulta, así que las pantallas de misiones e insignias quedan vacías.
-- =====================================================================

-- El cliente de MySQL se conecta en latin1 si nadie le dice otra cosa, y así
-- cada acento del archivo se guarda doble codificado ("Ana PÃ©rez"). Esto vale
-- para toda la sesión, también para el script completo que arma db/.
SET NAMES utf8mb4;

-- ---------------------------------------------------------------------
-- Servicio de Donaciones
-- ---------------------------------------------------------------------
USE donaciones;

-- Personas: 7 humanas y 4 jurídicas (herencia JOINED).
INSERT INTO persona (id, tipo_persona) VALUES
  (1, 'HUMANA'), (2, 'HUMANA'), (3, 'HUMANA'), (4, 'HUMANA'),
  (5, 'JURIDICA'), (6, 'JURIDICA'), (7, 'JURIDICA'),
  (8, 'HUMANA'), (9, 'HUMANA'), (10, 'JURIDICA'), (11, 'HUMANA');

INSERT INTO persona_humana (id, nombre, apellido, edad, documento, genero, calle, numero, nombre_ciudad, nombre_provincia) VALUES
  (1,  'Ana',    'Pérez',     34, '30111222', 'FEMENINO',  'Av. Rivadavia',  '4520', 'Ciudad Autónoma de Buenos Aires', 'Ciudad Autónoma de Buenos Aires'),
  (2,  'Carlos', 'Gómez',     45, '25333444', 'MASCULINO', 'Av. Corrientes', '2500', 'Ciudad Autónoma de Buenos Aires', 'Ciudad Autónoma de Buenos Aires'),
  (3,  'Lucía',  'Fernández', 29, '38555666', 'FEMENINO',  'Calle 7',        '850',  'La Plata',                        'Buenos Aires'),
  (4,  'Martín', 'Sosa',      41, '28777888', 'MASCULINO', 'Belgrano',       '1200', 'Avellaneda',                      'Buenos Aires'),
  (8,  'Rosa',   'Díaz',      52, '22999000', 'FEMENINO',  NULL, NULL, NULL, NULL),
  (9,  'Jorge',  'Ruiz',      47, '24123456', 'MASCULINO', NULL, NULL, NULL, NULL),
  (11, 'Laura',  'Méndez',    38, '31654321', 'FEMENINO',  NULL, NULL, NULL, NULL);

INSERT INTO persona_juridica (id, razon_social, tipo_organizacion, rubro) VALUES
  (5,  'Distribuidora Sur S.A.',           'EMPRESA',     'Distribución de alimentos'),
  (6,  'Comedor Los Pibes',                'ONG',         'Asistencia alimentaria'),
  (7,  'Hogar San José',                   'INSTITUCION', 'Hogar de niñas y niños'),
  (10, 'Centro Comunitario Barrio Norte',  'ONG',         'Desarrollo comunitario');

-- Representantes: la persona jurídica donante tiene uno solo; las entidades, uno cada una.
INSERT INTO representante (persona_juridica_id, persona_humana_id) VALUES
  (5, 4), (6, 8), (7, 9), (10, 11);

INSERT INTO medio_contacto (id, persona_id, tipo, valor, es_preferido) VALUES
  (1,  1,  'EMAIL',    'ana.perez@example.com',              TRUE),
  (2,  1,  'WHATSAPP', '+5491155550001',                     FALSE),
  (3,  2,  'EMAIL',    'carlos.gomez@example.com',           FALSE),
  (4,  2,  'TELEFONO', '+5491155550002',                     TRUE),
  (5,  3,  'EMAIL',    'lucia.fernandez@example.com',        TRUE),
  (6,  4,  'EMAIL',    'martin.sosa@example.com',            TRUE),
  (7,  5,  'EMAIL',    'donaciones@distribuidorasur.example.com', TRUE),
  (8,  6,  'EMAIL',    'contacto@comedorlospibes.example.org',    TRUE),
  (9,  7,  'EMAIL',    'hogar.sanjose@example.org',          TRUE),
  (10, 8,  'EMAIL',    'rosa.diaz@example.com',              TRUE),
  (11, 9,  'EMAIL',    'jorge.ruiz@example.com',             TRUE),
  (12, 10, 'EMAIL',    'centro.barrionorte@example.org',     TRUE),
  (13, 11, 'EMAIL',    'laura.mendez@example.com',           TRUE);

-- Donantes: tres personas humanas y una empresa, todos con actividad reciente.
INSERT INTO donante (id, persona_id, ultima_actividad, notificado_por_inactividad, activo) VALUES
  (1, 1, CURDATE() - INTERVAL 2 DAY, FALSE, TRUE),
  (2, 2, CURDATE() - INTERVAL 5 DAY, FALSE, TRUE),
  (3, 3, CURDATE() - INTERVAL 1 DAY, FALSE, TRUE),
  (4, 5, CURDATE(),                  FALSE, TRUE);

-- Las coordenadas de la sede son aproximadas, al nivel de cuadra: se marcan
-- con un clic en el mapa y se copian al lote recién en el momento del envío,
-- así que sin ellas el mapa público no puede ubicar las entregas nuevas.
INSERT INTO entidad_beneficiaria (id, persona_juridica_id, descripcion, dir_calle, dir_numero, dir_ciudad, dir_provincia, dir_latitud, dir_longitud, activa) VALUES
  (1, 6,  'Comedor comunitario que sirve almuerzo a 120 personas por día', 'Av. Sáenz', '1500', 'Ciudad Autónoma de Buenos Aires', 'Ciudad Autónoma de Buenos Aires', -34.6490, -58.4120, TRUE),
  (2, 7,  'Hogar convivencial para 35 niñas y niños',                      'Calle 12',  '1340', 'La Plata',                        'Buenos Aires',                    -34.9215, -57.9565, TRUE),
  (3, 10, 'Centro comunitario con apoyo escolar y talleres',               'Mitre',     '780',  'Avellaneda',                      'Buenos Aires',                    -34.6625, -58.3645, TRUE);

-- Necesidades: recurrentes (con periodicidad) y extraordinarias (con tipo de emergencia).
INSERT INTO necesidad (id, tipo_necesidad, entidad_beneficiaria_id, descripcion, subcategoria, unidad_medida,
                       cantidad_requerida, cantidad_recibida, periodicidad, inicio_periodo_actual, tipo_extraordinario) VALUES
  (1, 'RECURRENTE',     1, 'Arroz para el almuerzo diario',         'ARROZ',          'KILOGRAMO', 50, 10, 'MENSUAL', DATE_FORMAT(CURDATE(), '%Y-%m-01'), NULL),
  (2, 'RECURRENTE',     1, 'Aceite para la cocina',                 'ACEITE_VEGETAL', 'LITRO',     20,  0, 'MENSUAL', DATE_FORMAT(CURDATE(), '%Y-%m-01'), NULL),
  (3, 'EXTRAORDINARIA', 2, 'Frazadas para la ola polar',            'FRAZADA',        'UNIDAD',    30,  0, NULL,      NULL,                               'OLA_POLAR'),
  (4, 'RECURRENTE',     2, 'Ropa para las niñas y niños del hogar', 'ROPA_INFANTIL',  'UNIDAD',    40,  0, 'MENSUAL', DATE_FORMAT(CURDATE(), '%Y-%m-01'), NULL),
  (5, 'RECURRENTE',     3, 'Sillas para el salón de apoyo escolar', 'SILLA',          'UNIDAD',    20,  0, 'ANUAL',   DATE_FORMAT(CURDATE(), '%Y-01-01'), NULL),
  (6, 'EXTRAORDINARIA', 3, 'Colchones para familias inundadas',     'COLCHON',        'UNIDAD',    10,  0, NULL,      NULL,                               'INUNDACION');

-- Solicitudes de donación: la carga original de cada donante, antes de segmentarla.
INSERT INTO solicitud_donacion (id, donante_id, descripcion, fecha_registro) VALUES
  (1, 1, 'Alimentos secos',                 NOW() - INTERVAL 25 DAY),
  (2, 2, 'Frazadas nuevas',                 NOW() - INTERVAL 10 DAY),
  (3, 3, 'Sillas usadas en buen estado',    NOW() - INTERVAL 5 DAY),
  (4, 4, 'Excedente de depósito',           NOW() - INTERVAL 2 DAY),
  (5, 1, 'Ropa de mis hijos',               NOW() - INTERVAL 40 DAY);

-- Donaciones: una por cada grupo homogéneo de ítems de la solicitud.
--   1: entregada al Comedor (acreditó la necesidad 1)
--   2, 4, 5, 6: en depósito, esperando asignación
--   3: asignada al Hogar San José, pendiente de planificar la entrega
--   7: entrega fallida que volvió al depósito
INSERT INTO donacion (id, solicitud_id, donante_id, entidad_beneficiaria_id, necesidad_asignada_id,
                      fecha_creacion, estado_actual, matchmaking_ejecutado_en) VALUES
  (1, 1, 1, 1,    1,    NOW() - INTERVAL 25 DAY, 'ENTREGADA',            NOW() - INTERVAL 24 DAY),
  (2, 1, 1, NULL, NULL, NOW() - INTERVAL 25 DAY, 'EN_DEPOSITO',          NULL),
  (3, 2, 2, 2,    3,    NOW() - INTERVAL 10 DAY, 'ASIGNACION_REALIZADA', NOW() - INTERVAL 9 DAY),
  (4, 3, 3, NULL, NULL, NOW() - INTERVAL 5 DAY,  'EN_DEPOSITO',          NULL),
  (5, 4, 4, NULL, NULL, NOW() - INTERVAL 2 DAY,  'EN_DEPOSITO',          NULL),
  (6, 4, 4, NULL, NULL, NOW() - INTERVAL 2 DAY,  'EN_DEPOSITO',          NULL),
  (7, 5, 1, NULL, NULL, NOW() - INTERVAL 40 DAY, 'EN_DEPOSITO',          NULL);

-- Ítems: los alimentos llevan vencimiento; el mobiliario y la vestimenta, condición.
INSERT INTO item_donado (id, solicitud_id, donacion_id, descripcion, foto, categoria, subcategoria, unidad_medida,
                         cantidad, fecha_vencimiento, condicion, peso_kg, volumen_m3, altura_m) VALUES
  (1, 1, 1, 'Arroz largo fino',            NULL, 'ALIMENTOS',  'ARROZ',           'KILOGRAMO', 10, CURDATE() + INTERVAL 180 DAY, NULL,    10, 1, 1),
  (2, 1, 2, 'Fideos secos tipo mostachol', NULL, 'ALIMENTOS',  'FIDEOS_SECOS',    'PAQUETE',   12, CURDATE() + INTERVAL 240 DAY, NULL,     6, 1, 1),
  (3, 2, 3, 'Frazadas de polar 2 plazas',  NULL, 'VESTIMENTA', 'FRAZADA',         'UNIDAD',    15, NULL,                         'NUEVO', 20, 2, 1),
  (4, 3, 4, 'Sillas de madera',            NULL, 'MOBILIARIO', 'SILLA',           'UNIDAD',     8, NULL,                         'USADO', 40, 3, 1),
  (5, 4, 5, 'Aceite de girasol',           NULL, 'ALIMENTOS',  'ACEITE_VEGETAL',  'LITRO',     12, CURDATE() + INTERVAL 300 DAY, NULL,    12, 1, 1),
  (6, 4, 6, 'Lentejas',                    NULL, 'ALIMENTOS',  'LEGUMBRES_SECAS', 'KILOGRAMO', 20, CURDATE() + INTERVAL 365 DAY, NULL,    20, 1, 1),
  (7, 5, 7, 'Buzos y pantalones talle 8',  NULL, 'VESTIMENTA', 'ROPA_INFANTIL',   'UNIDAD',     6, NULL,                         'USADO',  3, 1, 1);

-- Historial de estados de cada donación.
INSERT INTO cambio_estado (id, donacion_id, estado_nuevo, fecha_cambio, justificacion) VALUES
  (1,  1, 'EN_DEPOSITO',          NOW() - INTERVAL 25 DAY,                     NULL),
  (2,  1, 'ASIGNACION_REALIZADA', NOW() - INTERVAL 24 DAY,                     NULL),
  (3,  1, 'LISTA_PARA_ENTREGAR',  NOW() - INTERVAL 23 DAY,                     NULL),
  (4,  1, 'EN_TRASLADO',          NOW() - INTERVAL 22 DAY,                     NULL),
  (5,  1, 'ENTREGADA',            NOW() - INTERVAL 22 DAY + INTERVAL 3 HOUR,   NULL),
  (6,  2, 'EN_DEPOSITO',          NOW() - INTERVAL 25 DAY,                     NULL),
  (7,  3, 'EN_DEPOSITO',          NOW() - INTERVAL 10 DAY,                     NULL),
  (8,  3, 'ASIGNACION_REALIZADA', NOW() - INTERVAL 9 DAY,                      NULL),
  (9,  4, 'EN_DEPOSITO',          NOW() - INTERVAL 5 DAY,                      NULL),
  (10, 5, 'EN_DEPOSITO',          NOW() - INTERVAL 2 DAY,                      NULL),
  (11, 6, 'EN_DEPOSITO',          NOW() - INTERVAL 2 DAY,                      NULL),
  (12, 7, 'EN_DEPOSITO',          NOW() - INTERVAL 40 DAY,                     NULL),
  (13, 7, 'ASIGNACION_REALIZADA', NOW() - INTERVAL 39 DAY,                     NULL),
  (14, 7, 'LISTA_PARA_ENTREGAR',  NOW() - INTERVAL 38 DAY,                     NULL),
  (15, 7, 'EN_TRASLADO',          NOW() - INTERVAL 37 DAY,                     NULL),
  (16, 7, 'ENTREGA_FALLIDA',      NOW() - INTERVAL 37 DAY + INTERVAL 4 HOUR,   'Tocamos timbre pero nadie respondió'),
  (17, 7, 'EN_DEPOSITO',          NOW() - INTERVAL 36 DAY,                     NULL);

-- Resultado del último cálculo de candidatas de la donación 3 (frazadas).
INSERT INTO candidata_matchmaking (donacion_id, lista, posicion, entidad_beneficiaria_id) VALUES
  (3, 'COMPATIBILIDAD', 0, 2),
  (3, 'SUBATENCION',    0, 3),
  (3, 'SUBATENCION',    1, 2),
  (3, 'INTERSECCION',   0, 2);

-- ---------------------------------------------------------------------
-- Servicio de Notificaciones
-- ---------------------------------------------------------------------
USE notificaciones;

-- Avisos ya enviados por la entrega de la donación 1 y el fallo de la donación 7.
INSERT INTO notificacion (id, mensaje, medio, contacto, estado, servicio_origen, tipo_evento, evento_id,
                          fecha_creacion, fecha_envio, intentos, detalle_error) VALUES
  ('5c1f0a6e-1b2a-4c3d-8e4f-000000000001',
   'Tu donación "Arroz largo fino" está en camino al Comedor Los Pibes. Seguila en el mapa del envío.',
   'EMAIL', 'ana.perez@example.com', 'COMPLETADA', 'donaciones', 'RUTA_INICIADA', 'datos-prueba-1-ruta-iniciada-donante',
   NOW() - INTERVAL 22 DAY, NOW() - INTERVAL 22 DAY, 1, NULL),
  ('5c1f0a6e-1b2a-4c3d-8e4f-000000000002',
   'Una donación de arroz está en camino a Comedor Los Pibes. Seguila en el mapa del envío.',
   'EMAIL', 'contacto@comedorlospibes.example.org', 'COMPLETADA', 'donaciones', 'RUTA_INICIADA', 'datos-prueba-1-ruta-iniciada-entidad',
   NOW() - INTERVAL 22 DAY, NOW() - INTERVAL 22 DAY, 1, NULL),
  ('5c1f0a6e-1b2a-4c3d-8e4f-000000000003',
   'Comedor Los Pibes recibió tu donación "Arroz largo fino". ¡Gracias por donar!',
   'EMAIL', 'ana.perez@example.com', 'COMPLETADA', 'donaciones', 'ENTREGA_CONFIRMADA', 'datos-prueba-1-entrega-confirmada-donante',
   NOW() - INTERVAL 22 DAY, NOW() - INTERVAL 22 DAY, 1, NULL),
  ('5c1f0a6e-1b2a-4c3d-8e4f-000000000004',
   'No se pudo entregar la donación "Buzos y pantalones talle 8": Tocamos timbre pero nadie respondió. La donación vuelve al depósito.',
   'EMAIL', 'ana.perez@example.com', 'COMPLETADA', 'donaciones', 'ENTREGA_FALLIDA', 'datos-prueba-7-entrega-fallida-donante',
   NOW() - INTERVAL 37 DAY, NOW() - INTERVAL 37 DAY, 1, NULL),
  ('5c1f0a6e-1b2a-4c3d-8e4f-000000000005',
   'No se pudo entregar la donación de ropa infantil al Hogar San José: Tocamos timbre pero nadie respondió.',
   'EMAIL', 'hogar.sanjose@example.org', 'COMPLETADA', 'donaciones', 'ENTREGA_FALLIDA', 'datos-prueba-7-entrega-fallida-entidad',
   NOW() - INTERVAL 37 DAY, NOW() - INTERVAL 37 DAY, 1, NULL),
  ('5c1f0a6e-1b2a-4c3d-8e4f-000000000006',
   'Tu donación "Frazadas de polar 2 plazas" fue asignada al Hogar San José.',
   'SMS', '+5491155550002', 'FALLIDA', 'donaciones', 'ASIGNACION_REALIZADA', 'datos-prueba-3-asignacion-donante',
   NOW() - INTERVAL 9 DAY, NULL, 3, 'Twilio sin credenciales: el canal SMS está deshabilitado');

-- ---------------------------------------------------------------------
-- Servicio de Incentivos
-- ---------------------------------------------------------------------
-- Estas filas son el volcado de lo que produce la propia aplicación al
-- recibir, en orden, los eventos de las siete donaciones de más arriba: no
-- están escritas a mano, para que el progreso y las insignias sean
-- exactamente los que calcula GestorMisiones.
USE incentivos;

-- Las fechas de esta sección se cuentan desde el día de la carga, igual que
-- las de Donaciones.
SET @hoy = CURDATE();

-- Catálogo de gamificación. Lo genera GestorMisiones.sembrarCatalogo() y acá
-- está volcado tal cual: el servicio lo siembra al arrancar SOLO si la tabla
-- categoria está vacía, así que si encuentra estas filas usa estas. Por eso no
-- se editan a mano: hay que volver a volcarlas si cambia el catálogo del código.
INSERT INTO categoria (id_categoria, orden, nombre) VALUES
  (1, 0, 'Colaborador'),
  (2, 1, 'Sostenedor'),
  (3, 2, 'Transformador');

INSERT INTO insignia (id_insignia, nombre, imagen_url) VALUES
  (1, 'Primer Paso', 'https://incentivos.local/insignias/primer-paso.png'),
  (2, 'Mano Amiga', 'https://incentivos.local/insignias/mano-amiga.png'),
  (3, 'Aporte Destacado', 'https://incentivos.local/insignias/aporte-destacado.png'),
  (4, 'Coleccionista', 'https://incentivos.local/insignias/coleccionista.png'),
  (5, 'Donante Recurrente', 'https://incentivos.local/insignias/donante-recurrente.png'),
  (6, 'Compromiso Sostenido', 'https://incentivos.local/insignias/compromiso-sostenido.png'),
  (7, 'Donante Confiable', 'https://incentivos.local/insignias/donante-confiable.png'),
  (8, 'Gran Donante', 'https://incentivos.local/insignias/gran-donante.png'),
  (9, 'Donante Integral', 'https://incentivos.local/insignias/donante-integral.png'),
  (10, 'Pilar de la Comunidad', 'https://incentivos.local/insignias/pilar-comunidad.png'),
  (11, 'Racha Transformadora', 'https://incentivos.local/insignias/racha-transformadora.png'),
  (12, 'Impacto Real', 'https://incentivos.local/insignias/impacto-real.png'),
  (13, 'Mecenas', 'https://incentivos.local/insignias/mecenas.png'),
  (14, 'Donante Completo', 'https://incentivos.local/insignias/donante-completo.png'),
  (15, 'Pilar Solidario', 'https://incentivos.local/insignias/pilar-solidario.png');

INSERT INTO mision (id_categoria, id_insignia, id_mision, orden, nombre_mision) VALUES
  (1, 1, 1, 0, 'Racha Colaborador'),
  (1, 2, 2, 1, 'Confiable Colaborador'),
  (1, 3, 3, 2, 'Generoso Colaborador'),
  (1, 4, 4, 3, 'Variedad Colaborador'),
  (1, 5, 5, 4, 'Constante Colaborador'),
  (2, 6, 6, 0, 'Racha Sostenedor'),
  (2, 7, 7, 1, 'Confiable Sostenedor'),
  (2, 8, 8, 2, 'Gran Aporte Sostenedor'),
  (2, 9, 9, 3, 'Variedad Sostenedor'),
  (2, 10, 10, 4, 'Constante Sostenedor'),
  (3, 11, 11, 0, 'Racha Transformador'),
  (3, 12, 12, 1, 'Confiable Transformador'),
  (3, 13, 13, 2, 'Gran Aporte Transformador'),
  (3, 14, 14, 3, 'Variedad Transformador'),
  (3, 15, 15, 4, 'Constante Transformador');

INSERT INTO mision_racha (id_mision, meses_requeridos) VALUES
  (1, 1),
  (6, 3),
  (11, 6);

INSERT INTO mision_completitud (categorias_requeridas, id_mision) VALUES
  (2, 4),
  (3, 9),
  (3, 14);

INSERT INTO mision_habil_donador (cantidad_bienes_requerida, id_mision) VALUES
  (5, 3),
  (15, 8),
  (30, 13);

INSERT INTO mision_donaciones_exitosas (donaciones_requeridas, id_mision) VALUES
  (2, 2),
  (5, 5),
  (8, 7),
  (15, 10),
  (20, 12),
  (40, 15);

-- Progreso de cada donante: una categoría (Colaborador) con sus cinco misiones.
-- Los cuatro completaron la primera (racha de un mes, que cuenta la donación
-- registrada, haya sido entregada o no) y están en la segunda.
INSERT INTO progreso_asociado (id_progreso_asociado, id_progreso_mision_actual, indice_mision_actual) VALUES
  (1, NULL, 1),
  (2, NULL, 1),
  (3, NULL, 1),
  (4, NULL, 1);

INSERT INTO progreso_categoria (id_progreso_asociado, id_progreso_categoria, orden, nombre) VALUES
  (1, 1, 0, 'Colaborador'),
  (2, 2, 0, 'Colaborador'),
  (3, 3, 0, 'Colaborador'),
  (4, 4, 0, 'Colaborador');

INSERT INTO progreso_insignia (fecha_obtencion, id_insignia, id_progreso_insignia, visible) VALUES
  (DATE_SUB(@hoy, INTERVAL 40 DAY), 1, 1, TRUE),
  (DATE_SUB(@hoy, INTERVAL 10 DAY), 1, 2, TRUE),
  (DATE_SUB(@hoy, INTERVAL 5 DAY), 1, 3, TRUE),
  (DATE_SUB(@hoy, INTERVAL 2 DAY), 1, 4, TRUE);

INSERT INTO progreso_mision (id_mision, id_progreso_categoria, id_progreso_insignia, id_progreso_mision, orden) VALUES
  (1, 1, 1, 1, 0),
  (2, 1, NULL, 2, 1),
  (3, 1, NULL, 3, 2),
  (4, 1, NULL, 4, 3),
  (5, 1, NULL, 5, 4),
  (1, 2, 2, 6, 0),
  (2, 2, NULL, 7, 1),
  (3, 2, NULL, 8, 2),
  (4, 2, NULL, 9, 3),
  (5, 2, NULL, 10, 4),
  (1, 3, 3, 11, 0),
  (2, 3, NULL, 12, 1),
  (3, 3, NULL, 13, 2),
  (4, 3, NULL, 14, 3),
  (5, 3, NULL, 15, 4),
  (1, 4, 4, 16, 0),
  (2, 4, NULL, 17, 1),
  (3, 4, NULL, 18, 2),
  (4, 4, NULL, 19, 3),
  (5, 4, NULL, 20, 4);

INSERT INTO progreso_racha (id_progreso_mision, meses_consecutivos_actuales, ultima_donacion_registrada) VALUES
  (1, 1, DATE_SUB(@hoy, INTERVAL 40 DAY)),
  (6, 1, DATE_SUB(@hoy, INTERVAL 10 DAY)),
  (11, 1, DATE_SUB(@hoy, INTERVAL 5 DAY)),
  (16, 1, DATE_SUB(@hoy, INTERVAL 2 DAY));

INSERT INTO progreso_completitud (id_progreso_mision) VALUES
  (4),
  (9),
  (14),
  (19);

-- progreso_completitud_categoria_cubierta: sin filas

INSERT INTO progreso_habil_donador (id_progreso_mision, mejor_donacion_registrada) VALUES
  (3, 0.000),
  (8, 0.000),
  (13, 0.000),
  (18, 0.000);

INSERT INTO progreso_donaciones_exitosas (donaciones_exitosas_actuales, id_progreso_mision) VALUES
  (1, 2),
  (0, 5),
  (0, 7),
  (0, 10),
  (0, 12),
  (0, 15),
  (0, 17),
  (0, 20);

-- Beneficiarios y donantes, con los mismos IDs y nombres que en Donaciones.
-- Solo aparece el Comedor Los Pibes: es la única entidad que recibió una
-- entrega confirmada (donación 1), y Incentivos se entera recién ahí.
INSERT INTO beneficiario (id_beneficiario, nombre) VALUES
  (1, 'Comedor Los Pibes');

INSERT INTO donante (id_progreso_asociado, solicitudes_donacion_hechas, id_donante, medio_contacto_preferido, nombre, contacto_preferido) VALUES
  (1, 3, 1, 'EMAIL', 'Ana Pérez', 'ana.perez@example.com'),
  (2, 1, 2, 'TELEFONO', 'Carlos Gómez', '+5491155550002'),
  (3, 1, 3, 'EMAIL', 'Lucía Fernández', 'lucia.fernandez@example.com'),
  (4, 2, 4, 'EMAIL', 'Distribuidora Sur S.A.', 'donaciones@distribuidorasur.example.com');

INSERT INTO donante_beneficiario (id_beneficiario, id_donante) VALUES
  (1, 1);

-- Una fila por donación: la crea el alta y se marca exitosa al confirmarse la
-- entrega. donacion_id evita contar dos veces el mismo evento reenviado.
INSERT INTO datos_donacion (cantidad_bienes, donacion_exitosa, fecha, id_datos_donacion, donacion_id, id_beneficiario, id_donante, categoria_bien) VALUES
  (6.000, FALSE, DATE_SUB(@hoy, INTERVAL 40 DAY), 1, 7, NULL, 1, 'VESTIMENTA'),
  (10.000, TRUE, DATE_SUB(@hoy, INTERVAL 25 DAY), 2, 1, 1, 1, 'ALIMENTOS'),
  (12.000, FALSE, DATE_SUB(@hoy, INTERVAL 25 DAY), 3, 2, NULL, 1, 'ALIMENTOS'),
  (15.000, FALSE, DATE_SUB(@hoy, INTERVAL 10 DAY), 4, 3, NULL, 2, 'VESTIMENTA'),
  (8.000, FALSE, DATE_SUB(@hoy, INTERVAL 5 DAY), 5, 4, NULL, 3, 'MOBILIARIO'),
  (12.000, FALSE, DATE_SUB(@hoy, INTERVAL 2 DAY), 6, 5, NULL, 4, 'ALIMENTOS'),
  (20.000, FALSE, DATE_SUB(@hoy, INTERVAL 2 DAY), 7, 6, NULL, 4, 'ALIMENTOS');

-- ranking: sin filas

-- Ranking del mes en curso (id_ranking nulo): una misión completada por cada
-- donante. Todavía no corrió ningún cierre mensual, por eso ranking está vacía.
INSERT INTO actividad_mensual_donante (cantidad, id_actividad_mensual_donante, id_ranking, posicion, id_donante) VALUES
  (1, 1, NULL, NULL, 1),
  (1, 2, NULL, NULL, 2),
  (1, 3, NULL, NULL, 3),
  (1, 4, NULL, NULL, 4);

-- La misión en curso de cada donante, ya resolubles las referencias.
UPDATE progreso_asociado SET id_progreso_mision_actual = 2 WHERE id_progreso_asociado = 1;
UPDATE progreso_asociado SET id_progreso_mision_actual = 7 WHERE id_progreso_asociado = 2;
UPDATE progreso_asociado SET id_progreso_mision_actual = 12 WHERE id_progreso_asociado = 3;
UPDATE progreso_asociado SET id_progreso_mision_actual = 17 WHERE id_progreso_asociado = 4;
