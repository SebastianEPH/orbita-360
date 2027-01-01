package pe.radio.orbita360;

import android.app.Activity;
import android.app.Dialog;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.function.IntConsumer;
import java.util.function.IntUnaryOperator;

/**
 * Los cuadros que salen encima de la pantalla: avisos, preguntas, opciones y el menú del launcher. Los de fábrica de Android (AlertDialog) no se usan: al dueño le parecieron feos.
 * Lo usan la cámara y el launcher; `color` traduce cada color (el launcher tiene estilos claros y oscuros; la cámara siempre es oscura).
 */
public final class Cuadro {
    private static final int TXT = 0xFFF2F5F7, DIM = 0xB3F2F5F7, CAJA = 0xFF1A2026, LINEA = 0x24FFFFFF, AZUL = 0xFF1E8CFF, BLANCO = 0xFFFFFFFE;
    public static final int COLORES = 0, CAMARA = 1, OBD = 2, INFORME = 3, BAJAR = 4, FLECHA = 5, CERRAR = 6, PUESTO = 7, LIBRE = 8, LUZ = 9;

    /** Un renglón del menú. */
    public static final class Fila { final int icono; final String titulo, detalle; final Runnable toca; public Fila(int icono, String titulo, String detalle, Runnable toca) { this.icono = icono; this.titulo = titulo; this.detalle = detalle; this.toca = toca; } }

    private final Activity act;
    private final IntUnaryOperator color;
    private Dialog panel;

    public Cuadro(Activity a) { this(a, x -> x); }
    public Cuadro(Activity a, IntUnaryOperator color) { act = a; this.color = color; }

    // ======================= los tres tipos =======================
    /** Un aviso o una pregunta. `si`: el botón azul; `no`: el otro, o null si no hace falta. */
    public void aviso(String titulo, String mensaje, String si, Runnable alSi, String no) { aviso(titulo, mensaje, si, alSi, no, null); }
    public void aviso(String titulo, String mensaje, String si, Runnable alSi, String no, Runnable alNo) {
        if (!sePuede()) return;
        LinearLayout v = caja();
        v.setPadding(px(32), px(28), px(32), px(26));
        v.addView(texto(titulo, 24, TXT, true));
        if (mensaje != null) { TextView m = texto(mensaje, 18, DIM, false); m.setLineSpacing(px(4), 1); m.setPadding(0, px(12), 0, 0); v.addView(m); }
        LinearLayout b = new LinearLayout(act); b.setGravity(Gravity.END); b.setPadding(0, px(26), 0, 0);
        if (no != null) b.addView(boton(no, false, alNo));
        b.addView(boton(si, true, alSi));
        v.addView(b, new LinearLayout.LayoutParams(-1, -2));
        mostrar(v, 600);
    }

    /** Una sola opción entre varias; al tocarla queda puesta. */
    public void elegir(String titulo, String[] opciones, int puesta, IntConsumer alElegir) {
        if (!sePuede()) return;
        LinearLayout v = caja();
        v.addView(cabecera(titulo, null));
        LinearLayout l = lista(v);
        for (int i = 0; i < opciones.length; i++) {
            final int k = i;
            LinearLayout f = renglon(66, () -> alElegir.accept(k));
            f.addView(new Icono(i == puesta ? PUESTO : LIBRE, i == puesta ? AZUL : DIM), px(30), px(30));
            TextView t = texto(opciones[i], 20, TXT, i == puesta); t.setPadding(px(18), 0, 0, 0);
            f.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            l.addView(f);
        }
        mostrar(v, 600);
    }

    /** Un menú con ícono, nombre y una línea que explica cada cosa. */
    public void menu(String titulo, String detalle, Fila... filas) {
        if (!sePuede()) return;
        LinearLayout v = caja();
        v.addView(cabecera(titulo, detalle));
        LinearLayout l = lista(v);
        for (int i = 0; i < filas.length; i++) {
            Fila q = filas[i];
            if (i > 0) { View r = new View(act); r.setBackgroundColor(c(LINEA)); LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, Math.max(1, px(1))); p.setMargins(px(76), 0, px(20), 0); l.addView(r, p); }
            LinearLayout f = renglon(84, q.toca);
            f.addView(new Icono(q.icono, TXT), px(36), px(36));
            LinearLayout t = new LinearLayout(act); t.setOrientation(LinearLayout.VERTICAL); t.setPadding(px(20), 0, px(12), 0);
            t.addView(texto(q.titulo, 20, TXT, true));
            TextView d = texto(q.detalle, 15, DIM, false); d.setPadding(0, px(3), 0, 0); d.setMaxLines(2); t.addView(d);
            f.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
            f.addView(new Icono(FLECHA, DIM), px(24), px(24));
            l.addView(f);
        }
        mostrar(v, 680);
    }

    public void cerrar() { if (panel != null) { Dialog p = panel; panel = null; try { p.dismiss(); } catch (IllegalArgumentException e) { /* la pantalla ya se cerró */ } } }

    // ======================= piezas =======================
    private boolean sePuede() { return panel == null && !act.isFinishing() && !act.isDestroyed(); }
    private int c(int x) { return color.applyAsInt(x); }
    private int px(float v) { return Math.round(v * act.getResources().getDisplayMetrics().density); }
    private GradientDrawable forma(int x, float radio) { GradientDrawable g = new GradientDrawable(); g.setColor(c(x)); g.setCornerRadius(px(radio)); return g; }
    private ColorStateList toque() { return ColorStateList.valueOf(c(0x33FFFFFF)); }
    private TextView texto(String s, int sp, int x, boolean fuerte) { TextView t = new TextView(act); t.setText(s); t.setTextSize(sp); t.setTextColor(c(x)); t.setTypeface(fuerte ? Typeface.create("sans-serif-medium", Typeface.NORMAL) : Typeface.DEFAULT); return t; }

    private LinearLayout caja() {
        LinearLayout v = new LinearLayout(act);
        v.setOrientation(LinearLayout.VERTICAL); v.setClickable(true);
        GradientDrawable g = forma(CAJA, 28); g.setStroke(px(1), c(LINEA)); v.setBackground(g); v.setClipToOutline(true); v.setElevation(px(12));
        return v;
    }

    private View cabecera(String titulo, String detalle) {
        LinearLayout f = new LinearLayout(act); f.setGravity(Gravity.CENTER_VERTICAL); f.setPadding(px(28), px(18), px(16), px(8));
        LinearLayout t = new LinearLayout(act); t.setOrientation(LinearLayout.VERTICAL);
        t.addView(texto(titulo, 24, TXT, true));
        if (detalle != null) t.addView(texto(detalle, 15, DIM, false));
        f.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        Icono x = new Icono(CERRAR, DIM); x.setPadding(px(14), px(14), px(14), px(14)); x.setContentDescription("Cerrar");
        x.setBackground(new RippleDrawable(toque(), forma(0x14FFFFFF, 28), null)); x.setOnClickListener(q -> cerrar());
        f.addView(x, px(56), px(56));
        return f;
    }

    private LinearLayout lista(LinearLayout v) {
        ScrollView s = new ScrollView(act); s.setVerticalScrollBarEnabled(false);
        LinearLayout l = new LinearLayout(act); l.setOrientation(LinearLayout.VERTICAL); l.setPadding(px(8), 0, px(8), px(14));
        s.addView(l); v.addView(s, new LinearLayout.LayoutParams(-1, -2, 1));
        return l;
    }

    private LinearLayout renglon(int alto, Runnable r) {
        LinearLayout f = new LinearLayout(act); f.setGravity(Gravity.CENTER_VERTICAL); f.setPadding(px(20), px(8), px(16), px(8)); f.setMinimumHeight(px(alto));
        f.setBackground(new RippleDrawable(toque(), null, forma(0xFFFFFFFF, 18)));
        f.setOnClickListener(q -> { cerrar(); r.run(); });
        return f;
    }

    private View boton(String s, boolean azul, Runnable r) {
        TextView t = texto(s, 19, azul ? BLANCO : TXT, true); t.setGravity(Gravity.CENTER); t.setPadding(px(28), 0, px(28), 0); t.setMinWidth(px(130));
        t.setBackground(new RippleDrawable(toque(), forma(azul ? AZUL : 0x1FFFFFFF, 16), null));
        t.setOnClickListener(q -> { cerrar(); if (r != null) r.run(); });
        LinearLayout.LayoutParams l = new LinearLayout.LayoutParams(-2, px(58)); l.leftMargin = px(14); t.setLayoutParams(l);
        return t;
    }

    private void mostrar(View v, int ancho) {
        FrameLayout fondo = new FrameLayout(act);
        fondo.setPadding(px(24), px(24), px(24), px(24));
        fondo.setOnClickListener(q -> cerrar());
        fondo.addView(v, new FrameLayout.LayoutParams(px(ancho), -2, Gravity.CENTER));
        Dialog d = panel = new Dialog(act, android.R.style.Theme_Translucent_NoTitleBar_Fullscreen);
        d.setContentView(fondo);
        Window w = d.getWindow();
        w.setBackgroundDrawable(new ColorDrawable(0x99000000)); w.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        fondo.setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION);
        d.setOnDismissListener(q -> { if (panel == d) panel = null; });
        d.show();
        v.setAlpha(0); v.setTranslationY(px(18));
        v.animate().alpha(1).translationY(0).setDuration(180).setInterpolator(new DecelerateInterpolator()).start();
    }

    /** Íconos propios de trazo, en una cuadrícula de 24. */
    private final class Icono extends View {
        private final int n, tinta;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path t = new Path();
        Icono(int n, int x) { super(act); this.n = n; tinta = c(x); }
        @Override protected void onDraw(Canvas c) {
            float k = (getWidth() - getPaddingLeft() - getPaddingRight()) / 24f;
            c.translate(getWidth() / 2f, getHeight() / 2f); c.scale(k, k);
            p.setColor(tinta); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(1.7f); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
            t.reset();
            switch (n) {
                case COLORES:   // paleta
                    t.moveTo(0, -10); t.cubicTo(-13.3f, -10, -13.3f, 10, 0, 10); t.cubicTo(4, 10, 1, 5.5f, 3, 4); t.cubicTo(5, 2.5f, 10, 5, 10, -0.5f); t.cubicTo(10, -6, 5.5f, -10, 0, -10);
                    p.setStyle(Paint.Style.FILL); c.drawCircle(-5.2f, -0.5f, 1.4f, p); c.drawCircle(-2.3f, -5, 1.4f, p); c.drawCircle(3.2f, -5, 1.4f, p); p.setStyle(Paint.Style.STROKE); break;
                case CAMARA:   // el carro desde arriba, con una vuelta alrededor: el mismo de la columna del launcher
                    c.drawRoundRect(-3.6f, -6.5f, 3.6f, 6.5f, 2.4f, 2.4f, p); c.drawLine(-2, -2.2f, 2, -2.2f, p); t.addArc(-10, -10, 10, 10, -50, 100); t.addArc(-10, -10, 10, 10, 130, 100); break;
                case OBD:
                    t.moveTo(-10, -5.5f); t.lineTo(10, -5.5f); t.lineTo(7.5f, 5.5f); t.lineTo(-7.5f, 5.5f); t.close();
                    for (int i = 0; i < 4; i++) { c.drawPoint(-5.4f + i * 3.6f, -2, p); c.drawPoint(-4.5f + i * 3, 2, p); } break;
                case INFORME:
                    t.moveTo(-7, -10); t.lineTo(2, -10); t.lineTo(7, -5); t.lineTo(7, 10); t.lineTo(-7, 10); t.close(); t.moveTo(2, -10); t.lineTo(2, -5); t.lineTo(7, -5); t.moveTo(-3.5f, 1); t.lineTo(3.5f, 1); t.moveTo(-3.5f, 5); t.lineTo(3.5f, 5); break;
                case BAJAR: t.moveTo(0, -9.5f); t.lineTo(0, 4); t.moveTo(-5, -1); t.lineTo(0, 4); t.lineTo(5, -1); t.moveTo(-9, 4.5f); t.lineTo(-9, 9.5f); t.lineTo(9, 9.5f); t.lineTo(9, 4.5f); break;
                case LUZ:   // faro con sus rayos
                    t.moveTo(1, -7); t.cubicTo(-12, -8, -12, 8, 1, 7); t.close(); for (int i = -1; i <= 1; i++) { t.moveTo(4.5f, i * 5); t.lineTo(10, i * 5 + 1.5f); } break;
                case FLECHA: t.moveTo(-3, -6.5f); t.lineTo(3.5f, 0); t.lineTo(-3, 6.5f); break;
                case CERRAR: t.moveTo(-8, -8); t.lineTo(8, 8); t.moveTo(8, -8); t.lineTo(-8, 8); break;
                case PUESTO: c.drawCircle(0, 0, 9, p); p.setStyle(Paint.Style.FILL); c.drawCircle(0, 0, 4.8f, p); return;
                case LIBRE: c.drawCircle(0, 0, 9, p); return;
            }
            c.drawPath(t, p);
        }
    }
}
