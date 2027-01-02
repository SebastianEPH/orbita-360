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
    static final boolean GRABA = true;
    static final String CODIFICADOR = null;   // el de la radio
    static final String DECODIFICADOR = null;
    interface Aviso { void camara(boolean viva, String error); }

    private final CameraManager cm;
    private final Context ctx;
    private final Aviso aviso;
    private final Surface pantalla;
    private final Grabador g;
    private ImageReader lector;
    private final HandlerThread hilo = new HandlerThread("camara");
    private final Handler h;
    private CameraDevice cam;
    private CameraCaptureSession ses;
    private boolean quiere, abriendo, visible, grabando;

    private final Tipo tipo;
    private volatile int mira;
    /** De qué cámara es la imagen que llega (solo en 1080p); -1 = de ninguna todavía. */
    volatile int recibe = -1;
    private int abierta;

    Camara(Context c, Tipo tipo, int mira, Surface pantalla, Grabador g, Aviso aviso) {
        ctx = c; cm = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
        this.tipo = tipo; this.mira = mira;
        this.pantalla = pantalla; this.g = g; this.aviso = aviso;
        hilo.start(); h = new Handler(hilo.getLooper());
        try {
            lector = ImageReader.newInstance(tipo.ancho, tipo.alto, ImageFormat.YUV_420_888, 3);   // una de sobra: que la copia se atrase un poco no detiene a la cámara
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
    /** Solo en 1080p: otra de las cuatro. Hay que cerrar y abrir: el controlador lee la entrada al abrir. */
    void mirar(int c) { h.post(() -> { if (c == mira && cam != null) return; recibe = -1; mira = c; if (!quiere || cam == null && !abriendo) return; soltar(); abriendo = true; h.postDelayed(abrirYa, 200); }); }
    void grabar(boolean si) { h.post(() -> { grabando = si; pedir(); }); }

    private final Runnable otraVez = this::intentar, abrirYa = this::abrirYa;
    private int quitadas;   // veces seguidas que otra app se la llevó
    private static final String ORIGINAL = "com.ivicar.avm";
    private boolean hayOriginal() { try { return ctx.getPackageManager().getApplicationInfo(ORIGINAL, 0).enabled; } catch (android.content.pm.PackageManager.NameNotFoundException e) { return false; } }
    /**
     * La app de fábrica tiene la cámara desde que arranca y la reclama a los 3 s si se la quitan. Con este aviso de la radio, mandado solo a ella, la suelta sin reclamarla;
     * la vuelve a tomar al encender el carro. Solo hace caso si en ese momento la tiene abierta.
     */
    private void pedirla() { ctx.sendBroadcast(new android.content.Intent("com.nwd.ACTION_BACKGROUND_TASK_FINISH").setPackage(ORIGINAL).putExtra("extra_sleep_wake_reason", 2)); }

    private void fallo(String e) { Registro.anotar("cámara: " + e); soltar(); aviso.camara(false, e); if (quiere) { h.removeCallbacks(otraVez); h.postDelayed(otraVez, 3000); } }
    /** Se la llevó otra app: se le da tiempo de terminar de abrirla (antes no hace caso al aviso) y se le pide. Cada vez se espera un poco más. */
    private void quitada() { int n = Math.min(4, quitadas++); fallo("Otra app está usando la cámara"); if (quiere && hayOriginal()) { h.removeCallbacks(otraVez); h.postDelayed(otraVez, 1000 + 500 * n); } }

    private void soltar() {
        recibe = -1;
        h.removeCallbacks(otraVez); h.removeCallbacks(abrirYa); h.removeCallbacks(firme);
        if (ses != null) { ses.close(); ses = null; }
        if (cam != null) { cam.close(); cam = null; }
        abriendo = false;
    }

    private void intentar() {
        if (!quiere || cam != null || abriendo) return;
        abriendo = true;
        if (hayOriginal()) { pedirla(); h.postDelayed(abrirYa, 500); } else abrirYa();
    }

    /** Diez segundos sin que nadie la quite: la cuenta empieza de nuevo. */
    private final Runnable firme = () -> { if (quitadas > 0) Registro.anotar("cámara: la app original la soltó, tras " + quitadas + (quitadas == 1 ? " intento" : " intentos")); quitadas = 0; };

    private void abrirYa() {
        try {
            final int esta = mira;
            ModoSensor.asegurar(ctx, tipo.canal(esta), tipo.modo, tipo.tam, tipo.reg);
            cm.openCamera(ID, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) { abriendo = false; if (!quiere || !tipo.juntas && esta != mira) { d.close(); if (quiere && cam == null) { abriendo = true; h.removeCallbacks(abrirYa); h.postDelayed(abrirYa, 200); } return; } if (cam != null) { d.close(); return; } cam = d; abierta = esta; sesion(); }
                @Override public void onDisconnected(CameraDevice d) { d.close(); if (cam == d || cam == null) quitada(); }
                @Override public void onError(CameraDevice d, int e) { d.close(); if (cam != d && cam != null) return; if (e == ERROR_CAMERA_IN_USE || e == ERROR_MAX_CAMERAS_IN_USE) quitada(); else fallo("La cámara no respondió (" + e + ")"); }
            }, h);
        } catch (Exception e) { fallo("No se pudo abrir la cámara: " + e.getMessage()); }
    }

    private void sesion() {
        final boolean video = lector != null;
        try {
            cam.createCaptureSession(video ? Arrays.asList(pantalla, lector.getSurface()) : Collections.singletonList(pantalla), new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession s) { if (cam == null) { s.close(); return; } ses = s; pedir(); recibe = abierta; aviso.camara(true, null); h.removeCallbacks(firme); h.postDelayed(firme, 10000); }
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
