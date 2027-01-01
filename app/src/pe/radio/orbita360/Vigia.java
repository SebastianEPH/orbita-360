package pe.radio.orbita360;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Vigila los congelones: si el hilo de la pantalla o el que dibuja no responden, anota qué estaban haciendo y qué hilos ocupaban el procesador. */
public final class Vigia {
    private static volatile long pulso;
    /** El hilo que dibuja avisa al empezar cada cuadro (ahora) y al terminarlo (0). */
    public static volatile long cuadroDesde;
    public static volatile Thread dibujo;
    private static boolean andando;
    private Vigia() { }

    public static synchronized void iniciar(final Context c) {
        if (andando) return;
        andando = true;
        ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
        ((ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(m);
        Registro.anotar("memoria: " + m.totalMem / 1048576 + " MB, libres " + m.availMem / 1048576 + " MB · " + Runtime.getRuntime().availableProcessors() + " núcleos");
        final Handler ui = new Handler(Looper.getMainLooper());
        final Runnable late = () -> pulso = 0;
        Thread t = new Thread(() -> {
            long cuenta = 0; Map<String, Long> antes = hilos();
            boolean dicho = false, dichoGl = false;
            for (;;) {
                SystemClock.sleep(120);
                long ya = SystemClock.uptimeMillis();
                if (pulso == 0) { pulso = ya; dicho = false; ui.post(late); }
                else if (!dicho && ya - pulso > 500) { dicho = true; Registro.anotar("CONGELADA la pantalla " + (ya - pulso) + " ms en " + pila(Looper.getMainLooper().getThread()) + quienes(antes)); }
                long q = cuadroDesde;
                if (q == 0) dichoGl = false;
                else if (!dichoGl && ya - q > 400) { dichoGl = true; Registro.anotar("CONGELADO el dibujo " + (ya - q) + " ms en " + pila(dibujo) + quienes(antes)); }
                if (ya - cuenta > 1000) { cuenta = ya; antes = hilos(); }
            }
        }, "vigia");
        t.setDaemon(true); t.setPriority(Thread.MAX_PRIORITY);
        t.start();
    }

    private static String pila(Thread t) {
        if (t == null) return "?";
        StringBuilder s = new StringBuilder();
        StackTraceElement[] p = t.getStackTrace();
        for (int i = 0; i < Math.min(9, p.length); i++) s.append(i == 0 ? "" : " < ").append(p[i].getClassName().replaceAll(".*\\.", "")).append('.').append(p[i].getMethodName()).append(':').append(p[i].getLineNumber());
        return s.toString();
    }

    /** Tiempo de procesador de cada hilo de la app, en centésimas de segundo. */
    private static Map<String, Long> hilos() {
        Map<String, Long> r = new HashMap<>();
        File[] f = new File("/proc/self/task").listFiles();
        if (f != null) for (File x : f) try (BufferedReader b = new BufferedReader(new FileReader(new File(x, "stat")))) {
            String l = b.readLine(); int k = l.lastIndexOf(')'); String[] q = l.substring(k + 2).split(" ");
            r.put(l.substring(l.indexOf('(') + 1, k) + "#" + x.getName(), Long.parseLong(q[11]) + Long.parseLong(q[12]));
        } catch (Exception e) { }
        return r;
    }
    private static String quienes(Map<String, Long> antes) {
        List<long[]> l = new ArrayList<>(); List<String> n = new ArrayList<>();
        for (Map.Entry<String, Long> e : hilos().entrySet()) { Long a = antes.get(e.getKey()); long d = e.getValue() - (a == null ? 0 : a); if (d > 5) { l.add(new long[]{d, n.size()}); n.add(e.getKey()); } }
        Collections.sort(l, (a, b) -> Long.compare(b[0], a[0]));
        StringBuilder s = new StringBuilder(" · procesador:");
        for (int i = 0; i < Math.min(5, l.size()); i++) s.append(' ').append(n.get((int) l.get(i)[1])).append('=').append(l.get(i)[0] * 10).append("ms");
        return s.toString();
    }
}
