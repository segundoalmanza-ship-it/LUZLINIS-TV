#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
Baja de Wikimedia Commons las fotos libres de Suiza que se usan como fondos de pantalla.

Lee la lista de .github/fotos-suiza.json y, para cada foto:
  1. pregunta a Commons su licencia, su autor y la dirección de la versión de 3840 píxeles de ancho;
  2. se queda solo con las licencias libres (CC BY, CC BY-SA, CC0 o dominio público);
  3. baja el archivo tal cual (sin volver a comprimirlo), comprueba que es un JPEG que se abre bien y apunta sus datos.

Uso:  python3 fotos-suiza.py [carpeta-de-salida]      (por defecto «descargadas»)

Deja en la carpeta los JPEG (01-nombre.jpg, 02-nombre.jpg…) y «listado.json» con el autor, la licencia y la página
de cada foto. Se ejecuta en GitHub Actions (el servidor de GitHub llega a Wikimedia); luego las fotos se recortan a
16:9 y se reducen en otro paso, con calma.

Termina con error solo si se bajan menos de MINIMO fotos: una foto suelta que falle no estropea el resto.
"""
import hashlib
import html
import io
import json
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

from PIL import Image

QUE_HACER = os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "fotos-suiza.json")
API = "https://commons.wikimedia.org/w/api.php"
# Wikimedia pide identificarse con nombre del programa y una dirección de contacto.
AGENTE = (
    "LUZLINIS-TV/0.3 (https://github.com/segundoalmanza-ship-it/LUZLINIS-TV; "
    "fondos de pantalla de un launcher de Android TV; descarga unica) python-urllib"
)
ANCHO = 3840
MINIMO = 12
# Licencias que se aceptan (en minúsculas, al principio del nombre corto que da Commons).
LICENCIAS_LIBRES = ("cc by-sa", "cc by ", "cc0", "public domain", "pd ", "pd-")


def pedir(direccion, intentos=6):
    """Descarga una dirección. Si Wikimedia dice «espera» (429) o falla un momento (5xx), reintenta con pausas crecientes."""
    pausa = 4.0
    ultimo = None
    for intento in range(1, intentos + 1):
        try:
            peticion = urllib.request.Request(direccion, headers={"User-Agent": AGENTE, "Accept": "*/*"})
            with urllib.request.urlopen(peticion, timeout=120) as respuesta:
                return respuesta.read()
        except urllib.error.HTTPError as e:
            ultimo = "HTTP %s" % e.code
            if e.code not in (429, 500, 502, 503, 504):
                raise
            espera = pausa
            try:
                espera = max(espera, float(e.headers.get("Retry-After", "0")))
            except (TypeError, ValueError):
                pass
            print("   … %s, reintento %d/%d en %.0f s" % (ultimo, intento, intentos, espera), flush=True)
            time.sleep(espera)
            pausa *= 2
        except (urllib.error.URLError, TimeoutError, ConnectionError) as e:
            ultimo = type(e).__name__
            print("   … %s, reintento %d/%d en %.0f s" % (ultimo, intento, intentos, pausa), flush=True)
            time.sleep(pausa)
            pausa *= 2
    raise RuntimeError("no se pudo bajar (%s): %s" % (ultimo, direccion))


def limpiar(texto):
    """Quita las etiquetas HTML que Commons deja en el nombre del autor y deja una sola línea."""
    texto = re.sub(r"<[^>]+>", " ", texto or "")
    texto = html.unescape(texto)
    return re.sub(r"\s+", " ", texto).strip()


def consultar(archivos):
    """Datos de Commons (tamaño, miniatura de 3840, licencia, autor) de una lista de nombres de archivo."""
    resultado = {}
    for i in range(0, len(archivos), 40):
        trozo = archivos[i:i + 40]
        parametros = {
            "action": "query",
            "format": "json",
            "formatversion": "2",
            "titles": "|".join("File:" + a for a in trozo),
            "prop": "imageinfo",
            "iiprop": "url|size|mime|extmetadata",
            "iiurlwidth": str(ANCHO),
            "iiextmetadatafilter": "LicenseShortName|LicenseUrl|Artist|AttributionRequired|Restrictions",
        }
        datos = json.loads(pedir(API + "?" + urllib.parse.urlencode(parametros)).decode("utf-8"))
        cambios = {n["to"]: n["from"] for n in datos.get("query", {}).get("normalized", [])}
        for pagina in datos.get("query", {}).get("pages", []):
            titulo = pagina.get("title", "")
            original = cambios.get(titulo, titulo)
            resultado[original[5:] if original.startswith("File:") else original] = pagina
            resultado[titulo[5:] if titulo.startswith("File:") else titulo] = pagina
    return resultado


def licencia_libre(corta):
    c = (corta or "").strip().lower()
    return any(c.startswith(p) for p in LICENCIAS_LIBRES) or c in ("cc by", "cc0", "public domain")


def main():
    salida = sys.argv[1] if len(sys.argv) > 1 else "descargadas"
    os.makedirs(salida, exist_ok=True)
    with open(QUE_HACER, encoding="utf-8") as f:
        fotos = json.load(f)["fotos"]
    print("Fotos pedidas: %d" % len(fotos), flush=True)

    info = consultar([x["archivo"] for x in fotos])
    listado = []
    buenas = 0
    for n, foto in enumerate(fotos, 1):
        archivo = foto["archivo"]
        entrada = {"id": foto["id"], "archivo": archivo, "estado": "sin bajar"}
        listado.append(entrada)
        print("[%02d/%02d] %s" % (n, len(fotos), archivo), flush=True)
        try:
            pagina = info.get(archivo)
            if not pagina or "imageinfo" not in pagina:
                entrada["estado"] = "Commons no la tiene (cambió de nombre o se borró)"
                print("   ✗ " + entrada["estado"], flush=True)
                continue
            datos = pagina["imageinfo"][0]
            meta = datos.get("extmetadata", {})
            licencia = limpiar(meta.get("LicenseShortName", {}).get("value", ""))
            entrada.update(
                {
                    "autor": limpiar(meta.get("Artist", {}).get("value", "")) or "desconocido",
                    "licencia": licencia,
                    "licencia_url": limpiar(meta.get("LicenseUrl", {}).get("value", "")),
                    "pagina": datos.get("descriptionurl", ""),
                    "original_ancho": datos.get("width"),
                    "original_alto": datos.get("height"),
                    "restricciones": limpiar(meta.get("Restrictions", {}).get("value", "")),
                }
            )
            print("   %s × %s · %s · %s" % (datos.get("width"), datos.get("height"), licencia or "¿licencia?", entrada["autor"][:50]), flush=True)
            if datos.get("mime") != "image/jpeg":
                entrada["estado"] = "no es JPEG (%s)" % datos.get("mime")
                print("   ✗ " + entrada["estado"], flush=True)
                continue
            if not licencia_libre(licencia):
                entrada["estado"] = "licencia no aceptada (%s)" % (licencia or "ninguna")
                print("   ✗ " + entrada["estado"], flush=True)
                continue
            if entrada["restricciones"]:
                entrada["estado"] = "tiene restricciones (%s)" % entrada["restricciones"]
                print("   ✗ " + entrada["estado"], flush=True)
                continue

            direccion = datos.get("thumburl") or datos["url"]
            contenido = pedir(direccion)
            imagen = Image.open(io.BytesIO(contenido))
            if imagen.format != "JPEG":
                entrada["estado"] = "lo bajado no es JPEG (%s)" % imagen.format
                print("   ✗ " + entrada["estado"], flush=True)
                continue
            imagen.load()  # si el archivo está cortado, falla aquí
            ancho, alto = imagen.size
            if ancho < 1920:
                entrada["estado"] = "muy pequeña (%d × %d)" % (ancho, alto)
                print("   ✗ " + entrada["estado"], flush=True)
                continue
            nombre = "%02d-%s.jpg" % (n, foto["id"])
            with open(os.path.join(salida, nombre), "wb") as f:
                f.write(contenido)
            entrada.update(
                {
                    "fichero": nombre,
                    "ancho": ancho,
                    "alto": alto,
                    "bytes": len(contenido),
                    "sha256": hashlib.sha256(contenido).hexdigest(),
                    "estado": "ok",
                }
            )
            buenas += 1
            print("   ✓ %s (%d × %d, %.1f MB)" % (nombre, ancho, alto, len(contenido) / 1e6), flush=True)
        except Exception as e:  # una foto que falla no debe tirar abajo a las demás
            entrada["estado"] = "error: %s: %s" % (type(e).__name__, str(e)[:200])
            print("   ✗ " + entrada["estado"], flush=True)
        time.sleep(1.5)  # sin prisa: Wikimedia pide no machacar sus servidores

    with open(os.path.join(salida, "listado.json"), "w", encoding="utf-8") as f:
        json.dump(listado, f, ensure_ascii=False, indent=1)
    print("\nBajadas bien: %d de %d" % (buenas, len(fotos)), flush=True)
    for e in listado:
        if e["estado"] != "ok":
            print("  - %s: %s" % (e["id"], e["estado"]))
    if buenas < MINIMO:
        print("Se bajaron menos de %d fotos: algo falla." % MINIMO)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
