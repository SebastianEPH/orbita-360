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
import android.os.SystemClock;
import android.util.Log;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.ByteArrayOutputStream;
import java.io.File;

/** La cámara 360: sus controles y lo que se ve. Va encima del dibujo 3D, sea el suyo o el del launcher. */
public final class Vista360 extends FrameLayout implements Barra.Aviso, Servicio.Pantalla {
    /** La pantalla donde vive. */
    public interface Anfitrion { void salir(); void tocarCarro(); void alMenu(); }

    private final Activity act;
    private final Anfitrion casa;
    private final boolean presenta;
    private static final String[] PERMISOS = {"android.permission.CAMERA", "android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE"};
    private final Escena escena;
    private Barra barra;
    private TextView rec, aviso, mirar, nombre;
    private Ajuste aj;
    private int modo, boton;
    private final int[][] cual = new int[2][8];
    private boolean entera, visible, presentada, dando, pedidos;
    private Servicio unido;

    /** `presenta`: al abrirla a mano el carro da una vuelta. */
    public Vista360(Activity a, Escena e, Anfitrion casa, boolean presenta) {
        super(a);
        act = a; escena = e; this.casa = casa; this.presenta = presenta;
        aj = new Ajuste(a);
        modo = aj.si("modo3d") ? 1 : 0;
        FrameLayout r = this;
        GestureDetector g = new GestureDetector(a, new GestureDetector.SimpleOnGestureListener() {
            // tocar el carro vuelve al inicio desde cualquier vista, sin esperar a ver si es un doble toque
            @Override public boolean onSingleTapUp(MotionEvent e) { if (visible && escena.enCarro(e.getX() / getWidth(), e.getY() / getHeight())) casa.tocarCarro(); return true; }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) { if (visible) tocar(e.getX(), e.getY()); return true; }
            @Override public boolean onDoubleTap(MotionEvent e) { if (visible && !Vistas.completa(vista()) && boton != Vistas.ANCHO_B) { entera = !entera; mostrar(); } return true; }
        });
        setOnTouchListener((v, m) -> { if (Vistas.tresD(vista())) escena.arrastrar(m); g.onTouchEvent(m); return true; });
        rec = texto(17, 0xFFFFFFFF); aviso = texto(18, 0xFFFFFFFF); mirar = texto(18, 0xFFFFFFFF); nombre = texto(20, 0xFFFFFFFF);
        fondo(aviso, 0xE0A32B22); fondo(mirar, 0x99101418); fondo(nombre, 0x99101418); fondo(rec, 0x66101418);
        mirar.setText("⚠  Mira siempre alrededor");
        r.addView(rec, en(Gravity.TOP | Gravity.START, 16, 16, 0, 0));
        r.addView(aviso, en(Gravity.CENTER, 0, 0, 0, 0));
        r.addView(nombre, en(Gravity.TOP | Gravity.END, 0, 16, 16, 0));
        r.addView(mirar, en(Gravity.BOTTOM | Gravity.END, 0, 0, 16, 18));
        barra = new Barra(a, this);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(-1, px(102), Gravity.BOTTOM);
        r.addView(barra, p);
        nombre.setAlpha(0);
    }

    private TextView texto(int sp, int color) { TextView t = new TextView(act); t.setTextSize(sp); t.setTextColor(color); t.setPadding(px(14), px(7), px(14), px(7)); return t; }
    private void fondo(View v, int color) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(px(10)); v.setBackground(g); }
    private FrameLayout.LayoutParams en(int g, int i, int ar, int d, int ab) { FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(-2, -2, g); l.setMargins(px(i), px(ar), px(d), px(ab)); return l; }
    private int px(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    private void pedir() {
        boolean falta = false;
        for (String p : PERMISOS) falta |= act.checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED;
        if (falta && !pedidos) { pedidos = true; act.requestPermissions(PERMISOS, 3); }
    }
    /** La persona ya respondió los permisos. */
    public void permisos() { Servicio s = Servicio.yo; if (s != null) s.abrirCamara(); else Servicio.iniciar(act); estado(); }

    // ======================= ciclo =======================
    /** Deja todo calculado desde que arranca la radio, para que abrir sea inmediato. */
    public void preparar() {
        Servicio s = Servicio.yo;
        if (s == null) { postDelayed(this::preparar, 300); return; }
        escena.ajustes(aj);
        if (s.cal != null) escena.calibracion(s.cal);
    }

    /** Empieza a verse. */
    public void arrancar(boolean delCarro) {
        if (visible) return;
        visible = true; this.delCarro = delCarro; desde = SystemClock.uptimeMillis();
        pedir();
        escena.ajustes(aj);
        mirar.setVisibility(aj.si("aviso_mirar") ? VISIBLE : GONE);
        Servicio.iniciar(act);
        post(conectar);
        quieta();
    }
    private boolean delCarro;
    private long desde;

    private final Runnable conectar = new Runnable() { public void run() {
        if (!visible) return;
        Servicio s = Servicio.yo;
        if (s == null) { postDelayed(this, 40); return; }
        unido = s;
        imagen();
        escena.calibracion(s.cal);
        // Al abrirla a mano, el carro da una vuelta de presentación
        if (presenta && !presentada && !delCarro && s.cal != null && aj.si("vuelta_inicio")) { dando = true; escena.ver(Vistas.VUELTA, true); postDelayed(finVuelta, 5000); } else mostrar();
        presentada = true;
        s.conectar(Vista360.this);
        post(reloj);
    } };

    /** La imagen de la cámara cambió (o es la primera): se enlaza con el dibujo. */
    @Override public void imagen() {
        if (unido == null || !visible) return;
        unido.imagen.setOnFrameAvailableListener(t -> escena.llegoCuadro(), unido.ui);
        escena.camara(unido.imagen);
    }
    private final Runnable finVuelta = () -> { if (dando) { dando = false; mostrar(); } };

    /** Deja de verse. La imagen sigue enlazada con el dibujo, lista para la próxima. */
    public void parar() { parar(true); }
    /** Se abre una ventana de ajustes encima. */
    public void pausar() { parar(false); }
    private void parar(boolean quitada) {
        if (!visible) return;
        visible = false;
        for (Runnable x : new Runnable[]{conectar, finVuelta, reloj, alFondoQuieta}) removeCallbacks(x);
        dando = false;
        if (unido != null) { if (quitada) unido.desconectar(this); else unido.pausar(this); if (unido.imagen != null) unido.imagen.setOnFrameAvailableListener(null); }
        revisar();
    }

    /** El dibujo 3D se va a cerrar: se suelta la imagen para que otro la pueda usar. */
    public void soltar() { parar(); escena.dormir(); revisar(); }

    private void revisar() { if (escena.amarrada) { escena.amarrada = false; Registro.anotar("la imagen de la cámara quedó inservible: se crea otra"); if (unido != null) unido.otraImagen(); } }

    private final Runnable alFondoQuieta = () -> { Servicio s = Servicio.yo; if (s != null && !s.auto.reversa() && !s.auto.izquierda && !s.auto.derecha) irse(); else quieta(); };
    private void irse() { casa.salir(); }
    private void quieta() { removeCallbacks(alFondoQuieta); int m = aj.num("permanencia"); if (m > 0) postDelayed(alFondoQuieta, m * 60000L); }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { Servicio s = Servicio.yo; if (s != null) s.tocada(); quieta(); if (dando) { removeCallbacks(finVuelta); finVuelta.run(); } }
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
    @Override public void menu() { casa.alMenu(); act.startActivity(new Intent(act, Menu.class)); }

    /** Tocar la vista de arriba elige la cámara de ese lado; tocar el carro vuelve al launcher (o a la app de antes, si va instalada sola). */
    private void tocar(float x, float y) {
        if (!barraAbre(x, y)) barra.abrir(true);
    }
    private boolean barraAbre(float x, float y) {
        int v = vista(); float a = getWidth() / 3f;
        if (entera || Vistas.completa(v) || boton == Vistas.ANCHO_B) return false;
        boolean der = aj.si("ave_derecha");
        if (der ? x < 2 * a : x > a) return false;
        x = (der ? x - 2 * a : x) / a; y /= getHeight();
        int b = y < .26f ? Vistas.ADELANTE : y > .76f ? Vistas.ATRAS : x < .3f ? Vistas.IZQUIERDA : x > .7f ? Vistas.DERECHA : -1;
        if (b < 0) { casa.tocarCarro(); return true; }
        if (b != boton) boton(b);
        return true;
    }

    // ======================= lo que avisa el servicio =======================
    @Override public void carro(Auto a) { escena.auto(a); }
    @Override public void ir(int b) { if (dando) { dando = false; removeCallbacks(finVuelta); } boton = Math.min(b, Vistas.DE[modo].length - 1); entera = false; mostrar(); }
    @Override public void calibrada(Calibracion k) { escena.calibracion(k); }
    @Override public void alFondo() { casa.salir(); }

    private final Runnable reloj = new Runnable() { public void run() { if (!visible) return; estado(); revisar(); postDelayed(this, 1000); } };

    @Override public void estado() {
        Servicio s = Servicio.yo;
        if (s == null) return;
        boolean graba = s.grabador != null && s.grabador.estado == Grabador.Estado.GRABANDO;
        if (graba) {
            long t = (System.currentTimeMillis() - s.grabador.desde) / 1000;
            android.text.SpannableString x = new android.text.SpannableString("●  " + String.format(java.util.Locale.US, "%02d:%02d", t / 60, t % 60) + (s.grabador.protegido() ? "  protegido" : ""));
            x.setSpan(new android.text.style.ForegroundColorSpan(SystemClock.uptimeMillis() / 1000 % 2 == 0 ? 0xFFFF3B30 : 0x66FF3B30), 0, 1, 0);
            rec.setText(x);
        } else rec.setText("○  " + s.textoEstado());
        String e = act.checkSelfPermission(PERMISOS[0]) != PackageManager.PERMISSION_GRANTED ? "Falta el permiso de cámara. Actívalo en el engranaje, Ajustes." : !s.camaraViva && s.camaraError != null ? s.camaraError
                : !escena.conImagen() && SystemClock.uptimeMillis() - desde > 2500 ? "Esperando la imagen de las cámaras" : s.camaraViva && s.cal == null ? "Falta la calibración. Ponla con el engranaje, Calibración." : null;
        aviso.setVisibility(e == null ? View.GONE : View.VISIBLE);
        if (e != null) aviso.setText(e);
    }

    // ======================= foto =======================
    @Override public void foto() {
        escena.foto(m -> new Thread(() -> {
            String t;
            try { File f = new Almacen(act).foto(); Almacen.escribir(f, mosaico(m)); t = "Foto guardada"; }
            catch (Exception e) { Log.e("Vista360", "foto", e); t = "No se pudo guardar la foto: " + e.getMessage(); }
            m.recycle();
            String x = t; act.runOnUiThread(() -> Toast.makeText(act, x, Toast.LENGTH_SHORT).show());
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
            } catch (Exception e) { Log.e("Vista360", "para calibrar", e); t = "No se pudo guardar: " + e.getMessage(); }
            m.recycle();
            String x = t; act.runOnUiThread(() -> Toast.makeText(act, x, Toast.LENGTH_LONG).show());
        }).start());
    }

    static boolean pedirCalibrar;
    /** Al volver del menú: puede haber pedido una foto para calibrar. */
    public void alVolver() { if (pedirCalibrar) { pedirCalibrar = false; postDelayed(() -> { Servicio s = Servicio.yo; if (s != null) paraCalibrar(s); }, 800); } }
}
