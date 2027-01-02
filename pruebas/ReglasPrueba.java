package pe.radio.orbita360;

/** Las reglas de la cámara, paso a paso, como en el carro. Correr con pruebas/reglas.sh */
public final class ReglasPrueba {
    private static Reglas r; private static Reglas.Carro c; private static boolean abierta; private static int vista, mal, total;

    private static void nuevo(String t) { System.out.println("\n" + t); r = new Reglas(); c = new Reglas.Carro(); c.marcha = "P"; c.frenoMano = true; c.sabeVelocidad = true; abierta = false; vista = -1; ve(); }
    private static void ve() {
        Reglas.Decision d = r.mirar(c);
        if (!d.cambio) return;
        if (d.regla != Reglas.Regla.NADA) { if (r.puedeAbrir()) { if (!abierta && d.vista == Reglas.MISMA) return; abierta = true; } if (abierta && d.vista != Reglas.MISMA) vista = d.vista; }
        else if (d.cerrarEn >= 0) abierta = false;
    }
    private static void carro(String m, Boolean fm, float v) { c.marcha = m; c.frenoMano = fm; c.velocidad = v; ve(); }
    private static void es(String paso, boolean ab, int v) {
        total++; boolean ok = abierta == ab && (!ab || vista == v); if (!ok) mal++;
        System.out.printf("  %s %-52s %-9s %s%n", ok ? "ok  " : "MAL ", paso, abierta ? new String[]{"adelante", "atrás", "izquierda", "derecha", "llantas", "3D"}[vista] : "cerrada", r.porque());
    }
    private static void quita() { abierta = false; r.quitar(); ve(); }

    public static void main(String[] a) {
        int AD = Vistas.ADELANTE, AT = Vistas.ATRAS;
        nuevo("Salir de la cochera");
        es("enciende, en P con freno de mano", false, 0);
        carro("P", false, 0); es("suelta el freno de mano", false, 0);
        carro("R", false, 0); es("reversa", true, AT);
        carro("R", false, 6); es("retrocede", true, AT);
        carro("N", false, 0); es("neutro sin freno de mano: no cambia nada", true, AT);
        carro("D", false, 0); es("drive", true, AD);
        carro("D", false, 12); es("avanza a 12", true, AD);
        carro("N", false, 3); es("neutro otra vez", true, AD);
        carro("R", false, 4); es("otra reversa", true, AT);
        carro("P", false, 0); es("P sin freno de mano", true, AT);
        carro("N", false, 0); es("N sin freno de mano", true, AT);
        carro("N", true, 0); es("N con freno de mano: terminó", false, 0);
        carro("N", false, 0); es("suelta el freno de mano: sigue el inicio", false, 0);

        nuevo("En neutro no cambia nada");
        carro("N", false, 0); es("de P a N", false, 0);
        carro("N", false, 4); es("rueda despacio en N: no se abre", false, 0);
        carro("D", false, 4); es("D a 4: se abre por despacio", true, AD);
        carro("N", false, 0); es("de D a N: sigue igual", true, AD);
        carro("N", true, 0); es("freno de mano en N, sin maniobra: sigue igual", true, AD);
        carro("D", false, 26); es("D a 26: se va", false, 0);
        carro("N", false, 10); es("de D a N, cerrada: sigue cerrada", false, 0);
        carro("R", false, 0); es("de N a R", true, AT);
        carro("N", false, 0); es("de R a N: sigue atrás", true, AT);
        carro("D", false, 3); es("de N a D", true, AD);
        carro("R", true, 0); es("R con el freno de mano puesto", true, AT);
        carro("N", true, 0); es("a N con el freno ya puesto: sigue atrás", true, AT);
        carro("D", true, 0); es("a D", true, AD);
        carro("N", true, 0); es("a N con el freno ya puesto: sigue adelante", true, AD);
        carro("P", true, 0); es("a P: terminó", false, 0);

        nuevo("Termina en P, o poniendo primero el freno");
        carro("R", false, 3); carro("R", true, 0); es("freno de mano todavía en R", true, AT);
        carro("P", true, 0); es("pasa a P: terminó", false, 0);

        nuevo("Sale a la calle sin parar");
        carro("R", false, 3); carro("D", false, 14); es("a 14", true, AD);
        carro("D", false, 15); es("a 15: ya salió", false, 0);
        total++; if (r.maxima != 14) { mal++; System.out.println("  MAL  velocidad máxima " + r.maxima); }
        carro("D", false, 12); es("baja a 12: no vuelve", false, 0);
        carro("D", false, 5); es("tráfico a 5: abre por despacio", true, AD);
        carro("D", false, 20); es("a 20 sigue", true, AD);
        carro("D", false, 26); es("a 26 se va", false, 0);

        nuevo("Direccional en plena maniobra");
        carro("R", false, 2); carro("D", false, 5); c.derecha = true; ve(); es("direccional derecha", true, Vistas.DERECHA);
        c.derecha = false; ve(); es("la apaga: vuelve adelante", true, AD);
        c.izquierda = true; ve(); carro("R", false, 2); es("reversa manda sobre la direccional", true, AT);
        c.izquierda = false; ve(); carro("N", false, 0); es("N", true, AT);
        c.derecha = true; ve(); es("direccional en N", true, Vistas.DERECHA);
        c.derecha = false; ve(); es("la apaga en N: se queda donde estaba", true, Vistas.DERECHA);

        nuevo("Direccional: solo por debajo de 15 km/h");
        carro("D", false, 40); c.derecha = true; ve(); es("a 40, cambiando de carril: no se abre", false, 0);
        carro("D", false, 14); es("frena a 14: todavía no", false, 0);
        carro("D", false, 10); es("a 10, ya doblando: se abre a ese lado", true, Vistas.DERECHA);
        carro("D", false, 14); es("a 14 sigue", true, Vistas.DERECHA);
        carro("D", false, 15); es("a 15 se va", false, 0);
        carro("D", false, 13); es("baja a 13: no vuelve", false, 0);
        c.derecha = false; ve(); carro("D", false, 14); c.izquierda = true; ve(); es("la pone de nuevo a 14: se abre", true, Vistas.IZQUIERDA);
        c.izquierda = false; ve(); es("la apaga", false, 0);

        nuevo("La persona la quita");
        carro("R", false, 0); quita(); es("la quita en reversa", false, 0);
        carro("R", false, 3); es("sigue en R: no insiste", false, 0);
        carro("D", false, 4); es("en D a 4: tampoco", false, 0);
        carro("D", false, 29); carro("D", false, 4); es("subió a 29 y bajó: tampoco", false, 0);
        carro("R", false, 0); es("nueva reversa: vuelve", true, AT);
        carro("P", true, 0); es("termina", false, 0);
        carro("D", false, 31); carro("D", false, 4); es("pasó de 30 y bajó: vuelve por despacio", true, AD);

        nuevo("Abierta a mano");
        abierta = true; vista = Vistas.LIBRE; r.aMano(); es("la abre en P", true, Vistas.LIBRE);
        c.puerta = true; carro("P", false, 0); c.puerta = false; es("abre una puerta: sigue", true, Vistas.LIBRE);
        r.n.despacio = false; carro("D", false, 20); es("sale a 20", true, Vistas.LIBRE);
        carro("D", false, 26); es("pasa de 25: se queda", true, Vistas.LIBRE);
        carro("D", false, 60); es("a 60: se queda", true, Vistas.LIBRE);
        carro("D", false, 24); es("baja a 24", true, Vistas.LIBRE);
        carro("D", false, 27); es("vuelve a pasar de 25: se queda", true, Vistas.LIBRE);
        c.izquierda = true; carro("D", false, 8); es("direccional: mira a ese lado", true, Vistas.IZQUIERDA); c.izquierda = false; ve(); es("la apaga: sigue abierta", true, Vistas.IZQUIERDA);
        carro("R", false, 0); es("reversa: mira atrás", true, AT); carro("D", false, 18); es("sale a 18: terminó la maniobra y sigue abierta", true, AT);
        carro("R", false, 0); carro("P", true, 0); es("se estaciona: sigue abierta", true, AT);
        r.n.despacio = true; carro("D", false, 5); carro("D", false, 30); es("tráfico y luego 30: sigue abierta", true, AD);
        quita(); es("la quita la persona", false, 0);
        carro("D", false, 5); es("a 5: no vuelve", false, 0); carro("D", false, 35); carro("D", false, 5); es("pasó de 30 y bajó: vuelve sola", true, AD);
        carro("D", false, 26); es("esa la abrió el carro: a 26 se va", false, 0);

        nuevo("Pasar de 25 endereza el carro 3D, sin abrir ni cerrar nada");
        int[] v = {10, 24, 25, 40, 22, 30, 19, 26}; boolean[] q = {false, false, true, false, false, false, false, true};
        r.n.despacio = false; c.marcha = "D";
        for (boolean ab : new boolean[]{false, true}) { abierta = ab; vista = Vistas.LIBRE; if (ab) { r = new Reglas(); r.n.despacio = false; r.aMano(); } else r = new Reglas(); r.n.despacio = false;
            for (int i = 0; i < v.length; i++) { c.velocidad = v[i]; Reglas.Decision d = r.mirar(c); total++; boolean ok = d.derecho == q[i] && d.cerrarEn < 0 && d.regla == Reglas.Regla.NADA; if (!ok) mal++; System.out.println((ok ? "  ok   " : "  MAL  ") + (ab ? "en la cámara" : "en el inicio") + ", a " + v[i] + (d.derecho ? ": se endereza" : ": igual")); } }

        nuevo("Sin adaptador OBD2: la radio solo avisa la reversa");
        c.frenoMano = null; c.sabeVelocidad = false;
        c.marcha = ""; ve(); es("sin datos", false, 0);
        c.marcha = "R"; ve(); es("reversa", true, AT);
        c.marcha = ""; ve(); es("saca la reversa", false, 0);

        nuevo("Otra app la tapa en reversa");
        carro("R", false, 0); abierta = false; r.quitar(); r.retomar(); ve(); carro("N", false, 0); total++; if (!r.enManiobra()) { mal++; System.out.println("  MAL  perdió la maniobra"); } else System.out.println("  ok   la maniobra sigue");

        nuevo("Estacionado con luces de emergencia"); c.emergencia = true; ve(); es("emergencia", true, AT); c.emergencia = false; ve(); es("las apaga", false, 0);
        System.out.println("\n" + (total - mal) + " de " + total + " bien"); if (mal > 0) System.exit(1);
    }
}
