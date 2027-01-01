package pe.radio.orbita360;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.view.View;

/** La caja de cambios sobre la imagen: P R N D S, con la marcha puesta resaltada. Si el carro no dice la marcha, no se muestra. */
final class Palanca extends View {
    private static final String[] M = {"P", "R", "N", "D", "S"};
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float u;
    private String marcha = "";

    Palanca(Context c) { super(c); u = c.getResources().getDisplayMetrics().density; p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); p.setTextAlign(Paint.Align.CENTER); setVisibility(GONE); }

    void poner(String m) {
        if (m.equals(marcha)) return;
        marcha = m;
        boolean sabe = false; for (String x : M) sabe |= x.equals(m);
        setVisibility(sabe ? VISIBLE : GONE);
        setContentDescription("Marcha " + m);
        invalidate();
    }

    @Override protected void onDraw(Canvas c) {
        float h = getHeight(), paso = (getWidth() - 12 * u) / M.length;
        p.setColor(0x66101418); c.drawRoundRect(0, 0, getWidth(), h, 16 * u, 16 * u, p);
        for (int i = 0; i < M.length; i++) {
            float x = 6 * u + paso * (i + .5f);
            boolean es = M[i].equals(marcha);
            if (es) { p.setColor(0xFFF2F5F7); c.drawRoundRect(x - paso / 2 + 2 * u, 6 * u, x + paso / 2 - 2 * u, h - 6 * u, 11 * u, 11 * u, p); }
            p.setTextSize((es ? 27 : 22) * u); p.setColor(es ? 0xFF0B1014 : 0xC0F2F5F7);
            c.drawText(M[i], x, h / 2 + (es ? 9.6f : 7.8f) * u, p);
        }
    }
}
