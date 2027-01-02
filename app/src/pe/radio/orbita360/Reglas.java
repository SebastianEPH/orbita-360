package pe.radio.orbita360;

/**
 * CUÁNDO SE ABRE, QUÉ MUESTRA Y CUÁNDO SE CIERRA LA CÁMARA. Todas las reglas están aquí y en ningún otro lugar.
 * No sabe nada de Android: recibe lo que dice el carro y responde qué hacer. Se prueba en la computadora con `pruebas/reglas.sh`, y en la vista previa del launcher (lite.html) se ve cuál manda.
 *
 * Manda la primera que se cumpla, en este orden:
 *   1. REVERSA      palanca en R                              → mira atrás. Empieza una maniobra
 *   2. DIRECCIONAL  izquierda o derecha, a menos de 15 km/h    → mira a ese lado. Más rápido estorba (pedido del dueño): no se abre, y si estaba abierta se va
 *   3. EMERGENCIA   luces de emergencia                       → mira atrás
 *   4. CERCA        un sensor ve algo muy cerca               → vista 3D
 *   5. PUERTA       se abrió una puerta (apagada de fábrica)  → mira adelante
 *   6. MANIOBRA     después de una reversa, hasta terminarla  → en D mira adelante; en N o P no cambia nada
 *   7. DESPACIO     en D, muy lento (tráfico, sitios angostos)→ mira adelante
 *   8. NADA                                                   → se cierra; se queda el inicio
 * ABIERTA A MANO NO SE QUITA SOLA NUNCA (pedido del dueño, 02-01-2027: se le iba en plena marcha): ni por la velocidad, ni al terminar una maniobra, ni por nada. Solo la quita la persona, o apagar el carro.
 * La reversa, la direccional y las demás siguen cambiando la vista mientras duran, y después vuelve la que la persona había elegido.
 *
 * AL PASAR DE 25 km/h el carro 3D se endereza (se ve de atrás, como avanzando) si estaba mirando a otro lado. Solo se mueve el modelo: no cambia la vista ni el modo. Es la misma regla del inicio (Enfoque, en el launcher).
 *
 * LA MANIOBRA (salir de la cochera, estacionarse): empieza con la primera reversa y aguanta todos los cambios de palanca que hagan falta. Termina cuando:
 *   - la palanca está en P y el freno de mano está puesto, o
 *   - estando ya en N, la persona pone el freno de mano, o
 *   - se llega a `maniobraHasta` km/h (ya salió): la maniobra solo vale por debajo, o
 *   - la persona quita la cámara, o se apaga el carro.
 *
 * NEUTRO NO CAMBIA NADA (pedido del dueño): pasar a N ni abre, ni cierra, ni cambia la vista, aunque el freno de mano ya esté puesto.
 */
final class Reglas {
    enum Regla {
        REVERSA("Palanca en R", "Mira atrás y empieza la maniobra"),
        DIRECCIONAL("Direccional puesta", "Mira a ese lado"),
        EMERGENCIA("Luces de emergencia", "Mira atrás"),
        CERCA("Un sensor ve algo muy cerca", "Vista 3D"),
        PUERTA("Se abrió una puerta", "Mira adelante"),
        MANIOBRA("Maniobra sin terminar", "En D mira adelante; en N o P no cambia nada"),
        DESPACIO("En D, muy despacio", "Mira adelante"),
        NADA("Nada de lo anterior", "Inicio, sin cámara");
        final String cuando, hace;
        Regla(String c, String h) { cuando = c; hace = h; }
    }

    /** Lo que dice el carro en este momento. */
    static final class Carro {
        /** P R N D S; vacío = no se sabe (sin adaptador la radio solo avisa la reversa). */
        String marcha = "";
        /** null = no se sabe. */
        Boolean frenoMano;
        float velocidad; boolean sabeVelocidad;
        boolean izquierda, derecha, emergencia, puerta;
        /** Metros hasta lo más cercano. */
        float cerca = 99;
    }

    /** Lo que se puede cambiar en Ajustes. Los valores de aquí son los de fábrica. */
    static final class Numeros {
        boolean reversa = true, direccional = true, emergencia = true, puerta = false, despacio = true;
        int maniobraHasta = 15;
        int direccionalHasta = 15;                                  // km/h; 0 = a cualquier velocidad
        int cercaCm = 0;                                            // 0 = nunca
        int despacioAbre = 7, despacioCierra = 25, despacioRearma = 30;
        int esperaReversa = 3, esperaDireccional = 0;               // segundos antes de cerrar
    }

    /** Qué hacer. */
    static final class Decision {
        Regla regla = Regla.NADA;
        /** Distinta de la anterior: hay que hacer algo. */
        boolean cambio;
        /** Botón de la vista que toca, o MISMA. */
        int vista = MISMA;
        /** Cerrar dentro de estos milisegundos; −1 = no cerrar. */
        int cerrarEn = -1;
        /** Cerrar aunque la persona haya tocado la pantalla. */
        boolean cerrarSiempre;
        /** En palabras, para el registro y la vista previa. */
        String porque = "";
        /** Acaba de pasar de 25 km/h: enderezar el carro 3D. No abre, no cierra y no cambia la vista. */
        boolean derecho;
    }
    static final int DERECHO_DESDE = 25, DERECHO_HASTA = 20;
    private boolean rapido;
    static final int MISMA = -1;

    Numeros n = new Numeros();
    private boolean maniobra, despacio, quitada;
    /** La abrió la persona: solo ella la quita. */
    private boolean mano;
    /** Con la direccional puesta: va lo bastante lento. Si se pasó, vuelve recién 5 km/h más abajo, para que no aparezca y desaparezca en el borde. */
    private boolean lento, doblando;
    /** En la mirada anterior estaba en N con el freno de mano suelto. */
    private boolean neutroSuelto;
    private Regla callada;
    /** La velocidad más alta de la maniobra, sin contar la que la terminó: sirve para elegir `maniobraHasta`. */
    float maxima;
    private Decision ultima = new Decision();

    Regla actual() { return ultima.regla; }
    boolean enManiobra() { return maniobra; }
    String porque() { return ultima.porque; }

    Decision mirar(Carro c) {
        boolean sabe = !c.marcha.isEmpty(), r = "R".equals(c.marcha), freno = Boolean.TRUE.equals(c.frenoMano), quieto = freno && ("P".equals(c.marcha) || "N".equals(c.marcha) && neutroSuelto), avanza = "D".equals(c.marcha) || "S".equals(c.marcha);
        neutroSuelto = "N".equals(c.marcha) && Boolean.FALSE.equals(c.frenoMano);
        String fin = null;

        // ---- la maniobra ----
        if (!maniobra) maxima = 0;
        if (r && n.reversa && callada != Regla.REVERSA) { maniobra = true; despacio = false; maxima = Math.max(maxima, c.velocidad); }
        else if (maniobra && !r) {
            if (!sabe) fin = "Terminó la reversa";
            else if (quieto) fin = "Terminó la maniobra: palanca en " + c.marcha + " y freno de mano puesto";
            else if ("P".equals(c.marcha) && c.frenoMano == null) fin = "Terminó la maniobra: palanca en P";
            else if (c.sabeVelocidad && c.velocidad >= n.maniobraHasta) fin = "Terminó la maniobra: llegó a " + n.maniobraHasta + " km/h";
            if (fin != null) maniobra = false; else maxima = Math.max(maxima, c.velocidad);
        }

        // ---- ir despacio: abre por debajo de una velocidad y se va recién al pasar otra más alta, para que no aparezca y desaparezca en el tráfico ----
        if (!n.despacio || c.velocidad > n.despacioRearma) quitada = false;
        if (!n.despacio || maniobra || "P".equals(c.marcha) || r || c.velocidad > n.despacioCierra) despacio = false;
        else if (avanza && c.sabeVelocidad && c.velocidad < n.despacioAbre) despacio = true;

        // ---- direccional: solo despacio ----
        boolean dobla = c.izquierda || c.derecha;
        if (n.direccionalHasta == 0 || !c.sabeVelocidad) lento = true;
        else if (!dobla || !doblando) lento = c.velocidad < n.direccionalHasta;
        else if (c.velocidad >= n.direccionalHasta) lento = false;
        else if (c.velocidad <= n.direccionalHasta - 5) lento = true;
        doblando = dobla;

        // ---- cuál manda ----
        Decision d = new Decision();
        if (r) poner(d, n.reversa ? Regla.REVERSA : Regla.NADA, Vistas.ATRAS, "Palanca en R");
        else if (dobla && n.direccional && lento) poner(d, Regla.DIRECCIONAL, c.izquierda ? Vistas.IZQUIERDA : Vistas.DERECHA, "Direccional " + (c.izquierda ? "izquierda" : "derecha"));
        else if (c.emergencia && n.emergencia) poner(d, Regla.EMERGENCIA, Vistas.ATRAS, "Luces de emergencia");   // importa quién viene atrás
        else if (n.cercaCm > 0 && c.velocidad <= 20 && c.cerca * 100 <= n.cercaCm) poner(d, Regla.CERCA, Vistas.LIBRE, "Hay algo a " + Math.round(c.cerca * 100) + " cm");
        else if (n.puerta && c.puerta) poner(d, Regla.PUERTA, Vistas.ADELANTE, "Puerta abierta");
        else if (maniobra) poner(d, Regla.MANIOBRA, avanza ? Vistas.ADELANTE : MISMA, avanza ? "En maniobra, avanzando a menos de " + n.maniobraHasta + " km/h" : "En maniobra: palanca en " + c.marcha + (Boolean.FALSE.equals(c.frenoMano) ? ", falta el freno de mano para terminar" : ", sigue igual"));
        else if (despacio && !quitada) poner(d, Regla.DESPACIO, Vistas.ADELANTE, "Va despacio: se queda hasta pasar de " + n.despacioCierra + " km/h");
        else poner(d, Regla.NADA, MISMA, fin != null ? fin : ultima.regla == Regla.NADA ? ultima.porque : quitada && avanza ? "La quitaste: no vuelve sola hasta pasar de " + n.despacioRearma + " km/h" : "Nada pide la cámara");

        if (d.regla != callada) callada = null;
        d.cambio = d.regla != ultima.regla || d.vista != ultima.vista && d.vista != MISMA;
        if (d.regla == Regla.NADA && d.cambio && !mano) {
            d.cerrarSiempre = fin != null && sabe || ultima.regla == Regla.DESPACIO;
            d.cerrarEn = fin != null && sabe ? 600 : fin != null || ultima.regla == Regla.REVERSA ? n.esperaReversa * 1000 + 300 : ultima.regla == Regla.DIRECCIONAL ? n.esperaDireccional * 1000 + 300 : 300;
        }
        boolean antes = rapido;
        if (c.sabeVelocidad) rapido = c.velocidad >= DERECHO_DESDE || rapido && c.velocidad >= DERECHO_HASTA;
        d.derecho = rapido && !antes;
        ultima = d;
        return d;
    }
    private static void poner(Decision d, Regla r, int vista, String porque) { d.regla = r; d.vista = r == Regla.NADA ? MISMA : vista; d.porque = porque; }

    /** La persona la abrió con el dedo. */
    void aMano() { mano = true; }
    boolean abiertaAMano() { return mano; }
    /** ¿Lo que manda ahora puede abrir la cámara? No, si la persona acaba de quitarla por eso mismo. */
    boolean puedeAbrir() { return ultima.regla != Regla.NADA && ultima.regla != callada; }

    /** La persona quitó la cámara. Regla estricta del dueño: yendo despacio no vuelve hasta pasar de `despacioRearma`, aunque suba y baje. La reversa siempre la vuelve a abrir. */
    void quitar() {
        boolean era = mano; mano = false;
        if (ultima.regla == Regla.NADA) { if (era) quitada = true; return; }
        callada = ultima.regla; maniobra = false; quitada = true;
        ultima.porque = "La quitaste";
    }
    /** La tapó otra app, no la persona: todo sigue como estaba. */
    void retomar() { callada = null; maniobra = true; quitada = false; }

    /** Se apagó el carro: se empieza de cero. */
    void apagado() { maniobra = despacio = quitada = mano = false; callada = null; ultima = new Decision(); }
}
