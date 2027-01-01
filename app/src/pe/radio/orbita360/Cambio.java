package pe.radio.orbita360;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/** El botón grande de arriba a la derecha (pedido del dueño): de un toque pasa del 3D a la cámara de adelante y al revés, sin abrir la barra. Dice a dónde lleva. */
final class Cambio extends View {
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path flecha = new Path();
    private final RectF r = new RectF();
    private final float u;
    private String va = "";

    Cambio(Context c) { super(c); u = c.getResources().getDisplayMetrics().density; p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); p.setTextAlign(Paint.Align.CENTER); }

    void lleva(String a) { if (a.equals(va)) return; va = a; setContentDescription("Cambiar a " + a); invalidate(); }

    @Override protected void drawableStateChanged() { super.drawableStateChanged(); invalidate(); }

    @Override protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        p.setStyle(Paint.Style.FILL); p.setColor(isPressed() ? 0xA6101418 : 0x66101418); c.drawRoundRect(0, 0, w, h, 22 * u, 22 * u, p);
        p.setColor(0xFFF2F5F7); p.setTextSize(18 * u); c.drawText(va, w / 2, h - 15 * u, p);
        // dos flechas que se persiguen
        c.save(); c.translate(w / 2, 41 * u);
        p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(4 * u); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
        float q = 19 * u, a = 7.5f * u;
        r.set(-q, -q, q, q);
        for (int i = 0; i < 2; i++) {
            c.drawArc(r, 200, 125, false, p);
            c.save(); c.rotate(325 - 360); c.translate(q, 0);   // la punta, al final del arco y siguiendo la vuelta
            flecha.reset(); flecha.moveTo(-a, -a * .55f); flecha.lineTo(0, a * .45f); flecha.lineTo(a * .8f, -a * .75f); c.drawPath(flecha, p);
            c.restore();
            c.rotate(180);
        }
        c.restore();
    }
}
