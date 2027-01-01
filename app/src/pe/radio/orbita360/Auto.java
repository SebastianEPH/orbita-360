package pe.radio.orbita360;

import android.os.Bundle;

import org.json.JSONArray;
import org.json.JSONObject;

/** Lo que dice el carro. Llega en los mismos avisos de la radio que escucha la app de cámara original. */
final class Auto {
    static final String ACCION = "com.percherry.roundadas.LOOK_AROUND_360_CAN", ACCION_DATOS = ACCION + "_DataEvent";

    volatile String marcha = "D";
    /** Lo que marca de verdad la palanca (P R N D S), para mostrarlo. Vacío si no se sabe: `marcha` en ese caso trae un valor supuesto. */
    volatile String palanca = "";
    volatile boolean exacta;   // la dice el launcher, leída del carro: los avisos de la radio solo distinguen la reversa
    /** Freno de mano: null si no se sabe. */
    volatile Boolean frenoMano;
    volatile boolean izquierda, derecha, emergencia;
    /** Conductor, copiloto, trasera izquierda, trasera derecha, maletera. */
    final boolean[] puerta = new boolean[5];
    volatile float velocidad, volante;
    /** Ya llegaron la palanca y la velocidad: antes de eso, los valores de arriba no dicen nada. */
    volatile boolean sabeMarcha, sabeVelocidad;
    /** Metros hasta lo más cercano, 6 adelante y 6 atrás, de izquierda a derecha; −1 = nada. */
    final float[] radar = new float[12];

    Auto() { java.util.Arrays.fill(radar, -1); }

    boolean reversa() { return "R".equals(marcha); }
    boolean puertas() { for (boolean p : puerta) if (p) return true; return false; }
    /** Grados que doblan las ruedas (positivo = izquierda), con la relación de dirección del carro. */
    float ruedas() { return Math.max(-34, Math.min(34, -volante / 14.8f)); }
    float radarMinimo() { float m = 99; for (float r : radar) if (r >= 0) m = Math.min(m, r); return m; }

    void leer(Bundle b) {
        for (String k : b.keySet()) try {
            Object v = b.get(k);
            if (v == null || k.equals("power")) continue;
            JSONObject j = new JSONObject(v.toString());
            switch (k.toLowerCase(java.util.Locale.ROOT)) {
                case "gear_box": marcha = j.optString("mode", marcha).toUpperCase(java.util.Locale.ROOT); sabeMarcha = true;
                    if (j.has("palanca")) { exacta = true; palanca = j.optString("palanca"); } else if (!exacta) palanca = marcha;
                    break;
                case "hand_brake": frenoMano = j.optBoolean("on"); break;
                case "light": {
                    boolean i = "on".equalsIgnoreCase(j.optString("turn_left")), d = "on".equalsIgnoreCase(j.optString("turn_right"));
                    if (i && d) break;
                    izquierda = i; derecha = d;
                    if (i || d) emergencia = false;
                    break;
                }
                case "double_flash": emergencia = j.optInt("double_flash") == 1; break;
                case "speed": velocidad = Math.max(0, j.optInt("current_speed")); sabeVelocidad = true; break;
                case "steering_wheel": volante = j.optInt("angle"); break;
                case "door": {
                    String[] n = {"front_left", "front_right", "back_left", "back_right", "luggage"};
                    for (int i = 0; i < 5; i++) puerta[i] = j.optInt(n[i]) == 1;
                    break;
                }
                case "radar": {
                    JSONArray f = j.optJSONArray("front"), a = j.optJSONArray("back");
                    for (int i = 0; i < 6; i++) { radar[i] = f == null ? -1 : (float) f.optDouble(i, -1); radar[6 + i] = a == null ? -1 : (float) a.optDouble(i, -1); }
                    break;
                }
            }
        } catch (Exception e) { android.util.Log.w("Auto", "aviso que no se entiende: " + k, e); }
    }
}
