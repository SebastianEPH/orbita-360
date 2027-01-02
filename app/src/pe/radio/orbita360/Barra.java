package pe.radio.orbita360;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/** La barra de abajo: un botón por vista, con su nombre, y a la derecha la foto y los ajustes. Un toque, una vista: nada cambia al repetir. Se esconde sola; el botón redondo que la abre sale al tocar la pantalla y se va a los 3 segundos. */
final class Barra extends View {
    interface Aviso { void boton(int b); void foto(); void menu(); void escondida(boolean si); }

    private static final String[] NOMBRE = {"Adelante", "Atrás", "Izquierda", "Derecha", "Llantas", "3D", "Foto", "Ajustes"};
    private static final int N = NOMBRE.length, FOTO = 6, CLARO = 0xFFF2F5F7, PUESTO = 0xF2F2F5F7, TINTA = 0xFF14181C, FONDO = 0x33DFE3E7, HALO = 0xE6F2F5F7, SOMBRA = 0xE6000000;   // casi sin fondo, para no tapar la imagen: el carro se distingue por su halo claro y las letras por su sombra
    private static final int[] FOTOS = {R.drawable.vista_adelante, R.drawable.vista_atras, R.drawable.vista_izquierda, R.drawable.vista_derecha, R.drawable.vista_llantas, R.drawable.vista_libre};
    private final Bitmap[] foto = new Bitmap[FOTOS.length];
    private final Bitmap[] halo = new Bitmap[FOTOS.length];
    private final int[][] corre = new int[FOTOS.length][2];
    private final RectF donde = new RectF(), aura = new RectF();
    private final Aviso aviso;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final float d;
    private int puesto, apretado = -1;
    private boolean abierta;
    private final Runnable esconder = () -> abrir(false), irse = () -> animate().alpha(0).setDuration(300).withEndAction(() -> { if (!abierta) asomado = false; }).start();
    private boolean asomado;
    /** El launcher pone su propio ícono para abrirla: el botón redondo no sale. */
    boolean sinCirculo;
    boolean abierta() { return abierta; }
    /** Cámaras de 1080p, de a una: sin Llantas ni 3D, que necesitan las cuatro. */
    boolean unas;
    private boolean falta(int i) { return unas && (i == Vistas.ANCHO_B || i == Vistas.LIBRE); }
    /** Muestra el botón redondo 3 segundos. Con la barra abierta no hace nada. */
    void asomar() {
        if (abierta || sinCirculo) return;
        removeCallbacks(irse); animate().cancel(); setAlpha(1);
        asomado = true; invalidate(); postDelayed(irse, 3000);
    }

    Barra(Context c, Aviso a) { super(c); aviso = a; d = getResources().getDisplayMetrics().density; setContentDescription("Barra de vistas"); p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL)); p.setFilterBitmap(true); 
        Paint b = new Paint(); b.setMaskFilter(new BlurMaskFilter(5, BlurMaskFilter.Blur.OUTER));
        for (int i = 0; i < FOTOS.length; i++) { foto[i] = BitmapFactory.decodeResource(getResources(), FOTOS[i]); halo[i] = foto[i].extractAlpha(b, corre[i]); }
    }

    void estado(int puesto) { this.puesto = puesto; invalidate(); }

    void abrir(boolean si) {
        removeCallbacks(esconder);
        if (si) { removeCallbacks(irse); animate().cancel(); setAlpha(1); asomado = false; postDelayed(esconder, 6000); }
        if (abierta != si) { abierta = si; aviso.escondida(!si); invalidate(); }
    }

    private float ancho() { return Math.min(146 * d, (getWidth() - 40 * d) / N); }
    /** Dónde empieza el botón `i`: las vistas a la izquierda, foto y ajustes pegados a la derecha. */
    private float x(int i) { return i < FOTO ? 8 * d + i * ancho() : getWidth() - 8 * d - (N - i) * ancho(); }

    @Override protected void onDraw(Canvas c) {
        float h = getHeight(), a = ancho();
        p.setStyle(Paint.Style.FILL);
        if (!abierta) {
            if (!asomado) return;
            float t = h / 2;
            p.setColor(0x80101418); c.drawCircle(t, t, 27 * d, p);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(4 * d); p.setColor(CLARO); c.drawCircle(t, t, 14 * d, p);
            return;
        }
        p.setColor(FONDO); c.drawRect(0, 0, getWidth(), h, p);
        for (int i = 0; i < N; i++) {
            if (falta(i)) continue;
            float x = x(i);
            boolean es = i == puesto;
            if (es || i == apretado) { p.setStyle(Paint.Style.FILL); p.setColor(es ? PUESTO : 0x40FFFFFF); c.drawRoundRect(x + 4 * d, 8 * d, x + a - 4 * d, h - 8 * d, 18 * d, 18 * d, p); }
            if (i < FOTOS.length) {   // el carro del dueño visto desde ese lado
                Bitmap b = foto[i];
                float k = Math.min((a - 22 * d) / b.getWidth(), (h - 50 * d) / b.getHeight()), w = b.getWidth() * k / 2, y = b.getHeight() * k / 2, m = 11 * d + (h - 50 * d) / 2;
                donde.set(x + a / 2 - w, m - y, x + a / 2 + w, m + y);
                float hx = donde.left + corre[i][0] * k, hy = donde.top + corre[i][1] * k;
                aura.set(hx, hy, hx + halo[i].getWidth() * k, hy + halo[i].getHeight() * k);
                if (!es) { p.setColor(HALO); c.drawBitmap(halo[i], null, aura, p); }
                p.setColor(0xFFFFFFFF); c.drawBitmap(b, null, donde, p);
            } else { c.save(); c.translate(x + a / 2, h / 2 - 12 * d); c.scale(1.35f * d, 1.35f * d); icono(c, i); c.restore(); }
            p.setStyle(Paint.Style.FILL); p.setColor(es ? TINTA : CLARO); if (!es) p.setShadowLayer(4 * d, 0, d, SOMBRA); p.setTextAlign(Paint.Align.CENTER); p.setTextSize(17 * d);
            c.drawText(NOMBRE[i], x + a / 2, h - 19 * d, p); p.clearShadowLayer();
        }
    }

    /** Foto y ajustes: trazos propios, en una cuadrícula de 40 centrada en 0. */
    private void icono(Canvas c, int i) {
        p.setShadowLayer(3, 0, 1, SOMBRA);
        p.setColor(CLARO); p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(2); p.setStrokeCap(Paint.Cap.ROUND); p.setStrokeJoin(Paint.Join.ROUND);
        if (i == FOTO) {
            path.reset();
            path.moveTo(-15, -7); path.lineTo(-7, -7); path.lineTo(-4, -12); path.lineTo(4, -12); path.lineTo(7, -7); path.lineTo(15, -7); path.lineTo(15, 12); path.lineTo(-15, 12); path.close();
            c.drawPath(path, p); c.drawCircle(0, 2, 5.5f, p);
        } else for (int k = 0; k < 3; k++) { float y = -9 + k * 9, x = k == 1 ? 5 : -5; c.drawLine(-14, y, x - 3.5f, y, p); c.drawLine(x + 3.5f, y, 14, y, p); c.drawCircle(x, y, 3.5f, p); }
        p.clearShadowLayer();
    }

    private int en(float x) {
        if (!abierta) return asomado && x < getHeight() ? 0 : -1;
        for (int i = 0; i < N; i++) if (!falta(i) && x >= x(i) && x < x(i) + ancho()) return i;
        return -1;
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        int i = en(e.getX());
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
                if (i < FOTO) aviso.boton(i); else if (i == FOTO) aviso.foto(); else aviso.menu();
                return true;
        }
        return true;
    }
    @Override public boolean performClick() { super.performClick(); return true; }
}
