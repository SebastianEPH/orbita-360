package pe.radio.orbita360;

import android.content.Context;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.os.SystemClock;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** La pantalla 3D cuando Órbita 360 va instalada sola. Dentro del launcher no se usa: la escena se dibuja en la del launcher. */
final class EscenaVista extends GLSurfaceView implements GLSurfaceView.Renderer, Escena.Lienzo {
    final Escena escena;
    private final int[] tintas = new int[2];
    private int fbo, ancho, alto;
    private boolean suave;

    EscenaVista(Context c) {
        super(c);
        escena = new Escena(this, new Carro(c, this::requestRender));
        setEGLContextClientVersion(3);
        setEGLConfigChooser((egl, d) -> {
            for (int s : new int[]{4, 0}) {
                int[] n = new int[1];
                EGLConfig[] k = new EGLConfig[1];
                int[] a = {EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8, EGL10.EGL_DEPTH_SIZE, 24, EGL10.EGL_RENDERABLE_TYPE, 0x40,
                        EGL10.EGL_SAMPLE_BUFFERS, s > 0 ? 1 : 0, EGL10.EGL_SAMPLES, s, EGL10.EGL_NONE};
                if (egl.eglChooseConfig(d, a, k, 1, n) && n[0] > 0) return k[0];
            }
            throw new IllegalArgumentException("sin OpenGL ES 3");
        });
        setPreserveEGLContextOnPause(true);
        setRenderer(this);
        setRenderMode(RENDERMODE_WHEN_DIRTY);
    }

    @Override public void pedir() { requestRender(); }
    @Override public void encolar(Runnable r) { queueEvent(r); }

    @Override public void onSurfaceCreated(GL10 g, EGLConfig c) {
        int[] n = new int[1];
        GLES30.glGetIntegerv(GLES30.GL_SAMPLES, n, 0);
        suave = n[0] > 1; fbo = 0;
        escena.nuevoContexto();
    }

    @Override public void onSurfaceChanged(GL10 g, int w, int h) { ancho = w; alto = h; if (!suave) lienzo(); }

    /** Bordes suaves propios cuando la pantalla no los ofrece. */
    private void lienzo() {
        int[] n = new int[1];
        if (fbo != 0) { GLES30.glDeleteFramebuffers(1, new int[]{fbo}, 0); GLES30.glDeleteRenderbuffers(2, tintas, 0); fbo = 0; }
        GLES30.glGetIntegerv(GLES30.GL_MAX_SAMPLES, n, 0);
        int m = Math.min(4, n[0]);
        if (m < 2) return;
        GLES30.glGetIntegerv(GLES30.GL_ALPHA_BITS, n, 0);
        int color = n[0] > 0 ? GLES30.GL_RGBA8 : GLES30.GL_RGB8;   // igual que la pantalla: si no, no se puede copiar
        GLES30.glGenFramebuffers(1, n, 0);
        GLES30.glGenRenderbuffers(2, tintas, 0);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, n[0]);
        for (int i = 0; i < 2; i++) {
            GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, tintas[i]);
            GLES30.glRenderbufferStorageMultisample(GLES30.GL_RENDERBUFFER, m, i == 0 ? color : GLES30.GL_DEPTH_COMPONENT24, ancho, alto);
            GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, i == 0 ? GLES30.GL_COLOR_ATTACHMENT0 : GLES30.GL_DEPTH_ATTACHMENT, GLES30.GL_RENDERBUFFER, tintas[i]);
        }
        fbo = GLES30.glCheckFramebufferStatus(GLES30.GL_FRAMEBUFFER) == GLES30.GL_FRAMEBUFFER_COMPLETE ? n[0] : 0;
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
    }

    @Override public void onDrawFrame(GL10 g) {
        boolean sigue = escena.avanzar(SystemClock.uptimeMillis());
        if (fbo != 0) GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo);
        escena.dibujar(ancho, alto, 1);
        if (fbo != 0) {
            GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 1, new int[]{GLES30.GL_DEPTH_ATTACHMENT}, 0);
            GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, fbo);
            GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, 0);
            GLES30.glBlitFramebuffer(0, 0, ancho, alto, 0, 0, ancho, alto, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_NEAREST);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        }
        if (sigue) requestRender();
    }
}
