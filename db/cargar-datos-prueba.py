"""Carga manual de los datos de la VM. Render se consulta solo por GET."""
import json
import os
from datetime import date, timedelta
from pathlib import Path
import subprocess
import sys
from urllib.request import urlopen

BASE = "https://tp-anual-dsi-grupo4-1.onrender.com"
CONTENEDOR = os.getenv("DONATRACK_MYSQL_CONTAINER", "donatrack-mysql")


def consultar(recurso):
    with urlopen(f"{BASE}/api/{recurso}", timeout=100) as respuesta:
        return json.load(respuesta)


def verificar_render():
    entregas = consultar("entregas")
    actual = sorted((e["idEntrega"], e["idDonacionAsociada"],
                     e["idEntidadBeneficiariaAsociada"], e["estadoEntrega"]) for e in entregas)
    if actual != [(1, 1, 1, "ENTREGADA"), (2, 7, 2, "FALLIDA")]:
        sys.exit("Las entregas de Render cambiaron. Revisá la base compartida antes de cargar.")
    rutas = consultar("rutas")
    if sorted((r["idRuta"], r["estadoRuta"]) for r in rutas) != [(1, "FINALIZADA"), (2, "FINALIZADA")]:
        sys.exit("Las rutas de Render cambiaron.")
    if consultar("eventos"):
        sys.exit("Hay eventos pendientes en Render. No se cargó MySQL.")
    por_id = {e["idEntrega"]: e for e in entregas}
    referencia = date.fromisoformat(por_id[1]["fecha"]) + timedelta(days=22)
    if date.fromisoformat(por_id[2]["fecha"]) != referencia - timedelta(days=37):
        sys.exit("Las fechas de las entregas no corresponden al mismo lote.")
    return referencia


def mysql(sql):
    proceso = subprocess.run(
        ["docker", "exec", "-i", CONTENEDOR, "sh", "-c",
         'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot -NB --skip-reconnect --default-character-set=utf8mb4'],
        input=sql.encode(), stdout=subprocess.PIPE, check=True)
    return proceso.stdout.decode().splitlines()


def cargar():
    tablas = mysql("""SELECT table_schema, table_name FROM information_schema.tables
        WHERE table_schema IN ('donaciones','incentivos','notificaciones')
        AND table_type='BASE TABLE';""")
    if {t.split("\t")[0] for t in tablas} != {"donaciones", "incentivos", "notificaciones"}:
        sys.exit("Faltan esquemas o tablas. Iniciá MySQL con docker-compose.integration.yml.")
    nombres = [".".join("`" + v.replace("`", "``") + "`" for v in t.split("\t")) for t in tablas]
    ocupadas = " UNION ALL ".join(
        f"SELECT {i} WHERE EXISTS (SELECT 1 FROM {t})" for i, t in enumerate(nombres))
    filas = mysql(ocupadas + ";")
    if filas:
        sys.exit("Carga cancelada. Hay datos en " + ", ".join(nombres[int(i)] for i in filas))
    referencia = verificar_render()
    datos = Path(__file__).with_name("datos-prueba.sql").read_text(encoding="utf-8")
    # NOW y CURDATE usan el día de la preparación remota, incluso en otra zona horaria.
    # La tabla temporal fuerza un error y rollback si hay otra carga o una validación falla.
    resultado = mysql(f"""
        SET time_zone = '-03:00';
        SET timestamp = UNIX_TIMESTAMP('{referencia} 14:30:00');
        USE donaciones;
        CREATE TEMPORARY TABLE validar (ok INT NOT NULL CHECK (ok = 1));
        INSERT INTO validar VALUES (GET_LOCK('donatrack_carga', 0));
        START TRANSACTION;
        INSERT INTO validar SELECT COUNT(*) = 0 FROM ({ocupadas}) AS existentes;
        {datos}
        USE donaciones;
        INSERT INTO validar SELECT COUNT(*) = 7 FROM donaciones.donacion;
        INSERT INTO validar SELECT COUNT(*) = 4 FROM incentivos.donante;
        INSERT INTO validar SELECT COUNT(*) = 15 FROM incentivos.mision;
        INSERT INTO validar SELECT COUNT(*) = 6 FROM notificaciones.notificacion;
        SELECT id, estado_actual FROM donaciones.donacion ORDER BY id;
        COMMIT;
    """)
    print(f"Carga completa en {CONTENEDOR}. Fecha de referencia de Render: {referencia}")
    print("\n".join(resultado))


if __name__ == "__main__":
    try:
        cargar()
    except (OSError, ValueError, KeyError, TypeError, subprocess.CalledProcessError) as error:
        sys.exit(f"No se pudo confirmar la carga. Revisá MySQL y Render. {error}")
