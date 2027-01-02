package pe.radio.orbita360;

import java.io.File;
import java.util.Comparator;
import java.util.List;

/**
 * Dónde van los videos, los del 360 y los de Cam (pedido del dueño): al encender, el USB si hay uno; si no, la radio. Si se quita el USB mientras se graba, se sigue en la radio al momento.
 * Si se pone un USB cuando ya se graba en la radio, no se corta nada: se usa desde el próximo encendido. Sin nada de Android: se prueba con pruebas/memoria.sh.
 */
final class Memoria {
    private static File puesta;
    private Memoria() { }
    /** La radio se encendió: se vuelve a elegir al empezar a grabar. */
    static synchronized void olvidar() { puesta = null; }
    /** `hay`: las memorias de ahora, la de la radio primero. */
    static synchronized File elegir(List<File> hay) {
        if (hay.isEmpty()) return null;
        if (puesta == null) puesta = hay.get(hay.size() - 1);
        else if (!hay.contains(puesta)) puesta = hay.get(0);
        return puesta;
    }
    /** La que se está usando, sin elegir nada. */
    static synchronized File actual() { return puesta; }
    /** ¿Se graba en la memoria que se está quitando? */
    static synchronized boolean usa(String raiz) { return puesta != null && raiz != null && (puesta.getPath() + "/").startsWith(raiz + "/"); }
    /** El USB está lleno de otras cosas y ya no queda video que borrar: se pasa a la radio. Devuelve si había a dónde pasar. */
    static synchronized boolean pasarARadio(List<File> hay) { if (hay.isEmpty() || hay.get(0).equals(puesta)) return false; puesta = hay.get(0); return true; }

    /** Número de orden que llevan los videos al final del nombre. La radio pierde la hora y vuelve a una fecha vieja: por la fecha, lo recién grabado parecería lo más antiguo. 0 = de antes de numerarlos. */
    static long orden(File f) {
        int i = f.getName().indexOf("_n"); long n = 0;
        if (i >= 0) for (int k = i + 2; k < f.getName().length() && Character.isDigit(f.getName().charAt(k)); k++) n = n * 10 + f.getName().charAt(k) - '0';
        return n;
    }
    static final Comparator<File> NUEVOS = (a, b) -> { int c = Long.compare(orden(b), orden(a)); return c != 0 ? c : (b.getParentFile().getName() + b.getName()).compareTo(a.getParentFile().getName() + a.getName()); };
}
