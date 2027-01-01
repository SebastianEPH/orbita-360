package pe.radio.orbita360;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.os.SystemClock;
import android.view.Surface;

import java.io.File;
import java.nio.ByteBuffer;

/** Reproduce los videos de un tramo con un solo reloj: las cuatro cámaras muestran siempre el mismo instante. */
final class Reproductor {
    private final Pista[] pistas;
    private final Runnable alFallar;
    private volatile boolean sigue = true, anda = true;
    private long desde, puesto;   // reloj: en el momento `desde` (ns) iba por `puesto` (µs)
    private int vuelta;   // cambia al saltar
    volatile long duracion;

    Reproductor(File[] f, Surface[] s, Runnable alFallar) {
        this.alFallar = alFallar;
        desde = System.nanoTime() + 300000000L;   // un respiro para que estén listas las cuatro
        pistas = new Pista[f.length];
        for (int i = 0; i < f.length; i++) { pistas[i] = new Pista(f[i], s[i]); pistas[i].start(); }
    }

    private synchronized long ahora() { return anda ? Math.max(puesto, puesto + (System.nanoTime() - desde) / 1000) : puesto; }
    long posicion() { long p = ahora(); return duracion > 0 ? Math.min(p, duracion) : p; }
    boolean anda() { return anda; }
    boolean termino() { return duracion > 0 && ahora() >= duracion; }
    synchronized void andar(boolean si) { if (si == anda) return; puesto = posicion(); desde = System.nanoTime(); anda = si; }
    synchronized void ir(long us) { puesto = Math.max(0, us); desde = System.nanoTime(); vuelta++; }
    synchronized private int vuelta() { return vuelta; }
    void cerrar() { sigue = false; }

    private final class Pista extends Thread {
        private final File f; private final Surface s;
        Pista(File f, Surface s) { super("video " + f.getName()); this.f = f; this.s = s; }

        @Override public void run() {
            MediaExtractor e = new MediaExtractor();
            MediaCodec c = null;
            try {
                e.setDataSource(f.getPath());
                MediaFormat m = null;
                for (int i = 0; i < e.getTrackCount() && m == null; i++) { MediaFormat q = e.getTrackFormat(i); if (q.getString(MediaFormat.KEY_MIME).startsWith("video/")) { e.selectTrack(i); m = q; } }
                if (m == null) throw new java.io.IOException("sin video: " + f.getName());
                if (m.containsKey(MediaFormat.KEY_DURATION)) duracion = Math.max(duracion, m.getLong(MediaFormat.KEY_DURATION));
                c = Camara.DECODIFICADOR == null ? MediaCodec.createDecoderByType("video/avc") : MediaCodec.createByCodecName(Camara.DECODIFICADOR);
                c.configure(m, s, null, 0);
                c.start();
                long cero = e.getSampleTime(), meta = 0;
                int mia = 0;
                boolean fin = false;
                MediaCodec.BufferInfo b = new MediaCodec.BufferInfo();
                while (sigue) {
                    int v = vuelta();
                    if (v != mia) { mia = v; meta = ahora(); e.seekTo(cero + meta, MediaExtractor.SEEK_TO_PREVIOUS_SYNC); c.flush(); fin = false; }
                    if (!fin) {
                        int i = c.dequeueInputBuffer(4000);
                        if (i >= 0) {
                            ByteBuffer d = c.getInputBuffer(i);
                            int n = e.readSampleData(d, 0);
                            if (n < 0) { c.queueInputBuffer(i, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM); fin = true; }
                            else { c.queueInputBuffer(i, 0, n, Math.max(0, e.getSampleTime() - cero), 0); e.advance(); }
                        }
                    }
                    int o = c.dequeueOutputBuffer(b, 4000);
                    if (o < 0) { if (fin) SystemClock.sleep(8); continue; }
                    boolean ver = b.size > 0 && b.presentationTimeUs >= meta - 20000;   // tras un salto, lo anterior se descarta
                    long p = b.presentationTimeUs;
                    // espera su turno; en pausa se queda en este cuadro. Si va atrasado más de 0.15 s, lo salta
                    while (ver && sigue && vuelta() == mia && p > ahora() + 3000) SystemClock.sleep(Math.max(1, Math.min(15, (p - ahora()) / 1000)));
                    c.releaseOutputBuffer(o, ver && vuelta() == mia && p > ahora() - 150000);
                }
            } catch (Exception x) { if (sigue) { Registro.falla("reproducir " + f.getName(), x); alFallar.run(); } }
            finally { if (c != null) try { c.release(); } catch (RuntimeException x) { } e.release(); s.release(); }
        }
    }
}
