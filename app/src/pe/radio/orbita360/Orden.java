package pe.radio.orbita360;

/**
 * Cómo vienen las cuatro cámaras dentro de la imagen de la radio: una debajo de otra (lo normal) o una al lado de otra, cada una estirada a lo alto (pasó en el carro).
 * Se averigua mirando la imagen. Si vienen en filas, donde termina una y empieza la otra hay un corte recto muy marcado (4 veces más que lo de alrededor, también de noche). Si hay
 * imagen y ese corte no está, vienen en columnas: entre columnas no se nota el corte porque los bordes del lente son negros.
 */
final class Orden {
    static final int NO_SE = 0, FILAS = 1, COLUMNAS = 2;
    private Orden() { }

    /** Junta varias miradas: cambia solo si tres seguidas dicen lo mismo. Lo averiguado queda guardado para la próxima vez. */
    static final class Juez {
        private final Ajuste aj; private final String clave; private int ultima, veces;
        volatile int es;
        Juez(Ajuste a, String clave) { aj = a; this.clave = clave; es = a.num(clave) == 0 ? FILAS : a.num(clave); }
        /** Lo elegido a mano manda; si no, lo averiguado. */
        int vale() { int m = aj.num("orden_camaras"); return m == NO_SE ? es : m; }
        boolean seguro() { return veces >= 3; }
        void opina(int o) {
            if (o == NO_SE) return;
            veces = o == ultima ? veces + 1 : 1; ultima = o;
            if (veces >= 3 && o != es) { es = o; aj.poner(clave, o); Registro.anotar("las cámaras llegan en " + (o == FILAS ? "filas" : "columnas") + " (" + clave + ")"); }
        }
    }

    /** `g`: la imagen en grises, de w × h, con w y h divisibles entre 4. */
    static int mirar(byte[] g, int w, int h) {
        long s = 0, s2 = 0;
        for (byte b : g) { int v = b & 255; s += v; s2 += v * v; }
        double m = (double) s / g.length, desvio = Math.sqrt(Math.max(0, (double) s2 / g.length - m * m));
        if (desvio < 7) return NO_SE;   // sin señal, o todo oscuro
        float f = corte(g, w, h, true);
        return f > 2.4f ? FILAS : f < 1.6f ? COLUMNAS : NO_SE;
    }

    /** Cuánto más brusco es el cambio en los tres cortes que en las líneas de cerca. 1 = nada especial. */
    static float corte(byte[] g, int w, int h, boolean filas) {
        int n = filas ? h : w, m = filas ? w : h;
        float suma = 0;
        for (int k = 1; k < 4; k++) {
            int en = n * k / 4;
            float mejor = 0, resto = 0; int cuantos = 0;
            for (int i = en - n / 12; i <= en + n / 12; i++) {
                long d = 0;
                for (int j = 0; j < m; j++) { int a = filas ? (i - 1) * w + j : j * w + i - 1, b = filas ? i * w + j : j * w + i; d += Math.abs((g[a] & 255) - (g[b] & 255)); }
                float v = (float) d / m;
                if (Math.abs(i - en) <= 1) mejor = Math.max(mejor, v); else if (Math.abs(i - en) > 2) { resto += v; cuantos++; }
            }
            suma += Math.min(12, (mejor + .4f) / (resto / cuantos + .4f));
        }
        return suma / 3;
    }
}
