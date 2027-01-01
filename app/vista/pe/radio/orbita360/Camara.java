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

    Camara(Context c, Surface pantalla, Grabador g, Aviso aviso) {
        this.pantalla = pantalla; this.g = g; this.aviso = aviso;
        foto = new File(c.getExternalFilesDir(null), "vista/camaras.png"); calibracion = new File(c.getExternalFilesDir(null), "calibracion.json"); fechaCal = calibracion.lastModified();
        hilo.start(); h = new Handler(hilo.getLooper());
    }

    void abrir() { h.post(() -> { quiere = true; h.removeCallbacks(cuadro); h.post(cuadro); }); }
    void cerrar() { h.post(() -> { quiere = viva = false; h.removeCallbacks(cuadro); }); }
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
        if (foto.lastModified() != fecha) { Bitmap b = BitmapFactory.decodeFile(foto.getPath()); if (b != null) { if (new File(foto.getParentFile(), "columnas").exists()) { Bitmap q = Bitmap.createBitmap(1280, 2880, Bitmap.Config.ARGB_8888); Canvas l = new Canvas(q); for (int k = 0; k < 4; k++) l.drawBitmap(b, new android.graphics.Rect(0, k * 720, 1280, (k + 1) * 720), new android.graphics.Rect(k * 320, 0, (k + 1) * 320, 2880), suave); b = q; } imagen = b; fecha = foto.lastModified(); nv21 = null; } }
        Servicio s = Servicio.yo;
        if (s != null && calibracion.lastModified() != fechaCal) { fechaCal = calibracion.lastModified(); try { Calibracion k = s.almacen.importar(calibracion); s.ui.post(() -> s.calibrar(k)); } catch (Exception e) { Log.w("Camara", "calibración", e); } }
        if (imagen == null) { if (viva || fecha == 0) { fecha = -1; viva = false; aviso.camara(false, "La cámara no respondió"); } return; }
        if (!viva) { viva = true; aviso.camara(true, null); }
        if (visible) pintar(pantalla, Calibracion.W, Calibracion.H * 4);
    } };

    private void pintar(Surface s, int w, int al) {
        if (s == null || !s.isValid()) return;
        try {
            Canvas c = s.lockCanvas(null);   // no lockHardwareCanvas: ese usa el hilo que dibuja toda la interfaz, y si la imagen no se consume lo deja trabado (pantalla en negro)
            c.drawBitmap(imagen, null, new RectF(0, 0, w > 0 ? w : c.getWidth(), al > 0 ? al : c.getHeight()), suave);
            s.unlockCanvasAndPost(c);
        } catch (RuntimeException e) { Log.w("Camara", "cuadro", e); }
    }
}
