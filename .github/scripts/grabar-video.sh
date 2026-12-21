#!/usr/bin/env bash
# Graba en vídeo el launcher dentro de un emulador de Android TV, manejado con el mando virtual,
# con unas entradas HDMI de ejemplo (el emulador no trae ninguna: las inventa el propio launcher
# solo cuando detecta que corre en un emulador).
# Lo ejecuta el workflow "Grabar vídeo". Deja en video-emulador/ un MP4 por tramo
# (01-hdmi, 02-fondo), una captura por tramo y un resumen.
# Uso: grabar-video.sh <ruta-al-apk>
set -u

APK=$1
PKG=com.luzlinis.tv
ACT=$PKG/.MainActivity
OUT=video-emulador
HDMI_EJEMPLO='HDMI 1=conectada=Consola;HDMI 2=conectada=Decodificador;HDMI 3=espera;HDMI 4=sin'
# El emulador de GitHub dibuja por software y a velocidad normal solo saca unos 6 fotogramas por segundo.
# Al grabar, las animaciones van ESCALA veces más lentas y las pausas entre teclas ESCALA veces más largas;
# luego el vídeo se acelera ESCALA veces y queda fluido. Las pausas se escriben en segundos «del vídeo final».
ESCALA=3
K=1   # factor de las pausas: 1 en los ensayos (sin grabar), ESCALA al grabar
mkdir -p "$OUT"
: > "$OUT/resumen.txt"
fallos=0

nota()  { echo "$*" | tee -a "$OUT/resumen.txt"; }
bien()  { nota "OK    $*"; }
info()  { nota "INFO  $*"; }
fallo() { nota "FALLO $*"; fallos=$((fallos + 1)); }

pausa() { sleep "$(awk -v t="$1" -v k="$K" 'BEGIN { printf "%.2f", t * k }')"; }
tecla() { adb shell input keyevent "$1"; pausa "${2:-1.2}"; }
cima()  { adb shell dumpsys activity activities | tr -d '\r' | grep -E 'topResumedActivity|mResumedActivity' | head -n 1 | sed 's/^ *//'; }
foto()  { adb exec-out screencap -p > "$OUT/$1.png" 2> /dev/null; }

# Vuelca la interfaz y la resume: elementos pulsables y cuál tiene el foco.
# Un botón o tarjeta de Compose no lleva el texto en sí mismo sino en sus hijos: se lee de ahí.
ui() {
  local intento err
  for intento in 1 2 3; do
    adb shell rm -f /sdcard/ui.xml > /dev/null 2>&1
    err=$(adb shell uiautomator dump /sdcard/ui.xml 2>&1 | tr -d '\r' | grep -iE 'error|exception' | head -n 1)
    [ -z "$err" ] && break
    sleep 1
  done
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
print("PULSABLES", " | ".join(etiqueta(n) or '?' for n in pulsables)[:600])
for n in nodos:
    if n.get('focused') == 'true':
        print("FOCO", repr(etiqueta(n)), n.get('class'), n.get('bounds'))
PY
}

foco_de() { echo "$1" | grep '^FOCO' | head -n 1; }
# Borde superior (en píxeles) del elemento que tiene el foco.
arriba_de() { echo "$1" | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | tail -n 1 | sed -E 's/\[[0-9]+,([0-9]+)\]\[[0-9]+,[0-9]+\]/\1/'; }

# Abre el launcher desde cero, con los puertos HDMI de ejemplo, y espera a que acaben las animaciones de entrada.
# -S lo para antes de abrirlo: la animación de entrada se repite igual que al abrir la app de verdad.
lanzar() {
  adb shell "am start -S -W -n $ACT --es hdmi_prueba '$HDMI_EJEMPLO'" > /dev/null 2>&1
  pausa "${1:-7}"
}

# Ensayo sin grabar: qué teclas llevan el foco desde la primera tarjeta hasta el botón «Fondo» de la barra superior.
SEQ_FONDO=""
ensayo_fondo() {
  local f y i
  SEQ_FONDO=""
  for i in 1 2 3 4 5 6; do
    f=$(foco_de "$(ui)")
    y=$(arriba_de "$f")
    [ -n "$y" ] && [ "$y" -lt "$((ALTO / 10))" ] && break
    tecla KEYCODE_DPAD_UP 1
    SEQ_FONDO="$SEQ_FONDO KEYCODE_DPAD_UP"
  done
  for i in 1 2 3 4 5; do
    f=$(foco_de "$(ui)")
    echo "$f" | grep -q 'Fondo:' && return 0
    if echo "$f" | grep -qE 'Mis apps|Ajustes|Activar'; then
      tecla KEYCODE_DPAD_LEFT 1
      SEQ_FONDO="$SEQ_FONDO KEYCODE_DPAD_LEFT"
    else
      tecla KEYCODE_DPAD_RIGHT 1
      SEQ_FONDO="$SEQ_FONDO KEYCODE_DPAD_RIGHT"
    fi
  done
  f=$(foco_de "$(ui)")
  echo "$f" | grep -q 'Fondo:'
}

# Ensayo sin grabar: con el panel de fondos abierto, qué teclas llevan al primer paisaje.
SEQ_PANEL=""
ensayo_panel() {
  local f
  tecla KEYCODE_DPAD_CENTER 2.5
  tecla KEYCODE_DPAD_DOWN 1
  SEQ_PANEL="KEYCODE_DPAD_DOWN"
  f=$(foco_de "$(ui)")
  if ! echo "$f" | grep -q 'Monta'; then
    tecla KEYCODE_DPAD_LEFT 1
    SEQ_PANEL="$SEQ_PANEL KEYCODE_DPAD_LEFT"
    f=$(foco_de "$(ui)")
  fi
  echo "$f" | grep -q 'Monta'
}

# Grabación de un tramo con screenrecord (1280x720). Se para con SIGINT para que el MP4 quede cerrado.
REC_PID=""
grabar_inicio() {
  adb shell rm -f "/sdcard/$1.mp4" > /dev/null 2>&1
  adb shell "screenrecord --size 1280x720 --bit-rate 6000000 --time-limit 175 /sdcard/$1.mp4" \
    < /dev/null > "$OUT/$1-screenrecord.log" 2>&1 &
  REC_PID=$!
  sleep 2
}

parar_screenrecord() {
  adb shell 'kill -2 $(pidof screenrecord)' > /dev/null 2>&1 || adb shell pkill -2 screenrecord > /dev/null 2>&1
}

grabar_fin() {
  local tam
  sleep 1.5
  parar_screenrecord
  for _ in $(seq 1 30); do
    kill -0 "$REC_PID" 2> /dev/null || break
    sleep 0.5
  done
  if kill -0 "$REC_PID" 2> /dev/null; then
    fallo "screenrecord no terminó en el tramo $1"
    kill "$REC_PID" 2> /dev/null
  fi
  wait "$REC_PID" 2> /dev/null
  sleep 1
  adb pull "/sdcard/$1.mp4" "$OUT/$1.mp4" > /dev/null 2>&1
  tam=$(stat -c %s "$OUT/$1.mp4" 2> /dev/null || echo 0)
  if [ "$tam" -gt 20000 ]; then
    bien "tramo $1 grabado ($tam bytes)"
  else
    fallo "tramo $1 vacío o muy pequeño ($tam bytes): $(head -c 300 "$OUT/$1-screenrecord.log" | tr '\n' ' ')"
  fi
}

ALTO=$(adb shell wm size | tr -d '\r' | grep -oE '[0-9]+x[0-9]+' | tail -n 1 | cut -dx -f2)
ALTO=${ALTO:-720}

nota "== Dispositivo =="
nota "Android $(adb shell getprop ro.build.version.release | tr -d '\r') (API $(adb shell getprop ro.build.version.sdk | tr -d '\r')), $(adb shell getprop ro.product.model | tr -d '\r'), $(adb shell wm size | tr -d '\r' | tail -n 1), $(adb shell wm density | tr -d '\r' | tail -n 1)"

nota "== Preparación =="
res=$(adb install -r "$APK" 2>&1 | tr -d '\r')
if echo "$res" | grep -q Success; then bien "APK instalado"; else fallo "no se pudo instalar el APK: $res"; fi
adb shell pm clear "$PKG" > /dev/null 2>&1   # empieza con el fondo por defecto (Atardecer)
# Las animaciones del sistema, a velocidad normal en los ensayos: las de las tarjetas dependen de este ajuste.
for k in window_animation_scale transition_animation_scale animator_duration_scale; do
  adb shell settings put global "$k" 1.0 > /dev/null 2>&1
done
adb shell am force-stop "$PKG"
adb logcat -c
lanzar 7
c=$(cima)
nota "primer plano: $c"
if echo "$c" | grep -q "$PKG"; then bien "LUZLINIS está en primer plano"; else fallo "LUZLINIS no está en primer plano"; fi
v=$(ui)
nota "$(echo "$v" | grep -E '^(NODOS|PULSABLES|FOCO|SIN-VOLCADO|AVISO-VOLCADO)' | cut -c1-520)"
if echo "$v" | grep -q 'HDMI 1'; then bien "se ven las entradas HDMI de ejemplo"; else fallo "no se ven las entradas HDMI de ejemplo"; fi

nota "== Ensayo (sin grabar) =="
if ensayo_fondo; then
  bien "al botón «Fondo» se llega con:${SEQ_FONDO//KEYCODE_DPAD_/ }"
else
  fallo "no se llega con el mando al botón «Fondo»"
fi
if ensayo_panel; then
  bien "en el panel de fondos, al primer paisaje se llega con: ${SEQ_PANEL//KEYCODE_DPAD_/ }"
else
  fallo "en el panel de fondos no se llega al primer paisaje"
fi
tecla KEYCODE_BACK 1.5
adb shell am force-stop "$PKG"

# A partir de aquí se graba: animaciones ESCALA veces más lentas y pausas ESCALA veces más largas.
adb shell settings put global animator_duration_scale "$ESCALA.0" > /dev/null 2>&1
K=$ESCALA

nota "== Tramo 1: pantalla principal y entradas HDMI =="
lanzar 3     # deja el launcher abierto (sin grabar): el tramo empieza al relanzarlo, con la animación de entrada
grabar_inicio 01-hdmi
sleep 0.5
lanzar 5.5
tecla KEYCODE_DPAD_UP 2.2           # de las apps a la primera entrada HDMI
tecla KEYCODE_DPAD_RIGHT 1.7        # HDMI 2
tecla KEYCODE_DPAD_RIGHT 1.7        # HDMI 3
tecla KEYCODE_DPAD_RIGHT 1.7        # HDMI 4
tecla KEYCODE_DPAD_UP 1.7           # a los canales
tecla KEYCODE_DPAD_RIGHT 1.2
tecla KEYCODE_DPAD_RIGHT 1.2
tecla KEYCODE_DPAD_DOWN 1.7         # otra vez a las entradas HDMI
tecla KEYCODE_DPAD_DOWN 1.7         # a las apps
for _ in 1 2 3; do tecla KEYCODE_DPAD_LEFT 1.1; done
tecla KEYCODE_DPAD_DOWN 1.2
sleep "$(awk -v k="$K" 'BEGIN { print 1.2 * k }')"
foto 01-hdmi-apps
grabar_fin 01-hdmi
c=$(cima)
if echo "$c" | grep -q "$PKG"; then bien "el launcher sigue delante tras el tramo 1"; else fallo "el launcher no está delante tras el tramo 1: $c"; fi

nota "== Tramo 2: cambiar el fondo =="
lanzar 3
grabar_inicio 02-fondo
sleep 0.5
lanzar 5
for k in $SEQ_FONDO; do tecla "$k" 1.3; done
tecla KEYCODE_DPAD_CENTER 2.6        # abre el panel de fondos
for k in $SEQ_PANEL; do tecla "$k" 1.3; done
tecla KEYCODE_DPAD_CENTER 2.4        # primer paisaje
tecla KEYCODE_DPAD_RIGHT 1.0
tecla KEYCODE_DPAD_CENTER 2.4        # segundo paisaje
tecla KEYCODE_DPAD_RIGHT 1.0
tecla KEYCODE_DPAD_CENTER 2.4        # tercer paisaje
tecla KEYCODE_BACK 2.2               # cierra el panel
foto 02-fondo
grabar_fin 02-fondo
c=$(cima)
if echo "$c" | grep -q "$PKG"; then bien "el launcher sigue delante tras el tramo 2"; else fallo "el launcher no está delante tras el tramo 2: $c"; fi

nota "== Estado final =="
adb shell settings put global animator_duration_scale 1.0 > /dev/null 2>&1
parar_screenrecord
adb logcat -d -b crash > "$OUT/crash.txt" 2>&1
if grep -q "$PKG" "$OUT/crash.txt"; then fallo "la app tuvo un cierre inesperado (ver crash.txt)"; else bien "sin cierres inesperados"; fi
adb logcat -d > "$OUT/logcat.txt" 2>&1
nota "fotogramas saltados (Choreographer): $(grep -c 'Skipped [0-9]* frames' "$OUT/logcat.txt")"
nota "archivos: $(ls -l "$OUT" | awk 'NR>1 {printf "%s=%s ", $9, $5}')"

{
  echo "### Grabación en emulador de Android TV"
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
        print(f"::error title=Grabación en emulador: {fallos} fallo(s){sufijo}::{cuerpo}")
    elif i == 1:
        print(f"::notice title=Grabación en emulador: todo bien{sufijo}::{cuerpo}")
    else:
        print(f"::notice title=Grabación en emulador{sufijo}::{cuerpo}")
PY
[ "$fallos" -eq 0 ]
