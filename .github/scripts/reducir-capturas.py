#!/usr/bin/env python3
"""Reduce las capturas PNG de la prueba a JPEG de 1280 px de ancho (pesan mucho menos).

Uso: reducir-capturas.py <carpeta-con-png> <carpeta-de-salida>
"""
import pathlib
import sys

from PIL import Image

origen, destino = pathlib.Path(sys.argv[1]), pathlib.Path(sys.argv[2])
destino.mkdir(parents=True, exist_ok=True)

for png in sorted(origen.glob("*.png")):
    try:
        imagen = Image.open(png).convert("RGB")
        if imagen.width > 1280:
            imagen = imagen.resize((1280, round(imagen.height * 1280 / imagen.width)), Image.LANCZOS)
        imagen.save(destino / (png.stem + ".jpg"), "JPEG", quality=86)
        print("reducida", png.name, imagen.size)
    except Exception as e:  # una captura rota no debe impedir publicar las demás
        print("no se pudo reducir", png.name, type(e).__name__, e)
