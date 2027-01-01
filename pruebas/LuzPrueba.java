package pe.radio.orbita360;

/** Comprueba {@link Luz}: cada número es una medida, dos por segundo. */
public class LuzPrueba {
    static int mal, n;
    static void es(String que, int tono, int... medidas) {
        Luz l = new Luz(); for (int m : medidas) l.medir(m);
        n++; boolean ok = l.tono == tono; if (!ok) mal++;
        System.out.printf("%s %-52s %s%n", ok ? "ok " : "MAL", que, Luz.NOMBRE[l.tono]);
    }
    public static void main(String[] a) {
        es("de día", Luz.BLANCO, 130);
        es("sombra o nublado", Luz.CLARO, 108);
        es("al atardecer", Luz.OSCURO, 96);
        es("de noche, patio con foco", Luz.OSCURO, 82);
        es("de noche, calle oscura", Luz.NEGRO, 40);
        es("un puente: medio segundo de sombra no cuenta", Luz.BLANCO, 130, 40, 130, 130);
        es("entra a un túnel", Luz.NEGRO, 130, 40, 40);
        es("sale del túnel", Luz.BLANCO, 40, 140, 140);
        es("avenida de noche, luz y sombra alternadas", Luz.NEGRO, 50, 90, 55, 88, 50, 92);
        es("en el borde no va y viene", Luz.BLANCO, 120, 116, 116, 119, 115, 115);
        es("en el borde, subiendo", Luz.CLARO, 110, 119, 120, 121, 119);
        Luz l = new Luz(); l.medir(130); l.medir(40); l.medir(40);
        float s = 0; while (l.gris > .07f && s < 9) { l.mover(.033f); s += .033f; }
        n++; if (s < 1 || s > 2.5f) mal++; System.out.printf("%s de blanco a negro tarda %.1f s%n", s < 1 || s > 2.5f ? "MAL" : "ok ", s);
        System.out.println((n - mal) + " de " + n + " bien"); if (mal > 0) System.exit(1);
    }
}
