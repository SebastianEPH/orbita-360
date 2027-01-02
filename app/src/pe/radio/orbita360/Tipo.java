package pe.radio.orbita360;

/**
 * Qué cámaras hay conectadas en el puerto de las cuatro. La radio no lo detecta: lo elige la persona (ajuste `tipo_camara`, menú → Ajustes → Tipo de cámara) y queda guardado.
 * En 720p el controlador entrega las cuatro juntas, apiladas, y hay 360. En 1080p solo sabe entregar una por vez: se ve la cámara elegida, y no hay vista desde arriba, 3D ni grabación (ver CLAUDE.md, «cuatro cámaras de 1080p»).
 */
final class Tipo {
    static final String[] MODO = {"720p_25fps", "720p_30fps", "tvi_720p_25fps", "tvi_720p_30fps", "1080p_25fps", "1080p_30fps", "tvi_1080p_25fps", "tvi_1080p_30fps"};
    static final String[] NOMBRE = {"720p AHD a 25 · recomendado, con 360", "720p AHD a 30 · con 360", "720p TVI a 25 · con 360", "720p TVI a 30 · con 360",
            "1080p AHD a 25 · recomendado en 1080p, sin 360", "1080p AHD a 30 · sin 360", "1080p TVI a 25 · sin 360", "1080p TVI a 30 · sin 360"};
    /** Las cuatro de 1080p juntas: solo con el driver de prueba puesto ({@link PruebaCamara}), que se va al reiniciar la radio. No sale en la lista. */
    static final int CUATRO_1080 = 8;
    final int cual; final String modo; final int ancho, alto;
    /** Ajustes del driver de prueba: tamaño y registros. */
    final String tam, reg;
    /** Las cuatro a la vez. */
    final boolean juntas;

    Tipo(int i) { this(i, "", ""); }
    private Tipo(int i, String tam, String reg) {
        cual = i < 0 || i > MODO.length ? 0 : i; this.tam = tam; this.reg = reg;
        boolean prueba = cual == CUATRO_1080;
        modo = prueba ? "1080p_25fps" : MODO[cual]; juntas = cual < 4 || prueba;
        ancho = juntas && !prueba ? Calibracion.W : 1920; alto = prueba ? Integer.parseInt(tam.substring(tam.indexOf('x') + 1)) : juntas ? Calibracion.H * 4 : 1080;
    }
    static Tipo de(Ajuste a) { int i = a.num("tipo_camara"); return i == CUATRO_1080 ? new Tipo(i, a.p.getString("cuatro_tam", "1920x4320"), a.p.getString("cuatro_reg", "-")) : new Tipo(i); }
    String nombre() { return cual == CUATRO_1080 ? "1080p, las 4 juntas (driver de prueba, hasta reiniciar la radio)" : NOMBRE[cual]; }
    /** ¿La radio ofrece ahora ese tamaño? El driver de prueba agrega los de cuatro cámaras de 1080p. */
    static boolean ofrece(android.content.Context c, int w, int h) {
        try { for (android.util.Size s : ((android.hardware.camera2.CameraManager) c.getSystemService(android.content.Context.CAMERA_SERVICE)).getCameraCharacteristics("1").get(android.hardware.camera2.CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP).getOutputSizes(android.graphics.ImageFormat.YUV_420_888)) if (s.getWidth() == w && s.getHeight() == h) return true; } catch (Exception e) { }
        return false;
    }
    /** Lo que hay que pedirle al chip: 4 = las cuatro; si no, el número de entrada, que sigue el orden en que llegan apiladas. */
    String canal(int camara) { return juntas ? "4" : "" + Calibracion.FRANJA[camara]; }
}
