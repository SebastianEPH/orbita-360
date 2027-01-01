package pe.radio.orbita360;

import android.content.Context;
import android.graphics.ImageFormat;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.Surface;

import java.util.Arrays;
import java.util.Collections;

/** La cámara de la radio: una sola imagen de 1280 × 2880 con las cuatro apiladas. Va directo a la pantalla; para grabar, otra copia va al procesador. */
final class Camara {
    /** La misma que abre la app original. */
    private static final String ID = "1";
    private static final int ALTO = Calibracion.H * 4;
    static final boolean GRABA = true;
    static final String CODIFICADOR = null;   // el de la radio
    static final String DECODIFICADOR = null;
    interface Aviso { void camara(boolean viva, String error); }

    private final CameraManager cm;
    private final Aviso aviso;
    private final Surface pantalla;
    private final Grabador g;
    private ImageReader lector;
    private final HandlerThread hilo = new HandlerThread("camara");
    private final Handler h;
    private CameraDevice cam;
    private CameraCaptureSession ses;
    private boolean quiere, abriendo, visible, grabando;

    Camara(Context c, Surface pantalla, Grabador g, Aviso aviso) {
        cm = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
        this.pantalla = pantalla; this.g = g; this.aviso = aviso;
        hilo.start(); h = new Handler(hilo.getLooper());
        try {
            lector = ImageReader.newInstance(Calibracion.W, ALTO, ImageFormat.YUV_420_888, 2);
            lector.setOnImageAvailableListener(l -> {
                try (Image i = l.acquireLatestImage()) {
                    if (i == null) return;
                    Image.Plane[] p = i.getPlanes();
                    g.cuadro(p[0].getBuffer(), p[0].getRowStride(), p[1].getBuffer(), p[2].getBuffer(), p[1].getRowStride(), p[1].getPixelStride(), i.getWidth(), i.getHeight(), i.getTimestamp() / 1000);
                } catch (RuntimeException e) { Registro.falla("imagen para grabar", e); }
            }, g.h);
        } catch (RuntimeException e) { Registro.falla("esta radio no da la imagen para grabar", e); }
    }

    void abrir() { h.post(() -> { quiere = true; intentar(); }); }
    void cerrar() { h.post(() -> { quiere = false; soltar(); }); }
    void terminar() { h.post(() -> { quiere = false; soltar(); if (lector != null) lector.close(); hilo.quitSafely(); }); }
    /** La pantalla solo recibe cuadros mientras se ve; el video, mientras se graba. */
    void mostrar(boolean si) { h.post(() -> { visible = si; pedir(); }); }
    void grabar(boolean si) { h.post(() -> { grabando = si; pedir(); }); }

    private final Runnable otraVez = this::intentar;
    private void fallo(String e) { Registro.anotar("cámara: " + e); soltar(); aviso.camara(false, e); if (quiere) { h.removeCallbacks(otraVez); h.postDelayed(otraVez, 3000); } }

    private void soltar() {
        h.removeCallbacks(otraVez);
        if (ses != null) { ses.close(); ses = null; }
        if (cam != null) { cam.close(); cam = null; }
        abriendo = false;
    }

    private void intentar() {
        if (!quiere || cam != null || abriendo) return;
        abriendo = true;
        try {
            cm.openCamera(ID, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) { abriendo = false; if (!quiere) { d.close(); return; } cam = d; sesion(); }
                @Override public void onDisconnected(CameraDevice d) { d.close(); if (cam == d || cam == null) fallo("Otra app está usando la cámara"); }
                @Override public void onError(CameraDevice d, int e) { d.close(); if (cam == d || cam == null) fallo(e == ERROR_CAMERA_IN_USE || e == ERROR_MAX_CAMERAS_IN_USE ? "Otra app está usando la cámara" : "La cámara no respondió (" + e + ")"); }
            }, h);
        } catch (Exception e) { fallo("No se pudo abrir la cámara: " + e.getMessage()); }
    }

    private void sesion() {
        final boolean video = lector != null;
        try {
            cam.createCaptureSession(video ? Arrays.asList(pantalla, lector.getSurface()) : Collections.singletonList(pantalla), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) { if (cam == null) { s.close(); return; } ses = s; pedir(); aviso.camara(true, null); }
                @Override public void onConfigureFailed(CameraCaptureSession s) { if (video) sinVideo(); else fallo("La cámara no aceptó el tamaño de imagen"); }
            }, h);
        } catch (Exception e) { if (video) sinVideo(); else fallo("No se pudo usar la cámara: " + e.getMessage()); }
    }
    /** Lo primero es que se vea: si la cámara no acepta mostrar y grabar a la vez, solo se muestra. */
    private void sinVideo() { Registro.anotar("la cámara no acepta mostrar y grabar a la vez: solo se muestra"); lector.close(); lector = null; if (cam != null) sesion(); }

    private void pedir() {
        if (ses == null) return;
        try {
            // las dos salidas siempre a la vez y desde el primer cuadro, como la app original
            boolean video = lector != null;
            if (!visible && !(grabando && video)) { ses.stopRepeating(); return; }
            CaptureRequest.Builder b = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            b.addTarget(pantalla);
            if (video) b.addTarget(lector.getSurface());
            b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
            ses.setRepeatingRequest(b.build(), null, h);
        } catch (Exception e) { fallo("La cámara se detuvo: " + e.getMessage()); }
    }
}
