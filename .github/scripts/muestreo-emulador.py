#!/usr/bin/env python3
"""Mide al emulador mientras corre la prueba: memoria del equipo y del proceso qemu, ficheros que tiene abiertos
(sobre todo los de memoria compartida y los borrados) y memoria del grupo de la prueba (cgroup).

Uso:
  muestreo-emulador.py <muestras.txt> <estado.txt> [segundos]   mide cada [segundos] hasta que lo paren
  muestreo-emulador.py resumen <muestras.txt>                   resume las muestras por fases («# fase …»)

«muestras.txt» recibe una línea por medida. «estado.txt» se reescribe cada pocos segundos, y solo mientras el
emulador vive, con el detalle de lo que tiene abierto: así, tras una caída, queda cómo estaba justo antes.
"""
import os
import re
import sys
import time


def leer(ruta):
    try:
        with open(ruta, 'rb') as f:
            return f.read().decode('utf-8', 'replace')
    except OSError:
        return ''


def meminfo():
    d = {}
    for linea in leer('/proc/meminfo').splitlines():
        clave, _, valor = linea.partition(':')
        try:
            d[clave] = int(valor.split()[0]) // 1024
        except (ValueError, IndexError):
            pass
    return d


def pid_qemu():
    for p in os.listdir('/proc'):
        if p.isdigit() and leer('/proc/%s/comm' % p).startswith('qemu-system'):
            return int(p)
    return 0


def estado_proceso(pid):
    d = {}
    for linea in leer('/proc/%d/status' % pid).splitlines():
        clave, _, valor = linea.partition(':')
        partes = valor.split()
        if partes:
            try:
                d[clave] = int(partes[0])
            except ValueError:
                d[clave] = partes[0]
    return d


def ficheros_abiertos(pid):
    """Cuenta los ficheros abiertos y suma el tamaño de los de memoria compartida o borrados."""
    total, memfd, borrados, shm = 0, [0, 0], [0, 0], [0, 0]
    grandes = []
    try:
        fds = os.listdir('/proc/%d/fd' % pid)
    except OSError:
        return None
    for fd in fds:
        ruta = '/proc/%d/fd/%s' % (pid, fd)
        try:
            destino = os.readlink(ruta)
        except OSError:
            continue
        total += 1
        categoria = None
        if destino.startswith('/memfd:') or 'memfd:' in destino:
            categoria = memfd
        elif destino.endswith('(deleted)'):
            categoria = borrados
        elif destino.startswith('/dev/shm'):
            categoria = shm
        if categoria is None:
            continue
        try:
            tam = os.stat(ruta).st_size
        except OSError:
            tam = 0
        categoria[0] += 1
        categoria[1] += tam
        grandes.append((tam, fd, destino))
    grandes.sort(reverse=True)
    return total, memfd, borrados, shm, grandes


def cgroup():
    """Memoria del grupo (cgroup v2) en que corre esta prueba: actual, tope y veces que el kernel mató algo."""
    ruta = ''
    for linea in leer('/proc/self/cgroup').splitlines():
        if linea.startswith('0::'):
            ruta = linea[3:]
    base = '/sys/fs/cgroup' + ruta
    actual = leer(base + '/memory.current').strip()
    tope = leer(base + '/memory.max').strip()
    eventos = leer(base + '/memory.events').split()
    muertes = ''
    for i, x in enumerate(eventos):
        if x == 'oom_kill' and i + 1 < len(eventos):
            muertes = eventos[i + 1]
    try:
        actual = '%d' % (int(actual) // 1048576)
    except ValueError:
        actual = '?'
    if tope != 'max':
        try:
            tope = '%d' % (int(tope) // 1048576)
        except ValueError:
            tope = '?'
    return actual, tope, muertes or '?'


def libre_en(ruta):
    try:
        v = os.statvfs(ruta)
        return v.f_bavail * v.f_frsize // 1048576
    except OSError:
        return -1


def medir(estado_ruta, detalle):
    m = meminfo()
    ahora = time.strftime('%H:%M:%S', time.gmtime())
    actual, tope, muertes = cgroup()
    linea = ('%s libre=%d cache=%d shmem=%d anon=%d sucio=%d grupo=%s/%s oom=%s tmp=%d shm=%d' % (
        ahora, m.get('MemFree', -1), m.get('Cached', -1), m.get('Shmem', -1), m.get('AnonPages', -1),
        m.get('Dirty', -1), actual, tope, muertes, libre_en('/tmp'), libre_en('/dev/shm')))
    pid = pid_qemu()
    if not pid:
        return linea + ' qemu=ninguno'
    st = estado_proceso(pid)
    ab = ficheros_abiertos(pid)
    mapas = leer('/proc/%d/maps' % pid).count('\n')
    linea += ' qemu=%d rss=%d anonrss=%d filerss=%d shmrss=%d hilos=%s mapas=%d' % (
        pid, st.get('VmRSS', 0) // 1024, st.get('RssAnon', 0) // 1024, st.get('RssFile', 0) // 1024,
        st.get('RssShmem', 0) // 1024, st.get('Threads', '?'), mapas)
    if ab:
        total, memfd, borrados, shm, grandes = ab
        linea += ' fds=%d memfd=%d/%dMB borrados=%d/%dMB devshm=%d/%dMB' % (
            total, memfd[0], memfd[1] // 1048576, borrados[0], borrados[1] // 1048576, shm[0], shm[1] // 1048576)
    if detalle:
        try:
            with open(estado_ruta, 'w', encoding='utf-8') as f:
                f.write(linea + '\n')
                if ab:
                    f.write('-- los ficheros de memoria compartida o borrados más grandes\n')
                    for tam, fd, destino in ab[4][:25]:
                        f.write('fd %s %d MB %s\n' % (fd, tam // 1048576, destino[:160]))
                f.write('-- smaps_rollup\n')
                f.write(leer('/proc/%d/smaps_rollup' % pid)[:1500])
                f.write('-- límites\n')
                for l in leer('/proc/%d/limits' % pid).splitlines():
                    if re.search(r'open files|address space|locked|core|processes', l):
                        f.write(l + '\n')
                f.write('-- vm.max_map_count %s' % leer('/proc/sys/vm/max_map_count'))
        except OSError:
            pass
    return linea


def resumen(ruta):
    """Por cada fase («# fase NOMBRE …») dice lo más bajo que llegó la memoria libre y lo más alto del resto."""
    fases, actual = [], None
    for linea in leer(ruta).splitlines():
        if linea.startswith('# fase'):
            actual = {'nombre': linea[7:].strip(), 'n': 0, 'valores': {}, 'sin_qemu': 0}
            fases.append(actual)
            continue
        if actual is None:
            continue
        actual['n'] += 1
        if 'qemu=ninguno' in linea:
            actual['sin_qemu'] += 1
        for clave, v1, v2 in re.findall(r'(\w+)=(-?\d+)(?:/(\d+)MB)?', linea):
            x = int(v2) if (v2 and clave in ('memfd', 'borrados', 'devshm')) else int(v1)
            previo = actual['valores'].get(clave)
            if previo is None:
                actual['valores'][clave] = [x, x]
            else:
                previo[0] = min(previo[0], x)
                previo[1] = max(previo[1], x)
    for f in fases:
        v = f['valores']
        def tramo(c):
            return '%s %d..%d' % (c, v[c][0], v[c][1]) if c in v else ''
        print('%s: %d muestras (%d sin qemu) | %s | %s | %s | %s | %s | %s | %s' % (
            f['nombre'], f['n'], f['sin_qemu'], tramo('libre'), tramo('cache'), tramo('shmem'), tramo('rss'),
            tramo('memfd'), tramo('borrados'), tramo('fds')))


def principal():
    if len(sys.argv) >= 3 and sys.argv[1] == 'resumen':
        resumen(sys.argv[2])
        return
    muestras, estado = sys.argv[1], sys.argv[2]
    cada = float(sys.argv[3]) if len(sys.argv) > 3 else 3.0
    n = 0
    with open(muestras, 'a', encoding='utf-8', buffering=1) as f:
        while True:
            n += 1
            try:
                f.write(medir(estado, n % 3 == 0) + '\n')
            except Exception as e:  # una medida fallida no debe parar las siguientes
                f.write('error de medida: %r\n' % (e,))
            time.sleep(cada)


if __name__ == '__main__':
    principal()
