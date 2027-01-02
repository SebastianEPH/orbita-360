package pe.radio.orbita360;

import java.awt.image.BufferedImage;
import java.io.File;
import javax.imageio.ImageIO;

/** Con `-o carpeta foto…` deja además cada foto recortada. */
public final class RecortePrueba {
    static int mal, todas;
    static void es(String que, int[] r, int x, int w) { todas++; boolean ok = r[0] == x && r[1] == w; if (!ok) mal++; System.out.println((ok ? "ok  " : "MAL ") + que + ": desde " + r[0] + ", ancho " + r[1]); }
    public static void main(String[] a) throws Exception {
        es("1080p", Recorte.cuadrado(1920, 1080), 386, 1088);
        es("720p", Recorte.cuadrado(1280, 720), 260, 720);
        es("ya cuadrada", Recorte.cuadrado(720, 720), 0, 720);
        for (int i = 2; i < a.length; i++) {
            BufferedImage m = ImageIO.read(new File(a[i])); int[] r = Recorte.cuadrado(m.getWidth(), m.getHeight());
            BufferedImage o = new BufferedImage(r[1], m.getHeight(), BufferedImage.TYPE_INT_RGB); o.getGraphics().drawImage(m, -r[0], 0, null); ImageIO.write(o, "jpg", new File(a[1], "recorte_" + i + ".jpg"));
        }
        System.out.println(todas - mal + " de " + todas + " bien"); if (mal > 0) System.exit(1);
    }
}
