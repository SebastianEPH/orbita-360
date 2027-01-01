package pe.radio.orbita360;

import android.content.Context;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.os.Handler;
import android.os.HandlerThread;
import android.util.Log;
import android.view.Surface;

import java.util.Arrays;
import java.util.Collections;

/** La cámara de la radio: una sola imagen de 1280 × 2880 con las cuatro apiladas. Va directo a la pantalla y al grabador, sin copias. */
final class Camara {
    /** La misma que abre la app original. */
    private static final String ID = "1";
    static final boolean GRABA = true;
    interface Aviso { void camara(boolean viva, String error); }

    private final CameraManager cm;
    private final Aviso aviso;
    private final Surface pantalla, video;
    private final HandlerThread hilo = new HandlerThread("camara");
    private final Handler h;
    private CameraDevice cam;
    private CameraCaptureSession ses;
    private boolean quiere, abriendo, visible, grabando;

    Camara(Context c, Surface pantalla, Surface video, Aviso aviso) {
        cm = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
        this.pantalla = pantalla; this.video = video; this.aviso = aviso;
        hilo.start(); h = new Handler(hilo.getLooper());
    }

    void abrir() { h.post(() -> { quiere = true; intentar(); }); }
    void cerrar() { h.post(() -> { quiere = false; soltar(); }); }
    void terminar() { h.post(() -> { quiere = false; soltar(); hilo.quitSafely(); }); }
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
                @Override public void onError(CameraDevice d, int e) { d.close(); if (cam == d || cam == null) fallo("La cámara no respondió (" + e + ")"); }
            }, h);
        } catch (Exception e) { fallo("No se pudo abrir la cámara: " + e.getMessage()); }
    }

    private void sesion() {
        try {
            cam.createCaptureSession(video == null ? Collections.singletonList(pantalla) : Arrays.asList(video, pantalla), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) { if (cam == null) { s.close(); return; } ses = s; pedir(); aviso.camara(true, null); }
                @Override public void onConfigureFailed(CameraCaptureSession s) { fallo("La cámara no aceptó el tamaño de imagen"); }
            }, h);
        } catch (Exception e) { fallo("No se pudo usar la cámara: " + e.getMessage()); }
    }

    private void pedir() {
        if (ses == null) return;
        try {
            if (!visible && !grabando) { ses.stopRepeating(); return; }
            CaptureRequest.Builder b = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            if (visible) b.addTarget(pantalla);
            if (grabando && video != null) b.addTarget(video);
            b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
            ses.setRepeatingRequest(b.build(), null, h);
        } catch (Exception e) { fallo("La cámara se detuvo: " + e.getMessage()); }
    }
}
