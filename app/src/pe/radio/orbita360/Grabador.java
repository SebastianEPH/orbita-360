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
 * No usa la tarjeta gráfica, que en la radio es lo más ocupado: la imagen de la cámara se copia directo a los cuatro codificadores.
 */
final class Grabador {
    enum Estado { APAGADO, GRABANDO, SIN_MEMORIA, SIN_ESPACIO, ERROR }
    interface Aviso { void cambio(Estado e); }

    /** En el orden de {@link Calibracion}: delantera, trasera, izquierda, derecha. */
    static final String[] NOMBRE = {"adelante.ts", "atras.ts", "izquierda.ts", "derecha.ts"};
    private static final int CADA_MS = 48;   // unos 20 cuadros por segundo

    private final Almacen almacen;
    private final Ajuste aj;
    private final Aviso aviso;
    private final HandlerThread hilo = new HandlerThread("grabador", Process.THREAD_PRIORITY_BACKGROUND);
    final Handler h;
    private MediaCodec[] cod;
    @SuppressWarnings("unchecked") private final ArrayDeque<Integer>[] libres = new ArrayDeque[4];
    private final byte[][] cabecera = new byte[4][];
    private byte[] datos = new byte[1 << 18], filaU = new byte[2], filaV = new byte[2], filaUV = new byte[2], filaY = new byte[2];
    private int ancho, alto, calidad, fallas;
    private final Orden.Juez juez;
    private long miro;
    private boolean muestra;
    private boolean quiere;
    private volatile boolean proteger;
    private long base = -1, ultimo = -1, cuadros, perdidos, copiaMs;
    volatile Estado estado = Estado.APAGADO;
    volatile long desde;

    /** Un tramo: la misma carpeta para las cuatro cámaras. */
    private static final class Tramo { File dir; long us; int cerradas; boolean protegido; }
    private Tramo nuevo;
    private final Tramo[] en = new Tramo[4];
    private final Ts[] ts = new Ts[4];

    Grabador(Almacen a, Ajuste aj, Aviso aviso) { almacen = a; this.aj = aj; this.aviso = aviso; juez = new Orden.Juez(aj, "orden_video"); hilo.start(); h = new Handler(hilo.getLooper()); for (int k = 0; k < 4; k++) libres[k] = new ArrayDeque<>(); }

    private final Runnable otraVez = this::preparar;

    void empezar() { h.post(() -> { quiere = true; preparar(); }); }
    void parar() { h.post(() -> { quiere = false; h.removeCallbacks(otraVez); soltar(); pon(Estado.APAGADO); }); }
    void terminar() { h.post(() -> { quiere = false; h.removeCallbacks(otraVez); soltar(); hilo.quitSafely(); }); }
    /** El tramo que se está grabando no se borrará solo. */
    void proteger() { proteger = estado == Estado.GRABANDO; }
    boolean protegido() { return proteger; }
    /** Se intentó tres veces y esta radio no pudo. */
    boolean rendido() { return fallas >= 3; }

    private void preparar() {
        h.removeCallbacks(otraVez);
        if (!quiere || rendido()) return;
        if (estado == Estado.GRABANDO) { int c = aj.num("calidad"); if (c != calidad && cod != null) { calidad = c; for (MediaCodec m : cod) pedir(m, MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, c * 250000); } return; }
        Estado e = almacen.destino() == null ? Estado.SIN_MEMORIA : !almacen.hacerSitio() ? Estado.SIN_ESPACIO : Estado.GRABANDO;
        if (e != Estado.GRABANDO) { soltar(); h.postDelayed(otraVez, 10000); } else desde = System.currentTimeMillis();
        pon(e);
    }

    private static void pedir(MediaCodec c, String k, int v) { Bundle b = new Bundle(); b.putInt(k, v); try { c.setParameters(b); } catch (IllegalStateException e) { } }

    private void crear(int w, int al) throws Exception {
        long t = SystemClock.elapsedRealtime();
        ancho = w; alto = al; calidad = aj.num("calidad"); base = ultimo = -1; cuadros = perdidos = copiaMs = 0;
        cod = new MediaCodec[4];
        for (int k = 0; k < 4; k++) {
            libres[k].clear(); cabecera[k] = new byte[0];
            MediaFormat f = MediaFormat.createVideoFormat("video/avc", w, al);
            f.setInteger(MediaFormat.KEY_BIT_RATE, calidad * 250000);
            f.setInteger(MediaFormat.KEY_FRAME_RATE, 20);
            f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
            f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Flexible);
            cod[k] = Camara.CODIFICADOR == null ? MediaCodec.createEncoderByType("video/avc") : MediaCodec.createByCodecName(Camara.CODIFICADOR);
            cod[k].setCallback(new Salida(k), h);
            cod[k].configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            cod[k].start();
        }
        Registro.anotar("grabación: 4 videos de " + w + "×" + al + " con " + cod[0].getName() + ", listos en " + (SystemClock.elapsedRealtime() - t) + " ms");
    }

    // ======================= entra la imagen =======================
    /**
     * Las cuatro cámaras apiladas, como las entrega la radio. Se llama en el hilo {@link #h}.
     * `yf`, `cf`: bytes por fila de la luz y del color; `cp`: bytes entre un color y el siguiente.
     */
    void cuadro(ByteBuffer y, int yf, ByteBuffer u, ByteBuffer v, int cf, int cp, int w, int al4, long us) {
        long ya = SystemClock.elapsedRealtime();
        if (ya - miro > 1500) {
            miro = ya;
            byte[] g = new byte[160 * 360];
            for (int j = 0; j < 360; j++) for (int i = 0; i < 160; i++) g[j * 160 + i] = y.get(j * al4 / 360 * yf + i * w / 160);
            juez.opina(Orden.mirar(g, 160, 360));
            if (!muestra && ya - nacio > 6000) { muestra = true; guardarMuestra(y, yf, u, v, cf, cp, w, al4); }
        }
        if (estado != Estado.GRABANDO || ultimo >= 0 && us - ultimo < CADA_MS * 1000L) return;
        int al = al4 / 4;
        try {
            if (cod == null) { crear(w, al); return; }   // los codificadores avisan cuándo pueden recibir
            for (ArrayDeque<Integer> l : libres) if (l.isEmpty()) { perdidos++; return; }
            if (base < 0) base = us;
            ultimo = us;
            long t = SystemClock.elapsedRealtime(), pts = us - base;
            if (nuevo == null || pts - nuevo.us >= aj.num("minutos") * 60000000L) tramo(pts);
            for (int k = 0; k < 4; k++) {
                int i = libres[k].poll(), y0 = Calibracion.FRANJA[k] * al;
                if (juez.vale() == Orden.COLUMNAS) { enderezar(y, yf, u, v, cf, cp, w, al, Calibracion.FRANJA[k]); copiar(cod[k].getInputImage(i), recta, w, rectaU, rectaV, w, 2, w, al, 0); }
                else copiar(cod[k].getInputImage(i), y, yf, u, v, cf, cp, w, al, y0);
                cod[k].queueInputBuffer(i, 0, w * al * 3 / 2, pts, 0);
            }
            cuadros++; copiaMs += SystemClock.elapsedRealtime() - t;
        } catch (Exception e) { romper(e); }
    }

    private final long nacio = SystemClock.elapsedRealtime();
    private ByteBuffer recta, rectaU, rectaV;
    private byte[] una = new byte[0], dos = new byte[0], tres = new byte[0];
    /** Cámaras una al lado de otra: toma la columna `c` y la devuelve a su forma, de w × al. */
    private void enderezar(ByteBuffer y, int yf, ByteBuffer u, ByteBuffer v, int cf, int cp, int w, int al, int c) {
        if (recta == null) { byte[] b = new byte[w * al], q = new byte[w * al / 2]; recta = ByteBuffer.wrap(b); rectaU = ByteBuffer.wrap(q, 0, q.length - 1).slice(); rectaV = ByteBuffer.wrap(q, 1, q.length - 1).slice(); una = new byte[w]; dos = new byte[w]; tres = new byte[w]; }
        byte[] d = recta.array(), q = rectaU.array();
        int a = w / 4, m = a / 2;
        for (int j = 0; j < al; j++) { y.position((j * 4 + 1) * yf + c * a); y.get(una, 0, a); for (int x = 0, o = j * w; x < w; x++) d[o + x] = una[x >> 2]; }
        for (int j = 0; j < al / 2; j++) {
            int p = (j * 4 + 1) * cf + c * m * cp, n = (m - 1) * cp + 1;
            u.position(p); u.get(dos, 0, n); v.position(p); v.get(tres, 0, n);
            for (int x = 0, o = j * w; x < w / 2; x++) { q[o + 2 * x] = dos[(x >> 2) * cp]; q[o + 2 * x + 1] = tres[(x >> 2) * cp]; }
        }
    }

    /** Una imagen tal como la entrega la radio, para revisarla en la computadora. Una por encendido. */
    private void guardarMuestra(ByteBuffer y, int yf, ByteBuffer u, ByteBuffer v, int cf, int cp, int w, int h) {
        try {
            File d = almacen.destino();
            if (d == null) return;
            byte[] n = new byte[w * h * 3 / 2];
            for (int j = 0; j < h; j++) { y.position(j * yf); y.get(n, j * w, w); }
            for (int j = 0; j < h / 2; j++) for (int i = 0; i < w / 2; i++) { int o = w * h + j * w + 2 * i; n[o] = v.get(j * cf + i * cp); n[o + 1] = u.get(j * cf + i * cp); }
            File f = new File(d, "muestra_camaras.jpg");
            try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) { new android.graphics.YuvImage(n, android.graphics.ImageFormat.NV21, w, h, null).compressToJpeg(new android.graphics.Rect(0, 0, w, h), 85, o); }
            Registro.anotar("muestra guardada · " + w + "×" + h + " · bytes por fila " + yf + "/" + cf + " · color cada " + cp);
        } catch (Exception e) { Registro.falla("muestra", e); }
    }

    private void copiar(Image d, ByteBuffer y, int yf, ByteBuffer u, ByteBuffer v, int cf, int cp, int w, int al, int y0) {
        if (filaY.length < w) { filaY = new byte[w]; filaU = new byte[w * 2]; filaV = new byte[w * 2]; filaUV = new byte[w]; }
        Image.Plane[] p = d.getPlanes();
        ByteBuffer dy = p[0].getBuffer(), du = p[1].getBuffer(), dv = p[2].getBuffer();
        int df = p[0].getRowStride(), dcf = p[1].getRowStride(), dcp = p[1].getPixelStride(), m = w / 2;
        if (df == yf && yf == w) { ByteBuffer s = y.duplicate(); s.position(y0 * yf); s.limit((y0 + al) * yf); dy.position(0); dy.put(s); }
        else for (int j = 0; j < al; j++) { y.position((y0 + j) * yf); y.get(filaY, 0, w); dy.position(j * df); dy.put(filaY, 0, w); }
        if (dcp == 2 && orden == 0) orden = mirarOrden(du, dv);
        int c0 = y0 / 2, lee = (m - 1) * cp + 1;
        for (int j = 0; j < al / 2; j++) {
            u.position((c0 + j) * cf); u.get(filaU, 0, lee); v.position((c0 + j) * cf); v.get(filaV, 0, lee);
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
    private void tramo(long pts) throws IOException {
        if (nuevo != null) {
            Registro.anotar("video terminado: " + cuadros + " cuadros, " + perdidos + " perdidos, " + (cuadros == 0 ? 0 : copiaMs / cuadros) + " ms por cuadro");
            cuadros = perdidos = copiaMs = 0;
            if (!almacen.hacerSitio()) { soltar(); pon(Estado.SIN_ESPACIO); h.postDelayed(otraVez, 10000); throw new IOException("sin espacio"); }
        }
        Tramo t = new Tramo();
        t.us = pts; t.dir = almacen.video();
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
            catch (IOException | IllegalStateException e) { romper(e); }
        }
    }

    private void recibir(int k, ByteBuffer b, MediaCodec.BufferInfo f) throws IOException {
        b.position(f.offset); b.limit(f.offset + f.size);
        if ((f.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) { cabecera[k] = new byte[f.size]; b.get(cabecera[k]); return; }
        boolean clave = (f.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;
        if (clave && nuevo != null && en[k] != nuevo && f.presentationTimeUs >= nuevo.us) { cerrar(k); en[k] = nuevo; ts[k] = new Ts(new File(nuevo.dir, NOMBRE[k]), nuevo.us); fallas = 0; }
        if (ts[k] == null) return;
        int c = clave ? cabecera[k].length : 0, n = c + f.size;
        if (datos.length < n) datos = new byte[n * 2];
        System.arraycopy(cabecera[k], 0, datos, 0, c);
        b.get(datos, c, f.size);
        ts[k].cuadro(datos, n, f.presentationTimeUs, clave);
    }

    private void cerrar(int k) {
        if (ts[k] != null) try { ts[k].close(); } catch (IOException e) { Registro.falla("al cerrar un video", e); }
        ts[k] = null;
        Tramo t = en[k]; en[k] = null;
        if (t == null) return;
        if (proteger) t.protegido = true;
        if (++t.cerradas == 4) { if (t.protegido) { File n = new File(t.dir.getPath() + Almacen.PROTEGIDO); if (!t.dir.renameTo(n)) Registro.anotar("no se pudo proteger " + t.dir); } proteger = false; }
    }

    private void soltar() {
        for (int k = 0; k < 4; k++) cerrar(k);
        nuevo = null;
        if (cod != null) for (MediaCodec c : cod) if (c != null) try { c.release(); } catch (RuntimeException e) { }
        cod = null;
    }

    /** Algo falló: se cierra bien lo grabado y se intenta de nuevo. A la tercera se deja, para no estorbar a la cámara. */
    private void romper(Exception e) {
        if (cod == null) return;
        fallas++;
        Registro.falla("grabación, intento " + fallas, e);
        soltar(); pon(Estado.ERROR);
        h.removeCallbacks(otraVez);
        if (!rendido()) h.postDelayed(otraVez, 4000);
    }

    private void pon(Estado e) { if (estado != e) { estado = e; aviso.cambio(e); } }
}
