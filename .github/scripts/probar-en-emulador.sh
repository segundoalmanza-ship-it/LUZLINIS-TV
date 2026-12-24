#!/usr/bin/env bash
# Prueba en un emulador de Android TV. La ejecuta el workflow "Probar en emulador".
# Instala el APK, lo abre y comprueba, manejándolo con un mando virtual (flechas, OK, Atrás, Menú, Inicio):
# que arranca sin errores, el tiempo, las filas (canales, apps), la reproducción de canales,
# «Mis apps» (favoritas y menú de cada app), el botón de Gemini (qué intentos hace y, desactivando a propósito la app de
# Google de la TV, el aviso en pantalla que sale cuando ningún asistente se abre), el apartado «Activar» y el ayudante
# «Mantener inicio»: comprueba que viene
# dentro del APK, que la app lo instala por su cuenta con el instalador de Android sin que quede bloqueado
# («ajustes restringidos»), que el servicio se enciende y que, al pulsar Inicio con el inicio de fábrica, vuelve LUZLINIS.
# Prueba el apartado «Fondo» (colores, los 6 paisajes, oscurecer y la foto propia desde la galería de la TV)
# y las 16 fotos reales de Suiza (crédito de cada foto, elegir una de fondo, que se cargue y que se guarde al reiniciar).
# Al final carga probar-mando.sh: mantener teclas pulsadas, el foco tras cambiar favoritas u ocultas,
# la pantalla «Probar mando» y cientos de pulsaciones aleatorias con semilla fija; repite
# lo principal con una pantalla 4K simulada; y por último prueba «Actualizar»: instala una versión vieja, la
# actualiza desde la propia app con la que hay publicada en GitHub y comprueba que la versión sube.
# Deja capturas y un resumen en prueba-emulador/.
# Uso: probar-en-emulador.sh <ruta-al-apk>   (se ejecuta desde la raíz del repositorio)
set -u

APK=$1
PKG=com.luzlinis.tv
ACT=$PKG/.MainActivity
# Puertos HDMI inventados para las pruebas (el emulador no trae ninguno). Se ponen en ARRANQUE_EXTRA para que
# «reiniciar» abra el launcher con ellos; vacío = el launcher lee lo que diga el emulador.
HDMI_PRUEBA='HDMI 1=conectada=Consola;HDMI 2=espera;HDMI 3=sin;HDMI 4=sin'
ARRANQUE_EXTRA=''
OUT=prueba-emulador
CANALES=app/src/main/assets/canales.json
mkdir -p "$OUT"
: > "$OUT/resumen.txt"
: > "$OUT/registro.txt"
fallos=0

# --- Que un emulador caído no deje la prueba colgada ----------------------------------------------------------
# Una vez el emulador se apagó a mitad de la prueba y los comandos de adb se quedaron esperando más de una hora.
# Ahora: ningún adb espera sin límite; un vigilante mira cada 5 s si el emulador sigue vivo y, si desaparece (o la
# prueba no avanza en 20 min), el script guarda un diagnóstico, lo vuelve a arrancar, reinstala la app y sigue.
ADBREAL=$(command -v adb)
LATIDO="$OUT/.latido"
SECCION="(inicio)"
CAIDAS=0
PRINCIPAL=$$
SALIDAEMU=/tmp/emulador.log
GPU=swangle_indirect   # modo gráfico del emulador. El antiguo («swiftshader_indirect») se cae solo, con un fallo interno suyo, al abrir el panel «Fondo»
ETIQUETAEMU=""             # nombre del archivo de salida del emulador (por defecto, el número de caída)
EMUPID=""
MUESTRASPID=""
VIGILANTEPID=""
LOGPID=""
MUESTREOPID=""
AVISOSPID=""
RAIZ=$(pwd)
PARCIAL=/tmp/parcial
touch "$LATIDO"

adb() {
  case " $* " in
    *" logcat "*)
      case " $* " in
        *" -d "* | *" -c "*) timeout 120 "$ADBREAL" "$@" ;;
        *) "$ADBREAL" "$@" ;;
      esac
      ;;
    *) timeout "${ADBTIEMPO:-240}" "$ADBREAL" "$@" ;;
  esac
}

# «== Apartado ==» se apunta como apartado actual y cada nota cuenta como señal de que la prueba avanza.
nota()  { echo "$*" | tee -a "$OUT/resumen.txt"; case "$1" in "=="*) SECCION="$*"; publicar_parcial ;; esac; touch "$LATIDO" 2> /dev/null; }
bien()  { nota "OK    $*"; }
info()  { nota "INFO  $*"; }
fallo() { nota "FALLO $*"; fallos=$((fallos + 1)); }

diagnostico_emulador() {
  local f="$OUT/emulador-caido-$1.txt" d
  {
    echo "caída $1 durante: $SECCION   ($(date -u +%T) UTC)"
    echo "== adb devices"; timeout 10 "$ADBREAL" devices 2>&1
    echo "== procesos del emulador"; pgrep -af 'qemu|emulator' 2>&1 | cut -c1-200
    echo "== memoria del equipo (MB)"; free -m 2>&1
    echo "== lo que más memoria usa"; ps -eo pid,rss,cmd --sort=-rss 2>&1 | head -n 8 | cut -c1-160
    echo "== mensajes del sistema (dmesg)"; sudo -n dmesg -T 2>&1 | tail -n 40 | cut -c1-240
    echo "== salida del emulador (últimas líneas; la última dice con qué código terminó)"; tail -n 150 "$SALIDAEMU" 2>&1 | cut -c1-300
    echo "== último estado del emulador antes de caer"; head -n 70 "$OUT/emu-estado.txt" 2>&1 | cut -c1-240
    echo "== memoria del grupo de la prueba (cgroup)"
    for d in $(sed -n 's/^0:://p' /proc/self/cgroup 2> /dev/null | head -n 1); do
      for a in memory.max memory.current memory.events memory.swap.current; do echo "$a: $(tr '\n' ' ' < /sys/fs/cgroup$d/$a 2> /dev/null)"; done
    done
    echo "== archivos y espacio"; df -h / /tmp /dev/shm 2>&1 | cut -c1-160; du -sh /tmp /dev/shm 2>&1 | head -n 4
    echo "== archivos grandes del emulador (más de 100 MB)"; find /tmp /dev/shm "$HOME/.android" -xdev -type f -size +100M -printf '%s bytes %p\n' 2>/dev/null | head -n 10
    echo "== informes de caída del emulador"; ls -laR /tmp/android-runner 2>&1 | grep -iE 'dmp|pending|completed|crash' | head -n 20
    find /tmp "$HOME/.android" -xdev -name '*.dmp' -mmin -30 2> /dev/null | head -n 6 | while IFS= read -r d; do
      echo "-- $d"; python3 "$RAIZ/.github/scripts/minidump-resumen.py" "$d" 2>&1 | head -n 70 | cut -c1-240
    done
    echo "== avisos del móvil justo antes de caer"; tail -n 80 "$OUT/logcat-avisos.txt" 2>&1 | cut -c1-260
  } > "$f" 2>&1
  cp "$OUT/emu-estado.txt" "$OUT/emulador-caido-$1-estado.txt" 2> /dev/null
}

# Arranca el emulador (hasta dos intentos), reinstala la app y vuelve a poner el registro en marcha.
# Usa el modo gráfico $GPU. Devuelve 0 si llegó a arrancar y 1 si no.
arrancar_emulador() {
  local sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}} i intento listo="" etiqueta=${ETIQUETAEMU:-$CAIDAS}
  kill "$LOGPID" "$AVISOSPID" 2> /dev/null
  pkill -f 'qemu-system' 2> /dev/null
  pkill -f 'emulator -port' 2> /dev/null
  sleep 3
  rm -rf "$HOME"/.android/avd/test.avd/*.lock 2> /dev/null
  timeout 20 "$ADBREAL" kill-server > /dev/null 2>&1
  timeout 20 "$ADBREAL" start-server > /dev/null 2>&1
  # Hasta dos arranques: a veces el emulador de GitHub se queda a medias sin autorizar a adb.
  for intento in 1 2; do
    SALIDAEMU="/tmp/emulador-$etiqueta-c$CAIDAS-$intento.log"
    # La última línea de la salida dice con qué código terminó el emulador (137 = lo mataron, 134 = abortó, 139 = fallo de memoria).
    (
      "$sdk/emulator/emulator" -port 5554 -avd test -no-window -gpu "$GPU" -no-snapshot -noaudio -no-boot-anim > "$SALIDAEMU" 2>&1
      echo "SALIDA-EMULADOR codigo=$? $(date -u +%T)" >> "$SALIDAEMU"
    ) &
    EMUPID=$!
    for i in $(seq 1 36); do
      sleep 5
      [ "$(timeout 10 "$ADBREAL" shell getprop sys.boot_completed 2> /dev/null | tr -d '\r')" = "1" ] && { listo=si; break; }
    done
    [ -n "$listo" ] && break
    nota "   el emulador no arrancó (intento $intento, gráficos $GPU)"
    pkill -f 'qemu-system' 2> /dev/null
    pkill -f 'emulator -port' 2> /dev/null
    sleep 3
    rm -rf "$HOME"/.android/avd/test.avd/*.lock 2> /dev/null
  done
  [ -n "$listo" ] || return 1
  adb shell input keyevent 82 > /dev/null 2>&1
  adb shell settings put global window_animation_scale 0 > /dev/null 2>&1
  adb shell settings put global transition_animation_scale 0 > /dev/null 2>&1
  adb shell settings put global animator_duration_scale 0 > /dev/null 2>&1
  adb install -r "$APK" > /dev/null 2>&1
  adb logcat -c
  "$ADBREAL" logcat -v time -s LuzPlayer:I LuzInicio:I LuzMando:I LuzFotos:I LuzPantalla:I LuzHdmi:I LuzGemini:I LuzActualizar:I LuzCabecera:I LuzAyudante:I LuzSuiza:I AndroidRuntime:E >> "$OUT/registro.txt" 2>&1 &
  LOGPID=$!
  "$ADBREAL" logcat -v time '*:W' >> "$OUT/logcat-avisos.txt" 2>&1 &
  AVISOSPID=$!
  return 0
}

# Tras una caída: arranca otra vez el mismo emulador y vuelve a abrir la app.
revivir_emulador() {
  nota "   reiniciando el emulador…"
  if ! arrancar_emulador; then
    nota "== el emulador no volvió a arrancar: se corta la prueba =="
    rm -f "$OUT/.reviviendo"
    exit 1
  fi
  nota "   emulador de nuevo en marcha; si algo falla hasta el siguiente apartado puede ser por este reinicio"
  reiniciar || true
}

emulador_caido() {
  CAIDAS=$((CAIDAS + 1))
  fallo "el emulador dejó de responder durante «$SECCION» ($(cat "$OUT/.alarma" 2> /dev/null))"
  diagnostico_emulador "$CAIDAS"
  if [ "$CAIDAS" -gt 8 ]; then
    nota "== demasiadas caídas del emulador: se corta la prueba =="
    rm -f "$OUT/.reviviendo"
    exit 1
  fi
  revivir_emulador
  rm -f "$OUT/.reviviendo"
  touch "$LATIDO"
}

# Mira cada 5 s si el emulador sigue vivo; con tres avisos seguidos (o 20 min sin avanzar) avisa al script principal.
vigilante() {
  local ausentes=0 estado quieto
  while sleep 5; do
    if [ -e "$OUT/.reviviendo" ]; then ausentes=0; continue; fi
    estado=$(timeout 10 "$ADBREAL" get-state 2> /dev/null | tr -d '\r')
    if [ "$estado" = "device" ]; then ausentes=0; else ausentes=$((ausentes + 1)); fi
    quieto=$(( $(date +%s) - $(stat -c %Y "$LATIDO" 2> /dev/null || date +%s) ))
    if [ "$ausentes" -ge 3 ] || [ "$quieto" -ge 1200 ]; then
      echo "estado de adb «${estado:-sin dispositivo}» $ausentes veces seguidas; $quieto s sin avanzar" > "$OUT/.alarma"
      ausentes=0
      : > "$OUT/.reviviendo"
      kill -USR1 "$PRINCIPAL" 2> /dev/null
    fi
  done
}

# Memoria libre y lo que ocupa el emulador cada 5 s: si el equipo se queda sin memoria se verá aquí.
muestreo() {
  while sleep 5; do
    printf '%s libre=%sMB disponible=%sMB emulador=%sMB\n' "$(date -u +%T)" \
      "$(free -m | awk 'NR==2{print $4}')" "$(free -m | awk 'NR==2{print $7}')" \
      "$(ps -eo rss,comm | awk '/qemu/ {s += $1} END {print int(s / 1024)}')"
  done >> "$OUT/memoria.txt" 2> /dev/null
}

# Cada par de minutos (y al empezar un apartado) sube a la rama claude/resultados-parciales lo hecho hasta ahora:
# así se puede ver cómo va la prueba sin esperar a que termine. Solo funciona si el workflow da GH_TOKEN.
publicar_parcial() {
  [ -n "${GH_TOKEN:-}" ] && [ -n "${GITHUB_REPOSITORY:-}" ] || return 0
  local ahora previo
  ahora=$(date +%s)
  previo=$(stat -c %Y "$OUT/.parcial" 2> /dev/null || echo 0)
  [ $((ahora - previo)) -ge 120 ] || return 0
  touch "$OUT/.parcial"
  (
    mkdir -p "$PARCIAL" && cd "$PARCIAL" || exit 0
    [ -d .git ] || git init -q -b claude/resultados-parciales
    cp "$RAIZ/$OUT/resumen.txt" "$RAIZ/$OUT/memoria.txt" . 2> /dev/null
    cp "$RAIZ/$OUT"/emulador-caido-*.txt "$RAIZ/$OUT"/estres*.txt "$RAIZ/$OUT"/emu-estado.txt . 2> /dev/null
    tail -n 1500 "$RAIZ/$OUT/emu-muestras.txt" 2> /dev/null | cut -c1-330 > emu-muestras.txt
    tail -n 800 "$RAIZ/$OUT/logcat-avisos.txt" 2> /dev/null | cut -c1-300 > logcat-avisos.txt
    rm -rf nuevas && mkdir nuevas
    for p in "$RAIZ/$OUT"/*.png; do
      [ -e "$p" ] || continue
      [ -e "$(basename "$p" .png).jpg" ] || cp "$p" nuevas/
    done
    python3 "$RAIZ/.github/scripts/reducir-capturas.py" nuevas . > /dev/null 2>&1
    rm -rf nuevas
    git add -A
    git -c user.name="github-actions[bot]" -c user.email="41898282+github-actions[bot]@users.noreply.github.com" commit -q -m "Parcial $(date -u +%T)"
    timeout 90 git push -q -f "https://x-access-token:${GH_TOKEN}@github.com/${GITHUB_REPOSITORY}.git" HEAD:refs/heads/claude/resultados-parciales
  ) > /dev/null 2>&1
}

trap emulador_caido USR1
trap 'kill $VIGILANTEPID $MUESTREOPID $MUESTRASPID $AVISOSPID 2> /dev/null' EXIT
: > "$OUT/memoria.txt"
: > "$OUT/emu-muestras.txt"
: > "$OUT/logcat-avisos.txt"
rm -f "$OUT/.reviviendo" "$OUT/.alarma" "$OUT/emu-estado.txt"
vigilante &
VIGILANTEPID=$!
muestreo &
MUESTREOPID=$!
# Memoria del equipo y del emulador con más detalle (ficheros abiertos, memoria compartida…): cada 3 s, o cada 2 s en la prueba de aguante.
python3 "$RAIZ/.github/scripts/muestreo-emulador.py" "$OUT/emu-muestras.txt" "$OUT/emu-estado.txt" 3 > /dev/null 2>&1 &
MUESTRASPID=$!

captura() { adb exec-out screencap -p > "$OUT/$1.png" 2> /dev/null; }
tecla()   { adb shell input keyevent "$1"; sleep "${2:-2}"; }
cima()    { adb shell dumpsys activity activities | tr -d '\r' | grep -E 'topResumedActivity|mResumedActivity' | head -n 1 | sed 's/^ *//'; }
tiene()   { echo "$1" | grep -qF -- "$2"; }

# Vuelca la interfaz y la resume: textos, elementos pulsables y cuál tiene el foco.
# Un botón o tarjeta de Compose no lleva el texto en sí mismo sino en sus hijos: se lee de ahí.
ui() {
  local intento err
  rm -f "$OUT/ui.xml"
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
print("TEXTOS", " | ".join(t for t in map(propia, nodos) if t))
print("PULSABLES", " | ".join(etiqueta(n) or '?' for n in pulsables)[:400])
for n in pulsables:
    print("CLICABLE", repr(etiqueta(n)), n.get('bounds'))
for n in nodos:
    if n.get('focused') == 'true':
        print("FOCO", repr(etiqueta(n)), n.get('class'), n.get('bounds'))
        print("FOCOTXT", etiqueta(n))
PY
}

foco_de()     { echo "$1" | grep '^FOCO ' | head -n 1; }
# Ancho en píxeles del elemento que tiene el foco (de sus límites [izq,arr][der,aba]).
ancho_foco() {
  echo "$1" | grep '^FOCO ' | head -n 1 | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | tail -n 1 \
    | sed -E 's/\[([0-9]+),[0-9]+\]\[([0-9]+),[0-9]+\]/\2 \1/' | awk '{print $1 - $2}'
}
foco_texto()  { echo "$1" | grep '^FOCOTXT ' | head -n 1 | cut -d' ' -f2-; }
textos_de()   { echo "$1" | grep '^TEXTOS' | cut -c1-"${2:-300}"; }
resumen_ui() {
  nota "$(echo "$1" | grep -E '^(NODOS|PULSABLES|FOCO |SIN-VOLCADO|AVISO-VOLCADO)' | cut -c1-420)"
}

# Posición (de izquierda a derecha) de un botón de la barra superior según su texto; vacío si no es de la barra.
pos_cabecera() {
  case "$1" in
    *"Fondo:"*) echo 1 ;;
    *"Mis apps"*) echo 2 ;;
    *"Ajustes"*) echo 3 ;;
    *"Activar"* | *"Inicio fijo"*) echo 4 ;;
    "Actualizar" | *"'Actualizar'"*) echo 5 ;;
    *"°"* | *"Tiempo…"* | *"Tiempo no disponible"*) echo 0 ;;
    *) echo "" ;;
  esac
}
es_cabecera() { [ -n "$(pos_cabecera "$1")" ]; }

# ¿Estamos en la pantalla principal (sin ningún panel encima)? Los paneles se dibujan en otra ventana: el volcado solo ve la de arriba.
en_principal() { local v; v=$(ui); tiene "$v" 'Ajustes' && tiene "$v" 'Fondo:'; }

# Pulsa Atrás hasta tres veces: desde cualquier panel se tiene que llegar a la pantalla principal.
volver_a_principal() {
  local i
  for i in 1 2 3; do
    en_principal && return 0
    tecla KEYCODE_BACK 1
  done
  en_principal
}

# Lleva el foco a un botón de la barra superior: 0 tiempo, 1 fondo, 2 mis apps, 3 ajustes, 4 activar, 5 actualizar.
# Primero ARRIBA hasta llegar a la barra y luego a un lado hasta el botón.
ir_a() {
  local q="$1" f p i
  f=$(foco_de "$(ui)")
  for i in 1 2 3 4 5 6 7 8; do
    p=$(pos_cabecera "$f")
    [ -n "$p" ] && break
    tecla KEYCODE_DPAD_UP 1
    f=$(foco_de "$(ui)")
  done
  for i in 1 2 3 4 5 6 7 8; do
    p=$(pos_cabecera "$f")
    [ -z "$p" ] && return 1
    [ "$p" -eq "$q" ] && return 0
    if [ "$p" -lt "$q" ]; then tecla KEYCODE_DPAD_RIGHT 1; else tecla KEYCODE_DPAD_LEFT 1; fi
    f=$(foco_de "$(ui)")
  done
  p=$(pos_cabecera "$f")
  [ "$p" = "$q" ]
}

# Lugar (0, 1, 2…) de un canal en la lista, para saber cuántas veces pulsar DERECHA.
indice_canal() {
  python3 -I -c 'import json,sys; c=json.load(open(sys.argv[1],encoding="utf-8"))["canales"]; print(next((i for i,x in enumerate(c) if x["id"]==sys.argv[2]), -1))' "$CANALES" "$1"
}
id_canal() {
  python3 -I -c 'import json,sys; c=json.load(open(sys.argv[1],encoding="utf-8"))["canales"]; i=int(sys.argv[2]); print(c[i%len(c)]["id"])' "$CANALES" "$1"
}

# Desde la primera app: ARRIBA hasta la fila de canales, al principio de la fila y luego a la derecha hasta el canal $1 (texto $2).
ir_a_canal() {
  local id="$1" nombre="$2" n f i
  n=$(indice_canal "$id")
  case "$n" in '' | -*) return 1 ;; esac
  f=$(foco_de "$(ui)")
  # Entre las apps y los canales puede haber una fila de entradas HDMI: se sube hasta llegar a un canal.
  for i in 1 2 3 4; do
    tiene "$f" "EN VIVO" && break
    tecla KEYCODE_DPAD_UP 1
    f=$(foco_de "$(ui)")
  done
  for i in $(seq 1 18); do adb shell input keyevent KEYCODE_DPAD_LEFT; sleep 0.3; done
  for i in $(seq 1 "$n"); do adb shell input keyevent KEYCODE_DPAD_RIGHT; sleep 0.5; done
  sleep 1
  f=$(foco_de "$(ui)")
  tiene "$f" "$nombre" && return 0
  # Ajuste fino por si se quedó uno antes o uno después.
  tecla KEYCODE_DPAD_RIGHT 1
  f=$(foco_de "$(ui)")
  tiene "$f" "$nombre" && return 0
  tecla KEYCODE_DPAD_LEFT 1
  tecla KEYCODE_DPAD_LEFT 1
  f=$(foco_de "$(ui)")
  tiene "$f" "$nombre"
}

# Líneas del registro del reproductor y del inicio fijo desde la marca $2, para el canal $1.
marca_registro() { wc -l < "$OUT/registro.txt" | tr -d ' '; }
estado_canal()   { tail -n +"$(($2 + 1))" "$OUT/registro.txt" | grep "canal=$1 " | tail -n 1; }
# ¿Consta en el registro, desde la marca $2, que el canal $1 pasó por el estado $3? (no solo el último estado)
vio_estado()     { tail -n +"$(($2 + 1))" "$OUT/registro.txt" | grep -q "canal=$1 estado=$3"; }
# Espera hasta $4 segundos a que conste ese estado.
espera_estado()  { local i; for i in $(seq 1 "${4:-6}"); do vio_estado "$1" "$2" "$3" && return 0; sleep 1; done; return 1; }

# Espera a que el canal $1 se reproduzca (READY) o falle (ERROR), mirando desde la marca $3, hasta $2 segundos.
# Devuelve 0 si se reproduce, 1 si falla y 2 si no pasa ninguna de las dos cosas.
esperar_canal() {
  local id="$1" max="$2" desde="$3" i linea
  ESPERA=0
  for i in $(seq 1 "$max"); do
    linea=$(estado_canal "$id" "$desde")
    case "$linea" in
      *estado=READY*) ESPERA=$i; return 0 ;;
      *estado=ERROR*) ESPERA=$i; return 1 ;;
    esac
    sleep 1
  done
  return 2
}

en_launcher() { cima | grep -q "$PKG/.MainActivity"; }

# Cierra el launcher y lo abre de nuevo desde cero.
reiniciar() {
  local intento otra
  for intento in 1 2 3; do
    adb shell am force-stop "$PKG"
    # Las apps que abre la prueba (Live TV, tienda, asistente...) no deben quedarse delante.
    for otra in com.android.tv com.android.vending com.google.android.katniss com.google.android.permissioncontroller; do
      adb shell am force-stop "$otra" > /dev/null 2>&1
    done
    adb shell "am start -W -n $ACT $ARRANQUE_EXTRA" > /dev/null 2>&1
    sleep 6
    en_launcher && return 0
    nota "AVISO el launcher no quedó delante (intento $intento): $(cima)"
  done
  return 1
}

# Vuelve al launcher pase lo que pase, para que cada apartado empiece igual.
volver() {
  en_launcher || { tecla KEYCODE_BACK 2; en_launcher || reiniciar; }
}

nota "== Dispositivo =="
nota "Android $(adb shell getprop ro.build.version.release | tr -d '\r') (API $(adb shell getprop ro.build.version.sdk | tr -d '\r')), $(adb shell getprop ro.product.model | tr -d '\r'), $(adb shell wm size | tr -d '\r' | tail -n 1), $(adb shell wm density | tr -d '\r' | tail -n 1)"
ALTO=$(adb shell wm size | tr -d '\r' | grep -oE '[0-9]+x[0-9]+' | tail -n 1 | cut -dx -f2)
ALTO=${ALTO:-1080}
ANCHO=$(adb shell wm size | tr -d '\r' | grep -oE '[0-9]+x[0-9]+' | tail -n 1 | cut -dx -f1)
ANCHO=${ANCHO:-1920}
DENS=$(adb shell wm density | tr -d '\r' | grep -oE '[0-9]+' | tail -n 1)
DENS=${DENS:-213}
nota "internet del emulador: $(adb shell ping -c 1 -W 3 api.open-meteo.com 2>&1 | tr -d '\r' | grep -E 'bytes from|unknown host|100% packet loss|Network is unreachable' | head -n 1)"
adb shell settings put global window_animation_scale 0 > /dev/null 2>&1
adb logcat -c
"$ADBREAL" logcat -v time -s LuzPlayer:I LuzInicio:I LuzMando:I LuzFotos:I LuzPantalla:I LuzHdmi:I LuzGemini:I LuzActualizar:I LuzCabecera:I LuzAyudante:I LuzSuiza:I AndroidRuntime:E > "$OUT/registro.txt" 2>&1 &
LOGPID=$!
# Todos los avisos y errores del móvil (el final de este registro se publica con los resultados).
"$ADBREAL" logcat -v time '*:W' > "$OUT/logcat-avisos.txt" 2>&1 &
AVISOSPID=$!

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
tiene "$v" 'LUZLINIS' && bien "se ve el título LUZLINIS" || fallo "no se ve el título LUZLINIS"
tiene "$v" 'Ajustes' && bien "se ve el botón Ajustes" || fallo "no se ve el botón Ajustes"
tiene "$v" 'Fondo: Atardecer' && bien "fondo por defecto: Atardecer" || fallo "no aparece «Fondo: Atardecer»"
tiene "$v" 'Mis apps' && bien "se ve el botón Mis apps" || fallo "no se ve el botón Mis apps"
tiene "$v" 'Activar' && bien "se ve el botón Activar" || fallo "no se ve el botón Activar"
tiene "$v" 'Gemini' && bien "se ve la franja de Gemini" || fallo "no se ve la franja de Gemini"
tiene "$v" 'CANALES EN DIRECTO' && bien "se ve la fila «Canales en directo»" || fallo "no se ve la fila «Canales en directo»"
tiene "$v" 'APLICACIONES' && bien "se ve la fila «Aplicaciones»" || fallo "no se ve la fila «Aplicaciones»"
canalesvistos=$(echo "$v" | grep '^TEXTOS' | grep -o 'EN VIVO' | wc -l | tr -d ' ')
if [ "$canalesvistos" -ge 3 ]; then bien "se ven $canalesvistos canales en directo"; else fallo "se ven pocos canales: $canalesvistos"; fi
n=$(echo "$v" | grep -c '^CLICABLE')
if [ "$n" -ge 8 ]; then bien "hay $n elementos pulsables"; else fallo "pocos elementos pulsables: $n"; fi
f0=$(foco_de "$v")
if [ -n "$f0" ] && ! es_cabecera "$f0" && ! tiene "$f0" 'Gemini' && ! tiene "$f0" 'EN VIVO'; then
  bien "foco inicial en la primera app"
else
  fallo "foco inicial incorrecto: ${f0:-ninguno}"
fi

nota "== El tiempo =="
meteo=0
for _ in 1 2 3 4 5 6 7 8 9 10; do
  if ui | grep '^TEXTOS' | grep -q '°'; then meteo=1; break; fi
  sleep 2
done
v=$(ui)
if [ "$meteo" = 1 ]; then
  bien "la barra de arriba muestra la temperatura"
elif tiene "$v" 'Tiempo no disponible'; then
  info "sin datos del tiempo: «Tiempo no disponible» (¿sin internet en el emulador?)"
else
  fallo "el tiempo se queda cargando: $(textos_de "$v" 200)"
fi
if ir_a 0; then
  tecla KEYCODE_DPAD_CENTER 3
  captura 02-tiempo
  v=$(ui)
  echo "$v" > "$OUT/ui-02-tiempo.txt"
  nota "panel del tiempo: $(textos_de "$v" 330)"
  tiene "$v" 'Open-Meteo' && bien "el panel del tiempo cita a Open-Meteo" || fallo "el panel del tiempo no cita a Open-Meteo"
  tiene "$v" 'Cambiar ciudad' && bien "el panel del tiempo tiene «Cambiar ciudad»" || fallo "el panel del tiempo no tiene «Cambiar ciudad»"
  if [ "$meteo" = 1 ]; then
    if tiene "$v" 'Humedad' && tiene "$v" 'Mañana'; then bien "el panel enseña el tiempo de ahora y la previsión"; else fallo "el panel no enseña la previsión"; fi
  fi
  tiene "$(foco_de "$v")" 'Cambiar ciudad' && bien "el foco empieza en «Cambiar ciudad»" || fallo "foco inicial del panel: $(foco_de "$v")"
  tecla KEYCODE_DPAD_CENTER 2
  captura 03-ciudades
  v=$(ui)
  tiene "$v" 'Elige tu ciudad' && bien "se abre la lista de ciudades" || fallo "no se abre la lista de ciudades"
  tecla KEYCODE_DPAD_RIGHT 1
  nueva=$(foco_texto "$(ui)")
  nota "ciudad elegida con el mando: ${nueva:-?}"
  tecla KEYCODE_DPAD_CENTER 3
  tecla KEYCODE_BACK 2
  encontrada=0
  for _ in 1 2 3 4 5 6 7 8 9 10; do
    t=$(ui | grep '^TEXTOS')
    if [ -n "$nueva" ] && echo "$t" | grep -qF -- "$nueva" && echo "$t" | grep -q '°'; then encontrada=1; break; fi
    sleep 2
  done
  if [ "$encontrada" = 1 ]; then bien "cambiar de ciudad actualiza la barra de arriba ($nueva)"
  elif [ "$meteo" = 1 ]; then fallo "tras cambiar de ciudad la barra no muestra $nueva con su temperatura"
  else info "no se pudo comprobar el cambio de ciudad sin datos del tiempo"; fi
else
  fallo "no se llega con el mando al botón del tiempo"
fi
volver

# ---------------------------------------------------------------- Muchas aplicaciones instaladas
# Una TV de verdad tiene decenas de apps. Con pocas, todo cabe en pantalla y no se nota si algo queda enterrado al final
# de la cuadrícula (así pasó con la tarjeta «Actualizar»: abajo del todo, detrás de todas las apps, y nadie la encontraba).
# Aquí se instalan 40 apps de relleno (paquetes vacíos con nombre y entrada en el menú de apps; las prepara el workflow en
# relleno/) y se comprueba lo que importa a quien tiene muchas: la barra de arriba entera y con la versión, «Actualizar» a la
# vista y alcanzable con el mando, y bajar hasta el final y volver a subir sin perder el foco.
nota "== Pantalla de inicio con muchas aplicaciones (40 apps de relleno) =="
RELLENO="$(dirname "$APK")/relleno"
nrelleno=$(ls "$RELLENO"/relleno-*.apk 2> /dev/null | wc -l | tr -d ' ')
if [ "${nrelleno:-0}" -lt 20 ]; then
  fallo "faltan las apps de relleno para probar la pantalla con muchas apps (¿falló su preparación en el workflow?): ${nrelleno:-0} en $RELLENO"
else
  puestas=0
  for f in "$RELLENO"/relleno-*.apk; do
    if adb install -r "$f" 2>&1 | grep -q Success; then puestas=$((puestas + 1)); fi
  done
  enmovil=$(adb shell pm list packages com.luzlinis.prueba | wc -l | tr -d ' ')
  nota "apps de relleno instaladas: $puestas de $nrelleno · en la TV: $enmovil"
  if [ "$puestas" -ge 20 ] && [ "$enmovil" -ge 20 ]; then bien "se instalaron $puestas apps de relleno"; else fallo "no se instalaron las apps de relleno ($puestas de $nrelleno)"; fi

  marca=$(marca_registro)
  reiniciar || true
  sleep 5
  captura 02c-muchas-apps
  v=$(ui)
  echo "$v" > "$OUT/ui-02c-muchas-apps.txt"
  resumen_ui "$v"
  nota "textos de la pantalla: $(textos_de "$v" 360)"

  # 1. La barra de arriba, entera y con la versión.
  tiene "$v" 'LUZLINIS' && bien "con muchas apps se ve el título LUZLINIS" || fallo "con muchas apps no se ve el título"
  instalada=$(adb shell dumpsys package "$PKG" 2> /dev/null | tr -d '\r' | grep -m1 'versionName=' | sed 's/^ *versionName=//')
  visible=$(echo "$v" | grep '^TEXTOS' | grep -oE 'v[0-9]+\.[0-9]+\.[0-9]+' | head -n 1)
  if [ -n "$visible" ] && [ "$visible" = "v$instalada" ]; then
    bien "la barra de arriba enseña la versión instalada ($visible)"
  else
    fallo "la barra de arriba no enseña la versión instalada (se ve «${visible:-nada}», instalada «${instalada:-?}»)"
  fi
  caja=$(echo "$v" | grep -F "CLICABLE 'Actualizar' " | head -n 1 | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | head -n 1)
  if [ -n "$caja" ]; then
    read -r bx1 by1 bx2 by2 <<< "$(echo "$caja" | grep -oE '[0-9]+' | tr '\n' ' ')"
    nota "botón «Actualizar» de la barra: izquierda $bx1, arriba $by1, derecha $bx2, abajo $by2 (pantalla ${ANCHO}x${ALTO})"
    if [ "$((by2 * 3))" -le "$ALTO" ]; then bien "el botón «Actualizar» está arriba del todo, a la vista aunque haya muchas apps"; else fallo "el botón «Actualizar» no está arriba (su borde de abajo está en $by2 de $ALTO)"; fi
    if [ "$bx1" -ge 0 ] && [ "$bx2" -le "$ANCHO" ]; then bien "el botón «Actualizar» cabe entero en la pantalla"; else fallo "el botón «Actualizar» se sale de la pantalla ($bx1 a $bx2 de $ANCHO)"; fi
  else
    fallo "con muchas apps no hay botón «Actualizar» en la barra de arriba: $(echo "$v" | grep '^PULSABLES' | cut -c1-240)"
  fi
  for boton in 'Fondo:' 'Mis apps' 'Ajustes'; do
    tiene "$v" "$boton" && bien "con muchas apps se ve «$boton»" || fallo "con muchas apps no se ve «$boton»"
  done
  recortes=$(tail -n +"$((marca + 1))" "$OUT/registro.txt" | grep 'LuzCabecera' | sed 's/^.*LuzCabecera[^:]*: //' | sort -u | tr '\n' ';')
  if [ -z "$recortes" ]; then bien "ningún texto de la barra de arriba se corta"; else fallo "se corta algún texto de la barra de arriba: $recortes"; fi
  if tiene "$v" '🔄'; then
    info "la tarjeta «Actualizar» de abajo se ve en la primera pantalla"
  else
    info "con $puestas apps de relleno la tarjeta «Actualizar» de abajo NO se ve en la primera pantalla (así estaba en tu TV): por eso ahora hay también un botón arriba"
  fi

  # 2. Con el mando: ARRIBA hasta la barra, al botón «Actualizar», OK abre su panel y Atrás lo cierra.
  if ir_a 5; then
    bien "con el mando se llega al botón «Actualizar» de la barra de arriba"
    tecla KEYCODE_DPAD_CENTER 3
    captura 02d-muchas-apps-actualizar
    v=$(ui)
    if tiene "$v" 'Actualizar LUZLINIS'; then bien "OK en «Actualizar» abre el panel «Actualizar LUZLINIS»"; else fallo "OK en «Actualizar» no abrió el panel: $(textos_de "$v" 240)"; fi
    tecla KEYCODE_BACK 2
    if en_principal; then
      f=$(foco_de "$(ui)")
      if tiene "$f" "'Actualizar'"; then bien "Atrás cierra el panel y el foco vuelve al botón «Actualizar»"; else info "Atrás cierra el panel; el foco queda en: ${f:-ninguno}"; fi
    else
      fallo "Atrás no devuelve a la pantalla principal desde «Actualizar»: $(cima)"
    fi
  else
    fallo "con muchas apps no se llega con el mando al botón «Actualizar» de la barra de arriba"
  fi

  # 3. Bajar con el mando hasta el final de la cuadrícula (sin perder nunca el foco) y volver a subir.
  ir_a 5 > /dev/null 2>&1
  ultimo=""; bajadas=0; sin_foco=0
  for i in $(seq 1 45); do
    tecla KEYCODE_DPAD_DOWN 1
    f=$(foco_de "$(ui)")
    if [ -z "$f" ]; then sin_foco=$((sin_foco + 1)); continue; fi
    if [ "$f" = "$ultimo" ]; then
      sleep 1.5
      f=$(foco_de "$(ui)")
      [ "$f" = "$ultimo" ] && break
    fi
    ultimo="$f"; bajadas=$i
  done
  captura 02e-muchas-apps-final
  nota "tras $bajadas pulsaciones de ABAJO el foco acabó en: ${ultimo:-ninguno}"
  if [ "$sin_foco" -eq 0 ]; then bien "bajando por la cuadrícula con muchas apps el foco no se pierde nunca"; else fallo "bajando por la cuadrícula con muchas apps el foco se perdió $sin_foco veces"; fi
  if [ -n "$ultimo" ] && ! es_cabecera "$ultimo" && [ "$bajadas" -ge 6 ]; then
    bien "ABAJO recorre toda la cuadrícula ($bajadas pulsaciones) hasta las tarjetas del final"
  else
    fallo "ABAJO no llegó al final de la cuadrícula (pulsaciones $bajadas, foco: ${ultimo:-ninguno})"
  fi
  alcanzada=0
  tiene "$ultimo" 'Actualizar' && alcanzada=1
  for dir in KEYCODE_DPAD_LEFT KEYCODE_DPAD_RIGHT; do
    for i in 1 2 3 4; do
      [ "$alcanzada" = 1 ] && break
      tecla "$dir" 1
      f=$(foco_de "$(ui)")
      if tiene "$f" 'Actualizar' && ! es_cabecera "$f"; then alcanzada=1; fi
    done
  done
  if [ "$alcanzada" = 1 ]; then
    bien "al final de la cuadrícula se llega a la tarjeta «Actualizar»"
    tecla KEYCODE_DPAD_CENTER 3
    tiene "$(ui)" 'Actualizar LUZLINIS' && bien "la tarjeta «Actualizar» de abajo también abre el panel" || fallo "la tarjeta «Actualizar» de abajo no abrió el panel"
    tecla KEYCODE_BACK 2
  else
    info "desde la última fila no se llegó a la tarjeta «Actualizar» de abajo (el foco acabó en: $(foco_de "$(ui)"))"
  fi
  subidas=0; llegado=0
  for i in $(seq 1 45); do
    tecla KEYCODE_DPAD_UP 1
    f=$(foco_de "$(ui)")
    subidas=$i
    if [ -n "$f" ] && es_cabecera "$f"; then llegado=1; break; fi
  done
  if [ "$llegado" = 1 ]; then bien "ARRIBA vuelve a la barra de arriba desde el final ($subidas pulsaciones)"; else fallo "ARRIBA no vuelve a la barra de arriba desde el final en $subidas pulsaciones"; fi

  # Se quitan las apps de relleno: el resto de la prueba sigue con la TV como estaba.
  for n in $(seq -w 1 "$nrelleno"); do adb uninstall "com.luzlinis.prueba.app$n" > /dev/null 2>&1; done
  nota "apps de relleno que quedan en la TV: $(adb shell pm list packages com.luzlinis.prueba | wc -l | tr -d ' ')"
  reiniciar || true
fi

nota "== Mando: botón Fondo (abre el panel de fondos), tarjetas, bajar, Atrás =="
reiniciar
if ir_a 1; then bien "ARRIBA lleva el foco a la barra superior (botón «Fondo»)"; else fallo "no se llega con el mando al botón «Fondo»"; fi
tecla KEYCODE_DPAD_CENTER 3
captura 04-fondo
v=$(ui)
echo "$v" > "$OUT/ui-04-fondo.txt"
resumen_ui "$v"
if tiene "$v" 'Fondo de pantalla' && tiene "$v" 'COLORES' && tiene "$v" 'PAISAJES' && tiene "$v" 'TU FOTO'; then
  bien "pulsar «Fondo» abre el panel con colores, paisajes y tu foto"
else
  fallo "pulsar «Fondo» no abrió el panel de fondos: $(textos_de "$v" 240)"
fi
if tiene "$(foco_de "$v")" 'Atardecer'; then bien "el panel empieza en el fondo que está puesto (Atardecer)"; else fallo "el panel no empieza en «Atardecer»: $(foco_de "$v")"; fi
tecla KEYCODE_DPAD_RIGHT 1
tecla KEYCODE_DPAD_CENTER 2
v=$(ui)
if tiene "$(foco_de "$v")" 'Neón'; then bien "DERECHA lleva al siguiente color (Neón) y OK lo aplica"; else fallo "no se llegó al color «Neón»: $(foco_de "$v")"; fi
tiene "$v" 'Fondo de pantalla' && bien "el panel sigue abierto para ver cómo queda" || fallo "el panel se cerró al elegir un color"
captura 04b-fondo-neon
tecla KEYCODE_BACK 2
v=$(ui)
if tiene "$v" 'Fondo: Neón'; then bien "elegir un color en el panel cambia el fondo a Neón"; else fallo "elegir un color no cambió el fondo"; fi
tecla KEYCODE_DPAD_DOWN 2
f1=$(foco_de "$(ui)")
nota "tras ABAJO: ${f1:-sin foco}"
if [ -n "$f1" ] && ! es_cabecera "$f1"; then bien "ABAJO devuelve el foco a las filas de abajo"; else fallo "ABAJO no devolvió el foco a las filas de abajo"; fi
tecla KEYCODE_DPAD_DOWN 2
f1=$(foco_de "$(ui)")
tecla KEYCODE_DPAD_RIGHT 2
f2=$(foco_de "$(ui)")
if [ "$f1" = "$f2" ]; then tecla KEYCODE_DPAD_LEFT 2; f2=$(foco_de "$(ui)"); fi
nota "tras mover de lado: ${f2:-sin foco}"
if [ -n "$f2" ] && [ "$f1" != "$f2" ]; then bien "DERECHA/IZQUIERDA mueven el foco entre tarjetas"; else fallo "el foco no se mueve entre tarjetas"; fi
for _ in 1 2 3 4 5; do tecla KEYCODE_DPAD_DOWN 1; done
sleep 1
captura 05-abajo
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
tiene "$v" 'Fondo: Neón' && bien "el fondo elegido se conserva" || fallo "el fondo no se conservó"

# Hacia dónde pulsar el mando para acercar el foco a un botón (según dónde están sus cajas en la pantalla).
# Imprime UP, DOWN, LEFT o RIGHT; no imprime nada si no ve el botón o el foco. El tercer dato es la última
# dirección que no movió el foco: entonces se prueba con la otra línea (de lado en vez de arriba o abajo).
direccion_hacia() {
  python3 -I - "$1" "$2" "${3:-}" <<'PY'
import re, sys
objetivo, volcado, sin_efecto = sys.argv[1], sys.argv[2], sys.argv[3]

def caja(linea):
    c = re.findall(r'\[(\d+),(\d+)\]\[(\d+),(\d+)\]', linea)
    return tuple(map(int, c[-1])) if c else None

foco = meta = None
for linea in volcado.splitlines():
    if linea.startswith('FOCO ') and foco is None:
        foco = caja(linea)
    elif linea.startswith('CLICABLE ') and objetivo in linea and meta is None:
        meta = caja(linea)
if not foco or not meta:
    sys.exit(0)
dx = (meta[0] + meta[2]) / 2 - (foco[0] + foco[2]) / 2
dy = (meta[1] + meta[3]) / 2 - (foco[1] + foco[3]) / 2
solapan_x = foco[0] < meta[2] and meta[0] < foco[2]
solapan_y = foco[1] < meta[3] and meta[1] < foco[3]
if solapan_x and not solapan_y:
    vertical = True
elif solapan_y and not solapan_x:
    vertical = False
else:
    vertical = abs(dy) >= abs(dx)
if sin_efecto in ('UP', 'DOWN') and vertical:
    vertical = False
elif sin_efecto in ('LEFT', 'RIGHT') and not vertical:
    vertical = True
if vertical:
    print('DOWN' if dy > 0 else 'UP')
else:
    print('RIGHT' if dx > 0 else 'LEFT')
PY
}

# Dentro de un panel: lleva el foco hasta el botón con ese texto mirando dónde está en pantalla (el foco inicial no siempre
# es el mismo: puede estar en un color, en un paisaje o en «Tu foto»). Si no lo consigue, baja y va a la derecha a ciegas.
ir_a_boton() {
  local objetivo="$1" i f v d previo="" ultima=""
  for i in 1 2 3 4 5 6 7 8 9 10; do
    v=$(ui)
    f=$(foco_de "$v")
    tiene "$f" "$objetivo" && return 0
    if [ -n "$ultima" ] && [ "$f" != "$previo" ]; then ultima=""; fi
    d=$(direccion_hacia "$objetivo" "$v" "$ultima")
    [ -z "$d" ] && break
    previo="$f"
    ultima="$d"
    tecla "KEYCODE_DPAD_$d" 1
  done
  for i in 1 2 3 4 5 6 7 8; do
    f=$(foco_de "$(ui)")
    tiene "$f" "$objetivo" && return 0
    tecla KEYCODE_DPAD_DOWN 1
  done
  for i in 1 2 3; do
    f=$(foco_de "$(ui)")
    tiene "$f" "$objetivo" && return 0
    tecla KEYCODE_DPAD_RIGHT 1
  done
  f=$(foco_de "$(ui)")
  tiene "$f" "$objetivo"
}

nota "== Fondo: los 6 paisajes =="
PAISAJES=("Montañas al atardecer" "Lago al amanecer" "Bosque con niebla" "Aurora boreal" "Playa al atardecer" "Dunas con luna")
CORTOS=("Montañas" "Lago" "Bosque" "Aurora" "Playa" "Dunas")
# Cómo se llega de un paisaje al siguiente (van de tres en tres): derecha, derecha, abajo y dos a la izquierda, derecha, derecha.
MOVER=("" "RIGHT" "RIGHT" "DOWN LEFT LEFT" "RIGHT" "RIGHT")
reiniciar
if ir_a 1; then
  tecla KEYCODE_DPAD_CENTER 3
  tecla KEYCODE_DPAD_DOWN 1
  f=$(foco_de "$(ui)")
  if ! tiene "$f" "${PAISAJES[0]}"; then tecla KEYCODE_DPAD_LEFT 1; f=$(foco_de "$(ui)"); fi
  if tiene "$f" "${PAISAJES[0]}"; then
    bien "ABAJO desde los colores llega al primer paisaje"
    for i in 0 1 2 3 4 5; do
      if [ "$i" -gt 0 ]; then
        tecla KEYCODE_DPAD_CENTER 3
        f=$(foco_de "$(ui)")
        tiene "$f" "${PAISAJES[$((i - 1))]}" || fallo "al reabrir el panel el foco no está en el paisaje puesto «${PAISAJES[$((i - 1))]}»: $f"
        for t in ${MOVER[$i]}; do tecla "KEYCODE_DPAD_$t" 1; done
        f=$(foco_de "$(ui)")
      fi
      if ! tiene "$f" "${PAISAJES[$i]}"; then
        fallo "el mando no llega al paisaje «${PAISAJES[$i]}»: $f"
        volver_a_principal || true
        continue
      fi
      tecla KEYCODE_DPAD_CENTER 1
      sleep 5
      captura "fondo-paisaje-$((i + 1))-panel"
      tecla KEYCODE_BACK 2
      captura "fondo-paisaje-$((i + 1))"
      v=$(ui)
      if tiene "$v" "Fondo: ${CORTOS[$i]}"; then bien "«${PAISAJES[$i]}» queda de fondo"; else fallo "«${PAISAJES[$i]}» no quedó de fondo: $(textos_de "$v" 120)"; fi
    done
  else
    fallo "ABAJO desde los colores no llega al primer paisaje: $f"
    volver_a_principal || true
  fi
else
  fallo "no se llega con el mando al botón «Fondo»"
fi

nota "== Fondo: se recuerda el paisaje y se puede oscurecer =="
reiniciar
sleep 3
captura fondo-paisaje-reiniciado
v=$(ui)
if tiene "$v" 'Fondo: Dunas'; then bien "el paisaje elegido se conserva al reiniciar"; else fallo "el paisaje no se conservó: $(textos_de "$v" 120)"; fi
if ir_a 1; then
  tecla KEYCODE_DPAD_CENTER 3
  if ir_a_boton "Oscurecer"; then
    v=$(ui)
    tiene "$v" 'Oscurecer: Normal' && bien "el oscurecido empieza en «Normal»" || fallo "el oscurecido no empieza en «Normal»: $(textos_de "$v" 200)"
    tecla KEYCODE_DPAD_CENTER 3
    captura fondo-oscuro-fuerte
    v=$(ui)
    tiene "$v" 'Oscurecer: Fuerte' && bien "OK sobre «Oscurecer» pasa a «Fuerte»" || fallo "«Oscurecer» no pasó a «Fuerte»: $(textos_de "$v" 200)"
    tecla KEYCODE_DPAD_CENTER 3
    captura fondo-oscuro-suave
    v=$(ui)
    tiene "$v" 'Oscurecer: Suave' && bien "otro OK pasa a «Suave»" || fallo "«Oscurecer» no pasó a «Suave»: $(textos_de "$v" 200)"
  else
    fallo "no se llega con el mando al botón «Oscurecer»: $(foco_de "$(ui)")"
  fi
  volver_a_principal || true
else
  fallo "no se llega con el mando al botón «Fondo»"
fi
# El nivel elegido se conserva al reiniciar; un OK más lo deja otra vez en «Normal».
reiniciar
if ir_a 1; then
  tecla KEYCODE_DPAD_CENTER 3
  if ir_a_boton "Oscurecer"; then
    v=$(ui)
    tiene "$v" 'Oscurecer: Suave' && bien "el nivel de oscurecido se conserva al reiniciar" || fallo "el nivel de oscurecido no se conservó: $(echo "$v" | grep -oE 'Oscurecer: [A-Za-z]+' | head -n 1)"
    tecla KEYCODE_DPAD_CENTER 2
  fi
  volver_a_principal || true
fi

nota "== Fondo: tu propia foto (galería de la TV) =="
FOTOS=/tmp/fotos-prueba
rm -rf "$FOTOS" && mkdir -p "$FOTOS"
# Tres fotos de prueba (no son de nadie): una de 3:2, una de 16:9 con una rejilla fina para ver la nitidez y una vertical.
python3 -I - "$FOTOS" <<'PY'
import sys
from PIL import Image, ImageDraw, ImageFont
carpeta = sys.argv[1]

def fuente(tam):
    try:
        return ImageFont.load_default(size=tam)
    except Exception:
        return ImageFont.load_default()

def vertical(w, h, arriba, abajo):
    im = Image.new("RGB", (w, h))
    d = ImageDraw.Draw(im)
    for y in range(h):
        t = y / (h - 1)
        d.line([(0, y), (w, y)], fill=tuple(round(a + (b - a) * t) for a, b in zip(arriba, abajo)))
    return im

# 1. Paisaje 3:2
im = vertical(3000, 2000, (30, 40, 110), (250, 150, 90))
d = ImageDraw.Draw(im)
d.ellipse((1900, 900, 2300, 1300), fill=(255, 235, 190))
d.polygon([(0, 2000), (0, 1500), (500, 1150), (900, 1450), (1400, 1000), (2000, 1500), (2500, 1200), (3000, 1550), (3000, 2000)], fill=(40, 25, 70))
d.text((120, 120), "FOTO 1 · 3000x2000", fill=(255, 255, 255), font=fuente(110))
im.save(carpeta + "/luz-prueba-1.jpg", quality=90)

# 2. 16:9 con rejilla de 1 píxel cada 40
im = vertical(1600, 900, (10, 120, 140), (230, 90, 140))
d = ImageDraw.Draw(im)
for x in range(0, 1600, 40):
    d.line([(x, 0), (x, 900)], fill=(255, 255, 255))
for y in range(0, 900, 40):
    d.line([(0, y), (1600, y)], fill=(255, 255, 255))
d.ellipse((600, 250, 1000, 650), outline=(255, 255, 0), width=6)
d.text((60, 40), "FOTO 2 · 1600x900", fill=(255, 255, 255), font=fuente(70))
im.save(carpeta + "/luz-prueba-2.jpg", quality=90)

# 3. Vertical 2:3
im = vertical(1200, 1800, (20, 100, 60), (30, 50, 160))
d = ImageDraw.Draw(im)
d.ellipse((300, 600, 900, 1200), fill=(255, 210, 90))
d.text((60, 60), "FOTO 3 · VERTICAL", fill=(255, 255, 255), font=fuente(90))
im.save(carpeta + "/luz-prueba-3.jpg", quality=90)
print("fotos de prueba creadas")
PY
adb shell mkdir -p /sdcard/Pictures > /dev/null 2>&1
for n in 1 2 3; do
  adb push "$FOTOS/luz-prueba-$n.jpg" /sdcard/Pictures/ > /dev/null 2>&1
  adb shell am broadcast -a android.intent.action.MEDIA_SCANNER_SCAN_FILE -d "file:///sdcard/Pictures/luz-prueba-$n.jpg" > /dev/null 2>&1
done
adb shell content call --uri content://media --method scan_volume --arg external_primary > /dev/null 2>&1
sleep 6
nota "fotos en la TV: $(adb shell ls /sdcard/Pictures 2>&1 | tr -d '\r' | tr '\n' ' ')"
nota "fotos que ve la galería de Android: $(adb shell content query --uri content://media/external/images/media --projection _display_name 2>&1 | tr -d '\r' | grep -c 'luz-prueba')"

adb shell pm revoke "$PKG" android.permission.READ_MEDIA_IMAGES > /dev/null 2>&1
adb shell pm revoke "$PKG" android.permission.READ_EXTERNAL_STORAGE > /dev/null 2>&1
reiniciar
if ir_a 1; then
  tecla KEYCODE_DPAD_CENTER 3
  if ir_a_boton "Fotos de la TV o USB"; then
    bien "el mando llega al botón «Fotos de la TV o USB»"
    tecla KEYCODE_DPAD_CENTER 4
    c=$(cima)
    nota "tras pulsar «Fotos de la TV o USB» sin permiso: $c"
    captura fondo-permiso
    if echo "$c" | grep -qi 'permissioncontroller\|GrantPermissions'; then
      bien "sin permiso, la TV pregunta si se dejan ver las fotos"
    else
      info "no apareció el aviso del permiso de fotos (en algunas TV no existe): $c"
    fi
    # Se rechaza con Atrás: la app no se rompe y el panel sigue ahí.
    tecla KEYCODE_BACK 3
    if en_launcher; then bien "si se rechaza el permiso, el launcher sigue delante"; else fallo "al rechazar el permiso el launcher dejó de estar delante: $(cima)"; fi
    v=$(ui)
    tiene "$v" 'Fondo de pantalla' && bien "tras rechazar el permiso, el panel «Fondo» sigue abierto" || info "tras rechazar el permiso el panel ya no está: $(textos_de "$v" 160)"
  else
    fallo "no se llega al botón «Fotos de la TV o USB»: $(foco_de "$(ui)")"
  fi
  volver_a_principal || true
else
  fallo "no se llega con el mando al botón «Fondo»"
fi

adb shell pm grant "$PKG" android.permission.READ_MEDIA_IMAGES > /dev/null 2>&1
adb shell pm grant "$PKG" android.permission.READ_EXTERNAL_STORAGE > /dev/null 2>&1
reiniciar
if ir_a 1; then
  tecla KEYCODE_DPAD_CENTER 3
  if ir_a_boton "Fotos de la TV o USB"; then
    tecla KEYCODE_DPAD_CENTER 5
    v=$(ui)
    echo "$v" > "$OUT/ui-fondo-galeria.txt"
    captura fondo-galeria
    if tiene "$v" 'Elige una foto'; then
      bien "con permiso, «Fotos de la TV o USB» abre la galería"
      nota "fotos en la galería de la app: $(echo "$v" | grep -c '^CLICABLE') elementos pulsables"
      if tiene "$v" 'No encontré fotos'; then
        info "la galería no vio las fotos de prueba (la TV no las ha indexado todavía)"
        volver_a_principal || true
      else
        tecla KEYCODE_DPAD_CENTER 1
        sleep 7
        v=$(ui)
        captura fondo-foto-1-panel
        if tiene "$v" 'Fondo de pantalla' && tiene "$v" 'Quitar foto'; then
          bien "al elegir una foto se vuelve al panel «Fondo» con «Tu foto» y «Quitar foto»"
        else
          fallo "tras elegir una foto el panel no muestra «Quitar foto»: $(textos_de "$v" 240)"
        fi
        nota "registro de la foto: $(grep 'LuzFotos' "$OUT/registro.txt" | tail -n 2 | sed 's/^.*LuzFotos[^:]*: //' | tr '\n' ';')"
        if grep -q 'LuzFotos.*foto guardada' "$OUT/registro.txt"; then bien "la foto se guardó en la TV (reducida al tamaño de la pantalla)"; else fallo "no consta que la foto se guardara"; fi
        tecla KEYCODE_BACK 2
        captura fondo-foto-1
        v=$(ui)
        if tiene "$v" 'Fondo: Mi foto'; then bien "la foto queda de fondo («Fondo: Mi foto»)"; else fallo "la foto no quedó de fondo: $(textos_de "$v" 120)"; fi

        # Otra foto de la galería (la de 16:9, con rejilla) para ver cómo se ve de nítida.
        ir_a 1 > /dev/null 2>&1
        tecla KEYCODE_DPAD_CENTER 3
        if ir_a_boton "Fotos de la TV o USB"; then
          tecla KEYCODE_DPAD_CENTER 5
          tecla KEYCODE_DPAD_RIGHT 1
          tecla KEYCODE_DPAD_CENTER 1
          sleep 7
          tecla KEYCODE_BACK 2
          captura fondo-foto-2
          tiene "$(ui)" 'Fondo: Mi foto' && bien "se puede cambiar por otra foto" || fallo "no se pudo cambiar por otra foto"
        else
          fallo "no se vuelve a llegar al botón «Fotos de la TV o USB»"
          volver_a_principal || true
        fi

        reiniciar
        sleep 3
        captura fondo-foto-reiniciada
        v=$(ui)
        if tiene "$v" 'Fondo: Mi foto'; then bien "la foto de fondo se conserva al reiniciar"; else fallo "la foto no se conservó al reiniciar: $(textos_de "$v" 120)"; fi

        # Quitar la foto devuelve el fondo de siempre.
        ir_a 1 > /dev/null 2>&1
        tecla KEYCODE_DPAD_CENTER 3
        if ir_a_boton "Quitar foto"; then
          tecla KEYCODE_DPAD_CENTER 3
          v=$(ui)
          if ! tiene "$v" 'Quitar foto'; then bien "«Quitar foto» borra la foto guardada"; else fallo "«Quitar foto» no quitó la foto: $(textos_de "$v" 200)"; fi
          tecla KEYCODE_BACK 2
          tiene "$(ui)" 'Fondo: Atardecer' && bien "al quitar la foto vuelve el fondo Atardecer" || fallo "al quitar la foto no volvió el fondo Atardecer"
        else
          fallo "no se llega al botón «Quitar foto»: $(foco_de "$(ui)")"
          volver_a_principal || true
        fi
      fi
    else
      fallo "con permiso, «Fotos de la TV o USB» no abrió la galería: $(textos_de "$v" 240)"
      volver_a_principal || true
    fi
  else
    fallo "no se llega al botón «Fotos de la TV o USB»: $(foco_de "$(ui)")"
    volver_a_principal || true
  fi
else
  fallo "no se llega con el mando al botón «Fondo»"
fi

# «Buscar en archivos» abre el explorador de archivos de la TV (si lo tiene) y al volver todo sigue igual.
reiniciar
if ir_a 1; then
  tecla KEYCODE_DPAD_CENTER 3
  if ir_a_boton "Buscar en archivos"; then
    tecla KEYCODE_DPAD_CENTER 4
    c=$(cima)
    nota "tras pulsar «Buscar en archivos»: $c"
    captura fondo-archivos
    if echo "$c" | grep -q "$PKG"; then
      info "«Buscar en archivos» no abrió ningún explorador (esta TV de prueba puede no tenerlo)"
    else
      bien "«Buscar en archivos» abre el explorador de archivos de la TV"
      tecla KEYCODE_BACK 3
      if en_launcher; then bien "al volver del explorador el launcher sigue delante"; else fallo "al volver del explorador el launcher no está delante: $(cima)"; fi
    fi
  else
    fallo "no se llega al botón «Buscar en archivos»: $(foco_de "$(ui)")"
  fi
  volver_a_principal || true
else
  fallo "no se llega con el mando al botón «Fondo»"
fi
adb shell rm -f /sdcard/Pictures/luz-prueba-1.jpg /sdcard/Pictures/luz-prueba-2.jpg /sdcard/Pictures/luz-prueba-3.jpg > /dev/null 2>&1

nota "== Fondo: fotos reales de Suiza (Wikimedia Commons) =="
# Espera hasta $3 segundos a que el registro de la app (desde la línea $2) tenga una línea con el texto $1.
esperar_registro() {
  local patron="$1" desde="$2" max="$3" i
  for i in $(seq 1 "$max"); do
    tail -n +"$((desde + 1))" "$OUT/registro.txt" | grep -q -- "$patron" && return 0
    sleep 1
  done
  return 1
}
reiniciar
if ir_a 1; then
  tecla KEYCODE_DPAD_CENTER 3
  v=$(ui)
  captura fondo-suiza-0-fondo
  if tiene "$v" 'Fotos de Suiza'; then bien "el panel «Fondo» ofrece el botón «Fotos de Suiza»"; else fallo "el panel «Fondo» no ofrece «Fotos de Suiza»: $(textos_de "$v" 240)"; fi
  if ir_a_boton 'Fotos de Suiza'; then
    bien "el mando llega al botón «Fotos de Suiza»"
    marca=$(marca_registro)
    tecla KEYCODE_DPAD_CENTER 4
    v=$(ui)
    echo "$v" > "$OUT/ui-fondo-suiza.txt"
    captura fondo-suiza-1-panel
    nota "panel de Suiza: $(textos_de "$v" 600)"
    if tiene "$v" 'Wikimedia Commons' && tiene "$v" 'Volver' && tiene "$v" 'Oscurecer'; then
      bien "se abre el panel «Fotos de Suiza» con el crédito de la foto, «Oscurecer» y «Volver»"
    else
      fallo "el panel «Fotos de Suiza» no se ve completo: $(textos_de "$v" 300)"
    fi
    # La licencia pide nombrar a quien hizo la foto y la licencia: la primera foto enfocada lo enseña.
    if tiene "$v" 'Foto: Roy Egloff · CC BY-SA 4.0 · Wikimedia Commons'; then
      bien "la primera foto enseña su crédito: autor, licencia y de dónde viene"
    else
      fallo "la primera foto no enseña su crédito completo: $(echo "$v" | grep -oE 'Foto: [^|]*' | head -n 1)"
    fi
    nc=$(echo "$v" | grep -c "^CLICABLE")
    nota "elementos pulsables a la vista en el panel: $nc"
    if tiene "$(foco_de "$v")" 'Cervino y lago'; then bien "el foco empieza en la primera foto"; else info "el foco empieza en: $(foco_de "$v")"; fi

    # Se recorre la cuadrícula hasta la última foto: ABAJO por la columna de la izquierda (hay 8 filas) y un paso a la derecha.
    llego=0
    for i in 1 2 3 4 5 6 7 8 9 10; do
      tecla KEYCODE_DPAD_DOWN 1
      v=$(ui)
      if tiene "$v" 'Foto: Dmitry A. Mottl'; then llego=1; break; fi
    done
    if [ "$llego" = 1 ]; then
      bien "ABAJO recorre las filas de la cuadrícula hasta la penúltima foto ($i pulsaciones)"
    else
      fallo "ABAJO no llegó al final de la cuadrícula tras 10 pulsaciones: $(echo "$v" | grep -oE 'Foto: [^|]*' | head -n 1) · foco: $(foco_de "$v")"
    fi
    captura fondo-suiza-3-final
    tecla KEYCODE_DPAD_RIGHT 1
    v=$(ui)
    if tiene "$v" 'Foto: Hansueli Krapf · CC BY-SA 3.0 · Wikimedia Commons'; then
      bien "DERECHA llega a la última foto («Sils Maria») y enseña su crédito"
    else
      fallo "no se llegó a la última foto: $(echo "$v" | grep -oE 'Foto: [^|]*' | head -n 1) · foco: $(foco_de "$v")"
    fi

    # OK la pone de fondo al momento y el panel sigue abierto.
    marca=$(marca_registro)
    tecla KEYCODE_DPAD_CENTER 1
    if esperar_registro 'LuzSuiza.*foto cargada: sils' "$marca" 15; then
      bien "al pulsar OK, la foto se carga para el fondo: $(tail -n +"$((marca + 1))" "$OUT/registro.txt" | grep 'LuzSuiza.*foto cargada: sils' | head -n 1 | sed 's/^.*LuzSuiza[^:]*: //')"
    else
      fallo "la foto elegida no llegó a cargarse (registro: $(tail -n +"$((marca + 1))" "$OUT/registro.txt" | grep 'LuzSuiza' | sed 's/^.*LuzSuiza[^:]*: //' | tr '\n' ';' | cut -c1-300))"
    fi
    sleep 3
    captura fondo-suiza-4-elegida
    v=$(ui)
    if tiene "$v" '✓'; then bien "la foto elegida lleva la marca ✓ y el panel sigue abierto"; else fallo "la foto elegida no lleva la marca ✓: $(textos_de "$v" 240)"; fi
    if grep -q 'LuzSuiza.*no se pudo' "$OUT/registro.txt"; then fallo "alguna foto de Suiza no se pudo leer: $(grep 'LuzSuiza.*no se pudo' "$OUT/registro.txt" | sed 's/^.*LuzSuiza[^:]*: //' | head -n 3 | tr '\n' ';')"; else bien "ninguna foto ni miniatura dio error de lectura"; fi
    nota "memoria con una foto de Suiza de fondo: $(adb shell dumpsys meminfo "$PKG" 2> /dev/null | tr -d '\r' | grep -E 'TOTAL PSS|Java Heap:|Native Heap:|Graphics:' | head -n 4 | tr -s ' ' | tr '\n' ';')"

    # «Oscurecer» también está en este panel.
    if ir_a_boton 'Oscurecer'; then
      v=$(ui)
      if tiene "$v" 'Oscurecer: Normal'; then
        tecla KEYCODE_DPAD_CENTER 2
        v=$(ui)
        if tiene "$v" 'Oscurecer: Fuerte'; then bien "«Oscurecer» funciona también dentro de «Fotos de Suiza»"; else fallo "«Oscurecer» no cambió dentro de «Fotos de Suiza»: $(echo "$v" | grep -oE 'Oscurecer: [A-Za-z]+' | head -n 1)"; fi
        tecla KEYCODE_DPAD_CENTER 1
        tecla KEYCODE_DPAD_CENTER 1
      else
        info "el oscurecido no empezaba en «Normal»: $(echo "$v" | grep -oE 'Oscurecer: [A-Za-z]+' | head -n 1)"
      fi
    else
      fallo "no se llega al botón «Oscurecer» del panel de Suiza: $(foco_de "$(ui)")"
    fi

    # Volver lleva al panel «Fondo»; cerrarlo deja la foto de fondo y el rótulo «Fondo: Suiza».
    if ir_a_boton 'Volver'; then
      tecla KEYCODE_DPAD_CENTER 2
      v=$(ui)
      if tiene "$v" 'Fondo de pantalla'; then bien "«Volver» lleva al panel «Fondo»"; else fallo "«Volver» no lleva al panel «Fondo»: $(textos_de "$v" 200)"; fi
      if tiene "$(foco_de "$v")" 'Fotos de Suiza'; then bien "con una foto de Suiza de fondo, el foco del panel «Fondo» empieza en «Fotos de Suiza»"; else info "foco del panel «Fondo» con una foto de Suiza: $(foco_de "$v")"; fi
    else
      fallo "no se llega al botón «Volver» del panel de Suiza"
    fi
    tecla KEYCODE_BACK 2
    v=$(ui)
    if tiene "$v" 'Fondo: Suiza'; then bien "la foto de Suiza queda de fondo («Fondo: Suiza»)"; else fallo "el rótulo del fondo no dice «Fondo: Suiza»: $(textos_de "$v" 160)"; fi
    captura fondo-suiza-5-fondo

    # Se recuerda al reiniciar y el panel se abre sobre la foto elegida.
    reiniciar
    sleep 3
    v=$(ui)
    if tiene "$v" 'Fondo: Suiza'; then bien "la foto de Suiza se conserva al reiniciar"; else fallo "la foto de Suiza no se conservó: $(textos_de "$v" 160)"; fi
    if ir_a 1; then
      tecla KEYCODE_DPAD_CENTER 3
      if tiene "$(foco_de "$(ui)")" 'Fotos de Suiza'; then
        tecla KEYCODE_DPAD_CENTER 4
        v=$(ui)
        if tiene "$v" 'Foto: Hansueli Krapf'; then bien "al reabrir «Fotos de Suiza», el foco está en la foto puesta de fondo"; else fallo "al reabrir «Fotos de Suiza» el foco no está en la foto puesta: $(echo "$v" | grep -oE 'Foto: [^|]*' | head -n 1)"; fi
        tecla KEYCODE_BACK 2
      else
        info "al abrir «Fondo» el foco no empieza en «Fotos de Suiza»: $(foco_de "$(ui)")"
      fi
      # Se vuelve a un color (Atardecer) para que lo que sigue empiece como antes.
      if ir_a_boton 'Atardecer'; then
        tecla KEYCODE_DPAD_CENTER 2
        tecla KEYCODE_BACK 2
        v=$(ui)
        if tiene "$v" 'Fondo: Atardecer'; then bien "elegir un color después de una foto de Suiza vuelve a poner el color"; else fallo "no se volvió al color Atardecer: $(textos_de "$v" 160)"; fi
      else
        fallo "no se llega al color «Atardecer»: $(foco_de "$(ui)")"
      fi
    else
      fallo "no se llega con el mando al botón «Fondo» tras reiniciar"
    fi
    volver_a_principal || true
  else
    fallo "no se llega al botón «Fotos de Suiza»: $(foco_de "$(ui)")"
    volver_a_principal || true
  fi
else
  fallo "no se llega con el mando al botón «Fondo»"
fi
reiniciar

nota "== Abrir una app desde una tarjeta =="
reiniciar   # el foco empieza en la primera tarjeta («Live TV»)
nota "foco antes de pulsar: $(foco_de "$(ui)")"
tecla KEYCODE_DPAD_CENTER 6
c=$(cima)
nota "tras pulsar la primera tarjeta: $c"
if echo "$c" | grep -q "$PKG"; then fallo "pulsar la tarjeta no abrió ninguna app"; else bien "la tarjeta abre su app"; fi

nota "== Canales en directo =="
reiniciar
adb logcat -c
if ir_a_canal dw-es "DW Español"; then
  bien "el mando llega al canal «DW Español»"
  captura 06-canal-elegido
  marca=$(marca_registro)
  tecla KEYCODE_DPAD_CENTER 2
  if cima | grep -q "$PKG/.PlayerActivity"; then bien "OK abre el reproductor"; else fallo "OK no abrió el reproductor: $(cima)"; fi
  sleep 3
  captura 07-canal-reproduciendo
  if esperar_canal dw-es 70 "$marca"; then
    bien "«DW Español» se reproduce"
    # Con el vídeo en pantalla el volcado de la interfaz tarda mucho: aquí solo se usan capturas.
    sleep 6
    captura 09-canal-limpio
    tecla KEYCODE_DPAD_CENTER 1
    captura 08-canal-info
    siguiente=$(id_canal "$(( $(indice_canal dw-es) + 1 ))")
    marca=$(marca_registro)
    tecla KEYCODE_DPAD_RIGHT 1
    if espera_estado "$siguiente" "$marca" CARGANDO 8; then
      bien "DERECHA cambia al canal siguiente ($siguiente)"
      if esperar_canal "$siguiente" 60 "$marca"; then
        bien "el canal siguiente también se reproduce"
        sleep 2
        captura 09b-canal-siguiente
      else
        info "el canal siguiente no llegó a reproducirse a tiempo ($siguiente)"
      fi
    else
      fallo "DERECHA no cambió de canal"
    fi
    marca=$(marca_registro)
    tecla KEYCODE_DPAD_LEFT 1
    if espera_estado dw-es "$marca" CARGANDO 8; then bien "IZQUIERDA vuelve al canal anterior"; else fallo "IZQUIERDA no volvió al canal anterior"; fi
    marca=$(marca_registro)
    tecla KEYCODE_MEDIA_NEXT 1
    if espera_estado "$siguiente" "$marca" CARGANDO 8; then bien "la tecla «Siguiente» del mando cambia de canal"; else fallo "la tecla «Siguiente» del mando no cambió de canal"; fi
    marca=$(marca_registro)
    tecla KEYCODE_MEDIA_PREVIOUS 1
    if espera_estado dw-es "$marca" CARGANDO 8; then bien "la tecla «Anterior» del mando vuelve al canal anterior"; else fallo "la tecla «Anterior» del mando no volvió al canal anterior"; fi
    tecla KEYCODE_MENU 1
    if cima | grep -q "$PKG/.PlayerActivity"; then bien "la tecla Menú no saca del reproductor"; else fallo "la tecla Menú sacó del reproductor: $(cima)"; fi
  else
    fallo "«DW Español» no llegó a reproducirse: $(estado_canal dw-es "$marca")"
    nota "pantalla del reproductor: $(textos_de "$(ui)" 300)"
    captura 09-canal-fallo
  fi
  tecla KEYCODE_BACK 3
  if en_launcher; then bien "Atrás en el reproductor vuelve al launcher"; else fallo "Atrás no volvió al launcher: $(cima)"; fi
else
  fallo "no se llega con el mando al canal «DW Español»: $(foco_de "$(ui)")"
fi
volver

nota "== Canal que solo se ve desde España (La 1) =="
reiniciar
if ir_a_canal la1 "La 1"; then
  marca=$(marca_registro)
  tecla KEYCODE_DPAD_CENTER 2
  esperar_canal la1 45 "$marca"
  r=$?
  v=$(ui)
  captura 10-canal-geo
  if [ "$r" = 0 ]; then
    info "«La 1» se reproduce también desde fuera de España"
  elif [ "$r" = 1 ]; then
    if tiene "$v" 'No se pudo reproducir La 1'; then bien "«La 1» no se ve desde aquí y la pantalla lo explica: $(textos_de "$v" 260)"; else fallo "«La 1» falló pero no se enseña el aviso: $(textos_de "$v" 200)"; fi
  else
    fallo "«La 1» se quedó cargando sin llegar a reproducirse ni avisar: $(textos_de "$v" 200)"
  fi
  tecla KEYCODE_BACK 3
  en_launcher && bien "se vuelve al launcher tras un canal con fallo" || fallo "no se volvió al launcher: $(cima)"
else
  fallo "no se llega con el mando al canal «La 1»"
fi
volver

nota "== Gemini =="
# El botón prueba varias formas de abrir el asistente de voz, una tras otra (cada una espera unos segundos a ver si algo se abre).
# Termina con una de dos líneas en el registro: «se abrió: …» si alguna se vio, o «ningún asistente respondió» (y entonces sale un
# aviso en pantalla que dice qué se probó). $1 = desde qué línea del registro, $2 = cuántos finales como mínimo, $3 = hasta cuántas
# vueltas de 2 s esperar.
esperar_gemini() {
  local desde="$1" minimo="$2" max="$3" i n
  for i in $(seq 1 "$max"); do
    n=$(tail -n +"$((desde + 1))" "$OUT/registro.txt" | grep -cE 'LuzGemini.*(se abrió: |ningún asistente respondió)')
    [ "${n:-0}" -ge "$minimo" ] && return 0
    sleep 2
  done
  return 1
}
reiniciar
f=$(foco_de "$(ui)")
for _ in 1 2 3 4 5; do
  tiene "$f" 'Gemini' && break
  tecla KEYCODE_DPAD_UP 1
  f=$(foco_de "$(ui)")
done
if tiene "$f" 'Gemini'; then
  bien "el mando llega a la franja de Gemini"
  nota "el emulador resuelve: asistente=$(adb shell cmd package resolve-activity --brief -a android.intent.action.ASSIST 2>&1 | tr -d '\r' | tail -n 1) | búsqueda por voz=$(adb shell cmd package resolve-activity --brief -a android.speech.action.WEB_SEARCH 2>&1 | tr -d '\r' | tail -n 1)"
  marca=$(marca_registro)
  tecla KEYCODE_DPAD_CENTER 1
  if esperar_gemini "$marca" 1 25; then
    captura 15b-gemini
    lg=$(tail -n +"$((marca + 1))" "$OUT/registro.txt" | grep 'LuzGemini' | sed 's/^.*LuzGemini[^:]*: //')
    nota "registro de Gemini: $(echo "$lg" | tr '\n' ';' | cut -c1-700)"
    ni=$(echo "$lg" | grep -c '^intento: ')
    if [ "${ni:-0}" -ge 1 ]; then bien "el botón de Gemini probó $ni forma(s) de abrir el asistente y anotó cada resultado"; else fallo "el botón de Gemini no anotó ningún intento"; fi
    if echo "$lg" | grep -q '^se abrió: '; then
      bien "el botón de Gemini consiguió abrir un asistente en este emulador: $(echo "$lg" | grep '^se abrió: ' | head -n 1)"
      nota "pantalla delante: $(cima)"
      volver
    elif echo "$lg" | grep -q '^ningún asistente respondió'; then
      bien "ningún asistente se abrió en este emulador (no trae Gemini): el botón lo anota"
      v=$(ui)
      echo "$v" > "$OUT/ui-15b-gemini-aviso.txt"
      nota "lo que se ve en pantalla: $(textos_de "$v" 700)"
      # Lo importante: el botón nunca se queda mudo; si nada se abre, la pantalla dice qué hacer y qué se probó.
      if tiene "$v" 'Gemini · asistente de voz' && tiene "$v" 'micrófono de tu mando'; then
        bien "como nada se abrió, sale un aviso en pantalla que manda al botón del micrófono del mando"
      else
        fallo "nada se abrió y no salió el aviso en pantalla: $(textos_de "$v" 300)"
      fi
      if tiene "$v" 'Lo que probé'; then bien "el aviso cuenta qué se probó"; else fallo "el aviso no cuenta qué se probó"; fi
      if echo "$v" | grep '^TEXTOS' | grep -qE 'no existe en esta TV|no se vio nada|la TV no lo permite|falló|se abrió y se cerró'; then
        bien "el aviso dice qué pasó con cada intento"
      else
        fallo "el aviso no dice qué pasó con cada intento: $(textos_de "$v" 400)"
      fi
      if tiene "$v" 'Probar otra vez' && tiene "$v" 'Cerrar'; then bien "el aviso ofrece «Probar otra vez» y «Cerrar»"; else fallo "faltan botones en el aviso: $(textos_de "$v" 300)"; fi
      ff=$(foco_de "$v")
      if tiene "$ff" 'Probar otra vez'; then bien "el foco empieza en «Probar otra vez»"; else fallo "el foco no empieza en «Probar otra vez»: ${ff:-ninguno}"; fi

      # «Probar otra vez» vuelve a lanzar todos los intentos y, si nada se ve, vuelve a salir el aviso.
      marca2=$(marca_registro)
      tecla KEYCODE_DPAD_CENTER 1
      if esperar_gemini "$marca2" 1 25; then
        v=$(ui)
        if tiene "$v" 'Gemini · asistente de voz'; then bien "«Probar otra vez» vuelve a probar y el aviso sale otra vez"; else info "tras «Probar otra vez» no hay aviso: $(textos_de "$v" 300)"; fi
        # «Cerrar» quita el aviso y deja el launcher como estaba.
        if ir_a_boton 'Cerrar'; then
          tecla KEYCODE_DPAD_CENTER 2
          v=$(ui)
          if tiene "$v" 'Lo que probé'; then fallo "«Cerrar» no quitó el aviso"; else bien "«Cerrar» quita el aviso"; fi
        else
          fallo "no se llega al botón «Cerrar» del aviso"
        fi
      else
        fallo "«Probar otra vez» no terminó de probar en 50 s"
      fi
    fi
    if [ "${ni:-0}" -ge 1 ] && ! echo "$lg" | grep -q '^se abrió: '; then
      # Atrás cierra el aviso (se vuelve a abrir y se cierra con Atrás).
      v=$(ui)
      if ! tiene "$v" 'Lo que probé'; then
        if ir_a_boton 'Gemini'; then
          marca3=$(marca_registro)
          tecla KEYCODE_DPAD_CENTER 1
          if esperar_gemini "$marca3" 1 25; then
            v=$(ui)
            if tiene "$v" 'Lo que probé'; then
              tecla KEYCODE_BACK 2
              v=$(ui)
              if tiene "$v" 'Lo que probé'; then fallo "Atrás no cierra el aviso de Gemini"; else bien "Atrás cierra el aviso de Gemini"; fi
            else
              info "en el tercer intento no salió el aviso: $(textos_de "$v" 300)"
            fi
          fi
        fi
      fi
    fi
  else
    captura 15b-gemini-sin-fin
    fallo "el botón de Gemini no terminó en 50 s (ni se abrió nada ni salió el aviso): $(tail -n +"$((marca + 1))" "$OUT/registro.txt" | grep 'LuzGemini' | sed 's/^.*LuzGemini[^:]*: //' | tr '\n' ';' | cut -c1-400)"
  fi
  volver
  if en_launcher; then bien "el launcher sigue vivo tras pulsar Gemini"; else fallo "el launcher no está tras pulsar Gemini: $(cima)"; fi
else
  fallo "no se llega con el mando a la franja de Gemini: $f"
fi

nota "== Gemini sin ningún asistente (el aviso en pantalla) =="
# En el emulador sí hay un asistente y se abre, así que el aviso que sale cuando NINGUNO responde no se llega a ver en la sección anterior.
# Es lo que verá quien tenga una TV que no deja llamar al asistente desde una app. Aquí se provoca a propósito: se desactiva la app de
# Google de la TV (la que contesta al asistente) y, si otra app de asistente contestara a alguna de las órdenes que prueba el botón,
# esa también. Al terminar se vuelve a activar todo.
apagadas=""
apagar_asistentes() {
  local accion salida lista comp pkg
  if adb shell pm disable-user --user 0 com.google.android.katniss > /dev/null 2>&1; then apagadas="com.google.android.katniss"; fi
  sleep 2
  for accion in android.intent.action.ASSIST android.intent.action.VOICE_ASSIST android.intent.action.SEARCH_LONG_PRESS android.speech.action.WEB_SEARCH android.intent.action.VOICE_COMMAND; do
    salida=$(adb shell cmd package query-activities --brief -a "$accion" 2>&1 | tr -d '\r')
    lista=$(echo "$salida" | grep -oE '[A-Za-z0-9_.]+/[A-Za-z0-9_.$]+' | sort -u | tr '\n' ' ')
    nota "   $accion → ${lista:-nadie}"
    for comp in $lista; do
      pkg="${comp%%/*}"
      case "$pkg" in
        *katniss* | *quicksearchbox* | *apps.bard* | *googleassistant* | *voicesearch* | *tvsearch*)
          if adb shell pm disable-user --user 0 "$pkg" > /dev/null 2>&1; then
            apagadas="$apagadas $pkg"
            nota "   también se desactiva $pkg, que contestaba a $accion"
          fi
          ;;
        *) nota "   $pkg contesta a $accion y no se toca" ;;
      esac
    done
  done
}
# El aviso de «ningún asistente respondió»: qué dice, qué botones tiene, cómo responde el mando y cómo se cierra.
comprobar_aviso_gemini() {
  local v ff n m2 m3
  v=$(ui)
  echo "$v" > "$OUT/ui-15c-gemini-aviso.txt"
  captura 15c-gemini-aviso
  nota "lo que se ve en pantalla: $(textos_de "$v" 900)"
  if tiene "$v" 'Gemini · asistente de voz' && tiene "$v" 'micrófono de tu mando'; then
    bien "como nada se abrió, sale un aviso en pantalla que manda al botón del micrófono del mando"
  else
    fallo "nada se abrió y no salió el aviso en pantalla: $(textos_de "$v" 300)"
  fi
  if tiene "$v" 'Lo que probé'; then bien "el aviso cuenta qué se probó"; else fallo "el aviso no cuenta qué se probó"; fi
  n=$(echo "$v" | grep '^TEXTOS' | tr '|' '\n' | grep -c '^ *· ')
  if [ "${n:-0}" -ge 4 ]; then bien "el aviso lista un intento por línea ($n líneas)"; else fallo "el aviso lista pocos intentos ($n líneas): $(textos_de "$v" 600)"; fi
  if echo "$v" | grep '^TEXTOS' | grep -qE 'no existe en esta TV|no se vio nada|la TV no lo permite|falló|se abrió y se cerró'; then
    bien "el aviso dice qué pasó con cada intento"
  else
    fallo "el aviso no dice qué pasó con cada intento: $(textos_de "$v" 400)"
  fi
  if tiene "$v" 'Probar otra vez' && tiene "$v" 'Cerrar'; then bien "el aviso ofrece «Probar otra vez» y «Cerrar»"; else fallo "faltan botones en el aviso: $(textos_de "$v" 300)"; fi
  ff=$(foco_de "$v")
  if tiene "$ff" 'Probar otra vez'; then bien "el foco empieza en «Probar otra vez»"; else fallo "el foco no empieza en «Probar otra vez»: ${ff:-ninguno}"; fi

  # «Probar otra vez» lo vuelve a probar todo y, como sigue sin haber asistente, vuelve a salir el aviso.
  m2=$(marca_registro)
  tecla KEYCODE_DPAD_CENTER 1
  if esperar_gemini "$m2" 1 45; then
    v=$(ui)
    if tiene "$v" 'Gemini · asistente de voz'; then bien "«Probar otra vez» vuelve a probar y el aviso sale otra vez"; else fallo "tras «Probar otra vez» no volvió a salir el aviso: $(textos_de "$v" 300)"; fi
    # «Cerrar» quita el aviso y el mando sigue respondiendo (el foco vuelve a algo del launcher).
    if ir_a_boton 'Cerrar'; then
      tecla KEYCODE_DPAD_CENTER 3
      v=$(ui)
      if tiene "$v" 'Lo que probé'; then fallo "«Cerrar» no quitó el aviso"; else bien "«Cerrar» quita el aviso"; fi
      ff=$(foco_de "$v")
      if [ -n "$ff" ]; then bien "al cerrar el aviso el foco vuelve a algo del launcher: $(echo "$ff" | cut -c1-90)"; else fallo "al cerrar el aviso no queda nada con el foco: el mando no respondería"; fi
    else
      fallo "no se llega al botón «Cerrar» del aviso"
    fi
  else
    fallo "«Probar otra vez» no terminó de probar en 90 s: $(tail -n +"$((m2 + 1))" "$OUT/registro.txt" | grep 'LuzGemini' | sed 's/^.*LuzGemini[^:]*: //' | tr '\n' ';' | cut -c1-300)"
  fi

  # Atrás también cierra el aviso, y no saca de la pantalla de inicio.
  if ir_a_boton 'Gemini'; then
    m3=$(marca_registro)
    tecla KEYCODE_DPAD_CENTER 1
    if esperar_gemini "$m3" 1 45; then
      v=$(ui)
      if tiene "$v" 'Lo que probé'; then
        tecla KEYCODE_BACK 3
        v=$(ui)
        if tiene "$v" 'Lo que probé'; then fallo "Atrás no cierra el aviso de Gemini"; else bien "Atrás cierra el aviso de Gemini"; fi
        if en_launcher; then bien "tras cerrar el aviso con Atrás se sigue en el launcher"; else fallo "Atrás sacó del launcher: $(cima)"; fi
      else
        fallo "la tercera vez no salió el aviso de Gemini: $(textos_de "$v" 300)"
      fi
    else
      fallo "la tercera vez el botón de Gemini no terminó en 90 s"
    fi
  else
    fallo "no se vuelve a llegar con el mando a la franja de Gemini"
  fi
}
apagar_asistentes
if adb shell pm list packages -d 2> /dev/null | tr -d '\r' | grep -q 'com.google.android.katniss'; then
  bien "la app de Google de la TV queda desactivada: ningún asistente podrá abrirse"
else
  info "no se pudo desactivar la app de Google de la TV: no se puede provocar el fallo de Gemini en este emulador"
fi
reiniciar
f=$(foco_de "$(ui)")
for _ in 1 2 3 4 5; do
  tiene "$f" 'Gemini' && break
  tecla KEYCODE_DPAD_UP 1
  f=$(foco_de "$(ui)")
done
if tiene "$f" 'Gemini'; then
  marca=$(marca_registro)
  tecla KEYCODE_DPAD_CENTER 1
  if esperar_gemini "$marca" 1 45; then
    lg=$(tail -n +"$((marca + 1))" "$OUT/registro.txt" | grep 'LuzGemini' | sed 's/^.*LuzGemini[^:]*: //')
    nota "registro de Gemini sin asistente: $(echo "$lg" | tr '\n' ';' | cut -c1-900)"
    ni=$(echo "$lg" | grep -c '^intento: ')
    if echo "$lg" | grep -q '^ningún asistente respondió'; then
      bien "sin asistente el botón de Gemini probó $ni forma(s) y acabó diciendo que ningún asistente respondió"
      comprobar_aviso_gemini
    elif echo "$lg" | grep -q '^se abrió: '; then
      captura 15c-gemini-algo-se-abrio
      info "con los asistentes desactivados algo se abrió igualmente ($(echo "$lg" | grep '^se abrió: ' | head -n 1)); no se pudo ver el aviso: $(cima)"
    else
      fallo "el registro de Gemini no termina ni con «se abrió» ni con «ningún asistente respondió»: $(echo "$lg" | tr '\n' ';' | cut -c1-300)"
    fi
  else
    captura 15c-gemini-sin-asistente-sin-fin
    fallo "sin asistente, el botón de Gemini no terminó en 90 s (ni se abrió nada ni salió el aviso): $(tail -n +"$((marca + 1))" "$OUT/registro.txt" | grep 'LuzGemini' | sed 's/^.*LuzGemini[^:]*: //' | tr '\n' ';' | cut -c1-400)"
  fi
  volver
  if en_launcher; then bien "el launcher sigue vivo tras pulsar Gemini sin asistente"; else fallo "el launcher no está tras pulsar Gemini sin asistente: $(cima)"; fi
else
  fallo "no se llega con el mando a la franja de Gemini (sin asistente): $f"
fi
# Se vuelve a activar todo lo que se desactivó.
for p in $apagadas; do adb shell pm enable "$p" > /dev/null 2>&1; done
sleep 2
if adb shell pm list packages -d 2> /dev/null | tr -d '\r' | grep -q 'com.google.android.katniss'; then
  fallo "la app de Google de la TV no se pudo volver a activar"
else
  bien "la app de Google de la TV vuelve a estar activa"
fi

nota "== Entradas HDMI =="
# Lo que dice el sistema de TV del emulador sobre sus entradas (solo para el informe).
tvin=$(adb shell dumpsys tv_input 2>&1 | tr -d '\r')
info "sistema de TV del emulador: $(echo "$tvin" | grep -ciE 'hdmi') líneas con «hdmi»; $(echo "$tvin" | grep -iE 'inputId|hardware|hdmi' | head -n 6 | sed 's/^ *//' | tr '\n' '|' | cut -c1-380)"

# a) Con lo que informe el emulador (seguramente ningún puerto): sale el apartado, con puertos o con el aviso.
reiniciar
sleep 1
v=$(ui)
echo "$v" > "$OUT/ui-hdmi-real.txt"
linea=$(grep 'LuzHdmi' "$OUT/registro.txt" | grep 'hdmi=' | tail -n 1 | sed 's/^.*LuzHdmi[^:]*: //' | cut -c1-320)
nota "lo que lee el launcher: ${linea:-no consta ninguna línea LuzHdmi}"
tipos=$(grep 'LuzHdmi' "$OUT/registro.txt" | grep 'tipos=' | tail -n 1 | sed 's/^.*LuzHdmi[^:]*: //' | cut -c1-200)
[ -n "$tipos" ] && nota "tipos de entrada que da el emulador (1007 = HDMI, 1 = sintonizador, p = directa): $tipos"
captura hdmi-real
if tiene "$v" 'ENTRADAS HDMI'; then bien "la pantalla principal tiene el apartado «Entradas HDMI»"; else fallo "falta el apartado «Entradas HDMI»: $(textos_de "$v" 240)"; fi
if tiene "$v" 'Esta TV no dice qué entradas HDMI tiene'; then
  bien "sin puertos HDMI en esta TV, el apartado lo dice en vez de quedar vacío"
elif echo "$v" | grep -q "^CLICABLE.*HDMI"; then
  bien "el apartado enseña los puertos HDMI que informa la TV"
else
  fallo "el apartado no enseña ni puertos ni el aviso: $(textos_de "$v" 240)"
fi
f=$(foco_de "$v")
if [ -n "$f" ]; then bien "el foco inicial sigue estando en un sitio (${f:0:80})"; else fallo "con el apartado nuevo no hay foco al abrir el launcher"; fi

# b) Con puertos inventados (solo se aceptan en un emulador): cuatro tarjetas, cada una con su estado.
ARRANQUE_EXTRA="--es hdmi_prueba '$HDMI_PRUEBA'"
reiniciar
sleep 1
v=$(ui)
echo "$v" > "$OUT/ui-hdmi-fila.txt"
captura hdmi-fila
faltan=""
for t in 'HDMI 1' 'Consola' 'HDMI 2' 'En espera' 'HDMI 3' 'Sin señal' 'HDMI 4'; do
  tiene "$v" "$t" || faltan="$faltan «$t»"
done
if [ -z "$faltan" ]; then bien "se ven las 4 tarjetas de puerto, con su estado y el aparato enchufado"; else fallo "en la fila HDMI faltan:$faltan -> $(textos_de "$v" 300)"; fi
if tiene "$v" 'Esta TV no dice qué entradas HDMI tiene'; then fallo "con puertos de prueba sigue saliendo el aviso de «sin entradas»"; fi
nota "tarjetas HDMI pulsables: $(echo "$v" | grep '^CLICABLE' | grep -c 'HDMI')"

# c) Con el mando: ARRIBA desde las apps llega a las entradas, de lado se pasa de una a otra y el foco no se pierde.
f=$(foco_de "$(ui)")
nota "foco al empezar: ${f:-sin foco}"
subir=0
for _ in 1 2 3; do
  tecla KEYCODE_DPAD_UP 1
  f=$(foco_de "$(ui)")
  subir=$((subir + 1))
  tiene "$f" 'HDMI' && break
done
if tiene "$f" 'HDMI'; then bien "ARRIBA lleva el foco a las entradas HDMI ($subir pulsaciones): ${f:0:70}"; else fallo "ARRIBA no llega a las entradas HDMI: ${f:-sin foco}"; fi
# Al primer puerto, para contar bien de lado.
for _ in 1 2 3 4; do tecla KEYCODE_DPAD_LEFT 1; done
f=$(foco_de "$(ui)")
if tiene "$f" 'HDMI 1'; then bien "IZQUIERDA llega al primer puerto («HDMI 1»)"; else fallo "no se llega al primer puerto: ${f:-sin foco}"; fi
tecla KEYCODE_DPAD_RIGHT 1
f=$(foco_de "$(ui)")
if tiene "$f" 'HDMI 2'; then bien "DERECHA pasa de «HDMI 1» a «HDMI 2»"; else fallo "DERECHA no pasó a «HDMI 2»: ${f:-sin foco}"; fi
for _ in 1 2 3 4 5; do tecla KEYCODE_DPAD_RIGHT 1; done
f=$(foco_de "$(ui)")
if tiene "$f" 'HDMI 4'; then bien "en el último puerto («HDMI 4») el foco se queda, no se pierde"; else fallo "al pasar el último puerto el foco no está en «HDMI 4»: ${f:-sin foco}"; fi
captura hdmi-ultimo
tecla KEYCODE_DPAD_UP 1
f=$(foco_de "$(ui)")
if tiene "$f" 'EN VIVO'; then bien "ARRIBA desde las entradas HDMI vuelve a los canales"; else fallo "ARRIBA desde HDMI no llegó a los canales: ${f:-sin foco}"; fi
tecla KEYCODE_DPAD_DOWN 1
f=$(foco_de "$(ui)")
if tiene "$f" 'HDMI'; then bien "ABAJO desde los canales vuelve a las entradas HDMI"; else fallo "ABAJO desde los canales no llegó a HDMI: ${f:-sin foco}"; fi
tecla KEYCODE_DPAD_DOWN 1
f=$(foco_de "$(ui)")
if [ -n "$f" ] && ! tiene "$f" 'HDMI' && ! tiene "$f" 'EN VIVO' && ! es_cabecera "$f"; then bien "ABAJO desde las entradas HDMI llega a las apps: ${f:0:70}"; else fallo "ABAJO desde HDMI no llegó a las apps: ${f:-sin foco}"; fi

# d) OK sobre un puerto: la TV de verdad cambiaría de entrada; el emulador no tiene quien la abra, y el launcher
#    tiene que avisar y seguir vivo (o, si algo la abre, poder volver).
tecla KEYCODE_DPAD_UP 1
f=$(foco_de "$(ui)")
if tiene "$f" 'HDMI'; then
  marca=$(marca_registro)
  tecla KEYCODE_DPAD_CENTER 3
  c=$(cima)
  nota "tras pulsar un puerto HDMI: ${c:-?}"
  tail -n +"$((marca + 1))" "$OUT/registro.txt" | grep 'LuzHdmi' | head -n 2 | cut -c1-200 | while IFS= read -r l; do nota "   $l"; done
  if tail -n +"$((marca + 1))" "$OUT/registro.txt" | grep -q 'LuzHdmi.*\(abierta\|ninguna app\|no se pudo abrir\)'; then
    bien "OK sobre un puerto lo intenta abrir y deja constancia en el registro"
  else
    fallo "OK sobre un puerto no dejó ninguna línea en el registro (¿no se pulsó?)"
  fi
  if en_launcher; then
    bien "el launcher sigue delante tras pulsar un puerto (la TV de prueba no sabe abrirlo y se avisa)"
  else
    info "pulsar el puerto abrió otra app: ${c:-?}"
    volver
    if en_launcher; then bien "se vuelve al launcher tras salir de la entrada HDMI"; else fallo "no se volvió al launcher tras la entrada HDMI: $(cima)"; fi
  fi
else
  fallo "no se llegó con el mando a una entrada HDMI para pulsarla: ${f:-sin foco}"
fi
captura hdmi-tras-ok
volver
ARRANQUE_EXTRA=''
reiniciar
v=$(ui)
if tiene "$v" 'Esta TV no dice qué entradas HDMI tiene' || echo "$v" | grep -q "^CLICABLE.*HDMI"; then bien "al reiniciar sin puertos de prueba se vuelve a leer lo que dice la TV"; else fallo "tras reiniciar sin puertos de prueba falta el apartado HDMI: $(textos_de "$v" 200)"; fi

nota "== Mis apps, favoritas y menú de cada app =="
reiniciar
if ir_a 2; then
  tecla KEYCODE_DPAD_CENTER 3
  captura 11-mis-apps
  v=$(ui)
  echo "$v" > "$OUT/ui-11-mis-apps.txt"
  nota "panel Mis apps: $(textos_de "$v" 330)"
  tiene "$v" 'DESCARGAR APPS NUEVAS' && bien "«Mis apps» tiene la parte de descargar apps" || fallo "«Mis apps» no tiene la parte de descargar apps"
  tiene "$v" 'Abrir la tienda de apps' && tiene "$v" 'Instalar con Downloader' && bien "«Mis apps» ofrece la tienda y Downloader" || fallo "«Mis apps» no ofrece la tienda y Downloader"
  tiene "$v" 'TUS APPS' && bien "«Mis apps» lista tus apps" || fallo "«Mis apps» no lista tus apps"
  tiene "$(foco_de "$v")" 'Abrir la tienda' && bien "el foco empieza en el primer botón del panel" || fallo "foco inicial de «Mis apps»: $(foco_de "$v")"
  tecla KEYCODE_DPAD_CENTER 3
  info "tras «Abrir la tienda de apps»: $(cima)"
  if ! en_launcher; then
    tecla KEYCODE_BACK 2
    reiniciar
    ir_a 2 && tecla KEYCODE_DPAD_CENTER 3
  fi
  minimo=$((500 * DENS / 160))
  anchura=0
  for _ in 1 2 3 4 5 6; do
    tecla KEYCODE_DPAD_DOWN 1
    v=$(ui)
    anchura=$(ancho_foco "$v")
    anchura=${anchura:-0}
    [ "$anchura" -ge "$minimo" ] && break
  done
  nota "primera app de la lista: $(foco_texto "$v") (ancho ${anchura}px, mínimo ${minimo}px)"
  [ "$anchura" -ge "$minimo" ] || fallo "no se llega con el mando a la lista de apps de «Mis apps»"
  tecla KEYCODE_DPAD_CENTER 3
  captura 12-opciones-app
  v=$(ui)
  echo "$v" > "$OUT/ui-12-opciones.txt"
  nota "menú de la app: $(textos_de "$v" 260)"
  if tiene "$v" 'Añadir a favoritas' && tiene "$v" 'Ocultar del inicio' && tiene "$v" 'Información de la app'; then
    bien "el menú de la app ofrece favorita, ocultar e información"
    tecla KEYCODE_DPAD_CENTER 3
    v=$(ui)
    if tiene "$v" '★ Favorita'; then bien "«Añadir a favoritas» marca la app en la lista"; else fallo "la app no quedó marcada como favorita: $(textos_de "$v" 200)"; fi
    tecla KEYCODE_BACK 3
    captura 13-favoritas
    v=$(ui)
    echo "$v" > "$OUT/ui-13-favoritas.txt"
    if tiene "$v" 'FAVORITAS' && tiene "$v" 'OTRAS APLICACIONES'; then bien "aparece la fila «Favoritas» en el inicio"; else fallo "no aparece la fila «Favoritas»: $(textos_de "$v" 240)"; fi
    info "foco tras cerrar «Mis apps»: $(foco_de "$v")"
    # Las favoritas se guardan: al reiniciar, la primera tarjeta es la favorita. Menú con la tecla Menú del mando.
    reiniciar
    v=$(ui)
    if tiene "$v" 'FAVORITAS'; then bien "las favoritas se conservan al reiniciar"; else fallo "las favoritas no se conservaron al reiniciar"; fi
    tecla KEYCODE_MENU 3
    captura 14-menu-tecla
    v=$(ui)
    if tiene "$v" 'Quitar de favoritas' && tiene "$v" 'Mover'; then bien "la tecla Menú abre el menú de la app (con «Quitar de favoritas» y «Mover»)"; else fallo "la tecla Menú no abrió el menú: $(textos_de "$v" 240)"; fi
    tecla KEYCODE_DPAD_CENTER 3
    v=$(ui)
    if ! tiene "$v" 'FAVORITAS' && ! tiene "$v" 'OTRAS APLICACIONES' && tiene "$v" 'APLICACIONES'; then bien "«Quitar de favoritas» deja el inicio como estaba"; else fallo "las favoritas no se quitaron: $(textos_de "$v" 240)"; fi
  else
    fallo "el menú de la app no ofrece las opciones esperadas"
  fi
else
  fallo "no se llega con el mando al botón «Mis apps»"
fi
volver

nota "== Pulsación larga de OK sobre una app =="
reiniciar
adb shell input keyevent --longpress KEYCODE_DPAD_CENTER
sleep 3
captura 15-pulsacion-larga
v=$(ui)
if tiene "$v" 'Información de la app'; then bien "mantener OK abre el menú de la app"; else fallo "mantener OK no abrió el menú: $(textos_de "$v" 200)"; fi
tecla KEYCODE_BACK 2
if en_launcher; then bien "al soltar OK no se abrió la app y Atrás cierra el menú"; else fallo "tras la pulsación larga no se está en el launcher: $(cima)"; fi
volver

# ---------------------------------------------------------------- El ayudante «Mantener inicio»
# Android 13 y posteriores bloquean el interruptor de Accesibilidad de las apps instaladas a mano (con Downloader, un USB...):
# son los «ajustes restringidos», y en Android TV no hay ningún botón para quitarlos. Por eso el servicio ya no va dentro de
# LUZLINIS sino en una app diminuta aparte (el «ayudante», módulo «inicio»), que LUZLINIS lleva dentro (assets/LUZLINIS-Inicio.apk)
# y instala con el instalador de Android sin decirle que viene de un archivo suelto. Aquí se prueba todo ese camino.
AYU=com.luzlinis.tv.inicio
AYUSERV="$AYU/$AYU.InicioFijoService"
AYUDANTE_APK="$OUT/ayudante-extraido.apk"
modo_bloqueo_de() { adb shell appops get "$1" ACCESS_RESTRICTED_SETTINGS 2>&1 | tr -d '\r' | head -n 1; }
servicios_activos() { adb shell settings get secure enabled_accessibility_services 2>&1 | tr -d '\r'; }
ayudante_instalado() { adb shell pm list packages "$AYU" 2>&1 | tr -d '\r' | grep -qx "package:$AYU"; }
apagar_servicio() {
  adb shell settings delete secure enabled_accessibility_services > /dev/null 2>&1
  adb shell settings put secure accessibility_enabled 0 > /dev/null 2>&1
}
# Deja la TV sin ayudante (y sin servicio encendido), como la que acaba de instalar LUZLINIS.
quitar_ayudante() {
  apagar_servicio
  adb shell pm uninstall "$AYU" > /dev/null 2>&1
}
# Vuelve con Atrás (hasta 4 veces) a LUZLINIS sin cerrarle nada más: si el launcher ya está delante, no pulsa nada.
atras_hasta_launcher() {
  local i
  for i in 1 2 3 4; do
    en_launcher && return 0
    tecla KEYCODE_BACK 2
  done
  en_launcher
}
# ¿Hay en este emulador una pantalla que responda a esa petición? (si no, no se puede pedir que el botón la abra)
hay_pantalla() { adb shell cmd package resolve-activity --brief "$@" 2>&1 | tr -d '\r' | tail -n 1 | grep -q '/'; }

# Del último volcado ($OUT/ui.xml): el botón para confirmar del instalador de Android (Instalar, Actualizar…).
# Escribe «x y enfocado paquete etiqueta» del mejor candidato, o nada si no hay.
boton_instalador() {
  python3 -I - "$OUT/ui.xml" "$PKG" <<'PY'
import re, sys, xml.etree.ElementTree as ET
sys.stdout.reconfigure(encoding='utf-8')
try:
    raiz = ET.parse(sys.argv[1]).getroot()
except Exception:
    sys.exit(0)
padres = {hijo: padre for padre in raiz.iter() for hijo in padre}
propio = sys.argv[2]
orden = ['install anyway', 'install without scanning', 'instalar de todos modos', 'instalar sin analizar',
         'install', 'update', 'instalar', 'actualizar', 'next', 'siguiente']

def enfocado(n):
    while n is not None:
        if n.get('focused') == 'true':
            return True
        n = padres.get(n)
    return False

mejor = None
for n in raiz.iter('node'):
    if n.get('package') == propio:
        continue
    t = (n.get('text') or n.get('content-desc') or '').strip()
    k = t.lower()
    if k not in orden:
        continue
    m = re.findall(r'\d+', n.get('bounds') or '')
    if len(m) != 4:
        continue
    x0, y0, x1, y1 = map(int, m)
    cand = (orden.index(k), (x0 + x1) // 2, (y0 + y1) // 2, 'si' if enfocado(n) else 'no', n.get('package') or '?', t)
    if mejor is None or cand[0] < mejor[0]:
        mejor = cand
if mejor:
    print(*mejor[1:])
PY
}

# Mientras no se cumpla la comprobación $1 (el nombre de una función), pulsa durante $2 segundos como máximo el botón de
# confirmar del instalador de Android (Instalar, Actualizar…), como lo haría una persona. $3 es el nombre de la captura.
# Deja en $PULSOS cuántas veces pulsó. Devuelve 0 si se cumplió la comprobación.
pulsar_instalador() {
  local listo="$1" max="$2" captura_nombre="${3:-instalador}" inicio ultimo=0 ultimo_boton="" alterna=0
  local b bx by bfoco bpaq betiq ahora metodo
  PULSOS=0
  inicio=$(date +%s)
  while [ $(($(date +%s) - inicio)) -lt "$max" ]; do
    "$listo" && return 0
    ui > /dev/null
    b=$(boton_instalador)
    if [ -n "$b" ]; then
      read -r bx by bfoco bpaq betiq <<< "$b"
      ahora=$(date +%s)
      if [ $((ahora - ultimo)) -ge 8 ]; then
        if [ "$betiq" = "$ultimo_boton" ]; then alterna=$((1 - alterna)); else alterna=0; fi
        [ "$PULSOS" -eq 0 ] && captura "$captura_nombre"
        if [ "$bfoco" = si ] && [ "$alterna" = 0 ]; then
          adb shell input keyevent KEYCODE_DPAD_CENTER
          metodo="OK del mando (tenía el foco)"
        else
          adb shell input tap "$bx" "$by"
          metodo="un toque en pantalla"
        fi
        PULSOS=$((PULSOS + 1))
        ultimo=$ahora
        ultimo_boton="$betiq"
        nota "   instalador de Android ($bpaq): pulsado «$betiq» con $metodo"
      fi
    fi
    sleep 3
  done
  "$listo"
}

nota "== El ayudante «Mantener inicio» viene dentro del APK =="
SDK=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}
BT=$(ls -d "$SDK"/build-tools/* 2> /dev/null | sort -V | tail -n 1)
r=$(python3 -I - "$APK" "$AYUDANTE_APK" <<'PY'
import sys, zipfile
try:
    datos = zipfile.ZipFile(sys.argv[1]).read('assets/LUZLINIS-Inicio.apk')
except Exception as e:
    print('NO-ESTA', type(e).__name__)
    sys.exit(0)
open(sys.argv[2], 'wb').write(datos)
print('OK', len(datos))
PY
)
case "$r" in
  OK*) bien "el APK de LUZLINIS lleva dentro el ayudante («assets/LUZLINIS-Inicio.apk», ${r#OK } bytes)" ;;
  *) fallo "el APK de LUZLINIS no lleva dentro el ayudante («assets/LUZLINIS-Inicio.apk»): $r" ;;
esac
if [ -s "$AYUDANTE_APK" ] && [ -n "$BT" ]; then
  datos=$("$BT/aapt2" dump badging "$AYUDANTE_APK" 2>&1 | grep -E '^package:' | head -n 1)
  nota "el ayudante por dentro: $datos"
  if echo "$datos" | grep -q "name='$AYU'"; then bien "el ayudante es el paquete $AYU"; else fallo "el ayudante no es el paquete $AYU: $datos"; fi
  if echo "$datos" | grep -q "versionCode='1'"; then
    bien "el ayudante es la versión 1, la que espera LUZLINIS"
  else
    fallo "el número de versión del ayudante no es el que espera LUZLINIS (Ayudante.VERSION): $datos"
  fi
  fa=$("$BT/apksigner" verify --print-certs "$APK" 2>&1 | grep -m1 'certificate SHA-256 digest')
  fb=$("$BT/apksigner" verify --print-certs "$AYUDANTE_APK" 2>&1 | grep -m1 'certificate SHA-256 digest')
  nota "firma de LUZLINIS: ${fa:-?} · firma del ayudante: ${fb:-?}"
  if [ -n "$fa" ] && [ "$fa" = "$fb" ]; then
    bien "LUZLINIS y el ayudante llevan la misma firma (solo LUZLINIS puede pedirle la pausa)"
  else
    fallo "LUZLINIS y el ayudante no llevan la misma firma"
  fi
  if "$BT/aapt2" dump xmltree --file AndroidManifest.xml "$AYUDANTE_APK" 2>&1 | grep -q 'BIND_ACCESSIBILITY_SERVICE'; then
    bien "el ayudante declara el servicio de Accesibilidad"
  else
    fallo "el ayudante no declara el servicio de Accesibilidad"
  fi
else
  info "no se pudo mirar el ayudante por dentro (herramientas de compilación: ${BT:-no hay})"
fi

nota "== Apartado «Activar» =="
quitar_ayudante
nota "permiso «instalar apps desconocidas» de LUZLINIS al empezar: $(adb shell appops get "$PKG" REQUEST_INSTALL_PACKAGES 2>&1 | tr -d '\r' | head -n 1)"
reiniciar
if ir_a 4; then
  tecla KEYCODE_DPAD_CENTER 3
  captura 16-activar
  v=$(ui)
  echo "$v" > "$OUT/ui-16-activar.txt"
  nota "panel Activar: $(textos_de "$v" 560)"
  if tiene "$v" 'Dejar LUZLINIS como inicio'; then bien "se abre el apartado «Activar»"; else fallo "no se abre el apartado «Activar»"; fi
  if tiene "$v" 'Elegir LUZLINIS como inicio'; then bien "ofrece «Elegir LUZLINIS como inicio»"; else fallo "falta «Elegir LUZLINIS como inicio»"; fi
  if tiene "$v" 'No · Ayudante «Mantener inicio» instalado' && tiene "$v" 'No · Ayudante encendido en Accesibilidad'; then
    bien "sin instalar nada, dice que el ayudante ni está instalado ni encendido"
  else
    fallo "el apartado no dice que falta instalar el ayudante: $(textos_de "$v" 300)"
  fi
  if tiene "$v" 'Dar permiso para instalar'; then
    bien "sin el permiso de Android «Instalar apps desconocidas», el primer paso es «1 · Dar permiso para instalar»"
  elif tiene "$v" 'Instalar el ayudante'; then
    bien "el primer paso es «1 · Instalar el ayudante»"
  else
    fallo "no se ve el primer paso (dar permiso o instalar el ayudante): $(textos_de "$v" 300)"
  fi
  if tiene "$v" 'Abrir el inicio original'; then bien "ofrece abrir el inicio original"; else fallo "falta «Abrir el inicio original»"; fi
  if tiene "$v" 'Se apaga solo'; then bien "ofrece la ayuda «Se apaga solo: ver pasos»"; else fallo "falta la ayuda «Se apaga solo: ver pasos»"; fi
  if tiene "$v" 'Sigue apagado'; then fallo "el apartado avisa de un bloqueo sin haber probado nada"; else bien "sin haber probado nada, el apartado no avisa de ningún bloqueo"; fi
  f=$(foco_de "$v")
  if tiene "$f" '1 ·'; then bien "el foco empieza en el primer paso"; else fallo "el foco no empieza en el primer paso: ${f:-ninguno}"; fi
  if ir_a_boton 'Elegir LUZLINIS como inicio'; then
    tecla KEYCODE_DPAD_CENTER 4
    nota "tras «Elegir LUZLINIS como inicio»: $(cima)"
    captura 17-elegir-inicio
    info "en la TV real Android enseña su propio aviso para elegir el inicio"
  else
    fallo "no se llega al botón «Elegir LUZLINIS como inicio»"
  fi
  volver
else
  fallo "no se llega con el mando al botón «Activar»"
fi
volver

# Lo que hace Android con una app que se instala desde un archivo, como con Downloader: la compara con la instalación desde la
# propia LUZLINIS. Es el mismo archivo (el ayudante) por los dos caminos. Esta parte solo informa: no tumba la prueba.
nota "== Instalar desde un archivo, como con Downloader: ¿Android marca la app como restringida? =="
if [ -s "$AYUDANTE_APK" ]; then
  adb shell rm -f /sdcard/Download/ayudante-prueba.apk > /dev/null 2>&1
  adb push "$AYUDANTE_APK" /sdcard/Download/ayudante-prueba.apk > /dev/null 2>&1
  adb shell am start -W -a android.intent.action.VIEW -d file:///sdcard/Download/ayudante-prueba.apk -t application/vnd.android.package-archive > "$OUT/instalar-desde-archivo.txt" 2>&1
  nota "abrir el archivo con el instalador de Android: $(tr -d '\r' < "$OUT/instalar-desde-archivo.txt" | grep -E 'Status|Error|Warning|Exception' | head -n 3 | tr '\n' ' ')"
  sleep 3
  nota "ventana del instalador: $(cima)"
  pulsar_instalador ayudante_instalado 70 16b-instalador-desde-archivo
  if ayudante_instalado; then
    modo_a=$(modo_bloqueo_de "$AYU")
    nota "instalado desde un archivo (pulsaciones en el instalador: $PULSOS); ajustes restringidos del ayudante: $modo_a"
    nota "origen de la instalación según Android: $(adb shell dumpsys package "$AYU" 2>&1 | tr -d '\r' | grep -iE 'installerPackageName|installInitiatingPackageName|installOriginatingPackageName|packageSource' | sed 's/^ *//' | tr '\n' ';' | cut -c1-400)"
    if echo "$modo_a" | grep -qi 'deny'; then
      bien "REPRODUCIDO: una app instalada desde un archivo (como con Downloader) queda con los ajustes restringidos bloqueados («$modo_a»), el bloqueo que apaga el interruptor en la TV"
    else
      info "en este emulador, instalar desde un archivo no deja la app bloqueada («$modo_a»): aquí no se reproduce el bloqueo de la TV"
    fi
  else
    info "no se pudo instalar el ayudante desde un archivo con el instalador de Android (pulsaciones en el instalador: $PULSOS): $(cima) · $(textos_de "$(ui)" 260)"
  fi
  quitar_ayudante
  adb shell rm -f /sdcard/Download/ayudante-prueba.apk > /dev/null 2>&1
  for otra in com.google.android.packageinstaller com.android.packageinstaller; do adb shell am force-stop "$otra" > /dev/null 2>&1; done
else
  info "sin el archivo del ayudante no se puede hacer esta comparación"
fi
reiniciar

nota "== Instalar el ayudante desde el apartado «Activar» =="
quitar_ayudante
reiniciar
if ir_a 4; then
  tecla KEYCODE_DPAD_CENTER 3
  v=$(ui)
  if tiene "$v" 'Dar permiso para instalar'; then
    f=$(foco_de "$v")
    if tiene "$f" 'Dar permiso para instalar'; then bien "el foco empieza en «1 · Dar permiso para instalar»"; else fallo "el foco no empieza en «1 · Dar permiso para instalar»: ${f:-ninguno}"; fi
    if hay_pantalla -a android.settings.MANAGE_UNKNOWN_APP_SOURCES -d "package:$PKG"; then
      info "este emulador tiene la pantalla de Ajustes para ese permiso"
    else
      info "este emulador no tiene la pantalla de Ajustes para ese permiso: el botón tiene que avisar de dónde buscarlo"
    fi
    tecla KEYCODE_DPAD_CENTER 4
    nota "tras «1 · Dar permiso para instalar»: $(cima)"
    captura 16c-dar-permiso
    nota "lo que se ve ahora: $(textos_de "$(ui)" 420)"
    # Se da el permiso como lo haría la persona en Ajustes y se vuelve a la app.
    adb shell appops set "$PKG" REQUEST_INSTALL_PACKAGES allow 2>&1 | tr -d '\r' | head -n 2
    nota "permiso «instalar apps desconocidas» tras darlo: $(adb shell appops get "$PKG" REQUEST_INSTALL_PACKAGES 2>&1 | tr -d '\r' | head -n 1)"
    atras_hasta_launcher || info "no se volvió con Atrás al launcher: $(cima)"
    reiniciar
    if ir_a 4; then tecla KEYCODE_DPAD_CENTER 3; fi
    v=$(ui)
    if tiene "$v" 'Instalar el ayudante'; then
      bien "con el permiso dado, el primer paso pasa a «1 · Instalar el ayudante»"
    else
      fallo "con el permiso dado, el primer paso no es «1 · Instalar el ayudante»: $(textos_de "$v" 360)"
    fi
  else
    info "el emulador ya dejaba instalar apps a LUZLINIS: $(adb shell appops get "$PKG" REQUEST_INSTALL_PACKAGES 2>&1 | tr -d '\r' | head -n 1)"
  fi

  marca=$(marca_registro)
  f=$(foco_de "$(ui)")
  if tiene "$f" 'Instalar el ayudante'; then bien "el foco está en «1 · Instalar el ayudante»"; else info "el foco no está en «1 · Instalar el ayudante»: ${f:-ninguno}"; fi
  ir_a_boton 'Instalar el ayudante' > /dev/null
  tecla KEYCODE_DPAD_CENTER 3
  captura 16d-instalando
  nota "primer plano tras «1 · Instalar el ayudante»: $(cima)"
  # Android enseña su ventana para confirmar: se pulsa «Instalar» como lo haría la persona.
  pulsar_instalador ayudante_instalado 150 16d-instalador-de-android
  nota "tras el instalador: primer plano $(cima)"
  tail -n +"$((marca + 1))" "$OUT/registro.txt" | grep 'LuzAyudante' | sed 's/^.*LuzAyudante[^:]*: //' | cut -c1-240 | while IFS= read -r l; do nota "   LuzAyudante: $l"; done
  if ayudante_instalado; then
    bien "el ayudante se instaló desde la propia app (pulsaciones en el instalador de Android: $PULSOS)"
    modo_b=$(modo_bloqueo_de "$AYU")
    nota "ajustes restringidos del ayudante instalado desde la app: $modo_b"
    nota "ajustes restringidos de LUZLINIS (instalada con adb): $(modo_bloqueo_de "$PKG")"
    nota "origen de la instalación según Android: $(adb shell dumpsys package "$AYU" 2>&1 | tr -d '\r' | grep -iE 'installerPackageName|installInitiatingPackageName|installOriginatingPackageName|packageSource' | sed 's/^ *//' | tr '\n' ';' | cut -c1-400)"
    if echo "$modo_b" | grep -qi 'deny'; then
      fallo "el ayudante instalado desde la app quedó con los ajustes restringidos bloqueados («$modo_b»): en la TV no se podría encender"
    else
      bien "el ayudante instalado desde la app NO queda con los ajustes restringidos bloqueados («$modo_b»)"
    fi
    if tail -n +"$((marca + 1))" "$OUT/registro.txt" | grep -q 'LuzAyudante.*ayudante instalado'; then
      bien "LUZLINIS recibió de Android el aviso de que el ayudante quedó instalado"
    else
      fallo "LUZLINIS no recibió el aviso de que el ayudante quedó instalado"
    fi
    # De vuelta en LUZLINIS, el apartado tiene que haberse enterado de que ya está instalado.
    atras_hasta_launcher || info "no se volvió con Atrás al launcher: $(cima)"
    sleep 2
    v=$(ui)
    if tiene "$v" 'Dejar LUZLINIS como inicio'; then
      info "al volver del instalador, el apartado «Activar» seguía abierto"
    else
      info "al volver del instalador el apartado estaba cerrado; se abre otra vez"
      reiniciar
      if ir_a 4; then tecla KEYCODE_DPAD_CENTER 3; fi
      v=$(ui)
    fi
    captura 16e-ayudante-instalado
    nota "panel Activar con el ayudante instalado: $(textos_de "$v" 560)"
    if tiene "$v" 'Sí · Ayudante «Mantener inicio» instalado'; then bien "el apartado ve el ayudante instalado"; else fallo "el apartado no ve el ayudante instalado: $(textos_de "$v" 300)"; fi
    if tiene "$v" '2 · Activar'; then bien "el siguiente paso es «2 · Activar «Mantener inicio»»"; else fallo "el siguiente paso no es «2 · Activar «Mantener inicio»»: $(textos_de "$v" 300)"; fi
    if tiene "$v" 'No · Ayudante encendido en Accesibilidad'; then bien "y dice que todavía falta encenderlo en Accesibilidad"; else info "estado de Accesibilidad: $(textos_de "$v" 300)"; fi
  else
    fallo "el ayudante no llegó a instalarse desde la app (pulsaciones en el instalador de Android: $PULSOS)"
    captura 16d-instalador-final
    nota "pantalla ahora: $(textos_de "$(ui)" 400)"
  fi
else
  fallo "no se llega con el mando al botón «Activar» (para instalar el ayudante)"
fi
volver

nota "== Encender «Mantener inicio» desde Accesibilidad (el servicio sigue apagado) =="
if ayudante_instalado; then
  apagar_servicio
  reiniciar
  if ir_a 4; then
    tecla KEYCODE_DPAD_CENTER 3
    v=$(ui)
    captura 16f-activar-con-ayudante
    nota "panel Activar antes de probar el interruptor: $(textos_de "$v" 360)"
    if tiene "$v" 'Sigue apagado'; then fallo "el apartado avisa de un bloqueo sin haber probado el interruptor"; else bien "antes de probar el interruptor no hay ningún aviso"; fi
    f=$(foco_de "$v")
    if tiene "$f" '2 · Activar'; then bien "con el ayudante instalado, el foco empieza en «2 · Activar «Mantener inicio»»"; else info "foco inicial con el ayudante instalado: ${f:-ninguno}"; fi

    # El botón abre los ajustes de Accesibilidad de la TV (ahí se enciende «Mantener LUZLINIS como inicio»).
    if ir_a_boton '2 · Activar'; then
      tecla KEYCODE_DPAD_CENTER 4
      nota "tras «2 · Activar «Mantener inicio»»: $(cima)"
      captura 16g-accesibilidad
      nota "pantalla de Accesibilidad de este emulador: $(textos_de "$(ui)" 420)"
      if hay_pantalla -a android.settings.ACCESSIBILITY_SETTINGS; then
        if en_launcher; then fallo "«2 · Activar «Mantener inicio»» no abrió los ajustes de Accesibilidad"; else bien "«2 · Activar «Mantener inicio»» abre los ajustes de Accesibilidad"; fi
      else
        info "este emulador no tiene pantalla de Accesibilidad que responda; en la TV real sí"
      fi
      if atras_hasta_launcher; then
        sleep 3
        v=$(ui)
        captura 16h-activar-tras-accesibilidad
        nota "panel Activar tras volver de Accesibilidad con el servicio apagado: $(textos_de "$v" 360)"
        if tiene "$v" 'Sigue apagado'; then
          bien "al volver de Accesibilidad con el servicio apagado, el apartado avisa: sigue apagado, puede ser el bloqueo de Android"
        else
          fallo "al volver de Accesibilidad con el servicio apagado no sale el aviso: $(textos_de "$v" 300)"
        fi
        f=$(foco_de "$v")
        if tiene "$f" 'Se apaga solo'; then bien "el foco pasó solo a «Se apaga solo: ver pasos»"; else info "tras el aviso el foco está en: ${f:-ninguno}"; fi
      else
        fallo "no se pudo volver al launcher desde Accesibilidad: $(cima)"
        reiniciar
      fi
    else
      fallo "no se llega al botón «2 · Activar «Mantener inicio»»"
    fi

    if ir_a_boton 'Se apaga solo'; then
      tecla KEYCODE_DPAD_CENTER 3
      v=$(ui)
      captura 16i-ayuda-bloqueo
      echo "$v" > "$OUT/ui-16i-ayuda-bloqueo.txt"
      nota "ayuda del bloqueo: $(textos_de "$v" 700)"
      if tiene "$v" 'Si el interruptor se apaga solo' && tiene "$v" '1 · Accesibilidad' && tiene "$v" '2 · Ajustes del ayudante' && tiene "$v" 'ajustes restringidos'; then
        bien "se abre la ayuda con los pasos y los dos botones"
      else
        fallo "la ayuda del bloqueo no se ve completa: $(textos_de "$v" 300)"
      fi
      if tiene "$v" 'Sí · Ayudante «Mantener inicio» instalado'; then bien "la ayuda ve el ayudante instalado"; else fallo "la ayuda no ve el ayudante instalado: $(textos_de "$v" 300)"; fi
      f=$(foco_de "$v")
      if tiene "$f" '1 · Accesibilidad'; then bien "en la ayuda el foco empieza en «1 · Accesibilidad»"; else info "foco inicial de la ayuda: ${f:-ninguno}"; fi

      # Paso 1: la pantalla de Accesibilidad de la TV, desde la ayuda.
      if ir_a_boton '1 · Accesibilidad'; then
        tecla KEYCODE_DPAD_CENTER 4
        nota "tras «1 · Accesibilidad»: $(cima)"
        if hay_pantalla -a android.settings.ACCESSIBILITY_SETTINGS; then
          if en_launcher; then fallo "«1 · Accesibilidad» no abrió los ajustes de Accesibilidad"; else bien "«1 · Accesibilidad» abre los ajustes de Accesibilidad"; fi
        fi
        if atras_hasta_launcher; then
          sleep 2
          v=$(ui)
          if tiene "$v" 'Si el interruptor se apaga solo'; then bien "al volver de Accesibilidad la ayuda sigue abierta"; else info "al volver, la pantalla muestra: $(textos_de "$v" 200)"; fi
        else
          fallo "no se pudo volver al launcher desde Accesibilidad: $(cima)"
          reiniciar
        fi
      else
        fallo "no se llega al botón «1 · Accesibilidad»"
      fi

      # Paso 2: la información de la app del ayudante. En algunas TV trae «Permitir ajustes restringidos»; se recorre la lista
      # entera para saber si la de este emulador lo trae (solo informa).
      if en_launcher && ir_a_boton '2 · Ajustes del ayudante'; then
        tecla KEYCODE_DPAD_CENTER 4
        nota "tras «2 · Ajustes del ayudante»: $(cima)"
        captura 16j-info-ayudante
        if hay_pantalla -a android.settings.APPLICATION_DETAILS_SETTINGS -d "package:$AYU"; then
          if en_launcher; then fallo "«2 · Ajustes del ayudante» no abrió la información de la app"; else bien "«2 · Ajustes del ayudante» abre la información del ayudante"; fi
        else
          info "este emulador no tiene pantalla de información de la app que responda; en la TV real sí"
        fi
        : > "$OUT/info-app-textos.txt"
        encontrada=0
        for i in 1 2 3 4 5 6 7 8 9 10 11 12 13 14; do
          v=$(ui)
          echo "$v" | grep '^TEXTOS' | cut -c8- | tr '|' '\n' | sed 's/^ *//;s/ *$//' >> "$OUT/info-app-textos.txt"
          if tiene "$v" 'estringid' || tiene "$v" 'estricted'; then encontrada=1; captura 16k-info-ayudante-restringidos; break; fi
          tecla KEYCODE_DPAD_DOWN 1
        done
        captura 16l-info-ayudante-final
        nota "la información de la app de este emulador muestra: $(awk 'NF && !visto[$0]++' "$OUT/info-app-textos.txt" | tr '\n' '|' | cut -c1-800)"
        if [ "$encontrada" = 1 ]; then
          bien "la información de la app de este emulador ofrece «Permitir ajustes restringidos»"
        else
          info "la información de la app de este emulador NO trae «Permitir ajustes restringidos» (en la TV, si tampoco, el ayudante instalado desde LUZLINIS no lo necesita)"
        fi
        atras_hasta_launcher || { fallo "no se pudo volver al launcher desde la información de la app: $(cima)"; reiniciar; }
      else
        fallo "no se llega al botón «2 · Ajustes del ayudante»"
      fi

      # Atrás en la ayuda vuelve al apartado «Activar».
      if en_launcher; then
        tecla KEYCODE_BACK 2
        v=$(ui)
        if tiene "$v" 'Dejar LUZLINIS como inicio'; then bien "Atrás en la ayuda vuelve al apartado «Activar»"; else info "tras Atrás en la ayuda: $(textos_de "$v" 200)"; fi
      fi
    else
      fallo "no se llega al botón «Se apaga solo: ver pasos»"
    fi
  else
    fallo "no se llega con el mando al botón «Activar» (con el ayudante instalado)"
  fi
else
  info "el ayudante no se instaló: se salta esta parte"
fi
reiniciar

nota "== «Mantener inicio»: el inicio de fábrica devuelve a LUZLINIS (con el ayudante) =="
if ayudante_instalado; then
  reiniciar
  apagar_servicio
  sleep 2
  nota "el botón Inicio abre (sin el servicio): $(adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME 2>&1 | tr -d '\r' | tail -n 1)"
  adb shell am start -a android.settings.SETTINGS > /dev/null 2>&1
  sleep 3
  tecla KEYCODE_HOME 4
  base=$(cima)
  nota "tras pulsar Inicio sin el servicio: $base"
  if echo "$base" | grep -q "$PKG"; then info "esta TV ya abre LUZLINIS con el botón Inicio, sin el servicio"; fi

  marca=$(marca_registro)
  adb shell settings put secure enabled_accessibility_services "$AYUSERV"
  adb shell settings put secure accessibility_enabled 1
  sleep 5
  act=$(servicios_activos)
  nota "con el ayudante encendido, 5 s después, Accesibilidad tiene: $act"
  if echo "$act" | grep -q "$AYU"; then bien "el servicio del ayudante se queda encendido"; else fallo "Android apagó el servicio del ayudante: $act"; fi
  nota "servicio en Accesibilidad: $(adb shell dumpsys accessibility | tr -d '\r' | grep -iE 'InicioFijo' | head -n 2 | tr -s ' ' | tr '\n' ';')"
  if tail -n +"$((marca + 1))" "$OUT/registro.txt" | grep -q 'LuzInicio.*ayudante conectado'; then
    bien "el servicio del ayudante se conectó (Android lo enlazó al encenderlo)"
  else
    fallo "el servicio del ayudante no llegó a conectarse"
  fi

  # Aquí no se vuelca la interfaz (uiautomator desconecta un momento los demás servicios de Accesibilidad mientras vuelca).
  adb shell am start -a android.settings.SETTINGS > /dev/null 2>&1
  sleep 3
  nota "antes de pulsar Inicio: $(cima)"
  tecla KEYCODE_HOME 6
  c=$(cima)
  nota "tras pulsar Inicio con el servicio: $c"
  captura 18-inicio-fijo
  if echo "$c" | grep -q "$PKG/.MainActivity"; then
    bien "con el ayudante encendido, Inicio acaba en LUZLINIS (lo abre un servicio de OTRA app, el ayudante)"
  else
    fallo "con el ayudante encendido, Inicio no devolvió a LUZLINIS: $c"
  fi
  nota "registro del ayudante: $(tail -n +"$((marca + 1))" "$OUT/registro.txt" | grep 'LuzInicio' | sed 's/^.*LuzInicio[^:]*: //' | cut -c1-120 | tail -n 5 | tr '\n' ';')"
  if tail -n +"$((marca + 1))" "$OUT/registro.txt" | grep -q 'LuzInicio.*se abre LUZLINIS'; then
    bien "el ayudante anotó que detectó el inicio de fábrica y abrió LUZLINIS"
  else
    fallo "el ayudante no anotó haber abierto LUZLINIS"
  fi
  sleep 2
  v=$(ui)
  if tiene "$v" 'Inicio fijo'; then bien "la barra de arriba pasa a «Inicio fijo ✓»"; else info "la barra de arriba todavía dice: $(echo "$v" | grep '^TEXTOS' | grep -oE 'Activar|Inicio fijo[^|]*' | head -n 1)"; fi

  nota "-- el apartado «Activar» ve el ayudante encendido --"
  if ir_a 4; then
    tecla KEYCODE_DPAD_CENTER 3
    v=$(ui)
    captura 18b-activar-encendido
    nota "panel Activar con el ayudante encendido: $(textos_de "$v" 560)"
    if tiene "$v" 'Sí · Ayudante encendido en Accesibilidad'; then bien "el apartado «Activar» ve el ayudante encendido"; else fallo "el apartado «Activar» no ve el ayudante encendido: $(textos_de "$v" 300)"; fi
    if tiene "$v" 'Sigue apagado'; then fallo "con el servicio encendido, el apartado sigue avisando de un bloqueo"; else bien "con el servicio encendido, el apartado ya no avisa de ningún bloqueo"; fi
    if tiene "$v" 'Listo: cuando la TV abra su inicio de fábrica'; then bien "el apartado explica que ya está todo listo"; else info "texto del apartado: $(textos_de "$v" 300)"; fi

    nota "-- «Abrir el inicio original» deja al ayudante en pausa --"
    if ir_a_boton 'Abrir el inicio original'; then
      marca=$(marca_registro)
      tecla KEYCODE_DPAD_CENTER 6
      c=$(cima)
      nota "tras «Abrir el inicio original»: $c"
      captura 19-inicio-original
      if echo "$c" | grep -q "$PKG"; then fallo "«Abrir el inicio original» no dejó el inicio de fábrica en pantalla (¿el ayudante lo volvió a cerrar?)"; else bien "el inicio de fábrica se queda en pantalla durante la pausa"; fi
      lp=$(tail -n +"$((marca + 1))" "$OUT/registro.txt" | grep -E 'LuzAyudante.*pausa|LuzInicio.*pausa' | sed 's/^.*\(LuzAyudante\|LuzInicio\)[^:]*: //' | tr '\n' ';')
      nota "registro de la pausa: ${lp:-ninguno}"
      if echo "$lp" | grep -q 'aceptada'; then bien "el ayudante aceptó la pausa que le pidió LUZLINIS"; else fallo "el ayudante no aceptó la pausa que le pidió LUZLINIS: ${lp:-ninguna línea}"; fi
    else
      fallo "no se llega al botón «Abrir el inicio original»"
    fi
  else
    fallo "no se llega con el mando al botón «Activar» (con el ayudante encendido)"
  fi

  # Seguridad: solo LUZLINIS (misma firma) puede pedirle la pausa al ayudante; cualquier otra app recibe un «no».
  marca=$(marca_registro)
  res=$(adb shell content call --uri content://com.luzlinis.tv.inicio.estado --method pausar --extra minutos:i:30 2>&1 | tr -d '\r' | head -n 3 | tr '\n' ' ')
  nota "otra app (el shell de adb) le pide una pausa al ayudante: $res"
  if echo "$res" | grep -q 'ok=true'; then
    fallo "el ayudante aceptó una pausa pedida por una app con otra firma"
  else
    bien "el ayudante rechaza la pausa pedida por una app con otra firma"
  fi
  sleep 1
  if tail -n +"$((marca + 1))" "$OUT/registro.txt" | grep -q 'LuzInicio.*pausa rechazada'; then bien "el ayudante anotó que rechazó la pausa"; else info "el ayudante no anotó el rechazo (el aviso W puede no llegar al registro)"; fi
else
  info "el ayudante no se instaló: se salta esta parte"
fi
quitar_ayudante
adb shell appops set "$PKG" REQUEST_INSTALL_PACKAGES default > /dev/null 2>&1
reiniciar

nota "== Botón Ajustes =="
if ir_a 3; then
  tecla KEYCODE_DPAD_CENTER 5
  c=$(cima)
  captura 20-ajustes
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
captura 21-inicio-de-nuevo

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

# Pruebas del mando: mantener teclas, que el foco siga a la app, «Probar mando» y pulsaciones aleatorias.
reiniciar
. "$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)/probar-mando.sh"

# ---------------------------------------------------------------- pantalla 4K de 75 pulgadas (simulada)
# El emulador tiene una pantalla de 1920x1080; con «wm size» se le hace creer que tiene 3840x2160 (4K).
# Dos casos reales: la TV dibuja la interfaz en 4K con la misma densidad en puntos (A) o con la densidad
# de una TV Full HD (B, la interfaz sería enorme y la app tiene que reducirla sola).
nota "== Pantalla 4K de 75 pulgadas (simulada con «wm size») =="
DENS_AJUSTADA=$((DENS * 2))

# Captura a tamaño real y un recorte 1:1 de la esquina de arriba (para ver la nitidez de textos e iconos).
captura_4k() {
  local nombre="$1"
  captura "$nombre"
  python3 -I - "$OUT/$nombre.png" "$OUT/$nombre-recorte.png" <<'PY'
import sys
from PIL import Image
im = Image.open(sys.argv[1])
w, h = im.size
print("captura de", w, "x", h)
im.crop((0, 0, min(1280, w), min(720, h))).save(sys.argv[2])
PY
}

prueba_4k() {
  local etiqueta="$1" tam="$2" dens="$3" paisaje="$4" v c intento llego
  nota "[$etiqueta] wm size $tam → $(adb shell wm size "$tam" 2>&1 | tr -d '\r' | head -n 3 | tr '\n' ' ')"
  adb shell wm density "$dens" > /dev/null 2>&1
  sleep 3
  nota "[$etiqueta] pantalla: $(adb shell wm size | tr -d '\r' | tr '\n' ' ')· $(adb shell wm density | tr -d '\r' | tr '\n' ' ')"
  reiniciar || true
  sleep 8
  c=$(cima)
  if echo "$c" | grep -q "$PKG"; then bien "[$etiqueta] el launcher arranca con la pantalla 4K"; else fallo "[$etiqueta] el launcher no arrancó con la pantalla 4K: $c"; fi
  nota "[$etiqueta] la app dice: $(grep 'LuzPantalla' "$OUT/registro.txt" | tail -n 1 | sed 's/^.*LuzPantalla[^:]*: //')"
  captura_4k "4k-$etiqueta-inicio" | while IFS= read -r l; do nota "[$etiqueta] $l"; done
  v=$(ui)
  tiene "$v" 'Ajustes' && tiene "$v" 'Fondo:' && bien "[$etiqueta] se ve la barra de arriba" || fallo "[$etiqueta] no se ve la barra de arriba: $(textos_de "$v" 160)"
  if echo "$v" | grep -qF "CLICABLE 'Actualizar' "; then bien "[$etiqueta] se ve el botón «Actualizar» de la barra de arriba"; else fallo "[$etiqueta] no se ve el botón «Actualizar» de la barra de arriba: $(echo "$v" | grep '^PULSABLES' | cut -c1-200)"; fi
  # El panel «Fondo» se ve entero.
  if ir_a 1; then
    tecla KEYCODE_DPAD_CENTER 4
    captura_4k "4k-$etiqueta-fondo" | while IFS= read -r l; do nota "[$etiqueta] $l"; done
    v=$(ui)
    tiene "$v" 'Fondo de pantalla' && bien "[$etiqueta] el panel «Fondo» se abre" || fallo "[$etiqueta] el panel «Fondo» no se abrió: $(textos_de "$v" 160)"
    # Un paisaje (desde el color puesto, ABAJO lleva a «$paisaje»), para ver que a 4K se dibuja nítido y sin tirones
    tecla KEYCODE_DPAD_DOWN 1
    tecla KEYCODE_DPAD_CENTER 1
    sleep 10
    captura_4k "4k-$etiqueta-paisaje-panel" | while IFS= read -r l; do nota "[$etiqueta] $l"; done
    tecla KEYCODE_BACK 2
    captura_4k "4k-$etiqueta-paisaje" | while IFS= read -r l; do nota "[$etiqueta] $l"; done
    tiene "$(ui)" "Fondo: $paisaje" && bien "[$etiqueta] el paisaje «$paisaje» queda de fondo en 4K" || info "[$etiqueta] no se pudo comprobar el paisaje «$paisaje» en 4K"
  else
    fallo "[$etiqueta] no se llega con el mando al botón «Fondo»"
  fi
  volver_a_principal || true
  # Tarjeta «Pantalla»: dice cuántos píxeles tiene la TV y deja cambiar el tamaño.
  # Si el mando no llega (el emulador a veces tarda en atender las teclas), se anota todo lo que pasó (AVISO, captura y las
  # teclas pulsadas), se abre el launcher de nuevo y se repite una vez. Solo es un fallo si tampoco llega la segunda vez.
  llego=0
  for intento in 1 2; do
    if ir_a_tarjeta "Pantalla"; then llego=1; break; fi
    nota "AVISO [$etiqueta] el mando no llegó a la tarjeta «Pantalla» (intento $intento de 2): foco en «${FOCO_TEXTO:-sin foco}» ·$TRAZA_TARJETA"
    captura "4k-$etiqueta-no-llega-$intento"
    resumen_ui "$(ui)"
    nota "[$etiqueta] ventana que recibe las teclas: $(adb shell dumpsys window 2> /dev/null | tr -d '\r' | grep -E 'mCurrentFocus|mFocusedApp' | head -n 2 | tr -s ' ' | tr '\n' ';') · arriba: $(cima)"
    if [ "$intento" = 1 ]; then
      reiniciar || true
      sleep 4
    fi
  done
  if [ "$llego" = 1 ]; then
    tecla KEYCODE_DPAD_CENTER 3
    captura_4k "4k-$etiqueta-panel-pantalla" | while IFS= read -r l; do nota "[$etiqueta] $l"; done
    v=$(ui)
    # Ancho que tiene de verdad la pantalla ahora (si el emulador no admite «wm size», sigue siendo 1920).
    ancho_real=$(adb shell wm size | tr -d '\r' | grep -oE '[0-9]+x[0-9]+' | tail -n 1 | cut -dx -f1)
    ancho_real=${ancho_real:-1920}
    [ "$ancho_real" = 3840 ] || info "[$etiqueta] el emulador no aplicó «wm size $tam»: la pantalla sigue con $ancho_real píxeles de ancho; se comprueba ese valor"
    if tiene "$v" 'Pantalla y tamaño' && tiene "$v" "$ancho_real"; then
      bien "[$etiqueta] la tarjeta «Pantalla» muestra los $ancho_real píxeles de la TV"
    else
      fallo "[$etiqueta] la tarjeta «Pantalla» no muestra la resolución ($ancho_real): $(textos_de "$v" 300)"
    fi
    volver_a_principal || true
  else
    fallo "[$etiqueta] no se llega a la tarjeta «Pantalla»: ${FOCO_TEXTO:-sin foco} ·$TRAZA_TARJETA"
  fi
  nota "[$etiqueta] memoria: $(adb shell dumpsys meminfo "$PKG" 2> /dev/null | tr -d '\r' | grep -E 'TOTAL PSS|Java Heap:|Native Heap:|Graphics:' | head -n 4 | tr -s ' ' | tr '\n' ';')"
}

# Una foto de Suiza con la pantalla 4K: el archivo es de 3840x2160 y la TV la tiene que cargar entera (sin reducirla), sin que
# la app se quede sin memoria. Después deja el fondo en el color de siempre (Atardecer).
prueba_4k_suiza() {
  local etiqueta="$1" tam="$2" dens="$3" marca4 lcs anchoR v
  nota "[$etiqueta] wm size $tam → $(adb shell wm size "$tam" 2>&1 | tr -d '\r' | head -n 3 | tr '\n' ' ')"
  adb shell wm density "$dens" > /dev/null 2>&1
  sleep 3
  reiniciar || true
  sleep 8
  if ir_a 1; then
    tecla KEYCODE_DPAD_CENTER 4
    if ir_a_boton 'Fotos de Suiza'; then
      marca4=$(marca_registro)
      tecla KEYCODE_DPAD_CENTER 4
      tecla KEYCODE_DPAD_CENTER 1
      esperar_registro 'LuzSuiza.*foto cargada' "$marca4" 25 || true
      sleep 4
      captura_4k "4k-$etiqueta-suiza" | while IFS= read -r l; do nota "[$etiqueta] $l"; done
      lcs=$(tail -n +"$((marca4 + 1))" "$OUT/registro.txt" | grep 'LuzSuiza.*foto cargada' | tail -n 1 | sed 's/^.*LuzSuiza[^:]*: //')
      anchoR=$(adb shell wm size | tr -d '\r' | grep -oE '[0-9]+x[0-9]+' | tail -n 1 | cut -dx -f1)
      nota "[$etiqueta] foto de Suiza de fondo: ${lcs:-sin línea en el registro} (la pantalla tiene ${anchoR:-?} píxeles de ancho)"
      if [ "${anchoR:-1920}" = 3840 ]; then
        if echo "$lcs" | grep -q ' 3840x2160$'; then
          bien "[$etiqueta] con la pantalla 4K la foto de Suiza se carga entera, a 3840x2160"
        else
          fallo "[$etiqueta] con la pantalla 4K la foto de Suiza no se cargó a 3840x2160: ${lcs:-sin línea}"
        fi
      else
        info "[$etiqueta] el emulador no aplicó «wm size $tam» (sigue con ${anchoR:-?} píxeles): la foto se cargó así: ${lcs:-sin línea}"
        [ -n "$lcs" ] || fallo "[$etiqueta] no se cargó la foto de Suiza"
      fi
      nota "[$etiqueta] memoria con la foto de Suiza: $(adb shell dumpsys meminfo "$PKG" 2> /dev/null | tr -d '\r' | grep -E 'TOTAL PSS|Java Heap:|Native Heap:|Graphics:' | head -n 4 | tr -s ' ' | tr '\n' ';')"
      if grep -q 'AndroidRuntime' "$OUT/registro.txt" && tail -n +"$((marca4 + 1))" "$OUT/registro.txt" | grep -q 'AndroidRuntime'; then
        fallo "[$etiqueta] la app falló al cargar la foto de Suiza: $(tail -n +"$((marca4 + 1))" "$OUT/registro.txt" | grep 'AndroidRuntime' | head -n 3 | cut -c1-200 | tr '\n' ';')"
      else
        bien "[$etiqueta] la app no falló al cargar la foto de Suiza a pantalla completa"
      fi
      # Se deja el fondo como estaba: en el panel de Suiza «Volver» y en «Fondo» el color Atardecer.
      if ir_a_boton 'Volver'; then
        tecla KEYCODE_DPAD_CENTER 2
        if ir_a_boton 'Atardecer'; then
          tecla KEYCODE_DPAD_CENTER 2
        else
          fallo "[$etiqueta] no se llega al color «Atardecer» para dejar el fondo como estaba"
        fi
      else
        fallo "[$etiqueta] no se llega a «Volver» en el panel de Suiza"
      fi
    else
      fallo "[$etiqueta] no se llega al botón «Fotos de Suiza»"
    fi
  else
    fallo "[$etiqueta] no se llega con el mando al botón «Fondo»"
  fi
  volver_a_principal || true
  v=$(ui)
  tiene "$v" 'Fondo: Atardecer' && bien "[$etiqueta] el fondo vuelve a ser el color Atardecer" || info "[$etiqueta] el fondo no volvió a Atardecer: $(textos_de "$v" 160)"
}

prueba_4k a 3840x2160 "$DENS_AJUSTADA" Montañas
prueba_4k b 3840x2160 "$DENS" Aurora
prueba_4k_suiza c 3840x2160 "$DENS_AJUSTADA"
adb shell wm size reset > /dev/null 2>&1
adb shell wm density reset > /dev/null 2>&1
sleep 3
nota "pantalla de nuevo como al principio: $(adb shell wm size | tr -d '\r' | tr '\n' ' ')· $(adb shell wm density | tr -d '\r' | tr '\n' ' ')"
reiniciar || true

# ---------------------------------------------------------------- Barra de arriba con cada tamaño de interfaz
# «Grande» y «Muy grande» dibujan todo mayor (la app se dibuja como si la pantalla midiera 840 o 740 dp de ancho, no 960):
# ahí el título y los seis botones ya no caben en una línea y los botones pasan debajo del título. Se prueba cada tamaño
# desde la tarjeta «Pantalla» (se aplica al momento): que no se corte ningún texto, que todo cabe en la pantalla y que el
# mando llega al último botón («Actualizar»).
nota "== Barra de arriba con cada tamaño de interfaz =="
TAMANOS_ORDEN=("Pequeño" "Normal" "Grande" "Muy grande")
indice_tamano() {
  local i
  for i in 0 1 2 3; do
    if [ "${TAMANOS_ORDEN[$i]}" = "$1" ]; then echo "$i"; return; fi
  done
  echo -1
}

# Caja ([izq,arriba][der,abajo]) del botón pulsable cuyo texto empieza por $2; vacío si no está.
caja_de_boton() { echo "$1" | grep -F "CLICABLE '$2" | head -n 1 | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | head -n 1; }

# Desde el launcher, abre la tarjeta «Pantalla», elige el tamaño $1, lo aplica y vuelve a la pantalla principal.
# Si el mando no llega a la tarjeta (el emulador a veces tarda en atender las teclas), se anota y se repite una vez.
poner_tamano() {
  local objetivo="$1" i f actual quiero intento llego=0
  for intento in 1 2; do
    reiniciar || return 1
    if ir_a_tarjeta "Pantalla"; then llego=1; break; fi
    nota "AVISO [$objetivo] el mando no llegó a la tarjeta «Pantalla» (intento $intento de 2): foco en «${FOCO_TEXTO:-sin foco}» ·$TRAZA_TARJETA"
  done
  [ "$llego" = 1 ] || return 1
  tecla KEYCODE_DPAD_CENTER 3
  quiero=$(indice_tamano "$objetivo")
  for i in 1 2 3 4; do
    f=$(foco_texto "$(ui)")
    [ "$f" = "$objetivo" ] && break
    actual=$(indice_tamano "$f")
    [ "$actual" -lt 0 ] && return 1
    if [ "$actual" -lt "$quiero" ]; then tecla KEYCODE_DPAD_RIGHT 1; else tecla KEYCODE_DPAD_LEFT 1; fi
  done
  [ "$(foco_texto "$(ui)")" = "$objetivo" ] || return 1
  tecla KEYCODE_DPAD_CENTER 3
  volver_a_principal
}

for tam in "Muy grande" "Grande" "Pequeño"; do
  case "$tam" in "Muy grande") corto=muy-grande ;; "Grande") corto=grande ;; *) corto=pequeno ;; esac
  marca=$(marca_registro)
  if poner_tamano "$tam"; then
    sleep 2
    captura "02f-tamano-$corto"
    v=$(ui)
    echo "$v" > "$OUT/ui-02f-tamano-$corto.txt"
    nota "[$tam] la app dice: $(grep 'LuzPantalla' "$OUT/registro.txt" | tail -n 1 | sed 's/^.*LuzPantalla[^:]*: //' | cut -c1-200)"
    if en_principal; then bien "[$tam] la pantalla principal se ve con el tamaño nuevo"; else fallo "[$tam] no se ve la pantalla principal tras cambiar el tamaño: $(textos_de "$v" 200)"; fi
    for boton in 'Fondo:' 'Mis apps' 'Ajustes' 'Actualizar'; do
      caja=$(caja_de_boton "$v" "$boton")
      if [ -z "$caja" ]; then
        fallo "[$tam] no se ve el botón «$boton» de la barra de arriba"
        continue
      fi
      read -r bx1 by1 bx2 by2 <<< "$(echo "$caja" | grep -oE '[0-9]+' | tr '\n' ' ')"
      if [ "$bx1" -ge 0 ] && [ "$bx2" -le "$ANCHO" ] && [ "$by2" -le "$ALTO" ]; then
        bien "[$tam] el botón «$boton» cabe en la pantalla ($bx1,$by1 a $bx2,$by2)"
      else
        fallo "[$tam] el botón «$boton» se sale de la pantalla ($bx1,$by1 a $bx2,$by2 en ${ANCHO}x${ALTO})"
      fi
    done
    recortes=$(tail -n +"$((marca + 1))" "$OUT/registro.txt" | grep 'LuzCabecera' | sed 's/^.*LuzCabecera[^:]*: //' | sort -u | tr '\n' ';')
    if [ -z "$recortes" ]; then bien "[$tam] ningún texto de la barra de arriba se corta"; else fallo "[$tam] se corta algún texto de la barra de arriba: $recortes"; fi
    if ir_a 5; then bien "[$tam] con el mando se llega al botón «Actualizar»"; else fallo "[$tam] con el mando no se llega al botón «Actualizar»: $(foco_de "$(ui)")"; fi
  else
    fallo "[$tam] no se pudo poner este tamaño desde la tarjeta «Pantalla»: foco en «${FOCO_TEXTO:-sin foco}» ·$TRAZA_TARJETA"
    captura "02f-tamano-$corto-no-llega"
  fi
done
# Todo vuelve a como estaba (tamaño «Normal», sin favoritas ni ajustes de esta parte).
adb shell pm clear "$PKG" > /dev/null 2>&1
reiniciar || true
tiene "$(ui)" 'Fondo:' && bien "el tamaño vuelve a «Normal» y la pantalla principal se ve" || fallo "tras restablecer el tamaño no se ve la pantalla principal"

# ---------------------------------------------------------------- Actualizar desde la propia app
# Va la última a propósito: si la actualización sale bien, el emulador se queda con la versión publicada en GitHub
# (que puede ser anterior a este código) y ya no se puede probar nada más de la versión que se está probando.
nota "== Actualizar desde la propia app =="
VIEJA="$(dirname "$APK")/LUZLINIS-TV-vieja.apk"
NUEVA="$(dirname "$APK")/LUZLINIS-TV-nueva.apk"

# Versión que Android tiene instalada ahora (por ejemplo «0.3.120»).
version_instalada() { adb shell dumpsys package "$PKG" 2> /dev/null | tr -d '\r' | grep -m1 'versionName=' | sed 's/^ *versionName=//'; }

# Espera hasta $2 veces (unos 4 s cada una) a que la pantalla muestre el texto $1; deja el último volcado en $ESPERA_UI.
esperar_texto() {
  local texto="$1" max="$2" i
  ESPERA_UI=""
  for i in $(seq 1 "$max"); do
    ESPERA_UI=$(ui)
    tiene "$ESPERA_UI" "$texto" && return 0
    sleep 2
  done
  return 1
}

# Abre el launcher desde cero y entra en «Actualizar» por el botón de la barra de arriba (así lo busca quien lo necesita;
# la tarjeta del final de la cuadrícula se prueba aparte, en la pantalla con muchas aplicaciones).
abrir_actualizar() {
  reiniciar || return 1
  ir_a 5 || return 1
  tecla KEYCODE_DPAD_CENTER 3
}


if [ ! -f "$VIEJA" ] || [ ! -f "$NUEVA" ]; then
  fallo "faltan las versiones vieja y nueva del APK para probar «Actualizar» (¿falló su compilación en el workflow?): $(ls LUZLINIS-TV*.apk 2>&1 | tr '\n' ' ')"
else
  nota "-- A) con la versión más nueva instalada, «Actualizar» tiene que decir que ya está al día --"
  adb uninstall "$PKG" > /dev/null 2>&1
  res=$(adb install "$NUEVA" 2>&1 | tr -d '\r' | tail -n 1)
  nota "instalada la versión «nueva» (número de versión enorme): $res · versionName=$(version_instalada)"
  marca=$(marca_registro)
  if abrir_actualizar; then
    captura 70-actualizar-abierto
    if esperar_texto 'Ya tienes la última versión' 30; then
      bien "con la versión más nueva instalada, «Actualizar» dice que ya está al día"
      captura 71-actualizar-al-dia
      nota "el panel dice: $(textos_de "$ESPERA_UI" 420)"
      tiene "$ESPERA_UI" 'Actualizar LUZLINIS' && bien "el panel lleva su título" || fallo "el panel no lleva el título «Actualizar LUZLINIS»"
      if tiene "$ESPERA_UI" 'Buscar otra vez'; then
        tecla KEYCODE_DPAD_CENTER 1
        if esperar_texto 'Ya tienes la última versión' 30; then
          sleep 2
          n=$(cuenta_registro 'comprobando:' "$marca")
          if [ "${n:-0}" -ge 2 ]; then bien "«Buscar otra vez» vuelve a comprobar ($n comprobaciones en el registro de la app)"; else fallo "«Buscar otra vez» no volvió a comprobar (comprobaciones en el registro: ${n:-0})"; fi
        else
          fallo "tras «Buscar otra vez» el panel no volvió a decir que está al día: $(textos_de "$ESPERA_UI" 300)"
        fi
      else
        fallo "en «al día» falta el botón «Buscar otra vez»: $(textos_de "$ESPERA_UI" 300)"
      fi
    else
      fallo "«Actualizar» no llegó a decir que ya está al día: $(textos_de "$ESPERA_UI" 400)"
      captura 71-actualizar-fallo
    fi
    volver_a_principal || true
  else
    fallo "no se llegó con el mando al botón «Actualizar» de la barra de arriba: ${FOCO_TEXTO:-sin foco} · $(cima)"
    captura 70-actualizar-sin-tarjeta
  fi
  grep 'LuzActualizar' "$OUT/registro.txt" | tail -n 8 | cut -c1-240 | while IFS= read -r l; do nota "   $l"; done

  nota "-- B) con una versión vieja instalada: encuentra la publicada y se instala encima desde la propia app --"
  adb uninstall "$PKG" > /dev/null 2>&1
  res=$(adb install "$VIEJA" 2>&1 | tr -d '\r' | tail -n 1)
  VER_ANTES=$(version_instalada)
  nota "instalada la versión «vieja» (número de versión 1): $res · versionName=$VER_ANTES"
  marca=$(marca_registro)
  if abrir_actualizar && esperar_texto 'Hay una versión nueva' 40; then
    captura 72-actualizar-hay-nueva
    bien "con la versión vieja instalada, «Actualizar» encuentra una versión más nueva en GitHub"
    nota "el panel dice: $(textos_de "$ESPERA_UI" 600)"
    anunciada=$(echo "$ESPERA_UI" | grep -oE 'Hay una versión nueva: [0-9]+\.[0-9]+\.[0-9]+' | head -n 1 | grep -oE '[0-9]+\.[0-9]+\.[0-9]+')
    nota "el panel anuncia la versión ${anunciada:-?}; en el emulador está la ${VER_ANTES:-?}"
    if tiene "$ESPERA_UI" "tienes la $VER_ANTES)"; then bien "dice cuál es la versión instalada ($VER_ANTES)"; else fallo "no dice la versión instalada «$VER_ANTES»: $(textos_de "$ESPERA_UI" 300)"; fi

    # Sin el permiso de Android «Instalar apps desconocidas», el apartado tiene que guiar para darlo.
    if tiene "$ESPERA_UI" 'Dar permiso'; then
      bien "sin el permiso de Android para instalar apps, el apartado enseña «1 · Dar permiso»"
      nota "permiso «instalar apps desconocidas» ahora: $(adb shell appops get "$PKG" REQUEST_INSTALL_PACKAGES 2>&1 | tr -d '\r' | head -n 1)"
      if hay_pantalla -a android.settings.MANAGE_UNKNOWN_APP_SOURCES -d "package:$PKG"; then info "este emulador tiene la pantalla de Ajustes para ese permiso"; else info "este emulador no tiene la pantalla de Ajustes para ese permiso: el botón tiene que avisar de dónde buscarlo"; fi
      foco_actual
      if tiene "$FOCO_ACTUAL" 'Dar permiso'; then bien "el foco empieza en «1 · Dar permiso»"; else fallo "el foco no empieza en «1 · Dar permiso»: ${FOCO_TEXTO:-ninguno}"; fi
      tecla KEYCODE_DPAD_CENTER 4
      nota "tras pulsar «1 · Dar permiso»: $(cima)"
      captura 73-actualizar-dar-permiso
      SALIO=0
      en_launcher || SALIO=1
      nota "lo que se ve ahora: $(textos_de "$(ui)" 420)"
      # Se da el permiso como lo haría la persona en Ajustes y se vuelve a la app.
      adb shell appops set "$PKG" REQUEST_INSTALL_PACKAGES allow 2>&1 | tr -d '\r' | head -n 2
      nota "permiso «instalar apps desconocidas» tras darlo: $(adb shell appops get "$PKG" REQUEST_INSTALL_PACKAGES 2>&1 | tr -d '\r' | head -n 1)"
      atras_hasta_launcher || info "no se volvió con Atrás al launcher: $(cima)"
      sleep 2
      v=$(ui)
      if tiene "$v" 'Instalar ahora' && ! tiene "$v" 'Dar permiso'; then
        bien "al volver, el panel ya sabe que hay permiso y enseña «Instalar ahora»"
      elif [ "$SALIO" = 1 ]; then
        fallo "tras dar el permiso y volver de Ajustes, el panel no se actualizó: $(textos_de "$v" 400)"
        abrir_actualizar && esperar_texto 'Instalar ahora' 40
      else
        info "no se salió de la app, así que el panel no tenía por qué refrescarse; se abre de nuevo para seguir"
        abrir_actualizar && esperar_texto 'Instalar ahora' 40
      fi
    else
      info "el emulador ya dejaba instalar apps a LUZLINIS: $(adb shell appops get "$PKG" REQUEST_INSTALL_PACKAGES 2>&1 | tr -d '\r' | head -n 1)"
    fi

    # «Instalar ahora»: Android enseña su ventana para confirmar; se pulsa Instalar/Actualizar como lo haría la persona.
    marca=$(marca_registro)
    foco_actual
    tiene "$FOCO_ACTUAL" 'Cerrar' && tecla KEYCODE_DPAD_LEFT 1 && foco_actual
    if tiene "$FOCO_ACTUAL" 'Instalar ahora'; then
      bien "el foco está en «Instalar ahora»"
    else
      nota "AVISO el foco no está en «Instalar ahora»: ${FOCO_TEXTO:-ninguno}"
    fi
    tecla KEYCODE_DPAD_CENTER 3
    captura 74-actualizar-instalando
    nota "primer plano tras «Instalar ahora»: $(cima)"
    inicio=$(date +%s)
    ultimo=0
    ultimo_boton=""
    pulsos=0
    alterna=0
    while [ $(($(date +%s) - inicio)) -lt 150 ]; do
      nueva=$(version_instalada)
      if [ -n "$nueva" ] && [ "$nueva" != "$VER_ANTES" ]; then break; fi
      v=$(ui)
      b=$(boton_instalador)
      if [ -n "$b" ]; then
        read -r bx by bfoco bpaq betiq <<< "$b"
        ahora=$(date +%s)
        if [ $((ahora - ultimo)) -ge 8 ]; then
          if [ "$betiq" = "$ultimo_boton" ]; then alterna=$((1 - alterna)); else alterna=0; fi
          [ "$pulsos" -eq 0 ] && captura 75-instalador-de-android
          if [ "$bfoco" = si ] && [ "$alterna" = 0 ]; then
            adb shell input keyevent KEYCODE_DPAD_CENTER
            metodo="OK del mando (tenía el foco)"
          else
            adb shell input tap "$bx" "$by"
            metodo="un toque en pantalla"
          fi
          pulsos=$((pulsos + 1))
          ultimo=$ahora
          ultimo_boton="$betiq"
          nota "   instalador de Android ($bpaq): pulsado «$betiq» con $metodo"
        fi
      fi
      sleep 3
    done
    nueva=$(version_instalada)
    captura 76-instalador-final
    nota "tras el instalador: primer plano $(cima) · $(textos_de "$(ui)" 300)"
    tail -n +"$((marca + 1))" "$OUT/registro.txt" | grep 'LuzActualizar' | cut -c1-240 | while IFS= read -r l; do nota "   $l"; done
    if [ "$pulsos" -eq 0 ]; then
      fallo "no apareció ningún botón de Instalar/Actualizar de Android que pulsar (revisar 75/76 y los textos de arriba)"
    fi
    if [ -n "${anunciada:-}" ] && [ "$nueva" = "$anunciada" ]; then
      bien "la app se actualizó desde sí misma, sin desinstalar: de $VER_ANTES a $nueva (la que anunciaba el panel)"
    else
      fallo "tras instalar desde el panel, la versión es «${nueva:-?}» y se esperaba la «${anunciada:-?}» (antes: $VER_ANTES; botones pulsados en el instalador: $pulsos)"
    fi
    if reiniciar; then bien "la app actualizada arranca y se queda delante"; else fallo "la app actualizada no arrancó: $(cima)"; fi
    captura 77-actualizada-arranca
    nota "la app actualizada dice (registro): $(grep -c 'LuzActualizar' "$OUT/registro.txt") líneas de «Actualizar» en total"
  else
    fallo "con la versión vieja instalada, «Actualizar» no llegó a decir que hay una versión nueva: ${FOCO_TEXTO:-sin foco} · $(textos_de "${ESPERA_UI:-}" 500)"
    captura 72-actualizar-fallo
    grep 'LuzActualizar' "$OUT/registro.txt" | tail -n 10 | cut -c1-240 | while IFS= read -r l; do nota "   $l"; done
  fi
fi

nota "== Estado final =="
kill "$LOGPID" 2> /dev/null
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
nota "errores del launcher en el registro: $(grep -E ' [EF] ' "$OUT/logcat.txt" | grep -iE 'luzlinis' | grep -vc 'jdwp')"
grep -E ' [EF] ' "$OUT/logcat.txt" | grep -iE 'luzlinis' | grep -v 'jdwp' | head -n 4 | cut -c1-200 | while IFS= read -r l; do nota "   $l"; done
nota "memoria: $(adb shell dumpsys meminfo "$PKG" 2> /dev/null | tr -d '\r' | grep -E 'TOTAL PSS|Java Heap:|Native Heap:|Graphics:' | head -n 4 | tr -s ' ' | tr '\n' ';')"
[ -f "$OUT/canales.txt" ] && nota "canales (comprobados desde GitHub): $(head -n 1 "$OUT/canales.txt")"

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
