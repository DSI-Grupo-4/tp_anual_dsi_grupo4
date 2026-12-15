#!/usr/bin/env python3
"""Genera el documento de casos de prueba en Word a partir de casos-de-prueba.md.

  pip install --user python-docx
  python3 docs/casos-de-prueba/armar-docx.py ["ruta/al/destino.docx"]

Sin argumento deja el .docx al lado del fuente. Se escribe el .docx directo, sin
pasar por HTML, para que el documento salga con los estilos propios de Word
(Titulo 1, Titulo 2, Tabla con cuadricula) y se pueda editar como cualquier otro.
"""
import pathlib
import re
import sys

from docx import Document
from docx.enum.table import WD_TABLE_ALIGNMENT
from docx.enum.text import WD_ALIGN_PARAGRAPH
from docx.oxml.ns import qn
from docx.shared import Cm, Pt, RGBColor

AQUI = pathlib.Path(__file__).resolve().parent

VIOLETA = RGBColor(0x5B, 0x16, 0xE0)
VIOLETA_OSCURO = RGBColor(0x2F, 0x10, 0x65)
GRIS_ENCABEZADO = "EFECFA"

# Ancho de cada columna segun el primer encabezado de la tabla, en centimetros.
# Cada juego suma 18, que es el ancho util de una A4 con margenes de 1,5 cm.
ANCHOS = {
    "ID": [1.9, 2.7, 4.2, 5.1, 4.1],
    "Servicio": [3.4, 2.6, 2.8, 3.4, 5.8],
    "Entrega": [2.0, 7.0, 9.0],
}


def sombrear(celda, color):
    tc = celda._tc.get_or_add_tcPr()
    sombra = tc.makeelement(qn("w:shd"), {})
    sombra.set(qn("w:val"), "clear")
    sombra.set(qn("w:fill"), color)
    tc.append(sombra)


def escribir_inline(parrafo, texto, base_negrita=False):
    """Interpreta **negrita**, *cursiva* y `monoespaciado` de Markdown."""
    for trozo in re.split(r"(\*\*.+?\*\*|(?<!\*)\*[^*]+?\*|`[^`]+?`)", texto):
        if not trozo:
            continue
        if trozo.startswith("**") and trozo.endswith("**"):
            r = parrafo.add_run(trozo[2:-2]); r.bold = True
        elif trozo.startswith("`") and trozo.endswith("`"):
            r = parrafo.add_run(trozo[1:-1]); r.font.name = "Consolas"; r.font.size = Pt(8.5)
        elif trozo.startswith("*") and trozo.endswith("*"):
            r = parrafo.add_run(trozo[1:-1]); r.italic = True
        else:
            r = parrafo.add_run(trozo)
        if base_negrita:
            r.bold = True


def filas_de_tabla(lineas, i):
    """Devuelve (filas, i_siguiente) a partir de una tabla de Markdown."""
    filas = []
    while i < len(lineas) and lineas[i].startswith("|"):
        cruda = lineas[i].strip().strip("|")
        if not re.fullmatch(r"[\s|:-]+", lineas[i]):
            filas.append([c.strip() for c in cruda.split("|")])
        i += 1
    return filas, i


def agregar_tabla(doc, filas):
    anchos = ANCHOS.get(filas[0][0], None)
    tabla = doc.add_table(rows=0, cols=len(filas[0]))
    tabla.style = "Table Grid"
    tabla.alignment = WD_TABLE_ALIGNMENT.CENTER
    tabla.autofit = anchos is None

    for n, fila in enumerate(filas):
        celdas = tabla.add_row().cells
        for j, texto in enumerate(fila):
            if anchos and j < len(anchos):
                celdas[j].width = Cm(anchos[j])
            p = celdas[j].paragraphs[0]
            p.paragraph_format.space_after = Pt(2)
            escribir_inline(p, texto, base_negrita=(n == 0))
            for r in p.runs:
                r.font.size = Pt(8)
                if n == 0:
                    r.font.color.rgb = VIOLETA_OSCURO
                elif j == 0 and filas[0][0] == "ID":
                    r.bold = True
                    r.font.color.rgb = VIOLETA_OSCURO
            if n == 0:
                sombrear(celdas[j], GRIS_ENCABEZADO)
    # Que el encabezado se repita si la tabla se parte entre paginas.
    tabla.rows[0]._tr.get_or_add_trPr().append(tabla.rows[0]._tr.makeelement(qn("w:tblHeader"), {}))
    return tabla


def main():
    lineas = (AQUI / "casos-de-prueba.md").read_text(encoding="utf-8").splitlines()
    doc = Document()

    normal = doc.styles["Normal"]
    normal.font.name = "Calibri"
    normal.font.size = Pt(10)

    for seccion in doc.sections:
        # La plantilla de python-docx viene en tamano carta.
        seccion.page_width = Cm(21.0)
        seccion.page_height = Cm(29.7)
        seccion.top_margin = seccion.bottom_margin = Cm(1.8)
        seccion.left_margin = seccion.right_margin = Cm(1.5)

    i = 0
    while i < len(lineas):
        linea = lineas[i]

        if linea.startswith("|"):
            filas, i = filas_de_tabla(lineas, i)
            agregar_tabla(doc, filas)
            doc.add_paragraph()
            continue

        if linea.startswith("```"):
            i += 1
            codigo = []
            while i < len(lineas) and not lineas[i].startswith("```"):
                codigo.append(lineas[i])
                i += 1
            i += 1
            p = doc.add_paragraph()
            p.paragraph_format.left_indent = Cm(0.5)
            r = p.add_run("\n".join(codigo))
            r.font.name = "Consolas"
            r.font.size = Pt(9)
            continue

        if linea.startswith('<div class="salto">'):
            doc.add_page_break()
            i += 1
            continue

        if linea.startswith("### "):
            doc.add_heading(linea[4:], level=3).runs[0].font.color.rgb = VIOLETA_OSCURO
        elif linea.startswith("## "):
            doc.add_heading(linea[3:], level=2).runs[0].font.color.rgb = VIOLETA
        elif linea.startswith("# "):
            doc.add_heading(linea[2:], level=1).runs[0].font.color.rgb = VIOLETA_OSCURO
        elif linea.startswith("- "):
            # Un item puede venir cortado en varias lineas; las continuaciones
            # vienen sangradas y hay que pegarlas, o Word las toma como items nuevos.
            bloque = [linea[2:]]
            while i + 1 < len(lineas) and lineas[i + 1].startswith("  ") and lineas[i + 1].strip():
                i += 1
                bloque.append(lineas[i].strip())
            p = doc.add_paragraph(style="List Bullet")
            escribir_inline(p, " ".join(bloque))
        elif linea.strip():
            bloque = [linea]
            while i + 1 < len(lineas) and lineas[i + 1].strip() and not re.match(r"[-#|`<]", lineas[i + 1]):
                i += 1
                bloque.append(lineas[i].strip())
            p = doc.add_paragraph()
            p.alignment = WD_ALIGN_PARAGRAPH.JUSTIFY
            escribir_inline(p, " ".join(bloque))
        i += 1

    destino = pathlib.Path(sys.argv[1]) if len(sys.argv) > 1 else AQUI / "DonaTrack - Casos de prueba.docx"
    doc.save(destino)
    print(f"Word generado en: {destino}")


if __name__ == "__main__":
    main()
