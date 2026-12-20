#!/usr/bin/env python3
"""Resume un informe de caída (minidump de Breakpad/Crashpad, como los que deja el emulador de Android) sin
necesitar ninguna herramienta externa: señal que lo mató, en qué biblioteca ocurrió y un rastro aproximado de la
pila (direcciones de retorno que caen dentro de alguna biblioteca).

Uso: minidump-resumen.py <archivo.dmp>
"""
import struct
import sys

SENALES = {1: 'SIGHUP', 2: 'SIGINT', 3: 'SIGQUIT', 4: 'SIGILL', 5: 'SIGTRAP', 6: 'SIGABRT', 7: 'SIGBUS',
           8: 'SIGFPE', 9: 'SIGKILL', 11: 'SIGSEGV', 13: 'SIGPIPE', 15: 'SIGTERM', 31: 'SIGSYS',
           0xFFFFFFFF: 'volcado pedido (sin fallo)'}

TIPOS_TEXTO = {
    0x47670004: 'estado del proceso (/proc/pid/status)',
    0x47670006: 'línea de órdenes',
}
TIPO_MAPAS = 0x47670009


def u32(b, o):
    return struct.unpack_from('<I', b, o)[0]


def u64(b, o):
    return struct.unpack_from('<Q', b, o)[0]


def cadena_utf16(b, rva):
    n = u32(b, rva)
    return b[rva + 4:rva + 4 + n].decode('utf-16-le', 'replace')


def principal(ruta):
    with open(ruta, 'rb') as f:
        b = f.read()
    if b[:4] != b'MDMP':
        print('no es un informe de caída (falta la firma MDMP); tamaño %d bytes' % len(b))
        return
    n_flujos, rva_dir = u32(b, 8), u32(b, 12)
    print('informe de %d bytes, %d secciones' % (len(b), n_flujos))
    flujos = {}
    for i in range(n_flujos):
        tipo, tam, rva = struct.unpack_from('<III', b, rva_dir + 12 * i)
        flujos.setdefault(tipo, []).append((tam, rva))

    # Bibliotecas cargadas: (inicio, fin, nombre)
    modulos = []
    for tam, rva in flujos.get(4, []):
        cuantos = u32(b, rva)
        for i in range(cuantos):
            o = rva + 4 + 108 * i
            base, tam_img = u64(b, o), u32(b, o + 8)
            nombre = cadena_utf16(b, u32(b, o + 20))
            modulos.append((base, base + tam_img, nombre))
    print('%d bibliotecas cargadas' % len(modulos))

    def donde(direccion):
        for ini, fin, nombre in modulos:
            if ini <= direccion < fin:
                return '%s+0x%x' % (nombre.rsplit('/', 1)[-1], direccion - ini)
        return None

    rsp = rip = 0
    for tam, rva in flujos.get(6, []):
        hilo = u32(b, rva)
        codigo = u32(b, rva + 8)
        direccion = u64(b, rva + 24)
        print('señal: %s (código %d)   dirección del fallo: 0x%x   hilo: %d' % (
            SENALES.get(codigo, '?'), codigo, direccion, hilo))
        print('  fallo en: %s' % (donde(direccion) or 'fuera de las bibliotecas'))
        ctx_tam, ctx_rva = u32(b, rva + 160), u32(b, rva + 164)
        if ctx_tam >= 0x100:
            rsp, rip = u64(b, ctx_rva + 0x98), u64(b, ctx_rva + 0xF8)
            print('  instrucción en: 0x%x = %s   pila en: 0x%x' % (rip, donde(rip) or 'fuera de las bibliotecas', rsp))

    # Rastro aproximado: palabras de la pila que apuntan dentro de una biblioteca.
    if rsp:
        regiones = []
        for tam, rva in flujos.get(5, []):
            for i in range(u32(b, rva)):
                o = rva + 4 + 16 * i
                regiones.append((u64(b, o), u32(b, o + 8), u32(b, o + 12)))
        for ini, tam_mem, rva_mem in regiones:
            if ini <= rsp < ini + tam_mem:
                datos = b[rva_mem + (rsp - ini):rva_mem + min(tam_mem, (rsp - ini) + 16384)]
                vistos = []
                for i in range(0, len(datos) - 7, 8):
                    sitio = donde(struct.unpack_from('<Q', datos, i)[0])
                    if sitio and (not vistos or vistos[-1] != sitio):
                        vistos.append(sitio)
                    if len(vistos) >= 30:
                        break
                print('rastro aproximado de la pila:')
                for v in vistos:
                    print('   ' + v)
                break

    for tipo, titulo in TIPOS_TEXTO.items():
        for tam, rva in flujos.get(tipo, []):
            print('== %s' % titulo)
            texto = b[rva:rva + min(tam, 2500)].decode('utf-8', 'replace')
            print('\n'.join(texto.splitlines()[:40]))
    for tam, rva in flujos.get(TIPO_MAPAS, []):
        texto = b[rva:rva + tam].decode('utf-8', 'replace')
        grandes = []
        for linea in texto.splitlines():
            partes = linea.split()
            if len(partes) >= 1 and '-' in partes[0]:
                try:
                    a, z = partes[0].split('-')
                    grandes.append((int(z, 16) - int(a, 16), linea))
                except ValueError:
                    pass
        grandes.sort(reverse=True)
        print('== las 8 zonas de memoria más grandes (de %d)' % len(grandes))
        for tam_zona, linea in grandes[:8]:
            print('   %d MB  %s' % (tam_zona // 1048576, linea[:150]))


if __name__ == '__main__':
    if len(sys.argv) != 2:
        print(__doc__)
        sys.exit(2)
    try:
        principal(sys.argv[1])
    except Exception as e:  # un informe raro no debe tirar la prueba
        print('no se pudo leer el informe: %r' % (e,))
