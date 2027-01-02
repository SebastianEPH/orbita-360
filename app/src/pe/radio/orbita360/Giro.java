package pe.radio.orbita360;

import android.graphics.Matrix;
import android.graphics.SurfaceTexture;
import android.view.TextureView;

/** Android gira la imagen según lo que declara la cámara, y en esta radio eso la deja de lado: se deshace, para verla tal como llega. */
final class Giro {
    private final float[] nuevo = new float[16], puesto = new float[16];
    void olvidar() { java.util.Arrays.fill(puesto, 0); }
    void enderezar(TextureView v, SurfaceTexture s) {
        s.getTransformMatrix(nuevo);
        if (java.util.Arrays.equals(nuevo, puesto)) return;
        System.arraycopy(nuevo, 0, puesto, 0, 16);
        v.setTransform(matriz(v.getWidth(), v.getHeight())); v.invalidate();
    }
    Matrix matriz(float w, float a) {
        float[] g = puesto; Matrix m = new Matrix();
        m.setValues(new float[]{g[0], -g[4] * w / a, w * (g[4] + g[12]), g[1] * a / w, -g[5], a * (g[5] + g[13]), 0, 0, 1});
        return m;
    }
}
