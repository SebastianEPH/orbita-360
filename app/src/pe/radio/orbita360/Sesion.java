package pe.radio.orbita360;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.widget.FrameLayout;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Fotos seguidas de las cuatro cámaras, tal como llegan, para calibrar en la computadora (config-360-rav4/auto/fotos.py). Con el carro quieto.
 * La persona la empieza desde el menú y la termina tocando el letrero; también termina al cerrar la cámara o al llegar a {@link #MAXIMO}.
 */
final class Sesion {
    static final String CARPETA = "OrbitaCalibracion";
    private static final int MAXIMO = 300;   // unos 400 MB
    private final Vista360 v;
    private final Activity act;
    private final Escena escena;
    private final Runnable alTerminar;
    private final int cada;
    private final TextView letrero;
    private File d;
    private int fotos, fallos;
    private volatile boolean fin;

    static Sesion empezar(Vista360 v, Activity act, Escena e, Runnable alTerminar) { return new Sesion(v, act, e, alTerminar); }

    private Sesion(Vista360 v, Activity act, Escena e, Runnable alTerminar) {
        this.v = v; this.act = act; escena = e; this.alTerminar = alTerminar;
        cada = new Ajuste(act).num("cada_foto") * 1000;
        float k = act.getResources().getDisplayMetrics().density;
        letrero = new TextView(act);
        letrero.setTextSize(20); letrero.setTextColor(0xFFFFFFFF); letrero.setPadding(Math.round(26 * k), Math.round(16 * k), Math.round(26 * k), Math.round(16 * k));
        GradientDrawable g = new GradientDrawable(); g.setColor(0xF01E6BD6); g.setCornerRadius(14 * k); letrero.setBackground(g);
        letrero.setOnClickListener(x -> terminar());
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL); l.topMargin = Math.round(16 * k);
        v.addView(letrero, l);
        letrero.setText("Buscando el USB…");
        new Thread(this::tomar, "sesion").start();
    }

    private void decir(String s) { act.runOnUiThread(() -> { if (!fin) letrero.setText(s); }); }

    /** En su propio hilo hasta el final: una foto nunca se encima con la siguiente. */
    private void tomar() {
        d = Informe.carpeta(act, CARPETA);
        if (d == null) { cerrar("No encuentro ningún USB", "Pon un USB en la radio, espera unos segundos y vuelve a empezar."); return; }
        Servicio s = Servicio.yo;
        try { if (s != null && s.almacen.calibracion().exists()) Almacen.escribir(new File(d, "calibracion.json"), Almacen.leer(s.almacen.calibracion()).getBytes("UTF-8")); } catch (Exception e) { Registro.falla("calibración para la sesión", e); }
        Registro.anotar("fotos para calibrar: una cada " + cada / 1000 + " s en " + d);
        while (!fin && fotos < MAXIMO && fallos < 3) {
            long t = System.currentTimeMillis();
            try { Almacen.escribir(new File(d, String.format(java.util.Locale.US, "foto_%04d.jpg", fotos + 1)), foto()); fotos++; fallos = 0; decir("Fotos para calibrar: " + fotos + "   ·   Toca aquí para terminar"); }
            catch (Exception e) { fallos++; Registro.falla("foto para calibrar", e); }
            synchronized (this) { long falta = cada - (System.currentTimeMillis() - t); if (!fin && falta > 0) try { wait(falta); } catch (InterruptedException e) { break; } }
        }
        Registro.anotar("fotos para calibrar: " + fotos + " guardadas");
        cerrar(fallos >= 3 ? "Se detuvo" : "Fotos guardadas", (fallos >= 3 ? "No se pudo seguir guardando. Revisa que el USB tenga espacio.\n\n" : "")
                + (fotos == 1 ? "1 foto" : fotos + " fotos") + " en el USB, en la carpeta " + CARPETA + "/" + d.getName() + ".");
    }

    /** Lo que entrega la cámara, sin pasar por la tarjeta gráfica; si la radio no lo da, lo que se está dibujando. */
    private byte[] foto() throws Exception {
        Servicio s = Servicio.yo;
        ByteArrayOutputStream o = new ByteArrayOutputStream(2 << 20);
        Grabador g = s == null ? null : s.grabador;
        if (g != null && !porPantalla) {
            CompletableFuture<byte[]> p = new CompletableFuture<>();
            g.pedida = p;
            try { byte[] n = p.get(3, TimeUnit.SECONDS); int w = g.anchoCopia, h = n.length * 2 / 3 / w; new YuvImage(n, ImageFormat.NV21, w, h, null).compressToJpeg(new Rect(0, 0, w, h), 96, o); return o.toByteArray(); }
            catch (java.util.concurrent.TimeoutException e) { g.pedida = null; porPantalla = true; Registro.anotar("fotos para calibrar: se toman de la pantalla"); }
        }
        CompletableFuture<Bitmap> p = new CompletableFuture<>();
        escena.foto(p::complete);
        Bitmap b = p.get(4, TimeUnit.SECONDS);
        b.compress(Bitmap.CompressFormat.JPEG, 96, o); b.recycle();
        return o.toByteArray();
    }
    private boolean porPantalla;

    void terminar() { synchronized (this) { fin = true; notifyAll(); } }

    private void cerrar(String t, String m) {
        fin = true;
        act.runOnUiThread(() -> {
            v.removeView(letrero); alTerminar.run();
            if (!act.isFinishing() && !act.isDestroyed()) new AlertDialog.Builder(act, android.R.style.Theme_DeviceDefault_Dialog_Alert).setTitle(t).setMessage(m).setPositiveButton("Listo", null).show();
        });
    }
}
