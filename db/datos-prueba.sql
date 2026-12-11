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
-- Incentivos no lleva datos: el catálogo de misiones se siembra solo al
-- arrancar el servicio y el perfil de cada donante se recupera desde
-- Donaciones la primera vez que se lo consulta.
-- =====================================================================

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

INSERT INTO entidad_beneficiaria (id, persona_juridica_id, descripcion, dir_calle, dir_numero, dir_ciudad, dir_provincia, activa) VALUES
  (1, 6,  'Comedor comunitario que sirve almuerzo a 120 personas por día', 'Av. Sáenz', '1500', 'Ciudad Autónoma de Buenos Aires', 'Ciudad Autónoma de Buenos Aires', TRUE),
  (2, 7,  'Hogar convivencial para 35 niñas y niños',                      'Calle 12',  '1340', 'La Plata',                        'Buenos Aires',                    TRUE),
  (3, 10, 'Centro comunitario con apoyo escolar y talleres',               'Mitre',     '780',  'Avellaneda',                      'Buenos Aires',                    TRUE);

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
