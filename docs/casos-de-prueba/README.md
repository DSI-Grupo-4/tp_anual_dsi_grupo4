# Casos de prueba

El fuente del documento de casos de prueba vive acá, en Markdown, para que se pueda editar
y revisar como cualquier otro archivo del repositorio. El `.docx` que se entrega es un
producto de este fuente, no al revés.

| Archivo | Para qué sirve |
|---|---|
| `casos-de-prueba.md` | El documento. Es lo único que hay que editar al agregar o cambiar un caso. |
| `armar-docx.py` | Lo convierte en un Word con estilos propios (Título 1 y 2, tabla con cuadrícula, A4). |

## Regenerar el Word

```
pip install --user python-docx        # una sola vez
python3 docs/casos-de-prueba/armar-docx.py "ruta/al/DonaTrack — Casos de prueba.docx"
```

Sin argumento deja el `.docx` al lado del fuente. No hace falta Docker ni LibreOffice: el
documento se escribe directo, sin pasar por HTML, así que sale con los estilos propios de
Word y se puede editar a mano sin pelearse con el formato.

Si después de editar el Word hay que volver a generarlo, los cambios hechos a mano **se
pierden**: conviene volcarlos primero al Markdown.

## Mantener los números al día

Los totales de la sección "Suite automatizada" (clases, métodos y clases de integración o
web) salen de contar las anotaciones `@Test` y `@ParameterizedTest` de cada módulo. Para
recalcularlos antes de una entrega:

```
grep -rhc --include='*.java' -E '^\s*@(Test|ParameterizedTest)\b' \
  servicio-*/src/test servicio-web/src/test | paste -sd+ | bc
```

Y para verificar que toda clase citada en el documento sigue existiendo:

```
grep -oE '[A-Z][A-Za-z0-9]*Test' docs/casos-de-prueba/casos-de-prueba.md | sort -u |
  while read -r c; do
    find . -name "$c.java" -path '*/src/test/*' | grep -q . || echo "no existe: $c"
  done
```
