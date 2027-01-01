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

## Cómo funciona
- **Mundo**: metros, centro del carro en el piso, x derecha, y adelante, z arriba. El carro 3D usa x adelante, y arriba, z derecha.
- **Imagen de la radio**: una sola de 1280×2880, apiladas trasera, izquierda, derecha, delantera (`Calibracion.FRANJA`). Cámara con id `1`, la misma que abre la original.
- **Unión**: al cargar la calibración se calcula una vez, para cada punto de la malla, su lugar en la foto y cuánto pone cada cámara (mezcla en diagonal en las esquinas). Cada cuadro solo dibuja.
- **Debajo del carro** (pedido del dueño): nada de rectángulo negro ni sombra. `Escena.relleno` continúa el piso de afuera reflejándolo en el borde; es un relleno, no lo que hay debajo.
- **calibracion.json** lo genera `auto/orbita.py` en `../config-360-rav4` a partir de los 32 puntos. La app no recalcula nada: así lo que se ve al calibrar es lo que se ve en la radio.
- **Avisos del carro**: `com.percherry.roundadas.LOOK_AROUND_360_CAN[_DataEvent]` con textos JSON (`gear_box`, `light`, `double_flash`, `speed`, `steering_wheel`, `door`, `radar`) y `com.nwd.action.ACTION_MCU_STATE_CHANGE` (contacto). Sacados del APK original.
- **Iconos**: se leen del APK original instalado en la radio (`getResourcesForApplication`); si no está, `Iconos` los dibuja. No copiar los originales aquí.
- **Grabación**: un solo codificador que no se detiene; `Ts` escribe el archivo y el cambio de tramo ocurre en un cuadro clave. Si el codificador muere, `Servicio.rearmar` arma cámara y grabador de nuevo.

## Vista previa
`npm run vista` → http://localhost:4360. Emulador propio (`orbita360`, puerto 5582), aparte del del launcher (5554): no apagar ese. Con `-gpu host` va a 60 cuadros por segundo.
El codificador de ese emulador está roto (falla hasta `screenrecord`) y por eso la vista previa le pasa los cuadros por memoria, a 480×1080; a veces sale un cuadro malo o se reinicia solo.

## Falta
- Probar en la radio: que abra la cámara, el codificador a 1280×2880, la fluidez, y que lleguen los avisos de reversa, timón y sensores. **La original tiene la cámara tomada desde que arranca**: habrá que desactivarla, y no pueden estar las dos.
- Medidas reales: 2,66 m entre ejes y 0,98 m de voladizo trasero son de ficha, no medidas. La relación del timón (14,8) y su sentido tampoco están confirmados.
- Igualar brillo y color entre cámaras, ver debajo del carro y vigilancia estacionado (la original los tiene).
- Botón en el calibrador web para sacar `calibracion.json` directo.
- Las copias nuevas de la clave de firma: si se pierde `llave.keystore`, las actualizaciones no se instalan encima.
