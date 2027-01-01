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

    public static synchronized void iniciar(Context c) {
        if (ctx != null) return;
        ctx = c.getApplicationContext();
        HandlerThread t = new HandlerThread("registro"); t.start(); h = new Handler(t.getLooper());
        final Thread.UncaughtExceptionHandler antes = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((hilo, e) -> { try { escribir(linea("SE CERRÓ por un error en " + hilo.getName() + "\n" + Log.getStackTraceString(e))); } catch (Throwable x) { } if (antes != null) antes.uncaughtException(hilo, e); });
        anotar("======== " + Act.currentVersion(c) + " · " + Build.MANUFACTURER + " " + Build.MODEL + " · " + Build.HARDWARE + " · API " + Build.VERSION.SDK_INT);
        Vigia.iniciar(ctx);
        h.post(Registro::camaras);
    }

    private static String linea(String s) { return new SimpleDateFormat("dd/MM HH:mm:ss.SSS", Locale.US).format(new Date()) + "  +" + (SystemClock.elapsedRealtime() - NACIO) + " ms  " + s + "\n"; }

    public static void anotar(String s) {
        Log.i("Registro", s);
        if (h == null) return;
        String l = linea(s);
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
        } catch (Throwable e) { falla("lista de cámaras", e); }
    }
}
