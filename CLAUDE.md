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
- **Debajo del carro** (pedido del dueño): imagen real hasta el contorno, con las esquinas redondeadas (`Escena.ESQUINA`; un rectángulo se veía falso y tapaba piso que las cámaras sí ven); adentro, donde ninguna cámara ve, una sombra (`Escena.sombra`). Antes se reflejaba el piso y un gato salía con dos caras: **no volver a copiar imagen**. Pendiente: piso guardado mientras avanza.
- **Uniones y deformación** (opcionales en `calibracion.json`): `costuras` = {esquina: [ángulo, ancho]} (0 hacia el costado, 90 hacia adelante o atrás; sin eso, 45 y 22) y `deformacion` en cada cámara (17 × 10 puntos, en píxeles).
  Un objeto alto cerca de una esquina solo sale entero si la unión no lo cruza. `Calibracion.java` y `../config-360-rav4/auto/fotos.py` deben calcular lo mismo.
- **Carro en la imagen** (`tapado` en cada cámara, 65 × 37, opcional; `Calibracion.libre`): qué parte es parachoques, espejo, puerta o borde negro del lente. En las uniones ahí pone la imagen la cámara vecina, y si ninguna ve, cielo. Sale de los videos (`../config-360-rav4/auto/video/tapado.py`).
- **Cielo** en todas las vistas 3D, no solo «en su sitio»: antes la vista 3D del botón terminaba arriba en un borde negro dentado.
- **Vista 3D sin casas repetidas** (`lejania` en la calibración; `Calibracion.llevar`, `Lejos`): el tazón se dibuja donde siempre, pero cada punto levantado muestra lo que hay en esa dirección a la distancia real. Dos veces por segundo se compara una copia chica de las cámaras vecinas y cada esquina se acerca a la distancia en que las dos muestran lo mismo; el cambio es gradual (`pasoTazon`). Sin `lejania`, como antes. **Falta medir en la radio** cuánto cuesta (registro: «vista 3D, metros por esquina … cuentas en N ms»).
- **Vista 3D**: la pared del tazón que queda entre quien mira y el carro no se dibuja (pedido del dueño: le tapaba lo de adentro).
- **Modo test** (`Prueba`, ajuste `modo_test`, menú → Avanzado): botón «Guardar» en la cámara. Cada toque crea `OrbitaPruebas/<fecha_hora>/` en el USB: `pantalla.jpg` (lo que se veía), `foto_0001.jpg` (las 4 apiladas; `fotos.py` abre la carpeta tal cual),
  `camara_*.jpg`, `frame_0` sin pérdida, `calibracion.json`, `datos.json` (velocidad, palanca, puertas: los espejos llevan cámara) y 14 vistas ya unidas, 8 de ellas en 3D cada 45°. Con el carro andando o en reversa no recorre las vistas, para no cambiarle la pantalla
  a quien maneja; tocar la pantalla también corta el recorrido. Después deja lo que se estaba viendo.
- **Fotos para calibrar** (`Sesion`): una cada 2 a 30 s, al USB, en `OrbitaCalibracion/<fecha>/`. Toma la imagen del procesador; si no llega, la de la pantalla.
- **La calibración del USB se pone sola si su `fecha` es más nueva** (`Almacen.calibracionMasNueva`): la radio se quedó con la antigua y el tanque salía partido aunque en la vista previa no. Al cambiar la calibración, copiarla también a `Orbita360/` del USB.
- **calibracion.json** lo genera `auto/orbita.py` en `../config-360-rav4` a partir de los 32 puntos. La app no recalcula nada: así lo que se ve al calibrar es lo que se ve en la radio.
- **Avisos del carro**: `com.percherry.roundadas.LOOK_AROUND_360_CAN[_DataEvent]` con textos JSON (`gear_box`, `light`, `double_flash`, `speed`, `steering_wheel`, `door`, `radar`) y `com.nwd.action.ACTION_MCU_STATE_CHANGE` (contacto). Sacados del APK original.
- **Iconos**: se leen del APK original instalado en la radio (`getResourcesForApplication`); si no está, `Iconos` los dibuja. No copiar los originales aquí.
- **Grabación** (pedido del dueño): un video por cámara, los cuatro con los mismos cuadros. Cada tramo es una carpeta `video/<fecha>/<hora>/` con `adelante.ts`, `atras.ts`, `izquierda.ts`, `derecha.ts` y la `calibracion.json`
  del momento; protegido = `_protegido` al final del nombre. `Grabador` recibe la imagen por el procesador (`ImageReader`) para no cargar la tarjeta gráfica, y empieza 20 s después de encender (`espera_grabar`). Tres fallos y se deja.
- **Nunca escribir en la memoria desde el hilo que recibe la imagen** (error grave del 02-01-2027): el USB se queda a ratos de 1 a 4 s sin aceptar datos; el grabador esperaba, la cámara se quedaba sin dónde poner la imagen y se congelaban los videos **y la pantalla**, cada 5 a 25 s.
  Ahora `Grabador.disco` escribe, crea carpetas y mira el espacio en su hilo, con hasta 28 MB en espera. Al terminar cada video el registro dice cuántas demoras hubo. Probado en el emulador trabando la escritura 2,5 s cada 8: antes, cortes de 2,53 s; ahora, 0,07 s. Falta confirmarlo en el carro.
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

## La imagen NO se gira (error grave que ya pasó)
En el carro (01-01-2027) las cámaras salían acostadas, estiradas, con adelante por atrás e izquierda por derecha, y la calibración no calzaba. Causa: `SurfaceTexture.getTransformMatrix` trae el giro del sensor que declara
Android (90° en esta radio) y se estaba aplicando. La imagen en la memoria ya viene bien: 1280×2880, cuatro filas. **No aplicar nunca esa matriz a la cámara** (`Escena.st` es fija); en los videos sí, ahí solo trae el recorte.
La app original no la usa. El diagnóstico anterior («llegan en columnas») era falso y se quitó.
- **Cómo probarlo sin el carro**: la foto de la vista previa no pasa por Camera2 y no muestra este error. Hay que usar la cámara del emulador, que también declara 90°: `../config-360-rav4/emulador/preparar.sh` corre la app original
  (`emulator-5580`, cámara `1` con una imagen); instalando ahí `Orbita360.apk` se comparan las dos.

## Cómo muestra la app original cada cámara (medido corriéndola, 01-01-2027)
La imagen entera, estirada a lo alto hasta llenar el recuadro de 853×800, sin recortar. Por eso el dueño la ve 4:3. Es el modo de fábrica aquí también (`forma_camara` = 0); en el menú hay 4:3, 16:9 y recortada.

## Pantalla: decisiones del dueño
- Abajo a la derecha, la palanca (`Palanca`, P R N D S). **No volver a poner el mensaje «Mira siempre alrededor»**: le estorba.
- Arriba a la izquierda: grabando, solo el punto rojo; si no graba, «○ Grabación apagada» en su recuadro gris. No cambiar ese mensaje.
- Dentro del launcher, abajo a la izquierda va su fila de testigos (`Vista360.pie`) y desde ahí se abre la barra; el botón redondo solo sale en la app suelta. Con la barra abierta se ocultan la fila y la palanca; tocar la imagen la cierra.
- Arriba a la derecha, `Cambio`: botón grande semitransparente que pasa de un toque del 3D a la cámara de adelante y al revés (pedido del dueño: abrir la barra y elegir eran dos toques). De las demás cámaras lleva al 3D. La barra se queda.
- Barra: Adelante, Atrás, Izquierda, Derecha, Llantas, 3D, Foto y Ajustes, con su nombre. Las fotos de los botones llevan el gris oscuro del carro (`herramientas/iconos.html` + `recortar.py`) y **la barra casi no tiene fondo** (`Barra.FONDO`, 20 %, pedido del dueño: le tapaba la imagen). El carro se distingue por un halo claro y las letras, blancas, por su sombra. Rechazados: fondo oscuro (el carro se perdía) y una placa clara detrás de cada carro. El botón elegido va en blanco con letras oscuras, como la palanca (el azul no le convenció). No volver a ninguna de las dos. Un toque, una vista. Las demás vistas de la app original se quitaron porque no las usa.
- **Dos diseños para abrirla tocando el carro** (menú → Ajustes → «Al tocar el carro», ajuste `al_tocar`; de fábrica, 1: el dueño quiere que al tocarlo el carro no se mueva): 0 = el carro gira y se va al costado; 1 = el carro se queda como está y aparece el lugar en 3D (`Escena.desde` y `enSitio`, con la misma cámara que `Carro3D.camara`: si cambia una, cambiar la otra).
  Si la abre el carro, siempre la 0. Lo que ninguna cámara ve (`Escena.cielo`) va en blanco, gris claro, gris oscuro o negro según la luz que ven las cámaras (`Luz`, pruebas en `pruebas/luz.sh`; cada cambio queda en el registro para afinar los límites en la calle). Sin otros colores: pedido del dueño.
- Vistas 3D: nunca giran solas; manda el dedo (un dedo gira y sube, dos acercan). Solo la presentación al abrir da una vuelta, y se corta al tocar.

## Reglas: cuándo se abre y se cierra la cámara
**Todo está en `Reglas.java`** (pedido del dueño: en un solo lugar, para poder verlo). Sin Android; `Servicio.decidir` solo obedece. No repartir condiciones por otros archivos. Al cambiar una regla: actualizar el comentario de arriba del archivo,
agregar el caso a `pruebas/ReglasPrueba.java` y correr `pruebas/reglas.sh`. En la vista previa del launcher (lite.html → «Reglas») se ve cuál manda y por qué.
- **Maniobra** (salir de la cochera): empieza con la primera R y aguanta N, D, R las veces que haga falta. Termina en P **con el freno de mano puesto**, al poner el freno de mano estando ya en N, o al pasar de 15 km/h.
- **Si la abrió la persona, no se quita sola nunca** (pedido del dueño, 02-01-2027: se le iba en plena marcha por la regla de los 25 km/h): solo la quita ella, o apagar el carro. La reversa y las direccionales cambian la vista mientras duran y después vuelve la suya (`Pantalla.recordar` y `volver`).
  Si la abrió el carro, al pasar de 25 km/h en D se va.
- **Neutro no cambia nada** (pedido del dueño): pasar a N no abre, ni cierra, ni cambia la vista, aunque el freno de mano ya esté puesto (antes eso la cerraba al ir de R a D).

## Informe para revisar (pedido del dueño: con un botón, nunca solo)
`Informe`: carpeta `OrbitaInforme/<fecha>` en la raíz del primer USB donde se pueda escribir. Foto de las cámaras tal como llegan, una por cámara, una por vista, `frame_0`, registros, ajustes, calibración propia y la de la app original
(`/sdcard/3603D`), datos de la cámara y de la radio. En el launcher, `Camara360.informe` abre la cámara y saca las fotos de las vistas. Es lo primero que hay que pedir si algo se ve mal.

## 16:9 o 4:3 (cerrado el 01-01-2027, no volver a investigarlo)
- El dueño tenía razón en que **falta imagen arriba y abajo**: el círculo del lente mide unos 1200 puntos y llegan 720 de alto (60 %). Sale redondo, así que está recortada, no aplastada.
- **El corte no lo hace la radio.** El chip de entrada (TP2815, `libsensor_tp2815.so`) se programa para una señal de 1280×720 con 750 líneas en total (registros 0x17-0x1d: `00 19 D0 25 … 07 BC`; 1980×750 a 25 fps) y toma las 720 con imagen;
  las otras 30 son la pausa entre cuadros. Después no hay recorte: desde 0,0 hasta 1280×2880. El resto no viene en el cable: lo decide la electrónica de cada cámara.
- Con las 4 cámaras a la vez el controlador solo tiene 1280×2880 (HD). 1920×1080, NTSC y PAL existen solo para una cámara sola: por eso las Full HD no se detectan.
- **¿Cuatro cámaras de 1080p? El chip puede; el controlador de esta radio no lo trae** (leído en el firmware el 01-01-2027, sin probar en la radio). Son dos puertos con chips distintos: el RCA amarillo entra por un TP9950 (una cámara, con modos de 1080p) y el de las 4 cámaras por el TP2815.
  `libsensor_tp2815.so` programa el modo de cuatro canales con el enlace de 297M (`0x20=44 15=0d 25=04 26=03 27=09 29=02 14=44`), que el controlador público del chip (sunplus-plus1/linux, `tp2815.c`) llama «hasta 4×720p»; para 4×1080p hace falta el de 594M, que usa los mismos 4 carriles. En 1080p solo hay modo de una cámara.
  **«Probar una cámara»** (`PruebaCamara` + `ModoSensor`, menú → Avanzado; pedido del dueño, que tiene cuatro de 1080p guardadas): con una sola conectada recorre 4 entradas × 8 modos y guarda fotos y `resultado.txt` en `OrbitaPruebaCamara/` del USB. El modo se cambia con el aviso
  `com.nwd.action.ACTION_SET_SYSTEM_PROP` (lo atiende el sistema de la radio, sin permisos) y el controlador lo lee al abrir la cámara: no hace falta reiniciar. Son ajustes que sobreviven al reinicio: se anota lo que había y `Servicio` lo repone si la prueba se cortó. **Corrida en el carro**: la radio deja cambiar el modo, y las cámaras de 1080p del dueño son **AHD 1080p a 25**
  (a 30 sale corrida y en blanco y negro; TVI, en blanco y negro; en 720p, solo rayas). Dieron imagen las entradas 1, 3 y 4; en la 2 no había cámara.
  Que salga bien con una NO significa que sirvan las cuatro juntas.
  **Tipo de cámara** (`Tipo`, ajuste `tipo_camara`, menú → Avanzado): la radio no lo detecta, lo elige el dueño y queda guardado; de fábrica, 720p AHD a 25. En 720p, las cuatro juntas y 360. En 1080p se recibe **una por vez** (`Servicio.mirar` → `Camara.mirar` cierra, cambia la entrada y abre):
  sin vista desde arriba, 3D, llantas, guías, grabación ni calibración, y en espera queda lista la de atrás. Nunca se muestra una cámara con el nombre de otra (`Camara.recibe`). Por ahora el dueño usa las de 720p. Falta verlo en la radio, incluido qué entrada es cada cámara (se supone el orden de `FRANJA`).
  **Pedir canal 4 con 1080p no sirve** (leído en `libsensor_tp2815.so`): solo los modos AHD de 720p miran si el canal es 4; los de 1080p configuran siempre una cámara. No hace falta probarlo en el carro.
  Para las cuatro habría que cambiar dos archivos de 32 bits de vendor: `lib/libsensor_tp2815.so` (modo nuevo, 1920×4320) y `lib/hw/camera.sp9863a.so` (su lista de tamaños tiene 1280×2880 y no 1920×4320). Idea sin grabar particiones, sin probar: montarlos encima solo hasta reiniciar,
  con el `nwdcommand.cmd` de la radio (root desde el USB, ver `Radio_K4811_Mods/docs/HOW_IT_WORKS.md`).
  **Driver de prueba**: hecho, en `../config-360-rav4/driver1080` (botón «Las 4 en 1080p» de `PruebaCamara`; tipo de cámara 8, que se quita solo al reiniciar). Falta correrlo en la radio.
  Además `sprd_camera.ko` declara un máximo de 4672×3504 y cuatro de 1080p apiladas miden 1920×4320: no se sabe si es un límite real. Haría falta otro `libsensor` en la partición vendor (riesgo de dejar la radio sin arrancar).
- **Cámara de atrás por el RCA amarillo** (`PruebaAtras`, Avanzado → «Cámara de atrás»; pedido del dueño): las 4 en 1080p no se pudo, así que una de esas cámaras (AHD 1080p a 25) va sola a esa entrada: chip TP9950, cámara **0** de Android, independiente del TP2815.
  **La abre la app, sin señal de reversa** (el dueño no quiere depender del cable del LED; **estas cámaras van con 5 V, no con 12**, según comprobó el dueño: en el carro, del ACC con un convertidor de 12 a 5 V). El modo va en `persist.vendor.sensor.back.channel` (0 a 3) y `.mode`, que el controlador lee al abrir. Busca la imagen, cuenta cuadros junto con el 360, la muestra en vivo y repone todo.
  Recorre las 4 entradas del chip (también sirven los otros cables de video) y las lista con su foto; la persona elige una y la **deja por defecto** (prefs `prueba_atras`: `entrada`, `modo`, `defecto`; foto en `files/atras_defecto.jpg`). Por ahora solo la usa esa pantalla, no la vista «atrás».
  **Tomar captura** guarda en `OrbitaPruebaAtras/` del USB o, sin USB, de la memoria de la radio. En la radio la encontró en la entrada 2.
  Darle 12 V al cable de reversa no sirve para probarla: con la app 360 instalada, la de fábrica abre el 360. Lo siguiente es la vista «atrás» con esta cámara.
- **Cam** (`Cam` = pantalla, `CamAparte` = motor dentro de `Servicio`; pedido del dueño, para la cabina): la cámara aparte, con ícono propio en el launcher. Solo dos ajustes, **no agregar más**: permitirla (`cam_activa`, apagada de fábrica) y grabar (`cam_grabar`).
  Usa la entrada que se dejó por defecto en `PruebaAtras`; **de fábrica, la 2 en AHD 1080p a 25**, que es la que encontró el dueño en su radio (02-01-2027, `CamAparte.elegida`). Graba con el mismo `Grabador` (modo de una cámara), en la carpeta `cam/`; se ven en Grabaciones → Cam. Al faltar sitio se borra lo más viejo, sea de Cam o del 360.
  **Cuadrada** (`Recorte`, pedido del dueño): en vivo y en el video se toma el cuadrado del centro del lente, 1088×1080 desde la columna 386; fijo, no depende de la luz. Una vez por encendido deja `OrbitaCam/` (entera, recortada y datos). Pruebas: `pruebas/recorte.sh`. La búsqueda de entradas muestra la imagen entera.
  **El 360 manda**: si con Cam abierta las cuatro dejan de llegar, Cam se apaga sola (`vigilar`, `cam_choca`). Todo queda en `registro.txt` con «Cam ·».
  **Confirmado en la radio** (1.3.101.19): entrada 2, AHD 1080p a 25, con señal y a la vez que el puerto del 360: 75 y 73 cuadros en 3 s. El puerto del 360 estaba en 1080p de a una cámara: falta repetirlo con las cuatro de 720p y grabando.
- **Dónde y cuándo se graba** (360 y Cam igual; reglas del dueño, 02-01-2027):
  - `Memoria`: al encender, el USB si hay; si no, la radio. Si quitan el USB, se sigue en la radio a los 2,5 s. Si ponen uno mientras se graba en la radio, **no se corta**: se usa desde el próximo encendido. Pruebas: `pruebas/memoria.sh`.
  - Llena: se borra lo más viejo (`Almacen.hacerSitio`), nunca lo protegido ni lo que se está grabando, y **no se muestra ningún aviso de memoria llena**. Si el USB está lleno de otras cosas, pasa a la radio.
  - Los videos llevan un número al final (`_n000123`): la radio pierde la hora al quedarse sin corriente y vuelve al 17-11, así que la fecha no sirve para saber cuál es el más viejo.
  - No se graba con el contacto quitado, con la radio dormida (pantalla apagada y el carro quieto) ni tras 2 minutos en P (`espera_estacionado`); vuelve al salir de P. Sin adaptador OBD2 no se sabe la palanca: entonces graba mientras haya contacto.
- El 4:3 que ve en la app original es la forma en que ella la dibuja (ver arriba).

## Falta
- Probar en la radio: que abra la cámara, el codificador a 1280×2880, la fluidez, y que lleguen los avisos de reversa, timón y sensores. **La original tiene la cámara tomada desde que arranca**: habrá que desactivarla, y no pueden estar las dos.
- Medidas reales: 2,66 m entre ejes y 0,98 m de voladizo trasero son de ficha, no medidas. La relación del timón (14,8) y su sentido tampoco están confirmados.
- Igualar brillo y color entre cámaras, ver debajo del carro y vigilancia estacionado (la original los tiene).
- Botón en el calibrador web para sacar `calibracion.json` directo.
- Las copias nuevas de la clave de firma: si se pierde `llave.keystore`, las actualizaciones no se instalan encima.
