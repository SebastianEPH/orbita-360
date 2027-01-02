package pe.radio.orbita360;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

/** El menú del engranaje y sus páginas de ajustes. */
public final class Menu extends Activity {
    private static final int TEXTO = 0xFFF0F3F5, TENUE = 0xFF9AA5AD, LINEA = 0xFF2A3035, CAJA = 0xFF191D20, AZUL = 0xFF1E8CFF;
    private FrameLayout raiz;
    private LinearLayout hoja;
    private String pagina = "";
    private Ajuste aj;
    private Almacen al;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        aj = new Ajuste(this); al = new Almacen(this);
        raiz = new FrameLayout(this); raiz.setBackgroundColor(Color.BLACK);
        setContentView(raiz);
        String p = getIntent().getStringExtra("pagina");
        abrir(b != null ? b.getString("pagina", "") : p == null ? "" : p);
    }
    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); b.putString("pagina", pagina); }
    @Override protected void onResume() { super.onResume(); if (pagina.equals("Ajustes") || pagina.equals("Avanzado")) abrir(pagina); }
    @Override public void onBackPressed() { if (pagina.isEmpty()) super.onBackPressed(); else abrir(""); }
    @Override public void onWindowFocusChanged(boolean si) {
        super.onWindowFocusChanged(si);
        if (si) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
    }

    private int px(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private TextView texto(String s, int sp, int c) { TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(c); return t; }
    private RippleDrawable caja(int color, int borde, int radio) { GradientDrawable g = new GradientDrawable(); g.setColor(color); g.setCornerRadius(px(radio)); if (borde != 0) g.setStroke(px(1), borde); return new RippleDrawable(ColorStateList.valueOf(0x33FFFFFF), g, null); }

    private void abrir(String p) {
        pagina = p;
        raiz.removeAllViews();
        LinearLayout v = new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL);
        raiz.addView(v, -1, -1);
        LinearLayout arriba = new LinearLayout(this); arriba.setGravity(Gravity.CENTER_VERTICAL); arriba.setBackgroundColor(0xFF15181B);
        Dibujo atras = new Dibujo("atras"); atras.setContentDescription("Volver"); atras.setBackground(caja(0, 0, 10)); atras.setOnClickListener(x -> onBackPressed());
        arriba.addView(atras, px(84), px(64));
        arriba.addView(texto(p.isEmpty() ? "Cámara 360" : p, 24, TEXTO));
        v.addView(arriba, -1, px(64));
        if (p.isEmpty()) { tarjetas(v); return; }
        ScrollView s = new ScrollView(this); s.setFillViewport(true);
        hoja = new LinearLayout(this); hoja.setOrientation(LinearLayout.VERTICAL); hoja.setPadding(px(36), px(14), px(36), px(36));
        s.addView(hoja); v.addView(s, -1, -1);
        switch (p) { case "Calibración": calibracion(); break; case "Vistas": vistas(); break; case "Ajustes": ajustes(); break; case "Avanzado": avanzado(); break; default: version(); }
    }

    private void tarjetas(LinearLayout v) {
        String[][] t = {{"Grabaciones", "video"}, {"Calibración", "pieza"}, {"Vistas", "ojo"}, {"Ajustes", "engranaje"}, {"Actualizar", "bajar"}, {"Guardar informe", "informe"}, {"Versión", "capas"}, {"Avanzado", "chip"}};
        LinearLayout g = new LinearLayout(this); g.setOrientation(LinearLayout.VERTICAL); g.setGravity(Gravity.CENTER); g.setPadding(px(40), px(20), px(40), px(30));
        for (int f = 0; f < 2; f++) {
            LinearLayout r = new LinearLayout(this); r.setGravity(Gravity.CENTER);
            for (int i = 0; i < 4 && f * 4 + i < t.length; i++) {
                String[] k = t[f * 4 + i];
                LinearLayout c = new LinearLayout(this); c.setOrientation(LinearLayout.VERTICAL); c.setGravity(Gravity.CENTER); c.setBackground(caja(CAJA, 0xFF4B545B, 14));
                c.addView(new Dibujo(k[1]), px(104), px(104));
                TextView n = texto(k[0], 22, TEXTO); n.setGravity(Gravity.CENTER); n.setPadding(0, px(8), 0, 0); c.addView(n);
                c.setOnClickListener(x -> { if (k[0].equals("Grabaciones")) startActivity(new Intent(this, Grabaciones.class)); else if (k[0].equals("Actualizar")) new Act(this).check(); else if (k[0].equals("Guardar informe")) informe(); else if (k[0].equals("Avanzado")) driver(); else abrir(k[0]); });
                LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(px(250), px(216)); l.setMargins(px(16), px(20), px(16), px(20));
                r.addView(c, l);
            }
            g.addView(r, -1, -2);
        }
        v.addView(g, -1, -1);
    }

    // ======================= piezas =======================
    private void titulo(String s) { TextView t = texto(s, 16, TENUE); t.setPadding(px(6), px(24), 0, px(8)); hoja.addView(t); }

    private LinearLayout fila(String t, String d, View control) {
        LinearLayout f = new LinearLayout(this); f.setGravity(Gravity.CENTER_VERTICAL); f.setPadding(px(22), px(13), px(22), px(13)); f.setBackground(caja(CAJA, LINEA, 12)); f.setMinimumHeight(px(70));
        LinearLayout i = new LinearLayout(this); i.setOrientation(LinearLayout.VERTICAL);
        i.addView(texto(t, 20, TEXTO));
        if (d != null) i.addView(texto(d, 15, TENUE));
        f.addView(i, new LinearLayout.LayoutParams(0, -2, 1));
        if (control != null) f.addView(control);
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-1, -2); l.bottomMargin = px(8);
        hoja.addView(f, l);
        return f;
    }

    private void cambio(String k) {
        Servicio s = Servicio.yo;
        if (s != null && (k.equals("grabar") || k.equals("minutos") || k.equals("calidad"))) s.grabarSiToca();
    }

    private void si(String t, String d, String k) {
        Switch s = new Switch(this); s.setChecked(aj.si(k)); s.setClickable(false); s.setScaleX(1.35f); s.setScaleY(1.35f);
        s.setThumbTintList(new ColorStateList(new int[][]{{android.R.attr.state_checked}, {}}, new int[]{AZUL, 0xFFB5BEC4}));
        fila(t, d, s).setOnClickListener(v -> { s.toggle(); aj.poner(k, s.isChecked()); cambio(k); });
    }

    private void elegir(String t, String d, String k, int[] v, String[] n) {
        TextView x = texto("", 19, AZUL);
        Runnable r = () -> { String s = aj.num(k) + ""; for (int i = 0; i < v.length; i++) if (v[i] == aj.num(k)) s = n[i]; x.setText(s + "  ▾"); };
        r.run();
        fila(t, d, x).setOnClickListener(q -> {
            int m = 0; for (int i = 0; i < v.length; i++) if (v[i] == aj.num(k)) m = i;
            new Cuadro(this).elegir(t, n, m, i -> { aj.poner(k, v[i]); r.run(); cambio(k); });
        });
    }

    private void accion(String t, String d, Runnable r) { fila(t, d, texto("›", 30, TENUE)).setOnClickListener(v -> r.run()); }
    private void decir(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    /** Fotos, registros y ajustes en una carpeta del USB, para revisarlos en la computadora. */
    private void informe() {
        if (Informe.lanzador != null) { finish(); Informe.lanzador.run(); return; }
        decir("Guardando el informe…");
        new Thread(() -> { File d = Informe.carpeta(this); if (d != null) Informe.datos(this, d); runOnUiThread(() -> decir(d == null ? "No encuentro ningún USB. Ponlo y vuelve a tocar" : "Informe guardado en el USB")); }).start();
    }

    // ======================= páginas =======================
    private void vistas() {
        titulo("Pantalla");
        si("Vista de arriba a la derecha", "Si está apagado, va a la izquierda, del lado del conductor", "ave_derecha");
        si("Mostrar el carro", null, "carro");
        si("Vuelta al abrir", "El carro gira unos segundos al abrir la cámara a mano", "vuelta_inicio");
        titulo("Cada cámara");
        elegir("Forma de la imagen", "Cómo se ve cada cámara. No cambia la vista desde arriba ni los videos", "forma_camara", new int[]{0, 1, 2, 3}, new String[]{"Llena el recuadro, como la app de fábrica", "4:3", "16:9, tal como llega", "16:9, recortando los lados"});
        titulo("Cámara de atrás");
        si("Como en un espejo", "Lo que está a tu izquierda se ve a la izquierda", "espejo");
        titulo("Guías");
        si("Guías al ir adelante", null, "guias_del");
        si("Guías en reversa", null, "guias_tra");
        si("Invertir el sentido del timón", "Actívalo si las guías doblan al revés", "guias_invertir");
        si("Línea del ancho del carro", "En las vistas de las llantas", "regla");
    }

    /** Lo que no es de todos los días, todo junto (pedido del dueño). */
    private void avanzado() {
        boolean si = Tipo.ofrece(this, 1920, 4320);
        titulo("Driver de las cámaras");
        accion("Instalar driver", si ? "✓ INSTALADO. Se quita al reiniciar la radio" : "No instalado: la radio usa el original", this::driver);
        titulo("Cámaras");
        tipoDeCamara();
        accion("Probar cámaras", "Una cámara suelta en todos los modos, o las 4 de 1080p juntas con el driver de prueba. Al final deja todo como estaba", () -> startActivity(new Intent(this, PruebaCamara.class)));
        accion("Cámara de atrás (RCA amarillo)", "Busca la cámara de esa entrada, la prueba junto con el 360 y la muestra en vivo. No necesita la señal de reversa", () -> startActivity(new Intent(this, PruebaAtras.class)));
        titulo("Pruebas");
        si("Modo test", "Muestra el botón Guardar en la cámara. Cada toque deja en el USB una carpeta nueva con las 4 cámaras, todas las vistas y los datos del carro", "modo_test");
    }
    private void driver() { startActivity(new Intent(this, PruebaCamara.class).putExtra("flujo", true)); }

    private void tipoDeCamara() {
        TextView x = texto(Tipo.de(aj).cual == Tipo.CUATRO_1080 ? "1080p, las 4  ▾" : Tipo.de(aj).juntas ? "720p, con 360  ▾" : "1080p, de a una  ▾", 19, AZUL);
        fila("Tipo de cámara", "En uso: " + Tipo.de(aj).nombre() + ". La radio no lo detecta sola: tiene que ser el de las cámaras conectadas", x).setOnClickListener(q -> new Cuadro(this).elegir("Tipo de cámara", Tipo.NOMBRE, Tipo.de(aj).cual, i -> {
            if (i == Tipo.CUATRO_1080 && !Tipo.ofrece(this, Tipo.de(aj).cual == i ? Tipo.de(aj).ancho : 1920, 4320)) { new Cuadro(this).aviso("Primero instala el driver", "Las 4 cámaras de 1080p juntas necesitan el driver nuevo. Se quita al reiniciar la radio.", "Instalar driver", this::driver, "Cancelar"); return; }
            Runnable poner = () -> { aj.poner("tipo_camara", i); Servicio s = Servicio.yo; if (s != null) s.cambiarTipo(); abrir(pagina); };
            if (new Tipo(i).juntas || !Tipo.de(aj).juntas) poner.run();
            else new Cuadro(this).aviso("Una cámara a la vez", "Con el driver original, la radio recibe las cámaras de 1080p de a una. Podrás ver adelante, atrás, izquierda o derecha, pero no la vista desde arriba, el 3D, las llantas ni la grabación.\n\nElígelo solo si las cámaras conectadas son de 1080p: con las de 720p no se vería nada.", "Usar 1080p", poner, "Cancelar");
        }));
    }

    private void ajustes() {
        if (Informe.lanzador != null) {   // solo dentro del launcher: sola, la app no tiene un carro antes de la cámara
            titulo("Al tocar el carro");
            elegir("Cómo se abre la cámara", "Si la abre el carro, por ejemplo en reversa, siempre va directo a la cámara que toca", "al_tocar", new int[]{1, 0}, new String[]{"El carro se queda y aparece el lugar en 3D", "El carro gira y se va al costado"});
        }
        titulo("Abrir la cámara sola");
        si("Al poner reversa", null, "abrir_reversa");
        elegir("Maniobra: solo por debajo de", "Después de la reversa la cámara sigue abierta aunque cambies de palanca. Pasar por neutro no cambia nada. Termina en P con el freno de mano, al poner el freno de mano estando en neutro, o al pasar esta velocidad", "maniobra_hasta", new int[]{10, 15, 20, 25}, new String[]{"10 km/h", "15 km/h", "20 km/h", "25 km/h"});
        si("Con las direccionales", null, "abrir_direccional");
        elegir("Direccionales: solo por debajo de", null, "abrir_hasta", new int[]{0, 10, 15, 20, 30, 40, 60}, new String[]{"Cualquier velocidad", "10 km/h", "15 km/h", "20 km/h", "30 km/h", "40 km/h", "60 km/h"});
        si("Al ir despacio", "Con la palanca en D: para estacionarse, pasar por lugares estrechos o el tráfico. Si la quitas, no vuelve a salir hasta pasar la velocidad de más abajo", "abrir_lento");
        elegir("Ir despacio: abrir por debajo de", null, "lento_abre", new int[]{5, 7, 10, 15}, new String[]{"5 km/h", "7 km/h", "10 km/h", "15 km/h"});
        elegir("Cerrar al pasar de", "En D. También si la abriste tú", "lento_cierra", new int[]{15, 20, 25, 30, 40}, new String[]{"15 km/h", "20 km/h", "25 km/h", "30 km/h", "40 km/h"});
        elegir("Si la quitas, volver a activarla al pasar de", null, "lento_rearma", new int[]{25, 30, 40, 50, 60}, new String[]{"25 km/h", "30 km/h", "40 km/h", "50 km/h", "60 km/h"});
        si("Con las luces de emergencia", "Muestra la cámara de atrás", "abrir_emergencia");
        si("Al abrir una puerta", null, "abrir_puerta");
        elegir("Con los sensores, si hay algo a", null, "abrir_radar", new int[]{0, 30, 60, 90, 120}, new String[]{"Nunca", "30 cm", "60 cm", "90 cm", "1,2 m"});
        titulo("Cerrar la cámara sola");
        elegir("Después de la reversa", "Solo si no hay adaptador OBD2: con él, manda la maniobra", "espera_reversa", new int[]{0, 3, 5, 10, 20}, new String[]{"Al instante", "3 segundos", "5 segundos", "10 segundos", "20 segundos"});
        elegir("Después de la direccional", null, "espera_direccional", new int[]{0, 3, 5, 10}, new String[]{"Al instante", "3 segundos", "5 segundos", "10 segundos"});
        elegir("Si nadie la toca", null, "permanencia", new int[]{0, 1, 5, 10}, new String[]{"Queda abierta", "1 minuto", "5 minutos", "10 minutos"});
        titulo("Grabación");
        si("Grabar siempre", "Un video por cámara, los cuatro a la vez · " + al.espacio(), "grabar");
        elegir("Empezar a grabar", "Después de encender la radio, para que arranque más rápido", "espera_grabar", new int[]{0, 10, 20, 40, 60}, new String[]{"De inmediato", "A los 10 segundos", "A los 20 segundos", "A los 40 segundos", "Al minuto"});
        elegir("Duración de cada video", null, "minutos", new int[]{1, 3, 5, 10}, new String[]{"1 minuto", "3 minutos", "5 minutos", "10 minutos"});
        elegir("Calidad", null, "calidad", new int[]{5, 8, 12}, new String[]{"Normal, 2,2 GB por hora", "Alta, 3,6 GB por hora", "Máxima, 5,4 GB por hora"});
        elegir("Proteger el video si hay un golpe", "Solo si la radio tiene sensor de movimiento", "golpes", new int[]{0, 1, 2, 3}, new String[]{"No", "Golpe fuerte", "Golpe medio", "Golpe suave"});
        titulo("Radio");
        elegir("Esperar al encender el carro", "Tiempo antes de abrir la cámara", "espera_camara", new int[]{0, 3, 6, 10}, new String[]{"Nada", "3 segundos", "6 segundos", "10 segundos"});
        boolean cam = checkSelfPermission("android.permission.CAMERA") == PackageManager.PERMISSION_GRANTED, enc = Settings.canDrawOverlays(this);
        accion("Permiso de cámara", cam ? "Concedido" : "Falta: toca para darlo", () -> { if (!cam) requestPermissions(new String[]{"android.permission.CAMERA"}, 1); });
        accion("Abrirse encima de otras apps", enc ? "Concedido" : "Falta: sin esto no puede abrirse sola al poner reversa", () -> startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + getPackageName()))));
        accion("Volver a los valores de fábrica", "No toca la calibración ni los videos", () -> new Cuadro(this).aviso("¿Volver a los valores de fábrica?", "Se borra todo lo que elegiste en los ajustes de la cámara. La calibración y los videos se quedan.",
                "Volver", () -> { aj.deFabrica(); cambio("grabar"); abrir(pagina); }, "Cancelar"));
    }
    @Override public void onRequestPermissionsResult(int c, String[] p, int[] r) { Servicio s = Servicio.yo; if (s != null) s.abrirCamara(); abrir(pagina); }

    private void calibracion() {
        Calibracion k = al.cargar();
        titulo("En uso");
        if (k == null) fila("Sin calibración", "Las cuatro cámaras se ven por separado, pero no unidas", null);
        else {
            fila(k.origen.isEmpty() ? "Calibración" : k.origen, "Hecha el " + k.fecha, null);
            fila("Lente " + k.lente, String.format(java.util.Locale.US, "Error medio %.1f px · adelante %.1f · atrás %.1f · izquierda %.1f · derecha %.1f", k.error, k.errorCamara[0], k.errorCamara[1], k.errorCamara[2], k.errorCamara[3]), null);
            fila(String.format(java.util.Locale.US, "Carro de %.2f × %.2f m", k.ancho, k.largo), String.format(java.util.Locale.US, "%.2f m entre ejes", k.ejes), null);
        }
        titulo("Cambiar");
        accion("Traer del USB", "Busca calibracion.json en la carpeta Orbita360", () -> {
            File f = al.calibracionNueva();
            if (f == null) { decir("No encontré Orbita360/calibracion.json en el USB ni en la radio"); return; }
            try { usar(al.importar(f)); decir("Calibración puesta"); } catch (Exception e) { decir("No sirve: " + e.getMessage()); }
        });
        if (al.anterior().exists()) accion("Volver a la anterior", null, () -> { try { usar(al.volver()); decir("Volviste a la calibración anterior"); } catch (Exception e) { decir("No se pudo: " + e.getMessage()); } });
        titulo("Fotos para calibrar");
        elegir("Tomar una foto cada", "Con el carro quieto", "cada_foto", new int[]{2, 5, 10, 30}, new String[]{"2 segundos", "5 segundos", "10 segundos", "30 segundos"});
        accion("Empezar a tomar fotos", "Van al USB, en la carpeta " + Sesion.CARPETA + ", hasta que toques Terminar", () -> { Vista360.pedirSesion = true; finish(); });
        accion("Guardar una sola foto", "En el formato que abre el calibrador", () -> { Vista360.pedirCalibrar = true; finish(); });
    }
    private void usar(Calibracion k) { Servicio s = Servicio.yo; if (s != null) s.calibrar(k); abrir(pagina); }

    private void version() {
        titulo("Órbita 360");
        fila("Versión " + Act.currentVersion(this), null, null);
        fila("Almacenamiento", al.espacio(), null);
        Servicio s = Servicio.yo;
        fila("Cámara", s == null ? "Apagada" : s.textoEstado(), null);
        accion("Buscar actualización", null, () -> new Act(this).check());
    }

    /** Iconos de línea del menú. */
    final class Dibujo extends View {
        private final String n;
        private final Paint l = new Paint(Paint.ANTI_ALIAS_FLAG);
        Dibujo(String n) { super(Menu.this); this.n = n; l.setStyle(Paint.Style.STROKE); l.setStrokeCap(Paint.Cap.ROUND); l.setStrokeJoin(Paint.Join.ROUND); l.setColor(TEXTO); }
        @Override protected void onDraw(Canvas c) {
            float k = Math.min(getWidth(), getHeight()) / 64f;
            c.translate(getWidth() / 2f, getHeight() / 2f); c.scale(k, k); l.setStrokeWidth(n.equals("atras") ? 5 : 2.6f);
            Path p = new Path();
            switch (n) {
                case "atras": c.drawLine(-16, 0, 16, 0, l); p.moveTo(-4, -12); p.lineTo(-16, 0); p.lineTo(-4, 12); break;
                case "video": c.drawRoundRect(new RectF(-26, -15, 10, 17), 5, 5, l); p.moveTo(10, -3); p.lineTo(26, -12); p.lineTo(26, 14); p.lineTo(10, 5); c.drawCircle(-8, 1, 7, l); break;
                case "informe": p.moveTo(-17, -25); p.lineTo(7, -25); p.lineTo(18, -14); p.lineTo(18, 25); p.lineTo(-17, 25); p.close(); p.moveTo(7, -25); p.lineTo(7, -14); p.lineTo(18, -14); for (int i = 0; i < 3; i++) { p.moveTo(-9, -3 + i * 9); p.lineTo(10, -3 + i * 9); } break;
                case "chip": c.drawRoundRect(new RectF(-16, -16, 16, 16), 4, 4, l); c.drawRect(-7, -7, 7, 7, l); for (int i = -1; i <= 1; i++) for (int s = -1; s <= 1; s += 2) { c.drawLine(i * 9, s * 16, i * 9, s * 25, l); c.drawLine(s * 16, i * 9, s * 25, i * 9, l); } break;
                case "ojo": p.moveTo(-26, 0); p.quadTo(0, -26, 26, 0); p.quadTo(0, 26, -26, 0); p.close(); c.drawCircle(0, 0, 8, l); break;
                case "capas": for (int i = 2; i >= 0; i--) { float y = -10 + i * 10; p.moveTo(-24, y); p.lineTo(0, y + 12); p.lineTo(24, y); if (i == 0) { p.lineTo(0, y - 12); p.close(); } } break;
                case "bajar": p.moveTo(0, -24); p.lineTo(0, 10); p.moveTo(-12, -1); p.lineTo(0, 11); p.lineTo(12, -1); p.moveTo(-24, 10); p.lineTo(-24, 23); p.lineTo(24, 23); p.lineTo(24, 10); break;
                case "pieza": c.drawRoundRect(new RectF(-24, -24, 24, 24), 5, 5, l); for (int i = -1; i <= 1; i += 2) { c.drawRect(i * 13 - 5, -17, i * 13 + 5, -7, l); c.drawRect(i * 13 - 5, 7, i * 13 + 5, 17, l); } c.drawRoundRect(new RectF(-4, -9, 4, 9), 3, 3, l); break;
                default: c.drawCircle(0, 0, 9, l); c.drawCircle(0, 0, 19, l); for (int i = 0; i < 8; i++) { c.drawLine(0, -19, 0, -25, l); c.rotate(45); }
            }
            c.drawPath(p, l);
        }
    }
}
