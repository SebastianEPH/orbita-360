package pe.radio.orbita360;

import android.opengl.GLES30;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.HashMap;
import java.util.Map;

/** Lo básico de OpenGL que comparten la escena, el carro y el reproductor. */
final class Gl {
    /** Cada pantalla 3D dibuja en su propio hilo y tiene sus propios programas: las direcciones no se pueden mezclar. */
    private static final ThreadLocal<Map<String, Integer>> UNI = new ThreadLocal<Map<String, Integer>>() { @Override protected Map<String, Integer> initialValue() { return new HashMap<>(); } };

    static void nuevoContexto() { UNI.get().clear(); }

    static int programa(String v, String f) {
        int p = GLES30.glCreateProgram();
        String[] s = {v, f};
        int[] ok = new int[1];
        for (int i = 0; i < 2; i++) {
            int o = GLES30.glCreateShader(i == 0 ? GLES30.GL_VERTEX_SHADER : GLES30.GL_FRAGMENT_SHADER);
            GLES30.glShaderSource(o, s[i]);
            GLES30.glCompileShader(o);
            GLES30.glGetShaderiv(o, GLES30.GL_COMPILE_STATUS, ok, 0);
            if (ok[0] == 0) throw new IllegalStateException("sombreado: " + GLES30.glGetShaderInfoLog(o));
            GLES30.glAttachShader(p, o);
        }
        GLES30.glBindAttribLocation(p, 0, "p");
        GLES30.glBindAttribLocation(p, 1, "q");
        GLES30.glBindAttribLocation(p, 2, "r");
        GLES30.glLinkProgram(p);
        GLES30.glGetProgramiv(p, GLES30.GL_LINK_STATUS, ok, 0);
        if (ok[0] == 0) throw new IllegalStateException("programa: " + GLES30.glGetProgramInfoLog(p));
        return p;
    }

    static int u(int p, String n) {
        Map<String, Integer> uni = UNI.get();
        String k = p + n;
        Integer i = uni.get(k);
        if (i == null) { i = GLES30.glGetUniformLocation(p, n); uni.put(k, i); }
        return i;
    }

    static FloatBuffer floats(float[] a, int n) {
        FloatBuffer b = ByteBuffer.allocateDirect(n * 4).order(ByteOrder.nativeOrder()).asFloatBuffer();
        b.put(a, 0, n).flip();
        return b;
    }

    /** Una malla ya calculada, todavía sin subir a la tarjeta gráfica. */
    static final class Hecha { final float[] v; final int nv, ni; final int[] i; Hecha(float[] v, int nv, int[] i, int ni) { this.v = v; this.nv = nv; this.i = i; this.ni = ni; } }

    /** Malla de 6 números por punto: posición (x, y, z), lugar en la foto (s, t) y cuánto se ve (0 a 1). */
    static final class Malla {
        private final int[] id = new int[3];
        private int n;

        void subir(float[] v, int nv, int[] ix, int ni) { subir(v, nv, ix, ni, false); }
        /** `doble`: 9 números por punto; los tres últimos son el lugar en la foto hacia el que se está pasando. */
        void subir(float[] v, int nv, int[] ix, int ni, boolean doble) {
            int paso = doble ? 36 : 24;
            if (id[0] == 0) { GLES30.glGenVertexArrays(1, id, 0); GLES30.glGenBuffers(2, id, 1); }
            GLES30.glBindVertexArray(id[0]);
            GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, id[1]);
            GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, nv * 4, floats(v, nv), GLES30.GL_STATIC_DRAW);
            IntBuffer b = ByteBuffer.allocateDirect(ni * 4).order(ByteOrder.nativeOrder()).asIntBuffer();
            b.put(ix, 0, ni).flip();
            GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, id[2]);
            GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, ni * 4, b, GLES30.GL_STATIC_DRAW);
            GLES30.glEnableVertexAttribArray(0);
            GLES30.glVertexAttribPointer(0, 3, GLES30.GL_FLOAT, false, paso, 0);
            GLES30.glEnableVertexAttribArray(1);
            GLES30.glVertexAttribPointer(1, 3, GLES30.GL_FLOAT, false, paso, 12);
            if (doble) { GLES30.glEnableVertexAttribArray(2); GLES30.glVertexAttribPointer(2, 3, GLES30.GL_FLOAT, false, paso, 24); }
            GLES30.glBindVertexArray(0);
            n = ni;
        }

        /** El contexto de dibujo es nuevo: lo subido ya no existe. */
        void olvidar() { id[0] = 0; n = 0; }
        void borrar() { if (id[0] != 0) { GLES30.glDeleteVertexArrays(1, id, 0); GLES30.glDeleteBuffers(2, id, 1); } olvidar(); }

        void dibujar() {
            if (n == 0) return;
            GLES30.glBindVertexArray(id[0]);
            GLES30.glDrawElements(GLES30.GL_TRIANGLES, n, GLES30.GL_UNSIGNED_INT, 0);
            GLES30.glBindVertexArray(0);
        }
    }
}
