package pe.radio.orbita360;

/** La imagen cuadrada de Cam (pedido del dueño). El ojo de pez deja negro a los lados: se toma el cuadrado del centro del lente, todo el alto. Sin nada de Android: pruebas/recorte.sh. */
final class Recorte {
    /** El círculo no está justo al medio: en la imagen de 1920 va de la columna 250 a la 1610, o sea 30 a la izquierda (foto real de la entrada 2, 17-11-2026). */
    private static final int CORRIDO = 30;
    private Recorte() { }
    /** Desde qué columna y cuántas. El ancho va en múltiplos de 16, como pide el codificador: 1088 × 1080, a la vista un cuadrado. */
    static int[] cuadrado(int w, int al) {
        int aw = Math.min(w, (al + 15) / 16 * 16);
        return new int[]{Math.max(0, Math.min(w - aw, (w - aw) / 2 - CORRIDO * w / 1920)) & ~1, aw};
    }
}
