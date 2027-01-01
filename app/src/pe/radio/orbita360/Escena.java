package pe.radio.orbita360;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.opengl.GLES11Ext;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.opengl.Matrix;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import javax.microedition.khronos.egl.EGL10;
import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/**
 * Las cuatro cámaras unidas alrededor del carro. El lugar de cada punto del piso en la foto se calcula una sola vez, al cargar la
 * calibración; después, cada cuadro solo dibuja mallas ya listas.
 */
final class Escena extends GLSurfaceView implements GLSurfaceView.Renderer {
    private static final float PLANO = 2.2f, LEJOS = 2.6f, BORDE = .14f;
    private static final String VC = "#version 100\nprecision highp float;attribute vec3 p;attribute vec3 q;uniform mat4 m,st;varying vec3 t;"
            + "void main(){t=vec3((st*vec4(q.x,1.-q.y,0.,1.)).xy,q.z);gl_Position=m*vec4(p,1.);}";
    private static final String FC = "#version 100\n#extension GL_OES_EGL_image_external : require\nprecision mediump float;varying highp vec3 t;uniform samplerExternalOES s;uniform vec4 g;"
            + "void main(){gl_FragColor=vec4(texture2D(s,t.xy).rgb*g.rgb*mix(1.,t.z,g.a),t.z);}";
    private static final String VL = "#version 100\nprecision highp float;attribute vec3 p;attribute vec3 q;uniform mat4 m;varying float a;void main(){a=q.z;gl_Position=m*vec4(p,1.);}";
    private static final String FL = "#version 100\nprecision mediump float;varying float a;uniform vec4 c;void main(){gl_FragColor=vec4(c.rgb,c.a*a);}";
    private static final float[] NADA = new float[16];
    static { Matrix.setIdentityM(NADA, 0); }

    // ---- lo que pide la pantalla ----
    private volatile int vista = Vistas.CAM_DEL;
    private volatile boolean entera, aveDerecha, espejo = true, guiasDel = true, guiasTra = true, invertir, regla = true, conCarro = true;
    private volatile Auto auto = new Auto();
    private volatile Calibracion cal, puesta;
    private volatile Foto pedida;
    interface Foto { void lista(Bitmap apilada); }

    // ---- cámara ----
    private SurfaceTexture tex;
    private int texId;
    private boolean unida;
    private volatile boolean hayCuadro;
    private volatile long ultimo;
    private final float[] st = new float[16];

    // ---- dibujo ----
    private final Carro carro;
    private int progC, progL, ancho = 1, alto = 1, fbo;
    private final int[] tintas = new int[2];
    private boolean suave = true;
    private Gl.Malla[] tazon, centro, piso, solo;
    private final Gl.Malla cuadro = new Gl.Malla(), trazo = new Gl.Malla();
    private final float[] P = new float[16], V = new float[16], PV = new float[16];
    private final float[] ojo = {0, -6.6f, 3.8f}, mira = {0, 1, .3f}, ojo0 = new float[3], mira0 = new float[3], ojo1 = new float[3], mira1 = new float[3];
    private float viaje = 1;
    private int vistaPuesta = -1;
    private long antes;
    private float girando, tx, ty, orbita, sube;
    private final float[] o = new float[3];
    volatile int fps;
    private int cuadros; private long cuadrosT;
    private float[] tv = new float[6000]; private int[] ti = new int[6000]; private int nv, ni;

    Escena(Context c) {
        super(c);
        carro = new Carro(c, this::requestRender);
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

    // ======================= órdenes =======================
    void camara(SurfaceTexture t) { queueEvent(() -> { soltar(); tex = t; requestRender(); }); }
    void llegoCuadro() { hayCuadro = true; requestRender(); }
    void calibracion(Calibracion c) { cal = c; requestRender(); }
    void auto(Auto a) { auto = a; requestRender(); }
    void ver(int v, boolean completa) { vista = v; entera = completa; orbita = sube = 0; requestRender(); }
    void ajustes(Ajuste a) {
        aveDerecha = a.si("ave_derecha"); espejo = a.si("espejo"); completa = a.si("completa"); guiasDel = a.si("guias_del"); guiasTra = a.si("guias_tra"); invertir = a.si("guias_invertir"); regla = a.si("regla");
        conCarro = a.si("carro");
        requestRender();
    }
    void foto(Foto f) { pedida = f; requestRender(); }

    /** La imagen quedó amarrada a esta pantalla y ninguna otra la puede usar: hay que crear una nueva. */
    volatile boolean amarrada;

    /** Suelta la imagen de la cámara antes de pausar: la grabación sigue sin la pantalla. */
    void dormir() {
        CountDownLatch l = new CountDownLatch(1);
        queueEvent(() -> { soltar(); l.countDown(); });
        try { if (!l.await(800, TimeUnit.MILLISECONDS)) amarrada = true; } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
        onPause();
    }

    private void soltar() {
        if (tex != null && unida) try { tex.detachFromGLContext(); } catch (RuntimeException e) { amarrada = true; Log.w("Escena", "soltar", e); }
        unida = false;
    }

    /** Con el dedo se gira alrededor del carro en las vistas 3D. */
    void arrastrar(MotionEvent e) {
        if (e.getActionMasked() == MotionEvent.ACTION_MOVE) { orbita -= (e.getX() - tx) * .3f; sube = Math.max(-.9f, Math.min(1.2f, sube + (e.getY() - ty) * .006f)); requestRender(); }
        tx = e.getX(); ty = e.getY();
    }

    // ======================= OpenGL =======================
    @Override public void onSurfaceCreated(GL10 g, EGLConfig c) {
        Gl.nuevoContexto();
        progC = Gl.programa(VC, FC); progL = Gl.programa(VL, FL);
        carro.nuevoContexto();
        int[] n = new int[1];
        GLES30.glGetIntegerv(GLES30.GL_SAMPLES, n, 0);
        suave = n[0] > 1; fbo = 0;
        GLES30.glGenTextures(1, n, 0); texId = n[0];
        unida = false; puesta = null; tazon = centro = piso = solo = null;
        cuadro.olvidar(); trazo.olvidar();
        Log.i("Escena", GLES30.glGetString(GLES30.GL_RENDERER) + " · suavizado " + (suave ? "de pantalla" : "propio"));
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
        long t = SystemClock.uptimeMillis();
        float dt = antes == 0 || t - antes > 200 ? .016f : (t - antes) / 1000f;
        antes = t;
        recibir(t);
        Calibracion c = cal;
        if (c != null && c != puesta) { mallas(c); puesta = c; }
        boolean sigue = carro.mover(auto, dt, t) | mover(dt);

        if (fbo != 0) GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fbo);
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST);
        GLES30.glDisable(GLES30.GL_CULL_FACE);
        GLES30.glViewport(0, 0, ancho, alto);
        GLES30.glClearColor(0, 0, 0, 1);
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT | GLES30.GL_DEPTH_BUFFER_BIT);
        GLES30.glEnable(GLES30.GL_SCISSOR_TEST);
        repartir(c);
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST);

        if (fbo != 0) {
            GLES30.glInvalidateFramebuffer(GLES30.GL_FRAMEBUFFER, 1, new int[]{GLES30.GL_DEPTH_ATTACHMENT}, 0);
            GLES30.glBindFramebuffer(GLES30.GL_READ_FRAMEBUFFER, fbo);
            GLES30.glBindFramebuffer(GLES30.GL_DRAW_FRAMEBUFFER, 0);
            GLES30.glBlitFramebuffer(0, 0, ancho, alto, 0, 0, ancho, alto, GLES30.GL_COLOR_BUFFER_BIT, GLES30.GL_NEAREST);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        }
        int e = GLES30.glGetError();
        if (e != 0) Log.e("Escena", "OpenGL " + e + " en la vista " + vista);
        cuadros++;
        if (t - cuadrosT >= 1000) { fps = Math.round(cuadros * 1000f / (t - cuadrosT)); cuadros = 0; cuadrosT = t; }
        if (sigue) requestRender();
    }

    private void recibir(long t) {
        if (tex == null) return;
        try {
            if (!unida) {
                tex.attachToGLContext(texId);
                GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId);
                for (int k : new int[]{GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_TEXTURE_MAG_FILTER}) GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, k, GLES30.GL_LINEAR);
                for (int k : new int[]{GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_TEXTURE_WRAP_T}) GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, k, GLES30.GL_CLAMP_TO_EDGE);
                unida = true; hayCuadro = true;
            }
            if (hayCuadro) {
                hayCuadro = false;
                tex.updateTexImage();
                tex.getTransformMatrix(st);
                if (tex.getTimestamp() != 0) ultimo = t;
            }
        } catch (RuntimeException e) { Log.w("Escena", "imagen de la cámara", e); }
        Foto f = pedida;
        if (f != null && ultimo != 0) { pedida = null; f.lista(copiar()); }
    }

    /** Las cuatro cámaras apiladas, tal como llegan. */
    private Bitmap copiar() {
        int w = Calibracion.W, h = Calibracion.H * 4;
        int[] n = new int[2];
        GLES30.glGenFramebuffers(1, n, 0); GLES30.glGenRenderbuffers(1, n, 1);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, n[0]);
        GLES30.glBindRenderbuffer(GLES30.GL_RENDERBUFFER, n[1]);
        GLES30.glRenderbufferStorage(GLES30.GL_RENDERBUFFER, GLES30.GL_RGBA8, w, h);
        GLES30.glFramebufferRenderbuffer(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_RENDERBUFFER, n[1]);
        GLES30.glViewport(0, 0, w, h);
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST); GLES30.glDisable(GLES30.GL_BLEND); GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        // de cabeza: así la primera fila que entrega OpenGL es la de arriba de la foto
        rect(-1, -1, 1, 1, 0, 0, 1, 1, 1);
        usarCamara(NADA, 1, 0); enviar(cuadro);
        ByteBuffer b = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
        GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, b);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glDeleteFramebuffers(1, n, 0); GLES30.glDeleteRenderbuffers(1, n, 1);
        Bitmap m = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        m.copyPixelsFromBuffer(b);
        return m;
    }

    // ======================= mallas =======================
    /** Cuánto pone cada cámara en un punto del piso: una sola en los costados y mezcla en diagonal en las cuatro esquinas. */
    private static void pesos(Calibracion c, float x, float y, float[] w) {
        float a = Math.abs(x) - c.ancho / 2, b = Math.abs(y) - c.largo / 2, f;
        boolean debajo = a <= 0 && b <= 0;
        if (!debajo && a <= 0) f = 1; else if (!debajo && b <= 0) f = 0;
        else { float k = ((float) Math.toDegrees(debajo ? Math.atan2(-a, -b) : Math.atan2(b, a)) - 34) / 22; k = Math.max(0, Math.min(1, k)); f = k * k * (3 - 2 * k); }
        Arrays.fill(w, 0);
        w[y >= 0 ? Calibracion.DEL : Calibracion.TRA] = .004f + f;
        w[x < 0 ? Calibracion.IZQ : Calibracion.DER] = .004f + 1 - f;
    }

    /**
     * Debajo del carro ninguna cámara ve: ahí se continúa el piso de afuera, como reflejado en el borde, para que no quede un corte.
     * Es un relleno, no lo que hay debajo. Deja en `m` el punto del piso que se copia para la cámara `k`.
     */
    private static void relleno(Calibracion c, int k, float x, float y, float[] m) {
        float a = Math.abs(x) - c.ancho / 2, b = Math.abs(y) - c.largo / 2;
        m[0] = x; m[1] = y;
        if (a >= BORDE || b >= BORDE) return;
        if (k == Calibracion.DEL || k == Calibracion.TRA) m[1] = Math.copySign(c.largo / 2 + b + 2 * (BORDE - b) * Math.min(1, (BORDE - a) / BORDE), k == Calibracion.DEL ? 1 : -1);
        else m[0] = Math.copySign(c.ancho / 2 + a + 2 * (BORDE - a) * Math.min(1, (BORDE - b) / BORDE), k == Calibracion.DER ? 1 : -1);
    }

    private void mallas(Calibracion c) {
        long t = SystemClock.uptimeMillis();
        // Tazón: líneas que salen del contorno del carro; plano cerca y subiendo lejos
        int lado = 26, arco = 22, largo = 64, vueltas = 2 * (lado + largo) + 4 * arco, pasos = 64;
        float[][] r = new float[vueltas][4];
        int k = 0;
        float mx = c.ancho / 2, my = c.largo / 2;
        float[][] esq = {{mx, my}, {-mx, my}, {-mx, -my}, {mx, -my}};
        for (int q = 0; q < 4; q++) {
            float[] e = esq[q], s = esq[(q + 1) % 4];
            for (int i = 0; i < arco; i++) { double a = Math.PI / 2 * (q + (double) i / arco); r[k++] = new float[]{e[0], e[1], (float) Math.cos(a), (float) Math.sin(a)}; }
            int n = q % 2 == 0 ? lado : largo;
            double a = Math.PI / 2 * (q + 1);
            for (int i = 0; i < n; i++) { float f = (float) i / n; r[k++] = new float[]{e[0] + (s[0] - e[0]) * f, e[1] + (s[1] - e[1]) * f, (float) Math.cos(a), (float) Math.sin(a)}; }
        }
        float[] xyz = new float[vueltas * (pasos + 1) * 3];
        for (int j = 0; j <= pasos; j++) {
            float d = (PLANO + LEJOS) * j / pasos, z = d > PLANO ? (d - PLANO) * (d - PLANO) * .6f : 0;
            for (int i = 0; i < vueltas; i++) { int p = (j * vueltas + i) * 3; xyz[p] = r[i][0] + r[i][2] * d; xyz[p + 1] = r[i][1] + r[i][3] * d; xyz[p + 2] = z; }
        }
        tazon = porCamara(c, xyz, vueltas, pasos + 1, true, true);
        centro = porCamara(c, reja(-mx, -my, mx, my, 40, 90), 40, 90, false, true);
        piso = porCamara(c, reja(-3.4f, -5.9f, 3.4f, 5.9f, 86, 148), 86, 148, false, true);
        solo = porCamara(c, reja(-4.2f, -6.4f, 4.2f, 6.4f, 106, 160), 106, 160, false, false);
        Log.i("Escena", "calibración " + c.origen + " lista en " + (SystemClock.uptimeMillis() - t) + " ms");
    }

    private static float[] reja(float x0, float y0, float x1, float y1, int nx, int ny) {
        float[] v = new float[nx * ny * 3];
        for (int j = 0; j < ny; j++) for (int i = 0; i < nx; i++) { v[(j * nx + i) * 3] = x0 + (x1 - x0) * i / (nx - 1); v[(j * nx + i) * 3 + 1] = y0 + (y1 - y0) * j / (ny - 1); }
        return v;
    }

    /** Una malla por cámara, solo con los pedazos que esa cámara muestra. */
    private Gl.Malla[] porCamara(Calibracion c, float[] xyz, int nx, int ny, boolean cierra, boolean mezcla) {
        Gl.Malla[] m = new Gl.Malla[4];
        int n = nx * ny;
        float[] foto = new float[n * 4 * 3], w = new float[4], lugar = new float[2];
        for (int i = 0; i < n; i++) {
            float x = xyz[i * 3], y = xyz[i * 3 + 1], z = xyz[i * 3 + 2], s = 0;
            if (mezcla) pesos(c, x, y, w); else Arrays.fill(w, 1);
            for (int k = 0; k < 4; k++) { if (mezcla) relleno(c, k, x, y, lugar); else { lugar[0] = x; lugar[1] = y; } c.punto(k, lugar[0], lugar[1], z, o); w[k] *= o[2]; s += w[k]; int p = (i * 4 + k) * 3; foto[p] = Calibracion.s(o[0]); foto[p + 1] = Calibracion.t(k, o[1]); foto[p + 2] = w[k]; }
            if (mezcla && s > 0) for (int k = 0; k < 4; k++) foto[(i * 4 + k) * 3 + 2] = foto[(i * 4 + k) * 3 + 2] / s;
        }
        float[] v = new float[n * 6];
        int[] ix = new int[nx * ny * 6], otro = new int[n];
        for (int k = 0; k < 4; k++) {
            int a = 0, b = 0;
            Arrays.fill(otro, -1);
            for (int j = 0; j < ny - 1; j++) for (int i = 0; i < (cierra ? nx : nx - 1); i++) {
                int i1 = (i + 1) % nx;
                int[] q = {j * nx + i, j * nx + i1, (j + 1) * nx + i, (j + 1) * nx + i1};
                float ve = 0; for (int p : q) ve += foto[(p * 4 + k) * 3 + 2];
                if (ve < .01f) continue;
                for (int p : q) if (otro[p] < 0) {
                    otro[p] = a / 6;
                    System.arraycopy(xyz, p * 3, v, a, 3); System.arraycopy(foto, (p * 4 + k) * 3, v, a + 3, 3);
                    a += 6;
                }
                for (int p : new int[]{0, 1, 2, 2, 1, 3}) ix[b++] = otro[q[p]];
            }
            m[k] = new Gl.Malla();
            m[k].subir(v, a, ix, b);
        }
        return m;
    }

    // ======================= reparto de la pantalla =======================
    private void repartir(Calibracion c) {
        int v = vista, a = ancho / 3;
        if (c == null) { int k = v == Vistas.CAM_TRA || v == Vistas.SIN_CURVA_TRA ? Calibracion.TRA : v == Vistas.CAM_IZQ ? Calibracion.IZQ : v == Vistas.CAM_DER ? Calibracion.DER : Calibracion.DEL; panel(0, ancho); cruda(null, k); return; }
        if (v == Vistas.ANCHO || v == Vistas.LLANTAS_DEL) {
            if (v == Vistas.ANCHO) { panel(0, a); llanta(c, Calibracion.IZQ); panel(a, a); ave(c, false); panel(2 * a, ancho - 2 * a); llanta(c, Calibracion.DER); }
            else { boolean d = aveDerecha; panel(d ? 2 * a : 0, a); ave(c, false); panel(d ? 0 : a, a); llanta(c, Calibracion.IZQ); panel(d ? a : 2 * a, a); llanta(c, Calibracion.DER); }
            raya(a); raya(2 * a);
            return;
        }
        if (v == Vistas.TRES_PLANOS_DEL || v == Vistas.TRES_PLANOS_TRA) {
            int k = v == Vistas.TRES_PLANOS_DEL ? Calibracion.DEL : Calibracion.TRA;
            for (int i = 0; i < 3; i++) { panel(i * a, a); recta(c, k, (i - 1) * 50, 16, 50, k == Calibracion.TRA && espejo); }
            raya(a); raya(2 * a);
            return;
        }
        if (v == Vistas.ARRIBA_GIRADA) { panel(0, ancho); ave(c, true); return; }
        if (entera || Vistas.completa(v)) panel(0, ancho);
        else {
            panel(aveDerecha ? ancho - a : 0, a); ave(c, false);
            panel(aveDerecha ? 0 : a, ancho - a);
        }
        if (Vistas.tresD(v)) tresD(c);
        else switch (v) {
            case Vistas.CAM_DEL: cruda(c, Calibracion.DEL); break;
            case Vistas.CAM_TRA: cruda(c, Calibracion.TRA); break;
            case Vistas.CAM_IZQ: cruda(c, Calibracion.IZQ); break;
            case Vistas.CAM_DER: cruda(c, Calibracion.DER); break;
            case Vistas.SIN_CURVA_DEL: recta(c, Calibracion.DEL, 0, 30, 104, false); break;
            case Vistas.SIN_CURVA_TRA: recta(c, Calibracion.TRA, 0, 30, 104, espejo); break;
            case Vistas.LLANTA_IZQ: llanta(c, Calibracion.IZQ); break;
            case Vistas.LLANTA_DER: llanta(c, Calibracion.DER); break;
        }
        if (!entera && !Vistas.completa(v)) raya(aveDerecha ? ancho - a : a);
    }

    private int pw, ph;
    private void panel(int x, int w) { pw = w; ph = alto; GLES30.glViewport(x, 0, w, alto); GLES30.glScissor(x, 0, w, alto); }
    private void raya(int x) { GLES30.glScissor(x - 1, 0, 2, alto); GLES30.glClearColor(.16f, .18f, .2f, 1); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT); }

    private void usarCamara(float[] m, float luz, float negro) {
        GLES30.glUseProgram(progC);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId);
        GLES30.glUniform1i(Gl.u(progC, "s"), 0);
        GLES30.glUniformMatrix4fv(Gl.u(progC, "m"), 1, false, m, 0);
        GLES30.glUniformMatrix4fv(Gl.u(progC, "st"), 1, false, st, 0);
        GLES30.glUniform4f(Gl.u(progC, "g"), luz, luz, luz, negro);
    }

    /** Adelante y atrás primero; los costados encima, con su parte de mezcla en las esquinas. */
    private void unir(Gl.Malla[] m, float[] pv) {
        if (m == null || ultimo == 0) return;
        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        GLES30.glDisable(GLES30.GL_BLEND);
        usarCamara(pv, 1, 0);
        m[Calibracion.DEL].dibujar(); m[Calibracion.TRA].dibujar();
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA);
        m[Calibracion.IZQ].dibujar(); m[Calibracion.DER].dibujar();
    }

    // ---- desde arriba ----
    private void ave(Calibracion c, boolean girada) {
        float h = girada ? 3.3f : 4.65f, w = h * pw / ph;
        if (girada) w = Math.min(w, 5.6f);
        Matrix.orthoM(P, 0, -w, w, -h, h, 1, 40);
        Matrix.setLookAtM(V, 0, 0, 0, 20, 0, 0, 0, girada ? -1 : 0, girada ? 0 : 1, 0);
        Matrix.multiplyMM(PV, 0, P, 0, V, 0);
        unir(piso, PV);
        radares(c, PV);
        guiasPiso(c, PV, .035f);
        ponerCarro(0, 0, 20);
    }

    private void ponerCarro(float x, float y, float z) {
        if (!conCarro) return;
        GLES30.glClear(GLES30.GL_DEPTH_BUFFER_BIT);
        carro.dibujar(PV, x, y, z);
    }

    // ---- 3D ----
    private void destino(int v) {
        float ox = 0, oy = -6.5f, oz = 3.7f, mx = 0, my = 1, mz = .3f;
        switch (v) {
            case Vistas.RONDA_ATRAS: oy = 6.5f; my = -1; break;
            case Vistas.GIRO_IZQ_DEL: case Vistas.GIRO_DER_DEL: ox = 3.3f; oy = -4.9f; oz = 2.9f; mx = 1.15f; my = .6f; mz = .2f; break;
            case Vistas.GIRO_IZQ_TRA: case Vistas.GIRO_DER_TRA: ox = 3.3f; oy = 5.1f; oz = 2.9f; mx = 1.15f; my = -.6f; mz = .2f; break;
            case Vistas.CERCA_DEL: oy = -.1f; oz = 5; my = 3; mz = 0; break;
            case Vistas.CERCA_TRA: oy = .1f; oz = 5; my = -3; mz = 0; break;
        }
        if (v == Vistas.GIRO_IZQ_DEL || v == Vistas.GIRO_IZQ_TRA) { ox = -ox; mx = -mx; }
        ojo1[0] = ox; ojo1[1] = oy; ojo1[2] = oz; mira1[0] = mx; mira1[1] = my; mira1[2] = mz;
    }

    private boolean mover(float dt) {
        int v = vista;
        if (!Vistas.tresD(v)) { vistaPuesta = -1; return false; }
        if (v != vistaPuesta) {
            System.arraycopy(ojo, 0, ojo0, 0, 3); System.arraycopy(mira, 0, mira0, 0, 3);
            destino(v); viaje = vistaPuesta < 0 ? 1 : 0; vistaPuesta = v; girando = 0;
        }
        if (v == Vistas.VUELTA) girando += dt * 24;
        if (viaje < 1) viaje = Math.min(1, viaje + dt / .7f);
        float k = 1 - (1 - viaje) * (1 - viaje) * (1 - viaje);
        for (int i = 0; i < 3; i++) { ojo[i] = ojo0[i] + (ojo1[i] - ojo0[i]) * k; mira[i] = mira0[i] + (mira1[i] - mira0[i]) * k; }
        return v == Vistas.VUELTA || viaje < 1;
    }

    private void tresD(Calibracion c) {
        double a = Math.toRadians(orbita + girando), cs = Math.cos(a), sn = Math.sin(a);
        float x = (float) (ojo[0] * cs - ojo[1] * sn), y = (float) (ojo[0] * sn + ojo[1] * cs), z = Math.max(1, ojo[2] * (1 + sube));
        float mx = (float) (mira[0] * cs - mira[1] * sn), my = (float) (mira[0] * sn + mira[1] * cs);
        float n = .3f, h = (float) Math.tan(Math.toRadians(25)) * n, w = h * pw / ph;
        if (pw > ph * 1.3f) { h *= .86f; w *= .86f; }
        Matrix.frustumM(P, 0, -w, w, -h, h, n, 50);
        Matrix.setLookAtM(V, 0, x, y, z, mx, my, mira[2], 0, 0, 1);
        Matrix.multiplyMM(PV, 0, P, 0, V, 0);
        unir(centro, PV);
        unir(tazon, PV);
        radares(c, PV);
        guiasPiso(c, PV, .03f);
        ponerCarro(x, y, z);
    }

    // ---- una sola cámara ----
    private float[] f3 = new float[3], r3 = new float[3], u3 = new float[3];
    private float tanH, tanV, recX0, recY0, recX1, recY1;
    private boolean alReves;
    private volatile boolean completa = true;
    private int modoMapa;   // 1 foto directa, 2 sin curva

    /** La foto de la cámara como llega. La de atrás va como en un espejo. */
    private void cruda(Calibracion c, int k) {
        if (ultimo == 0) return;
        boolean lado = k == Calibracion.IZQ || k == Calibracion.DER;
        alReves = k == Calibracion.TRA && espejo;
        recX0 = 24; recX1 = Calibracion.W - 24; recY0 = 6; recY1 = Calibracion.H - 6;
        float e = 1;   // parte del alto del recuadro que ocupa la foto
        float asp = (float) pw / ph, w = recX1 - recX0, h = recY1 - recY0;
        // sin aplastar: se recorta lo que no entra, repartiendo la diferencia entre recortar y estirar un poco
        float quiero = h * asp * (lado ? 1.12f : 1.28f);
        if (completa) {   // entra todo el ancho; lo que sobra del recuadro queda negro, arriba y abajo
            e = Math.min(1, h / w * asp * 1.15f);
            float m = (recY0 + recY1) / 2; recY0 = m - h / 2 / e; recY1 = m + h / 2 / e;
        } else if (quiero < w) { float x = c == null ? Calibracion.W / 2f : c.centro[k][0]; x = Math.max(recX0 + quiero / 2, Math.min(recX1 - quiero / 2, x)); recX0 = x - quiero / 2; recX1 = x + quiero / 2; }
        rect(-1, e, 1, -e, Calibracion.s(alReves ? recX1 : recX0), Calibracion.t(k, Math.max(6, recY0)), Calibracion.s(alReves ? recX0 : recX1), Calibracion.t(k, Math.min(Calibracion.H - 6, recY1)), 1);
        GLES30.glDisable(GLES30.GL_BLEND); GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        usarCamara(NADA, 1, 0); enviar(cuadro);
        modoMapa = 1;
        if (c != null && !lado) guiasCamara(c, k);
    }

    /** Cámara sin la curva del lente, mirando `gira` grados al costado y `baja` hacia el piso. */
    private void recta(Calibracion c, int k, float gira, float baja, float campo, boolean espejada) {
        if (ultimo == 0) return;
        double az = Math.toRadians(new float[]{0, 180, 90, -90}[k] - gira * (espejada ? -1 : 1)), in = Math.toRadians(baja);
        f3[0] = (float) (-Math.sin(az) * Math.cos(in)); f3[1] = (float) (Math.cos(az) * Math.cos(in)); f3[2] = (float) -Math.sin(in);
        r3[0] = (float) Math.cos(az); r3[1] = (float) Math.sin(az); r3[2] = 0;
        u3[0] = r3[1] * f3[2] - r3[2] * f3[1]; u3[1] = r3[2] * f3[0] - r3[0] * f3[2]; u3[2] = r3[0] * f3[1] - r3[1] * f3[0];
        alReves = espejada; tanH = (float) Math.tan(Math.toRadians(campo / 2)); tanV = tanH * ph / pw;
        int nx = 33, ny = 25;
        vaciar();
        for (int j = 0; j < ny; j++) for (int i = 0; i < nx; i++) {
            float x = -1 + 2f * i / (nx - 1), y = -1 + 2f * j / (ny - 1), a = x * tanH * (alReves ? -1 : 1), b = y * tanV;
            c.direccion(k, f3[0] + r3[0] * a + u3[0] * b, f3[1] + r3[1] * a + u3[1] * b, f3[2] + r3[2] * a + u3[2] * b, o);
            punto6(x, y, 0, Calibracion.s(o[0]), Calibracion.t(k, o[1]), Math.min(1, o[2] * 3));
        }
        for (int j = 0; j < ny - 1; j++) for (int i = 0; i < nx - 1; i++) { int p = j * nx + i; cara(p, p + 1, p + nx + 1, p + nx); }
        GLES30.glDisable(GLES30.GL_BLEND); GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        usarCamara(NADA, 1, 1); enviar(trazo);
        modoMapa = 2;
        guiasCamara(c, k);
    }

    /** El piso al lado de la llanta de adelante, visto solo por la cámara del espejo. */
    private void llanta(Calibracion c, int k) {
        float s = k == Calibracion.IZQ ? -1 : 1, x = s * (c.ancho / 2 + .55f);
        float n = .3f, h = (float) Math.tan(Math.toRadians(27)) * n, w = h * pw / ph;
        Matrix.frustumM(P, 0, -w, w, -h, h, n, 50);
        Matrix.setLookAtM(V, 0, x, c.pos[k][1] - 1.1f, 3.3f, x, c.pos[k][1] + 1.15f, 0, 0, 0, 1);
        Matrix.multiplyMM(PV, 0, P, 0, V, 0);
        if (solo != null && ultimo != 0) { GLES30.glDisable(GLES30.GL_BLEND); GLES30.glDisable(GLES30.GL_DEPTH_TEST); usarCamara(PV, 1, 1); solo[k].dibujar(); }
        if (!regla) return;
        float b = s * (c.ancho / 2 + .3f), y0 = -c.largo / 2, y1 = c.largo / 2 + .15f;
        vaciar();
        for (float y = y0; y < y1; y += .42f) tira(b, y, b, Math.min(y1, y + .28f), .03f);
        tira(b, y1, s * (c.ancho / 2 - .1f), y1, .03f);
        mezclar(); pintar(PV, 1, .62f, .1f, .95f);
    }

    /** Dónde cae un punto del piso en la vista de una sola cámara. */
    private boolean enPantalla(Calibracion c, int k, float x, float y, float[] q) {
        float dx = x - c.pos[k][0], dy = y - c.pos[k][1], dz = -c.pos[k][2];
        if (modoMapa == 1) {
            if (!c.direccion(k, dx, dy, dz, o)) return false;
            q[0] = (2 * (o[0] - recX0) / (recX1 - recX0) - 1) * (alReves ? -1 : 1); q[1] = 1 - 2 * (o[1] - recY0) / (recY1 - recY0);
            return true;
        }
        float z = dx * f3[0] + dy * f3[1] + dz * f3[2];
        if (z < .05f) return false;
        q[0] = (dx * r3[0] + dy * r3[1]) / z / tanH * (alReves ? -1 : 1); q[1] = (dx * u3[0] + dy * u3[1] + dz * u3[2]) / z / tanV;
        return true;
    }

    // ======================= guías =======================
    private static final float[][] COLOR = {{1, .27f, .25f}, {1, .84f, .12f}, {.2f, .85f, .35f}};
    /** Hasta dónde llega cada color, en metros desde el parachoque. */
    private static final float[] TRAMO = {0, .6f, 1.6f, 3.4f};

    /** Punto del camino del carro: `lado` −1 o 1, `d` metros desde el parachoque. Gira alrededor del eje trasero, como el carro. */
    private void camino(Calibracion c, boolean atras, int lado, float d, float[] q) {
        float eje = -c.largo / 2 + c.voladizo, x = lado * (c.ancho / 2 + .08f), y = atras ? -c.largo / 2 - d : c.largo / 2 + d;
        float g = (float) Math.tan(Math.toRadians(auto.ruedas() * (invertir ? -1 : 1))) / c.ejes;
        if (Math.abs(g) < 1e-3) { q[0] = x; q[1] = y; return; }
        float R = 1 / g, l = y - eje;   // centro de giro en (−R, eje)
        double a = l * g;
        q[0] = (float) (-R + (x + R) * Math.cos(a)); q[1] = (float) (eje + (x + R) * Math.sin(a));
    }

    private boolean hayGuias(boolean atras) { return atras ? guiasTra && auto.reversa() : guiasDel && !auto.reversa(); }

    private void guiasPiso(Calibracion c, float[] m, float g) {
        boolean atras = auto.reversa();
        if (!hayGuias(atras)) return;
        mezclar();
        float[] a = new float[2], b = new float[2];
        for (int t = 0; t < 3; t++) {
            vaciar();
            for (int l = -1; l <= 1; l += 2) for (int i = 0; i < 8; i++) {
                camino(c, atras, l, TRAMO[t] + (TRAMO[t + 1] - TRAMO[t]) * i / 8, a); camino(c, atras, l, TRAMO[t] + (TRAMO[t + 1] - TRAMO[t]) * (i + 1) / 8, b);
                tira(a[0], a[1], b[0], b[1], g);
            }
            camino(c, atras, -1, TRAMO[t + 1], a); camino(c, atras, 1, TRAMO[t + 1], b); tira(a[0], a[1], b[0], b[1], g);
            pintar(m, COLOR[t][0], COLOR[t][1], COLOR[t][2], .95f);
        }
    }

    private void guiasCamara(Calibracion c, int k) {
        boolean atras = k == Calibracion.TRA;
        if (!(atras ? guiasTra : guiasDel) || Vistas.completa(vista)) return;
        mezclar();
        float[] a = new float[2], b = new float[2], p = new float[2], q = new float[2];
        for (int t = 0; t < 3; t++) {
            vaciar();
            for (int l = -1; l <= 1; l += 2) {
                boolean hay = false;
                for (int i = 0; i <= 14; i++) { camino(c, atras, l, TRAMO[t] + (TRAMO[t + 1] - TRAMO[t]) * i / 14, a); boolean si = enPantalla(c, k, a[0], a[1], q); if (si && hay) linea(p, q, 3.2f); hay = si; p[0] = q[0]; p[1] = q[1]; }
            }
            camino(c, atras, -1, TRAMO[t + 1], a); camino(c, atras, 1, TRAMO[t + 1], b);
            boolean hay = false;
            for (int i = 0; i <= 16; i++) { float f = i / 16f; boolean si = enPantalla(c, k, a[0] + (b[0] - a[0]) * f, a[1] + (b[1] - a[1]) * f, q); if (si && hay) linea(p, q, t == 0 ? 4.5f : 3); hay = si; p[0] = q[0]; p[1] = q[1]; }
            pintar(NADA, COLOR[t][0], COLOR[t][1], COLOR[t][2], .95f);
        }
    }

    /** Arcos de los sensores: rojo muy cerca, amarillo cerca, verde lejos. */
    private void radares(Calibracion c, float[] m) {
        for (int i = 0; i < 12; i++) {
            float d = auto.radar[i];
            if (d < 0 || d > 2) continue;
            boolean at = i >= 6;
            float s = at ? -1 : 1, cy = s * (c.largo / 2 - 1.15f), a0 = 24 + (5 - i % 6) * 22, a1 = a0 + 20.5f, r = 1.5f + d * .8f;
            vaciar();
            int ant0 = -1, ant1 = -1;
            for (int j = 0; j <= 6; j++) {
                double a = Math.toRadians(a0 + (a1 - a0) * j / 6);
                float x = (float) Math.cos(a), y = (float) Math.sin(a) * s;
                int p = pt(x * r, cy + y * r, .01f, .95f), q = pt(x * (r + .22f), cy + y * (r + .22f), .01f, .6f);
                if (j > 0) cara(ant0, ant1, q, p);
                ant0 = p; ant1 = q;
            }
            float[] k = COLOR[d < .4f ? 0 : d < .9f ? 1 : 2];
            mezclar(); pintar(m, k[0], k[1], k[2], .9f);
        }
    }

    // ======================= trazos sueltos =======================
    private void vaciar() { nv = ni = 0; }
    private int punto6(float x, float y, float z, float s, float t, float a) {
        if (nv + 6 > tv.length) tv = Arrays.copyOf(tv, tv.length * 2);
        tv[nv] = x; tv[nv + 1] = y; tv[nv + 2] = z; tv[nv + 3] = s; tv[nv + 4] = t; tv[nv + 5] = a; nv += 6;
        return nv / 6 - 1;
    }
    private int pt(float x, float y, float z, float a) { return punto6(x, y, z, 0, 0, a); }
    private void cara(int a, int b, int c, int d) {
        if (ni + 6 > ti.length) ti = Arrays.copyOf(ti, ti.length * 2);
        ti[ni] = a; ti[ni + 1] = b; ti[ni + 2] = c; ti[ni + 3] = a; ti[ni + 4] = c; ti[ni + 5] = d; ni += 6;
    }
    /** Franja en el piso, de `g` metros a cada lado. */
    private void tira(float x0, float y0, float x1, float y1, float g) {
        float dx = x1 - x0, dy = y1 - y0, l = (float) Math.hypot(dx, dy); if (l < 1e-5) return;
        float nx = -dy / l * g, ny = dx / l * g;
        cara(pt(x0 - nx, y0 - ny, .005f, 1), pt(x1 - nx, y1 - ny, .005f, 1), pt(x1 + nx, y1 + ny, .005f, 1), pt(x0 + nx, y0 + ny, .005f, 1));
    }
    /** Franja en la pantalla, de `g` píxeles de ancho. */
    private void linea(float[] a, float[] b, float g) {
        float dx = (b[0] - a[0]) * pw, dy = (b[1] - a[1]) * ph, l = (float) Math.hypot(dx, dy); if (l < 1e-3) return;
        float nx = -dy / l * g / pw, ny = dx / l * g / ph;
        cara(pt(a[0] - nx, a[1] - ny, 0, 1), pt(b[0] - nx, b[1] - ny, 0, 1), pt(b[0] + nx, b[1] + ny, 0, 1), pt(a[0] + nx, a[1] + ny, 0, 1));
    }
    private void rect(float x0, float y0, float x1, float y1, float s0, float t0, float s1, float t1, float a) {
        vaciar();
        cara(punto6(x0, y0, 0, s0, t0, a), punto6(x1, y0, 0, s1, t0, a), punto6(x1, y1, 0, s1, t1, a), punto6(x0, y1, 0, s0, t1, a));
    }
    private void enviar(Gl.Malla m) { if (ni == 0) return; m.subir(tv, nv, ti, ni); m.dibujar(); }
    private void mezclar() { GLES30.glDisable(GLES30.GL_DEPTH_TEST); GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA); }
    private void pintar(float[] m, float r, float g, float b, float a) {
        GLES30.glUseProgram(progL);
        GLES30.glUniformMatrix4fv(Gl.u(progL, "m"), 1, false, m, 0);
        GLES30.glUniform4f(Gl.u(progL, "c"), r, g, b, a);
        enviar(trazo);
    }
}
