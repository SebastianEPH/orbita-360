package pe.radio.orbita360;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import android.media.ImageReader;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.Surface;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * «Cam»: la cámara aparte de las cuatro del 360 (chip TP9950, cámara 0 de Android). Se abre solo si la persona la permitió, y mientras se graba o se ve.
 * La entrada y el modo son los que se dejaron por defecto en {@link PruebaAtras}. Graba con el mismo {@link Grabador} del 360, sin los bordes negros del ojo de pez ({@link #medir}).
 * El 360 manda: si al tenerla abierta las cuatro dejan de llegar, se suelta, se apaga y queda anotado ({@link #vigilar}).
 */
final class CamAparte {
    static final String CANAL = "persist.vendor.sensor.back.channel", MODO = "persist.vendor.sensor.back.mode", CARPETA = "OrbitaCam";
    private static final String ID = "0";

    private final Servicio s;
    private final Context c;
    private final Ajuste aj;
    private final SharedPreferences p;
    private final HandlerThread hilo = new HandlerThread("cam");
    private final Handler h;
    final Almacen almacen;
    final Grabador grabador;
    private CameraDevice cam; private CameraCaptureSession ses; private ImageReader lector;
    private boolean abriendo; private volatile boolean quiere;
    private volatile Surface vista;
    private int fallas, ancho, alto, vuelta;
    private long encendido = SystemClock.elapsedRealtime();
    volatile boolean viva; volatile String error;
    /** Lo llama la pantalla que se esté viendo. */
    volatile Runnable alCambiar;
    private volatile long llego, abrio; private int cuadros; private long cuenta;

    CamAparte(Servicio s) {
        this.s = s; c = s.getApplicationContext(); aj = s.aj; p = elegida(c);
        hilo.start(); h = new Handler(hilo.getLooper());
        almacen = new Almacen(c, "cam"); almacen.memoria = aj.si("cam_usb") ? 1 : 0;
        grabador = new Grabador(almacen, aj, true, e -> { Registro.anotar("Cam · grabación: " + e); cambio(); });
        s.ui.postDelayed(vigilar, 2000);
    }

    /** La cámara que se usa. De fábrica, la entrada 2 en AHD 1080p a 25: es donde la tiene el dueño (02-01-2027). Si se deja otra por defecto en {@link PruebaAtras}, manda esa. */
    static SharedPreferences elegida(Context c) {
        SharedPreferences p = c.getSharedPreferences("prueba_atras", Context.MODE_PRIVATE);
        if (!p.getBoolean("defecto", false)) p.edit().putInt("entrada", 2).putString("modo", "1080p_25fps").putString("nombre", "AHD 1080p a 25").putBoolean("defecto", true).commit();
        return p;
    }
    /** Qué parte de la imagen se usa: desde qué columna y cuántas. Sin medir todavía, entera. */
    static int[] recorte(SharedPreferences p, int ancho) { int a = p.getInt("recorte_ancho", 0), de = p.getInt("recorte_de", 0); return a > 0 && de > 0 ? new int[]{p.getInt("recorte_x", 0) * ancho / de & ~1, a * ancho / de & ~1} : new int[]{0, ancho}; }
    private void cambio() { Runnable r = alCambiar; if (r != null) s.ui.post(r); }

    // ======================= cuándo se abre =======================
    /** Después de cualquier cambio: un ajuste, el contacto, el USB o la pantalla. */
    void revisar() {
        s.ui.removeCallbacks(luego);
        boolean puede = aj.si("cam_activa") && s.libreParaCam(), graba = aj.si("cam_grabar");
        long falta = encendido + (aj.num("espera_grabar") + 10) * 1000L - SystemClock.elapsedRealtime();   // al encender, primero el 360
        if (graba && falta > 0) { s.ui.postDelayed(luego, falta); graba = false; }
        almacen.memoria = aj.si("cam_usb") ? 1 : 0;
        quiere = puede && (graba || vista != null);
        if (puede && graba) grabador.empezar(); else grabador.parar();
        h.post(() -> { if (!quiere) soltar(); else if (cam == null && !abriendo) abrir(); });
    }
    private final Runnable luego = this::revisar;
    /** La persona cambió algo a propósito: se olvida lo que falló antes. */
    void deNuevo() { fallas = 0; error = null; grabador.perdonar(); h.post(this::soltar); revisar(); }
    /** Otra memoria: se cierra el video que iba y sigue en la nueva. */
    void otraMemoria() { grabador.parar(); grabador.perdonar(); revisar(); }
    void contacto(boolean si) { if (si) encendido = SystemClock.elapsedRealtime(); revisar(); }
    /** `null` = ya no se ve. */
    void mostrar(Surface v) { vista = v; h.post(this::soltar); revisar(); }
    void terminar() { quiere = false; s.ui.removeCallbacks(luego); s.ui.removeCallbacks(vigilar); grabador.terminar(); h.post(() -> { soltar(); hilo.quitSafely(); }); }

    String texto() {
        if (!aj.si("cam_activa")) return aj.si("cam_choca") ? "Se apagó sola: dejaba sin imagen al 360" : "Apagada";
        if (!s.libreParaCam()) return "En pausa";
        if (error != null) return error;
        if (aj.si("cam_grabar")) {
            if (grabador.rendido()) return "La radio no pudo grabar esta cámara";
            switch (grabador.estado) {
                case GRABANDO: if (viva) return "●  Grabando en " + (aj.si("cam_usb") ? "el USB" : "la radio"); break;
                case SIN_MEMORIA: return aj.si("cam_usb") ? "No hay USB: no está grabando" : "Sin memoria para grabar";
                case SIN_ESPACIO: return "Sin espacio para grabar";
                case ERROR: return "No se pudo grabar, reintentando";
                default: return "Empieza a grabar en unos segundos";
            }
        }
        return viva ? "Sin grabar" : "Abriendo la cámara…";
    }

    // ======================= el 360 manda =======================
    private int mal; private boolean habia360;
    private final Runnable vigilar = new Runnable() { public void run() {
        s.ui.postDelayed(this, 2000);
        if (cam == null) { habia360 = s.camaraViva; mal = 0; return; }
        Grabador g = s.grabador;
        boolean muda = g != null && g.estado == Grabador.Estado.GRABANDO && SystemClock.elapsedRealtime() - g.llego > 4000;
        mal = habia360 && s.libreParaCam() && (!s.camaraViva || muda) ? mal + 1 : 0;
        if (!habia360) habia360 = s.camaraViva;
        if (mal < 2) return;
        Registro.anotar("Cam · con ella abierta el 360 se quedó sin imagen (" + (s.camaraViva ? "no llegan cuadros" : s.camaraError) + "): se apaga Cam");
        aj.poner("cam_activa", false); aj.poner("cam_choca", true);
        revisar(); cambio();
        s.ui.postDelayed(s::reabrir360, 1000);
    } };

    // ======================= la cámara =======================
    private void fallo(String e) {
        if (!quiere) { soltar(); return; }
        fallas++; error = e; Registro.anotar("Cam · " + e + " (intento " + fallas + ")");
        soltar(); cambio();
        if (fallas < 4) h.postDelayed(otraVez, 3000L * fallas);
    }
    private final Runnable otraVez = () -> { if (quiere && cam == null && !abriendo) abrir(); };

    private void soltar() {
        vuelta++; h.removeCallbacks(otraVez);
        if (ses != null) try { ses.close(); } catch (RuntimeException e) { }
        if (cam != null) { cam.close(); Registro.anotar("Cam · cerrada"); }
        ses = null; cam = null; abriendo = false;
        final ImageReader l = lector; lector = null;
        if (l != null && !grabador.h.post(l::close)) l.close();   // en el hilo que lo lee, para no quitarle un cuadro a medias
        if (viva) { viva = false; cambio(); }
    }
    private boolean poner(String canal, String modo) {
        for (int i = 0; i < 2; i++) {
            if (ModoSensor.leer(CANAL).equals(canal) && ModoSensor.leer(MODO).equals(modo)) return true;
            android.util.Log.i("ModoSensor", "pide atrás " + canal + " " + modo);
            ModoSensor.avisar(c, CANAL + ";" + MODO, canal + ";" + modo);
            for (long t = SystemClock.elapsedRealtime(); SystemClock.elapsedRealtime() - t < 1000; SystemClock.sleep(40)) if (ModoSensor.leer(CANAL).equals(canal) && ModoSensor.leer(MODO).equals(modo)) return true;
        }
        return false;
    }

    private void abrir() {
        abriendo = true;
        final int esta = ++vuelta;
        String modo = p.getString("modo", "1080p_25fps"), canal = "" + p.getInt("entrada", 2);
        ancho = modo.contains("1080") ? 1920 : 1280; alto = modo.contains("1080") ? 1080 : 720;
        if (c.checkSelfPermission("android.permission.CAMERA") != android.content.pm.PackageManager.PERMISSION_GRANTED) { fallo("Falta el permiso de cámara"); return; }
        if (!poner(canal, modo)) { fallo("La radio no dejó elegir la entrada"); return; }
        if (!quiere) { soltar(); return; }
        try {
            ((CameraManager) c.getSystemService(Context.CAMERA_SERVICE)).openCamera(ID, new CameraDevice.StateCallback() {
                @Override public void onOpened(CameraDevice d) { if (esta != vuelta || !quiere) { d.close(); if (esta == vuelta) abriendo = false; return; } abriendo = false; cam = d; abrio = SystemClock.elapsedRealtime(); Registro.anotar("Cam · abierta: entrada " + canal + " · " + modo); sesion(esta, vista); }
                @Override public void onDisconnected(CameraDevice d) { d.close(); if (esta == vuelta) fallo("Otra app está usando la cámara"); }
                @Override public void onError(CameraDevice d, int e) { d.close(); if (esta == vuelta) fallo(e == ERROR_MAX_CAMERAS_IN_USE ? "La radio no deja abrirla junto con el 360" : "La cámara no respondió (" + e + ")"); }
            }, h);
        } catch (Exception e) { fallo("No se pudo abrir la cámara: " + e.getMessage()); }
    }

    private void sesion(int esta, Surface v) {
        try {
            lector = ImageReader.newInstance(ancho, alto, ImageFormat.YUV_420_888, 2);
            lector.setOnImageAvailableListener(this::cuadro, grabador.h);
            List<Surface> a = new ArrayList<>(); a.add(lector.getSurface()); if (v != null && v.isValid()) a.add(v);
            cam.createCaptureSession(a, new CameraCaptureSession.StateCallback() {
                @Override public void onConfigured(CameraCaptureSession q) {
                    if (esta != vuelta || cam == null) return;
                    ses = q;
                    try {
                        CaptureRequest.Builder b = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                        for (Surface x : a) b.addTarget(x);
                        b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
                        q.setRepeatingRequest(b.build(), null, h);
                    } catch (Exception e) { fallo("La cámara se detuvo: " + e.getMessage()); }
                }
                @Override public void onConfigureFailed(CameraCaptureSession q) { if (esta == vuelta) fallo("La cámara no aceptó el tamaño de imagen"); }
            }, h);
        } catch (Exception e) { fallo("No se pudo usar la cámara: " + e.getMessage()); }
    }

    /** En el hilo del grabador. */
    private void cuadro(ImageReader l) {
        try (Image i = l.acquireLatestImage()) {
            if (i == null) return;
            long t = SystemClock.elapsedRealtime(); llego = t;
            if (!viva) { viva = true; error = null; fallas = 0; cuadros = 0; cuenta = t; Registro.anotar("Cam · con imagen a los " + (t - abrio) + " ms · " + i.getWidth() + "×" + i.getHeight() + " · bytes por fila " + i.getPlanes()[0].getRowStride() + "/" + i.getPlanes()[1].getRowStride()); cambio(); }
            if (++cuadros > 0 && t - cuenta > 60000) { Registro.anotar(String.format(Locale.US, "Cam · %.1f cuadros por segundo%s", cuadros * 1000f / (t - cuenta), s.camaraViva ? " · el 360 también está abierto" : "")); cuadros = 0; cuenta = t; }
            Image.Plane[] q = i.getPlanes();
            if (cuadros % 10 == 5) medir(i);
            int[] r = recorte(p, i.getWidth());
            grabador.recortar(r[0], r[1]);
            grabador.cuadro(q[0].getBuffer(), q[0].getRowStride(), q[1].getBuffer(), q[2].getBuffer(), q[1].getRowStride(), q[1].getPixelStride(), i.getWidth(), i.getHeight(), i.getTimestamp() / 1000);
        } catch (RuntimeException e) { Registro.falla("cuadro de Cam", e); }
    }

    // ======================= sin los bordes negros =======================
    private int[] luz; private int vistos, oscuros;
    /**
     * El ojo de pez deja negro a los lados. Se mira la mayor luz de cada columna durante varios cuadros y {@link Recorte} dice qué parte es imagen. Con poca luz no se decide.
     * Se sigue mirando siempre: si con más luz aparece imagen más afuera, el recorte se agranda (nunca se achica). Cada cambio queda anotado, con una foto entera y otra recortada para revisarlo.
     */
    private void medir(Image i) {
        int w = i.getWidth(), al = i.getHeight(), n = w / 8, f = i.getPlanes()[0].getRowStride();
        ByteBuffer y = i.getPlanes()[0].getBuffer();
        if (luz == null || luz.length != n) { luz = new int[n]; vistos = 0; }
        int[] hoy = new int[n];
        for (int x = 0; x < n; x++) {
            int claros = 0, total = 0;
            for (int j = al / 10; j < al * 9 / 10; j += 12) { total++; if ((y.get(j * f + x * 8 + 4) & 255) > Recorte.CLARO) claros++; }
            hoy[x] = claros * 100 / total;
        }
        if (Recorte.conLuz(hoy) < 15) { if (oscuros++ % 200 == 0) Registro.anotar("Cam · recorte: hay poca luz, no se mide (columnas con luz: " + Recorte.conLuz(hoy) + " %)"); return; }
        for (int x = 0; x < n; x++) luz[x] = Math.max(luz[x], hoy[x]);
        if (++vistos < 12) return;
        vistos = 0;
        int[] r = Recorte.decidir(luz, w, al); final int de = r[0], va = r[1];
        if (p.getInt("recorte_de", 0) == w && va <= p.getInt("recorte_ancho", 0)) return;
        StringBuilder t = new StringBuilder("Cam · recorte: de ").append(w).append("×").append(al).append(" quedan ").append(va).append("×").append(al).append(" desde la columna ").append(de).append(" · columnas con luz, en % de su alto, cada ").append(w / 24).append(":");
        for (int k = 0; k < 24; k++) t.append(' ').append(luz[k * n / 24]);
        Registro.anotar(t.toString());
        p.edit().putInt("recorte_x", de).putInt("recorte_ancho", va).putInt("recorte_de", w).commit();
        YuvImage q = PruebaCamara.copiar(i);
        new Thread(() -> muestra(q, de, va, t.toString()), "cam-muestra").start();
        cambio();
    }
    private void muestra(YuvImage q, int x0, int aw, String t) {
        File d = Informe.carpeta(c, CARPETA);
        if (d == null) { d = new File(c.getExternalFilesDir(null), CARPETA); if (!d.isDirectory() && !d.mkdirs()) return; }
        try {
            ByteArrayOutputStream e = new ByteArrayOutputStream(), r = new ByteArrayOutputStream();
            q.compressToJpeg(new Rect(0, 0, q.getWidth(), q.getHeight()), 92, e); q.compressToJpeg(new Rect(x0, 0, x0 + aw, q.getHeight()), 92, r);
            Almacen.escribir(new File(d, "entera.jpg"), e.toByteArray()); Almacen.escribir(new File(d, "recortada.jpg"), r.toByteArray()); Almacen.escribir(new File(d, "recorte.txt"), t.getBytes("UTF-8"));
            Registro.anotar("Cam · muestra del recorte en " + d);
        } catch (Exception x) { Registro.falla("muestra del recorte", x); }
    }
}
