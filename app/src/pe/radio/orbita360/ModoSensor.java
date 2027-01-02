package pe.radio.orbita360;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.SystemClock;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * Qué le pide la radio al chip del puerto de las cuatro cámaras (TP2815): canal 4 = las cuatro juntas; 0 a 3 = una sola. El controlador lo lee cada vez que se abre la cámara, así que basta con cerrarla y abrirla.
 * Se cambia con el mismo aviso que usan las apps de fábrica (lo atiende el sistema de la radio). Son ajustes que sobreviven a un reinicio: antes de tocarlos se anota lo que había y, si la prueba se corta
 * (se apaga el carro, se cierra la app), {@link #restaurar} lo repone al arrancar. Sin eso la cámara 360 se quedaría sin imagen.
 */
final class ModoSensor {
    private static final String CANAL = "persist.vendor.sensor.front.channel", MODO = "persist.vendor.sensor.front.mode", TAM = "persist.vendor.orbita.tam", REG = "persist.vendor.orbita.reg";
    private ModoSensor() { }

    private static SharedPreferences p(Context c) { return c.getSharedPreferences("modo_sensor", Context.MODE_PRIVATE); }

    static String leer(String n) {
        try {
            Process x = new ProcessBuilder("getprop", n).redirectErrorStream(true).start();
            try (BufferedReader r = new BufferedReader(new InputStreamReader(x.getInputStream()))) { String l = r.readLine(); return l == null ? "" : l.trim(); } finally { x.destroy(); }
        } catch (Exception e) { return ""; }
    }
    static String actual() { return leer(CANAL) + " · " + leer(MODO); }
    /** Lo que dice el controlador: "true" si reconoce una señal de video. */
    static String senal() { return leer("sys.front.signal"); }

    /** Anota lo que hay puesto, para reponerlo pase lo que pase. */
    static void guardar(Context c) {
        if (pendiente(c)) return;
        String a = leer(CANAL), m = leer(MODO);
        p(c).edit().putString("canal", a.isEmpty() ? "4" : a).putString("modo", m.isEmpty() ? "720p_25fps" : m).putBoolean("pendiente", true).commit();
    }
    /** Un aviso para el guion del USB (o para la radio). Se borra al reiniciar. */
    static void avisar(Context c, String nombre, String valor) { c.sendBroadcast(new Intent("com.nwd.action.ACTION_SET_SYSTEM_PROP").addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra("extra_prop_name", nombre).putExtra("extra_prop_value", valor)); }
    static boolean pendiente(Context c) { return p(c).getBoolean("pendiente", false); }

    /** Tarda hasta 2 segundos. Devuelve si de verdad quedó puesto. */
    static boolean poner(Context c, String canal, String modo) { return poner(c, canal, modo, "", ""); }
    /** `tam` y `reg`: solo los entiende el driver de prueba (config-360-rav4/driver1080). Vacío = no se tocan. */
    static boolean poner(Context c, String canal, String modo, String tam, String reg) {
        String n = CANAL + ";" + MODO, v = canal + ";" + modo;
        if (!tam.isEmpty()) { n += ";" + TAM + ";" + REG; v += ";" + tam + ";" + (reg.isEmpty() ? "-" : reg); }
        final String nombres = n, valores = v, r = reg.isEmpty() ? "-" : reg;
        android.util.Log.i("ModoSensor", "pide " + canal + " " + modo);
        for (int i = 0; i < 2; i++) {
            c.sendBroadcast(new Intent("com.nwd.action.ACTION_SET_SYSTEM_PROP").addFlags(Intent.FLAG_RECEIVER_FOREGROUND).putExtra("extra_prop_name", nombres).putExtra("extra_prop_value", valores));
            for (long t = SystemClock.elapsedRealtime(); SystemClock.elapsedRealtime() - t < 1000; SystemClock.sleep(40)) if (leer(CANAL).equals(canal) && leer(MODO).equals(modo) && (tam.isEmpty() || leer(TAM).equals(tam) && leer(REG).equals(r))) return true;
        }
        return false;
    }

    /** Antes de abrir la cámara: si ya está puesto no hace nada. La app de fábrica puede haberlo cambiado al arrancar. */
    static void asegurar(Context c, String canal, String modo, String tam, String reg) {
        String antes = actual();
        if (antes.equals(canal + " · " + modo) && (tam.isEmpty() || leer(TAM).equals(tam) && leer(REG).equals(reg))) return;
        boolean ok = poner(c, canal, modo, tam, reg);
        Registro.anotar("modo de las cámaras: " + antes + " → " + canal + " · " + modo + (ok ? "" : " (la radio NO lo cambió)"));
    }

    /** Vuelve a dejarlo como estaba. Si no se pudo, queda pendiente para el próximo arranque. */
    static boolean restaurar(Context c) {
        if (!pendiente(c)) return true;
        String a = p(c).getString("canal", "4"), m = p(c).getString("modo", "720p_25fps");
        boolean ok = poner(c, a, m);
        if (ok) p(c).edit().clear().commit();
        Registro.anotar("modo de las cámaras " + (ok ? "repuesto: " : "SIN reponer, está en " + actual() + " y debía quedar en ") + a + " · " + m);
        return ok;
    }
}
