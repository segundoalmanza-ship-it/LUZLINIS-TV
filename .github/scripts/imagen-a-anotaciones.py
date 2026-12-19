#!/usr/bin/env python3
"""Convierte una captura PNG en notas de GitHub Actions (JPEG reducido, en base64 y troceado).

Sirve para poder ver una captura sin descargar el artefacto: cada nota lleva un trozo.
Uso: imagen-a-anotaciones.py <captura.png> <nombre>
"""
import base64
import io
import os
import sys

from PIL import Image

ruta, nombre = sys.argv[1], sys.argv[2]
if not os.path.exists(ruta):
    print(f"::warning title=Captura {nombre}::no existe {ruta}")
    sys.exit(0)

MAX_CARACTERES = 3800  # por nota (GitHub corta las notas largas)
MAX_PARTES = 9         # GitHub admite 10 notas por paso

im = Image.open(ruta).convert("RGB")
elegida = None
for ancho, calidad in ((640, 55), (640, 40), (512, 40), (480, 32), (400, 28), (320, 30), (256, 30)):
    alto = round(im.height * ancho / im.width)
    buf = io.BytesIO()
    im.resize((ancho, alto), Image.LANCZOS).save(buf, "JPEG", quality=calidad, optimize=True)
    b64 = base64.b64encode(buf.getvalue()).decode()
    elegida = (ancho, alto, b64)
    if len(b64) <= MAX_CARACTERES * MAX_PARTES:
        break

ancho, alto, b64 = elegida
partes = [b64[i:i + MAX_CARACTERES] for i in range(0, len(b64), MAX_CARACTERES)]
for i, parte in enumerate(partes, 1):
    print(f"::notice title=captura {nombre} {i}/{len(partes)} {ancho}x{alto}::{parte}")
