package pe.radio.orbita360;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.HashMap;
import java.util.Map;

/** Los ajustes y sus valores de fábrica, en un solo lugar. */
final class Ajuste {
    private static final Map<String, Object> DE_FABRICA = new HashMap<>();
    static {
        Object[] d = {"ave_derecha", false, "espejo", true, "forma_camara", 0, "guias_del", true, "guias_tra", true, "guias_invertir", false, "regla", true, "carro", true, "vuelta_inicio", true, "al_tocar", 1,
                "abrir_reversa", true, "abrir_direccional", true, "abrir_puerta", false, "abrir_emergencia", true, "abrir_radar", 0, "abrir_lento", true, "lento_abre", 7, "lento_cierra", 25, "lento_rearma", 30, "maniobra_hasta", 15, "abrir_hasta", 15,
                "espera_reversa", 3, "espera_direccional", 0, "permanencia", 0, "espera_camara", 3,
                "grabar", true, "espera_grabar", 20, "espera_estacionado", 120, "minutos", 3, "calidad", 8, "golpes", 2, "cada_foto", 5, "modo_test", false, "tipo_camara", 0, "cam_activa", false, "cam_grabar", true, "cam_choca", false};
        for (int i = 0; i < d.length; i += 2) DE_FABRICA.put((String) d[i], d[i + 1]);
    }

    final SharedPreferences p;
    Ajuste(Context c) { p = c.getSharedPreferences("ajustes", Context.MODE_PRIVATE); }

    boolean si(String k) { return p.getBoolean(k, (Boolean) DE_FABRICA.get(k)); }
    int num(String k) { return p.getInt(k, (Integer) DE_FABRICA.get(k)); }
    void poner(String k, Object v) { SharedPreferences.Editor e = p.edit(); if (v instanceof Boolean) e.putBoolean(k, (Boolean) v); else e.putInt(k, (Integer) v); e.apply(); }
    /** Menos qué cámaras hay conectadas: eso no es un gusto, y con otro tipo no habría imagen. */
    void deFabrica() { int t = num("tipo_camara"); p.edit().clear().putInt("tipo_camara", t).apply(); }
}
