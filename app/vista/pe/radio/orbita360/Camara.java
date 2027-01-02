package pe.radio.orbita360;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.Surface;

import java.io.File;

/** Solo para la vista previa en la computadora: en vez de la cámara entrega la foto de las cuatro cámaras, por el mismo camino. No va en la app. */
final class Camara {
    /** En el emulador no se graba: su codificador mezcla memoria y mete pedazos de pantalla y de otras cámaras en los videos. */
    static final boolean GRABA = !android.os.Build.HARDWARE.equals("ranchu");
    /** El codificador normal del emulador mezcla pedazos de otras imágenes; en la radio se usa el suyo. */
    static final String CODIFICADOR = android.os.Build.HARDWARE.equals("ranchu") ? "OMX.google.h264.encoder" : null;
    static final String DECODIFICADOR = android.os.Build.HARDWARE.equals("ranchu") ? "OMX.google.h264.decoder" : null;
    interface Aviso { void camara(boolean viva, String error); }

    private final Aviso aviso;
    private final Surface pantalla;
    private final Grabador g;
    private byte[] nv21;
    private final File foto, calibracion;
    private long fechaCal;
    private final HandlerThread hilo = new HandlerThread("camara");
    private final Handler h;
    private final Paint suave = new Paint(Paint.FILTER_BITMAP_FLAG);
    private Bitmap imagen;
    private long fecha;
    private boolean quiere, visible, grabando, viva;

    private final Tipo tipo;
    private volatile int mira;
    volatile int recibe = -1;
    private long lista;

    /** Como la radio: cambiar de cámara en 1080p tarda un rato y mientras tanto no llega nada. */
    void mirar(int c) { h.post(() -> { if (c == mira) return; recibe = -1; mira = c; viva = false; lista = android.os.SystemClock.uptimeMillis() + 700; }); }

    Camara(Context c, Tipo tipo, int mira, Surface pantalla, Grabador g, Aviso aviso) {
        this.tipo = tipo; this.mira = mira;
        this.pantalla = pantalla; this.g = g; this.aviso = aviso;
        foto = new File(c.getExternalFilesDir(null), "vista/camaras.png"); calibracion = new File(c.getExternalFilesDir(null), "calibracion.json"); fechaCal = calibracion.lastModified();
        dir = new File(c.getExternalFilesDir(null), "vista"); orden = new File(dir, "video.txt"); video = leerOrden()[0];
        hilo.start(); h = new Handler(hilo.getLooper());
    }

    // ---- un video del paseo en lugar de la foto: llega por el mismo camino que la cámara de la radio ----
    /** vista/video.txt: nombre del archivo, «anda» o «pausa», y a qué segundo saltar (con un número de turno). */
    private final File orden, dir;
    private String video = "", estado = "", salto = "";
    private android.media.MediaPlayer mp;
    private boolean cambiando; private int vez, dura; private long desde, ultima, movio;
    private String[] leerOrden() { try { String[] q = Almacen.leer(orden).trim().split("\n"); return q.length < 3 || !new File(dir, q[0]).exists() ? new String[]{"", "", ""} : q; } catch (Exception e) { return new String[]{"", "", ""}; } }
    /** Devuelve si el video se encarga de la imagen. */
    private boolean conVideo() {
        String[] q = leerOrden();
        if (!q[0].equals(video)) { if (!cambiando && Servicio.yo != null) { cambiando = true; Servicio s = Servicio.yo; s.ui.post(s::otraImagen); } return true; }   // la superficie no puede pasar de foto a video: se arma otra
        if (video.isEmpty()) return false;
        try {
            if (mp == null) { mp = new android.media.MediaPlayer(); mp.setOnErrorListener((m, a, b) -> { Log.w("Camara", "el video falló (" + a + ", " + b + "): se abre de nuevo"); if (mp == m) { desde = m == null ? 0 : ultima; soltarVideo(); } return true; }); mp.setDataSource(new File(dir, video).getPath()); mp.setSurface(pantalla); mp.setLooping(true); mp.prepare(); dura = mp.getDuration(); mp.start(); estado = "anda"; if (desde > 0) { mp.seekTo(desde, android.media.MediaPlayer.SEEK_CLOSEST); desde = 0; salto = q[2]; } else salto = ""; }
            if (!q[2].equals(salto)) { salto = q[2]; mp.seekTo((long) (Float.parseFloat(q[2].split(" ")[0]) * 1000), android.media.MediaPlayer.SEEK_CLOSEST); }
            if (!q[1].equals(estado)) { estado = q[1]; if (estado.equals("pausa")) mp.pause(); else mp.start(); }
            if (++vez % 4 == 0) {
                long p = mp.getCurrentPosition(), ya = android.os.SystemClock.elapsedRealtime();
                if (p != ultima || !estado.equals("anda")) movio = ya;
                else if (ya - movio > 2500) { Log.w("Camara", "el video se trabó: se abre de nuevo"); movio = ya; desde = p; soltarVideo(); return true; }
                ultima = p;
                Almacen.escribir(new File(dir, "pos.txt"), (p / 1000f + " " + dura / 1000f + " " + video).getBytes());
            }
            if (!viva) { viva = true; recibe = mira; aviso.camara(true, null); }
        } catch (Exception e) { Log.w("Camara", "video", e); }
        return true;
    }
    private void soltarVideo() { if (mp != null) { mp.release(); mp = null; } }

    void abrir() { h.post(() -> { quiere = true; h.removeCallbacks(cuadro); h.post(cuadro); }); }
    void cerrar() { h.post(() -> { quiere = viva = false; h.removeCallbacks(cuadro); soltarVideo(); }); }
    void terminar() { cerrar(); hilo.quitSafely(); }
    void mostrar(boolean si) { h.post(() -> visible = si); }
    void grabar(boolean si) { h.post(() -> { grabando = si; h.removeCallbacks(filma); if (si) h.post(filma); }); }

    /** La foto, 20 veces por segundo, en el formato de la cámara de la radio. */
    private final Runnable filma = new Runnable() { public void run() {
        if (!grabando || !quiere || imagen == null) return;
        h.postDelayed(this, 50);
        if (nv21 == null) nv21 = Vista360.nv21(imagen);
        final int w = Calibracion.W, al = Calibracion.H * 4;
        final long us = System.nanoTime() / 1000;
        g.h.removeCallbacksAndMessages(nv21);
        g.h.postAtTime(() -> {
            java.nio.ByteBuffer y = java.nio.ByteBuffer.wrap(nv21, 0, w * al).slice(), v = java.nio.ByteBuffer.wrap(nv21, w * al, w * al / 2).slice(), u = java.nio.ByteBuffer.wrap(nv21, w * al + 1, w * al / 2 - 1).slice();
            g.cuadro(y, w, u, v, w, 2, w, al, us);
        }, nv21, 0);
    } };

    private final Runnable cuadro = new Runnable() { public void run() {
        if (!quiere) return;
        h.postDelayed(this, 66);
        if (foto.lastModified() != fecha) { Bitmap b = BitmapFactory.decodeFile(foto.getPath()); if (b != null) { imagen = b; fecha = foto.lastModified(); nv21 = null; } }
        Servicio s = Servicio.yo;
        if (s != null && calibracion.lastModified() != fechaCal) { fechaCal = calibracion.lastModified(); try { Calibracion k = s.almacen.importar(calibracion); s.ui.post(() -> s.calibrar(k)); } catch (Exception e) { Log.w("Camara", "calibración", e); } }
        if (conVideo()) return;
        if (imagen == null) { if (viva || fecha == 0) { fecha = -1; viva = false; aviso.camara(false, "La cámara no respondió"); } return; }
        if (android.os.SystemClock.uptimeMillis() < lista) return;
        if (!viva) { viva = true; recibe = mira; aviso.camara(true, null); }
        if (visible) pintar(pantalla, tipo.ancho, tipo.alto);
    } };

    private void pintar(Surface s, int w, int al) {
        if (s == null || !s.isValid()) return;
        try {
            Canvas c = s.lockCanvas(null);   // no lockHardwareCanvas: ese usa el hilo que dibuja toda la interfaz, y si la imagen no se consume lo deja trabado (pantalla en negro)
            int alto = imagen.getHeight() / 4, y = Calibracion.FRANJA[mira] * alto;
            c.drawBitmap(imagen, tipo.juntas ? null : new android.graphics.Rect(0, y, imagen.getWidth(), y + alto), new RectF(0, 0, w > 0 ? w : c.getWidth(), al > 0 ? al : c.getHeight()), suave);
            s.unlockCanvasAndPost(c);
        } catch (RuntimeException e) { Log.w("Camara", "cuadro", e); }
    }
}
