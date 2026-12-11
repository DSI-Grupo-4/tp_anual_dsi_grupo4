// =====================================================================
// DonaTrack - Datos de prueba del Servicio de Logística (MongoDB 7)
//
// Logística guarda sus datos en MongoDB (base "logistica"), así que no
// tiene script SQL. Este script carga la flota inicial: camiones y
// choferes disponibles para planificar rutas.
//
// Las entregas no se cargan acá: las crea Logística al recibir los lotes
// que envía el Servicio de Donaciones (por ejemplo, la donación 3 de
// datos-prueba.sql, que está asignada y pendiente de planificar).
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

// Capacidades: volumen en m3, altura en m y carga en kg.
db.camiones.insertMany([
  { _id: NumberInt(1), patente: "AB123CD", capacidadVolumenM3: NumberInt(30), alturaM: NumberInt(3), capacidadCargaKg: NumberInt(3500), estadoCamion: "DISPONIBLE" },
  { _id: NumberInt(2), patente: "AC456EF", capacidadVolumenM3: NumberInt(18), alturaM: NumberInt(3), capacidadCargaKg: NumberInt(2000), estadoCamion: "DISPONIBLE" },
  { _id: NumberInt(3), patente: "AD789GH", capacidadVolumenM3: NumberInt(12), alturaM: NumberInt(2), capacidadCargaKg: NumberInt(1200), estadoCamion: "DISPONIBLE" },
  { _id: NumberInt(4), patente: "KLM321",  capacidadVolumenM3: NumberInt(25), alturaM: NumberInt(3), capacidadCargaKg: NumberInt(3000), estadoCamion: "FUERA_DE_SERVICIO" }
]);

db.choferes.insertMany([
  { _id: NumberInt(1), nombre: "Diego Romero",   dni: NumberInt(27456789), habilitado: true },
  { _id: NumberInt(2), nombre: "Paula Acosta",   dni: NumberInt(32987654), habilitado: true },
  { _id: NumberInt(3), nombre: "Sergio Benítez", dni: NumberInt(29111333), habilitado: true },
  { _id: NumberInt(4), nombre: "Natalia Ríos",   dni: NumberInt(35222444), habilitado: false }
]);

// Secuencias de IDs: Logística toma el siguiente valor de esta colección al
// dar de alta un camión o un chofer, así que tienen que arrancar después de
// los IDs cargados arriba.
db.secuencias.updateOne({ _id: "camion" }, { $set: { valor: NumberLong("4") } }, { upsert: true });
db.secuencias.updateOne({ _id: "chofer" }, { $set: { valor: NumberLong("4") } }, { upsert: true });

print("Cargados " + db.camiones.countDocuments() + " camiones y " + db.choferes.countDocuments() + " choferes.");
