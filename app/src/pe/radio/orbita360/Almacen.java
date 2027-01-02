package pe.radio.orbita360;

import android.content.Context;
import android.os.Environment;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Dónde van los videos y las fotos (el USB si hay uno; si no, la radio) y el borrado de lo más viejo cuando falta espacio. */
final class Almacen {
    /** Al final del nombre de la carpeta: no se borra sola. */
    static final String PROTEGIDO = "_protegido";
    private static final long GB = 1L << 30;
    private final Context c;
    /** Carpeta de sus videos: «video» los del 360, «cam» los de {@link CamAparte}. */
    private final String tipo;
    /** -1 = el USB si hay; 0 = siempre la radio; 1 = solo el USB. */
    volatile int memoria = -1;
    Almacen(Context c) { this(c, "video"); }
    Almacen(Context c, String tipo) { this.c = c.getApplicationContext(); this.tipo = tipo; }

    /** Carpetas propias en cada memoria: no necesitan permisos. La primera es la de la radio. */
    private List<File> memorias() {
        List<File> r = new ArrayList<>();
        for (File f : c.getExternalFilesDirs(null)) if (f != null && Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState(f))) r.add(f);
        return r;
    }

    File destino() { List<File> m = memorias(); return m.isEmpty() || memoria == 1 && m.size() < 2 ? null : m.get(memoria == 0 ? 0 : m.size() - 1); }
    boolean usb() { return memorias().size() > 1; }

    static String ahora(String f) { return new SimpleDateFormat(f, Locale.US).format(new Date()); }

    private File nuevo(String tipo, String ext) throws IOException {
        File d = destino();
        if (d == null) throw new IOException("No hay memoria donde guardar");
        d = new File(d, tipo + "/" + ahora("yyyy-MM-dd"));
        if (!d.isDirectory() && !d.mkdirs()) throw new IOException("No se pudo crear " + d);
        return new File(d, ahora("HH-mm-ss") + ext);
    }
    /** Carpeta nueva para un tramo de las cuatro cámaras, con la calibración de ese momento. */
    File video() throws IOException {
        File d = nuevo(tipo, "");
        if (!d.mkdir()) throw new IOException("No se pudo crear " + d);
        File k = calibracion();
        if (k.exists() && tipo.equals("video")) escribir(new File(d, "calibracion.json"), leer(k).getBytes("UTF-8"));
        return d;
    }
    static boolean protegido(File f) { return f.getName().replace(".ts", "").endsWith(PROTEGIDO); }
    static long tamano(File f) { if (!f.isDirectory()) return f.length(); long n = 0; File[] h = f.listFiles(); if (h != null) for (File x : h) n += x.length(); return n; }
    File foto() throws IOException { return nuevo("foto", ".jpg"); }

    /** Espacio que nunca se ocupa: 4 GB, o la décima parte en memorias chicas. */
    private static long reserva(File d) { return Math.min(4 * GB, d.getTotalSpace() / 10); }

    /** Borra los videos más viejos sin proteger hasta que quede sitio. Devuelve si se puede grabar. */
    boolean hacerSitio() {
        File d = destino();
        if (d == null) return false;
        List<File> v = lista("video"); v.addAll(lista("cam")); v.sort(NUEVOS);   // comparten memoria: se va lo más viejo, sea de quien sea
        for (int i = v.size() - 1; i >= 0 && d.getUsableSpace() < reserva(d); i--)
            if (!protegido(v.get(i)) && v.get(i).getPath().startsWith(d.getPath())) borrar(v.get(i));
        return d.getUsableSpace() > reserva(d) / 2;
    }

    /** Un video (su carpeta) o una foto. */
    static void borrar(File f) { if (f.isDirectory()) { File[] h = f.listFiles(); if (h != null) for (File x : h) if (x.isFile()) x.delete(); } if (f.delete()) { File p = f.getParentFile(); String[] q = p.list(); if (q != null && q.length == 0) p.delete(); } }

    /** Todo lo guardado en cualquier memoria, lo más nuevo primero. */
    List<File> lista(String tipo) {
        List<File> r = new ArrayList<>();
        for (File m : memorias()) {
            File[] dias = new File(m, tipo).listFiles();
            if (dias != null) for (File d : dias) { File[] f = d.listFiles(); if (f != null) r.addAll(Arrays.asList(f)); }
        }
        r.sort(NUEVOS);
        return r;
    }

    private static final java.util.Comparator<File> NUEVOS = (a, b) -> (b.getParentFile().getName() + b.getName()).compareTo(a.getParentFile().getName() + a.getName());

    String espacio() {
        File d = destino();
        return d == null ? "Sin memoria" : String.format(Locale.US, "%s · %.1f GB libres de %.0f", usb() ? "USB" : "Memoria de la radio", d.getUsableSpace() / 1e9, d.getTotalSpace() / 1e9);
    }

    // ======================= calibración =======================
    File calibracion() { return new File(c.getFilesDir(), "calibracion.json"); }
    File anterior() { return new File(c.getFilesDir(), "calibracion_anterior.json"); }

    /** Carpeta «Orbita360» del USB y de la memoria de la radio: ahí se deja calibracion.json. */
    List<File> entradas() {
        List<File> r = new ArrayList<>();
        List<File> m = memorias();
        for (int i = m.size() - 1; i >= 0; i--) {
            File f = m.get(i); int k = f.getPath().indexOf("/Android/data/");
            if (k > 0) r.add(new File(f.getPath().substring(0, k), "Orbita360"));
            r.add(f);
        }
        return r;
    }

    File calibracionNueva() { for (File d : entradas()) { File f = new File(d, "calibracion.json"); if (f.canRead()) return f; } return null; }

    /** La del USB si es más nueva que la que hay puesta y que la anterior (si la persona volvió atrás, no se le insiste). null = nada que cambiar. */
    File calibracionMasNueva() {
        String tengo = "";
        for (File f : new File[]{calibracion(), anterior()}) if (f.exists()) try { String x = new Calibracion(leer(f)).fecha; if (x.compareTo(tengo) > 0) tengo = x; } catch (Exception e) { }
        File mejor = null;
        for (File d : entradas()) { File f = new File(d, "calibracion.json"); if (f.canRead()) try { String x = new Calibracion(leer(f)).fecha; if (x.compareTo(tengo) > 0) { tengo = x; mejor = f; } } catch (Exception e) { } }
        return mejor;
    }

    Calibracion cargar() {
        for (File f : new File[]{calibracion(), anterior()}) if (f.exists()) try { return new Calibracion(leer(f)); } catch (Exception e) { android.util.Log.e("Almacen", "calibración " + f, e); }
        return null;
    }

    /** Revisa el archivo antes de ponerlo y guarda la calibración que había. */
    Calibracion importar(File de) throws Exception {
        String t = leer(de);
        Calibracion k = new Calibracion(t);
        if (calibracion().exists()) escribir(anterior(), leer(calibracion()).getBytes("UTF-8"));
        escribir(calibracion(), t.getBytes("UTF-8"));
        return k;
    }

    Calibracion volver() throws Exception {
        String a = leer(anterior()), b = leer(calibracion());
        Calibracion k = new Calibracion(a);
        escribir(calibracion(), a.getBytes("UTF-8")); escribir(anterior(), b.getBytes("UTF-8"));
        return k;
    }

    static String leer(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[8192];
            for (int n; (n = in.read(b)) > 0; ) { o.write(b, 0, n); if (o.size() > 2000000) throw new IOException("El archivo es demasiado grande"); }
            return o.toString("UTF-8");
        }
    }

    /** Escribe aparte y cambia el nombre al final: si se corta la luz, queda el archivo anterior completo. */
    static void escribir(File f, byte[] d) throws IOException {
        File t = new File(f.getPath() + ".tmp");
        try (FileOutputStream o = new FileOutputStream(t)) { o.write(d); o.getFD().sync(); }
        if (!t.renameTo(f)) throw new IOException("No se pudo guardar " + f.getName());
    }
}
