package pe.radio.orbita360;

import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Con fotos como argumento, dice cómo quedarían y deja la recortada al lado de donde se pida (-o carpeta). */
public final class RecortePrueba {
    static int mal, todas;
    static void es(String que, int[] r, int x, int w) { todas++; boolean ok = r[0] == x && r[1] == w; if (!ok) mal++; System.out.println((ok ? "ok  " : "MAL ") + que + ": desde " + r[0] + ", ancho " + r[1]); }
    static int[] luz(int a, int b) { int[] l = new int[240]; for (int i = a; i < b; i++) l[i] = 50; return l; }
    public static void main(String[] a) throws Exception {
        es("círculo centrado", Recorte.decidir(luz(30, 210), 1920, 1080), 240, 1440);
        es("lado derecho oscuro", Recorte.decidir(luz(30, 130), 1920, 1080), 240, 1440);
        es("imagen entera", Recorte.decidir(luz(0, 240), 1920, 1080), 0, 1920);
        es("solo el centro con luz", Recorte.decidir(luz(100, 140), 1920, 1080), 416, 1088);
        es("todo negro", Recorte.decidir(luz(0, 0), 1920, 1080), 416, 1088);
        todas++; if (Recorte.conLuz(luz(100, 120)) >= 15) { mal++; System.out.println("MAL de noche decide"); } else System.out.println("ok  de noche no decide");
        String sale = null;
        for (int i = 0; i < a.length; i++) {
            if (a[i].equals("-o")) { sale = a[++i]; continue; }
            BufferedImage m = ImageIO.read(new File(a[i])); int w = m.getWidth(), al = m.getHeight(); int[] l = new int[w / 8];
            for (int x = 0; x < l.length; x++) { int c = 0, t = 0; for (int j = al / 10; j < al * 9 / 10; j += 12) { int p = m.getRGB(x * 8 + 4, j); t++; if ((.299 * (p >> 16 & 255) + .587 * (p >> 8 & 255) + .114 * (p & 255)) * .859 + 16 > Recorte.CLARO) c++; } l[x] = c * 100 / t; }
            int[] r = Recorte.decidir(l, w, al);
            System.out.println(new File(a[i]).getName() + ": " + w + "×" + al + " → desde " + r[0] + ", ancho " + r[1] + " · columnas con luz " + Recorte.conLuz(l) + " %");
            if (sale != null) { BufferedImage o = new BufferedImage(r[1], al, BufferedImage.TYPE_INT_RGB); o.getGraphics().drawImage(m, -r[0], 0, null); ImageIO.write(o, "jpg", new File(sale, "recorte_" + i + ".jpg")); }
        }
        System.out.println(todas - mal + " de " + todas + " bien"); if (mal > 0) System.exit(1);
    }
}
