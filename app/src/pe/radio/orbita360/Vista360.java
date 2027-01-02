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
    public interface Anfitrion { void salir(); void tocarCarro(); void alMenu(); /** Donde se dibuja, para sacarle fotos. */ android.view.SurfaceView dibujo(); }

    private final Activity act;
    private final Anfitrion casa;
    private final boolean presenta;
    private static final String[] PERMISOS = {"android.permission.CAMERA", "android.permission.READ_EXTERNAL_STORAGE", "android.permission.WRITE_EXTERNAL_STORAGE"};
    private final Escena escena;
    private Barra barra;
    private TextView rec, aviso, nombre;
    private Palanca palanca;
    private TextView guardar;
    private View pie;
    private Cambio cambio;
    private Flechas flechas;
    private Ajuste aj;
    private int boton;
    private boolean entera, visible, presentada, dando, pedidos;
    private Servicio unido;

    /** `presenta`: al abrirla a mano el carro da una vuelta. */
    public Vista360(Activity a, Escena e, Anfitrion casa, boolean presenta) {
        super(a);
        act = a; escena = e; this.casa = casa; this.presenta = presenta;
        aj = new Ajuste(a);
        FrameLayout r = this;
        GestureDetector g = new GestureDetector(a, new GestureDetector.SimpleOnGestureListener() {
            // tocar el carro vuelve al inicio desde cualquier vista, sin esperar a ver si es un doble toque
            @Override public boolean onSingleTapUp(MotionEvent e) { if (visible && escena.enCarro(e.getX() / getWidth(), e.getY() / getHeight())) casa.tocarCarro(); return true; }
            @Override public boolean onSingleTapConfirmed(MotionEvent e) { if (visible) tocar(e.getX(), e.getY()); return true; }
            @Override public boolean onDoubleTap(MotionEvent e) { if (visible && !Vistas.completa(vista()) && boton != Vistas.ANCHO_B) { entera = !entera; mostrar(); } return true; }
        });
        setOnTouchListener((v, m) -> { if (Vistas.tresD(vista())) escena.arrastrar(m); g.onTouchEvent(m); return true; });
        rec = texto(17, 0xFFFFFFFF); aviso = texto(18, 0xFFFFFFFF); nombre = texto(20, 0xFFFFFFFF);
        fondo(aviso, 0xE0A32B22); fondo(nombre, 0x99101418); fondo(rec, 0x66101418);
        palanca = new Palanca(a);
        r.addView(rec, en(Gravity.TOP | Gravity.START, 16, 16, 0, 0));
        r.addView(aviso, en(Gravity.CENTER, 0, 0, 0, 0));
        r.addView(nombre, en(Gravity.TOP | Gravity.END, 0, 16, 16 + 104 + 12, 0));
        cambio = new Cambio(a);
        cambio.setOnClickListener(x -> cambiar());
        FrameLayout.LayoutParams lc = new FrameLayout.LayoutParams(px(104), px(96), Gravity.TOP | Gravity.END); lc.setMargins(0, px(16), px(16), 0);
        r.addView(cambio, lc);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(px(232), px(56), Gravity.BOTTOM | Gravity.END); lp.setMargins(0, 0, px(16), px(16));
        r.addView(palanca, lp);
        flechas = new Flechas(a);
        FrameLayout.LayoutParams fl = new FrameLayout.LayoutParams(px(300), px(64), Gravity.TOP | Gravity.CENTER_HORIZONTAL); fl.topMargin = px(14);
        r.addView(flechas, fl);
        guardar = texto(22, 0xFFFFFFFF); guardar.setGravity(Gravity.CENTER); guardar.setMinWidth(px(150)); guardar.setPadding(px(20), px(18), px(20), px(18)); fondo(guardar, 0xE61E6BD6);
        guardar.setText("Guardar"); guardar.setVisibility(GONE); guardar.setOnClickListener(x -> probar());
        r.addView(guardar, en(Gravity.CENTER_VERTICAL | Gravity.END, 0, 0, 16, 0));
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
    public void arrancar(boolean delCarro) { arrancar(delCarro, null); }
    /** `sitio`: desde dónde se estaba viendo el carro, para mostrar el lugar en 3D a su alrededor ({@link Escena#desde}). */
    public void arrancar(boolean delCarro, float[] sitio) {
        if (visible) return;
        if (sitio != null) { this.sitio = sitio; boton = Vistas.LIBRE; entera = false; escena.desde(sitio); }
        visible = true; this.delCarro = delCarro; desde = SystemClock.uptimeMillis();
        pedir();
        escena.ajustes(aj);
        Servicio.iniciar(act);
        Tipo tipo = Tipo.de(aj);
        unas = !tipo.juntas; escena.anchoFoto = tipo.ancho; escena.altoFoto = tipo.alto;
        barra.unas = unas; barra.invalidate();
        cambio.setVisibility(unas ? GONE : VISIBLE);
        if (unas && boton > Vistas.DERECHA) { boton = Vistas.ADELANTE; this.sitio = null; }
        escena.una(unas, -1);
        guardar.setVisibility(aj.si("modo_test") && !unas ? VISIBLE : GONE);
        barra.asomar();
        post(conectar);
        quieta();
    }
    private boolean delCarro;
    private float[] sitio;
    /** La persona eligió que, al tocarlo, el carro se quede donde está. */
    public boolean enSuSitio() { return Tipo.de(aj).juntas && aj.num("al_tocar") == 1; }
    private long desde;

    private final Runnable conectar = new Runnable() { public void run() {
        if (!visible) return;
        Servicio s = Servicio.yo;
        if (s == null) { postDelayed(this, 40); return; }
        unido = s;
        imagen();
        escena.calibracion(s.cal);
        if (unas && s.pendiente >= 0) boton = Math.min(s.pendiente, Vistas.DERECHA);   // directo a la que pide el carro: cada cambio tarda
        // Al abrirla a mano, el carro da una vuelta de presentación
        if (presenta && !presentada && !delCarro && s.cal != null && aj.si("vuelta_inicio")) { dando = true; escena.ver(Vistas.VUELTA, true, true); postDelayed(finVuelta, 5000); } else mostrar();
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
        if (prueba != null) prueba.cortar();
        visible = false;
        if (sesion != null) sesion.terminar();
        for (Runnable x : new Runnable[]{conectar, finVuelta, reloj, alFondoQuieta}) removeCallbacks(x);
        dando = false;
        if (quitada) { barra.abrir(false); sitio3d = null; if (unas) boton = Vistas.ADELANTE; }
        if (quitada && sitio != null) { sitio = null; boton = Vistas.ADELANTE; }   // la próxima vez empieza de nuevo
        if (unido != null) { if (quitada) unido.desconectar(this); else unido.pausar(this); if (unido.imagen != null) unido.imagen.setOnFrameAvailableListener(null); }
        revisar();
    }

    /** El dibujo 3D se va a cerrar: se suelta la imagen para que otro la pueda usar. */
    public void soltar() { parar(); escena.dormir(); revisar(); }

    private void revisar() { if (escena.amarrada) { escena.amarrada = false; Registro.anotar("la imagen de la cámara quedó inservible: se crea otra"); if (unido != null) unido.otraImagen(); } }

    private final Runnable alFondoQuieta = () -> { Servicio s = Servicio.yo; if (s != null && s.reglas.actual() == Reglas.Regla.NADA) irse(); else quieta(); };
    private void irse() { casa.salir(); }
    private void quieta() { removeCallbacks(alFondoQuieta); int m = aj.num("permanencia"); if (m > 0) postDelayed(alFondoQuieta, m * 60000L); }

    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN && prueba != null) prueba.cortar();
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) barra.asomar();
        if (e.getActionMasked() == MotionEvent.ACTION_DOWN) { Servicio s = Servicio.yo; if (s != null) s.tocada(); quieta(); if (dando) { removeCallbacks(finVuelta); finVuelta.run(); } }
        return super.dispatchTouchEvent(e);
    }

    // ======================= vistas =======================
    private int vista() { return Vistas.DE[boton]; }

    private void mostrar() {
        int v = vista();
        if (sitio != null && boton == Vistas.LIBRE) escena.desde(sitio); else { sitio = null; escena.ver(v, entera); }
        if (unas) pedirUna();
        barra.estado(boton);
        cambio.lleva(boton == Vistas.LIBRE ? "Adelante" : "3D");
        nombre.setText(Vistas.nombre(v));
        nombre.animate().cancel(); nombre.setAlpha(sitio != null ? 0 : 1);   // con el carro en su sitio, nada encima
        nombre.animate().alpha(0).setStartDelay(1600).setDuration(400);
    }

    // ---- cámaras de 1080p: se recibe una por vez ----
    private boolean unas;
    private static final int[] CUAL = {Calibracion.DEL, Calibracion.TRA, Calibracion.IZQ, Calibracion.DER};   // la de cada botón
    private final Runnable mostrarUna = this::mostrarUna;
    private long pedida; private boolean esperaUna;
    private void mostrarUna() { if (!unas || !visible) return; esperaUna = false; estado(); escena.una(true, CUAL[boton]); }
    private void pedirUna() { removeCallbacks(mostrarUna); if (!esperaUna) pedida = SystemClock.uptimeMillis(); esperaUna = true; postDelayed(this::estado, 700); escena.una(true, -1); if (unido != null) unido.mirar(CUAL[boton]); }
    /** Los primeros cuadros tras cambiar pueden ser de la anterior o venir oscuros. */
    @Override public void una(int c) { if (!unas || c != CUAL[boton]) return; removeCallbacks(mostrarUna); postDelayed(mostrarUna, 200); }

    /** Del 3D a la cámara de adelante; de cualquier cámara, al 3D tal como se había dejado. */
    private void cambiar() {
        if (boton == Vistas.LIBRE) { if (sitio != null) sitio3d = escena.sitioAhora(); boton(Vistas.ADELANTE); return; }
        sitio = sitio3d;
        boton(Vistas.LIBRE);
    }
    private float[] sitio3d;

    @Override public void boton(int b) {
        { Servicio s = Servicio.yo; if (s != null) s.eligio(); }
        if (b == boton && !entera) return;
        boton = b; entera = false;
        mostrar();
    }
    /** Con la barra abierta se quitan la palanca y la fila de testigos; al cerrarla vuelven (pedido del dueño). */
    @Override public void escondida(boolean si) { palanca.setAlpha(si ? 1 : 0); if (pie != null) pie.setVisibility(si ? VISIBLE : INVISIBLE); }
    /** La fila de abajo a la izquierda es de quien la aloja y va encima de esta vista: desde ahí se abre la barra, en lugar del botón redondo. */
    public void pie(View v) { pie = v; barra.sinCirculo = true; }
    public void alternarBarra() {
        if (prueba != null) prueba.cortar();
        Servicio s = Servicio.yo; if (s != null) s.tocada();
        quieta();
        barra.abrir(!barra.abierta());
    }
    @Override public void menu() { casa.alMenu(); act.startActivity(new Intent(act, Menu.class)); }

    /** Tocar la vista de arriba elige la cámara de ese lado; tocar el carro vuelve al launcher (o a la app de antes, si va instalada sola). */
    private void tocar(float x, float y) {
        if (!barraAbre(x, y)) barra.abrir(!barra.abierta());   // tocar la imagen la abre, y si está abierta la quita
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
    @Override public void carro(Auto a) { if (prueba != null && !quieto(a)) prueba.cortar(); escena.auto(a); palanca.poner(a.palanca); flechas.poner(a.izquierda || a.emergencia, a.derecha || a.emergencia); }
    @Override public void ir(int b) { if (prueba != null) prueba.cortar(); if (dando) { dando = false; removeCallbacks(finVuelta); } boton = unas && b > Vistas.DERECHA ? Vistas.ADELANTE : Math.min(b, Vistas.DE.length - 1); entera = false; sitio = null; mostrar(); }
    @Override public void calibrada(Calibracion k) { escena.calibracion(k); }
    private int botonMio; private boolean enteraMia; private float[] sitioMio;
    @Override public void recordar() { if (dando) { dando = false; removeCallbacks(finVuelta); } botonMio = boton; enteraMia = entera; sitioMio = sitio == null ? null : escena.sitioAhora(); }
    @Override public void volver() { if (!visible) return; boton = botonMio; entera = enteraMia; sitio = sitioMio; mostrar(); }
    @Override public void derecho() { if (visible && boton == Vistas.LIBRE && !dando) escena.enderezar(); if (sitioMio != null) sitioMio = Escena.derecho(sitioMio); }
    @Override public void alFondo() { casa.salir(); }

    private final Runnable reloj = new Runnable() { public void run() { if (!visible) return; estado(); revisar(); postDelayed(this, 1000); } };

    @Override public void estado() {
        Servicio s = Servicio.yo;
        if (s == null) return;
        boolean graba = s.grabador != null && s.grabador.estado == Grabador.Estado.GRABANDO;
        // grabando, solo el punto rojo que late; si no, el mensaje de siempre (pedido del dueño: no cambiarlo)
        rec.setText(graba ? "●" : "○  " + s.textoEstado());
        rec.setTextColor(!graba ? 0xFFFFFFFF : SystemClock.uptimeMillis() / 1000 % 2 == 0 ? 0xFFFF3B30 : 0x66FF3B30);
        rec.setTextSize(graba ? 30 : 17);
        rec.setContentDescription(graba ? "Grabando" : null);
        rec.getBackground().setAlpha(graba ? 0 : 255);
        String e = act.checkSelfPermission(PERMISOS[0]) != PackageManager.PERMISSION_GRANTED ? "Falta el permiso de cámara. Actívalo en el engranaje, Ajustes." : !s.camaraViva && s.camaraError != null ? s.camaraError
                : !escena.conImagen() && SystemClock.uptimeMillis() - desde > 2500 ? "Esperando la imagen de las cámaras" : unas && visible && esperaUna && SystemClock.uptimeMillis() - pedida > 600 ? "Abriendo la cámara…" : s.camaraViva && s.cal == null && !unas ? "Falta la calibración. Ponla con el engranaje, Calibración." : null;
        aviso.setVisibility(e == null ? View.GONE : View.VISIBLE);
        if (e != null) aviso.setText(e);
    }

    // ======================= foto =======================
    @Override public void foto() {
        escena.foto(m -> new Thread(() -> {
            String t;
            try { File f = new Almacen(act).foto(); Almacen.escribir(f, m.getHeight() == 1080 ? entera(m) : mosaico(m)); t = "Foto guardada"; }
            catch (Exception e) { Log.e("Vista360", "foto", e); t = "No se pudo guardar la foto: " + e.getMessage(); }
            m.recycle();
            String x = t; act.runOnUiThread(() -> Toast.makeText(act, x, Toast.LENGTH_SHORT).show());
        }).start());
    }

    // ======================= modo test =======================
    private Prueba prueba;
    private static boolean quieto(Auto a) { return !a.reversa() && !(a.sabeVelocidad && a.velocidad > 0); }

    /** El botón «Guardar»: ver {@link Prueba}. */
    private void probar() {
        if (prueba != null || unido == null || !visible) return;
        if (sesion != null) { Toast.makeText(act, "Primero termina las fotos para calibrar", Toast.LENGTH_SHORT).show(); return; }
        if (!escena.conImagen()) { Toast.makeText(act, "Todavía no hay imagen de las cámaras", Toast.LENGTH_SHORT).show(); return; }
        Auto a = unido.auto;
        float[] s = escena.sitioAhora(), g = escena.girada();
        org.json.JSONObject d = new org.json.JSONObject();
        try {
            d.put("fecha", Almacen.ahora("yyyy-MM-dd HH:mm:ss")).put("version", Act.currentVersion(act)).put("viendo", Vistas.nombre(vista()) + (entera ? " (pantalla completa)" : ""));
            if (s != null) d.put("carro_en_su_sitio", new org.json.JSONArray(java.util.Arrays.asList(s[0], s[1], s[2], s[3], s[4], s[5])));
            d.put("palanca", a.palanca).put("reversa", a.reversa()).put("velocidad", a.sabeVelocidad ? (Object) a.velocidad : org.json.JSONObject.NULL).put("timon", a.volante).put("freno_mano", a.frenoMano == null ? org.json.JSONObject.NULL : a.frenoMano);
            org.json.JSONArray p = new org.json.JSONArray(); for (boolean x : a.puerta) p.put(x);
            d.put("puertas_abiertas", p).put("calibracion", unido.cal == null ? org.json.JSONObject.NULL : unido.cal.fecha);   // conductor, copiloto, atrás izquierda, atrás derecha, maletera
        } catch (org.json.JSONException e) { Registro.falla("datos de la prueba", e); }
        guardar.setEnabled(false); guardar.setAlpha(.45f);
        prueba = new Prueba(this, act, escena, casa.dibujo(), d, quieto(a), () -> {
            if (s != null && sitio != null) sitio = s;
            mostrar();
            if (s == null) escena.girar(g[0], g[1], g[2]);
        }, hora -> {
            prueba = null;
            guardar.setEnabled(true); guardar.setAlpha(1);
            if (hora != null) guardar.setText("Guardar\núltima " + hora);
        });
    }

    private static byte[] entera(Bitmap m) { ByteArrayOutputStream o = new ByteArrayOutputStream(); m.compress(Bitmap.CompressFormat.JPEG, 92, o); return o.toByteArray(); }

    /** Adelante y atrás arriba; izquierda y derecha abajo. */
    static byte[] mosaico(Bitmap m) {
        int w = m.getWidth(), h = m.getHeight() / 4;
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

    static boolean pedirCalibrar, pedirSesion;
    private Sesion sesion;
    /** Al volver del menú: puede haber pedido una foto para calibrar. */
    public void alVolver() {
        if (unas && (pedirSesion || pedirCalibrar)) { pedirSesion = pedirCalibrar = false; Toast.makeText(act, "Para calibrar hacen falta las 4 cámaras juntas, en 720p", Toast.LENGTH_LONG).show(); return; }
        if (pedirSesion) { pedirSesion = false; postDelayed(() -> { if (visible && sesion == null) sesion = Sesion.empezar(this, act, escena, () -> sesion = null); }, 1200); }
        if (pedirCalibrar) { pedirCalibrar = false; postDelayed(() -> { Servicio s = Servicio.yo; if (s != null) paraCalibrar(s); }, 800); } }
}
