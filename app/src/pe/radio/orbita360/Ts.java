package pe.radio.orbita360;

import java.io.BufferedOutputStream;
import java.io.Closeable;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/** Escribe video H.264 en un archivo .ts (MPEG-TS). No necesita cerrarse bien para poder verse: si se corta la luz, queda lo grabado. */
final class Ts implements Closeable {
    private static final int PMT = 0x1000, VIDEO = 0x100;
    private final BufferedOutputStream o;
    private final byte[] p = new byte[188];
    private final int[] cuenta = new int[3];
    private final long base;

    /** `inicio`: el momento que cuenta como cero, el mismo para las cuatro cámaras. */
    Ts(File f, long inicio) throws IOException { base = inicio; o = new BufferedOutputStream(new FileOutputStream(f), 1 << 18); }

    /** Un cuadro completo, con sus cabeceras delante si es clave. `us`: su momento en microsegundos. */
    void cuadro(byte[] d, int n, long us, boolean clave) throws IOException {
        long t = (us - base) * 9 / 100 + 63000;
        if (clave) { o.flush(); tabla(0, new byte[]{0, 0, (byte) 0xB0, 13, 0, 1, (byte) 0xC1, 0, 0, 0, 1, (byte) (0xE0 | PMT >> 8), (byte) PMT}, 0);
            tabla(PMT, new byte[]{0, 2, (byte) 0xB0, 18, 0, 1, (byte) 0xC1, 0, 0, (byte) (0xE0 | VIDEO >> 8), (byte) VIDEO, (byte) 0xF0, 0, 0x1B, (byte) (0xE0 | VIDEO >> 8), (byte) VIDEO, (byte) 0xF0, 0}, 1); }
        byte[] c = {0, 0, 1, (byte) 0xE0, 0, 0, (byte) 0x84, (byte) 0x80, 5, (byte) (0x21 | t >> 29 & 0x0E), (byte) (t >> 22), (byte) (t >> 14 | 1), (byte) (t >> 7), (byte) (t << 1 | 1),
                0, 0, 0, 1, 9, (byte) 0xF0};
        int total = c.length + n, i = 0;
        boolean primero = true;
        while (i < total) {
            p[0] = 0x47; p[1] = (byte) ((primero ? 0x40 : 0) | VIDEO >> 8); p[2] = (byte) VIDEO;
            int k = 4, ad = primero ? 8 : 0, queda = total - i;   // en el primero va el reloj
            if (queda < 184 - ad) ad = 184 - queda;
            p[3] = (byte) ((ad > 0 ? 0x30 : 0x10) | cuenta[2]++ & 15);
            if (ad > 0) {
                p[k++] = (byte) (ad - 1);
                if (ad > 1) {
                    p[k++] = (byte) (primero ? clave ? 0x50 : 0x10 : 0);
                    if (primero) { long r = t - 45000; p[k++] = (byte) (r >> 25); p[k++] = (byte) (r >> 17); p[k++] = (byte) (r >> 9); p[k++] = (byte) (r >> 1); p[k++] = (byte) (r << 7 | 0x7E); p[k++] = 0; }
                    while (k < 4 + ad) p[k++] = (byte) 0xFF;
                }
            }
            while (k < 188) { if (i < c.length) p[k++] = c[i++]; else { int m = Math.min(188 - k, total - i); System.arraycopy(d, i - c.length, p, k, m); k += m; i += m; } }
            o.write(p);
            primero = false;
        }
    }

    private void tabla(int pid, byte[] s, int q) throws IOException {
        p[0] = 0x47; p[1] = (byte) (0x40 | pid >> 8); p[2] = (byte) pid; p[3] = (byte) (0x10 | cuenta[q]++ & 15);
        System.arraycopy(s, 0, p, 4, s.length);
        int c = -1;
        for (int i = 1; i < s.length; i++) { c ^= s[i] << 24; for (int b = 0; b < 8; b++) c = c < 0 ? c << 1 ^ 0x04C11DB7 : c << 1; }
        int k = 4 + s.length;
        for (int b = 24; b >= 0; b -= 8) p[k++] = (byte) (c >> b);
        while (k < 188) p[k++] = (byte) 0xFF;
        o.write(p);
    }

    @Override public void close() throws IOException { o.close(); }
}
