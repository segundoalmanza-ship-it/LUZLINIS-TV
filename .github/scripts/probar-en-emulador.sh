#!/usr/bin/env bash
# Prueba de humo en un emulador de Android TV. La ejecuta el workflow "Probar en emulador".
# Instala el APK, lo abre y comprueba que no se cierra con un error, que muestra la pantalla
# y que el mando mueve el foco y pulsa los botones. Deja capturas y un resumen en prueba-emulador/.
# Uso: probar-en-emulador.sh <ruta-al-apk>
set -u

APK=$1
PKG=com.luzlinis.tv
ACT=$PKG/.MainActivity
OUT=prueba-emulador
mkdir -p "$OUT"
: > "$OUT/resumen.txt"
fallos=0

nota()  { echo "$*" | tee -a "$OUT/resumen.txt"; }
bien()  { nota "OK    $*"; }
info()  { nota "INFO  $*"; }
fallo() { nota "FALLO $*"; fallos=$((fallos + 1)); }

captura() { adb exec-out screencap -p > "$OUT/$1.png" 2> /dev/null; }
tecla()   { adb shell input keyevent "$1"; sleep "${2:-2}"; }
cima()    { adb shell dumpsys activity activities | tr -d '\r' | grep -E 'topResumedActivity|mResumedActivity' | head -n 1 | sed 's/^ *//'; }

# Vuelca la interfaz y la resume: textos, elementos pulsables y cuál tiene el foco.
# Un botón o tarjeta de Compose no lleva el texto en sí mismo sino en sus hijos: se lee de ahí.
ui() {
  local err
  err=$(adb shell uiautomator dump /sdcard/ui.xml 2>&1 | tr -d '\r' | grep -iE 'error|exception' | head -n 1)
  adb pull /sdcard/ui.xml "$OUT/ui.xml" > /dev/null 2>&1
  [ -n "$err" ] && echo "AVISO-VOLCADO $err"
  python3 -I - "$OUT/ui.xml" <<'PY'
import sys, xml.etree.ElementTree as ET
sys.stdout.reconfigure(encoding='utf-8')
try:
    nodos = list(ET.parse(sys.argv[1]).getroot().iter('node'))
except Exception as e:
    print("SIN-VOLCADO", e)
    sys.exit(0)

def propia(n):
    return n.get('text') or n.get('content-desc') or ''

def etiqueta(n):
    t = propia(n)
    if t:
        return t
    vistos = []
    for d in n.iter('node'):
        if d is not n:
            x = propia(d)
            if x and x not in vistos:
                vistos.append(x)
    return ' / '.join(vistos)

pulsables = [n for n in nodos if n.get('clickable') == 'true']
print("NODOS", len(nodos))
print("TEXTOS", " | ".join(t for t in map(propia, nodos) if t)[:500])
print("PULSABLES", " | ".join(etiqueta(n) or '?' for n in pulsables)[:400])
for n in pulsables:
    print("CLICABLE", repr(etiqueta(n)), n.get('bounds'))
for n in nodos:
    if n.get('focused') == 'true':
        print("FOCO", repr(etiqueta(n)), n.get('class'), n.get('bounds'))
PY
}

foco_de() { echo "$1" | grep '^FOCO' | head -n 1; }
resumen_ui() {
  nota "$(echo "$1" | grep -E '^(NODOS|PULSABLES|FOCO|SIN-VOLCADO|AVISO-VOLCADO)' | cut -c1-420)"
}
es_cabecera() { echo "$1" | grep -qE 'Ajustes|Fondo:'; }

# Lleva el foco a un botón de la barra superior (ARRIBA y luego a un lado) cuyo texto contiene $1.
ir_a() {
  local f
  tecla KEYCODE_DPAD_UP 1
  for _ in 1 2 3; do
    f=$(foco_de "$(ui)")
    echo "$f" | grep -q "$1" && return 0
    if echo "$f" | grep -q "Ajustes"; then tecla KEYCODE_DPAD_LEFT 1; else tecla KEYCODE_DPAD_RIGHT 1; fi
  done
  f=$(foco_de "$(ui)")
  echo "$f" | grep -q "$1"
}

# Cierra el launcher y lo abre de nuevo desde cero.
reiniciar() {
  adb shell am force-stop "$PKG"
  adb shell am start -W -n "$ACT" > /dev/null 2>&1
  sleep 6
}

nota "== Dispositivo =="
nota "Android $(adb shell getprop ro.build.version.release | tr -d '\r') (API $(adb shell getprop ro.build.version.sdk | tr -d '\r')), $(adb shell getprop ro.product.model | tr -d '\r'), $(adb shell wm size | tr -d '\r' | tail -n 1), $(adb shell wm density | tr -d '\r' | tail -n 1)"
ALTO=$(adb shell wm size | tr -d '\r' | grep -oE '[0-9]+x[0-9]+' | tail -n 1 | cut -dx -f2)
ALTO=${ALTO:-1080}

nota "== Instalación =="
res=$(adb install -r "$APK" 2>&1 | tr -d '\r')
nota "$res"
if echo "$res" | grep -q Success; then bien "APK instalado"; else fallo "no se pudo instalar el APK"; fi

nota "== Se ofrece como pantalla de inicio y como app de TV =="
casa=$(adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME 2>&1 | tr -d '\r')
if echo "$casa" | grep -q "$PKG"; then bien "figura entre las pantallas de inicio"; else fallo "no figura entre las pantallas de inicio: $casa"; fi
tv=$(adb shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER 2>&1 | tr -d '\r')
if echo "$tv" | grep -q "$PKG"; then bien "figura entre las apps de TV"; else fallo "no figura entre las apps de TV"; fi

nota "== Arranque en frío =="
adb shell am force-stop "$PKG"
adb logcat -c
arr=$(adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER -n "$ACT" 2>&1 | tr -d '\r')
nota "$(echo "$arr" | grep -E 'Status|LaunchState|TotalTime|WaitTime')"
if echo "$arr" | grep -q 'Status: ok'; then bien "la actividad arranca"; else fallo "la actividad no arranca: $arr"; fi
sleep 7
captura 01-inicio
c=$(cima)
nota "primer plano: $c"
if echo "$c" | grep -q "$PKG"; then bien "LUZLINIS está en primer plano"; else fallo "LUZLINIS no está en primer plano"; fi
v=$(ui)
echo "$v" > "$OUT/ui-01-inicio.txt"
resumen_ui "$v"
if echo "$v" | grep -q 'LUZLINIS'; then bien "se ve el título LUZLINIS"; else fallo "no se ve el título LUZLINIS"; fi
if echo "$v" | grep -q 'Ajustes'; then bien "se ve el botón Ajustes"; else fallo "no se ve el botón Ajustes"; fi
if echo "$v" | grep -q 'Fondo: Atardecer'; then bien "fondo por defecto: Atardecer"; else fallo "no aparece «Fondo: Atardecer»"; fi
n=$(echo "$v" | grep -c '^CLICABLE')
if [ "$n" -ge 3 ]; then bien "hay $n elementos pulsables (2 botones y $((n - 2)) apps)"; else fallo "pocos elementos pulsables: $n"; fi
f0=$(foco_de "$v")
if [ -n "$f0" ] && ! es_cabecera "$f0"; then bien "foco inicial en la primera tarjeta"; else fallo "foco inicial incorrecto: ${f0:-ninguno}"; fi

nota "== Mando: botón Fondo, tarjetas, bajar, Atrás =="
if ir_a "Fondo:"; then bien "ARRIBA lleva el foco a la barra superior (botón «Fondo»)"; else fallo "no se llega con el mando al botón «Fondo»"; fi
tecla KEYCODE_DPAD_CENTER 2
captura 02-fondo
v=$(ui)
echo "$v" > "$OUT/ui-02-fondo.txt"
resumen_ui "$v"
if echo "$v" | grep -q 'Fondo: Neón'; then bien "pulsar «Fondo» cambia el fondo a Neón"; else fallo "pulsar «Fondo» no cambió el fondo"; fi
tecla KEYCODE_DPAD_DOWN 2
f1=$(foco_de "$(ui)")
nota "tras ABAJO: ${f1:-sin foco}"
if [ -n "$f1" ] && ! es_cabecera "$f1"; then bien "ABAJO devuelve el foco a las tarjetas"; else fallo "ABAJO no devolvió el foco a las tarjetas"; fi
tecla KEYCODE_DPAD_RIGHT 2
f2=$(foco_de "$(ui)")
if [ "$f1" = "$f2" ]; then tecla KEYCODE_DPAD_LEFT 2; f2=$(foco_de "$(ui)"); fi
nota "tras mover de lado: ${f2:-sin foco}"
if [ -n "$f2" ] && [ "$f1" != "$f2" ]; then bien "DERECHA/IZQUIERDA mueven el foco entre tarjetas"; else fallo "el foco no se mueve entre tarjetas"; fi
for _ in 1 2 3; do tecla KEYCODE_DPAD_DOWN 1; done
sleep 1
captura 03-abajo
f3=$(foco_de "$(ui)")
nota "tras bajar a la última fila: ${f3:-sin foco}"
y2=$(echo "$f3" | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | tail -n 1 | sed -E 's/\[[0-9]+,[0-9]+\]\[[0-9]+,([0-9]+)\]/\1/')
if [ -n "$f3" ] && ! es_cabecera "$f3"; then bien "se puede bajar por la cuadrícula"; else fallo "no se pudo bajar por la cuadrícula"; fi
if [ -n "$y2" ] && [ "$y2" -le "$ALTO" ]; then bien "la tarjeta enfocada se ve entera (borde inferior $y2 de $ALTO)"; else fallo "la tarjeta enfocada se sale de la pantalla (borde inferior ${y2:-?} de $ALTO)"; fi
tecla KEYCODE_BACK 3
c=$(cima)
if echo "$c" | grep -q "$PKG"; then bien "Atrás no cierra el launcher"; else fallo "Atrás cerró el launcher: $c"; fi

nota "== Se recuerda el fondo al reiniciar =="
reiniciar
v=$(ui)
if echo "$v" | grep -q 'Fondo: Neón'; then bien "el fondo elegido se conserva"; else fallo "el fondo no se conservó"; fi
f0=$(foco_de "$v")

nota "== Abrir una app desde una tarjeta =="
tecla KEYCODE_DPAD_CENTER 6
c=$(cima)
nota "tras pulsar la primera tarjeta: $c"
if echo "$c" | grep -q "$PKG"; then fallo "pulsar la tarjeta no abrió ninguna app"; else bien "la tarjeta abre su app"; fi

nota "== Botón Ajustes =="
reiniciar
if ir_a "Ajustes"; then
  tecla KEYCODE_DPAD_CENTER 5
  c=$(cima)
  captura 04-ajustes
  if echo "$c" | grep -q "$PKG"; then fallo "Ajustes no abrió otra pantalla: $c"; else bien "Ajustes abre: $c"; fi
  tecla KEYCODE_BACK 3
  info "tras ATRÁS desde Ajustes: $(cima)"
else
  fallo "no se llega con el mando al botón Ajustes"
fi

nota "== Inicio estando dentro del launcher (intento HOME) =="
reiniciar
f0=$(foco_de "$(ui)")
tecla KEYCODE_DPAD_RIGHT 2
f1=$(foco_de "$(ui)")
adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$ACT" > /dev/null 2>&1
sleep 4
f2=$(foco_de "$(ui)")
nota "foco inicial: $f0"
nota "tras moverlo:  $f1"
nota "tras Inicio:   $f2"
if [ "$f0" = "$f1" ]; then
  info "no se pudo mover el foco antes de pulsar Inicio"
elif [ "$f0" = "$f2" ]; then
  bien "pulsar Inicio devuelve el foco a la primera tarjeta"
else
  fallo "pulsar Inicio no devolvió el foco a la primera tarjeta"
fi
captura 05-inicio-de-nuevo

nota "== Botón Inicio del mando (depende de la TV) =="
res=$(adb shell cmd package set-home-activity "$ACT" 2>&1 | tr -d '\r')
nota "set-home-activity: ${res:-(sin salida)}"
nota "quién tiene el rol de inicio: $(adb shell cmd role get-role-holders --user 0 android.app.role.HOME 2>&1 | tr -d '\r' | head -n 2 | tr '\n' ' ')"
nota "la intención HOME apunta a: $(adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME 2>&1 | tr -d '\r' | tail -n 1)"
adb shell am start -a android.settings.SETTINGS > /dev/null 2>&1
sleep 3
tecla KEYCODE_HOME 4
c=$(cima)
nota "tras pulsar Inicio desde Ajustes: $c"
if echo "$c" | grep -q "$PKG"; then bien "el botón Inicio del mando abre LUZLINIS"; else info "el botón Inicio abre otro launcher (en muchas TV el de fábrica no se puede sustituir sin ADB)"; fi

nota "== Estado final =="
adb logcat -d -b crash > "$OUT/crash.txt" 2>&1
if grep -q "$PKG" "$OUT/crash.txt"; then
  fallo "la app tuvo un cierre inesperado (ver crash.txt)"
  head -n 25 "$OUT/crash.txt" | while IFS= read -r l; do nota "   $l"; done
else
  bien "sin cierres inesperados"
fi
adb logcat -d > "$OUT/logcat.txt" 2>&1
grep -E 'FATAL EXCEPTION|ANR in .*luzlinis' "$OUT/logcat.txt" | head -n 5 | while IFS= read -r l; do nota "   $l"; done
nota "fotogramas saltados (Choreographer): $(grep -c 'Skipped [0-9]* frames' "$OUT/logcat.txt")"
nota "errores del launcher en el registro: $(grep -E ' [EF] ' "$OUT/logcat.txt" | grep -ciE 'luzlinis')"
grep -E ' [EF] ' "$OUT/logcat.txt" | grep -iE 'luzlinis' | head -n 4 | cut -c1-200 | while IFS= read -r l; do nota "   $l"; done
nota "memoria: $(adb shell dumpsys meminfo "$PKG" 2> /dev/null | tr -d '\r' | grep -E 'TOTAL PSS|Java Heap:|Native Heap:|Graphics:' | head -n 4 | tr -s ' ' | tr '\n' ';')"

{
  echo "### Prueba en emulador de Android TV"
  echo '```'
  cat "$OUT/resumen.txt"
  echo '```'
} >> "${GITHUB_STEP_SUMMARY:-/dev/null}"

# Resultado como notas de la ejecución (se leen sin abrir el log): los fallos primero y troceado.
python3 -I - "$OUT/resumen.txt" "$fallos" <<'PY'
import sys
ruta, fallos = sys.argv[1], int(sys.argv[2])
lineas = open(ruta, encoding='utf-8').read().splitlines()
malas = [l for l in lineas if l.startswith('FALLO')]
todo = (['Fallos:'] + malas + ['--- detalle ---'] if malas else []) + lineas
partes, actual, largo = [], [], 0
for l in todo:
    l = l[:500]
    if actual and largo + len(l) + 1 > 3400:
        partes.append(actual)
        actual, largo = [], 0
    actual.append(l)
    largo += len(l) + 1
if actual:
    partes.append(actual)

def esc(s):
    return s.replace('%', '%25').replace('\r', '%0D').replace('\n', '%0A')

for i, p in enumerate(partes, 1):
    sufijo = f' (parte {i} de {len(partes)})' if len(partes) > 1 else ''
    cuerpo = esc('\n'.join(p))
    if i == 1 and fallos:
        print(f"::error title=Prueba en emulador: {fallos} fallo(s){sufijo}::{cuerpo}")
    elif i == 1:
        print(f"::notice title=Prueba en emulador: todo bien{sufijo}::{cuerpo}")
    else:
        print(f"::notice title=Prueba en emulador{sufijo}::{cuerpo}")
PY
[ "$fallos" -eq 0 ]
