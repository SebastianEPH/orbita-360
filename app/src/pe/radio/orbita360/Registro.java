package pe.radio.orbita360;

import android.content.Context;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.params.StreamConfigurationMap;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Date;
import java.util.Locale;

/** Qué pasó en la radio, para revisarlo después en la computadora: Android/data/…/files/registro.txt, en la memoria de la radio y en el USB. */
public final class Registro {
    private static Context ctx;
    private static Handler h;
    private static final long NACIO = SystemClock.elapsedRealtime();
    private static String ultima = ""; private static int veces;
    private Registro() { }
    private static final java.util.ArrayDeque<String> previas = new java.util.ArrayDeque<>();   // lo anotado antes de poder escribir

    public static synchronized void iniciar(Context c) {
        if (ctx != null) return;
        ctx = c.getApplicationContext();
        HandlerThread t = new HandlerThread("registro"); t.start(); h = new Handler(t.getLooper());
        final Thread.UncaughtExceptionHandler antes = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((hilo, e) -> { try { escribir(linea("SE CERRÓ por un error en " + hilo.getName() + "\n" + Log.getStackTraceString(e))); } catch (Throwable x) { } if (antes != null) antes.uncaughtException(hilo, e); });
        anotar("======== " + Act.currentVersion(c) + " · " + Build.MANUFACTURER + " " + Build.MODEL + " · " + Build.HARDWARE + " · API " + Build.VERSION.SDK_INT);
        Vigia.iniciar(ctx);
        h.post(Registro::camaras);
        alUsb();
        synchronized (previas) { for (String l : previas) h.post(() -> escribir(l)); previas.clear(); }
    }

    /** Lo que pasó sin USB puesto también sirve: al ponerlo, se copia lo guardado en la radio a la carpeta «de_la_radio». */
    public static void alUsb() {
        if (h == null) return;
        h.post(() -> {
            File[] d = ctx.getExternalFilesDirs(null);
            for (int i = 1; i < d.length; i++) if (d[i] != null && Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState(d[i]))) for (String n : new String[]{"registro.txt", "registro_anterior.txt", "obd.txt", "obd_anterior.txt"}) {
                File a = new File(d[0], n), b = new File(d[i], "de_la_radio/" + n);
                if (!a.exists() || a.equals(b)) continue;
                b.getParentFile().mkdirs();
                try (java.io.FileInputStream x = new java.io.FileInputStream(a); FileOutputStream y = new FileOutputStream(b)) { byte[] q = new byte[65536]; for (int k; (k = x.read(q)) > 0; ) y.write(q, 0, k); } catch (Exception e) { }
            }
        });
    }

    private static String linea(String s) { return new SimpleDateFormat("dd/MM HH:mm:ss.SSS", Locale.US).format(new Date()) + "  +" + (SystemClock.elapsedRealtime() - NACIO) + " ms  " + s + "\n"; }

    public static void anotar(String s) {
        Log.i("Registro", s);
        String l = linea(s);
        if (h == null) synchronized (previas) { if (previas.size() < 200) previas.add(l); return; }
        h.post(() -> {
            if (s.equals(ultima)) { if (++veces % 50 != 0) return; escribir(linea("(la línea anterior se repitió " + veces + " veces)")); return; }
            ultima = s; veces = 0; escribir(l);
        });
    }
    public static void falla(String que, Throwable e) { Log.w("Registro", que, e); StackTraceElement[] p = e.getStackTrace(); anotar("FALLA " + que + ": " + e + (p.length > 0 ? " en " + p[0] : "")); }

    private static synchronized void escribir(String l) {
        for (File d : ctx.getExternalFilesDirs(null)) if (d != null && Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState(d))) try {
            File f = new File(d, "registro.txt");
            if (f.length() > 400000) { File v = new File(d, "registro_anterior.txt"); v.delete(); f.renameTo(v); }
            try (FileOutputStream o = new FileOutputStream(f, true)) { o.write(l.getBytes("UTF-8")); }
        } catch (Exception e) { }
    }

    /** Qué cámaras ofrece la radio y de qué tamaño, sin abrirlas: sirve para saber si la imagen real es 16:9 o más alta. */
    private static void camaras() {
        try {
            CameraManager m = (CameraManager) ctx.getSystemService(Context.CAMERA_SERVICE);
            for (String id : m.getCameraIdList()) {
                CameraCharacteristics k = m.getCameraCharacteristics(id);
                StreamConfigurationMap s = k.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP);
                anotar("cámara " + id + " · sensor " + k.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE) + " de " + k.get(CameraCharacteristics.SENSOR_INFO_PIXEL_ARRAY_SIZE)
                        + " · tamaños " + (s == null ? "?" : Arrays.toString(s.getOutputSizes(android.graphics.SurfaceTexture.class))));
            }
            StringBuilder b = new StringBuilder();
            for (String n : new String[]{"channel", "mode", "channel.quickcar", "mode.quickcar"}) b.append(" · ").append(n).append('=').append(ajuste("persist.vendor.sensor.front." + n));
            anotar("ajustes de la cámara" + b + " · señal=" + ajuste("sys.front.signal"));
        } catch (Throwable e) { falla("lista de cámaras", e); }
    }

    /** Un ajuste del sistema; vacío si no existe o si la radio no lo deja leer. */
    private static String ajuste(String n) throws Exception {
        Process p = new ProcessBuilder("getprop", n).redirectErrorStream(true).start();
        try (java.io.BufferedReader r = new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream()))) { String l = r.readLine(); return l == null ? "" : l; } finally { p.destroy(); }
    }
}
