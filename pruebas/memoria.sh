#!/bin/bash
# Dónde se guardan los videos y cuál es el más viejo, sin emulador.
set -e; cd "$(dirname "$0")/.."; J="${JAVA_HOME:-/opt/homebrew/opt/openjdk@17}/bin"; T=$(mktemp -d); trap 'rm -rf "$T"' EXIT
"$J/javac" -encoding UTF-8 -d "$T" app/src/pe/radio/orbita360/Memoria.java pruebas/MemoriaPrueba.java && "$J/java" -cp "$T" pe.radio.orbita360.MemoriaPrueba
