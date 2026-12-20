#!/usr/bin/env python3
"""Comprueba, desde los servidores de GitHub, qué canales de la lista responden.

Para cada canal: descarga la lista de reproducción (#EXTM3U), la de la primera calidad
y los primeros bytes del primer fragmento de vídeo. Solo avisa: nunca hace fallar la ejecución.
Los canales marcados con "solo" (por ejemplo ES) pueden negarse a responder fuera de ese país,
así que un fallo 403/451 en ellos se cuenta como «no verificable» y no como error.

Uso: verificar-canales.py <canales.json> <salida.txt> [salida.json]
"""
import concurrent.futures as cf
import json
import sys
import time
import urllib.error
import urllib.parse
import urllib.request

UA = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) LUZLINIS-TV-comprobacion"


def descargar(url, rango=None, limite=300_000, espera=15):
    cabeceras = {"User-Agent": UA}
    if rango:
        cabeceras["Range"] = rango
    peticion = urllib.request.Request(url, headers=cabeceras)
    with urllib.request.urlopen(peticion, timeout=espera) as r:
        return r.status, r.geturl(), r.read(limite)


def lineas_uri(texto):
    """Direcciones de una lista de reproducción: las líneas que no son comentarios ni están vacías."""
    return [l.strip() for l in texto.splitlines() if l.strip() and not l.startswith("#")]


def comprobar(canal):
    inicio = time.time()
    cid, url = canal["id"], canal["url"]
    try:
        estado, final, cuerpo = descargar(url)
        texto = cuerpo.decode("utf-8", "replace")
        if "#EXTM3U" not in texto[:200]:
            return {"id": cid, "ok": False, "detalle": f"HTTP {estado}, pero no es una lista HLS"}

        media_url, media = final, texto
        if "#EXT-X-STREAM-INF" in texto:
            lineas = texto.splitlines()
            variante = None
            for i, l in enumerate(lineas):
                if l.startswith("#EXT-X-STREAM-INF"):
                    for sig in lineas[i + 1:]:
                        if sig.strip() and not sig.startswith("#"):
                            variante = sig.strip()
                            break
                    break
            if variante is None:
                return {"id": cid, "ok": False, "detalle": "lista maestra sin calidades"}
            media_url = urllib.parse.urljoin(final, variante)
            estado, media_url, cuerpo = descargar(media_url)
            media = cuerpo.decode("utf-8", "replace")

        trozos = lineas_uri(media)
        if not trozos:
            return {"id": cid, "ok": False, "detalle": "la lista de la calidad no tiene fragmentos"}
        trozo = urllib.parse.urljoin(media_url, trozos[0])
        estado, _, datos = descargar(trozo, rango="bytes=0-2047", limite=4096)
        if estado not in (200, 206) or len(datos) < 188:
            return {"id": cid, "ok": False, "detalle": f"fragmento: HTTP {estado}, {len(datos)} bytes"}
        return {"id": cid, "ok": True, "detalle": f"responde ({int((time.time() - inicio) * 1000)} ms)"}
    except urllib.error.HTTPError as e:
        return {"id": cid, "ok": False, "codigo": e.code, "detalle": f"HTTP {e.code}"}
    except Exception as e:  # red, tiempo de espera, certificado…
        return {"id": cid, "ok": False, "detalle": f"{type(e).__name__}: {str(e)[:80]}"}


def main():
    ruta, salida = sys.argv[1], sys.argv[2]
    salida_json = sys.argv[3] if len(sys.argv) > 3 else None
    canales = json.load(open(ruta, encoding="utf-8"))["canales"]
    por_id = {c["id"]: c for c in canales}

    with cf.ThreadPoolExecutor(max_workers=6) as pool:
        resultados = list(pool.map(comprobar, canales))

    lineas, buenos, dudosos, malos = [], 0, [], []
    for r in resultados:
        c = por_id[r["id"]]
        geo = c.get("solo")
        if r["ok"]:
            buenos += 1
            lineas.append(f"OK        {c['nombre']}: {r['detalle']}")
        elif geo and r.get("codigo") in (401, 403, 451):
            dudosos.append(c["nombre"])
            lineas.append(f"NO-VERIF  {c['nombre']}: {r['detalle']} (solo se emite en {geo}; desde los servidores de GitHub no se puede comprobar)")
        else:
            malos.append(c["nombre"])
            lineas.append(f"FALLA     {c['nombre']}: {r['detalle']}")

    resumen = f"Canales que responden: {buenos} de {len(canales)}"
    if dudosos:
        resumen += f" · sin poder comprobar (solo en otro país): {len(dudosos)}"
    if malos:
        resumen += f" · con fallo: {len(malos)}"
    lineas.insert(0, resumen)

    with open(salida, "w", encoding="utf-8") as f:
        f.write("\n".join(lineas) + "\n")
    if salida_json:
        with open(salida_json, "w", encoding="utf-8") as f:
            json.dump(resultados, f, ensure_ascii=False, indent=1)

    print(resumen)
    for l in lineas[1:]:
        print(l)

    # Nota visible en la ejecución. Solo avisa: no hace fallar nada.
    texto = "\n".join(lineas).replace("%", "%25").replace("\r", "%0D").replace("\n", "%0A")
    nivel = "warning" if malos else "notice"
    print(f"::{nivel} title=Comprobación de canales::{texto}")


if __name__ == "__main__":
    main()
