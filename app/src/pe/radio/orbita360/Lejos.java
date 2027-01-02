package pe.radio.orbita360;

import java.util.Arrays;

/**
 * A QUÉ DISTANCIA ESTÁ LO QUE SE VE EN CADA ESQUINA. En la vista 3D dos cámaras vecinas ven la misma casa desde lugares distintos: si se dibuja más cerca de lo que está, sale dos veces.
 * Aquí se prueban varias distancias sobre una copia chica de la imagen y se elige aquella en la que las dos cámaras muestran lo mismo. Donde no se puede saber (pared lisa, cielo) vale la de la calibración.
 * Medido en un paseo (02-01-2027): las dos cámaras pasaban de estar separadas 19° a 3° con la distancia de la calibración, y a 1–2° con esta.
 * Sin Android: se prueba en la computadora.
 */
final class Lejos {
    /** Tamaño de la copia: las cuatro cámaras apiladas, a un cuarto. */
    static final int W = 320, H = 720;
    private static final int N = 14, ANCHO = 48, ALTO = 46;
    private static final float CERCA = 4.5f, LEJOS = 60, CLARO = .3f;
    private static final int[][] PAR = {{0, 2}, {0, 3}, {1, 2}, {1, 3}};   // del_izq, del_der, tra_izq, tra_der
    final Calibracion c;
    private final float[][][] mapa = new float[4 * N][2][];
    private final float[][] puntos = new float[4][N];
    private final int[] mudas = new int[4];
    /** 1 / distancia en cada esquina. */
    final float[] inv = new float[4];

    private static float inversa(int i) { return 1 / LEJOS + (1 / CERCA - 1 / LEJOS) * i / (N - 1); }

    Lejos(Calibracion c) {
        this.c = c;
        float[] o = new float[3];
        for (int e = 0; e < 4; e++) {
            inv[e] = 1 / c.lejania[e]; Arrays.fill(puntos[e], Float.NaN);
            for (int i = 0; i < N; i++) for (int l = 0; l < 2; l++) {
                float[] m = mapa[e * N + i][l] = new float[ANCHO * ALTO * 2];
                int k = PAR[e][l], n = 0;
                for (int y = 0; y < ALTO; y++) for (int x = 0; x < ANCHO; x++, n += 2) {
                    double a = Math.toRadians(Calibracion.RUMBO[e] + 12 - x * .5), b = Math.toRadians(16 - y * .5), t = 1 / inversa(i) / Math.cos(b);
                    if (b < -1e-4) t = Math.min(t, -Calibracion.OJO / Math.sin(b));
                    c.punto(k, (float) (-Math.sin(a) * Math.cos(b) * t), (float) (Math.cos(a) * Math.cos(b) * t), (float) (Math.sin(b) * t) + Calibracion.OJO, o);
                    float u = o[0] / 4 - .375f, v = o[1] / 4 - .375f;
                    if (o[2] * c.libre(k, o[0], o[1]) < .5f || u < 0 || u > W - 1.01f || v < 0 || v > H / 4 - 1.01f) m[n] = -1; else { m[n] = u; m[n + 1] = v + Calibracion.FRANJA[k] * (H / 4); }
                }
            }
        }
    }

    private final float[] a = new float[ANCHO * ALTO], b = new float[ANCHO * ALTO], sa = new float[ANCHO * ALTO], sb = new float[ANCHO * ALTO], tmp = new float[ANCHO * ALTO];
    private final boolean[] va = new boolean[ANCHO * ALTO], vb = new boolean[ANCHO * ALTO];

    private static void tomar(byte[] g, float[] m, float[] r, boolean[] v) {
        for (int i = 0; i < r.length; i++) {
            float x = m[2 * i], y = m[2 * i + 1];
            if (!(v[i] = x >= 0)) { r[i] = 0; continue; }
            int j = (int) x, k = (int) y, p = k * W + j; float f = x - j, h = y - k;
            r[i] = ((g[p] & 255) * (1 - f) + (g[p + 1] & 255) * f) * (1 - h) + ((g[p + W] & 255) * (1 - f) + (g[p + W + 1] & 255) * f) * h;
        }
    }
    /** Promedio de 13 × 13 alrededor de cada punto. */
    private void suave(float[] r, float[] s) {
        final int q = 6;
        for (int y = 0; y < ALTO; y++) for (int x = 0; x < ANCHO; x++) { float t = 0; for (int i = -q; i <= q; i++) t += r[y * ANCHO + Math.abs(x + i >= ANCHO ? 2 * ANCHO - 2 - x - i : x + i)]; tmp[y * ANCHO + x] = t / 13; }
        for (int y = 0; y < ALTO; y++) for (int x = 0; x < ANCHO; x++) { float t = 0; for (int i = -q; i <= q; i++) t += tmp[Math.abs(y + i >= ALTO ? 2 * ALTO - 2 - y - i : y + i) * ANCHO + x]; s[y * ANCHO + x] = t / 13; }
    }

    /** Cuánto se parecen las dos cámaras en la esquina `e` si todo estuviera a la distancia `i`. NaN = no se sabe. */
    float parecido(byte[] g, int e, int i) {
        float[][] m = mapa[e * N + i];
        tomar(g, m[0], a, va); tomar(g, m[1], b, vb);
        int n = 0; for (int p = 0; p < a.length; p++) if (va[p] && vb[p]) n++;
        if (n < a.length / 2) return Float.NaN;
        suave(a, sa); suave(b, sb);
        double x = 0, y = 0, xx = 0, yy = 0, xy = 0;
        for (int p = 0; p < a.length; p++) if (va[p] && vb[p]) { double u = a[p] - sa[p], v = b[p] - sb[p]; x += u; y += v; xx += u * u; yy += v * v; xy += u * v; }
        xx = xx / n - x * x / n / n; yy = yy / n - y * y / n / n;
        return xx < 4 || yy < 4 ? Float.NaN : (float) ((xy / n - x * y / n / n) / Math.sqrt(xx * yy));
    }

    /** `g`: luz de la copia chica. Actualiza {@link #inv}; junta varias miradas para no saltar con un carro que pasa. */
    void mirar(byte[] g) {
        for (int e = 0; e < 4; e++) {
            int mejor = -1;
            for (int i = 0; i < N; i++) {
                float s = parecido(g, e, i), antes = puntos[e][i];
                puntos[e][i] = Float.isNaN(s) ? Float.isNaN(antes) ? antes : antes * .6f : Float.isNaN(antes) ? s * .8f : antes * .5f + s * .5f;
                if (!Float.isNaN(puntos[e][i]) && (mejor < 0 || puntos[e][i] > puntos[e][mejor])) mejor = i;
            }
            float quiere = inv[e];
            if (mejor >= 0 && puntos[e][mejor] > CLARO) { quiere = inversa(mejor); mudas[e] = 0; } else if (++mudas[e] > 5) quiere = 1 / c.lejania[e];
            inv[e] += (quiere - inv[e]) * .6f;
        }
    }
}
