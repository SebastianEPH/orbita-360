package pe.radio.orbita360;

/** Dónde termina la imagen del ojo de pez y empieza el negro de los lados. Sin nada de Android: se prueba con pruebas/recorte.sh. */
final class Recorte {
    /** Un punto con más luz que esto es imagen; el negro de la cámara llega hasta unos 30, y un reflejo del sol en el lente, a unos 60. */
    static final int CLARO = 75;
    private Recorte() { }
    /**
     * `luz`: qué parte de cada columna (una cada 8 puntos) tiene luz, en %. Devuelve desde qué columna y cuántas: nunca menos que un cuadrado, en múltiplos de 16 como pide el codificador.
     * El lente está centrado: manda el lado donde la imagen llega más lejos del centro y el otro se corta igual. Así un lado oscuro de la escena no se toma por borde.
     */
    static int[] decidir(int[] luz, int w, int al) {
        int n = luz.length, medio = Math.min(w, al) / 2;
        for (int x = 0; x < n; x++) if (luz[x] >= 4) medio = Math.max(medio, Math.max(w / 2 - x * 8, (x + 1) * 8 - w / 2));
        int aw = Math.min(w, (medio * 2 + 15) / 16 * 16);
        return new int[]{(w - aw) / 2 & ~1, aw};
    }
    /** Cuántas columnas tienen luz, en %: con muy pocas es de noche y no se decide nada. */
    static int conLuz(int[] luz) { int k = 0; for (int x : luz) if (x >= 4) k++; return k * 100 / luz.length; }
}
