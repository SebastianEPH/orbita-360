# Órbita 360 — contexto

App de cámara 360 propia para la autorradio del dueño (NWD K4811, Unisoc UIS8581A, Android 10, 1280×800). Reemplaza a `com.ivicar.avm`. Textos y commits en **español**.

## Reglas
- **Repositorio público**: nunca subir fotos de las cámaras (son de la casa del dueño), capturas donde se vean, `calibracion.json`, archivos de la radio (`360Car*`, `frame_*`, `.brp`), `vista/local.json` ni la clave de firma. Tampoco recursos del APK original.
- Commits a nombre del dueño, sin coautores ni menciones a IA; push después de cada uno.
- **Todavía no publicar APK** (pedido del 31-12-2026): primero el dueño aprueba cómo se ve en la web.
- Java 8 puro, sin librerías, sin Gradle, interfaz por código. WebView y Flutter ya se probaron en la radio y van lentos.
- Nunca afirmar que algo funciona en la radio sin que el dueño lo confirme.
- **Nada de demo en `app/src` ni `app/prod`**: lo de la vista previa va en `app/vista`.

## Mapa
| Ruta | Qué es |
|---|---|
| `app/src` | La app. `Servicio` (cámara, grabación, avisos del carro), `Principal` (pantalla), `Escena` (OpenGL), `Carro`, `Calibracion`, `Vistas`, `Barra`, `Iconos`, `Menu`, `Grabaciones`, `Grabador` + `Ts`, `Almacen`, `Ajuste`, `Act` |
| `app/prod` / `app/vista` | `Camara` y `Codificador`: los reales y los de la vista previa (una foto en lugar de la cámara). Es lo único distinto |
| `auto3d` | Exportador del carro (copia del de `rav4-launcher`): `rav4-model` → `app/assets/carro.bin` |
| `vista` | Página con la app en vivo y los botones del carro |

## Dos formas de usarla
- **Dentro de Órbita Lite** (`../rav4-launcher`), que es como la usa el dueño: el launcher compila este código y dibuja `Escena` en su propia pantalla 3D, con su carro (`Escena.Coche`) y encima `Vista360`.
- **Sola**: `Principal` + `EscenaVista` + `Carro`. Los cambios de `Escena`, `Vista360` y `Servicio` afectan a las dos: probar las dos.
- `Registro` guarda registro.txt para revisar lo que pasa en la radio.

## Cómo funciona
- **Mundo**: metros, centro del carro en el piso, x derecha, y adelante, z arriba. El carro 3D usa x adelante, y arriba, z derecha.
- **Imagen de la radio**: una sola de 1280×2880, apiladas trasera, izquierda, derecha, delantera (`Calibracion.FRANJA`). Cámara con id `1`, la misma que abre la original.
- **Unión**: al cargar la calibración se calcula una vez, para cada punto de la malla, su lugar en la foto y cuánto pone cada cámara (mezcla en diagonal en las esquinas). Cada cuadro solo dibuja.
- **Debajo del carro** (pedido del dueño): nada de rectángulo negro ni sombra. `Escena.relleno` continúa el piso de afuera reflejándolo en el borde; es un relleno, no lo que hay debajo.
- **calibracion.json** lo genera `auto/orbita.py` en `../config-360-rav4` a partir de los 32 puntos. La app no recalcula nada: así lo que se ve al calibrar es lo que se ve en la radio.
- **Avisos del carro**: `com.percherry.roundadas.LOOK_AROUND_360_CAN[_DataEvent]` con textos JSON (`gear_box`, `light`, `double_flash`, `speed`, `steering_wheel`, `door`, `radar`) y `com.nwd.action.ACTION_MCU_STATE_CHANGE` (contacto). Sacados del APK original.
- **Iconos**: se leen del APK original instalado en la radio (`getResourcesForApplication`); si no está, `Iconos` los dibuja. No copiar los originales aquí.
- **Grabación** (pedido del dueño): un video por cámara, los cuatro con los mismos cuadros. Cada tramo es una carpeta `video/<fecha>/<hora>/` con `adelante.ts`, `atras.ts`, `izquierda.ts`, `derecha.ts` y la `calibracion.json`
  del momento; protegido = `_protegido` al final del nombre. `Grabador` recibe la imagen por el procesador (`ImageReader`) para no cargar la tarjeta gráfica, y empieza 20 s después de encender (`espera_grabar`). Tres fallos y se deja.
- **Reproducción**: `Reproductor` (un solo reloj para los cuatro) + `Escena.videos`: 4 cámaras, de a una, desde arriba o en 3D girando con el dedo, armado en el momento con la calibración de la carpeta.
  Las texturas se crean al dibujar el primer cuadro: si se crean antes, las cuatro quedan con el número 0 y muestran la misma cámara.
- El codificador del emulador mezcla basura de la pantalla en los videos: no sirve para juzgar la imagen grabada (cada archivo alterna al azar las cuatro cámaras y trozos de pantalla). Por eso ahí no se graba (`Camara.GRABA`); para probar el reproductor, poner videos hechos con ffmpeg en `…/files/video/<fecha>/<hora>/`.

## Vista previa
`npm run vista` → http://localhost:4360. Emulador propio (`orbita360`, puerto 5582), aparte del del launcher (5554): no apagar ese. Con `-gpu host` va a 60 cuadros por segundo.
El codificador de ese emulador está roto (falla hasta `screenrecord`) y por eso la vista previa le pasa los cuadros por memoria, a 480×1080; a veces sale un cuadro malo o se reinicia solo.

## Convivir con la app original (sin desactivarla)
La original (`com.ivicar.avm`) toma la cámara al arrancar y la reclama a los 3 s si se la quitan: en la radio se la peleaban cada 6 s, cortando imagen y videos. `Camara.pedirla` le manda solo a ella `com.nwd.ACTION_BACKGROUND_TASK_FINISH`
(`extra_sleep_wake_reason` = 2): la cierra **sin reclamarla** hasta el próximo encendido. Solo hace caso si en ese momento la tiene abierta; por eso, si nos la quita, se espera 1 a 3 s antes de pedírsela otra vez.
Probado en el emulador con una app que la imita; falta en la radio. Para volver a la original: quitarle a Órbita el permiso de cámara y reiniciar.

## Cámaras en filas o en columnas
En el carro (01-01-2027) la imagen de 1280×2880 no llegó como en `frame_0` (cuatro filas de 1280×720) sino en **cuatro columnas** de 320×2880, cada cámara estirada a lo alto. **No se sabe por qué**: la original pide
lo mismo y ya se estaban pidiendo las dos salidas (pantalla y procesador). El modo lo eligen `persist.vendor.sensor.front.channel` (4) y `.mode` (`720p_25fps`), que una app normal no puede escribir; se anotan en registro.txt.
- `Orden` mira la imagen y decide solo; se guarda aparte para la pantalla (`orden_pantalla`) y para el video (`orden_video`). A mano: Menú → Radio → «Cómo llegan las cámaras».
- En columnas cada cámara trae 320 puntos de ancho: se acomoda, pero con menos detalle. Lo ideal es lograr que llegue en filas.
- El orden de las columnas (trasera, izquierda, derecha, delantera) es una suposición. Se confirma con `muestra_camaras.jpg`, la imagen tal como llega, una por encendido, junto a los videos.
- Para probar: crear `…/files/vista/columnas` en el emulador y reiniciar la app.

## Por confirmar en la radio: ¿la cámara es 16:9 o 4:3?
**Lo que dice el dueño** (31-12-2026): en la app original, con la cámara izquierda o derecha en vivo y todo el zoom quitado, y también en lo grabado, la imagen **no** se ve 16:9 sino casi cuadrada (4:3 o 3:4). Cree que la imagen real de la cámara es así.

**Lo que se sabe:**
- El 1280×720 por cámara sale de `frame_0`, el archivo que exporta la radio: 5.529.600 bytes = NV21 de 1280×2880 con las cuatro apiladas. La app original pide ese mismo tamaño (`WIDTH × HEIGHT*4`).
- ¿Será una 4:3 estirada a lo ancho? Se reajustó la calibración suponiendo distintas proporciones, con los 32 puntos de `nuevofinish360` y todas las tablas de lente de 720p: sin estirar, error de 2,02 px; 4:3 estirada a 16:9, 4,15 px;
  dejándola libre sale 1,03 (casi sin estirar). Es decir, en ese archivo **no parece estirada**.
- No se sabe: qué forma tiene el sensor, si la radio recorta arriba y abajo antes de entregar la imagen, ni cómo la acomoda la app original al mostrarla (su recuadro es casi cuadrado: puede recortar o estirar).

- **Dato de la radio (01-01-2027, registro.txt)**: la cámara `1` dice tener un sensor de 1280×2880, o sea 4 × 1280×720. También ofrece 1280×960, 1600×1200 y otros, pero es la misma lista genérica de la cámara `0`:
  no prueba que exista una imagen más alta por cámara. Sigue faltando comparar con una foto de la app original.

- **El controlador de la cámara en el firmware** (`libsensor_tp2815.so`, `libsensor_tp9950_front.so`) solo tiene modos 720p y 1080p (más PAL y NTSC): lo que llega es 16:9, no hay un modo 3:4 que pedir. Si el sensor fuera más alto, la cámara ya lo aplasta antes.
- **Menú → Cada cámara → «Forma de la imagen»** (`forma`: 16:9, 4:3, 3:4): solo cambia cómo se muestra cada cámara, con sus guías. No toca la calibración, la vista de arriba ni los videos.

**Cómo confirmarlo en la radio:**
1. Foto o captura de la app original, cámara izquierda con todo el zoom quitado, y un video grabado por ella (`ivicar/video/…/*.ts`). Comparar con `frame_0` qué se ve de más arriba y abajo.
2. Anotar los tamaños que ofrece la cámara `1` (`SCALER_STREAM_CONFIGURATION_MAP`, `SENSOR_INFO_ACTIVE_ARRAY_SIZE`), por si hay uno más alto que 720 por cámara.

**Si resulta 4:3**: cambiar `Calibracion.W/H`, el tamaño que se pide en `Servicio.nuevaImagen`, el grabador y `Escena.cruda`, y **volver a calibrar**. Hasta entonces se deja como está.

## Falta
- Probar en la radio: que abra la cámara, el codificador a 1280×2880, la fluidez, y que lleguen los avisos de reversa, timón y sensores. **La original tiene la cámara tomada desde que arranca**: habrá que desactivarla, y no pueden estar las dos.
- Medidas reales: 2,66 m entre ejes y 0,98 m de voladizo trasero son de ficha, no medidas. La relación del timón (14,8) y su sentido tampoco están confirmados.
- Igualar brillo y color entre cámaras, ver debajo del carro y vigilancia estacionado (la original los tiene).
- Botón en el calibrador web para sacar `calibracion.json` directo.
- Las copias nuevas de la clave de firma: si se pierde `llave.keystore`, las actualizaciones no se instalan encima.
