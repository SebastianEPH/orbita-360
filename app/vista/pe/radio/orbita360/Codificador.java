package pe.radio.orbita360;

import android.graphics.Bitmap;
import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.os.Handler;
import android.view.Surface;

import java.nio.ByteBuffer;

/** Solo para la vista previa: el codificador del emulador no acepta imágenes directas, así que se le pasan por memoria. */
final class Codificador {
    private static int ancho, alto;
    private static volatile byte[] i420;
    private static long turno;

    static void formato(MediaFormat f) {
        ancho = f.getInteger(MediaFormat.KEY_WIDTH); alto = f.getInteger(MediaFormat.KEY_HEIGHT);
        f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatYUV420Planar);
        f.setInteger(MediaFormat.KEY_INTRA_REFRESH_PERIOD, 25);
        f.setInteger(MediaFormat.KEY_FRAME_RATE, 10);
    }
    static Surface entrada(MediaCodec c) { return null; }
    static void foto(Bitmap b) { Bitmap m = Bitmap.createScaledBitmap(b, ancho, alto, true); 
        byte[] d = Principal.nv21(m), r = d.clone();
        int y = ancho * alto, c = y / 4;
        for (int k = 0; k < c; k++) { r[y + k] = d[y + 2 * k + 1]; r[y + c + k] = d[y + 2 * k]; }
        i420 = r;
    }

    static void pide(MediaCodec c, int i) {
        long ahora = android.os.SystemClock.uptimeMillis();
        turno = Math.max(ahora, turno + 100);   // diez cuadros por segundo
        new Handler().postDelayed(() -> {
            try {
                byte[] d = i420;
                if (d != null) { ByteBuffer b = c.getInputBuffer(i); b.clear(); b.put(d); }
                c.queueInputBuffer(i, 0, d == null ? 0 : ancho * alto * 3 / 2, System.nanoTime() / 1000, 0);
            } catch (IllegalStateException e) { }   // se cerró mientras esperaba
        }, turno - ahora);
    }
}
