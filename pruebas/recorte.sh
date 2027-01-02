#!/bin/bash
# El recorte cuadrado de Cam, sin emulador. Con «-o carpeta foto…» deja las fotos recortadas.
set -e; cd "$(dirname "$0")/.."; J="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}/bin"; T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
"$J/javac" -encoding UTF-8 -d "$T" app/src/pe/radio/orbita360/Recorte.java pruebas/RecortePrueba.java && "$J/java" -cp "$T" pe.radio.orbita360.RecortePrueba "$@"
