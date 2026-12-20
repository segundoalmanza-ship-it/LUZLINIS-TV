#!/usr/bin/env bash
# Prueba de aguante del panel «Fondo». Se carga desde probar-en-emulador.sh (con «. archivo») solo cuando el mensaje
# del commit lleva «[estres]»: usa sus funciones (adb, ui, nota, arrancar_emulador…) y sustituye a la prueba completa.
#
# Motivo: en la prueba completa el emulador de GitHub se apagaba siempre que se usaba el panel «Fondo» (y solo entonces).
# Aquí, para cada variante, se arranca un emulador nuevo (con el modo gráfico indicado), se abre la app con la variante
# de depuración (ver Depuracion.kt: quita partes del panel una a una), se abre el panel «Fondo» y se maneja con el mando
# durante un rato. Cada fase dice si el emulador sobrevivió, a los cuántos segundos murió, con qué código terminó y
# cuánta memoria ocupaba (emu-muestras.txt). El resultado queda en estres.txt.

ESTRES="$OUT/estres.txt"
ACCIONES="$OUT/estres-acciones.txt"
: > "$ESTRES"
: > "$ACCIONES"
INICIO_ESTRES=$SECONDS
DURACION=${LUZ_ESTRES_SEGUNDOS:-130}   # segundos que se maneja el panel en cada fase
LIMITE=${LUZ_ESTRES_LIMITE:-2900}      # no se empieza ninguna fase pasados tantos segundos desde el inicio
NFASE=0
FRESCO=""                              # modo gráfico del emulador que acaba de arrancar y no se ha usado (vacío: ninguno)
FASE="(ninguna)"
ADBTIEMPO=40                           # en esta prueba ningún adb espera más de 40 s (el normal, 240 s)

accion() { echo "$(date -u +%T) $FASE $*" >> "$ACCIONES"; }

# ¿Sigue vivo el emulador que arrancó este script? (un proceso zombi no cuenta)
emulador_en_pie() {
  [ -n "$EMUPID" ] && kill -0 "$EMUPID" 2> /dev/null && [ "$(awk '{print $3}' "/proc/$EMUPID/stat" 2> /dev/null)" != "Z" ]
}

# Una tecla del mando y una pausa corta.
paso() {
  accion "tecla $1"
  timeout 15 "$ADBREAL" shell input keyevent "KEYCODE_$1" > /dev/null 2>&1
  sleep "${2:-0.7}"
  touch "$LATIDO"
}

# Un volcado de lo que ve el móvil sobre ventanas, capas de pantalla y memoria (se hace una vez por fase).
diagnostico_movil() {
  local f="$OUT/estres-movil-$1.txt" sf=/tmp/sf-$$.txt
  {
    echo "== $(date -u +%T) tamaño y densidad de pantalla"
    timeout 20 "$ADBREAL" shell wm size 2>&1; timeout 20 "$ADBREAL" shell wm density 2>&1
    echo "== memoria de la app"
    timeout 30 "$ADBREAL" shell dumpsys meminfo "$PKG" 2>&1 | grep -E 'TOTAL|Graphics|GL mtrack|Native Heap|Java Heap|Views|Activities|EGL|Gfx' | head -n 14
    echo "== fotogramas de la app"
    timeout 30 "$ADBREAL" shell dumpsys gfxinfo "$PKG" 2>&1 | grep -E 'Total frames|Janky|Number|percentile|Pipeline|Stats since' | head -n 14
    echo "== ventanas"
    timeout 30 "$ADBREAL" shell dumpsys window windows 2>&1 | grep -E 'Window #|mFrame=|mHasSurface|isReadyForDisplay|mViewVisibility|Requested w=' | cut -c1-220 | head -n 70
    echo "== capas de SurfaceFlinger"
    timeout 40 "$ADBREAL" shell dumpsys SurfaceFlinger > "$sf" 2>&1
    grep -iE 'Display [0-9]+ |visible layers|^ +[+*] |bufferWidth|bufferHeight|bufferSize|activeBuffer|bounds=|format=|Layer ' "$sf" | cut -c1-200 | head -n 100
    echo "== memoria del móvil"
    timeout 20 "$ADBREAL" shell cat /proc/meminfo 2>&1 | head -n 6
    echo "== propiedades gráficas"
    timeout 20 "$ADBREAL" shell getprop 2>&1 | grep -iE 'hwui|renderer|egl|gles|vulkan|gfxstream|opengles' | head -n 14
  } > "$f" 2>&1
  rm -f "$sf"
}

# Un ciclo de uso: elige colores y paisajes y abre y cierra el panel varias veces (lo que más se ve que lo apaga es abrirlo).
# UI = volcado de la pantalla (uiautomator), FOTO = captura de pantalla, MOVIL = volcado del móvil (solo la primera vez).
# Con el modo «teclas» solo hay teclas.
CICLO_USO=(DPAD_RIGHT DPAD_CENTER MOVIL DPAD_RIGHT DPAD_CENTER BACK DPAD_CENTER DPAD_DOWN DPAD_CENTER UI BACK DPAD_CENTER
           DPAD_RIGHT DPAD_CENTER FOTO DPAD_LEFT DPAD_CENTER BACK DPAD_CENTER)
# Con el panel casi vacío (solo «Cerrar») no se pulsa OK dentro: lo cerraría a cada rato. Solo se abre y se cierra.
CICLO_VACIO=(DPAD_DOWN DPAD_UP MOVIL BACK DPAD_CENTER DPAD_RIGHT DPAD_LEFT UI BACK DPAD_CENTER DPAD_DOWN DPAD_UP FOTO BACK DPAD_CENTER)

# Seguimiento del móvil por dentro, cada poco más de un segundo: su memoria y lo que ocupan los búferes gráficos.
# Se escribe en el PC según llega: si el móvil se congela, queda lo último que dijo.
seguir_movil() {
  SEGUIRPID=""
  "$ADBREAL" shell 'while :; do echo "T $(date +%T)"; grep -E "^(MemFree|MemAvailable|Cached|Shmem):" /proc/meminfo | tr "\n" " "; echo; dumpsys SurfaceFlinger > /data/local/tmp/sf.txt 2>&1; grep -iE "total allocated" /data/local/tmp/sf.txt | head -n 2; echo "filas_de_bufer=$(grep -cE "^ *0x[0-9a-f]+ [|]" /data/local/tmp/sf.txt)"; grep -E "^ *0x[0-9a-f]+ [|]" /data/local/tmp/sf.txt | sort -t"|" -k2 -rn | head -n 3 | cut -c1-170; sleep 1; done' > "$OUT/estres-movil-$1-seguimiento.txt" 2>&1 &
  SEGUIRPID=$!
}
parar_seguimiento() { [ -n "${SEGUIRPID:-}" ] && kill "$SEGUIRPID" 2> /dev/null; SEGUIRPID=""; }

# Espera a que el aviso del vigilante haya hecho su trabajo (diagnóstico y emulador nuevo); si no llega, lo hace aquí.
esperar_caida() {
  local antes=$1 i
  for i in $(seq 1 40); do
    [ "$CAIDAS" -ne "$antes" ] && return 0
    sleep 3
  done
  : > "$OUT/.reviviendo"
  echo "caída vista por la prueba de aguante" > "$OUT/.alarma"
  emulador_caido
}

# fase NOMBRE VARIANTE GRÁFICOS [completo|teclas] [si|no: seguir el móvil por dentro]
fase() {
  local nombre=$1 variante=$2 gpu=$3 modo=${4:-completo} seguir=${5:-no}
  local caidas0 t0 tpanel="" ciclo=0 muerto="" salida="" resultado v i k hecho=0 fotos=0 antiguo ciclo_uso
  # (para ensayos: LUZ_ESTRES_FASES="base panel-vacio" hace solo esas fases)
  if [ -n "${LUZ_ESTRES_FASES:-}" ] && ! echo " $LUZ_ESTRES_FASES " | grep -q " $nombre "; then return; fi
  NFASE=$((NFASE + 1))
  FASE=$nombre
  if [ $((SECONDS - INICIO_ESTRES)) -ge "$LIMITE" ]; then
    nota "== Fase $NFASE «$nombre»: se salta por falta de tiempo =="
    echo "fase=$nombre variante=$variante gpu=$gpu resultado=OMITIDA-por-tiempo" >> "$ESTRES"
    return
  fi
  nota "== Fase $NFASE «$nombre» (variante $variante, gráficos $gpu, modo $modo) =="
  echo "# fase $nombre $(date -u +%T)" >> "$OUT/emu-muestras.txt"
  if [ "$FRESCO" != "$gpu" ]; then
    : > "$OUT/.reviviendo"
    GPU=$gpu
    ETIQUETAEMU="f$NFASE"
    if ! arrancar_emulador; then
      rm -f "$OUT/.reviviendo"
      FRESCO=""
      nota "   el emulador no arrancó con los gráficos $gpu"
      echo "fase=$nombre variante=$variante gpu=$gpu resultado=NO-ARRANCO" >> "$ESTRES"
      GPU=swiftshader_indirect
      return
    fi
    rm -f "$OUT/.reviviendo"
    touch "$LATIDO"
  fi
  FRESCO=""
  antiguo=$SALIDAEMU
  caidas0=$CAIDAS
  t0=$SECONDS
  adb shell am force-stop "$PKG" > /dev/null 2>&1
  adb shell am start -W -n "$ACT" --ei depuracion "$variante" > /dev/null 2>&1
  sleep 9
  [ "$seguir" = si ] && seguir_movil "$nombre"
  if ! ir_a 1; then
    nota "   no se llegó al botón «Fondo»: $(foco_de "$(ui)")"
    echo "fase=$nombre variante=$variante gpu=$gpu resultado=SIN-PANEL (no se llegó al botón Fondo)" >> "$ESTRES"
    FRESCO=""
    return
  fi
  paso DPAD_CENTER 3
  tpanel=$SECONDS
  if [ "$modo" = completo ]; then
    v=$(ui)
    if tiene "$v" 'Fondo de pantalla'; then nota "   panel abierto"; else nota "   AVISO: no se ve el panel «Fondo de pantalla»: $(textos_de "$v" 160)"; fi
  fi
  if [ $((variante & 64)) -ne 0 ]; then ciclo_uso=("${CICLO_VACIO[@]}"); else ciclo_uso=("${CICLO_USO[@]}"); fi

  while [ $((SECONDS - tpanel)) -lt "$DURACION" ] && [ -z "$muerto" ]; do
    ciclo=$((ciclo + 1))
    for k in "${ciclo_uso[@]}"; do
      case "$k" in
        UI)    [ "$modo" = completo ] && { accion "volcado de pantalla"; ui > /dev/null; } ;;
        FOTO)  [ "$modo" = completo ] && { accion "captura"; fotos=$((fotos + 1)); if [ "$fotos" -eq 2 ]; then captura "estres-$nombre"; else adb exec-out screencap -p > /dev/null 2>&1; fi; } ;;
        MOVIL) [ "$modo" = completo ] && [ "$ciclo" -eq 1 ] && { accion "volcado del móvil"; diagnostico_movil "$nombre"; } ;;
        DPAD_CENTER) paso "$k" 2.3 ;;
        BACK)  paso "$k" 1.3 ;;
        *)     paso "$k" 0.8 ;;
      esac
      hecho=$((hecho + 1))
      if ! emulador_en_pie; then muerto=$((SECONDS - tpanel)); break; fi
      [ $((SECONDS - tpanel)) -lt "$DURACION" ] || break
    done
  done

  parar_seguimiento
  if [ -n "$muerto" ]; then
    resultado="MURIÓ"
    sleep 2
    salida=$(grep -h 'SALIDA-EMULADOR' "$antiguo" 2> /dev/null | tail -n 1)
    nota "   el emulador murió a los $muerto s de abrir el panel (ciclo $ciclo, $hecho pasos); ${salida:-sin línea de salida}"
    esperar_caida "$caidas0"
    FRESCO=$gpu   # el vigilante ya arrancó otro emulador, nuevo, con el mismo modo gráfico
  else
    resultado="SOBREVIVIÓ"
    v=""
    if [ "$modo" = teclas ]; then
      # En el modo «teclas» solo ahora se mira si el panel estaba abierto (ya fuera de la ventana de prueba).
      v=$(ui)
      if tiene "$v" 'Fondo de pantalla'; then nota "   panel abierto al terminar"; else nota "   AVISO: al terminar no se ve el panel: $(textos_de "$v" 160)"; fi
    fi
    nota "   el emulador aguantó $((SECONDS - tpanel)) s con el panel ($hecho pasos, $ciclo ciclos)"
    FRESCO=""
  fi
  echo "fase=$nombre variante=$variante gpu=$gpu modo=$modo resultado=$resultado segundos_con_el_panel=${muerto:-$((SECONDS - tpanel))} pasos=$hecho ciclos=$ciclo ultima_accion=\"$(tail -n 1 "$ACCIONES" | cut -d' ' -f3-)\" ${salida:+salida=\"$salida\"}" >> "$ESTRES"
}

nota "== Prueba de aguante del panel «Fondo» (${DURACION} s por fase) =="
fase base            0   swiftshader_indirect completo si
fase panel-vacio     64  swiftshader_indirect completo si
fase base-swangle    0   swangle_indirect     completo si
fase solo-teclas     0   swiftshader_indirect teclas   no
fase en-la-ventana   128 swiftshader_indirect completo no
fase sin-miniaturas  1   swiftshader_indirect completo no
fase colores-planos  2   swiftshader_indirect completo no
fase sin-efectos     4   swiftshader_indirect completo no
fase sin-manchas     256 swiftshader_indirect completo no
fase base-guest      0   guest                completo no
fase velo-y-centrado 48  swiftshader_indirect completo no

nota "== Resumen de la prueba de aguante =="
nota "$(cat "$ESTRES")"
{
  echo
  echo "== memoria por fase (mínimo..máximo en MB) =="
  python3 "$RAIZ/.github/scripts/muestreo-emulador.py" resumen "$OUT/emu-muestras.txt"
} >> "$ESTRES"
nota "caídas del emulador en total: $CAIDAS"
rm -f "$OUT/.parcial"
{
  echo "### Prueba de aguante del panel «Fondo»"
  echo '```'
  cat "$ESTRES"
  echo '```'
} >> "${GITHUB_STEP_SUMMARY:-/dev/null}"
publicar_parcial
