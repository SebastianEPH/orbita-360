package pe.radio.orbita360;

import java.util.Arrays;

/**
 * De qué tono va lo que ninguna cámara alcanza a ver en 3D: blanco, gris claro, gris oscuro o negro, según la luz que ven las cámaras (pedido del dueño: solo esos cuatro).
 * Se usa el valor del medio de las cuatro imágenes enteras y no el promedio: un poste, un faro o el foco de un patio no lo mueven. Medido con fotos del carro: 130 de día, 96 al atardecer, 82 de noche con un foco encendido.
 * Sin Android, para probarlo en la computadora: pruebas/luz.sh.
 */
final class Luz {
    static final int NEGRO = 0, OSCURO = 1, CLARO = 2, BLANCO = 3;
    static final String[] NOMBRE = {"negro", "gris oscuro", "gris claro", "blanco"};
    private static final float[] GRIS = {.02f, .22f, .68f, .99f};
    /** Desde cuánta luz empieza cada tono, y cuánto hay que pasarse para cambiar: así no va y viene en el borde. */
    private static final int[] DESDE = {0, 72, 98, 118};
    private static final int MARGEN = 5;
    /** Cuántas medidas seguidas (dos por segundo) tienen que pedir el cambio: la sombra de un puente o un carro que pasa no cuentan. */
    private static final int SEGUIDAS = 2;

    int tono = -1, medida;
    float gris;
    private int veces;

    /** Empieza de cero: la próxima medida se pone al instante. */
    void olvidar() { tono = -1; veces = 0; }

    private static int de(int luz) { int t = 0; for (int i = 1; i < DESDE.length; i++) if (luz >= DESDE[i]) t = i; return t; }

    /** `luz`: de 0 a 255. Devuelve si cambió el tono. */
    boolean medir(int luz) {
        medida = luz;
        if (tono < 0) { tono = de(luz); gris = GRIS[tono]; return true; }
        int t = de(luz);
        if (t > tono) t = Math.max(tono, de(luz - MARGEN)); else if (t < tono) t = Math.min(tono, de(luz + MARGEN));
        if (t == tono) { veces = 0; return false; }
        if (++veces < SEGUIDAS) return false;
        veces = 0; tono = t;
        return true;
    }

    /** Se acerca de a poco: unos 2 segundos. Devuelve si todavía se mueve. */
    boolean mover(float dt) {
        if (tono < 0 || gris == GRIS[tono]) return false;
        float d = GRIS[tono] - gris;
        gris = Math.abs(d) < .004f ? GRIS[tono] : gris + d * (1 - (float) Math.exp(-dt * 1.8f));
        return true;
    }

    /** El valor del medio de una imagen RGBA. */
    static int delMedio(byte[] rgba) {
        int[] v = new int[rgba.length / 4];
        for (int i = 0; i < v.length; i++) v[i] = ((rgba[i * 4] & 255) * 77 + (rgba[i * 4 + 1] & 255) * 150 + (rgba[i * 4 + 2] & 255) * 29) >> 8;
        Arrays.sort(v);
        return v[v.length / 2];
    }
}
