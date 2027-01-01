package pe.radio.orbita360;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaCodecList;
import android.media.MediaFormat;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.Surface;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;

/**
 * Graba las cuatro cámaras en un solo video. El codificador no se detiene nunca: al terminar un tramo solo cambia de archivo,
 * justo en un cuadro clave, y así no se pierde nada entre un video y el siguiente.
 */
final class Grabador {
    enum Estado { APAGADO, GRABANDO, SIN_MEMORIA, SIN_ESPACIO, ERROR }
    interface Aviso { void cambio(Estado e); }

    private final Almacen almacen;
    private final Ajuste aj;
    private final Aviso aviso;
    private final HandlerThread hilo = new HandlerThread("grabador");
    private final Handler h;
    private volatile MediaCodec cod;
    final Surface entrada;
    final int ancho, alto;
    private Ts ts;
    private File actual;
    private byte[] cabecera = new byte[0], datos = new byte[1 << 18];
    private boolean quiere;
    private volatile boolean proteger;
    private int calidad;
    private long inicioUs;
    volatile Estado estado = Estado.APAGADO;
    volatile long desde;

    Grabador(Almacen a, Ajuste aj, boolean video, Aviso aviso) {
        almacen = a; this.aj = aj; this.aviso = aviso;
        int w = Calibracion.W, al = Calibracion.H * 4;
        if (!cabe(w, al)) { w = 480; al = 1080; }
        ancho = w; alto = al;
        hilo.start();
        h = new Handler(hilo.getLooper());
        Surface s = null;
        if (video) try {
            MediaFormat f = MediaFormat.createVideoFormat("video/avc", w, al);
            f.setInteger(MediaFormat.KEY_BIT_RATE, bits());
            f.setInteger(MediaFormat.KEY_FRAME_RATE, 25);
            f.setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1);
            cod = MediaCodec.createEncoderByType("video/avc");
            Codificador.formato(f);
            cod.setCallback(salida, h);
            cod.configure(f, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE);
            s = Codificador.entrada(cod);
            cod.start();
        } catch (Exception e) { Registro.falla("sin codificador", e); if (cod != null) cod.release(); cod = null; s = null; }
        entrada = s;
    }

    private static boolean cabe(int w, int h) {
        for (MediaCodecInfo i : new MediaCodecList(MediaCodecList.REGULAR_CODECS).getCodecInfos()) if (i.isEncoder()) for (String t : i.getSupportedTypes())
            if (t.equalsIgnoreCase("video/avc") && i.getCapabilitiesForType(t).getVideoCapabilities().isSizeSupported(w, h)) return true;
        return false;
    }

    private int bits() { calidad = aj.num("calidad"); return calidad * 1000000 / (ancho == Calibracion.W ? 1 : 5); }

    private final Runnable otraVez = this::preparar;

    void empezar() { h.post(() -> { quiere = true; preparar(); }); }
    void parar() { h.post(() -> { quiere = false; h.removeCallbacks(otraVez); cerrar(); pon(Estado.APAGADO); }); }
    /** El tramo que se está grabando no se borrará solo. */
    void proteger() { proteger = estado == Estado.GRABANDO; }
    boolean protegido() { return proteger; }
    boolean listo() { return cod != null; }
    boolean roto() { return estado == Estado.ERROR && cod == null; }
    void terminar() { h.post(() -> { quiere = false; h.removeCallbacks(otraVez); cerrar(); if (cod != null) { cod.release(); cod = null; } hilo.quitSafely(); }); }

    /** Revisa que haya dónde grabar. El archivo se crea al llegar el primer cuadro clave. */
    private void preparar() {
        h.removeCallbacks(otraVez);
        if (!quiere || estado == Estado.GRABANDO && aj.num("calidad") == calidad) return;
        Estado e = cod == null ? Estado.ERROR : almacen.destino() == null ? Estado.SIN_MEMORIA : !almacen.hacerSitio() ? Estado.SIN_ESPACIO : Estado.GRABANDO;
        if (e != Estado.GRABANDO) { cerrar(); pon(e); if (cod != null) h.postDelayed(otraVez, 10000); return; }
        Bundle b = new Bundle();
        b.putInt(MediaCodec.PARAMETER_KEY_VIDEO_BITRATE, bits());
        b.putInt(MediaCodec.PARAMETER_KEY_REQUEST_SYNC_FRAME, 0);
        try { cod.setParameters(b); } catch (IllegalStateException x) { romper(x); return; }
        if (ts == null) desde = System.currentTimeMillis();
        pon(Estado.GRABANDO);
    }

    private final MediaCodec.Callback salida = new MediaCodec.Callback() {
        @Override public void onInputBufferAvailable(MediaCodec c, int i) { Codificador.pide(c, i); }
        @Override public void onOutputFormatChanged(MediaCodec c, MediaFormat f) { }
        @Override public void onError(MediaCodec c, MediaCodec.CodecException e) { if (c == cod) romper(e); }
        @Override public void onOutputBufferAvailable(MediaCodec c, int i, MediaCodec.BufferInfo f) {
            if (c != cod) return;
            try { if (f.size > 0) recibir(c.getOutputBuffer(i), f); }
            catch (IOException e) { Log.e("Grabador", "no se pudo escribir", e); cerrar(); pon(Estado.ERROR); h.removeCallbacks(otraVez); h.postDelayed(otraVez, 3000); }
            catch (IllegalStateException e) { romper(e); return; }
            try { c.releaseOutputBuffer(i, false); } catch (IllegalStateException e) { romper(e); }
        }
    };

    /** El codificador murió: se cierra bien lo grabado y el servicio arma uno nuevo. */
    private void romper(Exception e) {
        Registro.falla("codificador", e);
        cerrar();
        if (cod != null) { cod.release(); cod = null; }
        pon(Estado.ERROR);
    }

    private void recibir(ByteBuffer b, MediaCodec.BufferInfo f) throws IOException {
        b.position(f.offset); b.limit(f.offset + f.size);
        if ((f.flags & MediaCodec.BUFFER_FLAG_CODEC_CONFIG) != 0) { cabecera = new byte[f.size]; b.get(cabecera); return; }
        boolean clave = (f.flags & MediaCodec.BUFFER_FLAG_KEY_FRAME) != 0;
        if (estado != Estado.GRABANDO) return;
        if (clave && (ts == null || f.presentationTimeUs - inicioUs >= aj.num("minutos") * 60000000L - 500000)) {
            cerrar();
            if (!almacen.hacerSitio()) { pon(Estado.SIN_ESPACIO); h.postDelayed(otraVez, 10000); return; }
            actual = almacen.video(); ts = new Ts(actual);
            inicioUs = f.presentationTimeUs; desde = System.currentTimeMillis();
        }
        if (ts == null) return;
        int k = clave ? cabecera.length : 0, n = k + f.size;
        if (datos.length < n) datos = new byte[n * 2];
        System.arraycopy(cabecera, 0, datos, 0, k);
        b.get(datos, k, f.size);
        ts.cuadro(datos, n, f.presentationTimeUs, clave);
    }

    private void cerrar() {
        if (ts == null) return;
        try { ts.close(); } catch (IOException e) { Log.w("Grabador", "al cerrar", e); }
        ts = null;
        if (actual.length() == 0) Almacen.borrar(actual);
        else if (proteger && !actual.renameTo(new File(actual.getPath().replace(".ts", Almacen.PROTEGIDO)))) Log.w("Grabador", "no se pudo proteger " + actual);
        proteger = false; actual = null;
    }

    private void pon(Estado e) { if (estado != e) { estado = e; aviso.cambio(e); } }
}
