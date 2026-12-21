#!/bin/sh
# Regenera todos los recursos del mod (texturas, modelos, recetas, idioma, sonidos y el registro Java).
set -e
cd "$(dirname "$0")/.."
python3 herramientas/generar_datos.py
python3 herramientas/generar_texturas.py
python3 herramientas/v2_texturas.py
python3 herramientas/v7_texturas.py
python3 herramientas/v2_catalogo.py
python3 herramientas/v2_sonidos.py
python3 herramientas/v3_incendios.py
python3 herramientas/v4_clima.py
python3 herramientas/v5_lluvia.py
python3 herramientas/v6_ambiente.py
python3 herramientas/v7_ciudad.py
python3 herramientas/v8_invierno_policia.py
python3 herramientas/v9_incendios.py
python3 herramientas/v10_ciudades.py
python3 herramientas/v11_vida.py
python3 herramientas/v12_realismo.py
