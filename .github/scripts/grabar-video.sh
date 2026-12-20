#!/usr/bin/env bash
# Graba en vídeo el launcher dentro de un emulador de Android TV, manejado con el mando virtual.
# Lo ejecuta el workflow "Grabar vídeo". Deja en video-emulador/ un MP4 por tramo
# (01-mando, 02-fondo, 03-app), una captura por tramo y un resumen.
# Uso: grabar-video.sh <ruta-al-apk>
set -u

APK=$1
PKG=com.luzlinis.tv
ACT=$PKG/.MainActivity
OUT=video-emulador
mkdir -p "$OUT"
: > "$OUT/resumen.txt"
fallos=0

nota()  { echo "$*" | tee -a "$OUT/resumen.txt"; }
bien()  { nota "OK    $*"; }
info()  { nota "INFO  $*"; }
fallo() { nota "FALLO $*"; fallos=$((fallos + 1)); }

tecla() { adb shell input keyevent "$1"; sleep "${2:-1.2}"; }
cima()  { adb shell dumpsys activity activities | tr -d '\r' | grep -E 'topResumedActivity|mResumedActivity' | head -n 1 | sed 's/^ *//'; }
foto()  { adb exec-out screencap -p > "$OUT/$1.png" 2> /dev/null; }

# Vuelca la interfaz y la resume: elementos pulsables y cuál tiene el foco.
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
print("PULSABLES", " | ".join(etiqueta(n) or '?' for n in pulsables)[:400])
for n in nodos:
    if n.get('focused') == 'true':
        print("FOCO", repr(etiqueta(n)), n.get('class'), n.get('bounds'))
PY
}

foco_de() { echo "$1" | grep '^FOCO' | head -n 1; }

# Vuelve a la primera tarjeta con el mismo aviso que manda el botón Inicio (no se graba).
inicio_limpio() {
  adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$ACT" > /dev/null 2>&1
  sleep 3
}

# Ensayo sin grabar: averigua qué teclas llevan el foco al botón «Fondo» desde la primera tarjeta,
# para repetirlas en el tramo grabado sin pausas de comprobación.
SEQ_FONDO=""
ensayo_fondo() {
  local f
  tecla KEYCODE_DPAD_UP 1
  SEQ_FONDO="KEYCODE_DPAD_UP"
  for _ in 1 2 3; do
    f=$(foco_de "$(ui)")
    echo "$f" | grep -q 'Fondo:' && return 0
    if echo "$f" | grep -q 'Ajustes'; then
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

# Grabación de un tramo con screenrecord (1280x720). Se para con SIGINT para que el MP4 quede cerrado.
REC_PID=""
grabar_inicio() {
  adb shell rm -f "/sdcard/$1.mp4" > /dev/null 2>&1
  adb shell "screenrecord --size 1280x720 --bit-rate 6000000 --time-limit 90 /sdcard/$1.mp4" \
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

nota "== Dispositivo =="
nota "Android $(adb shell getprop ro.build.version.release | tr -d '\r') (API $(adb shell getprop ro.build.version.sdk | tr -d '\r')), $(adb shell getprop ro.product.model | tr -d '\r'), $(adb shell wm size | tr -d '\r' | tail -n 1), $(adb shell wm density | tr -d '\r' | tail -n 1)"

nota "== Preparación =="
res=$(adb install -r "$APK" 2>&1 | tr -d '\r')
if echo "$res" | grep -q Success; then bien "APK instalado"; else fallo "no se pudo instalar el APK: $res"; fi
adb shell pm clear "$PKG" > /dev/null 2>&1   # empieza con el fondo por defecto (Atardecer)
for k in window_animation_scale transition_animation_scale animator_duration_scale; do
  adb shell settings put global "$k" 1.0 > /dev/null 2>&1
done
adb shell am force-stop "$PKG"
adb logcat -c
arr=$(adb shell am start -W -a android.intent.action.MAIN -c android.intent.category.LEANBACK_LAUNCHER -n "$ACT" 2>&1 | tr -d '\r')
if echo "$arr" | grep -q 'Status: ok'; then bien "el launcher arranca"; else fallo "el launcher no arranca: $arr"; fi
sleep 7
c=$(cima)
nota "primer plano: $c"
if echo "$c" | grep -q "$PKG"; then bien "LUZLINIS está en primer plano"; else fallo "LUZLINIS no está en primer plano"; fi
v=$(ui)
nota "$(echo "$v" | grep -E '^(NODOS|PULSABLES|FOCO|SIN-VOLCADO|AVISO-VOLCADO)' | cut -c1-420)"

nota "== Ensayo (sin grabar) =="
if ensayo_fondo; then
  bien "al botón «Fondo» se llega con: ${SEQ_FONDO//KEYCODE_DPAD_/}"
else
  fallo "no se llega con el mando al botón «Fondo»"
fi
inicio_limpio
tecla KEYCODE_DPAD_DOWN 1
f=$(foco_de "$(ui)")
nota "al pulsar ABAJO desde la primera tarjeta: ${f:-sin foco}"
inicio_limpio

nota "== Tramo 1: mover el foco con el mando =="
grabar_inicio 01-mando
sleep 1.5
tecla KEYCODE_DPAD_RIGHT 1.2
tecla KEYCODE_DPAD_RIGHT 1.2
tecla KEYCODE_DPAD_DOWN 1.2
tecla KEYCODE_DPAD_LEFT 1.2
tecla KEYCODE_DPAD_LEFT 1.2
tecla KEYCODE_DPAD_UP 1.2
foto 01-mando
grabar_fin 01-mando

nota "== Tramo 2: cambiar el fondo =="
inicio_limpio
grabar_inicio 02-fondo
sleep 1.2
for k in $SEQ_FONDO; do tecla "$k" 1.2; done
for _ in 1 2 3 4 5; do tecla KEYCODE_DPAD_CENTER 1.7; done
foto 02-fondo
grabar_fin 02-fondo
# Cinco pulsaciones dan la vuelta a los cinco fondos: debe quedar el de por defecto.
for _ in 1 2 3 4 5; do
  echo "$(ui)" | grep -q 'Fondo: Atardecer' && break
  tecla KEYCODE_DPAD_CENTER 1
done
if echo "$(ui)" | grep -q 'Fondo: Atardecer'; then bien "el fondo vuelve a Atardecer tras recorrer los cinco"; else info "el fondo no quedó en Atardecer"; fi

nota "== Tramo 3: abrir una app y volver =="
inicio_limpio
grabar_inicio 03-app
sleep 1.2
tecla KEYCODE_DPAD_DOWN 1.4
tecla KEYCODE_DPAD_CENTER 4
c=$(cima)
nota "tras pulsar la tarjeta: $c"
if echo "$c" | grep -q "$PKG"; then fallo "la tarjeta no abrió ninguna app"; else bien "la tarjeta abre su app"; fi
foto 03-app
tecla KEYCODE_BACK 2.5
c=$(cima)
nota "tras ATRÁS: $c"
if echo "$c" | grep -q "$PKG"; then
  bien "ATRÁS vuelve al launcher"
else
  info "ATRÁS no volvió al launcher: se abre a mano para cerrar el tramo"
  adb shell am start -a android.intent.action.MAIN -c android.intent.category.HOME -n "$ACT" > /dev/null 2>&1
  sleep 2
fi
foto 03-vuelta
grabar_fin 03-app

nota "== Estado final =="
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
