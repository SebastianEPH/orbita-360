package pe.radio.orbita360;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Canvas;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

import java.util.HashMap;
import java.util.Map;

/**
 * Los iconos de la barra. Si la app de cámara original está instalada en la radio se usan los suyos, leídos de ella;
 * si no, se dibujan aquí.
 */
final class Iconos {
    private static final String ORIGINAL = "com.ivicar.avm";
    private static final int AZUL = 0xFF1E8CFF;
    private final Map<String, Drawable> hechos = new HashMap<>();
    private Resources de;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG), l = new Paint(Paint.ANTI_ALIAS_FLAG);

    Iconos(Context c) {
        try { de = c.getPackageManager().getResourcesForApplication(ORIGINAL); } catch (Exception e) { de = null; }
        l.setStyle(Paint.Style.STROKE); l.setStrokeCap(Paint.Cap.ROUND); l.setStrokeJoin(Paint.Join.ROUND);
    }

    private Drawable original(String n) {
        if (de == null) return null;
        if (hechos.containsKey(n)) return hechos.get(n);
        Drawable d = null;
        int id = de.getIdentifier(n, "drawable", ORIGINAL);
        if (id != 0) try { d = de.getDrawable(id, null); } catch (Resources.NotFoundException e) { d = null; }
        hechos.put(n, d);
        return d;
    }

    /** Centrado en (cx, cy) dentro de un cuadro de lado `t`. */
    void dibujar(Canvas c, String n, boolean puesto, float cx, float cy, float t) {
        Drawable d = original(n.equals("foto") ? puesto ? "icon_take_photo" : "icon_take_photo_normal" : "zjm_" + n + (puesto ? "_d" : "_n"));
        if (d != null) {
            float w = d.getIntrinsicWidth(), h = d.getIntrinsicHeight(), k = t / Math.max(w, h) * (n.equals("foto") ? .62f : 1);
            d.setBounds(Math.round(cx - w * k / 2), Math.round(cy - h * k / 2), Math.round(cx + w * k / 2), Math.round(cy + h * k / 2));
            d.draw(c);
            return;
        }
        propio(c, n, puesto ? AZUL : 0xFFF2F5F7, cx, cy, t * .5f);
    }

    private void propio(Canvas c, String n, int color, float cx, float cy, float t) {
        p.setColor(color); l.setColor(color);
        c.save(); c.translate(cx, cy); c.scale(t / 48, t / 48);   // se dibuja en 48 × 48 con el centro en 0,0
        l.setStrokeWidth(3);
        switch (n) {
            case "2d": case "3d":
                l.setStrokeWidth(2.5f); c.drawRoundRect(new RectF(-24, -13, 12, 13), 5, 5, l);
                Path v = new Path(); v.moveTo(16, -3); v.lineTo(24, -10); v.lineTo(24, 10); v.lineTo(16, 3); v.close(); c.drawPath(v, p);
                p.setTextSize(19); p.setFakeBoldText(true); p.setTextAlign(Paint.Align.CENTER); c.drawText(n.toUpperCase(java.util.Locale.ROOT), -6, 7, p); break;
            case "foto": l.setStrokeWidth(3); c.drawRoundRect(new RectF(-22, -13, 22, 17), 5, 5, l); c.drawCircle(0, 2, 8, l); c.drawLine(-8, -18, 8, -18, l); break;
            case "shezhi": c.drawCircle(0, 0, 8, l); c.drawCircle(0, 0, 16, l); l.setStrokeWidth(5); for (int i = 0; i < 8; i++) { c.drawLine(0, -18, 0, -22, l); c.rotate(45); } break;
            case "huanshi": lado(c); l.setStrokeWidth(2.5f); c.drawArc(new RectF(-24, -2, 24, 20), 20, 300, false, l); break;
            default:
                if (n.startsWith("3d")) {   // carro de costado con una flecha hacia donde mira
                    boolean adelante = n.contains("hou"), izq = n.endsWith("zuo") == n.contains("hou");
                    lado(c); if (n.endsWith("shi")) c.drawLine(0, adelante ? 20 : -22, 0, adelante ? 14 : -16, l); else c.drawLine(izq ? -24 : 24, 16, izq ? -14 : 14, 20, l);
                    break;
                }
                boolean abajo = n.startsWith("hou") || n.equals("leidahou") || n.equals("liumeitihou");
                boolean arriba = n.startsWith("qian") || n.equals("leidaqian") || n.equals("liumeitiqian");
                float y = arriba ? 7 : abajo ? -7 : 0;
                techo(c, 0, y, .82f);
                if (n.startsWith("leida")) { l.setStrokeWidth(3); for (int i = 0; i < 2; i++) { float r = 17 + i * 6; if (!abajo) c.drawArc(new RectF(-r, y - r - 2, r, y + r - 2), -140, 100, false, l); if (!arriba) c.drawArc(new RectF(-r, y - r + 2, r, y + r + 2), 40, 100, false, l); } }
                else if (n.startsWith("liumeiti")) { float s = abajo ? 1 : -1; for (int i = -1; i <= 1; i++) c.drawLine(i * 9 - 3.5f, s * 20 + y * .2f, i * 9 + 3.5f, s * 20 + y * .2f, l); }
                else if (n.startsWith("xiankuan")) { c.drawLine(20, -17, 20, 17, l); c.drawLine(n.endsWith("zuo") ? 26 : -20, -17, n.endsWith("zuo") ? 26 : -20, 17, l); }
                else {
                    boolean curva = n.endsWith("yuantu");
                    if (arriba || abajo) { float s = abajo ? 1 : -1; if (curva) c.drawArc(new RectF(-16, s * 20 - 6, 16, s * 20 + 6), s > 0 ? 20 : 200, 140, false, l); else c.drawLine(-13, s * 21, 13, s * 21, l); }
                    else { float s = n.startsWith("zuo") ? -1 : 1; if (curva) c.drawArc(new RectF(s * 19 - 6, -16, s * 19 + 6, 16), s > 0 ? -70 : 110, 140, false, l); else c.drawLine(s * 20, -15, s * 20, 15, l); }
                }
        }
        c.restore();
    }

    private void techo(Canvas c, float x, float y, float k) {
        c.save(); c.translate(x, y); c.scale(k, k);
        l.setStrokeWidth(2.5f);
        c.drawRoundRect(new RectF(-11, -20, 11, 20), 7, 8, l);
        c.drawRoundRect(new RectF(-7, -9, 7, -4), 2, 2, p); c.drawRoundRect(new RectF(-7, 10, 7, 14), 2, 2, p);
        c.drawLine(-15, -6, -12, -7, l); c.drawLine(15, -6, 12, -7, l);
        c.restore(); l.setStrokeWidth(3.5f);
    }

    private void lado(Canvas c) {
        Path q = new Path(); q.moveTo(-22, 8); q.lineTo(-21, 0); q.lineTo(-13, -3); q.lineTo(-6, -11); q.lineTo(9, -11); q.lineTo(16, -3); q.lineTo(22, 0); q.lineTo(22, 8); q.close();
        c.drawPath(q, p); c.drawCircle(-12, 9, 4.5f, p); c.drawCircle(13, 9, 4.5f, p);
    }
}
