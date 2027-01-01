package pe.radio.orbita360;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

/** La barra de abajo: 2D/3D, las vistas, la foto y el engranaje. Se esconde sola y queda el botón redondo. */
final class Barra extends View {
    interface Aviso { void boton(int b); void modo(); void foto(); void menu(); void escondida(boolean si); }

    private final Iconos ic;
    private final Aviso aviso;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float d;
    private int modo, puesto, apretado = -1;
    private final int[] cual = new int[8];
    private boolean abierta;
    private final Runnable esconder = () -> abrir(false);

    Barra(Context c, Aviso a) { super(c); ic = new Iconos(c); aviso = a; d = getResources().getDisplayMetrics().density; setContentDescription("Barra de vistas"); }

    void estado(int modo, int puesto, int[] cual) { this.modo = modo; this.puesto = puesto; System.arraycopy(cual, 0, this.cual, 0, 8); invalidate(); }

    void abrir(boolean si) {
        removeCallbacks(esconder);
        if (si) postDelayed(esconder, 6000);
        if (abierta != si) { abierta = si; aviso.escondida(!si); invalidate(); }
    }

    private float lado() { return Math.min(getHeight(), getWidth() / 12.2f); }

    @Override protected void onDraw(Canvas c) {
        float h = getHeight(), t = lado();
        if (!abierta) {
            p.setStyle(Paint.Style.FILL); p.setColor(0x66101418); c.drawCircle(t / 2, h / 2, 25 * d, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(4 * d); p.setColor(0xFFEDF1F4); c.drawCircle(t / 2, h / 2, 14 * d, p);
            return;
        }
        p.setStyle(Paint.Style.FILL); p.setColor(0xB014181C); c.drawRect(0, 0, getWidth(), h, p);
        p.setColor(0x33FFFFFF); c.drawRect(0, 0, getWidth(), d, p);
        int n = Vistas.DE[modo].length;
        for (int i = 0; i <= n + 2; i++) {
            float x = i <= n ? t * (i + .5f) : getWidth() - t * (n + 2 - i + .5f);
            if (i == apretado) { p.setColor(0x28FFFFFF); c.drawRoundRect(new RectF(x - t / 2 + 4 * d, 6 * d, x + t / 2 - 4 * d, h - 5 * d), 12 * d, 12 * d, p); }
            String s = i == 0 ? modo == 1 ? "3d" : "2d" : i <= n ? Vistas.ICONO[modo][i - 1][Math.min(cual[i - 1], Vistas.ICONO[modo][i - 1].length - 1)] : i == n + 1 ? "foto" : "shezhi";
            ic.dibujar(c, s, i > 0 && i <= n && i - 1 == puesto, x, h / 2, t * .98f);
        }
    }

    private int en(float x) {
        float t = lado(); int n = Vistas.DE[modo].length;
        if (!abierta) return x < t ? 0 : -1;
        if (x < t * (n + 1)) return (int) (x / t);
        return x > getWidth() - t ? n + 2 : x > getWidth() - 2 * t ? n + 1 : -1;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int i = en(e.getX()), n = Vistas.DE[modo].length;
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: if (i < 0 && !abierta) return false; apretado = i; invalidate(); return true;
            case MotionEvent.ACTION_CANCEL: apretado = -1; invalidate(); return true;
            case MotionEvent.ACTION_UP:
                boolean vale = i == apretado && i >= 0;
                apretado = -1; invalidate();
                if (!vale) return true;
                performClick();
                if (!abierta) { abrir(true); return true; }
                abrir(true);
                if (i == 0) aviso.modo(); else if (i <= n) aviso.boton(i - 1); else if (i == n + 1) aviso.foto(); else aviso.menu();
                return true;
        }
        return true;
    }
    @Override public boolean performClick() { super.performClick(); return true; }
}
