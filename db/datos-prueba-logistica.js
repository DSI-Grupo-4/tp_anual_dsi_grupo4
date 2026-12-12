// =====================================================================
// DonaTrack - Datos de prueba del Servicio de Logística (MongoDB 7)
//
// Logística guarda sus datos en MongoDB (base "logistica"), así que no
// tiene script SQL. Este script carga la flota (camiones y choferes) y el
// historial de reparto que corresponde a las donaciones de datos-prueba.sql:
//
//   - entrega 1: la donación 1, entregada al Comedor Los Pibes, con foto.
//     Es la que alimenta la galería y el mapa públicos de la portada.
//   - entrega 2: la donación 7, que no se pudo entregar en el Hogar San
//     José y volvió al depósito. Queda REPLANIFICABLE, así que la próxima
//     corrida del planificador la vuelve a tomar.
//
// La donación 3 (asignada y pendiente de planificar) queda a propósito sin
// entrega: se crea al enviar el lote desde el Servicio de Donaciones, que
// es el camino que conviene mostrar en vivo.
//
// Requiere la base vacía: los IDs son fijos.
//
// Las fechas son relativas al día en que se ejecuta el script y se arman en
// el huso de los servicios (-03:00), no en el del contenedor: mongosh corre
// en UTC y una medianoche UTC se lee como el día anterior desde la JVM.
//
// Uso:  mongosh "mongodb://localhost:27017/logistica" db/datos-prueba-logistica.js
// Con el contenedor del proyecto:
//       docker cp db/datos-prueba-logistica.js donatrack-mongo:/tmp/datos.js
//       docker exec donatrack-mongo mongosh logistica --quiet /tmp/datos.js
// =====================================================================

db = db.getSiblingDB("logistica");

if (db.camiones.countDocuments() > 0 || db.choferes.countDocuments() > 0) {
  print("La base logistica ya tiene camiones o choferes: no se cargan datos de prueba.");
  quit(1);
}

// ---------------------------------------------------------------------
// Fechas en el huso de los servicios (-03:00)
// ---------------------------------------------------------------------

const HUSO_SERVICIOS = "-03:00";

function dosDigitos(n) {
  return (n < 10 ? "0" : "") + n;
}

// El día calendario de hace `dias` días visto desde -03:00.
function diaEnHusoServicios(dias) {
  const corrimiento = 3 * 60 * 60 * 1000;
  return new Date(Date.now() - dias * 86400000 - corrimiento).toISOString().slice(0, 10);
}

// LocalDate: medianoche local, que es como la escribe Spring Data.
function fecha(dias) {
  return new Date(diaEnHusoServicios(dias) + "T00:00:00" + HUSO_SERVICIOS);
}

// LocalDateTime: hora local del día indicado.
function instante(dias, hora, minuto) {
  return new Date(diaEnHusoServicios(dias) + "T" + dosDigitos(hora) + ":" + dosDigitos(minuto)
      + ":00" + HUSO_SERVICIOS);
}

// ---------------------------------------------------------------------
// Flota
// ---------------------------------------------------------------------

const CAMION = "ar.edu.utn.frba.dds.logistica.domain.rutas.Camion";
const CHOFER = "ar.edu.utn.frba.dds.logistica.domain.rutas.Chofer";
const ENTREGA = "ar.edu.utn.frba.dds.logistica.domain.rutas.Entrega";
const RUTA = "ar.edu.utn.frba.dds.logistica.domain.rutas.Ruta";

// Capacidades: volumen en m3, altura en m y carga en kg.
// Los tres camiones habilitados quedan DISPONIBLE porque las dos rutas de
// abajo ya terminaron; un camión en una ruta INICIADA tendría que estar EN_RUTA.
db.camiones.insertMany([
  { _id: NumberInt(1), patente: "AB123CD", capacidadVolumenM3: NumberInt(30), alturaM: NumberInt(3), capacidadCargaKg: NumberInt(3500), estadoCamion: "DISPONIBLE",        _class: CAMION },
  { _id: NumberInt(2), patente: "AC456EF", capacidadVolumenM3: NumberInt(18), alturaM: NumberInt(3), capacidadCargaKg: NumberInt(2000), estadoCamion: "DISPONIBLE",        _class: CAMION },
  { _id: NumberInt(3), patente: "AD789GH", capacidadVolumenM3: NumberInt(12), alturaM: NumberInt(2), capacidadCargaKg: NumberInt(1200), estadoCamion: "DISPONIBLE",        _class: CAMION },
  { _id: NumberInt(4), patente: "KLM321",  capacidadVolumenM3: NumberInt(25), alturaM: NumberInt(3), capacidadCargaKg: NumberInt(3000), estadoCamion: "FUERA_DE_SERVICIO", _class: CAMION }
]);

db.choferes.insertMany([
  { _id: NumberInt(1), nombre: "Diego Romero",   dni: NumberInt(27456789), habilitado: true,  _class: CHOFER },
  { _id: NumberInt(2), nombre: "Paula Acosta",   dni: NumberInt(32987654), habilitado: true,  _class: CHOFER },
  { _id: NumberInt(3), nombre: "Sergio Benítez", dni: NumberInt(29111333), habilitado: true,  _class: CHOFER },
  { _id: NumberInt(4), nombre: "Natalia Ríos",   dni: NumberInt(35222444), habilitado: false, _class: CHOFER }
]);

// ---------------------------------------------------------------------
// Foto de la entrega 1 (GridFS)
// ---------------------------------------------------------------------
// La galería pública solo muestra entregas con foto, y la sirve por
// /api/fotos/{id}, así que la imagen tiene que existir de verdad en GridFS:
// una URL inventada daría 404 en la portada. Es un PNG de 320x240 que hace
// de marcador de posición, no una foto real de una entrega.

const ID_FOTO = ObjectId("000000000000000000000f01");
const PNG_BASE64 =
    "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" +
    "RU5ErkJggg==";
const BYTES_FOTO = BinData(0, PNG_BASE64);

db.fs.files.insertOne({
  _id: ID_FOTO,
  length: NumberLong(String(BYTES_FOTO.length())),
  chunkSize: NumberInt(261120),
  uploadDate: instante(22, 14, 31),
  filename: "entrega-1.png",
  metadata: { _contentType: "image/png" }
});
db.fs.chunks.insertOne({ files_id: ID_FOTO, n: NumberInt(0), data: BYTES_FOTO });

// URL absoluta, igual a la que arma FotoService con logistica.public-base-url.
// Si el servicio se publica en otro host hay que regenerarla: la galería
// descarta cualquier URL que no sea http(s).
const URL_FOTO = "http://localhost:8083/api/fotos/" + ID_FOTO.toHexString();

// ---------------------------------------------------------------------
// Entregas
// ---------------------------------------------------------------------
// Las coordenadas son aproximadas, al nivel de cuadra: alcanzan para ubicar
// el pin en el mapa público. direccionDestino copia la sede de la entidad en
// el momento del envío, por eso vive acá y no se vuelve a leer de Donaciones.

function direccion(calle, numero, ciudad, provincia, latitud, longitud) {
  return {
    calle: calle,
    numero: numero,
    ciudad: { nombre: ciudad, provincia: { nombre: provincia } },
    latitud: latitud,
    longitud: longitud
  };
}

const SEDE_COMEDOR = direccion("Av. Sáenz", "1500", "Ciudad Autónoma de Buenos Aires",
    "Ciudad Autónoma de Buenos Aires", -34.6490, -58.4120);
const SEDE_HOGAR = direccion("Calle 12", "1340", "La Plata", "Buenos Aires", -34.9215, -57.9565);

db.entregas.insertMany([
  {
    _id: NumberInt(1),
    idDonacionAsociada: NumberInt(1),
    idEntidadBeneficiariaAsociada: NumberInt(1),
    direccionDestino: SEDE_COMEDOR,
    estadoEntrega: "ENTREGADA",
    fecha: fecha(22),
    fechaHoraEntrega: instante(22, 14, 30),
    seguimientoUrl: "http://localhost:8083/api/rutas/1/seguimiento",
    fotos: [{ url: URL_FOTO, fecha: fecha(22) }],
    camionEntrega: DBRef("camiones", NumberInt(1)),
    pesoKG: NumberInt(10),
    volumenM3: NumberInt(1),
    alturaM: NumberInt(1),
    _class: ENTREGA
  },
  {
    // No se pudo entregar y la donación volvió al depósito: REPLANIFICABLE es
    // el estado con el que Entrega.reingresarADeposito() la deja lista para
    // que el planificador la tome de nuevo.
    _id: NumberInt(2),
    idDonacionAsociada: NumberInt(7),
    idEntidadBeneficiariaAsociada: NumberInt(2),
    direccionDestino: SEDE_HOGAR,
    estadoEntrega: "REPLANIFICABLE",
    fecha: fecha(37),
    seguimientoUrl: "http://localhost:8083/api/rutas/2/seguimiento",
    fotos: [],
    camionEntrega: DBRef("camiones", NumberInt(2)),
    pesoKG: NumberInt(3),
    volumenM3: NumberInt(1),
    alturaM: NumberInt(1),
    justificacionFallo: "Tocamos timbre pero nadie respondió",
    _class: ENTREGA
  }
]);

// ---------------------------------------------------------------------
// Rutas
// ---------------------------------------------------------------------
// Las paradas van embebidas en la ruta; las entregas, referenciadas, porque
// cada una conserva su propio estado y se consulta por separado.

function parada(numero, idEntidad, direccionDestino, idsEntrega) {
  return {
    idParada: NumberInt(numero),
    numeroParada: NumberInt(numero),
    idEntidadBeneficiariaAsociada: NumberInt(idEntidad),
    direccion: direccionDestino,
    entregas: idsEntrega.map(i => DBRef("entregas", NumberInt(i)))
  };
}

db.rutas.insertMany([
  {
    _id: NumberInt(1),
    camionAsociado: DBRef("camiones", NumberInt(1)),
    chofer: DBRef("choferes", NumberInt(1)),
    fecha: fecha(22),
    paradas: [parada(1, 1, SEDE_COMEDOR, [1])],
    estadoRuta: "FINALIZADA",
    _class: RUTA
  },
  {
    _id: NumberInt(2),
    camionAsociado: DBRef("camiones", NumberInt(2)),
    chofer: DBRef("choferes", NumberInt(2)),
    fecha: fecha(37),
    paradas: [parada(1, 2, SEDE_HOGAR, [2])],
    estadoRuta: "FINALIZADA",
    _class: RUTA
  }
]);

// ---------------------------------------------------------------------
// Secuencias de IDs
// ---------------------------------------------------------------------
// Logística toma el siguiente valor de esta colección al dar de alta un
// camión, un chofer, una entrega o una ruta, así que tienen que arrancar
// después de los IDs cargados arriba.

db.secuencias.updateOne({ _id: "camion" },  { $set: { valor: NumberLong("4") } }, { upsert: true });
db.secuencias.updateOne({ _id: "chofer" },  { $set: { valor: NumberLong("4") } }, { upsert: true });
db.secuencias.updateOne({ _id: "entrega" }, { $set: { valor: NumberLong("2") } }, { upsert: true });
db.secuencias.updateOne({ _id: "ruta" },    { $set: { valor: NumberLong("2") } }, { upsert: true });

print("Cargados " + db.camiones.countDocuments() + " camiones, "
    + db.choferes.countDocuments() + " choferes, "
    + db.entregas.countDocuments() + " entregas y "
    + db.rutas.countDocuments() + " rutas.");
