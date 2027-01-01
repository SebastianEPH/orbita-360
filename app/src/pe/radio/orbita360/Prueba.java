package pe.radio.orbita360;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.ImageFormat;
import android.graphics.Rect;
import android.graphics.YuvImage;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.PixelCopy;
import android.view.SurfaceView;
import android.widget.FrameLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Modo test: el botón «Guardar» de la cámara. Cada toque deja en el USB una carpeta nueva, {@link #CARPETA}/fecha_hora, con lo que entregan las cuatro cámaras en ese instante, lo que se estaba
 * viendo, todas las vistas ya unidas, la calibración en uso y los datos del carro. Con eso se corrigen en la computadora las uniones y la deformación.
 * Las vistas se recorren solo con el carro quieto; andando o en reversa no se le cambia la pantalla a quien maneja. Si se toca la pantalla o el carro se mueve, se deja de recorrer.
 */
final class Prueba {
    static final String CARPETA = "OrbitaPruebas";
    private static final int VERDE = 0xF0137A43, AZUL = 0xF01E6BD6, ROJO = 0xF0A32B22;
    private static final int[] VISTA = {Vistas.CAM_DEL, Vistas.CAM_TRA, Vistas.CAM_IZQ, Vistas.CAM_DER, Vistas.ANCHO, Vistas.ARRIBA_GIRADA};
    private static final String[] NOMBRE = {"vista_adelante", "vista_atras", "vista_izquierda", "vista_derecha", "vista_llantas", "vista_desde_arriba"};
    private static final int GIROS = 8;   // el lugar en 3D, cada 45 grados
    interface Fin { void fin(String hora); }

    private final Vista360 v;
    private final Activity act;
    private final Escena escena;
    private final SurfaceView dibujo;
    private final Runnable volver;
    private final Fin fin;
    private final TextView letrero;
    private final JSONObject datos;
    private final boolean quieto;
    /** Ya no se recorren más vistas. Lo que falte guardar, que no toca la pantalla, sigue. */
    private volatile boolean cortada;
    private boolean recorriendo;

    /** `volver`: deja en la pantalla lo que la persona estaba viendo. `quieto`: se pueden recorrer las vistas. */
    Prueba(Vista360 v, Activity act, Escena e, SurfaceView dibujo, JSONObject datos, boolean quieto, Runnable volver, Fin fin) {
        this.v = v; this.act = act; escena = e; this.dibujo = dibujo; this.datos = datos; this.quieto = quieto; this.volver = volver; this.fin = fin;
        letrero = new TextView(act);
        letrero.setTextSize(20); letrero.setTextColor(0xFFFFFFFF); letrero.setGravity(Gravity.CENTER); letrero.setPadding(px(26), px(14), px(26), px(14));
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.CENTER_HORIZONTAL); l.topMargin = px(88);   // debajo de las direccionales
        v.addView(letrero, l);
        decir("Guardando…", AZUL);
        new Thread(this::guardar, "prueba").start();
    }

    private int px(float x) { return Math.round(x * act.getResources().getDisplayMetrics().density); }
    private void decir(String s, int color) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(px(14)); letrero.setBackground(g); letrero.setText(s); }

    /** Se llama en el hilo de la pantalla: la persona tocó algo, el carro se movió o la cámara se cierra. */
    void cortar() {
        if (cortada) return;
        cortada = true;
        if (recorriendo) { recorriendo = false; volver.run(); }
    }

    private void guardar() {
        File d = null;
        try {
            Bitmap antes = retratar();   // primero lo que se está viendo: es lo que la persona quiso guardar
            YuvImage y = cruda(escena);
            d = Informe.carpeta(act, CARPETA);
            if (d == null) { antes.recycle(); terminar("No encuentro ningún USB. No se guardó nada.\nPonlo, espera unos segundos y toca otra vez «Guardar».", ROJO, null); return; }
            jpg(d, "pantalla", antes);
            camaras(d, y);
            Servicio s = Servicio.yo;
            if (s != null && s.almacen.calibracion().exists()) Almacen.escribir(new File(d, "calibracion.json"), Almacen.leer(s.almacen.calibracion()).getBytes("UTF-8"));
            datos.put("imagen", y.getWidth() + "x" + y.getHeight());
            escribirDatos(d, new JSONArray(), false);
            int vistas = quieto ? recorrer(d) : 0, total = VISTA.length + GIROS;
            File[] todas = d.getParentFile().listFiles(File::isDirectory);
            Registro.anotar("prueba guardada en " + d + " · " + vistas + " de " + total + " vistas");
            terminar("✓  Prueba guardada" + (todas == null ? "" : "  ·  van " + todas.length) + "\n" + Almacen.ahora("dd/MM/yyyy  h:mm:ss a")
                    + "\n" + (vistas == total ? "Las 4 cámaras y todas las vistas" : "Las 4 cámaras y lo que se veía" + (vistas > 0 ? ", más " + vistas + " de " + total + " vistas" : "")) + "\n" + CARPETA + "/" + d.getName(), VERDE, Almacen.ahora("h:mm a"));
        } catch (Exception e) {
            Registro.falla("prueba", e);
            terminar(d == null ? "No hay imagen de las cámaras. No se guardó nada." : "No se pudo guardar completo. Revisa que el USB esté puesto y tenga espacio.\n" + CARPETA + "/" + d.getName(), ROJO, null);
        }
    }

    private void terminar(String s, int color, String hora) {
        act.runOnUiThread(() -> {
            cortar();
            fin.fin(hora);
            decir(s, color);
            letrero.postDelayed(() -> v.removeView(letrero), 7000);
        });
    }

    /** foto_0001.jpg se llama como en las sesiones de fotos, para que fotos.py abra la carpeta tal cual; frame_0 no pierde nada de calidad y lo abre el calibrador. */
    private static void camaras(File d, YuvImage y) throws IOException {
        int w = y.getWidth(), a = y.getHeight() / 4;
        String[] q = {"atras", "izquierda", "derecha", "adelante"};
        for (int k = -1; k < 4; k++) {
            ByteArrayOutputStream o = new ByteArrayOutputStream(1 << 20);
            y.compressToJpeg(k < 0 ? new Rect(0, 0, w, a * 4) : new Rect(0, k * a, w, (k + 1) * a), 96, o);
            Almacen.escribir(new File(d, k < 0 ? "foto_0001.jpg" : "camara_" + q[k] + ".jpg"), o.toByteArray());
        }
        Almacen.escribir(new File(d, "frame_0"), y.getYuvData());
    }

    private int recorrer(File d) throws Exception {
        JSONArray hechas = new JSONArray();
        int total = VISTA.length + GIROS;
        for (int i = 0; i < total && !cortada; i++) {
            final int k = i, grados = (i - VISTA.length) * 360 / GIROS;
            act.runOnUiThread(() -> {
                if (cortada) return;
                recorriendo = true;
                decir("Guardando…  " + (k + 1) + " de " + total + "\nNo toques la pantalla", AZUL);
                if (k < VISTA.length) escena.ver(VISTA[k], false); else { escena.ver(Vistas.VUELTA, false); escena.girar(grados, 0, 1); }
            });
            Thread.sleep(i == VISTA.length ? 1500 : 800);   // al entrar al 3D la cámara viaja 0,7 s
            Bitmap b;
            try { b = retratar(); } catch (Exception e) { if (cortada) break; throw e; }   // se cerró la cámara: lo ya guardado vale
            if (cortada) { b.recycle(); break; }   // puede ser ya otra vista
            String n = i < VISTA.length ? NOMBRE[i] : String.format(java.util.Locale.US, "vista_3d_%03d", grados);
            jpg(d, n, b);
            hechas.put(n);
        }
        escribirDatos(d, hechas, hechas.length() == total);
        return hechas.length();
    }

    private void escribirDatos(File d, JSONArray vistas, boolean completa) throws Exception {
        datos.put("vistas", vistas).put("vistas_completas", completa);
        Almacen.escribir(new File(d, "datos.json"), datos.toString(2).getBytes("UTF-8"));
    }

    /** Lo que se ve, sin los botones. */
    private Bitmap retratar() throws Exception {
        if (dibujo.getWidth() == 0 || !dibujo.getHolder().getSurface().isValid()) throw new IOException("la cámara ya no se ve");
        Bitmap b = Bitmap.createBitmap(dibujo.getWidth(), dibujo.getHeight(), Bitmap.Config.ARGB_8888);
        CompletableFuture<Integer> p = new CompletableFuture<>();
        PixelCopy.request(dibujo, b, p::complete, v.getHandler());
        int r = p.get(4, TimeUnit.SECONDS);
        if (r != PixelCopy.SUCCESS) throw new IOException("no se pudo copiar la pantalla (" + r + ")");
        return b;
    }

    private static void jpg(File d, String n, Bitmap b) throws IOException {
        ByteArrayOutputStream o = new ByteArrayOutputStream(1 << 19);
        b.compress(Bitmap.CompressFormat.JPEG, 92, o); b.recycle();
        Almacen.escribir(new File(d, n + ".jpg"), o.toByteArray());
    }

    private static volatile boolean porPantalla;
    /** Las cuatro cámaras apiladas tal como las entrega la radio, sin pasar por la tarjeta gráfica; si la radio no las da así, lo que se está dibujando. */
    static YuvImage cruda(Escena e) throws Exception {
        Servicio s = Servicio.yo;
        Grabador g = s == null ? null : s.grabador;
        if (g != null && !porPantalla) {
            CompletableFuture<byte[]> p = new CompletableFuture<>();
            g.pedida = p;
            try { byte[] n = p.get(3, TimeUnit.SECONDS); int w = g.anchoCopia; return new YuvImage(n, ImageFormat.NV21, w, n.length * 2 / 3 / w, null); }
            catch (TimeoutException x) { g.pedida = null; porPantalla = true; Registro.anotar("las fotos de las cámaras se toman de la pantalla"); }
        }
        CompletableFuture<Bitmap> p = new CompletableFuture<>();
        e.foto(p::complete);
        Bitmap b = p.get(4, TimeUnit.SECONDS);
        YuvImage y = new YuvImage(Vista360.nv21(b), ImageFormat.NV21, b.getWidth(), b.getHeight(), null);
        b.recycle();
        return y;
    }
}
