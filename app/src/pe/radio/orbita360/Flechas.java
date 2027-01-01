package pe.radio.orbita360;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.os.SystemClock;
import android.view.View;

/** Las direccionales, arriba al centro, titilando igual que las del carro 3D. Las intermitentes encienden las dos. También se ven con la cámara abierta (pedido del dueño). */
public final class Flechas extends View {
    private static final int VERDE = 0xFF2FD15A, BORDE = 0xB3000000;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path f = new Path();
    private boolean izquierda, derecha;

    public Flechas(Context c) { super(c); setContentDescription("Direccionales"); setVisibility(INVISIBLE); }

    public void poner(boolean izquierda, boolean derecha) {
        if (izquierda == this.izquierda && derecha == this.derecha) return;
        this.izquierda = izquierda; this.derecha = derecha;
        setVisibility(izquierda || derecha ? VISIBLE : INVISIBLE);
        invalidate();
    }

    /** Encendidas en este instante. El mismo compás que las luces del carro 3D. */
    public static boolean prenden() { return SystemClock.uptimeMillis() % 720 < 380; }

    @Override protected void onDraw(Canvas c) {
        if (!izquierda && !derecha) return;
        long t = SystemClock.uptimeMillis() % 720;
        postInvalidateDelayed(t < 380 ? 380 - t : 720 - t);
        if (t >= 380) return;
        float h = getHeight(), e = h / 64f;
        for (int s = -1; s <= 1; s += 2) {
            if (s < 0 ? !izquierda : !derecha) continue;
            c.save(); c.translate(getWidth() / 2f + s * (getWidth() / 2f - 46 * e), h / 2); c.scale(s * e, e);
            f.reset(); f.moveTo(38, 0); f.lineTo(4, -27); f.lineTo(4, -12); f.lineTo(-34, -12); f.lineTo(-34, 12); f.lineTo(4, 12); f.lineTo(4, 27); f.close();
            p.setStrokeJoin(Paint.Join.ROUND); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(4); p.setColor(BORDE); c.drawPath(f, p);   // el borde oscuro hace que se vea sobre blanco y sobre la imagen
            p.setStyle(Paint.Style.FILL); p.setColor(VERDE); c.drawPath(f, p);
            c.restore();
        }
    }
}
