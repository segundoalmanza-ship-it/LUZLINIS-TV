#!/usr/bin/env bash
# Prepara «apps de relleno» para probar la pantalla de inicio con muchas aplicaciones, como en una TV de verdad:
# paquetes vacíos (sin código) que solo tienen un nombre («Prueba 01»…) y una entrada en el menú de apps de la TV,
# firmados con la clave de pruebas del repositorio (la misma de la app). Se instalan en el emulador solo mientras dura esa prueba.
# Uso (desde la raíz del repositorio): preparar-apps-relleno.sh [cantidad] [carpeta-de-salida]
set -euo pipefail

cantidad="${1:-40}"
salida="${2:-relleno}"
sdk="${ANDROID_HOME:-${ANDROID_SDK_ROOT:-/usr/local/lib/android/sdk}}"
version_bt=$(ls "$sdk/build-tools" 2> /dev/null | grep -E '^[0-9]+\.[0-9]+\.[0-9]+$' | sort -V | tail -n 1 || true)
version_pl=$(ls "$sdk/platforms" 2> /dev/null | grep -E '^android-[0-9]+$' | sort -V | tail -n 1 || true)
if [ -z "$version_bt" ] || [ -z "$version_pl" ]; then
  echo "No encuentro las herramientas de Android (build-tools o plataforma) en $sdk"
  exit 1
fi
bt="$sdk/build-tools/$version_bt"
jar="$sdk/platforms/$version_pl/android.jar"
echo "build-tools $version_bt · plataforma $version_pl · $cantidad apps en $salida/"
for herramienta in "$bt/aapt2" "$bt/apksigner" "$jar" app/luzlinis.keystore; do
  [ -e "$herramienta" ] || { echo "Falta $herramienta"; exit 1; }
done

rm -rf "$salida"
mkdir -p "$salida/trabajo"
for n in $(seq -w 1 "$cantidad"); do
  d="$salida/trabajo/$n"
  mkdir -p "$d"
  cat > "$d/AndroidManifest.xml" << EOF
<?xml version="1.0" encoding="utf-8"?>
<manifest xmlns:android="http://schemas.android.com/apk/res/android"
    package="com.luzlinis.prueba.app$n">
    <application android:label="Prueba $n" android:hasCode="false">
        <activity android:name="com.luzlinis.prueba.Vacia" android:exported="true">
            <intent-filter>
                <action android:name="android.intent.action.MAIN" />
                <category android:name="android.intent.category.LAUNCHER" />
                <category android:name="android.intent.category.LEANBACK_LAUNCHER" />
            </intent-filter>
        </activity>
    </application>
</manifest>
EOF
  "$bt/aapt2" link -o "$d/sin-firmar.apk" --manifest "$d/AndroidManifest.xml" -I "$jar" \
    --min-sdk-version 21 --target-sdk-version 28 --version-code 1 --version-name 1.0
  "$bt/apksigner" sign --ks app/luzlinis.keystore --ks-pass pass:luzlinis --key-pass pass:luzlinis \
    --ks-key-alias luzlinis --out "$salida/relleno-$n.apk" "$d/sin-firmar.apk"
done

# Una de muestra, para el registro: nombre, paquete y que se anuncia en el menú de apps de la TV.
primera=$(ls "$salida"/relleno-*.apk | head -n 1)
"$bt/aapt2" dump badging "$primera" | grep -E "^(package|application:|launchable-activity|leanback-launchable-activity|sdkVersion|targetSdkVersion)" || true
"$bt/apksigner" verify --verbose "$primera" | head -n 4 || true
rm -rf "$salida/trabajo"
echo "Apps de relleno preparadas: $(ls "$salida"/relleno-*.apk | wc -l)"
du -sh "$salida" || true
