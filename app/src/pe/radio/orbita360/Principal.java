package pe.radio.orbita360;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.SystemClock;
import android.util.Log;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;

/** La pantalla de la cámara 360. */
public final class Principal extends Activity implements Barra.Aviso, Servicio.Pantalla {
    private static final String[] PERMISOS = {"android.permission.CAMERA", "android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE"};
    private Escena escena;
    private Barra barra;
    private TextView rec, aviso, mirar, nombre;
    private Ajuste aj;
    private int modo, boton;
    private final int[][] cual = new int[2][8];
    private boolean entera, visible, presentada, dando, pedidos;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        aj = new Ajuste(this);
        modo = aj.si("modo3d") ? 1 : 0;
        FrameLayout r = new FrameLayout(this);
        r.setBackgroundColor(Color.BLACK);
        escena = new Escena(this);
        r.addView(escena);
        GestureDetector g = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override public boolean onSingleTapConfirmed(MotionEvent e) { tocar(e.getX(), e.getY()); return true; }
            @Override public boolean onDoubleTap(MotionEvent e) { if (!Vistas.completa(vista()) && boton != Vistas.ANCHO_B) { entera = !entera; mostrar(); } return true; }
        });
        escena.setOnTouchListener((v, e) -> { if (Vistas.tresD(vista())) escena.arrastrar(e); g.onTouchEvent(e); return true; });
        rec = texto(17, 0xFFFFFFFF); aviso = texto(18, 0xFFFFFFFF); mirar = texto(18, 0xFFFFFFFF); nombre = texto(20, 0xFFFFFFFF);
        fondo(aviso, 0xE0A32B22); fondo(mirar, 0x99101418); fondo(nombre, 0x99101418); fondo(rec, 0x66101418);
        mirar.setText("⚠  Mira siempre alrededor");
        r.addView(rec, en(Gravity.TOP | Gravity.START, 16, 16, 0, 0));
        r.addView(aviso, en(Gravity.CENTER, 0, 0, 0, 0));
        r.addView(nombre, en(Gravity.TOP | Gravity.END, 0, 16, 16, 0));
        r.addView(mirar, en(Gravity.BOTTOM | Gravity.END, 0, 0, 16, 18));
        barra = new Barra(this, this);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-1, px(102), Gravity.BOTTOM);
        r.addView(barra, p);
        nombre.setAlpha(0);
        setContentView(r);
        pedidos = b != null;
        pedir();
    }

    private TextView texto(int sp, int color) { TextView t = new TextView(this); t.setTextSize(sp); t.setTextColor(color); t.setPadding(px(14), px(7), px(14), px(7)); return t; }
    private void fondo(View v, int color) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(px(10)); v.setBackground(g); }
    private FrameLayout.LayoutParams en(int g, int i, int ar, int d, int ab) { FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(-2, -2, g); l.setMargins(px(i), px(ar), px(d), px(ab)); return l; }
    private int px(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void pedir() {
        boolean falta = false;
        for (String p : PERMISOS) falta |= checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED;
        if (falta && !pedidos) { pedidos = true; requestPermissions(PERMISOS, 1); }
    }
    @Override public void onRequestPermissionsResult(int c, String[] p, int[] r) { Servicio s = Servicio.yo; if (s != null) s.abrirCamara(); else Servicio.iniciar(this); estado(); }

    // ======================= ciclo =======================
    @Override protected void onStart() {
        super.onStart();
        visible = true;
        escena.ajustes(aj);
        escena.onResume();
        mirar.setVisibility(aj.si("aviso_mirar") ? View.VISIBLE : View.GONE);
        Servicio.iniciar(this);
        escena.post(conectar);
        quieta();
    }

    private final Runnable conectar = new Runnable() { public void run() {
        if (!visible) return;
        Servicio s = Servicio.yo;
        if (s == null) { escena.postDelayed(this, 40); return; }
        s.imagen.setOnFrameAvailableListener(t -> escena.llegoCuadro(), s.ui);
        escena.camara(s.imagen);
        escena.calibracion(s.cal);
        boolean delCarro = getIntent().getBooleanExtra("carro", false);
        // Al abrirla a mano, el carro da una vuelta de presentación
        if (!presentada && !delCarro && s.cal != null && aj.si("vuelta_inicio")) { dando = true; escena.ver(Vistas.VUELTA, true); escena.postDelayed(finVuelta, 5000); } else mostrar();
        presentada = true;
        s.conectar(Principal.this);
        escena.post(reloj);
    } };
    private final Runnable finVuelta = () -> { if (dando) { dando = false; mostrar(); } };

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); }

    /** «Atrás» la manda al fondo sin cerrarla: así la próxima reversa la abre al instante. */
    @Override public void onBackPressed() { moveTaskToBack(true); }

    @Override protected void onStop() {
        visible = false;
        for (Runnable x : new Runnable[]{conectar, finVuelta, reloj, alFondoQuieta}) escena.removeCallbacks(x);
        dando = false;
        Servicio s = Servicio.yo;
        if (s != null) { s.desconectar(this); s.imagen.setOnFrameAvailableListener(null); }
        escena.dormir();
        if (escena.amarrada) { escena.amarrada = false; if (s != null) s.otraImagen(); }
        super.onStop();
    }

    @Override public void onWindowFocusChanged(boolean si) {
        super.onWindowFocusChanged(si);
        if (si) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }

    private final Runnable alFondoQuieta = () -> { Servicio s = Servicio.yo; if (s != null && !s.auto.reversa() && !s.auto.izquierda && !s.auto.derecha) moveTaskToBack(true); else quieta(); };
    private void quieta() { escena.removeCallbacks(alFondoQuieta); int m = aj.num("permanencia"); if (m > 0) escena.postDelayed(alFondoQuieta, m * 60000L); }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { Servicio s = Servicio.yo; if (s != null) s.tocada(); quieta(); if (dando) { escena.removeCallbacks(finVuelta); finVuelta.run(); } }
        return super.dispatchTouchEvent(e);
    }

    // ======================= vistas =======================
    private int vista() { int[] v = Vistas.DE[modo][boton]; return v[Math.min(cual[modo][boton], v.length - 1)]; }

    private void mostrar() {
        int v = vista();
        escena.ver(v, entera);
        barra.estado(modo, boton, cual[modo]);
        nombre.setText(Vistas.nombre(v));
        nombre.animate().cancel(); nombre.setAlpha(1);
        nombre.animate().alpha(0).setStartDelay(1600).setDuration(400);
    }

    @Override public void boton(int b) {
        if (b == boton) cual[modo][b] = (cual[modo][b] + 1) % Vistas.DE[modo][b].length; else { boton = b; entera = false; }
        mostrar();
    }
    @Override public void modo() { modo = 1 - modo; aj.poner("modo3d", modo == 1); if (boton >= Vistas.DE[modo].length) boton = 0; entera = false; mostrar(); }
    @Override public void escondida(boolean si) { mirar.setTranslationY(si ? 0 : -px(92)); }
    @Override public void menu() { startActivity(new Intent(this, Menu.class)); }

    /** Tocar la vista de arriba elige la cámara de ese lado; tocar el carro vuelve al launcher (o a la app de antes, si va instalada sola). */
    private void tocar(float x, float y) {
        if (!barraAbre(x, y)) barra.abrir(true);
    }
    private void salir() {
        Intent i = getPackageManager().getLaunchIntentForPackage(getPackageName());
        if (i == null || i.getComponent() == null || i.getComponent().getClassName().equals(Principal.class.getName())) { moveTaskToBack(true); return; }
        startActivity(i);
        overridePendingTransition(android.R.anim.fade_in, android.R.anim.fade_out);
    }
    private boolean barraAbre(float x, float y) {
        int v = vista(); float a = escena.getWidth() / 3f;
        if (entera || Vistas.completa(v) || boton == Vistas.ANCHO_B) return false;
        boolean der = aj.si("ave_derecha");
        if (der ? x < 2 * a : x > a) return false;
        x = (der ? x - 2 * a : x) / a; y /= escena.getHeight();
        int b = y < .26f ? Vistas.ADELANTE : y > .76f ? Vistas.ATRAS : x < .3f ? Vistas.IZQUIERDA : x > .7f ? Vistas.DERECHA : -1;
        if (b < 0) { salir(); return true; }
        if (b != boton) boton(b);
        return true;
    }

    // ======================= lo que avisa el servicio =======================
    @Override public void carro(Auto a) { escena.auto(a); }
    @Override public void ir(int b) { if (dando) { dando = false; escena.removeCallbacks(finVuelta); } boton = Math.min(b, Vistas.DE[modo].length - 1); entera = false; mostrar(); }
    @Override public void calibrada(Calibracion k) { escena.calibracion(k); }
    @Override public void alFondo() { moveTaskToBack(true); }

    private final Runnable reloj = new Runnable() { public void run() { if (!visible) return; estado(); escena.postDelayed(this, 1000); } };

    @Override public void estado() {
        Servicio s = Servicio.yo;
        if (s == null) return;
        boolean graba = s.grabador.estado == Grabador.Estado.GRABANDO;
        if (graba) {
            long t = (System.currentTimeMillis() - s.grabador.desde) / 1000;
            android.text.SpannableString x = new android.text.SpannableString("●  " + String.format(java.util.Locale.US, "%02d:%02d", t / 60, t % 60) + (s.grabador.protegido() ? "  protegido" : ""));
            x.setSpan(new android.text.style.ForegroundColorSpan(SystemClock.uptimeMillis() / 1000 % 2 == 0 ? 0xFFFF3B30 : 0x66FF3B30), 0, 1, 0);
            rec.setText(x);
        } else rec.setText("○  " + s.textoEstado());
        String e = checkSelfPermission(PERMISOS[0]) != PackageManager.PERMISSION_GRANTED ? "Falta el permiso de cámara. Actívalo en el engranaje, Ajustes." : !s.camaraViva && s.camaraError != null ? s.camaraError
                : s.camaraViva && s.cal == null ? "Falta la calibración. Ponla con el engranaje, Calibración." : null;
        aviso.setVisibility(e == null ? View.GONE : View.VISIBLE);
        if (e != null) aviso.setText(e);
    }

    // ======================= foto =======================
    @Override public void foto() {
        escena.foto(m -> new Thread(() -> {
            String t;
            try { File f = new Almacen(this).foto(); Almacen.escribir(f, mosaico(m)); t = "Foto guardada"; }
            catch (Exception e) { Log.e("Principal", "foto", e); t = "No se pudo guardar la foto: " + e.getMessage(); }
            m.recycle();
            String x = t; runOnUiThread(() -> Toast.makeText(this, x, Toast.LENGTH_SHORT).show());
        }).start());
    }

    /** Adelante y atrás arriba; izquierda y derecha abajo. */
    static byte[] mosaico(Bitmap m) {
        int w = Calibracion.W, h = Calibracion.H;
        Bitmap r = Bitmap.createBitmap(w * 2, h * 2, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(r); Paint p = new Paint(Paint.FILTER_BITMAP_FLAG);
        for (int k = 0; k < 4; k++) { int y = Calibracion.FRANJA[k] * h, x = k % 2 * w, a = k / 2 * h; c.drawBitmap(m, new Rect(0, y, w, y + h), new Rect(x, a, x + w, a + h), p); }
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        r.compress(Bitmap.CompressFormat.JPEG, 92, o);
        r.recycle();
        return o.toByteArray();
    }

    /** Para la pantalla de Calibración, que pide la foto sin verse la escena. */
    static byte[] nv21(Bitmap m) {
        int w = m.getWidth(), h = m.getHeight();
        byte[] r = new byte[w * h * 3 / 2]; int[] f = new int[w * 2];
        for (int y = 0; y < h; y += 2) {
            m.getPixels(f, 0, w, 0, y, w, 2);
            for (int i = 0; i < w * 2; i++) { int c = f[i], R = c >> 16 & 255, G = c >> 8 & 255, B = c & 255; r[y * w + i] = (byte) Math.max(0, Math.min(255, Math.round(.299f * R + .587f * G + .114f * B))); }
            for (int x = 0; x < w; x += 2) {
                int c = f[x], R = c >> 16 & 255, G = c >> 8 & 255, B = c & 255, k = w * h + y / 2 * w + x;
                r[k] = (byte) Math.max(0, Math.min(255, Math.round(.5f * R - .419f * G - .081f * B + 128)));
                r[k + 1] = (byte) Math.max(0, Math.min(255, Math.round(-.169f * R - .331f * G + .5f * B + 128)));
            }
        }
        return r;
    }

    /** Guarda la foto de las cuatro cámaras con los puntos actuales, en el formato que abre el calibrador. */
    void paraCalibrar(Servicio s) {
        escena.foto(m -> new Thread(() -> {
            String t;
            try {
                File d = new File(s.almacen.destino(), "para_calibrar_" + Almacen.ahora("yyyyMMdd_HHmm"));
                if (!d.isDirectory() && !d.mkdirs()) throw new java.io.IOException("No se pudo crear la carpeta");
                Almacen.escribir(new File(d, "frame_0"), nv21(m));
                if (s.cal != null && !s.cal.config.isEmpty()) Almacen.escribir(new File(d, "360CarCalibconfig"), android.util.Base64.decode(s.cal.config, android.util.Base64.DEFAULT));
                t = "Guardado en " + d.getPath();
            } catch (Exception e) { Log.e("Principal", "para calibrar", e); t = "No se pudo guardar: " + e.getMessage(); }
            m.recycle();
            String x = t; runOnUiThread(() -> Toast.makeText(this, x, Toast.LENGTH_LONG).show());
        }).start());
    }

    static boolean pedirCalibrar;
    @Override protected void onResume() { super.onResume(); if (pedirCalibrar) { pedirCalibrar = false; escena.postDelayed(() -> { Servicio s = Servicio.yo; if (s != null) paraCalibrar(s); }, 800); } }
}
