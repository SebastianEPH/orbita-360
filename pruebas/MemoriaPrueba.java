package pe.radio.orbita360;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

public final class MemoriaPrueba {
    static int mal, todas;
    static void es(String que, Object a, Object b) { todas++; boolean ok = a.equals(b); if (!ok) mal++; System.out.println((ok ? "ok  " : "MAL ") + que + (ok ? "" : ": salió " + a + " y debía ser " + b)); }
    public static void main(String[] x) {
        File radio = new File("/radio"), usb = new File("/usb"), otro = new File("/usb2");
        List<File> sin = Arrays.asList(radio), con = Arrays.asList(radio, usb);
        es("enciende con USB: USB", Memoria.elegir(con), usb);
        es("sigue en el USB", Memoria.elegir(con), usb);
        es("se quita el USB: radio al momento", Memoria.elegir(sin), radio);
        es("se vuelve a poner: no se corta, sigue la radio", Memoria.elegir(con), radio);
        Memoria.olvidar();
        es("se reinicia: USB", Memoria.elegir(con), usb);
        Memoria.olvidar();
        es("enciende sin USB: radio", Memoria.elegir(sin), radio);
        es("aparece un USB andando: sigue la radio", Memoria.elegir(con), radio);
        Memoria.olvidar(); Memoria.elegir(con);
        es("cambian el USB por otro: radio", Memoria.elegir(Arrays.asList(radio, otro)), radio);
        Memoria.olvidar(); Memoria.elegir(con);
        es("USB lleno de otras cosas: pasa a la radio", Memoria.pasarARadio(con) && Memoria.elegir(con).equals(radio), true);
        es("la radio también llena: no hay a dónde pasar", Memoria.pasarARadio(con), false);
        File viejo = new File("/v/2027-01-01/10-00-00"), a = new File("/v/2027-01-02/10-00-00_n000009"), b = new File("/v/2026-11-17/06-00-00_n000010_protegido");
        List<File> l = new ArrayList<>(Arrays.asList(viejo, b, a)); l.sort(Memoria.NUEVOS);
        es("con la hora perdida, lo último grabado sigue siendo lo más nuevo", l, Arrays.asList(b, a, viejo));
        System.out.println(todas - mal + " de " + todas + " bien"); if (mal > 0) System.exit(1);
    }
}
