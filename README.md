# LUZLINIS-TV

Launcher minimalista para Android TV / Google TV con colores de atardecer neón (rosa, naranja, violeta), sin utilizar logotipos ni elementos oficiales de videojuegos.

Está pensado para ir fluido: la pantalla aparece primero y las apps se cargan en segundo plano, los iconos se guardan en memoria y las animaciones son ligeras.

## Qué incluye

- **Cuadrícula de aplicaciones** con banner o icono, ordenadas de la A a la Z y hecha para el mando (flechas + OK).
- **Fondo personalizable**: el botón *Fondo* alterna entre Atardecer, Neón, Océano, Noche y Negro, y recuerda tu elección.
- **Ajustes** a un clic desde la parte de arriba.
- **Reloj y fecha**.
- **Preparado como pantalla de inicio**: se puede registrar como launcher predeterminado (ver más abajo). *Atrás* no lo cierra, y pulsar *Inicio* estando dentro vuelve arriba.

## Instalarlo en la TV

Cada vez que se actualiza `main`, GitHub compila el APK y lo deja en **Releases**.

1. En la TV instala **Downloader** (de AFTVnews) desde la tienda de apps y permite instalar apps de orígenes desconocidos cuando te lo pida.
2. Abre Downloader y escribe esta dirección:

   `github.com/segundoalmanza-ship-it/LUZLINIS-TV/releases/download/latest/LUZLINIS-TV.apk`

3. Instala. Para actualizar, repite los pasos: se instala encima y se conserva el fondo elegido.

Aparecerá como **LUZLINIS** en tus aplicaciones.

## Usarlo con el botón Inicio

Android TV no siempre ofrece un ajuste para cambiar de launcher. En muchas TV funciona con ADB (con la depuración por red activada en la TV):

```
adb connect IP_DE_LA_TV:5555
adb shell cmd package set-home-activity com.luzlinis.tv/.MainActivity
```

Ojo: algunas TV (también el emulador de Android TV 14 con el que se ha probado) siguen abriendo su launcher de fábrica con el botón Inicio aunque el comando diga que ha funcionado. Si te pasa, LUZLINIS se abre igualmente desde tus aplicaciones como cualquier otra app.

Si no te convence, desinstalar LUZLINIS devuelve el botón Inicio al launcher original.

## Compilar

- **Automático**: en cada push a cualquier rama (pestaña Actions → *Compilar APK*). El APK queda como archivo adjunto de esa ejecución; solo los push a `main` lo publican en Releases.
- **A mano**: Actions → *Compilar APK* → *Run workflow*.
- **Probar sin TV**: Actions → *Probar en emulador* → *Run workflow*. Instala el APK en un emulador de Android TV, lo maneja con un mando virtual (flechas, OK, Atrás, Inicio) y deja el resultado en las anotaciones de la ejecución y las capturas en el archivo adjunto.
- **En local**: `./gradlew assembleRelease` (el APK queda en `app/build/outputs/apk/release/`).

## Notas técnicas

- Kotlin + Jetpack Compose, sin librerías de terceros ni TV Material: menos peso y menos cosas que puedan romperse.
- Se muestran las apps con categoría de TV y también las de móvil instaladas a mano.
- El APK se firma con una clave de pruebas **pública** incluida en el repositorio (`app/luzlinis.keystore`). Sirve para instalar y actualizar en tu TV; no vale para Google Play.

## Ideas para más adelante

- Imagen de fondo propia
- Fila de favoritos
- Ordenar las apps a mano
