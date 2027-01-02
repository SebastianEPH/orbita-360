package pe.radio.orbita360;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * Dónde está cada cámara y cómo ve su lente. Sale de la computadora (calibracion.json) y aquí se usa tal cual, sin recalcular:
 * por eso lo que se ve al calibrar es lo que se ve en la radio.
 * Mundo en metros, centro del carro en el piso: x derecha, y adelante, z arriba.
 */
final class Calibracion {
    static final int DEL = 0, TRA = 1, IZQ = 2, DER = 3;
    static final int W = 1280, H = 720;
    /** Lugar de cada cámara en la imagen apilada de la radio: trasera, izquierda, derecha, delantera. */
    static final int[] FRANJA = {3, 0, 1, 2};
    private static final String[] NOMBRE = {"delantera", "trasera", "izquierda", "derecha"};

    final float ancho, largo, alto, ejes, voladizo;
    final double error;
    final String fecha, origen, lente, config;
    final float[][] giro = new float[4][9], pos = new float[4][3], centro = new float[4][2];
    final double[] errorCamara = new double[4];
    /** Por dónde pasa la unión en cada esquina: ángulo (0 = hacia el costado, 90 = hacia adelante o atrás) y ancho de la mezcla. Opcional: así un objeto alto queda entero en una sola cámara. */
    final float[][] costura = {{45, 22}, {45, 22}, {45, 22}, {45, 22}};
    private static final String[] ESQUINA = {"del_izq", "del_der", "tra_izq", "tra_der"};
    /** Deformación suave de cada imagen, en píxeles: corrige lo que no se explica moviendo la cámara, como un piso con desnivel. Opcional. */
    static final int NX = 17, NY = 10;
    private final float[][] deforma = new float[4][];
    /** Qué parte de cada imagen es calle (1) y qué parte es el propio carro o el borde negro del lente (0). Opcional. Sale de los videos: lo que nunca cambia. */
    static final int TX = 65, TY = 37;
    private final float[][] tapado = new float[4][];
    /** A cuántos metros están normalmente las cosas que se ven en cada esquina (vista 3D). null = calibración antigua: todo se dibuja donde está la pared del tazón. */
    final float[] lejania;
    /** Hacia dónde queda cada esquina, en grados: 0 = adelante, positivo = izquierda. */
    static final int[] RUMBO = {32, -34, 145, -145};
    /** Desde qué altura se mira el lugar para saber qué va en cada punto del tazón. */
    static final float OJO = 1;
    private final float[] radios;
    private final float thMax;

    Calibracion(String texto) throws Exception {
        JSONObject j = new JSONObject(texto);
        if (j.getInt("formato") != 1) throw new Exception("Este archivo es de una versión más nueva. Actualiza la app.");
        fecha = j.optString("fecha"); origen = j.optString("origen"); config = j.optString("config"); error = j.optDouble("error", 0);
        JSONObject a = j.getJSONObject("auto");
        ancho = f(a, "ancho"); largo = f(a, "largo"); alto = f(a, "alto"); ejes = f(a, "entre_ejes"); voladizo = f(a, "voladizo_trasero");
        if (!(ancho > 1 && ancho < 3 && largo > 2 && largo < 8 && ejes > 1)) throw new Exception("Las medidas del carro no son válidas");
        JSONObject l = j.getJSONObject("lente");
        lente = l.optString("radio"); thMax = f(l, "theta_max"); radios = lista(l.getJSONArray("radios"), -1);
        for (int c = 0; c < 4; c++) {
            JSONObject k = j.getJSONObject("camaras").getJSONObject(NOMBRE[c]);
            giro[c] = lista(k.getJSONArray("giro"), 9); pos[c] = lista(k.getJSONArray("posicion"), 3); centro[c] = lista(k.getJSONArray("centro"), 2);
            errorCamara[c] = k.optDouble("error", 0);
            if (k.has("deformacion")) deforma[c] = lista(k.getJSONArray("deformacion"), NX * NY * 2);
            if (k.has("tapado")) tapado[c] = lista(k.getJSONArray("tapado"), TX * TY);
        }
        JSONObject d = j.optJSONObject("lejania");
        lejania = d == null ? null : new float[4];
        for (int e = 0; d != null && e < 4; e++) { lejania[e] = f(d, ESQUINA[e]); if (!(lejania[e] >= 3 && lejania[e] <= 200)) throw new Exception("Las distancias de la calibración no son válidas"); }
        JSONObject u = j.optJSONObject("costuras");
        for (int e = 0; u != null && e < 4; e++) if (u.has(ESQUINA[e])) {
            costura[e] = lista(u.getJSONArray(ESQUINA[e]), 2);
            if (!(costura[e][0] >= 0 && costura[e][0] <= 90 && costura[e][1] >= 1 && costura[e][1] <= 90)) throw new Exception("Las uniones de la calibración no son válidas");
        }
    }

    private static float f(JSONObject j, String k) throws Exception { return (float) j.getDouble(k); }

    private static float[] lista(JSONArray a, int n) throws Exception {
        if (n < 0 ? a.length() < 2 : a.length() != n) throw new Exception("El archivo de calibración está incompleto");
        float[] r = new float[a.length()];
        for (int i = 0; i < r.length; i++) r[i] = (float) a.getDouble(i);
        return r;
    }

    /** Una dirección del mundo vista por la cámara `c`. Deja en `o` el píxel (x, y) y cuánto sirve ese borde (0 a 1). */
    boolean direccion(int c, float dx, float dy, float dz, float[] o) {
        float[] g = giro[c];
        float u = g[0] * dx + g[1] * dy + g[2] * dz, v = g[3] * dx + g[4] * dy + g[5] * dz, w = g[6] * dx + g[7] * dy + g[8] * dz;
        double h = Math.hypot(u, v), th = Math.atan2(h, w);
        o[2] = 0;
        if (th >= thMax) { o[0] = centro[c][0]; o[1] = centro[c][1]; return false; }
        double x = th / thMax * (radios.length - 1);
        int i = Math.min(radios.length - 2, (int) x);
        double r = radios[i] + (radios[i + 1] - radios[i]) * (x - i), k = h < 1e-6 ? 0 : r / h;
        o[0] = centro[c][0] + (float) (u * k); o[1] = centro[c][1] + (float) (v * k);
        if (deforma[c] != null) deformar(deforma[c], o);
        float borde = Math.min(Math.min(o[0], W - o[0]), Math.min(o[1], H - o[1]));
        o[2] = Math.max(0, Math.min(1, borde / 40)) * (float) Math.max(0, Math.min(1, (1.62 - th) / 0.12));
        return o[2] > 0;
    }

    /**
     * Qué lugar real se dibuja en un punto levantado del tazón: el que queda en esa misma dirección, sobre piso plano y con una pared a la distancia de esa esquina (`inv` = 1 / metros).
     * Las dos cámaras de una esquina miran así el mismo lugar y la casa sale una sola vez.
     */
    static void llevar(float x, float y, float z, float[] inv, float[] o) {
        double r = Math.toDegrees(Math.atan2(-x, y)); if (r < 0) r += 360;
        // en orden de giro: adelante izquierda 32, atrás izquierda 145, atrás derecha 215, adelante derecha 326
        float v = r < 32 ? entre(inv[1], inv[0], (r + 34) / 66) : r < 145 ? entre(inv[0], inv[2], (r - 32) / 113) : r < 215 ? entre(inv[2], inv[3], (r - 145) / 70) : r < 326 ? entre(inv[3], inv[1], (r - 215) / 111) : entre(inv[1], inv[0], (r - 326) / 66);
        float h = (float) Math.hypot(x, y), b = z - OJO, t = 1 / (v * h);
        if (b < -1e-4f) t = Math.min(t, -OJO / b);
        t = Math.max(1, t);
        o[0] = x * t; o[1] = y * t; o[2] = OJO + b * t;
    }
    private static float entre(float a, float b, double k) { k = k * k * (3 - 2 * k); return (float) (a + (b - a) * k); }

    /** Cuánto sirve ese píxel (0 a 1): casi nada donde la cámara se ve tapada por el propio carro, para que ahí ponga la imagen la cámara vecina. */
    float libre(int c, float px, float py) {
        float[] t = tapado[c];
        if (t == null) return 1;
        float x = Math.max(0, Math.min(TX - 1.001f, px / W * (TX - 1))), y = Math.max(0, Math.min(TY - 1.001f, py / H * (TY - 1)));
        int i = (int) x, j = (int) y, p = j * TX + i; float a = x - i, b = y - j;
        return Math.max(.0005f, (t[p] * (1 - a) + t[p + 1] * a) * (1 - b) + (t[p + TX] * (1 - a) + t[p + TX + 1] * a) * b);
    }

    private static void deformar(float[] d, float[] o) {
        float x = Math.max(0, Math.min(NX - 1.001f, o[0] / W * (NX - 1))), y = Math.max(0, Math.min(NY - 1.001f, o[1] / H * (NY - 1)));
        int i = (int) x, j = (int) y, p = (j * NX + i) * 2, q = p + NX * 2;
        float a = x - i, b = y - j;
        for (int n = 0; n < 2; n++) o[n] += (d[p + n] * (1 - a) + d[p + 2 + n] * a) * (1 - b) + (d[q + n] * (1 - a) + d[q + 2 + n] * a) * b;
    }

    boolean punto(int c, float x, float y, float z, float[] o) { return direccion(c, x - pos[c][0], y - pos[c][1], z - pos[c][2], o); }

    /** Píxel de la cámara → lugar en la imagen apilada (0 a 1, desde arriba). */
    static float t(int c, float y) { return (FRANJA[c] * H + Math.max(1.5f, Math.min(H - 1.5f, y))) / (4f * H); }
    static float s(float x) { return Math.max(1, Math.min(W - 1, x)) / W; }
}
