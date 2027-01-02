package pe.radio.orbita360;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.ImageFormat;
import android.graphics.Rect;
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
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

/**
 * Prueba una cámara suelta en el puerto de las cuatro: recorre las cuatro entradas y los modos que trae el controlador de la radio (720p y 1080p, AHD y TVI, 25 y 30 cuadros), y dice con cuáles se ve.
 * En cada intento se cierra la cámara, se cambia el modo, se comprueba y se vuelve a abrir. Solo con el carro quieto: mientras dura no hay cámara 360. Al salir, por lo que sea, todo queda como estaba.
 */
public final class PruebaCamara extends Activity {
    static final String CARPETA = "OrbitaPruebaCamara";
    private static final String ORIGINAL = "com.ivicar.avm";
    private static final String[][] MODOS = {{"1080p_25fps", "AHD 1080p a 25"}, {"1080p_30fps", "AHD 1080p a 30"}, {"tvi_1080p_25fps", "TVI 1080p a 25"}, {"tvi_1080p_30fps", "TVI 1080p a 30"},
            {"720p_25fps", "AHD 720p a 25"}, {"720p_30fps", "AHD 720p a 30"}, {"tvi_720p_25fps", "TVI 720p a 25"}, {"tvi_720p_30fps", "TVI 720p a 30"}};
    private static final int TEXTO = 0xFFF0F3F5, TENUE = 0xFF9AA5AD, CAJA = 0xFF191D20, AZUL = 0xFF1E8CFF, VERDE = 0xFF137A43, ROJO = 0xFFA32B22;

    /** Lo que pasó en un intento. */
    static final class Resultado { String tam = "", reg = ""; int alto, buenas; int entrada; String modo, nombre, senal = "", falla; int cuadros; float luz, contraste, parecido; byte[] jpg;
        /** Con contraste y con filas vecinas parecidas: una imagen, no una pantalla lisa ni ruido. */
        boolean seVe() { return cuadros > 0 && contraste > 10 && parecido < .6f; } }

    private ImageView imagen;
    private TextView estado, boton, cuatro, ver, driver, cartel;
    /** Se abrió con «Instalar driver»: solo eso y la prueba de las cuatro. */
    private boolean soloDriver;
    /** Pantalla única y simple para el 1080p: dos pasos grandes y nada más. */
    private boolean flujo;
    private LinearLayout lista;
    private volatile boolean corre, parar;
    private volatile String motivo;
    private HandlerThread hilo;
    private Handler h;

    private int px(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private TextView texto(String s, int sp, int c) { TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(c); return t; }
    private GradientDrawable caja(int c, int r) { GradientDrawable g = new GradientDrawable(); g.setColor(c); g.setCornerRadius(px(r)); return g; }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        soloDriver = getIntent().getBooleanExtra("driver", false);
        flujo = getIntent().getBooleanExtra("flujo", false);
        LinearLayout v = new LinearLayout(this); v.setBackgroundColor(0xFF000000); v.setPadding(px(24), px(20), px(24), px(20));
        LinearLayout i = new LinearLayout(this); i.setOrientation(LinearLayout.VERTICAL);
        LinearLayout ar = new LinearLayout(this); ar.setGravity(Gravity.CENTER_VERTICAL);
        ar.addView(texto(flujo ? "Avanzado · Cámaras 1080p" : soloDriver ? "Instalar driver" : "Probar cámaras", 26, TEXTO), new LinearLayout.LayoutParams(0, -2, 1));
        cartel = texto("", 18, 0xFFFFFFFF); cartel.setPadding(px(16), px(6), px(16), px(6)); ar.addView(cartel);
        i.addView(ar, new LinearLayout.LayoutParams(px(736), -2));
        FrameLayout m = new FrameLayout(this); m.setBackground(caja(CAJA, 14));
        imagen = new ImageView(this); m.addView(imagen, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout.LayoutParams lm = new LinearLayout.LayoutParams(px(736), px(flujo ? 210 : 414)); lm.topMargin = px(14); i.addView(m, lm);
        estado = texto("Antes de empezar:\n1. Con el carro apagado, desconecta las cuatro cámaras y conecta solo la que quieres probar, en cualquiera de las cuatro entradas.\n2. Enciende, deja la palanca en P y toca «Una cámara». Tarda entre 1 y 2 minutos.", 18, TENUE);
        estado.setPadding(0, px(14), 0, px(14)); i.addView(estado, new LinearLayout.LayoutParams(px(736), 0, 1));
        LinearLayout f = new LinearLayout(this);
        boton = boton("Una cámara", AZUL); boton.setOnClickListener(x -> { if (corre) cortar("La detuviste"); else empezar(); }); f.addView(boton);
        driver = boton(flujo ? "Paso 1 · Instalar driver" : "Instalar driver", AZUL); driver.setOnClickListener(x -> { if (!corre) { alEmpezar = this::instalar; empezar(); alEmpezar = this::probar; } }); f.addView(driver);
        cuatro = boton(flujo ? "Paso 2 · Probar las 4 cámaras" : "Las 4 en 1080p", AZUL); cuatro.setOnClickListener(x -> { if (!corre) empezarCuatro(); }); f.addView(cuatro);
        ver = boton("Ver en 360", VERDE); ver.setVisibility(View.GONE); f.addView(ver);
        if (flujo) { f.setOrientation(LinearLayout.VERTICAL); for (TextView bp : new TextView[]{driver, cuatro, ver}) { LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(560), px(74)); lp.bottomMargin = px(12); bp.setLayoutParams(lp); bp.setTextSize(22); } }
        if (flujo) { TextView mas = boton("Más opciones", 0xFF2A3035); mas.setOnClickListener(x -> startActivity(new android.content.Intent(this, Menu.class).putExtra("pagina", "Avanzado"))); TextView atras = boton("Cámara de atrás", AZUL); atras.setOnClickListener(x -> { if (!corre) startActivity(new Intent(this, PruebaAtras.class)); }); LinearLayout dos = new LinearLayout(this); for (TextView bd : new TextView[]{atras, mas}) { LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(px(272), px(60)); lp.rightMargin = px(16); lp.bottomMargin = px(12); bd.setLayoutParams(lp); bd.setTextSize(18); dos.addView(bd); } f.addView(dos); }
        TextView s = boton("Salir", 0xFF2A3035); s.setOnClickListener(x -> finish()); f.addView(s);
        i.addView(f);
        v.addView(i, new LinearLayout.LayoutParams(-2, -1));
        ScrollView sc = new ScrollView(this); lista = new LinearLayout(this); lista.setOrientation(LinearLayout.VERTICAL); sc.addView(lista);
        LinearLayout.LayoutParams ls = new LinearLayout.LayoutParams(0, -1, 1); ls.leftMargin = px(24); v.addView(sc, ls);
        setContentView(v);
        if (flujo) estado.setText("Con las 4 cámaras de 1080p conectadas y el USB puesto:\n\nPaso 1: toca «Instalar driver». Cuando te lo pida, saca el USB y ponlo de nuevo. Espera el ✓ verde arriba.\n\nPaso 2: toca «Probar las 4 cámaras» y espera. Al final, saca el USB.");
        else if (soloDriver) estado.setText("1. Deja el USB puesto.\n2. Toca «Instalar driver».\n3. Cuando te lo pida, saca el USB y vuelve a ponerlo.\n\nArriba a la derecha verás si quedó instalado.");
        reposo();
    }
    /** Sin nada corriendo: qué botones salen, y si el driver está puesto. */
    private void reposo() {
        boolean si = Tipo.ofrece(this, 1920, 4320);
        cartel.setText(si ? "✓  Driver nuevo INSTALADO" : "Driver: el original"); cartel.setBackground(caja(si ? VERDE : 0xFF3A4249, 10));
        boton.setText("Una cámara"); boton.setVisibility(soloDriver || flujo ? View.GONE : View.VISIBLE);
        if (flujo) { driver.setText(si ? "Paso 1 · Driver ✓ instalado" : "Paso 1 · Instalar driver"); driver.setVisibility(View.VISIBLE); cuatro.setVisibility(View.VISIBLE); }
        else { driver.setVisibility(si ? View.GONE : View.VISIBLE); cuatro.setVisibility(si || !soloDriver ? View.VISIBLE : View.GONE); }
    }
    private TextView boton(String s, int c) { TextView t = texto(s, 21, 0xFFFFFFFF); t.setGravity(Gravity.CENTER); t.setBackground(caja(c, 14)); LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(px(172), px(66)); l.rightMargin = px(16); t.setLayoutParams(l); return t; }

    @Override public void onWindowFocusChanged(boolean si) {
        super.onWindowFocusChanged(si);
        if (si) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
    }
    static volatile boolean viendo;
    /** Mientras se ve, el launcher no pone encima su aviso de puertas: al cambiar cámaras hay puertas abiertas. */
    public static boolean seVe() { return viendo; }
    @Override protected void onStart() { super.onStart(); viendo = true; }
    @Override protected void onStop() { super.onStop(); viendo = false; cortar("Se salió de la prueba"); }

    private void cortar(String por) { if (corre && !parar) { motivo = por; parar = true; decir("Dejando todo como estaba…"); } }
    private void decir(String s) { runOnUiThread(() -> estado.setText(s)); }

    /** Por qué no se puede probar ahora; null si se puede. */
    static String impide() {
        Servicio s = Servicio.yo;
        if (s == null) return null;
        if (s.auto.reversa()) return "Está en reversa";
        return s.auto.sabeVelocidad && s.auto.velocidad > 0 ? "El carro se está moviendo" : null;
    }

    private void empezar() {
        String no = impide();
        if (no != null) { estado.setText(no + ". La prueba solo se hace con el carro quieto."); return; }
        if (checkSelfPermission("android.permission.CAMERA") != android.content.pm.PackageManager.PERMISSION_GRANTED) { requestPermissions(new String[]{"android.permission.CAMERA"}, 1); return; }
        corre = true; parar = false; motivo = null;
        boton.setText("Detener"); boton.setVisibility(View.VISIBLE); driver.setVisibility(View.GONE); cuatro.setVisibility(View.GONE); ver.setVisibility(View.GONE); lista.removeAllViews(); imagen.setImageBitmap(null); estado.setTextColor(TEXTO);
        new Thread(alEmpezar, "prueba-camara").start();
    }
    private Runnable alEmpezar = this::probar;

    // ======================= las cuatro de 1080p juntas, con el driver de prueba =======================
    /** Nombre, tamaño de las cuatro apiladas y registros del chip (ver config-360-rav4/driver1080/gancho.c). Primero enteras; después, recortadas al máximo que declara el procesador (3504 de alto). */
    /**
     * Recortes de altura a ciegas: el captador de la radio solo acepta hasta 3504 de alto y las 4 enteras miden 4320. No tenemos la hoja de datos del chip, así que se prueban muchos valores del registro que parece fijar las
     * líneas activas por cámara (0x16 del decodificador; la hipótesis es 0xf0 ≈ 1080 líneas). Para cada valor se declara el alto que tocaría (4 × líneas). El que entregue las 4 cámaras es el bueno. Los registros se afinan luego con la hoja de datos.
     */
    private static String[][] variantes() {
        java.util.List<String[]> l = new java.util.ArrayList<>();
        l.add(new String[]{"Enteras 4320 (control)", "1920x4320", "-"});
        int[] v16 = {0xc4, 0xc0, 0xbe, 0xbc, 0xb8, 0xb4, 0xb0, 0xac, 0xa8, 0xa0, 0x98, 0x90};   // de ~3528 a ~2880 de alto total
        for (int v : v16) {
            int lineas = Math.round(1080f * v / 0xf0), alto = (lineas * 4) & ~0xf;   // múltiplo de 16
            if (alto > 3504) alto = 3504;
            l.add(new String[]{"0x16=" + Integer.toHexString(v) + " (" + alto + ")", "1920x" + alto, "16=" + Integer.toHexString(v)});
        }
        // por si el alto se fija en la página MIPI (0x21/0x35) y no en el decodificador
        l.add(new String[]{"MIPI 35=cc (3456)", "1920x3456", "35=cc,21=0d"});
        l.add(new String[]{"MIPI 35=c0 (3456)", "1920x3456", "35=c0,21=0c"});
        l.add(new String[]{"Decod 1d (3456)", "1920x3456", "v1c=07,v1d=20"});
        return l.toArray(new String[0][]);
    }
    private static final String DRIVER = "sys.orbita.driver";

    private void empezarCuatro() {
        new Cuadro(this).aviso("Probar las 4 en 1080p", "Necesitas las 4 cámaras de 1080p conectadas." + (Tipo.ofrece(this, 1920, 4320) ? "" : " El driver nuevo no está instalado: primero se instala.") + "\n\nSi algo se ve raro, apaga la radio y enciéndela: vuelve todo lo original.", "Empezar", () -> {
            alEmpezar = this::probarCuatro; empezar(); alEmpezar = this::probar;
        }, "Cancelar");
    }

    /** Solo poner el driver, y decir si quedó. */
    private void instalar() {
        Context c = getApplicationContext();
        Registro.anotar("instalar driver: empieza");
        Servicio.prestar(true);
        String no; try { no = ponerDriver(c); } catch (RuntimeException q) { Registro.falla("instalar driver", q); no = "Falló: " + q; }
        ModoSensor.avisar(c, "sys.orbita.pide", "0");
        Servicio.prestar(false);
        Registro.anotar("instalar driver: " + (no == null ? "INSTALADO" : no));
        final String z = no;
        runOnUiThread(() -> {
            corre = false; reposo();
            estado.setText(z == null ? "✓  DRIVER INSTALADO\n\nCon las 4 cámaras de 1080p conectadas, toca «Las 4 en 1080p» para ver si llegan.\nDura hasta reiniciar la radio." : "✗  NO SE INSTALÓ\n\n" + z + ".");
        });
    }

    /** Devuelve null si el driver quedó puesto; si no, qué pasó. */
    private String ponerDriver(Context c) {
        if (Tipo.ofrece(c, 1920, 4320)) return null;
        ModoSensor.avisar(c, DRIVER + ";sys.orbita.pide;sys.orbita.fin", "esperando;1;0");
        decir("Saca el USB, cuenta hasta 3 y vuelve a ponerlo.\n\nLa radio pondrá el driver de prueba desde ahí.");
        String e = "";
        for (int i = 0; i < 180 && esperar(1000); i++) {
            e = ModoSensor.leer(DRIVER);
            if (e.equals("poniendo")) decir("Poniendo el driver de prueba…");
            else if (e.equals("puesto")) { for (int k = 0; k < 10 && esperar(1000); k++) if (Tipo.ofrece(c, 1920, 4320)) return null; return "El driver se puso, pero Android no ofrece el tamaño nuevo"; }
            else if (!e.isEmpty() && !e.equals("esperando")) break;
        }
        if (parar) return motivo;
        switch (e) {
            case "distinto": return "Los archivos de esta radio no son los esperados. No se tocó nada";
            case "copia": return "No se pudo copiar el driver desde el USB. No se tocó nada";
            case "montar": return "La radio no dejó poner el driver de prueba. No se tocó nada";
            case "inestable": return "El programa de cámara no aguantó el driver de prueba. Ya se volvió al original";
            default: return "La radio no leyó las órdenes del USB. No se tocó nada";
        }
    }

    private void probarCuatro() {
        String[][] VARIANTES = variantes();
        Context c = getApplicationContext();
        StringBuilder t = new StringBuilder("Las cuatro cámaras de 1080p juntas · Órbita ").append(Act.currentVersion(c)).append("\n").append(Almacen.ahora("yyyy-MM-dd HH:mm:ss")).append("\nAntes de empezar: ").append(ModoSensor.actual()).append("\n\n");
        hilo = new HandlerThread("prueba-camara2"); hilo.start(); h = new Handler(hilo.getLooper());
        Registro.anotar("prueba de las cuatro en 1080p: empieza · estaba en " + ModoSensor.actual());
        Servicio.prestar(true);
        ModoSensor.guardar(c);
        esperar(900);
        String no = null; Resultado mejor = null; File d = null;
        try {
            no = ponerDriver(c);
            t.append("Driver de prueba: ").append(no == null ? "puesto" : no).append("\n");
            if (no == null) {
                for (int i = 0; i < 15 && (d = Informe.carpeta(c, "OrbitaPrueba4x1080")) == null && esperar(1000); i++) ;
                for (int i = 0; i < VARIANTES.length && !parar; i++) {
                    String[] m = VARIANTES[i];
                    decir("Prueba " + (i + 1) + " de " + VARIANTES.length + "\nLas 4 juntas · " + m[0]);
                    Resultado x = new Resultado(); x.modo = "1080p_25fps"; x.nombre = m[0]; x.tam = m[1]; x.reg = m[2]; x.alto = Integer.parseInt(m[1].substring(5));
                    if (!ModoSensor.poner(c, "4", x.modo, x.tam, x.reg)) { no = "La radio no dejó cambiar el modo de la cámara"; break; }
                    try { intentar(x); } catch (Exception q) { x.falla = q.getMessage() == null ? q.toString() : q.getMessage(); }
                    if (parar) break;
                    t.append(String.format(Locale.US, "%-14s · %s · %s · se ven %d de 4 · cuadros %d · señal %s · luz %.0f · contraste %.0f · parecido %.2f%s\n", m[0], x.tam, x.reg, x.buenas, x.cuadros, x.senal.isEmpty() ? "?" : x.senal, x.luz, x.contraste, x.parecido, x.falla == null ? "" : " · " + x.falla));
                    if (x.jpg != null && d != null) try { Almacen.escribir(new File(d, (i + 1) + "_" + m[0].replace(", ", "_") + "_" + x.buenas + "_de_4.jpg"), x.jpg); } catch (Exception q) { d = null; }
                    if (x.jpg != null) { Bitmap b = BitmapFactory.decodeByteArray(x.jpg, 0, x.jpg.length, chica(x.jpg)); runOnUiThread(() -> agregar(x, b)); }
                    if (x.buenas > (mejor == null ? 0 : mejor.buenas)) mejor = x;
                }
            }
        } catch (RuntimeException q) { Registro.falla("prueba de las cuatro", q); t.append(q).append("\n"); }
        ModoSensor.avisar(c, "sys.orbita.fin;sys.orbita.pide", "1;0");   // el guion del USB guarda los registros y termina
        boolean repuesto = ModoSensor.restaurar(c);
        Servicio.prestar(false);
        hilo.quitSafely();
        t.append("\nAl terminar: ").append(ModoSensor.actual()).append(motivo == null ? "" : "\nSe cortó: " + motivo).append("\n");
        boolean guardado = false;
        if (d != null) try { Almacen.escribir(new File(d, "resultado.txt"), t.toString().getBytes("UTF-8")); guardado = true; } catch (Exception q) { Registro.falla("resultado de la prueba", q); }
        Registro.anotar("prueba de las cuatro en 1080p, resultado:\n" + t);
        String s = no != null ? no + "." : motivo != null ? motivo + ". La prueba quedó a medias." : mejor == null ? "El driver se puso, pero no llegó una imagen que se entienda." : mejor.buenas == 4 ? "¡Se ven las 4 cámaras juntas en 1080p!" : "Se ven " + mejor.buenas + " de 4. Revisa las fotos de la derecha.";
        String z = s + "\n\n" + (repuesto ? "Las cámaras volvieron al modo de antes. " : "Falta reponer el modo de las cámaras: se hace solo al reiniciar la radio. ") + (no != null ? "" : "El driver de prueba se va al reiniciar. ") + (guardado ? "Guardado en OrbitaPrueba4x1080/" + d.getName() + ". Espera 10 segundos antes de sacar el USB." : "");
        final Resultado g = mejor;
        runOnUiThread(() -> {
            corre = false; reposo(); estado.setText(z);
            if (g == null || g.buenas < 2) return;
            ver.setVisibility(View.VISIBLE);
            ver.setOnClickListener(q -> {
                Ajuste a = new Ajuste(this); a.p.edit().putString("cuatro_tam", g.tam).putString("cuatro_reg", g.reg).commit(); a.poner("tipo_camara", Tipo.CUATRO_1080);
                Servicio v = Servicio.yo; if (v != null) v.cambiarTipo();
                new Cuadro(this).aviso("Ya puedes ver el 360", "Vuelve a la cámara para verlo. Las uniones saldrán corridas: la calibración es de las cámaras de 720p.\n\nAl reiniciar la radio vuelve todo a 720p.", "Listo", this::finish, null);
            });
        });
    }

    /** Espera atenta: si ponen reversa o el carro se mueve, la prueba se corta ya. */
    private boolean esperar(long ms) {
        for (long t = SystemClock.elapsedRealtime(); !parar && SystemClock.elapsedRealtime() - t < ms; SystemClock.sleep(40)) { String no = impide(); if (no != null) cortar(no); }
        return !parar;
    }

    private void probar() {
        Context c = getApplicationContext();
        List<Resultado> r = new ArrayList<>();
        StringBuilder t = new StringBuilder("Prueba de una cámara en el puerto de las cuatro · Órbita ").append(Act.currentVersion(c)).append("\n").append(Almacen.ahora("yyyy-MM-dd HH:mm:ss")).append("\nAntes de empezar: ").append(ModoSensor.actual()).append("\n\n");
        File d = Informe.carpeta(c, CARPETA);
        boolean deja = true;
        Registro.anotar("prueba de una cámara: empieza · estaba en " + ModoSensor.actual());
        hilo = new HandlerThread("prueba-camara2"); hilo.start(); h = new Handler(hilo.getLooper());
        Servicio.prestar(true);
        try {
            decir("Soltando la cámara…");
            ModoSensor.guardar(c);
            esperar(900);
            int total = 4 * MODOS.length, n = 0;
            for (int e = 0; e < 4 && !parar && deja; e++) for (String[] m : MODOS) {
                if (parar) break;
                decir("Prueba " + ++n + " de " + total + "\nEntrada " + (e + 1) + " · " + m[1]);
                Resultado x = new Resultado(); x.entrada = e + 1; x.modo = m[0]; x.nombre = m[1];
                if (!ModoSensor.poner(c, "" + e, m[0])) { deja = false; t.append("La radio no dejó cambiar el modo (sigue en ").append(ModoSensor.actual()).append(")\n"); break; }
                try { intentar(x); } catch (Exception q) { x.falla = q.getMessage() == null ? q.toString() : q.getMessage(); }
                if (parar) break;
                r.add(x);
                t.append(String.format(Locale.US, "Entrada %d · %-16s · %s · cuadros %d · señal %s · luz %.0f · contraste %.0f · parecido %.2f%s\n", x.entrada, x.modo, x.seVe() ? "SE VE" : x.cuadros > 0 ? "no se ve" : "nada  ", x.cuadros, x.senal.isEmpty() ? "?" : x.senal, x.luz, x.contraste, x.parecido, x.falla == null ? "" : " · " + x.falla));
                if (x.jpg != null && d != null) try { Almacen.escribir(new File(d, "entrada" + x.entrada + "_" + x.modo + (x.seVe() ? "_SE_VE" : "") + ".jpg"), x.jpg); } catch (Exception q) { d = null; }
                if (x.seVe()) { Bitmap b = BitmapFactory.decodeByteArray(x.jpg, 0, x.jpg.length, chica(x.jpg)); runOnUiThread(() -> agregar(x, b)); }
            }
        } catch (RuntimeException q) { Registro.falla("prueba de una cámara", q); t.append(q).append("\n"); }
        boolean repuesto = ModoSensor.restaurar(c);
        Servicio.prestar(false);
        hilo.quitSafely();
        t.append("\nAl terminar: ").append(ModoSensor.actual()).append(motivo == null ? "" : "\nSe cortó: " + motivo).append("\n");
        boolean guardado = false;
        if (d != null) try { Almacen.escribir(new File(d, "resultado.txt"), t.toString().getBytes("UTF-8")); guardado = true; } catch (Exception q) { Registro.falla("resultado de la prueba", q); }
        Registro.anotar("prueba de una cámara, resultado:\n" + t);
        fin(r, deja, repuesto, guardado ? CARPETA + "/" + d.getName() : null);
    }
    private static BitmapFactory.Options chica(byte[] j) { BitmapFactory.Options o = new BitmapFactory.Options(); o.inSampleSize = 4; return o; }

    private void fin(List<Resultado> r, boolean deja, boolean repuesto, String donde) {
        int alta = 0, baja = 0; boolean senal = false;
        for (Resultado x : r) { if (x.seVe()) { if (x.modo.contains("1080")) alta++; else baja++; } senal |= "true".equals(x.senal); }
        String s = !deja ? "Esta radio no dejó cambiar el modo de la cámara. No se pudo probar."
                : motivo != null ? motivo + ". La prueba quedó a medias" + (alta + baja > 0 ? ", pero ya hubo imagen: mírala a la derecha." : ".")
                : alta > 0 ? "Hay imagen en 1080p. Revisa a la derecha con qué entrada y modo se ve bien."
                : baja > 0 ? "Solo hubo imagen en modos de 720p. Revisa a la derecha si se ve bien o deformada."
                : senal ? "La radio notó una señal, pero ninguna imagen se entendió."
                : "No hubo imagen con ningún modo.";
        String z = s + "\n\n" + (repuesto ? "Todo quedó como estaba. " : "Falta reponer el modo de las 4 cámaras: se hace solo al reiniciar la radio. ") + (donde == null ? "No había USB: las fotos no se guardaron." : "Guardado en el USB: " + donde);
        runOnUiThread(() -> { corre = false; reposo(); estado.setText(z); });
    }

    private void agregar(Resultado x, Bitmap b) {
        LinearLayout f = new LinearLayout(this); f.setOrientation(LinearLayout.VERTICAL); f.setBackground(caja(CAJA, 12)); f.setPadding(px(10), px(10), px(10), px(10));
        ImageView v = new ImageView(this); v.setImageBitmap(b); v.setAdjustViewBounds(true); f.addView(v, -1, -2);
        f.addView(texto((x.alto > 0 ? "Se ven " + x.buenas + " de 4" : "Entrada " + x.entrada) + " · " + x.nombre + ("true".equals(x.senal) ? " · con señal" : ""), 17, TEXTO));
        f.setOnClickListener(q -> { if (!corre) imagen.setImageBitmap(BitmapFactory.decodeByteArray(x.jpg, 0, x.jpg.length)); });
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2); l.bottomMargin = px(12);
        lista.addView(f, l);
    }

    // ======================= un intento: abrir, mirar y cerrar =======================
    private volatile boolean perdida;
    private volatile int llegaron;
    private volatile boolean mirando;

    private void intentar(Resultado x) throws Exception {
        boolean alta = x.modo.contains("1080");
        int w = alta ? 1920 : 1280, al = x.alto > 0 ? x.alto : alta ? 1080 : 720;
        SurfaceTexture st = new SurfaceTexture(false); st.setDefaultBufferSize(w, al);
        Surface s = new Surface(st);
        ImageReader l = ImageReader.newInstance(w, al, ImageFormat.YUV_420_888, 2);
        CameraDevice cam = null; CameraCaptureSession ses = null;
        llegaron = 0; perdida = false; mirando = true;
        final YuvImage[] ultima = new YuvImage[1];
        l.setOnImageAvailableListener(q -> {
            try (Image i = q.acquireLatestImage()) { if (i == null || !mirando) return; if (++llegaron % 6 == 0) { YuvImage y = copiar(i); synchronized (ultima) { ultima[0] = y; } } } catch (RuntimeException e) { Registro.falla("cuadro de la prueba", e); }
        }, h);
        try {
            cam = abrir();
            try { ses = sesion(cam, Arrays.asList(s, l.getSurface())); } catch (Exception e) { ses = sesion(cam, Collections.singletonList(l.getSurface())); s.release(); s = null; }
            CaptureRequest.Builder b = cam.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW);
            if (s != null) b.addTarget(s);
            b.addTarget(l.getSurface());
            b.set(CaptureRequest.CONTROL_MODE, CaptureRequest.CONTROL_MODE_AUTO);
            ses.setRepeatingRequest(b.build(), null, h);
            // los primeros cuadros suelen llegar oscuros: se mira un rato y se queda con el último
            for (int i = 0; i < 12 && esperar(200); i++) {
                YuvImage y; synchronized (ultima) { y = ultima[0]; ultima[0] = null; }
                if (y != null) { medir(x, y); byte[] j = x.jpg; Bitmap m = BitmapFactory.decodeByteArray(j, 0, j.length, chica(j)); runOnUiThread(() -> imagen.setImageBitmap(m)); }
                if (perdida) throw new IllegalStateException("otra app se llevó la cámara");
                if (x.jpg != null && llegaron > 30) break;
            }
            x.cuadros = llegaron; x.senal = ModoSensor.senal();
        } finally {
            mirando = false;
            if (ses != null) try { ses.close(); } catch (RuntimeException e) { }
            if (cam != null) cam.close();
            SystemClock.sleep(250);   // que termine de soltarla antes de cambiar el modo otra vez
            l.close(); if (s != null) s.release(); st.release();
        }
    }

    @SuppressWarnings("MissingPermission")
    private CameraDevice abrir() throws Exception {
        CameraManager m = (CameraManager) getSystemService(CAMERA_SERVICE);
        Exception ultimo = null;
        for (int i = 0; i < 3 && !parar; i++) {
            CompletableFuture<CameraDevice> p = new CompletableFuture<>();
            try {
                m.openCamera("1", new CameraDevice.StateCallback() {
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
                sendBroadcast(new Intent("com.nwd.ACTION_BACKGROUND_TASK_FINISH").setPackage(ORIGINAL).putExtra("extra_sleep_wake_reason", 2));
                esperar(1200);
            }
        }
        throw ultimo == null ? new IllegalStateException("detenida") : ultimo;
    }

    private CameraCaptureSession sesion(CameraDevice c, List<Surface> a) throws Exception {
        CompletableFuture<CameraCaptureSession> p = new CompletableFuture<>();
        c.createCaptureSession(a, new CameraCaptureSession.StateCallback() {
            @Override public void onConfigured(CameraCaptureSession s) { p.complete(s); }
            @Override public void onConfigureFailed(CameraCaptureSession s) { p.completeExceptionally(new IllegalStateException("no aceptó el tamaño de imagen")); }
        }, h);
        return p.get(5, TimeUnit.SECONDS);
    }

    static YuvImage copiar(Image i) {
        int w = i.getWidth(), al = i.getHeight();
        Image.Plane[] p = i.getPlanes();
        ByteBuffer y = p[0].getBuffer(), u = p[1].getBuffer(), v = p[2].getBuffer();
        int yf = p[0].getRowStride(), cf = p[1].getRowStride(), cp = p[1].getPixelStride();
        byte[] n = new byte[w * al * 3 / 2];
        for (int j = 0; j < al; j++) { y.position(j * yf); y.get(n, j * w, w); }
        for (int j = 0; j < al / 2; j++) for (int k = 0, o = w * al + j * w; k < w / 2; k++) { n[o++] = v.get(j * cf + k * cp); n[o++] = u.get(j * cf + k * cp); }
        return new YuvImage(n, ImageFormat.NV21, w, al, null);
    }

    static void medir(Resultado x, YuvImage f) {
        byte[] n = f.getYuvData(); int w = f.getWidth(), al = f.getHeight(), c = 0; double s = 0, s2 = 0, dif = 0;
        for (int j = 8; j < al - 8; j += 8) for (int i = 8; i < w - 8; i += 8) { int a = n[j * w + i] & 255, b = n[(j + 2) * w + i] & 255; s += a; s2 += a * a; dif += Math.abs(a - b); c++; }
        if (al > 2000) {   // las cuatro apiladas: cuántas se entienden
            x.buenas = 0;
            for (int k = 0; k < 4; k++) {
                int y0 = al / 4 * k; double a1 = 0, a2 = 0, a3 = 0; int q = 0;
                for (int j = y0 + 8; j < y0 + al / 4 - 8; j += 8) for (int i = 8; i < w - 8; i += 8) { int a = n[j * w + i] & 255, b = n[(j + 2) * w + i] & 255; a1 += a; a2 += a * a; a3 += Math.abs(a - b); q++; }
                double con = Math.sqrt(Math.max(0, a2 / q - a1 / q * (a1 / q)));
                if (con > 10 && a3 / q / con < .6) x.buenas++;
            }
        }
        x.luz = (float) (s / c); x.contraste = (float) Math.sqrt(Math.max(0, s2 / c - s / c * (s / c))); x.parecido = (float) (dif / c / Math.max(1, x.contraste));
        ByteArrayOutputStream o = new ByteArrayOutputStream(1 << 19); f.compressToJpeg(new Rect(0, 0, w, al), 90, o); x.jpg = o.toByteArray();
    }
}
