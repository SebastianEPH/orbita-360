package pe.radio.orbita360;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.hardware.camera2.CameraCharacteristics;
import android.hardware.camera2.CameraManager;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;

import java.io.BufferedReader;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Todo lo que sirve para revisar la radio en la computadora, en una carpeta del USB: fotos de las cámaras tal como llegan, registros, ajustes, calibración y datos de la cámara.
 * Solo se hace cuando la persona toca el botón. Las fotos de la pantalla las agrega quien la dibuja.
 */
public final class Informe {
    public static final String CARPETA = "OrbitaInforme";
    /** Lo pone el launcher: abre la cámara, saca las fotos de cada vista y después llama a {@link #datos}. */
    public static volatile Runnable lanzador;
    private Informe() { }

    /** Carpeta nueva en el primer USB donde se pueda escribir; null si no hay ninguno. */
    public static File carpeta(Context c) { return carpeta(c, CARPETA); }
    static File carpeta(Context c, String nombre) {
        List<File> donde = new ArrayList<>();
        File[] d = c.getExternalFilesDirs(null);
        for (int i = 1; i < d.length; i++) {
            if (d[i] == null || !Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState(d[i]))) continue;
            int k = d[i].getPath().indexOf("/Android/data/");
            if (k > 0) donde.add(new File(d[i].getPath().substring(0, k)));   // a la vista, en la raíz del USB
            donde.add(d[i]);
        }
        for (String r : new String[]{"/storage", "/mnt/media_rw", "/mnt/usb"}) { File[] f = new File(r).listFiles(); if (f != null) for (File x : f) if (x.isDirectory() && !x.getName().equals("emulated") && !x.getName().equals("self")) donde.add(x); }
        String n = nombre + "/" + Almacen.ahora("yyyy-MM-dd_HH-mm-ss");
        for (File r : donde) { File x = new File(r, n); if (x.mkdirs() || x.isDirectory()) { File p = new File(x, "prueba"); try { Almacen.escribir(p, new byte[]{1}); p.delete(); return x; } catch (IOException e) { x.delete(); } } }
        return null;
    }

    /** Foto de una pantalla. */
    public static void foto(File d, String nombre, Bitmap b) {
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        b.compress(Bitmap.CompressFormat.JPEG, 90, o);
        try { Almacen.escribir(new File(d, nombre + ".jpg"), o.toByteArray()); } catch (IOException e) { Registro.falla("informe " + nombre, e); }
    }

    /** Lo demás. Tarda unos segundos: llamarlo en otro hilo. */
    public static void datos(Context c, File d) {
        StringBuilder t = new StringBuilder();
        t.append("Informe de Órbita ").append(Act.currentVersion(c)).append("\n").append(Almacen.ahora("yyyy-MM-dd HH:mm:ss")).append("\n\n");
        try { camaras(d, t); } catch (Exception e) { t.append("Cámaras: no se pudo sacar la foto (").append(e).append(")\n"); }
        try { sensor(c, t); } catch (Exception e) { t.append("Datos de la cámara: ").append(e).append("\n"); }
        try { ajustes(c, t); } catch (Exception e) { t.append("Ajustes: ").append(e).append("\n"); }
        try { radio(c, t); } catch (Exception e) { t.append("Radio: ").append(e).append("\n"); }
        try { Almacen.escribir(new File(d, "resumen.txt"), t.toString().getBytes("UTF-8")); } catch (IOException e) { Registro.falla("informe", e); }
        File r = c.getExternalFilesDir(null);
        if (r != null) for (String n : new String[]{"registro.txt", "registro_anterior.txt", "obd.txt", "obd_anterior.txt", "luces.txt", "luces_anterior.txt", "prueba_luces.txt"}) copiar(new File(r, n), new File(d, n), 4 << 20);
        copiar(new File(c.getFilesDir(), "calibracion.json"), new File(d, "calibracion.json"), 1 << 20);
        // la calibración de la app de fábrica, para comparar
        File[] o = new File(Environment.getExternalStorageDirectory(), "3603D").listFiles();
        if (o != null) for (File f : o) if (f.isFile() && (f.getName().startsWith("360Car") || f.getName().startsWith("frame_") || f.getName().endsWith(".brp"))) copiar(f, new File(d, "app_original/" + f.getName()), 8 << 20);
        orden(new File(d, "android.txt"), null, "logcat", "-d", "-v", "time", "-t", "4000");
        Registro.anotar("informe guardado en " + d);
    }

    private static void camaras(File d, StringBuilder t) throws Exception {
        Servicio s = Servicio.yo;
        if (s == null || s.grabador == null) { t.append("Cámaras: apagadas\n"); return; }
        t.append("Cámara: ").append(s.textoEstado()).append("\n");
        CompletableFuture<byte[]> p = new CompletableFuture<>();
        s.grabador.pedida = p;
        byte[] n = p.get(4, TimeUnit.SECONDS);
        int w = s.grabador.anchoCopia, h = n.length * 2 / 3 / w, a = h / 4;
        t.append("Imagen: ").append(s.grabador.forma).append("\n");
        YuvImage y = new YuvImage(n, ImageFormat.NV21, w, h, null);
        String[] q = {"atras", "izquierda", "derecha", "adelante"};
        for (int k = -1; k < (h == 1080 ? 0 : 4); k++) {   // en 1080p llega una sola
            ByteArrayOutputStream o = new ByteArrayOutputStream();
            y.compressToJpeg(k < 0 ? new Rect(0, 0, w, h) : new Rect(0, k * a, w, (k + 1) * a), 92, o);
            Almacen.escribir(new File(d, k < 0 ? "camaras_tal_como_llegan.jpg" : "camara_" + q[k] + ".jpg"), o.toByteArray());
        }
        Almacen.escribir(new File(d, "frame_0"), n);   // el mismo formato que exporta la app de fábrica: lo abre el calibrador
    }

    private static void sensor(Context c, StringBuilder t) throws Exception {
        t.append("Giro que pide Android (no se aplica): ").append(Escena.giro).append("\n");
        CameraManager m = (CameraManager) c.getSystemService(Context.CAMERA_SERVICE);
        for (String id : m.getCameraIdList()) {
            CameraCharacteristics k = m.getCameraCharacteristics(id);
            t.append("Cámara ").append(id).append(": girada ").append(k.get(CameraCharacteristics.SENSOR_ORIENTATION)).append("°, lado ").append(k.get(CameraCharacteristics.LENS_FACING))
                    .append(", sensor ").append(k.get(CameraCharacteristics.SENSOR_INFO_ACTIVE_ARRAY_SIZE)).append("\n");
        }
    }

    private static void ajustes(Context c, StringBuilder t) {
        t.append("\nAjustes cambiados\n");
        for (Map.Entry<String, ?> e : new java.util.TreeMap<>(new Ajuste(c).p.getAll()).entrySet()) t.append("  ").append(e.getKey()).append(" = ").append(e.getValue()).append("\n");
        t.append("\nAjustes de la radio\n");
        try (Cursor q = c.getContentResolver().query(Settings.System.CONTENT_URI, new String[]{"name", "value"}, null, null, null)) {
            List<String> l = new ArrayList<>();
            while (q != null && q.moveToNext()) { String n = q.getString(0); if (n != null && n.matches("(?i).*(avm|360|camera|backcar|mcu|nwd|volume|bright).*")) l.add("  " + n + " = " + q.getString(1)); }
            Collections.sort(l); for (String x : l) t.append(x).append("\n");
        }
    }

    private static void radio(Context c, StringBuilder t) throws Exception {
        t.append("\nRadio\n  ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append(" · ").append(Build.HARDWARE).append(" · API ").append(Build.VERSION.SDK_INT).append("\n  ").append(new Almacen(c).espacio()).append("\n");
        for (String n : new String[]{"com.ivicar.avm", "com.zjinnova.zlink", "com.nwd.kernel", "com.nwd.backcar"}) try { android.content.pm.PackageInfo i = c.getPackageManager().getPackageInfo(n, 0); t.append("  ").append(n).append(" ").append(i.versionName).append(i.applicationInfo.enabled ? "" : " (inhabilitada)").append("\n"); } catch (android.content.pm.PackageManager.NameNotFoundException e) { }
        t.append("\nPropiedades\n");
        orden(null, t, "getprop");
    }

    /** Lo que responde una orden, a un archivo o al resumen. Sin números de serie ni direcciones. */
    private static void orden(File a, StringBuilder t, String... o) {
        try {
            Process p = new ProcessBuilder(o).redirectErrorStream(true).start();
            StringBuilder s = new StringBuilder();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()))) {
                for (String l; (l = r.readLine()) != null; ) if (t == null || l.matches("(?i).*(camera|sensor|nwd|build|hardware|product|tp9950).*") && !l.matches("(?i).*(serial|imei|mac|bssid).*")) s.append(l).append("\n");
            } finally { p.destroy(); }
            if (t != null) t.append(s); else Almacen.escribir(a, s.toString().getBytes("UTF-8"));
        } catch (Exception e) { if (t != null) t.append(e).append("\n"); }
    }

    private static void copiar(File a, File b, long maximo) {
        if (!a.canRead() || a.length() > maximo) return;
        b.getParentFile().mkdirs();
        try (FileInputStream x = new FileInputStream(a); FileOutputStream y = new FileOutputStream(b)) { byte[] q = new byte[65536]; for (int k; (k = x.read(q)) > 0; ) y.write(q, 0, k); y.getFD().sync(); } catch (IOException e) { Registro.falla("informe " + a.getName(), e); }
    }
}
