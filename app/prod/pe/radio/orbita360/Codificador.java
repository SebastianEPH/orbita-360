package pe.radio.orbita360;

import android.media.MediaCodec;
import android.media.MediaCodecInfo;
import android.media.MediaFormat;
import android.view.Surface;

/** El codificador de la radio: la cámara escribe directo en él. */
final class Codificador {
    static void formato(MediaFormat f) { f.setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface); }
    static Surface entrada(MediaCodec c) { return c.createInputSurface(); }
    static void pide(MediaCodec c, int i) { }
}
