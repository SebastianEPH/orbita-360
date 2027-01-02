package pe.radio.orbita360;

import android.app.Activity;
import android.content.Intent;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.Surface;
import android.view.TextureView;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;

/** La pantalla de «Cam» (ver {@link CamAparte}): la cámara en vivo y tres ajustes, nada más (pedido del dueño): permitirla, grabar y dónde guardar. */
public final class Cam extends Activity {
    private static final int TEXTO = 0xFFF0F3F5, TENUE = 0xFF9AA5AD, CAJA = 0xFF191D20, AZUL = 0xFF1E8CFF, GRIS = 0xFF2A3035, ROJO = 0xFFFF5A4F;
    private Ajuste aj;
    /** `hueco`: del tamaño justo de la imagen cuadrada, dentro del marco. */
    private FrameLayout marco, hueco;
    private TextureView pantalla;
    private TextView estado, nota, radio, usb, cual;
    private Surface salida;
    private CamAparte cam;
    private boolean visible;

    private int px(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private TextView texto(String s, int sp, int c) { TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(c); return t; }
    private GradientDrawable caja(int c) { GradientDrawable g = new GradientDrawable(); g.setColor(c); g.setCornerRadius(px(14)); return g; }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        aj = new Ajuste(this);
        LinearLayout v = new LinearLayout(this); v.setBackgroundColor(0xFF000000); v.setPadding(px(24), px(20), px(24), px(20));
        LinearLayout i = new LinearLayout(this); i.setOrientation(LinearLayout.VERTICAL);
        marco = new FrameLayout(this); marco.setBackground(caja(CAJA)); hueco = new FrameLayout(this);
        nota = texto("", 20, TENUE); nota.setGravity(Gravity.CENTER); nota.setPadding(px(40), 0, px(40), 0);
        marco.addView(hueco, new FrameLayout.LayoutParams(0, 0, Gravity.CENTER));
        marco.addView(nota, new FrameLayout.LayoutParams(-1, -1));
        i.addView(marco, new LinearLayout.LayoutParams(-1, 0, 1));
        estado = texto("", 21, TEXTO); estado.setPadding(px(4), px(14), 0, 0); i.addView(estado);
        v.addView(i, new LinearLayout.LayoutParams(0, -1, 1));

        LinearLayout d = new LinearLayout(this); d.setOrientation(LinearLayout.VERTICAL);
        d.addView(texto("Cam", 30, TEXTO));
        cual = texto("", 17, TENUE); d.addView(cual);
        interruptor(d, "Permitir cámara", "cam_activa");
        interruptor(d, "Grabar", "cam_grabar");
        TextView t = texto("Guardar en", 16, TENUE); t.setPadding(px(6), px(22), 0, px(8)); d.addView(t);
        LinearLayout m = new LinearLayout(this);
        radio = memoria(m, "Radio", false); usb = memoria(m, "USB", true); d.addView(m);
        d.addView(new View(this), new LinearLayout.LayoutParams(1, 0, 1));
        boton(d, "Ver grabaciones", () -> startActivity(new Intent(this, Grabaciones.class).putExtra("cam", true)));
        boton(d, "Cambiar cámara", () -> startActivity(new Intent(this, PruebaAtras.class)));
        boton(d, "Salir", this::finish);
        LinearLayout.LayoutParams ld = new LinearLayout.LayoutParams(px(380), -1); ld.leftMargin = px(28); v.addView(d, ld);
        setContentView(v);
        if (Servicio.yo == null) Servicio.iniciar(this);
        if (checkSelfPermission("android.permission.CAMERA") != android.content.pm.PackageManager.PERMISSION_GRANTED) requestPermissions(new String[]{"android.permission.CAMERA"}, 1);
    }

    private void interruptor(LinearLayout d, String t, String k) {
        LinearLayout f = new LinearLayout(this); f.setGravity(Gravity.CENTER_VERTICAL); f.setPadding(px(22), 0, px(26), 0); f.setBackground(caja(CAJA)); f.setClipToPadding(false); f.setClipChildren(false);
        f.addView(texto(t, 21, TEXTO), new LinearLayout.LayoutParams(0, -2, 1));
        Switch s = new Switch(this); s.setClickable(false); s.setScaleX(1.35f); s.setScaleY(1.35f); s.setTag(k); s.setChecked(aj.si(k)); f.addView(s);
        f.setOnClickListener(x -> {
            boolean si = !aj.si(k);
            aj.poner(k, si); s.setChecked(si);
            if (k.equals("cam_activa")) aj.poner("cam_choca", false);
            if (cam != null) cam.deNuevo();
            pintar();
        });
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, px(76)); l.topMargin = px(12); d.addView(f, l);
        if (k.equals("cam_activa")) permitir = s;
    }
    private Switch permitir;
    private TextView memoria(LinearLayout m, String t, boolean esUsb) {
        TextView b = texto(t, 20, TEXTO); b.setGravity(Gravity.CENTER);
        b.setOnClickListener(x -> { if (aj.si("cam_usb") == esUsb) return; aj.poner("cam_usb", esUsb); if (cam != null) cam.otraMemoria(); pintar(); });
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(0, px(66), 1); if (esUsb) l.leftMargin = px(12); m.addView(b, l);
        return b;
    }
    private void boton(LinearLayout d, String s, Runnable r) { TextView t = texto(s, 20, TEXTO); t.setGravity(Gravity.CENTER); t.setBackground(caja(GRIS)); t.setOnClickListener(x -> r.run()); LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, px(62)); l.topMargin = px(10); d.addView(t, l); }

    @Override public void onWindowFocusChanged(boolean si) { super.onWindowFocusChanged(si); if (si) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION); }
    @Override public void onRequestPermissionsResult(int c, String[] p, int[] r) { Servicio s = Servicio.yo; if (s != null) s.abrirCamara(); if (cam != null) cam.deNuevo(); }

    @Override protected void onStart() { super.onStart(); visible = true; marco.post(enganchar); }
    /** El servicio puede tardar un instante en existir. */
    private final Runnable enganchar = new Runnable() { public void run() {
        if (!visible) return;
        cam = Servicio.yo == null ? null : Servicio.yo.cam;
        if (cam == null) { estado.setText("Iniciando…"); marco.postDelayed(this, 300); return; }
        cam.alCambiar = Cam.this::pintar;
        poner(); pintar(); marco.postDelayed(seguir, 1000);
    } };
    private final Runnable seguir = new Runnable() { public void run() { if (visible && cam != null) { pintar(); marco.postDelayed(this, 1000); } } };
    @Override protected void onStop() {
        super.onStop(); visible = false; marco.removeCallbacks(enganchar); marco.removeCallbacks(seguir);
        if (cam != null) { cam.alCambiar = null; if (salida != null) cam.mostrar(null); }
        quitar(); cam = null;
    }
    private void quitar() {
        if (pantalla != null) hueco.removeView(pantalla);
        final Surface s = salida; final SurfaceTexture st = pantalla == null ? null : pantalla.getSurfaceTexture();
        pantalla = null; salida = null;
        marco.postDelayed(() -> { if (s != null) s.release(); if (st != null) st.release(); }, 1500);   // después de que la cámara la suelte
    }

    private int anchoImagen() { return CamAparte.elegida(this).getString("modo", "1080").contains("1080") ? 1920 : 1280; }
    private void poner() {
        quitar();
        final int w = anchoImagen(), al = w * 9 / 16;
        TextureView t = pantalla = new TextureView(this);
        t.setSurfaceTextureListener(new TextureView.SurfaceTextureListener() {
            @Override public void onSurfaceTextureAvailable(SurfaceTexture s, int a, int b) { if (pantalla != t || cam == null) return; s.setDefaultBufferSize(w, al); salida = new Surface(s); cam.mostrar(salida); }
            @Override public void onSurfaceTextureSizeChanged(SurfaceTexture s, int a, int b) { s.setDefaultBufferSize(w, al); giro.olvidar(); }
            @Override public boolean onSurfaceTextureDestroyed(SurfaceTexture s) { return false; }
            @Override public void onSurfaceTextureUpdated(SurfaceTexture s) { if (pantalla == t) giro.enderezar(t, s); }
        });
        giro.olvidar();
        hueco.addView(t, medida());
    }
    private final Giro giro = new Giro();
    /** El cuadrado llena el hueco: la imagen entera es más grande y lo que sobra queda fuera. */
    private FrameLayout.LayoutParams medida() {
        int w = anchoImagen(), al = w * 9 / 16; int[] r = Recorte.cuadrado(w, al);
        float e = Math.min(marco.getWidth() / (float) r[1], marco.getHeight() / (float) al);
        FrameLayout.LayoutParams l = new FrameLayout.LayoutParams(Math.round(w * e), Math.round(al * e));
        l.gravity = Gravity.TOP | Gravity.LEFT; l.leftMargin = -Math.round(r[0] * e);
        android.view.ViewGroup.LayoutParams h = hueco.getLayoutParams(); int a = Math.round(r[1] * e);
        if (h.width != a || h.height != l.height) { h.width = a; h.height = l.height; hueco.setLayoutParams(h); }
        l.rightMargin = -l.width;   // que el marco no la achique
        return l;
    }

    private void pintar() {
        if (cam == null) return;
        boolean activa = aj.si("cam_activa"), eUsb = aj.si("cam_usb");
        permitir.setChecked(activa);
        cual.setText("Entrada " + CamAparte.elegida(this).getInt("entrada", 2) + " · " + CamAparte.elegida(this).getString("nombre", ""));
        String s = cam.texto(); estado.setText(s); estado.setTextColor(s.startsWith("●") ? ROJO : TEXTO);
        radio.setBackground(caja(eUsb ? GRIS : AZUL)); usb.setBackground(caja(eUsb ? AZUL : GRIS));
        boolean ve = cam.viva && activa;
        nota.setText(ve ? "" : activa ? "Esperando la imagen…" : "La cámara está apagada");
        if (pantalla != null) {
            pantalla.setAlpha(ve ? 1 : 0);
            FrameLayout.LayoutParams n = medida(), l = (FrameLayout.LayoutParams) pantalla.getLayoutParams();
            if (n.width != l.width || n.leftMargin != l.leftMargin) pantalla.setLayoutParams(n);
        }
    }
}
