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
    static final boolean GRABA = true;
    interface Aviso { void camara(boolean viva, String error); }

    private final Aviso aviso;
    private final Surface pantalla, video;
    private final File foto, calibracion;
    private long fechaCal;
    private final HandlerThread hilo = new HandlerThread("camara");
    private final Handler h;
    private final Paint suave = new Paint(Paint.FILTER_BITMAP_FLAG);
    private Bitmap imagen;
    private long fecha;
    private boolean quiere, visible, grabando, viva;

    Camara(Context c, Surface pantalla, Surface video, Aviso aviso) {
        this.pantalla = pantalla; this.video = video; this.aviso = aviso;
        foto = new File(c.getExternalFilesDir(null), "vista/camaras.png"); calibracion = new File(c.getExternalFilesDir(null), "calibracion.json"); fechaCal = calibracion.lastModified();
        hilo.start(); h = new Handler(hilo.getLooper());
    }

    void abrir() { h.post(() -> { quiere = true; h.removeCallbacks(cuadro); h.post(cuadro); }); }
    void cerrar() { h.post(() -> { quiere = viva = false; h.removeCallbacks(cuadro); }); }
    void terminar() { cerrar(); hilo.quitSafely(); }
    void mostrar(boolean si) { h.post(() -> visible = si); }
    void grabar(boolean si) { h.post(() -> grabando = si); }

    private final Runnable cuadro = new Runnable() { public void run() {
        if (!quiere) return;
        h.postDelayed(this, 66);
        if (foto.lastModified() != fecha) { Bitmap b = BitmapFactory.decodeFile(foto.getPath()); if (b != null) { imagen = b; fecha = foto.lastModified(); Codificador.foto(b); } }
        Servicio s = Servicio.yo;
        if (s != null && calibracion.lastModified() != fechaCal) { fechaCal = calibracion.lastModified(); try { Calibracion k = s.almacen.importar(calibracion); s.ui.post(() -> s.calibrar(k)); } catch (Exception e) { Log.w("Camara", "calibración", e); } }
        if (imagen == null) { if (viva || fecha == 0) { fecha = -1; viva = false; aviso.camara(false, "La cámara no respondió"); } return; }
        if (!viva) { viva = true; aviso.camara(true, null); }
        if (visible) pintar(pantalla, Calibracion.W, Calibracion.H * 4);
        if (grabando) pintar(video, 0, 0);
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
