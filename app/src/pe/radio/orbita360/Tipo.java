package pe.radio.orbita360;

/**
 * Qué cámaras hay conectadas en el puerto de las cuatro. La radio no lo detecta: lo elige la persona (ajuste `tipo_camara`, menú → Ajustes → Tipo de cámara) y queda guardado.
 * En 720p el controlador entrega las cuatro juntas, apiladas, y hay 360. En 1080p solo sabe entregar una por vez: se ve la cámara elegida, y no hay vista desde arriba, 3D ni grabación (ver CLAUDE.md, «cuatro cámaras de 1080p»).
 */
final class Tipo {
    static final String[] MODO = {"720p_25fps", "720p_30fps", "tvi_720p_25fps", "tvi_720p_30fps", "1080p_25fps", "1080p_30fps", "tvi_1080p_25fps", "tvi_1080p_30fps"};
    static final String[] NOMBRE = {"720p AHD a 25 · recomendado, con 360", "720p AHD a 30 · con 360", "720p TVI a 25 · con 360", "720p TVI a 30 · con 360",
            "1080p AHD a 25 · recomendado en 1080p, sin 360", "1080p AHD a 30 · sin 360", "1080p TVI a 25 · sin 360", "1080p TVI a 30 · sin 360"};
    final int cual; final String modo; final int ancho, alto;
    /** Las cuatro a la vez. */
    final boolean juntas;

    Tipo(int i) { cual = i < 0 || i >= MODO.length ? 0 : i; modo = MODO[cual]; juntas = cual < 4; ancho = juntas ? Calibracion.W : 1920; alto = juntas ? Calibracion.H * 4 : 1080; }
    static Tipo de(Ajuste a) { return new Tipo(a.num("tipo_camara")); }
    /** Lo que hay que pedirle al chip: 4 = las cuatro; si no, el número de entrada, que sigue el orden en que llegan apiladas. */
    String canal(int camara) { return juntas ? "4" : "" + Calibracion.FRANJA[camara]; }
}
