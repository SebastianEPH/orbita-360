# Órbita 360

Cámara 360 para autorradios Android con cuatro cámaras: las une en una vista desde arriba y en 3D alrededor del carro, graba todo el tiempo y se abre sola al poner reversa.

Está en beta: todavía no se ha probado en una radio.

## Qué hace

- Las mismas vistas y botones que la app de fábrica: cada cámara con y sin curva, costados, llantas, ancho del carro, desde arriba, panorámica y 3D. Volver a tocar un botón cambia de vista.
- Guías que doblan con el timón, sensores de distancia, puertas y luces sobre el carro 3D.
- Se abre sola con la reversa, las direccionales, las luces de emergencia, una puerta o algo cerca, y devuelve la app que estaba.
- Graba las cuatro cámaras sin cortes entre videos, en el USB o en la radio. Borra lo más viejo cuando falta espacio y protege el video si hay un golpe.
- Se calibra en la computadora: la app usa esos números tal cual.
- Busca actualizaciones desde el engranaje.

## Cómo está hecha

Android nativo en Java 8, con Views, Canvas y OpenGL ES 3.0. Sin librerías ni Gradle. Necesita Android 8 o más nuevo.

```bash
app/build.sh        # Orbita360.apk
```

## Verla en el navegador

```bash
npm install
npm run vista       # http://localhost:4360
```

Corre la app real en un emulador de Android 10 y la muestra en la página. Los botones de afuera hacen de carro. Hace falta el SDK de Android con la imagen `system-images;android-29;google_apis;arm64-v8a`.

Las fotos de las cámaras no están aquí. `vista/local.json` dice dónde encontrarlas:

```json
{ "calibrador": "../carpeta-del-calibrador", "exports": ["copias"], "inicial": "copias/la-primera" }
```

## Calibración

Copiar `calibracion.json` a la carpeta `Orbita360` del USB y, en la app, Engranaje, Calibración, Traer del USB. El archivo lleva las medidas del carro, la curva del lente y la posición y el giro de cada cámara.

## El carro

Viene de `rav4-model`, un repositorio aparte. `npm run modelo` trae la última versión y rehace `app/assets/carro.bin`.
