#!/usr/bin/env bash
# Prueba en un emulador de Android TV. La ejecuta el workflow "Probar en emulador".
# Instala el APK, lo abre y comprueba, manejándolo con un mando virtual (flechas, OK, Atrás, Menú, Inicio):
# que arranca sin errores, el tiempo, las filas (Gemini, canales, apps), la reproducción de canales,
# «Mis apps» (favoritas y menú de cada app), el apartado «Activar» y el servicio «Mantener inicio».
# Al final carga probar-mando.sh: mantener teclas pulsadas, el foco tras cambiar favoritas u ocultas,
# la pantalla «Probar mando» y cientos de pulsaciones aleatorias con semilla fija.
# Deja capturas y un resumen en prueba-emulador/.
# Uso: probar-en-emulador.sh <ruta-al-apk>   (se ejecuta desde la raíz del repositorio)
set -u

APK=$1
PKG=com.luzlinis.tv
ACT=$PKG/.MainActivity
OUT=prueba-emulador
CANALES=app/src/main/assets/canales.json
mkdir -p "$OUT"
: > "$OUT/resumen.txt"
: > "$OUT/registro.txt"
fallos=0

nota()  { echo "$*" | tee -a "$OUT/resumen.txt"; }
bien()  { nota "OK    $*"; }
info()  { nota "INFO  $*"; }
fallo() { nota "FALLO $*"; fallos=$((fallos + 1)); }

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
    *"°"* | *"Tiempo…"* | *"Tiempo no disponible"*) echo 0 ;;
    *) echo "" ;;
  esac
}
es_cabecera() { [ -n "$(pos_cabecera "$1")" ]; }

# Lleva el foco a un botón de la barra superior: 0 tiempo, 1 fondo, 2 mis apps, 3 ajustes, 4 activar.
# Primero ARRIBA hasta llegar a la barra y luego a un lado hasta el botón.
ir_a() {
  local q="$1" f p i
  f=$(foco_de "$(ui)")
  for i in 1 2 3 4 5; do
    p=$(pos_cabecera "$f")
    [ -n "$p" ] && break
    tecla KEYCODE_DPAD_UP 1
    f=$(foco_de "$(ui)")
  done
  for i in 1 2 3 4 5 6; do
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
  tiene "$f" "EN VIVO" || tecla KEYCODE_DPAD_UP 1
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
    adb shell am start -W -n "$ACT" > /dev/null 2>&1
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
DENS=$(adb shell wm density | tr -d '\r' | grep -oE '[0-9]+' | tail -n 1)
DENS=${DENS:-213}
nota "internet del emulador: $(adb shell ping -c 1 -W 3 api.open-meteo.com 2>&1 | tr -d '\r' | grep -E 'bytes from|unknown host|100% packet loss|Network is unreachable' | head -n 1)"
adb shell settings put global window_animation_scale 0 > /dev/null 2>&1
adb logcat -c
adb logcat -v time -s LuzPlayer:I LuzInicio:I LuzMando:I AndroidRuntime:E > "$OUT/registro.txt" 2>&1 &
LOGPID=$!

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

nota "== Mando: botón Fondo, tarjetas, bajar, Atrás =="
reiniciar
if ir_a 1; then bien "ARRIBA lleva el foco a la barra superior (botón «Fondo»)"; else fallo "no se llega con el mando al botón «Fondo»"; fi
tecla KEYCODE_DPAD_CENTER 2
captura 04-fondo
v=$(ui)
echo "$v" > "$OUT/ui-04-fondo.txt"
resumen_ui "$v"
tiene "$v" 'Fondo: Neón' && bien "pulsar «Fondo» cambia el fondo a Neón" || fallo "pulsar «Fondo» no cambió el fondo"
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

nota "== Abrir una app desde una tarjeta =="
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
reiniciar
tecla KEYCODE_DPAD_UP 1
tecla KEYCODE_DPAD_UP 1
f=$(foco_de "$(ui)")
if tiene "$f" 'Gemini'; then
  bien "el mando llega a la franja de Gemini"
  tecla KEYCODE_DPAD_CENTER 4
  nota "tras pulsar Gemini: $(cima)"
  info "en un emulador sin Gemini se abre el asistente de Android si existe, o sale un aviso"
  volver
  if en_launcher; then bien "el launcher sigue vivo tras pulsar Gemini"; else fallo "el launcher no está tras pulsar Gemini: $(cima)"; fi
else
  fallo "no se llega con el mando a la franja de Gemini: $f"
fi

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

nota "== Apartado «Activar» =="
reiniciar
if ir_a 4; then
  tecla KEYCODE_DPAD_CENTER 3
  captura 16-activar
  v=$(ui)
  echo "$v" > "$OUT/ui-16-activar.txt"
  nota "panel Activar: $(textos_de "$v" 420)"
  tiene "$v" 'Dejar LUZLINIS como inicio' && bien "se abre el apartado «Activar»" || fallo "no se abre el apartado «Activar»"
  tiene "$v" 'Elegir LUZLINIS como inicio' && tiene "$v" 'Mantener inicio' && bien "ofrece elegir el inicio y activar «Mantener inicio»" || fallo "faltan los botones de «Activar»"
  tiene "$v" 'Abrir el inicio original' && bien "ofrece abrir el inicio original" || fallo "falta «Abrir el inicio original»"
  tiene "$v" 'ajustes restringidos' && bien "explica el bloqueo de ajustes restringidos" || fallo "no explica el bloqueo de ajustes restringidos"
  tiene "$v" 'No · Servicio' && bien "indica que el servicio todavía no está activado" || info "estado del servicio: $(textos_de "$v" 200)"
  tecla KEYCODE_DPAD_CENTER 4
  nota "tras «Elegir LUZLINIS como inicio»: $(cima)"
  captura 17-elegir-inicio
  info "en la TV real Android enseña su propio aviso para elegir el inicio"
  volver
else
  fallo "no se llega con el mando al botón «Activar»"
fi
volver

nota "== «Mantener inicio»: el inicio de fábrica devuelve a LUZLINIS =="
reiniciar
adb shell settings delete secure enabled_accessibility_services > /dev/null 2>&1
adb shell settings put secure accessibility_enabled 0 > /dev/null 2>&1
nota "el botón Inicio abre (sin el servicio): $(adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME 2>&1 | tr -d '\r' | tail -n 1)"
adb shell am start -a android.settings.SETTINGS > /dev/null 2>&1
sleep 3
tecla KEYCODE_HOME 4
base=$(cima)
nota "tras pulsar Inicio sin el servicio: $base"
if echo "$base" | grep -q "$PKG"; then info "esta TV ya abre LUZLINIS con el botón Inicio, sin el servicio"; fi
adb shell settings put secure enabled_accessibility_services "$PKG/$PKG.InicioFijoService"
adb shell settings put secure accessibility_enabled 1
sleep 5
nota "servicio en Accesibilidad: $(adb shell dumpsys accessibility | tr -d '\r' | grep -iE 'InicioFijo' | head -n 2 | tr -s ' ' | tr '\n' ';')"
adb shell am start -a android.settings.SETTINGS > /dev/null 2>&1
sleep 3
nota "antes de pulsar Inicio: $(cima)"
tecla KEYCODE_HOME 6
c=$(cima)
nota "tras pulsar Inicio con el servicio: $c"
captura 18-inicio-fijo
if echo "$c" | grep -q "$PKG/.MainActivity"; then
  bien "con el servicio activado, Inicio acaba en LUZLINIS"
else
  fallo "con el servicio activado, Inicio no devolvió a LUZLINIS: $c"
  nota "registro del servicio: $(grep -E 'LuzInicio' "$OUT/registro.txt" | tail -n 4 | tr '\n' ';')"
fi
sleep 2
v=$(ui)
if tiene "$v" 'Inicio fijo'; then bien "la barra de arriba pasa a «Inicio fijo ✓»"; else info "la barra de arriba todavía dice: $(echo "$v" | grep '^TEXTOS' | grep -oE 'Activar|Inicio fijo[^|]*' | head -n 1)"; fi

nota "-- «Abrir el inicio original» deja el servicio en pausa --"
if ir_a 4; then
  tecla KEYCODE_DPAD_CENTER 3
  v=$(ui)
  tiene "$v" 'Sí · Servicio' && bien "el apartado «Activar» ve el servicio activado" || fallo "el apartado «Activar» no ve el servicio activado: $(textos_de "$v" 240)"
  tecla KEYCODE_DPAD_DOWN 1
  f=$(foco_de "$(ui)")
  if tiene "$f" 'Abrir el inicio original'; then
    tecla KEYCODE_DPAD_CENTER 5
    c=$(cima)
    nota "tras «Abrir el inicio original»: $c"
    captura 19-inicio-original
    if echo "$c" | grep -q "$PKG"; then fallo "«Abrir el inicio original» no dejó el inicio de fábrica en pantalla"; else bien "el inicio de fábrica se queda en pantalla durante la pausa"; fi
  else
    fallo "no se llega al botón «Abrir el inicio original»: $f"
  fi
else
  fallo "no se llega con el mando al botón «Activar» (con el servicio activado)"
fi
adb shell settings delete secure enabled_accessibility_services > /dev/null 2>&1
adb shell settings put secure accessibility_enabled 0 > /dev/null 2>&1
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
