#!/bin/bash
# Prueba las reglas de la cámara en la computadora, sin emulador.
set -e; cd "$(dirname "$0")/.."; J="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}/bin"; T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
"$J/javac" -encoding UTF-8 -d "$T" app/src/pe/radio/orbita360/{Reglas,Vistas}.java pruebas/ReglasPrueba.java && "$J/java" -cp "$T" pe.radio.orbita360.ReglasPrueba
