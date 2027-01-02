package pe.radio.orbita360;

import android.media.Image;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Process;
import android.os.SystemClock;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayDeque;

/**
 * Graba cada cámara en su propio video, los cuatro cuadro por cuadro al mismo tiempo. Cada tramo es una carpeta con adelante, atras, izquierda y derecha (.ts) más la
 * calibracion.json con que se grabó: con eso se puede volver a armar después la vista desde arriba o en 3D.
 * Escribir va en otro hilo ({@link #disco}): una memoria USB se queda a ratos de 1 a 4 segundos sin aceptar datos, y si eso detiene a quien recibe la imagen, la cámara se queda sin dónde
 * ponerla y se congela también la pantalla (pasó en el carro el 02-01-2027, cada 5 a 25 s). Mientras tanto lo grabado espera en la memoria de la radio ({@link #TOPE}).
 * No usa la tarjeta gráfica, que en la radio es lo más ocupado: la imagen de la cámara se copia directo a los cuatro codificadores.
 */
final class Grabador {
    enum Estado { APAGADO, GRABANDO, SIN_MEMORIA, SIN_ESPACIO, ERROR }
    interface Aviso { void cambio(Estado e); }

    /** En el orden de {@link Calibracion}: delantera, trasera, izquierda, derecha. */
    static final String[] NOMBRE = {"adelante.ts", "atras.ts", "izquierda.ts", "derecha.ts"};
    private static final String[] UNA = {"cam.ts"};
    private static final int CADA_MS = 48;   // unos 20 cuadros por segundo

    private final Almacen almacen;
    private final Ajuste aj;
    private final Aviso aviso;
    private final HandlerThread hilo = new HandlerThread("grabador", Process.THREAD_PRIORITY_BACKGROUND);
    final Handler h;
    private final HandlerThread hiloDisco = new HandlerThread("grabador-disco", Process.THREAD_PRIORITY_BACKGROUND);
    private final Handler disco;
    /** Lo que espera para escribirse. Pasado el tope se deja de guardar hasta el próximo cuadro clave: con lo de siempre (~0,6 MB/s) son más de 40 segundos de memoria trabada. */
    private static final int TOPE = 28 << 20;
    private final java.util.concurrent.atomic.AtomicInteger cola = new java.util.concurrent.atomic.AtomicInteger();
    private final boolean[] salta = new boolean[4];
    private int saltados;
    private MediaCodec[] cod;
    @SuppressWarnings("unchecked") private final ArrayDeque<Integer>[] libres = new ArrayDeque[4];
    private final byte[][] cabecera = new byte[4][];
    private byte[] filaU = new byte[2], filaV = new byte[2], filaUV = new byte[2], filaY = new byte[2];
    private int ancho, alto, calidad, fallas;
    private boolean quiere;
    private volatile boolean proteger;
    private long base = -1, ultimo = -1, cuadros, perdidos, copiaMs;
    volatile Estado estado = Estado.APAGADO;
    volatile long desde;

    /** Un tramo: la misma carpeta para las cuatro cámaras. */
    private static final class Tramo { File dir; long us; int cerradas; boolean protegido, malo; }
    private Tramo nuevo;
    /** A qué tramo va cada cámara. Solo en {@link #h}. */
    private final Tramo[] va = new Tramo[4];
    /** Lo que está abierto. Solo en {@link #disco}. */
    private final Tramo[] en = new Tramo[4];
    private final Ts[] ts = new Ts[4];

    /** Cuántas cámaras trae la imagen: las cuatro apiladas, o una sola ({@link CamAparte}). */
    private final int n; private final String quien;
    /** Con una sola: qué columnas se graban. 0 = todas. */
    private int corteX, corteAncho;
    /** Cuándo llegó el último cuadro, se grabe o no. */
    volatile long llego;
    void recortar(int x, int w) { corteX = x; corteAncho = w; }
    /** La persona cambió algo: se vuelve a intentar. */
    void perdonar() { h.post(() -> fallas = 0); }

    Grabador(Almacen a, Ajuste aj, Aviso aviso) { this(a, aj, false, aviso); }
    Grabador(Almacen a, Ajuste aj, boolean una, Aviso aviso) { n = una ? 1 : 4; quien = una ? "Cam · " : ""; almacen = a; this.aj = aj; this.aviso = aviso; hilo.start(); h = new Handler(hilo.getLooper()); hiloDisco.start(); disco = new Handler(hiloDisco.getLooper()); for (int k = 0; k < 4; k++) libres[k] = new ArrayDeque<>(); }

    private final Runnable otraVez = this::preparar;

    void empezar() { h.post(() -> { quiere = true; preparar(); }); }
    void parar() { h.post(() -> { quiere = false; h.removeCallbacks(otraVez); soltar(); pon(Estado.APAGADO); }); }
    void terminar() { h.post(() -> { quiere = false; h.removeCallbacks(otraVez); soltar(); disco.post(hiloDisco::quitSafely); hilo.quitSafely(); }); }
    /** El tramo que se está grabando no se borrará solo. */
    void proteger() { proteger = estado == Estado.GRABANDO; }
    boolean protegido() { return proteger; }
    /** Se intentó tres veces y esta radio no pudo. */
    boolean rendido() { return fallas >= 3; }

    private void preparar() {
        h.removeCallbacks(otraVez);
        if (!quiere || rendido()) return;
        if (estado == Estado.GRABANDO) { int c = aj.num("calidad"); if (c != calidad && cod != null) { calidad = c; for (MediaCodec m : cod) pedir(m, MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bits(c)); } return; }
        if (buscando) return;
        buscando = true;   // mirar cuánto espacio queda también puede tardar: en el otro hilo
        disco.post(() -> { Estado e; try { e = almacen.destinoVideo() == null ? Estado.SIN_MEMORIA : !almacen.hacerSitio() ? Estado.SIN_ESPACIO : Estado.GRABANDO; } catch (RuntimeException x) { Registro.falla(quien + "memoria", x); e = Estado.SIN_MEMORIA; } final Estado r = e; h.post(() -> { buscando = false; seguir(r); }); });
    }
    private boolean buscando;
    private void seguir(Estado e) {
        if (!quiere || rendido() || estado == Estado.GRABANDO) return;
        if (e != Estado.GRABANDO) { soltar(); h.postDelayed(otraVez, 10000); } else desde = System.currentTimeMillis();
        pon(e);
    }

    private static void pedir(MediaCodec c, String k, int v) { Bundle b = new Bundle(); b.putInt(k, v); try { c.setParameters(b); } catch (IllegalStateException e) { } }

    private int bits(int c) { return c * (n == 1 ? 500000 : 250000); }   // una sola es de 1080p

    private void crear(int w, int al) throws Exception {
        long t = SystemClock.elapsedRealtime();
        ancho = w; alto = al; calidad = aj.num("calidad"); base = ultimo = -1; cuadros = perdidos = copiaMs = 0;
        cod = new MediaCodec[n];
        for (int k = 0; k < n; k++) {
            libres[k].clear(); cabecera[k] = new byte[0];
            MediaFormat f = MediaFormat.createVideoFormat("video/avc", w, al);
            f.setInteger(MediaFormat.KEY_BIT_RATE, bits(calidad));
            f.setInteger(MediaFormat.KEY_FRAME_RATE, 20);
            f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
            f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
            cod[k] = Camara.CODIFICADOR == null ? MediaCodec.createEncoderByType("video/avc") : MediaCodec.createByCodecName(Camara.CODIFICADOR);
            cod[k].setCallback(new Salida(k), h);
            cod[k].configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            cod[k].start();
        }
        Registro.anotar(quien + "grabación: " + n + (n == 1 ? " video de " : " videos de ") + w + "×" + al + " con " + cod[0].getName() + ", listos en " + (SystemClock.elapsedRealtime() - t) + " ms");
    }

    // ======================= entra la imagen =======================
    /**
     * Las cuatro cámaras apiladas, como las entrega la radio. Se llama en el hilo {@link #h}.
     * `yf`, `cf`: bytes por fila de la luz y del color; `cp`: bytes entre un color y el siguiente.
     */
    void cuadro(ByteBuffer y, int yf, ByteBuffer u, ByteBuffer v, int cf, int cp, int wt, int al4, long us) {
        long ya = SystemClock.elapsedRealtime();
        if (llego > 0 && ya - llego > 700 && ya - llego < 60000 && estado == Estado.GRABANDO) Registro.anotar(quien + "la cámara estuvo " + (ya - llego) + " ms sin dar imagen · por escribir: " + (cola.get() >> 10) + " KB");
        llego = ya;
        java.util.concurrent.CompletableFuture<byte[]> p = pedida;
        if (p != null) { pedida = null; try { p.complete(copiaEntera(y, yf, u, v, cf, cp, wt, al4)); } catch (RuntimeException e) { p.completeExceptionally(e); } }
        if (estado != Estado.GRABANDO || ultimo >= 0 && us - ultimo < CADA_MS * 1000L) return;
        int al = al4 / n, x0 = n == 1 && corteAncho > 0 ? corteX : 0, w = n == 1 && corteAncho > 0 ? corteAncho : wt;
        try {
            if (cod != null && w != ancho) soltar();   // cambió el recorte: un video nuevo con el otro tamaño
            if (cod == null) { crear(w, al); return; }   // los codificadores avisan cuándo pueden recibir
            for (int k = 0; k < n; k++) if (libres[k].isEmpty()) { perdidos++; return; }
            if (base < 0) base = us;
            ultimo = us;
            long t = SystemClock.elapsedRealtime(), pts = us - base;
            if (nuevo == null || pts - nuevo.us >= aj.num("minutos") * 60000000L) tramo(pts);
            for (int k = 0; k < n; k++) {
                int i = libres[k].poll(), y0 = n == 1 ? 0 : Calibracion.FRANJA[k] * al;
                copiar(cod[k].getInputImage(i), y, yf, u, v, cf, cp, w, al, x0, y0);
                cod[k].queueInputBuffer(i, 0, w * al * 3 / 2, pts, 0);
            }
            cuadros++; copiaMs += SystemClock.elapsedRealtime() - t;
        } catch (Exception e) { romper(e); }
    }

    /** Quien pide una copia de la imagen tal como la entrega la radio (NV21 de 1280 × 2880), para {@link Informe}. */
    volatile java.util.concurrent.CompletableFuture<byte[]> pedida;
    volatile String forma = "";
    volatile int anchoCopia;
    private byte[] copiaEntera(ByteBuffer y, int yf, ByteBuffer u, ByteBuffer v, int cf, int cp, int w, int h) {
        anchoCopia = w; forma = w + "×" + h + ", bytes por fila " + yf + "/" + cf + ", color cada " + cp;
        byte[] n = new byte[w * h * 3 / 2];
        for (int j = 0; j < h; j++) { y.position(j * yf); y.get(n, j * w, w); }
        for (int j = 0; j < h / 2; j++) for (int i = 0; i < w / 2; i++) { int o = w * h + j * w + 2 * i; n[o] = v.get(j * cf + i * cp); n[o + 1] = u.get(j * cf + i * cp); }
        return n;
    }

    private void copiar(Image d, ByteBuffer y, int yf, ByteBuffer u, ByteBuffer v, int cf, int cp, int w, int al, int x0, int y0) {
        if (filaY.length < w) { filaY = new byte[w]; filaU = new byte[w * 2]; filaV = new byte[w * 2]; filaUV = new byte[w]; }
        Image.Plane[] p = d.getPlanes();
        ByteBuffer dy = p[0].getBuffer(), du = p[1].getBuffer(), dv = p[2].getBuffer();
        int df = p[0].getRowStride(), dcf = p[1].getRowStride(), dcp = p[1].getPixelStride(), m = w / 2;
        if (x0 == 0 && df == yf && yf == w) { ByteBuffer s = y.duplicate(); s.position(y0 * yf); s.limit((y0 + al) * yf); dy.position(0); dy.put(s); }
        else for (int j = 0; j < al; j++) { y.position((y0 + j) * yf + x0); y.get(filaY, 0, w); dy.position(j * df); dy.put(filaY, 0, w); }
        if (dcp == 2 && orden == 0) orden = mirarOrden(du, dv);
        int c0 = y0 / 2, lee = (m - 1) * cp + 1, cx = x0 / 2 * cp;
        for (int j = 0; j < al / 2; j++) {
            u.position((c0 + j) * cf + cx); u.get(filaU, 0, lee); v.position((c0 + j) * cf + cx); v.get(filaV, 0, lee);
            if (dcp == 1) {
                for (int x = 0; x < m; x++) filaUV[x] = filaU[x * cp];
                du.position(j * dcf); du.put(filaUV, 0, m);
                for (int x = 0; x < m; x++) filaUV[x] = filaV[x * cp];
                dv.position(j * dcf); dv.put(filaUV, 0, m);
            } else {   // los dos colores intercalados en la misma memoria: se escribe la fila entera de una vez
                ByteBuffer a = orden == 1 ? du : dv, b = orden == 1 ? dv : du;
                byte[] fa = orden == 1 ? filaU : filaV, fb = orden == 1 ? filaV : filaU;
                for (int x = 0; x < m; x++) { filaUV[2 * x] = fa[x * cp]; filaUV[2 * x + 1] = fb[x * cp]; }
                a.position(j * dcf); a.put(filaUV, 0, w - 1);
                b.put(j * dcf + w - 2, fb[(m - 1) * cp]);
            }
        }
    }
    /** ¿El rojo va justo después del azul? Se escribe por un lado y se mira por el otro. */
    private static int mirarOrden(ByteBuffer du, ByteBuffer dv) { du.put(1, (byte) 77); boolean a = dv.get(0) == 77; du.put(1, (byte) 78); return a && dv.get(0) == 78 ? 1 : 2; }
    private int orden;   // 1 = azul y luego rojo, 2 = al revés

    // ======================= sale el video =======================
    private void tramo(long pts) {
        if (nuevo != null) {
            Registro.anotar(quien + "video terminado: " + cuadros + " cuadros, " + perdidos + " perdidos, " + (cuadros == 0 ? 0 : copiaMs / cuadros) + " ms por cuadro" + (saltados > 0 ? ", " + saltados + " sin guardar porque la memoria no alcanzó a escribir" : "") + resumenDisco());
            cuadros = perdidos = copiaMs = 0; saltados = 0;
        }
        final Tramo t = new Tramo();
        t.us = pts;
        disco.post(() -> {   // antes que cualquier cuadro de este tramo: la cola va en orden
            try {
                if (!almacen.hacerSitio()) { t.malo = true; h.post(() -> { if (nuevo != t) return; soltar(); pon(Estado.SIN_ESPACIO); h.postDelayed(otraVez, 10000); }); return; }
                t.dir = almacen.video();
            } catch (IOException | RuntimeException e) { t.malo = true; h.post(() -> { if (nuevo == t) romper(e); }); }
        });
        nuevo = t; desde = System.currentTimeMillis();
        for (MediaCodec c : cod) pedir(c, MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);   // los cuatro cortan en el mismo cuadro
    }

    private final class Salida extends MediaCodec.Callback {
        private final int k;
        Salida(int k) { this.k = k; }
        private boolean mio(MediaCodec c) { return cod != null && cod[k] == c; }
        @Override public void onInputBufferAvailable(MediaCodec c, int i) { if (mio(c)) libres[k].add(i); }
        @Override public void onOutputFormatChanged(MediaCodec c, MediaFormat f) { }
        @Override public void onError(MediaCodec c, MediaCodec.CodecException e) { if (mio(c)) romper(e); }
        @Override public void onOutputBufferAvailable(MediaCodec c, int i, MediaCodec.BufferInfo f) {
            if (!mio(c)) return;
            try { if (f.size > 0) recibir(k, c.getOutputBuffer(i), f); if (mio(c)) c.releaseOutputBuffer(i, false); }
            catch (IllegalStateException e) { romper(e); }
        }
    }

    /** Solo copia y encola: nunca espera a la memoria. */
    private void recibir(int k, ByteBuffer b, MediaCodec.BufferInfo f) {
        b.position(f.offset); b.limit(f.offset + f.size);
        if ((f.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) { cabecera[k] = new byte[f.size]; b.get(cabecera[k]); return; }
        final boolean clave = (f.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;
        if (clave && nuevo != null && va[k] != nuevo && f.presentationTimeUs >= nuevo.us) va[k] = nuevo;
        final Tramo t = va[k];
        if (t == null) return;
        if (cola.get() > TOPE) salta[k] = true; else if (clave && cola.get() < TOPE / 2) salta[k] = false;
        if (salta[k]) { saltados++; return; }
        int c = clave ? cabecera[k].length : 0; final int n = c + f.size; final long us = f.presentationTimeUs;
        final byte[] d = new byte[n];
        System.arraycopy(cabecera[k], 0, d, 0, c);
        b.get(d, c, f.size);
        cola.addAndGet(n);
        disco.post(() -> { try { escribir(k, t, d, us, clave); } finally { cola.addAndGet(-n); } });
    }

    // ---- en el hilo del disco ----
    private volatile long peor; private volatile int trabadas, colaMayor;
    private void escribir(int k, Tramo t, byte[] d, long us, boolean clave) {
        if (t.malo) return;
        long a = SystemClock.elapsedRealtime(); colaMayor = Math.max(colaMayor, cola.get());
        try {
            if (en[k] != t) { if (!clave) return; cerrar(k); ts[k] = new Ts(new File(t.dir, (this.n == 1 ? UNA : NOMBRE)[k]), t.us); en[k] = t; h.post(() -> fallas = 0); }
            ts[k].cuadro(d, d.length, us, clave);
        } catch (IOException e) { t.malo = true; h.post(() -> { if (va[k] == t) romper(e); }); }
        long m = SystemClock.elapsedRealtime() - a;
        if (m > peor) peor = m;
        if (m > 700) trabadas++;
    }
    private String resumenDisco() { String s = " · memoria: " + trabadas + " demoras de más de 0,7 s, la mayor " + peor + " ms, hasta " + (colaMayor >> 10) + " KB en espera"; peor = 0; trabadas = colaMayor = 0; return s; }

    private void cerrar(int k) {
        if (ts[k] != null) try { ts[k].close(); } catch (IOException e) { Registro.falla("al cerrar un video", e); }
        ts[k] = null;
        Tramo t = en[k]; en[k] = null;
        if (t == null) return;
        if (proteger) t.protegido = true;
        if (++t.cerradas == n) { if (t.protegido) { File n = new File(t.dir.getPath() + Almacen.PROTEGIDO); if (!t.dir.renameTo(n)) Registro.anotar("no se pudo proteger " + t.dir); } proteger = false; }
    }

    private void soltar() {
        disco.post(() -> { for (int k = 0; k < n; k++) cerrar(k); });   // después de lo que falte escribir
        nuevo = null; java.util.Arrays.fill(va, null); java.util.Arrays.fill(salta, false);
        if (cod != null) for (MediaCodec c : cod) if (c != null) try { c.release(); } catch (RuntimeException e) { }
        cod = null;
    }

    /** Algo falló: se cierra bien lo grabado y se intenta de nuevo. A la tercera se deja, para no estorbar a la cámara. */
    private void romper(Exception e) {
        if (cod == null) return;
        fallas++;
        Registro.falla(quien + "grabación, intento " + fallas, e);
        soltar(); pon(Estado.ERROR);
        h.removeCallbacks(otraVez);
        if (!rendido()) h.postDelayed(otraVez, 4000);
    }

    private void pon(Estado e) { if (estado != e) { estado = e; aviso.cambio(e); } }
}
