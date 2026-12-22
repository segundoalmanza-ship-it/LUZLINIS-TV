#!/usr/bin/env bash
# Pruebas del mando. No se ejecuta sola: la carga probar-en-emulador.sh (con `.`) y usa sus funciones
# (nota, bien, info, fallo, ui, tecla, reiniciar, ir_a...) y sus variables ($OUT, $PKG, $fallos).
#
#  1. Mantener una tecla pulsada como lo hace una persona (el sistema genera las repeticiones).
#  2. El foco sigue a la app al marcarla como favorita, quitarla u ocultarla.
#  3. La pantalla «Probar mando» y la tecla Menú.
#  4. Recorrido sin trampas y cientos de pulsaciones aleatorias (con semilla fija: se pueden repetir).

: > "$OUT/fuzz.txt"
VOLCADO=""
FOCO_ACTUAL=""
FOCO_TEXTO=""
RAFAGA=""

# ---------------------------------------------------------------- utilidades

# ¿Se puede mantener una tecla pulsada en este Android? El sistema genera las repeticiones, igual que con un mando real.
#   1 = con «input keyevent --duration» (Android reciente)
#   3 = con «input keyevent --longpress» (tecla abajo, una repetición de pulsación larga y tecla arriba)
#   0 = no se puede: se salta la prueba
SOPORTA_MANTENER=0
uso_input=$(adb shell input 2>&1 | tr -d '\r')
nota "«input keyevent» en este Android: $(echo "$uso_input" | grep -i 'keyevent' | head -n 2 | tr -s ' ' | tr '\n' ' ')"
if echo "$uso_input" | grep -q -- '--duration'; then
  SOPORTA_MANTENER=1
elif echo "$uso_input" | grep -q -- '--longpress'; then
  SOPORTA_MANTENER=3
fi
nota "mantener teclas pulsadas: $(case "$SOPORTA_MANTENER" in 1) echo 'con --duration (el tiempo que se pida)';; 3) echo 'con --longpress (pulsación larga con una repetición)';; *) echo 'no se puede';; esac)"

# Mantiene la tecla $1 pulsada $2 milisegundos (con --longpress, lo que dure una pulsación larga).
mantener() {
  local tecla="$1" ms="$2"
  if [ "$SOPORTA_MANTENER" = 1 ]; then
    adb shell input keyevent --duration "$ms" "$tecla"
  else
    adb shell input keyevent --longpress "$tecla"
  fi
}

# Mira qué tiene el foco: deja en $VOLCADO el volcado, en $FOCO_ACTUAL la línea FOCO (con sus límites) y en $FOCO_TEXTO
# solo el texto. Si el volcado falla o no hay foco, lo reintenta; devuelve 1 si sigue sin haber foco.
# (No se usa dentro de $( ): las variables se pierden en un subproceso.)
foco_actual() {
  local i
  FOCO_ACTUAL=""
  FOCO_TEXTO=""
  for i in 1 2 3; do
    VOLCADO=$(ui)
    FOCO_ACTUAL=$(foco_de "$VOLCADO")
    FOCO_TEXTO=$(foco_texto "$VOLCADO")
    [ -n "$FOCO_ACTUAL" ] && return 0
    sleep 1
  done
  return 1
}

# Lo que hizo la última llamada a ir_a_tarjeta: cada tecla y dónde quedó el foco («=» si no se movió). Se enseña si falla.
TRAZA_TARJETA=""

# Nombre corto de lo enfocado: «🔄 / Actualizar» → «Actualizar»; «🎙️ / Gemini / Pulsa OK…» → «Gemini».
nombre_corto() {
  local t="${1#* / }"
  echo "${t%% / *}"
}

# Pulsa una tecla y mira si el foco se movió. Si no se ve movimiento, espera un poco y mira otra vez: el emulador a veces
# tarda en atender la tecla y un volcado hecho enseguida todavía enseña lo de antes.
# Devuelve 0 si el foco se movió, 1 si no, 2 si el volcado no encuentra foco.
pulsar_y_mirar() {
  local cual="$1" anterior="${FOCO_TEXTO:-}" marca=""
  tecla "$cual" 0.6
  if ! foco_actual; then
    TRAZA_TARJETA="$TRAZA_TARJETA ${cual#KEYCODE_DPAD_}→(sin foco);"
    return 2
  fi
  if [ "$FOCO_TEXTO" = "$anterior" ]; then
    sleep 1.5
    if ! foco_actual; then
      TRAZA_TARJETA="$TRAZA_TARJETA ${cual#KEYCODE_DPAD_}→(sin foco);"
      return 2
    fi
    [ "$FOCO_TEXTO" = "$anterior" ] && marca="="
  fi
  TRAZA_TARJETA="$TRAZA_TARJETA ${cual#KEYCODE_DPAD_}→$(nombre_corto "$FOCO_TEXTO")$marca;"
  [ -z "$marca" ]
}

# Primer intento de ir_a_tarjeta, a ciegas: abajo del todo y luego a un lado y a otro.
ir_a_tarjeta_barrido() {
  local objetivo="$1" i fila dir r
  TRAZA_TARJETA=""
  foco_actual || return 1
  tiene "$FOCO_ACTUAL" "$objetivo" && return 0
  TRAZA_TARJETA="empieza en $(nombre_corto "$FOCO_TEXTO");"
  for i in $(seq 1 14); do
    pulsar_y_mirar KEYCODE_DPAD_DOWN && r=0 || r=$?
    [ "$r" = 2 ] && return 1
    [ "$r" = 1 ] && break
  done
  # En la última fila: a la izquierda hasta el principio y vuelta a la derecha. Se empieza por la izquierda porque ABAJO suele
  # terminar en la última tarjeta de la fila y, desde allí, DERECHA salta a otra fila (así falló una vez en 4K). Si la tarjeta
  # no está en esa fila (con más tarjetas, la última fila puede quedarse con una sola), se sube una fila y se repite (hasta 3).
  for fila in 1 2 3; do
    for dir in KEYCODE_DPAD_LEFT KEYCODE_DPAD_RIGHT; do
      for i in $(seq 1 12); do
        tiene "$FOCO_ACTUAL" "$objetivo" && return 0
        pulsar_y_mirar "$dir" && r=0 || r=$?
        [ "$r" = 2 ] && return 1
        [ "$r" = 1 ] && break
      done
    done
    tiene "$FOCO_ACTUAL" "$objetivo" && return 0
    pulsar_y_mirar KEYCODE_DPAD_UP > /dev/null || true
  done
  tiene "$FOCO_ACTUAL" "$objetivo"
}

# Los cuatro números de unos límites «[izq,arr][der,aba]» (los últimos de la línea): «izq arr der aba».
numeros_de() {
  echo "$1" | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | tail -n 1 | tr -c '0-9\n' ' ' | tr -s ' '
}

# Segundo intento de ir_a_tarjeta: camina hacia la tarjeta mirando, tras cada tecla, dónde está respecto a lo que tiene el
# foco. Hace falta cuando el barrido a ciegas se pierde: con el tamaño «Muy grande» la última fila empieza justo debajo de la
# barra de arriba (ABAJO acaba en su primera tarjeta e IZQUIERDA salta al botón del tiempo, y de ahí no se vuelve a la fila).
# Si la tarjeta no se ve en la pantalla todavía, baja. Si una tecla no mueve el foco, prueba con el otro eje.
ir_a_tarjeta_mirando() {
  local objetivo="$1" i r dir linea f_izq f_arr f_der f_aba t_izq t_arr t_der t_aba alto cxf cyf cxt cyt sin_mover=0 ultimo=""
  TRAZA_TARJETA="$TRAZA_TARJETA ‖ mirando dónde está:"
  foco_actual || return 1
  for i in $(seq 1 40); do
    tiene "$FOCO_ACTUAL" "$objetivo" && return 0
    linea=$(echo "$VOLCADO" | grep '^CLICABLE' | grep -F -- "$objetivo" | head -n 1)
    read -r f_izq f_arr f_der f_aba <<< "$(numeros_de "$FOCO_ACTUAL")"
    read -r t_izq t_arr t_der t_aba <<< "$(numeros_de "$linea")"
    dir=DOWN
    if [ -n "$linea" ] && [ -n "${f_aba:-}" ] && [ -n "${t_aba:-}" ]; then
      cxf=$(( (f_izq + f_der) / 2 )); cyf=$(( (f_arr + f_aba) / 2 ))
      cxt=$(( (t_izq + t_der) / 2 )); cyt=$(( (t_arr + t_aba) / 2 ))
      alto=$(( f_aba - f_arr )); [ "$alto" -lt 2 ] && alto=2
      if [ $(( cyt - cyf )) -gt $(( alto / 2 )) ]; then dir=DOWN
      elif [ $(( cyf - cyt )) -gt $(( alto / 2 )) ]; then dir=UP
      elif [ "$cxt" -gt "$cxf" ]; then dir=RIGHT
      else dir=LEFT; fi
    fi
    # Si la última tecla (del mismo sentido) no movió el foco, se prueba con el otro eje en vez de repetirla.
    if [ "$sin_mover" -ge 1 ] && [ "$dir" = "$ultimo" ]; then
      case "$dir" in
        DOWN | UP) if [ "${cxt:-0}" -ge "${cxf:-0}" ]; then dir=RIGHT; else dir=LEFT; fi ;;
        *) dir=DOWN ;;
      esac
    fi
    pulsar_y_mirar "KEYCODE_DPAD_$dir" && r=0 || r=$?
    [ "$r" = 2 ] && return 1
    if [ "$r" = 1 ]; then sin_mover=$((sin_mover + 1)); else sin_mover=0; fi
    ultimo="$dir"
    [ "$sin_mover" -ge 4 ] && break
  done
  tiene "$FOCO_ACTUAL" "$objetivo"
}

# Lleva el foco a una tarjeta de la última fila por su texto: primero a ciegas (así se probó siempre) y, si se pierde,
# mirando dónde está la tarjeta.
ir_a_tarjeta() {
  local objetivo="$1"
  ir_a_tarjeta_barrido "$objetivo" && return 0
  ir_a_tarjeta_mirando "$objetivo"
}

# Cuántas veces consta una marca en el registro de la app desde la línea $2.
cuenta_registro() { tail -n +"$(($2 + 1))" "$OUT/registro.txt" | grep -c "$1"; }

# ---------------------------------------------------------------- 1. mantener teclas pulsadas

nota "== Mantener OK pulsado como lo hace una persona =="
adb shell pm clear "$PKG" > /dev/null 2>&1
reiniciar
if [ "$SOPORTA_MANTENER" != 0 ]; then
  marca=$(marca_registro)
  foco_actual
  nota "foco antes de mantener OK: ${FOCO_TEXTO:-ninguno}"
  mantener KEYCODE_DPAD_CENTER 2500 > "$OUT/mantener.txt" 2>&1
  sleep 1.5
  captura 22-ok-mantenido
  v=$(ui)
  echo "$v" > "$OUT/ui-22-ok-mantenido.txt"
  if tiene "$v" 'Información de la app' && tiene "$v" 'Añadir a favoritas'; then
    bien "mantener OK 2,5 s abre el menú de la app y el menú sigue abierto (no se activó ninguna opción al soltar)"
  else
    fallo "tras mantener OK 2,5 s el menú de la app no está como se esperaba: $(textos_de "$v" 240)"
  fi
  nota "teclas sobrantes que el menú descartó: $(cuenta_registro 'ok-sobrante' "$marca") · aperturas por pulsación larga: $(cuenta_registro 'pulsacion-larga' "$marca")"
  tecla KEYCODE_BACK 2
  v=$(ui)
  if en_launcher && ! tiene "$v" 'FAVORITAS'; then
    bien "al cerrar el menú no hay ninguna app favorita nueva ni se abrió otra app"
  else
    fallo "mantener OK dejó el inicio distinto de como estaba: $(cima) / $(textos_de "$v" 200)"
  fi

  # Un botón solo reacciona al soltar: mantener OK sobre «Fondo» abre su panel una sola vez y, al soltar,
  # no elige nada dentro del panel (el fondo sigue siendo el mismo al cerrarlo).
  volver_a_principal
  if ir_a 1; then
    v=$(ui)
    antes=$(echo "$v" | grep '^TEXTOS' | grep -oE 'Fondo: [^|]*' | head -n 1 | sed 's/ *$//')
    mantener KEYCODE_DPAD_CENTER 2500
    sleep 1.5
    v=$(ui)
    echo "$v" > "$OUT/ui-23-fondo-mantenido.txt"
    if tiene "$v" 'Fondo de pantalla' && tiene "$v" 'PAISAJES'; then
      bien "mantener OK sobre «Fondo» abre el panel de fondos"
    else
      fallo "mantener OK sobre «Fondo» no abrió el panel de fondos: $(textos_de "$v" 240)"
    fi
    tecla KEYCODE_BACK 2
    v=$(ui)
    despues=$(echo "$v" | grep '^TEXTOS' | grep -oE 'Fondo: [^|]*' | head -n 1 | sed 's/ *$//')
    nota "fondo antes: ${antes:-?} · después de mantener OK y cerrar: ${despues:-?}"
    if [ -n "$antes" ] && [ "$despues" = "$antes" ] && en_principal; then
      bien "al soltar OK no se eligió ningún fondo del panel y Atrás lo cierra"
    else
      fallo "mantener OK sobre «Fondo» dejó el inicio distinto (antes: ${antes:-?}, después: ${despues:-?})"
    fi
  else
    fallo "no se llega con el mando al botón «Fondo»"
  fi

  # Mantener una flecha pulsada (recorrer rápido la pantalla) no pierde el foco.
  reiniciar
  for t in KEYCODE_DPAD_DOWN KEYCODE_DPAD_UP KEYCODE_DPAD_RIGHT KEYCODE_DPAD_LEFT KEYCODE_DPAD_DOWN KEYCODE_DPAD_UP; do
    mantener "$t" 2500
    sleep 1
    if foco_actual && en_launcher; then
      bien "mantener ${t#KEYCODE_DPAD_} 2,5 s: el foco sigue en pantalla (${FOCO_TEXTO:0:30})"
    else
      captura "23-flecha-mantenida-${t#KEYCODE_DPAD_}"
      fallo "mantener ${t#KEYCODE_DPAD_} 2,5 s dejó el inicio sin foco o fuera de pantalla: ${FOCO_TEXTO:-sin foco} / $(cima)"
    fi
  done
else
  info "no se encontró manera de mantener una tecla pulsada en este emulador: se salta la prueba de mantener teclas"
fi

# ---------------------------------------------------------------- 2. el foco sigue a la app

nota "== El foco sigue a la app al marcarla como favorita, quitarla u ocultarla =="
adb shell pm clear "$PKG" > /dev/null 2>&1
reiniciar
foco_actual
nota "primera app: ${FOCO_TEXTO:-?}"
tecla KEYCODE_DPAD_RIGHT 1
foco_actual
t2="$FOCO_ACTUAL"
n2="$FOCO_TEXTO"
tecla KEYCODE_DPAD_RIGHT 1
foco_actual
t3="$FOCO_ACTUAL"
n3="$FOCO_TEXTO"
nota "segunda app: ${n2:-?} · tercera app: ${n3:-?}"
if [ -n "$n2" ] && [ -n "$n3" ] && [ "$t2" != "$t3" ]; then
  # Marcar la tercera app como favorita: sube a la fila «Favoritas» y el foco la sigue.
  tecla KEYCODE_MENU 2
  v=$(ui)
  if tiene "$v" 'Añadir a favoritas'; then
    tecla KEYCODE_DPAD_CENTER 3
    foco_actual
    nota "tras marcarla como favorita el foco está en: ${FOCO_TEXTO:-ninguno}"
    if tiene "$VOLCADO" 'FAVORITAS' && tiene "$FOCO_TEXTO" "$n3"; then
      bien "al marcar una app como favorita el foco se queda en esa app ($n3)"
    else
      captura 24-foco-favorita
      fallo "al marcar «$n3» como favorita el foco no la sigue: ${FOCO_TEXTO:-sin foco}"
    fi

    # Quitarla de favoritas: vuelve a su sitio y el foco la sigue.
    tecla KEYCODE_MENU 2
    v=$(ui)
    if tiene "$v" 'Quitar de favoritas'; then
      tecla KEYCODE_DPAD_CENTER 3
      foco_actual
      nota "tras quitarla de favoritas el foco está en: ${FOCO_TEXTO:-ninguno}"
      if tiene "$FOCO_TEXTO" "$n3"; then
        bien "al quitar una app de favoritas el foco se queda en esa app ($n3)"
      else
        captura 25-foco-sin-favorita
        fallo "al quitar «$n3» de favoritas el foco no la sigue: ${FOCO_TEXTO:-sin foco}"
      fi
    else
      fallo "el menú de la app no ofrece «Quitar de favoritas»: $(textos_de "$v" 200)"
    fi

    # Ocultar la segunda app: su sitio lo ocupa la tercera y el foco pasa a ella, no a la primera de la lista.
    tecla KEYCODE_DPAD_LEFT 1
    foco_actual
    if tiene "$FOCO_TEXTO" "$n2"; then
      tecla KEYCODE_MENU 2
      hallado=0
      for _ in 1 2 3 4 5; do
        foco_actual
        if tiene "$FOCO_ACTUAL" 'Ocultar'; then hallado=1; break; fi
        tecla KEYCODE_DPAD_DOWN 1
      done
      if [ "$hallado" = 1 ]; then
        tecla KEYCODE_DPAD_CENTER 3
        foco_actual
        nota "tras ocultar «$n2» el foco está en: ${FOCO_TEXTO:-ninguno}"
        if tiene "$FOCO_TEXTO" "$n3"; then
          bien "al ocultar una app el foco pasa a la que ocupa su sitio ($n3)"
        else
          captura 26-foco-oculta
          fallo "al ocultar «$n2» el foco no pasó a la vecina «$n3»: ${FOCO_TEXTO:-sin foco}"
        fi
      else
        fallo "el menú de la app no ofrece «Ocultar del inicio»: $(textos_de "$VOLCADO" 200)"
      fi
    else
      info "no se pudo volver a la segunda app para ocultarla: ${FOCO_TEXTO:-?}"
    fi
  else
    fallo "la tecla Menú no abrió el menú de la app: $(textos_de "$v" 200)"
  fi
else
  info "no hay tres apps seguidas en la primera fila del emulador: se salta la prueba de seguir a la app"
fi

# ---------------------------------------------------------------- 3. «Probar mando» y la tecla Menú

nota "== «Probar mando» y la tecla Menú =="
adb shell pm clear "$PKG" > /dev/null 2>&1
reiniciar
if ir_a 1; then
  tecla KEYCODE_MENU 3
  v=$(ui)
  if tiene "$v" 'DESCARGAR APPS NUEVAS'; then
    bien "la tecla Menú, estando en un botón de arriba, abre «Mis apps»"
  else
    fallo "la tecla Menú sobre un botón de arriba no abrió «Mis apps»: $(textos_de "$v" 200)"
  fi
  tecla KEYCODE_BACK 2
  if en_principal; then bien "Atrás cierra «Mis apps»"; else fallo "Atrás no cerró «Mis apps»"; fi
else
  fallo "no se llega con el mando al botón «Fondo»"
fi

reiniciar
if ir_a_tarjeta "Probar mando"; then
  bien "el mando llega a la tarjeta «Probar mando»"
  tecla KEYCODE_DPAD_CENTER 2
  captura 27-probar-mando
  v=$(ui)
  echo "$v" > "$OUT/ui-27-probar-mando.txt"
  if tiene "$v" 'Probar el mando'; then
    bien "se abre «Probar el mando»"
    adb shell input keyevent KEYCODE_DPAD_UP KEYCODE_DPAD_DOWN KEYCODE_DPAD_LEFT KEYCODE_DPAD_RIGHT KEYCODE_DPAD_CENTER KEYCODE_MENU KEYCODE_CHANNEL_UP KEYCODE_CHANNEL_DOWN KEYCODE_MEDIA_PLAY_PAUSE
    sleep 1.5
    if [ "$SOPORTA_MANTENER" != 0 ]; then
      mantener KEYCODE_DPAD_CENTER 1800
    else
      adb shell input keyevent --longpress KEYCODE_DPAD_CENTER
    fi
    sleep 1
    v=$(ui)
    marcadas=$(echo "$v" | grep '^TEXTOS' | grep -o '✓' | wc -l | tr -d ' ')
    nota "botones marcados: $marcadas de 10 (falta «Atrás», que se prueba ahora) · $(echo "$v" | grep '^TEXTOS' | grep -oE 'Última tecla: [^|]*' | head -n 1)"
    if [ "$marcadas" -ge 10 ]; then
      bien "«Probar el mando» marca los 10 botones que se han pulsado"
    else
      fallo "«Probar el mando» solo marcó $marcadas de 10 botones: $(textos_de "$v" 420)"
    fi
    captura 28-probar-mando-marcado
    tecla KEYCODE_BACK 1
    v=$(ui)
    if tiene "$v" 'Probar el mando' && tiene "$v" 'Atrás llega bien'; then
      bien "el primer Atrás se anota y avisa de que hay que pulsarlo otra vez"
    else
      fallo "el primer Atrás no se anotó: $(textos_de "$v" 240)"
    fi
    tecla KEYCODE_BACK 2
    if en_principal; then bien "el segundo Atrás cierra «Probar el mando»"; else fallo "Atrás dos veces no cerró «Probar el mando»: $(cima)"; fi
  else
    fallo "no se abre «Probar el mando»: $(textos_de "$v" 240)"
  fi
else
  fallo "no se llega con el mando a la tarjeta «Probar mando»: ${FOCO_TEXTO:-sin foco}"
fi

# ---------------------------------------------------------------- 4. recorrido sin trampas y pulsaciones aleatorias

nota "== Recorrido sin trampas: de arriba abajo y vuelta (con la fila de entradas HDMI) =="
ARRANQUE_EXTRA="--es hdmi_prueba '$HDMI_PRUEBA'"
reiniciar
ir_a 3 > /dev/null 2>&1
llego_abajo=0
anterior=""
for i in $(seq 1 16); do
  tecla KEYCODE_DPAD_DOWN 0.6
  foco_actual
  if [ -n "$FOCO_TEXTO" ] && [ "$FOCO_TEXTO" = "$anterior" ]; then llego_abajo=1; break; fi
  anterior="$FOCO_TEXTO"
done
nota "abajo del todo: ${FOCO_TEXTO:-sin foco}"
if [ "$llego_abajo" = 1 ]; then
  bien "con ABAJO se llega al final de la pantalla (${i} pulsaciones)"
else
  fallo "ABAJO no llega al final de la pantalla en 16 pulsaciones: ${FOCO_TEXTO:-sin foco}"
fi
llego_arriba=0
for i in $(seq 1 16); do
  tecla KEYCODE_DPAD_UP 0.6
  foco_actual
  if [ -n "$FOCO_ACTUAL" ] && es_cabecera "$FOCO_ACTUAL"; then llego_arriba=1; break; fi
done
if [ "$llego_arriba" = 1 ]; then
  bien "con ARRIBA se vuelve a la barra de arriba (${i} pulsaciones)"
else
  fallo "ARRIBA no vuelve a la barra de arriba en 16 pulsaciones: ${FOCO_TEXTO:-sin foco}"
fi

ARRANQUE_EXTRA=''

# Pulsaciones aleatorias. La misma semilla da siempre la misma secuencia, así un fallo se puede repetir.
# Solo se pulsa OK sobre elementos inofensivos (no abren otras apps): «Probar mando», «Fondo» (abre su panel y
# dentro se eligen colores y paisajes, que se dibujan al momento), «Pantalla» y el tiempo.
ok_seguro() {
  case "$1" in
    *"Probar mando"* | *"Fondo:"* | *"°"*) return 0 ;;
    *"Atardecer"* | *"Neón"* | *"Océano"* | *"Noche"* | *"Negro"*) return 0 ;;
    *"Montañas"* | *"Lago"* | *"Bosque"* | *"Aurora"* | *"Playa"* | *"Dunas"*) return 0 ;;
    *) return 1 ;;
  esac
}

# Sortea una ráfaga de 5 a 10 teclas en $RAFAGA: flechas casi siempre, y de vez en cuando Atrás o Menú.
sorteo_rafaga() {
  local n i r t
  n=$((5 + RANDOM % 6))
  RAFAGA=""
  for ((i = 0; i < n; i++)); do
    r=$((RANDOM % 20))
    if   [ "$r" -lt 4 ];  then t=KEYCODE_DPAD_UP
    elif [ "$r" -lt 9 ];  then t=KEYCODE_DPAD_DOWN
    elif [ "$r" -lt 13 ]; then t=KEYCODE_DPAD_LEFT
    elif [ "$r" -lt 18 ]; then t=KEYCODE_DPAD_RIGHT
    elif [ "$r" -lt 19 ]; then t=KEYCODE_BACK
    else t=KEYCODE_MENU; fi
    RAFAGA="$RAFAGA $t"
  done
}

TOTAL_RAFAGAS=0
TOTAL_TECLAS=0
SIN_FOCO=0
FUERA=0
FALLOS_NO_REPETIDOS=0
DIRECCIONES=(UP DOWN LEFT RIGHT)

fuzz() {
  local semilla="$1" total="$2" b d n aviso nombre
  RANDOM=$semilla
  for ((b = 1; b <= total; b++)); do
    sorteo_rafaga
    set -- $RAFAGA
    n=$#
    adb shell input keyevent $RAFAGA
    TOTAL_RAFAGAS=$((TOTAL_RAFAGAS + 1))
    TOTAL_TECLAS=$((TOTAL_TECLAS + n))
    aviso=""
    # De vez en cuando se mantiene una flecha pulsada un momento (como al recorrer la lista con el dedo puesto).
    if [ "$SOPORTA_MANTENER" != 0 ] && [ $((RANDOM % 5)) -eq 0 ]; then
      d=${DIRECCIONES[$((RANDOM % 4))]}
      mantener "KEYCODE_DPAD_$d" 1200
      aviso=" +mantener $d"
      TOTAL_TECLAS=$((TOTAL_TECLAS + 1))
    fi
    sleep 1.3
    if ! foco_actual; then
      SIN_FOCO=$((SIN_FOCO + 1))
      if [ "$SIN_FOCO" -le 3 ]; then
        captura "fuzz-sin-foco-$SIN_FOCO"
        fallo "tras la ráfaga $b de la semilla $semilla el inicio se queda sin foco: ${RAFAGA//KEYCODE_/}$aviso"
      else
        FALLOS_NO_REPETIDOS=$((FALLOS_NO_REPETIDOS + 1))
      fi
    fi
    if ! en_launcher; then
      FUERA=$((FUERA + 1))
      if [ "$FUERA" -le 3 ]; then
        fallo "tras la ráfaga $b de la semilla $semilla el launcher dejó de estar delante ($(cima)): ${RAFAGA//KEYCODE_/}$aviso"
      else
        FALLOS_NO_REPETIDOS=$((FALLOS_NO_REPETIDOS + 1))
      fi
      reiniciar
    fi
    nombre="${FOCO_TEXTO:0:40}"
    echo "semilla $semilla ráfaga $b:${RAFAGA//KEYCODE_/}$aviso -> ${nombre:-sin foco}" >> "$OUT/fuzz.txt"
    # Una de cada tres veces, si el foco está en algo inofensivo, se pulsa OK.
    if [ $((RANDOM % 3)) -eq 0 ] && [ -n "$FOCO_ACTUAL" ] && ok_seguro "$FOCO_ACTUAL"; then
      adb shell input keyevent KEYCODE_DPAD_CENTER
      echo "    OK sobre «$nombre»" >> "$OUT/fuzz.txt"
      sleep 1.5
    fi
  done
  # Pase lo que pase, con tres Atrás se tiene que volver a la pantalla principal.
  if volver_a_principal; then
    echo "semilla $semilla: de vuelta en la pantalla principal" >> "$OUT/fuzz.txt"
  else
    fallo "tras la semilla $semilla, tres Atrás no devuelven a la pantalla principal: $(textos_de "$(ui)" 200)"
    reiniciar
  fi
}

nota "== Cientos de pulsaciones aleatorias (con la fila de entradas HDMI) =="
ARRANQUE_EXTRA="--es hdmi_prueba '$HDMI_PRUEBA'"
reiniciar
marca=$(marca_registro)
fuzz 20240 14
fuzz 777 14
fuzz 31415 14
captura 29-tras-pulsaciones-aleatorias
nota "pulsaciones aleatorias: $TOTAL_RAFAGAS ráfagas, unas $TOTAL_TECLAS teclas (el detalle está en fuzz.txt)"
if [ "$SIN_FOCO" -eq 0 ] && [ "$FUERA" -eq 0 ]; then
  bien "tras $TOTAL_RAFAGAS ráfagas de teclas aleatorias el foco nunca faltó y el launcher siguió delante"
else
  nota "ráfagas sin foco: $SIN_FOCO · launcher fuera de pantalla: $FUERA · fallos no repetidos aquí: $FALLOS_NO_REPETIDOS"
fi
restauraciones=$(cuenta_registro 'foco-restaurado.*motivo=\(vigilante\|cambio-de-lista\)' "$marca")
nota "veces que el vigilante tuvo que devolver el foco durante las pulsaciones aleatorias: $restauraciones"
if [ "$restauraciones" -eq 0 ]; then
  bien "ni siquiera hizo falta el vigilante: el foco no se perdió ni un momento"
else
  info "el vigilante devolvió el foco $restauraciones veces (se perdió un instante y se recuperó): $(grep 'foco-restaurado.*motivo=\(vigilante\|cambio-de-lista\)' "$OUT/registro.txt" | tail -n 3 | sed 's/^.*LuzMando[^:]*: //' | tr '\n' ';')"
fi
nota "tecla Menú / Info atendida: $(cuenta_registro 'opciones' "$marca") veces · teclas sobrantes descartadas dentro de paneles: $(cuenta_registro 'ok-sobrante' "$marca")"
ARRANQUE_EXTRA=''
