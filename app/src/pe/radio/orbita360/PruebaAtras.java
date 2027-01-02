package pe.radio.orbita360;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.SurfaceTexture;
import android.graphics.YuvImage;
import android.graphics.drawable.GradientDrawable;
import android.hardware.camera2.CameraCaptureSession;
import android.hardware.camera2.CameraDevice;
import android.hardware.camera2.CameraManager;
import android.hardware.camera2.CaptureRequest;
import android.media.Image;
import android.media.ImageReader;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.util.Collections;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Prueba la otra entrada de cámara de la radio: el RCA amarillo (chip TP9950, cámara 0 de Android), que es independiente del puerto de las cuatro. La abre la app, sin ninguna señal de reversa.
 * Busca en qué entrada y modo hay imagen, comprueba si puede andar a la vez que las cuatro del 360 y deja verla en vivo a pantalla completa. Todo lo que llegó sale en una lista con su foto: la persona elige una, la deja por defecto (se recuerda, con su imagen) y puede tomar capturas. Al terminar, todo queda como estaba.
 */
public final class PruebaAtras extends Activity {
    private static final String ATRAS = "0", CUATRO = "1", CARPETA = "OrbitaPruebaAtras";
    private static final String CANAL = "persist.vendor.sensor.back.channel", MODO = "persist.vendor.sensor.back.mode";
    /** El primero es el de las cámaras de 1080p del dueño. */
    private static final String[][] MODOS = {{"1080p_25fps", "AHD 1080p a 25"}, {"1080p_30fps", "AHD 1080p a 30"}, {"tvi_1080p_25fps", "TVI 1080p a 25"}, {"tvi_1080p_30fps", "TVI 1080p a 30"},
            {"720p_25fps", "AHD 720p a 25"}, {"720p_30fps", "AHD 720p a 30"}, {"tvi_720p_25fps", "TVI 720p a 25"}, {"tvi_720p_30fps", "TVI 720p a 30"}};
    private static final int TEXTO = 0xFFF0F3F5, TENUE = 0xFF9AA5AD, CAJA = 0xFF191D20, AZUL = 0xFF1E8CFF, VERDE = 0xFF137A43, GRIS = 0xFF2A3035;

    private FrameLayout raiz;
    private ImageView imagen;
    private TextView estado, buscar, vivo, defecto;
    private LinearLayout lista;
    /** La que se toca en la lista; sin ninguna, la que está por defecto. */
    private volatile int entrada; private volatile String modo, nombre; private volatile byte[] foto; private View marcada;
    /** Carpeta de las capturas de esta vez. */
    private File capturas;
    private TextureView pantalla;
    private volatile boolean corre, parar;
    private volatile String motivo;
    private HandlerThread hilo;
    private Handler h;

    private int px(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private TextView texto(String s, int sp, int c) { TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(c); return t; }
    private static GradientDrawable caja(int c, int r) { GradientDrawable g = new GradientDrawable(); g.setColor(c); g.setCornerRadius(r); return g; }
    private TextView boton(String s, int c, Runnable r) {
        TextView t = texto(s, 21, 0xFFFFFFFF); t.setGravity(Gravity.CENTER); t.setBackground(caja(c, px(14))); t.setOnClickListener(x -> r.run());
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, px(66)); l.topMargin = px(12); t.setLayoutParams(l); return t;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        raiz = new FrameLayout(this); raiz.setBackgroundColor(0xFF000000);
        LinearLayout v = new LinearLayout(this); v.setPadding(px(24), px(20), px(24), px(20));
        LinearLayout i = new LinearLayout(this); i.setOrientation(LinearLayout.VERTICAL);
        i.addView(texto("Cámara de atrás · entradas de video", 26, TEXTO));
        FrameLayout m = new FrameLayout(this); m.setBackground(caja(CAJA, px(14))); imagen = new ImageView(this); m.addView(imagen, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams lm = new LinearLayout.LayoutParams(-1, px(432)); lm.topMargin = px(14); i.addView(m, lm);
        estado = texto("", 19, TENUE); estado.setPadding(0, px(16), 0, 0); i.addView(estado, new LinearLayout.LayoutParams(-1, 0, 1));
        v.addView(i, new LinearLayout.LayoutParams(px(768), -1));
        LinearLayout d = new LinearLayout(this); d.setOrientation(LinearLayout.VERTICAL);
        ScrollView sc = new ScrollView(this); lista = new LinearLayout(this); lista.setOrientation(LinearLayout.VERTICAL); sc.addView(lista); d.addView(sc, new LinearLayout.LayoutParams(-1, 0, 1));
        buscar = boton("Buscar imagen", AZUL, () -> { if (corre) cortar("La detuviste"); else empezar(this::probar); }); d.addView(buscar);
        vivo = boton("Ver en vivo", VERDE, () -> { if (!corre) empezar(this::enVivo); }); d.addView(vivo);
        defecto = boton("Dejar por defecto", AZUL, () -> { if (!corre) { dejar(); reposo(); estado.setText(porDefecto() + "\n\nQueda guardada aunque apagues la radio."); } }); d.addView(defecto);
        d.addView(boton("Salir", GRIS, this::finish));
        LinearLayout.LayoutParams ld = new LinearLayout.LayoutParams(0, -1, 1); ld.leftMargin = px(28); v.addView(d, ld);
        raiz.addView(v, new FrameLayout.LayoutParams(-1, -1));
        setContentView(raiz);
        String guia = "Conecta la cámara a una entrada de video y dale corriente. No hace falta el cable de reversa.\n\nToca «Buscar imagen»: revisa las 4 entradas y te dice en cuál está.";
        if (hayDefecto()) {
            entrada = p().getInt("entrada", 0); modo = p().getString("modo", ""); nombre = p().getString("nombre", "");
            Bitmap f = BitmapFactory.decodeFile(fotoDefecto().getPath()); if (f != null) imagen.setImageBitmap(f);
            guia = porDefecto() + "\n\nToca «Ver en vivo» para verla, o «Buscar imagen» para buscar otra vez.";
        }
        estado.setText(guia);
        reposo();
    }
    private SharedPreferences p() { return getSharedPreferences("prueba_atras", MODE_PRIVATE); }
    private boolean hayDefecto() { return p().getBoolean("defecto", false); }
    private boolean esDefecto() { return hayDefecto() && p().getInt("entrada", -1) == entrada && p().getString("modo", "").equals(modo); }
    private File fotoDefecto() { return new File(getFilesDir(), "atras_defecto.jpg"); }
    private String porDefecto() { return "★  POR DEFECTO: entrada " + p().getInt("entrada", 0) + " · " + p().getString("nombre", ""); }
    private void dejar() {
        p().edit().putInt("entrada", entrada).putString("modo", modo).putString("nombre", nombre).putBoolean("defecto", true).commit();
        if (foto != null) try { Almacen.escribir(fotoDefecto(), foto); } catch (java.io.IOException e) { Registro.falla("foto de la cámara por defecto", e); } else fotoDefecto().delete();
        Registro.anotar("cámara de atrás por defecto: entrada " + entrada + " · " + modo);
    }
    private void reposo() {
        buscar.setText("Buscar imagen");
        vivo.setVisibility(modo == null ? View.GONE : View.VISIBLE); vivo.setText("Ver en vivo · entrada " + entrada);
        defecto.setVisibility(modo == null ? View.GONE : View.VISIBLE); defecto.setText(esDefecto() ? "★ Entrada " + entrada + " por defecto" : "Dejar entrada " + entrada + " por defecto"); defecto.setBackground(caja(esDefecto() ? GRIS : AZUL, px(14)));
    }
    private void elegir(PruebaCamara.Resultado x, View f) {
        entrada = x.entrada; modo = x.modo; nombre = x.nombre; foto = x.jpg;
        if (marcada != null) marcada.setBackground(caja(CAJA, px(12)));
        marcada = f; f.setBackground(caja(0xFF1B4F80, px(12)));
        imagen.setImageBitmap(BitmapFactory.decodeByteArray(x.jpg, 0, x.jpg.length));
    }
    /** Una fila por cada entrada que mandó algo, aunque la app dude: la persona ve la foto y decide. Las que se ven, primero. */
    private void agregar(PruebaCamara.Resultado x, Bitmap b) {
        LinearLayout f = new LinearLayout(this); f.setGravity(Gravity.CENTER_VERTICAL); f.setBackground(caja(CAJA, px(12))); f.setPadding(px(8), px(8), px(8), px(8));
        ImageView v = new ImageView(this); v.setImageBitmap(b); f.addView(v, new LinearLayout.LayoutParams(px(142), px(80)));
        TextView t = texto("Entrada " + x.entrada + "\n" + x.nombre + "\n" + (x.seVe() ? "✓ Hay imagen" : "No se distingue"), 17, x.seVe() ? TEXTO : TENUE); t.setPadding(px(14), 0, 0, 0); f.addView(t);
        f.setOnClickListener(q -> { if (corre) return; elegir(x, f); reposo(); estado.setText("Elegiste la entrada " + x.entrada + " · " + x.nombre + ".\n\nMírala en vivo, o déjala por defecto."); });
        f.setTag(x);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2); l.bottomMargin = px(10);
        int donde = lista.getChildCount();
        if (x.seVe()) for (donde = 0; donde < lista.getChildCount() && ((PruebaCamara.Resultado) lista.getChildAt(donde).getTag()).seVe(); ) donde++;
        lista.addView(f, donde, l);
    }

    /** En el USB; si no hay, en la memoria de la radio. */
    private File carpeta() {
        File d = Informe.carpeta(getApplicationContext(), CARPETA);
        if (d == null) { d = new File(getExternalFilesDir(null), CARPETA + "/" + Almacen.ahora("yyyy-MM-dd_HH-mm-ss")); if (!d.mkdirs() && !d.isDirectory()) return null; }
        return d;
    }
    private static String donde(File d) { return d.getPath().contains("/emulated/") ? "la memoria de la radio (no hay USB)" : "el USB, en " + CARPETA + "/" + d.getName(); }

    @Override public void onWindowFocusChanged(boolean si) {
        super.onWindowFocusChanged(si);
        if (si) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
    }
    @Override protected void onStart() { super.onStart(); PruebaCamara.viendo = true; }
    @Override protected void onStop() { super.onStop(); PruebaCamara.viendo = false; cortar("Se salió de la prueba"); }
    @Override public void onBackPressed() { if (corre) cortar("La detuviste"); else super.onBackPressed(); }

    private void cortar(String por) { if (corre && !parar) { motivo = por; parar = true; decir("Dejando todo como estaba…"); } }
    private void decir(String s) { runOnUiThread(() -> estado.setText(s)); }
    private boolean esperar(long ms) {
        for (long t = SystemClock.elapsedRealtime(); !parar && SystemClock.elapsedRealtime() - t < ms; SystemClock.sleep(40)) { String no = PruebaCamara.impide(); if (no != null) cortar(no); }
        return !parar;
    }

    /** Todo lo que usa la cámara pasa por aquí: se la pide al 360 y, pase lo que pase, al final se la devuelve. */
    private void empezar(java.util.function.Supplier<String> tarea) {
        String no = PruebaCamara.impide();
        if (no != null) { estado.setText(no + ". La prueba solo se hace con el carro quieto."); return; }
        if (checkSelfPermission("android.permission.CAMERA") != android.content.pm.PackageManager.PERMISSION_GRANTED) { requestPermissions(new String[]{"android.permission.CAMERA"}, 1); return; }
        corre = true; parar = false; motivo = null;
        buscar.setText("Detener"); vivo.setVisibility(View.GONE); defecto.setVisibility(View.GONE); estado.setTextColor(TEXTO);
        new Thread(() -> {
            hilo = new HandlerThread("prueba-atras2"); hilo.start(); h = new Handler(hilo.getLooper());
            Servicio.prestar(true);
            String fin;
            try { decir("Soltando la cámara…"); guardar(); esperar(900); fin = tarea.get(); } catch (RuntimeException e) { Registro.falla("cámara de atrás", e); fin = "Falló: " + e; }
            if (!restaurar()) fin += "\n\nLa radio no dejó reponer el modo de esta entrada. No afecta a las cámaras del 360.";
            Servicio.prestar(false);
            hilo.quitSafely();
            final String z = fin;
            runOnUiThread(() -> { corre = false; reposo(); estado.setText(z); });
        }, "prueba-atras").start();
    }

    // ======================= buscar =======================
    private String probar() {
        Context c = getApplicationContext();
        StringBuilder t = new StringBuilder("Cámara de atrás (RCA amarillo, cámara 0) · Órbita ").append(Act.currentVersion(c)).append("\n").append(Almacen.ahora("yyyy-MM-dd HH:mm:ss")).append("\nAntes de empezar: ").append(actual()).append("\n\n");
        File d = carpeta();
        PruebaCamara.Resultado mejor = null;
        boolean deja = true, senal = false; int cuadros = 0, n = 0; String falla = null;
        runOnUiThread(() -> { imagen.setImageBitmap(null); lista.removeAllViews(); marcada = null; });
        // un modo en las cuatro entradas; solo si ninguna da imagen se pasa al siguiente
        for (int k = 0; k < MODOS.length && mejor == null && deja && !parar; k++) for (int e = 0; e < 4 && !parar; e++) {
            PruebaCamara.Resultado x = new PruebaCamara.Resultado(); x.entrada = e; x.modo = MODOS[k][0]; x.nombre = MODOS[k][1];
            decir("Buscando · " + ++n + " de " + 4 * MODOS.length + "\nEntrada " + e + " · " + x.nombre);
            if (!poner("" + e, x.modo)) { deja = false; t.append("La radio no dejó cambiar el modo (sigue en ").append(actual()).append(")\n"); break; }
            try { mirar(x); } catch (Exception q) { x.falla = q.getMessage() == null ? q.toString() : q.getMessage(); falla = x.falla; }
            if (parar) break;
            cuadros += x.cuadros; senal |= "true".equals(x.senal);
            t.append(String.format(Locale.US, "Entrada %d · %-16s · %s · cuadros %d · señal %s · luz %.0f · contraste %.0f · parecido %.2f%s\n", e, x.modo, x.seVe() ? "SE VE" : x.cuadros > 0 ? "no se ve" : "nada  ", x.cuadros, x.senal.isEmpty() ? "?" : x.senal, x.luz, x.contraste, x.parecido, x.falla == null ? "" : " · " + x.falla));
            if (x.jpg != null && d != null) try { Almacen.escribir(new File(d, "entrada" + e + "_" + x.modo + (x.seVe() ? "_SE_VE" : "") + ".jpg"), x.jpg); } catch (Exception q) { d = null; }
            if (x.jpg != null) { BitmapFactory.Options o = new BitmapFactory.Options(); o.inSampleSize = 8; Bitmap m = BitmapFactory.decodeByteArray(x.jpg, 0, x.jpg.length, o); runOnUiThread(() -> agregar(x, m)); }
            if (x.seVe() && (mejor == null || x.contraste > mejor.contraste)) mejor = x;
        }
        String juntas = null;
        if (mejor != null) { final PruebaCamara.Resultado x = mejor; runOnUiThread(() -> { for (int i = 0; i < lista.getChildCount(); i++) if (lista.getChildAt(i).getTag() == x) elegir(x, lista.getChildAt(i)); }); }
        if (mejor != null && !parar) {
            decir("✓  HAY IMAGEN en la entrada " + mejor.entrada + "\nAhora se prueba a la vez que las cuatro del 360…");
            juntas = aLaVez(mejor, t);
        }
        t.append(motivo == null ? "" : "\nSe cortó: " + motivo + "\n");
        boolean guardado = false;
        if (d != null) try { Almacen.escribir(new File(d, "resultado.txt"), t.toString().getBytes("UTF-8")); guardado = true; } catch (Exception q) { Registro.falla("resultado de la cámara de atrás", q); }
        Registro.anotar("cámara de atrás, resultado:\n" + t);
        String s = !deja ? "La radio no dejó cambiar el modo de esta entrada. No se pudo probar."
                : mejor != null ? "✓  HAY IMAGEN EN LA ENTRADA " + mejor.entrada + " · " + mejor.nombre + (juntas == null ? "" : "\n" + juntas) + "\nSi no es esa, toca otra de la lista. Después, «Dejar por defecto»."
                : motivo != null ? motivo + ". La prueba quedó a medias."
                : senal ? "La radio notó una señal, pero ninguna imagen se entendió. Revisa la tierra y que el video esté en el centro del RCA."
                : cuadros > 0 ? "Las entradas abren, pero no distingo ninguna imagen. Mira las fotos de la lista: si alguna es tu cámara, tócala. Si no, revisa que le lleguen 5 V."
                : "La entrada no dio nada" + (falla == null ? "." : ": " + falla + ".");
        return s + "\n\n" + (guardado ? "Fotos guardadas en " + donde(d) + "." : "Las fotos no se pudieron guardar.");
    }

    /** Las cuatro primero solas y después las dos cámaras juntas: se cuentan los cuadros de cada una. */
    private String aLaVez(PruebaCamara.Resultado x, StringBuilder t) {
        Tipo tipo = Tipo.de(new Ajuste(this));
        Toma a = null, b = null;
        try {
            if (!poner("" + x.entrada, x.modo)) return "No se pudo probar junto con el 360.";
            a = new Toma(CUATRO, tipo.ancho, tipo.alto);
            esperar(1500); int a0 = a.llegaron; esperar(3000); int solas = a.llegaron - a0;
            t.append("\nEl 360 solo: ").append(solas).append(" cuadros en 3 s\n");
            if (solas < 15) return "Falta probarla junto con el 360: ahora las cuatro no dan imagen.";
            b = new Toma(ATRAS, ancho(x.modo), alto(x.modo));
            esperar(1500); int a1 = a.llegaron, b1 = b.llegaron; esperar(3000); int na = a.llegaron - a1, nb = b.llegaron - b1;
            t.append("Juntas: 360 ").append(na).append(" · atrás ").append(nb).append(" cuadros en 3 s").append(a.perdida || b.perdida ? " · una se cerró" : "").append("\n");
            if (parar) return null;
            return na > solas * .8f && nb > 60 ? "✓  Funciona a la vez que el 360." : na > 15 && nb > 15 ? "Funciona a la vez que el 360, pero más lento." : "✗  No funciona a la vez que el 360: habría que cambiar de una a otra.";
        } catch (Exception e) {
            t.append("Junto con el 360: ").append(e).append("\n");
            return a == null ? "Falta probarla junto con el 360: las cuatro no abrieron." : "✗  No funciona a la vez que el 360: habría que cambiar de una a otra.";
        } finally { if (b != null) b.cerrar(); if (a != null) a.cerrar(); }
    }

    private static int ancho(String modo) { return modo.contains("1080") ? 1920 : 1280; }
    private static int alto(String modo) { return modo.contains("1080") ? 1080 : 720; }

    private void mirar(PruebaCamara.Resultado x) throws Exception {
        Toma a = new Toma(ATRAS, ancho(x.modo), alto(x.modo));
        try {
            for (int i = 0; i < 12 && esperar(200); i++) {
                YuvImage y = a.ultima; a.ultima = null;
                if (y != null) { PruebaCamara.medir(x, y); byte[] j = x.jpg; BitmapFactory.Options o = new BitmapFactory.Options(); o.inSampleSize = 2; Bitmap m = BitmapFactory.decodeByteArray(j, 0, j.length, o); runOnUiThread(() -> imagen.setImageBitmap(m)); }
                if (a.perdida) throw new IllegalStateException("otra app se llevó la cámara");
                if (x.jpg != null && a.llegaron > 30) break;
            }
            x.cuadros = a.llegaron; x.senal = ModoSensor.leer("sys.back.signal");
        } finally { a.cerrar(); }
    }

    // ======================= en vivo =======================
    private String enVivo() {
        final String modo = this.modo; final int e = entrada;
        if (!poner("" + e, modo)) return "La radio no dejó cambiar el modo de esta entrada.";
        CompletableFuture<SurfaceTexture> lista = new CompletableFuture<>();
        runOnUiThread(() -> {
            pantalla = new TextureView(this);
            java.util.Arrays.fill(puesto, 0);
            pantalla.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
                @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int w, int a) { lista.complete(s); }
                @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int w, int a) { }
                @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { return false; }   // la suelta quien la usa, después de cerrar la cámara
                @Override public void onSurfaceTextureUpdated(SurfaceTexture s) { derecha(s); }
            });
            int w = raiz.getWidth(); raiz.addView(pantalla, new FrameLayout.LayoutParams(w, w * 9 / 16, Gravity.CENTER));
            for (int i = 0; i < raiz.getChildCount() - 1; i++) raiz.getChildAt(i).setVisibility(View.INVISIBLE);
            barra = new LinearLayout(this); barra.setGravity(Gravity.CENTER_VERTICAL); barra.setBackground(caja(0xB0101418, px(16))); barra.setPadding(px(20), px(10), px(12), px(10));
            aviso = texto((esDefecto() ? "★  " : "") + "Entrada " + e + " · " + nombre, 20, 0xFFFFFFFF); barra.addView(aviso, new LinearLayout.LayoutParams(0, -2, 1));
            TextView cap = boton("Tomar captura", AZUL, this::capturar), def = boton("Dejar por defecto", VERDE, null), no = boton("Cerrar", GRIS, () -> cortar("toque"));
            def.setOnClickListener(x -> { Bitmap b = pantalla == null ? null : tomar(); if (b != null) foto = jpg(b); dejar(); aviso.setText("★  Entrada " + e + " guardada por defecto"); def.setVisibility(View.GONE); });
            def.setVisibility(esDefecto() ? View.GONE : View.VISIBLE);
            for (TextView x : new TextView[]{cap, def, no}) { LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(px(x == no ? 120 : 210), px(64)); l.leftMargin = px(12); x.setLayoutParams(l); barra.addView(x); }
            FrameLayout.LayoutParams lb = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM); lb.setMargins(px(20), 0, px(20), px(16)); raiz.addView(barra, lb);
        });
        Toma a = null; SurfaceTexture st = null; String fin;
        try {
            st = lista.get(3, TimeUnit.SECONDS); st.setDefaultBufferSize(ancho(modo), alto(modo));
            a = new Toma(ATRAS, new Surface(st));
            while (esperar(200)) if (a.perdida) throw new IllegalStateException("otra app se llevó la cámara");
            fin = "toque".equals(motivo) ? (hayDefecto() ? porDefecto() : "Entrada " + e + " · " + nombre + "\nTodavía no la dejaste por defecto.") + (capturas == null ? "" : "\n\nCapturas guardadas en " + donde(capturas) + ".") : motivo + ".";
        } catch (Exception q) { Registro.falla("cámara de atrás en vivo", q); fin = "No se pudo ver en vivo: " + (q.getMessage() == null ? q : q.getMessage()); }
        if (a != null) a.cerrar();
        if (st != null) st.release();
        runOnUiThread(() -> { raiz.removeView(pantalla); raiz.removeView(barra); pantalla = null; for (int i = 0; i < raiz.getChildCount(); i++) raiz.getChildAt(i).setVisibility(View.VISIBLE); });
        return fin;
    }

    private LinearLayout barra; private TextView aviso;
    private static byte[] jpg(Bitmap b) { java.io.ByteArrayOutputStream o = new java.io.ByteArrayOutputStream(); b.compress(Bitmap.CompressFormat.JPEG, 92, o); return o.toByteArray(); }
    /** La captura de Android no trae deshecho el giro: se deshace también aquí. */
    private Bitmap tomar() {
        Bitmap b = pantalla.getBitmap(ancho(modo), alto(modo)); if (b == null) return null;
        Bitmap r = Bitmap.createBitmap(b.getWidth(), b.getHeight(), Bitmap.Config.ARGB_8888);
        new android.graphics.Canvas(r).drawBitmap(b, deshacer(b.getWidth(), b.getHeight()), new android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG));
        b.recycle(); return r;
    }
    private void capturar() {
        Bitmap b = pantalla == null ? null : tomar();
        if (b == null) { aviso.setText("No se pudo tomar la captura"); return; }
        aviso.setText("Guardando…");
        final int e = entrada; final String m = modo;
        new Thread(() -> {
            String r;
            try {
                if (capturas == null || !capturas.isDirectory()) capturas = carpeta();
                Almacen.escribir(new File(capturas, "captura_" + Almacen.ahora("HH-mm-ss") + "_entrada" + e + "_" + m + ".jpg"), jpg(b));
                r = "✓  Captura guardada en " + (donde(capturas).startsWith("el USB") ? "el USB" : "la radio");
            } catch (Exception q) { Registro.falla("captura de la cámara de atrás", q); capturas = null; r = "No se pudo guardar la captura"; }
            final String z = r; runOnUiThread(() -> aviso.setText(z));
        }, "captura-atras").start();
    }

    private final float[] giro = new float[16], puesto = new float[16];
    /** Android gira la imagen según lo que declara la cámara, y en esta radio eso la deja de lado: se deshace, para verla tal como llega. */
    private void derecha(SurfaceTexture s) {
        if (pantalla == null) return;
        s.getTransformMatrix(giro);
        if (java.util.Arrays.equals(giro, puesto)) return;
        System.arraycopy(giro, 0, puesto, 0, 16);
        pantalla.setTransform(deshacer(pantalla.getWidth(), pantalla.getHeight())); pantalla.invalidate();
    }
    private android.graphics.Matrix deshacer(float w, float a) {
        float[] g = puesto; android.graphics.Matrix m = new android.graphics.Matrix();
        m.setValues(new float[]{g[0], -g[4] * w / a, w * (g[4] + g[12]), g[1] * a / w, -g[5], a * (g[5] + g[13]), 0, 0, 1});
        return m;
    }

    // ======================= una cámara abierta =======================
    private final class Toma {
        volatile int llegaron; volatile boolean perdida; volatile YuvImage ultima;
        private volatile boolean viva = true;
        private ImageReader lector; private final Surface salida; private CameraDevice cam; private CameraCaptureSession ses;

        Toma(String id, int w, int al) throws Exception {
            lector = ImageReader.newInstance(w, al, ImageFormat.YUV_420_888, 2); salida = lector.getSurface();
            boolean mira = id.equals(ATRAS);
            lector.setOnImageAvailableListener(q -> { try (Image i = q.acquireLatestImage()) { if (i != null && viva && ++llegaron % 6 == 0 && mira && ultima == null) ultima = PruebaCamara.copiar(i); } catch (RuntimeException e) { Registro.falla("cuadro de atrás", e); } }, h);
            arrancar(id);
        }
        Toma(String id, Surface s) throws Exception { salida = s; arrancar(id); }

        private void arrancar(String id) throws Exception {
            try {
                cam = abrir(id);
                CompletableFuture<CameraCaptureSession> p = new CompletableFuture<>();
                cam.createCaptureSession(Collections.singletonList(salida), new CameraCaptureSession.StateCallback() {
                    @Override public void onConfigured(CameraCaptureSession s) { p.complete(s); }
                    @Override public void onConfigureFailed(CameraCaptureSession s) { p.completeExceptionally(new IllegalStateException("no aceptó el tamaño de imagen")); }
                }, h);
                ses = p.get(5, TimeUnit.SECONDS);
                CaptureRequest.Builder b = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
                b.addTarget(salida); b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
                ses.setRepeatingRequest(b.build(), null, h);
            } catch (Exception e) { cerrar(); throw e.getCause() instanceof Exception ? (Exception) e.getCause() : e; }
        }

        @SuppressWarnings("MissingPermission")
        private CameraDevice abrir(String id) throws Exception {
            CameraManager m = (CameraManager) getSystemService(CAMERA_SERVICE);
            Exception ultimo = null;
            for (int i = 0; i < 3 && !parar; i++) {
                CompletableFuture<CameraDevice> p = new CompletableFuture<>();
                try {
                    m.openCamera(id, new CameraDevice.StateCallback() {
                        @Override public void onOpened(CameraDevice d) { if (!p.complete(d)) d.close(); }
                        @Override public void onDisconnected(CameraDevice d) { d.close(); perdida = true; p.completeExceptionally(new IllegalStateException("otra app se llevó la cámara")); }
                        @Override public void onError(CameraDevice d, int e) { d.close(); perdida = true; p.completeExceptionally(new IllegalStateException("la cámara no abrió (error " + e + ")")); }
                    }, h);
                    CameraDevice d = p.get(5, TimeUnit.SECONDS);
                    perdida = false;
                    return d;
                } catch (Exception e) {
                    p.completeExceptionally(e);   // si abre tarde, se cierra sola
                    ultimo = e.getCause() instanceof Exception ? (Exception) e.getCause() : e;
                    // la app de fábrica suelta la cámara con este aviso (ver Camara.pedirla)
                    sendBroadcast(new Intent("com.nwd.ACTION_BACKGROUND_TASK_FINISH").setPackage("com.ivicar.avm").putExtra("extra_sleep_wake_reason", 2));
                    esperar(1200);
                }
            }
            throw ultimo == null ? new IllegalStateException("detenida") : ultimo;
        }

        void cerrar() {
            viva = false;
            if (ses != null) try { ses.close(); } catch (RuntimeException e) { }
            if (cam != null) cam.close();
            SystemClock.sleep(250);   // que termine de soltarla antes de cambiar el modo otra vez
            if (lector != null) lector.close(); else salida.release();
        }
    }

    // ======================= el modo de esta entrada =======================
    private static String actual() { return ModoSensor.leer(CANAL) + " · " + ModoSensor.leer(MODO); }
    private boolean poner(String canal, String modo) {
        for (int i = 0; i < 2; i++) {
            android.util.Log.i("ModoSensor", "pide atrás " + canal + " " + modo);
            ModoSensor.avisar(this, CANAL + ";" + MODO, canal + ";" + modo);
            for (long t = SystemClock.elapsedRealtime(); SystemClock.elapsedRealtime() - t < 1000; SystemClock.sleep(40)) if (ModoSensor.leer(CANAL).equals(canal) && ModoSensor.leer(MODO).equals(modo)) return true;
        }
        return false;
    }
    /** Lo que había antes de la primera prueba; si una se cortó, se conserva lo anotado entonces. */
    private void guardar() { if (!p().contains("antes_canal")) p().edit().putString("antes_canal", ModoSensor.leer(CANAL)).putString("antes_modo", ModoSensor.leer(MODO)).commit(); }
    private boolean restaurar() {
        String a = p().getString("antes_canal", ""), m = p().getString("antes_modo", "");
        boolean ok = actual().equals(a + " · " + m) || poner(a.isEmpty() ? "0" : a, m.isEmpty() ? "720p_25fps" : m);
        if (ok) p().edit().remove("antes_canal").remove("antes_modo").commit();
        return ok;
    }
}
