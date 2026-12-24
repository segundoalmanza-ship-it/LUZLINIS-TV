# LUZLINIS-TV

Launcher minimalista para Android TV / Google TV con colores de atardecer neón (rosa, naranja, violeta), sin utilizar logotipos ni elementos oficiales de videojuegos.

Está pensado para ir fluido: la pantalla aparece primero y las apps se cargan en segundo plano, los iconos se guardan en memoria y las animaciones se dibujan sin recomponer la pantalla. En TV con poca memoria se quitan los adornos más pesados.

## Qué incluye

- **Pantalla en filas**: Gemini, Canales en directo, Entradas HDMI, Favoritas y Aplicaciones. Las tarjetas son pequeñas (5, 7 u 8 columnas según el tamaño de la TV) y hechas para el mando (flechas + OK).
- **Animaciones**: al enfocar una tarjeta rebota al agrandarse, aparece un borde de color con halo y un destello la cruza; al abrir, las tarjetas entran de una en una; el fondo tiene manchas de luz que se mueven despacio.
- **El tiempo**: botón arriba con la temperatura. Al abrirlo: tiempo de ahora, previsión de 5 días y selector de ciudad (por defecto, la de la zona horaria de la TV).
- **Entradas HDMI**: una tarjeta por cada puerto HDMI de la TV, en su orden (HDMI 1, HDMI 2…), con su nombre, si llega señal (conectado, en espera o sin señal) y, si la TV lo sabe, el aparato enchufado (por ejemplo el nombre que da una consola o un decodificador por CEC). OK cambia la TV a esa entrada. Se actualizan solas al enchufar o apagar un aparato. Si la TV no informa de sus entradas, la fila lo dice. No necesita ningún permiso: lee la lista que la propia TV ofrece a las apps de televisión.
- **Gemini**: franja que abre Gemini si está instalado; si no, el asistente de voz de la TV. No lleva ningún logotipo. Cada TV llama al asistente de una forma y en muchas una app no puede hacerlo (el botón del micrófono del mando lo gestiona el sistema), así que la app prueba varias formas, de la más a la menos directa, y tras cada una comprueba si de verdad se abrió algo. Si ninguna funciona, **no se queda muda**: sale un aviso en pantalla que dice qué se probó y qué hacer (pulsar el botón del micrófono del mando), con los botones «Probar otra vez» y «Cerrar».
- **Canales en directo**: reproductor propio con emisiones oficiales y gratuitas. Con el mando: ◀ ▶ (o ▲ ▼, o canal +/−) cambian de canal, OK enseña la información, Atrás vuelve al inicio.
- **Mis apps**: añadir y descargar apps nuevas (abre la tienda de la TV, Downloader o busca por nombre) y cambiar las que ya tienes: favoritas, ordenarlas, ocultarlas, ver su información o desinstalarlas. También se abre ese menú manteniendo pulsado OK sobre una app (o con la tecla Menú del mando).
- **Mando a prueba de fallos**: el foco nunca se queda «perdido» (si una tarjeta desaparece al ocultarla o marcarla como favorita, el foco pasa a la misma app o a su vecina; y si se perdiera por otro motivo, vuelve solo en menos de un segundo); mantener OK sobre una app abre su menú sin activar nada por error al soltar; la tecla Menú abre «Mis apps» desde cualquier sitio; y en los canales también funcionan siguiente/anterior, rebobinar/avanzar e Info.
- **Probar mando**: la última tarjeta de la pantalla enseña qué botones de tu mando llegan de verdad a la TV (cada uno se marca en verde al pulsarlo, con su nombre y código). Se sale pulsando Atrás dos veces.
- **Activar**: ayudas para que el botón Inicio abra LUZLINIS (ver más abajo).
- **Fondo de pantalla**: el botón «Fondo» de arriba abre un panel para elegir entre 5 colores con luces que se mueven, 6 paisajes (montañas al atardecer, lago, bosque con niebla, aurora boreal, playa y dunas con luna) o **tu propia foto**, de la TV, de un USB o de un explorador de archivos. Se aplica al momento y se puede oscurecer (suave, normal o fuerte) para que las letras se lean siempre. Los paisajes los dibuja la propia app, sin fotos que descargar. Además, el botón **«Fotos de Suiza ›»** del mismo panel abre **16 fotos reales de Suiza** (el Cervino, Lucerna, el castillo de Chillon, el lago Lemán, el Engadina…), en alta calidad para una pantalla 4K de 75". Vienen dentro de la app (no se descarga nada), son de **licencia libre** (Wikimedia Commons) y al moverte por ellas se ve el autor y la licencia de cada una; la lista completa está en [CREDITOS.md](CREDITOS.md).
- **Pantalla**: tarjeta que muestra qué resolución tiene tu TV y a cuál dibuja la app, y deja elegir el tamaño de letras y tarjetas (Pequeño, Normal, Grande, Muy grande).
- **Ajustes** y **reloj**.

## Pantalla grande (4K, 75")

- La interfaz se adapta sola a la TV: se dibuja siempre como si la pantalla midiera 960 puntos de ancho, tenga la densidad que tenga, así que se ve igual de proporcionada en un 4K de 75" que en una TV pequeña. El tamaño se puede cambiar en la tarjeta «Pantalla».
- Letras, tarjetas, bordes y paisajes se dibujan a los píxeles reales con los que la TV pinta la interfaz. Si la TV dibuja en 4K, las imágenes de las apps se piden al doble de resolución y los paisajes se hacen en 3840×2160.
- Los degradados llevan «dither» (puntitos casi invisibles) para que no se vean bandas en las zonas oscuras de una pantalla grande.
- Muchas TV 4K dibujan la interfaz en 1080p y la amplían ellas: en ese caso no hay más píxeles que usar, pero todo queda proporcionado.

## Instalarlo en la TV

Cada vez que se actualiza `main`, GitHub compila el APK y lo deja en **Releases**.

1. En la TV instala **Downloader** (de AFTVnews) desde la tienda de apps y permite instalar apps de orígenes desconocidos cuando te lo pida.
2. Abre Downloader y escribe esta dirección:

   `github.com/segundoalmanza-ship-it/LUZLINIS-TV/releases/download/latest/LUZLINIS-TV.apk`

3. Instala. Aparecerá como **LUZLINIS** en tus aplicaciones.

## Actualizarlo desde la propia app (botón «Actualizar»)

Una vez instalada una versión que ya trae el apartado, no hace falta volver a Downloader ni desinstalar nada:

1. Arriba del todo, en la barra de la pantalla principal, está el botón **Actualizar** (el último, junto a «Activar»); debajo de «LUZLINIS» se ve la versión que tienes instalada (por ejemplo, `v0.3.40`). Pulsa ARRIBA hasta la barra y ve a la derecha hasta «Actualizar». También sigue la tarjeta **Actualizar** al final de la cuadrícula (junto a «Probar mando» y «Pantalla»), pero con muchas apps queda muy abajo. Al abrirlo busca la última versión publicada en GitHub (la misma que se baja con Downloader).
2. Si hay una más nueva, pulsa **Instalar ahora**. Android enseña su ventana para confirmar: elige **Instalar** o **Actualizar**. Se instala encima de la actual y se conservan el fondo, la ciudad, las favoritas y las apps ocultas.
3. LUZLINIS se cierra al actualizarse: cuando Android termine, pulsa **Abrir** o entra otra vez en LUZLINIS.

La primera vez Android pide un permiso de una sola vez, **«Instalar apps desconocidas»** para LUZLINIS: el propio apartado lo explica y el botón **1 · Dar permiso** abre esa pantalla de Ajustes (si tu TV no la tiene, dice dónde buscarlo).

Cómo funciona y qué garantías tiene:

- Solo se descarga de `github.com/segundoalmanza-ship-it/LUZLINIS-TV` (por HTTPS; se rechaza cualquier redirección a otro servidor). No mira nada por su cuenta: busca únicamente al abrir el apartado.
- Antes de ofrecer la instalación comprueba que el archivo es LUZLINIS y que lleva la misma firma que la app instalada.
- Nada se instala sin que lo confirmes en la ventana de Android.
- La primera vez que lo uses hay que instalar con Downloader una versión que ya incluya el apartado; desde entonces, se actualiza desde la propia app.
- Si debajo de «LUZLINIS» no sale ninguna versión o falta el botón «Actualizar» arriba, es que tienes una versión anterior: instala la última con Downloader.

## Dejar LUZLINIS como inicio (botón «Activar»)

Que el botón Inicio abra LUZLINIS depende mucho del modelo de TV, así que hay dos caminos y se pueden usar a la vez:

1. **Elegir LUZLINIS como inicio**: pide a Android que lo use como pantalla de inicio. En algunas TV funciona; en otras no deja elegir.
2. **«Mantener inicio»** (opcional): cuando la TV abre su inicio de fábrica, abre LUZLINIS en su lugar. Solo recibe el aviso de «se abrió otra pantalla»: no puede leer el contenido de la pantalla y no guarda ni envía nada. Lleva protecciones para no dejar la TV en bucle (no actúa mientras se configura la TV y se detiene unos minutos si algo falla). Si algún día lo necesitas, el botón *Abrir el inicio original* lo deja en pausa 5 minutos.

### Por qué «Mantener inicio» es una app aparte (el ayudante «LUZLINIS Inicio»)

Android 13 y posteriores **bloquean el interruptor de Accesibilidad** («ajustes restringidos») de las apps que se instalaron a mano, por ejemplo con Downloader, un USB o un navegador, y en muchas Android TV no hay ningún botón para quitar ese bloqueo: el interruptor sale en gris o se apaga solo. Android apunta ese bloqueo cuando se instala la app y solo afecta a la que se instaló de esa manera.

Por eso «Mantener inicio» ya no va dentro de LUZLINIS. Vive en una app diminuta aparte, **LUZLINIS Inicio** (sin pantalla; módulo `inicio/` de este repositorio), que LUZLINIS lleva dentro y **instala ella misma con el instalador de Android**, sin decirle que viene de un archivo suelto. Así el ayudante no queda bloqueado y su interruptor se puede encender. No hace falta internet ni ADB:

1. Abre **Activar** (arriba, en la barra de la pantalla principal) y pulsa **1 · Instalar el ayudante**. La primera vez, Android pide un permiso de una sola vez, «Instalar apps desconocidas» para LUZLINIS: el botón **1 · Dar permiso para instalar** abre esa pantalla de Ajustes. Después Android enseña su ventana de confirmación: elige **Instalar**.
2. Pulsa **2 · Activar «Mantener inicio»**: se abre Accesibilidad de la TV. Entra en **Mantener LUZLINIS como inicio**, pulsa OK en **Habilitar** y acepta el aviso.
3. El apartado enseña «Sí» en *Ayudante «Mantener inicio» instalado* y en *Ayudante encendido en Accesibilidad*. Desde ahí, cuando la TV abra su inicio de fábrica, se abre LUZLINIS.

Si el interruptor se apagara solo (según la TV puede seguir saliendo el bloqueo), el botón **Se apaga solo: ver pasos** explica cómo quitarlo una vez: **2 · Ajustes del ayudante** abre su pantalla de información de la app, donde a veces hay «Permitir ajustes restringidos» (en el menú de los tres puntos o en «Más»).

También se puede hacer con ADB (depuración por red activada en la TV):

```
adb connect IP_DE_LA_TV:5555
adb shell cmd package set-home-activity com.luzlinis.tv/.MainActivity
adb shell appops set com.luzlinis.tv.inicio ACCESS_RESTRICTED_SETTINGS allow
adb shell settings put secure enabled_accessibility_services com.luzlinis.tv.inicio/com.luzlinis.tv.inicio.InicioFijoService
adb shell settings put secure accessibility_enabled 1
```

(La orden de `appops` solo hace falta si el bloqueo sale; las dos últimas encienden el servicio del ayudante, que tiene que estar instalado.)

Seguridad del ayudante: Android exige que el archivo que instala LUZLINIS sea justo el paquete `com.luzlinis.tv.inicio`; nada se instala sin que lo confirmes; el ayudante no pide ningún permiso; y su única puerta hacia fuera (la pausa de 5 minutos) solo contesta a apps con la misma firma que él, es decir, a LUZLINIS.

Si no te convence, desinstalar LUZLINIS y «LUZLINIS Inicio» devuelve el botón Inicio al launcher original.

## Canales: cómo cambiar la lista

La lista está en `app/src/main/assets/canales.json`. Cada canal lleva `id`, `nombre`, `grupo`, `emoji`, `url` y, si la propia cadena solo lo emite en un país, `solo` (por ejemplo `"ES"`).

- Solo direcciones **https** de emisiones **HLS** (`.m3u8`), hasta 80 canales.
- Usa únicamente emisiones oficiales y gratuitas que cada cadena publica en abierto.
- La app mira, como mucho una vez por hora, si hay una lista más nueva en la rama `main`. Para que una lista nueva sustituya a la instalada, sube el número `version`.
- Las cadenas cambian de dirección de vez en cuando: si un canal deja de verse, la pantalla del reproductor lo explica y basta con corregir su `url` en este archivo.

## Compilar

- **Automático**: en cada push a cualquier rama (pestaña Actions → *Compilar APK*). El APK queda como archivo adjunto de esa ejecución; solo los push a `main` lo publican en Releases.
- **A mano**: Actions → *Compilar APK* → *Run workflow*.
- **Probar sin TV**: Actions → *Probar en emulador* → *Run workflow* (o un commit en una rama `claude/**` cuyo mensaje contenga `[probar]`). Instala el APK en un emulador de Android TV, lo maneja con un mando virtual y deja el resultado en las anotaciones de la ejecución y las capturas en el archivo adjunto. Comprueba también qué canales responden desde los servidores de GitHub, recorre todos los botones con las flechas y hace cientos de pulsaciones aleatorias (con semilla fija para poder repetirlas) para comprobar que el foco nunca se pierde y nada se cuelga.
- **En local**: `./gradlew assembleRelease` (el APK queda en `app/build/outputs/apk/release/`).

## Datos y privacidad

- Se usa internet para el tiempo, la lista de canales, los canales en directo y, solo cuando abres «Actualizar», para buscar la última versión de LUZLINIS en GitHub. Nada de lo que ves en la TV ni la lista de tus apps sale de ella.
- La ciudad, las favoritas, las apps ocultas y el fondo se guardan solo en la TV.
- Las fotos de Suiza vienen dentro de la propia app: elegirlas no usa internet. Todas son de licencia libre y llevan su crédito (ver [CREDITOS.md](CREDITOS.md)).
- Si eliges una foto como fondo, se copia dentro de la app (reducida a lo que cabe en la pantalla) y no sale de la TV. Para ver las fotos de la TV o de un USB, Android te pide un permiso solo al pulsar «Fotos de la TV o USB»; «Buscar en archivos» no necesita ningún permiso. «Quitar mi foto» borra la copia.
- LUZLINIS no descarga ni instala apps de otros por su cuenta: abre la tienda de la TV y Android pide confirmación para instalar o desinstalar. Lo único que baja e instala es su propia actualización, solo desde su página de GitHub y solo si lo pides en «Actualizar» y lo confirmas en Android.
- Datos del tiempo: [Open-Meteo.com](https://open-meteo.com/) (licencia CC BY 4.0).
- Gemini es una marca de Google; esta app no está afiliada a Google ni a ninguna de las cadenas de televisión de la lista.

## Notas técnicas

- Kotlin + Jetpack Compose, y Media3 (ExoPlayer, de AndroidX) solo para el vídeo. Sin TV Material: menos peso y menos cosas que puedan romperse.
- Dos módulos: `app` (LUZLINIS) e `inicio` (el ayudante «Mantener inicio», en Java y sin librerías). Al compilar, `app` espera a que se compile `inicio` y mete su APK en sus «assets» (`LUZLINIS-Inicio.apk`); LUZLINIS lo instala con el instalador de Android. Si algún día cambia el ayudante, hay que subir su `versionCode` (`inicio/build.gradle.kts`) y `VERSION` en `Ayudante.kt`.
- Las fotos de Suiza están en `app/src/main/assets/suiza/` (16 JPG de 3840×2160 y sus miniaturas de 640×360 en `mini/`), con su autor y su licencia en `Suiza.kt` y en [CREDITOS.md](CREDITOS.md). Pesan unos 27 MB en total.
- Se muestran las apps con categoría de TV y también las de móvil instaladas a mano.
- El APK se firma con una clave de pruebas **pública** incluida en el repositorio (`app/luzlinis.keystore`). Sirve para instalar y actualizar en tu TV; no vale para Google Play. Al ser pública, la firma no demuestra por sí sola quién publicó el archivo: la confianza de «Actualizar» descansa en que se baja por HTTPS de tu repositorio de GitHub.

## Ideas para más adelante

- Chat propio con Gemini dentro del launcher (necesita una clave de API personal)
- Renombrar apps
