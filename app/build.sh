#!/bin/bash
# Compila Órbita 360 sin Gradle (aapt2 + javac + d8).
#   app/build.sh                → Orbita360.apk, la app para la radio (src + prod)
#   VISTA=1 app/build.sh        → app/build/Orbita360Vista.apk, la misma app pero con una foto en lugar de la cámara (src + vista). No se entrega
# VERSION_CODE, VERSION_NAME y LLAVE (archivo de firma) se toman del entorno.
set -e
cd "$(dirname "$0")"
export JAVA_HOME="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}"; export PATH="$JAVA_HOME/bin:$PATH"
SDK="${ANDROID_SDK_ROOT:-${ANDROID_HOME:-/opt/homebrew/share/android-commandlinetools}}"
BT="$SDK/build-tools/34.0.0"; [ -d "$BT" ] || BT="$(ls -d "$SDK"/build-tools/* | sort -V | tail -1)"
JAR="$SDK/platforms/android-33/android.jar"; [ -f "$JAR" ] || JAR="$(ls "$SDK"/platforms/*/android.jar | sort -V | tail -1)"
LLAVE="${LLAVE:-../llave.keystore}"
[ -f "$LLAVE" ] || keytool -genkeypair -keystore "$LLAVE" -storepass android -keypass android -alias orbita -keyalg RSA -keysize 2048 -validity 10950 -dname "CN=Orbita 360" 2>/dev/null
if [ -n "$VISTA" ]; then VAR=vista APK=build/Orbita360Vista.apk; else VAR=prod APK=../Orbita360.apk; fi
rm -rf build/tmp && mkdir -p build/tmp/clases build/tmp/dex
"$BT/aapt2" compile --dir res -o build/tmp/res.zip
"$BT/aapt2" link -I "$JAR" -A assets --manifest AndroidManifest.xml --java build/tmp/gen --min-sdk-version 26 --target-sdk-version 28 \
    --version-code "${VERSION_CODE:-1}" --version-name "${VERSION_NAME:-0.1-beta}" -o build/tmp/base.apk build/tmp/res.zip
javac -nowarn -Xlint:-options -encoding UTF-8 -source 8 -target 8 -bootclasspath "$JAR:$BT/core-lambda-stubs.jar" -d build/tmp/clases $(find src "$VAR" build/tmp/gen -name '*.java')
"$BT/d8" --release --min-api 26 --lib "$JAR" --output build/tmp/dex $(find build/tmp/clases -name '*.class')
(cd build/tmp/dex && zip -q ../base.apk classes.dex)
"$BT/zipalign" -f 4 build/tmp/base.apk build/tmp/alineado.apk
"$BT/apksigner" sign --ks "$LLAVE" --ks-pass pass:android --out "$APK" build/tmp/alineado.apk
echo "APK listo: $(cd "$(dirname "$APK")" && pwd)/$(basename "$APK")"
