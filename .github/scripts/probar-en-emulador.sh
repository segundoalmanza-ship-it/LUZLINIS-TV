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
fallo() { nota "FALLO $*"; fallos=$((fallos + 1)); }

captura() { adb exec-out screencap -p > "$OUT/$1.png" 2> /dev/null; }
tecla()   { adb shell input keyevent "$1"; sleep "${2:-2}"; }
cima()    { adb shell dumpsys activity activities | tr -d '\r' | grep -E 'topResumedActivity|mResumedActivity' | head -n 1 | sed 's/^ *//'; }

# Vuelca la interfaz y la resume: textos, elementos pulsables y cuál tiene el foco.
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

def etiqueta(n):
    return n.get('text') or n.get('content-desc') or ''

print("NODOS", len(nodos))
print("TEXTOS", " | ".join(t for t in map(etiqueta, nodos) if t)[:600])
for n in nodos:
    if n.get('clickable') == 'true':
        print("CLICABLE", repr(etiqueta(n)), n.get('bounds'), "con-foco" if n.get('focused') == 'true' else "")
for n in nodos:
    if n.get('focused') == 'true':
        print("FOCO", repr(etiqueta(n)), n.get('class'), n.get('bounds'))
PY
}

foco_de() { echo "$1" | grep '^FOCO' | head -n 1; }
resumen_ui() {
  nota "$(echo "$1" | grep -E '^(NODOS|TEXTOS|FOCO|SIN-VOLCADO|AVISO-VOLCADO)' | cut -c1-500)"
  nota "   pulsables: $(echo "$1" | grep -c '^CLICABLE')"
}

# Lleva el foco a un botón de la barra superior (ARRIBA y luego a un lado hasta dar con él).
ir_a() {
  local f
  tecla KEYCODE_DPAD_UP 1
  for _ in 1 2 3; do
    f=$(foco_de "$(ui)")
    echo "$f" | grep -q "$1" && return 0
    if echo "$f" | grep -q "Ajustes"; then tecla KEYCODE_DPAD_LEFT 1; else tecla KEYCODE_DPAD_RIGHT 1; fi
  done
  return 1
}

nota "== Dispositivo =="
nota "Android $(adb shell getprop ro.build.version.release | tr -d '\r') (API $(adb shell getprop ro.build.version.sdk | tr -d '\r')), $(adb shell getprop ro.product.model | tr -d '\r'), $(adb shell wm size | tr -d '\r' | tail -n 1), $(adb shell wm density | tr -d '\r' | tail -n 1)"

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
nota "primer plano: $(cima)"
v=$(ui)
echo "$v" > "$OUT/ui-01-inicio.txt"
resumen_ui "$v"
if echo "$v" | grep -q 'LUZLINIS'; then bien "se ve el título LUZLINIS"; else fallo "no se ve el título LUZLINIS"; fi
if echo "$v" | grep -q 'Ajustes'; then bien "se ve el botón Ajustes"; else fallo "no se ve el botón Ajustes"; fi
if echo "$v" | grep -q 'Fondo: Atardecer'; then bien "fondo por defecto: Atardecer"; else fallo "no aparece «Fondo: Atardecer»"; fi
n=$(echo "$v" | grep -c '^CLICABLE')
if [ "$n" -ge 3 ]; then bien "hay $n elementos pulsables (botones y tarjetas)"; else fallo "pocos elementos pulsables: $n"; fi
f=$(foco_de "$v")
if [ -n "$f" ] && ! echo "$f" | grep -qE 'Ajustes|Fondo:'; then bien "foco inicial en una tarjeta"; else fallo "foco inicial incorrecto: ${f:-ninguno}"; fi

nota "== Mando: ARRIBA, pulsar «Fondo», ABAJO, DERECHA =="
if ir_a "Fondo:"; then bien "ARRIBA y un lado llevan el foco al botón «Fondo»"; else fallo "no se llega con el mando al botón «Fondo»"; fi
tecla KEYCODE_DPAD_CENTER 2
captura 02-fondo
v=$(ui)
echo "$v" > "$OUT/ui-02-fondo.txt"
resumen_ui "$v"
if echo "$v" | grep -q 'Fondo: Neón'; then bien "pulsar «Fondo» cambia el fondo a Neón"; else fallo "pulsar «Fondo» no cambió el fondo"; fi
tecla KEYCODE_DPAD_DOWN 2
f1=$(foco_de "$(ui)")
nota "tras ABAJO: ${f1:-sin foco}"
if [ -n "$f1" ] && ! echo "$f1" | grep -qE 'Ajustes|Fondo:'; then bien "ABAJO devuelve el foco a las tarjetas"; else fallo "ABAJO no devolvió el foco a las tarjetas"; fi
tecla KEYCODE_DPAD_RIGHT 2
f2=$(foco_de "$(ui)")
nota "tras DERECHA: ${f2:-sin foco}"
if [ "$f1" != "$f2" ]; then bien "DERECHA mueve el foco a otra tarjeta"; else nota "INFO DERECHA no cambió el foco (puede haber una sola app visible)"; fi
captura 03-derecha

nota "== Se recuerda el fondo al reiniciar =="
adb shell am force-stop "$PKG"
adb shell am start -W -n "$ACT" > /dev/null 2>&1
sleep 7
v=$(ui)
if echo "$v" | grep -q 'Fondo: Neón'; then bien "el fondo elegido se conserva"; else fallo "el fondo no se conservó"; fi

nota "== Botón Ajustes =="
if ir_a "Ajustes"; then
  tecla KEYCODE_DPAD_CENTER 4
  c=$(cima)
  captura 04-ajustes
  if echo "$c" | grep -q "$PKG"; then fallo "Ajustes no abrió otra pantalla: $c"; else bien "Ajustes abre: $c"; fi
  tecla KEYCODE_BACK 3
  nota "tras ATRÁS: $(cima)"
else
  fallo "no se llega con el mando al botón Ajustes"
fi

nota "== Botón Inicio =="
res=$(adb shell cmd package set-home-activity "$ACT" 2>&1 | tr -d '\r')
nota "set-home-activity: ${res:-(sin salida)}"
adb shell am start -a android.settings.SETTINGS > /dev/null 2>&1
sleep 3
nota "antes de Inicio: $(cima)"
tecla KEYCODE_HOME 4
c=$(cima)
nota "tras pulsar Inicio: $c"
if echo "$c" | grep -q "$PKG"; then bien "el botón Inicio abre LUZLINIS"; else nota "INFO el botón Inicio abre otro launcher (en un emulador no siempre se puede cambiar el predeterminado)"; fi
tecla KEYCODE_HOME 3
nota "Inicio estando dentro: $(cima)"
captura 05-inicio-de-nuevo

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
if adb shell pidof "$PKG" > /dev/null 2>&1; then bien "el proceso sigue vivo"; else nota "INFO el proceso ya no está en ejecución"; fi
nota "memoria: $(adb shell dumpsys meminfo "$PKG" 2> /dev/null | tr -d '\r' | grep -E 'TOTAL PSS|Java Heap:|Native Heap:|Graphics:' | head -n 4 | tr -s ' ' | tr '\n' ';')"

{
  echo "### Prueba en emulador de Android TV"
  echo '```'
  cat "$OUT/resumen.txt"
  echo '```'
} >> "${GITHUB_STEP_SUMMARY:-/dev/null}"
msg=$(head -c 7000 "$OUT/resumen.txt")
msg="${msg//'%'/'%25'}"; msg="${msg//$'\r'/'%0D'}"; msg="${msg//$'\n'/'%0A'}"
if [ "$fallos" -eq 0 ]; then
  echo "::notice title=Prueba en emulador: todo bien::$msg"
else
  echo "::error title=Prueba en emulador: $fallos fallo(s)::$msg"
fi
[ "$fallos" -eq 0 ]
