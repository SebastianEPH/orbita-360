package pe.radio.orbita360;

import android.graphics.Bitmap;
import android.graphics.SurfaceTexture;
import android.opengl.GLES11Ext;
import android.opengl.GLES30;
import android.opengl.Matrix;
import android.os.SystemClock;
import android.util.Log;
import android.view.MotionEvent;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;


/**
 * Las cuatro cámaras unidas alrededor del carro. El lugar de cada punto del piso en la foto se calcula una sola vez, al cargar la
 * calibración; después, cada cuadro solo dibuja mallas ya listas.
 */
public final class Escena {
    /** Dónde se dibuja: una pantalla propia ({@link EscenaVista}) o el dibujo 3D del launcher. */
    public interface Lienzo { void pedir(); void encolar(Runnable r); }
    /** El carro que va en la escena. `pv`: proyección × vista en coordenadas del carro; `ojo`: desde dónde se mira, en esas mismas coordenadas. */
    public interface Coche { void nuevoContexto(); boolean mover(boolean[] puertas, boolean izq, boolean der, boolean emergencia, boolean reversa, float kmh, float ruedas, float dt, long t); void dibujar(float[] pv, float[] ojo, int x, int w, int h); }

    private static final float PLANO = 2.2f, LEJOS = 2.6f;
    private static final String VC = "#version 100\nprecision highp float;attribute vec3 p,q,r;uniform mat4 m,st;uniform float k;varying vec3 t;"
            + "void main(){vec3 l=mix(q,r,k);t=vec3((st*vec4(l.x,1.-l.y,0.,1.)).xy,l.z);gl_Position=m*vec4(p,1.);}";
    private static final String FC = "#version 100\n#extension GL_OES_EGL_image_external : require\nprecision mediump float;varying highp vec3 t;uniform samplerExternalOES s;uniform vec4 g;"
            + "void main(){gl_FragColor=vec4(texture2D(s,t.xy).rgb*g.rgb*mix(1.,t.z,g.a),t.z);}";
    private static final String VL = "#version 100\nprecision highp float;attribute vec3 p;attribute vec3 q;uniform mat4 m;varying float a;void main(){a=q.z;gl_Position=m*vec4(p,1.);}";
    private static final String FL = "#version 100\nprecision mediump float;varying float a;uniform vec4 c;void main(){gl_FragColor=vec4(c.rgb,c.a*a);}";
    /** Del carro (x adelante, y arriba, z derecha) al mundo (x derecha, y adelante, z arriba). */
    private static final float[] AL_MUNDO = {0, 1, 0, 0, 0, 0, 1, 0, 1, 0, 0, 0, 0, 0, 0, 1};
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
    // ---- cuando la imagen sale de videos guardados: uno por cámara, o uno solo con las cuatro apiladas ----
    private SurfaceTexture[] video;
    private int[] texVideo;
    private boolean[] llego;
    private final float[][] stVideo = new float[4][16];
    private volatile boolean hayCuadro;
    private volatile long ultimo;
    /**
     * Cómo leer la imagen de la cámara: tal cual está en la memoria, la primera fila arriba. NO usar SurfaceTexture.getTransformMatrix: trae el giro del sensor, que en esta radio es de 90°,
     * y las cuatro cámaras salían acostadas, estiradas y en orden inverso (pasó en el carro). La app original tampoco lo usa.
     */
    private final float[] st = {1, 0, 0, 0, 0, -1, 0, 0, 0, 0, 1, 0, 0, 1, 0, 1};
    private boolean giroAnotado;
    static volatile String giro = "";

    // ---- dibujo ----
    private final Lienzo lienzo;
    private final Coche carro;
    private int progC, progL, ancho = 1, alto = 1;
    private float aparece = 1;   // 0 = solo el carro sobre negro, 1 = las cámaras del todo
    private Gl.Malla[] tazon, centro, piso, solo, suelo;
    private Gl.Malla cielo;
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

    public Escena(Lienzo l, Coche c) { lienzo = l; carro = c; }

    private void requestRender() { lienzo.pedir(); }
    private void queueEvent(Runnable r) { lienzo.encolar(r); }
    int getHeight() { return alto; }

    // ======================= órdenes =======================
    void camara(SurfaceTexture t) { queueEvent(() -> { if (tex != t) { soltar(); tex = t; } ultimo = 0; nuevos = 0; vieja = hayCuadro = true; requestRender(); }); }
    private boolean vieja;   // el cuadro que quedó guardado de la vez anterior: se saca para dar paso a los nuevos, pero no se muestra
    /** Para reproducir: crea `n` entradas de video (4 o 1) y las entrega ya listas. Sin guías, que son del momento de manejar. */
    void videos(int n, java.util.function.Consumer<android.view.Surface[]> listas) {
        guiasDel = guiasTra = false;
        // se crean al dibujar el primer cuadro: antes todavía no existe dónde, y las cuatro quedarían con el mismo número
        alDibujar = () -> {
            texVideo = new int[n]; video = new SurfaceTexture[n]; llego = new boolean[n]; ultimo = 0;
            GLES30.glGenTextures(n, texVideo, 0);
            android.view.Surface[] s = new android.view.Surface[n];
            for (int i = 0; i < n; i++) {
                final int k = i;
                GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texVideo[i]);
                for (int q : new int[]{GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_TEXTURE_MAG_FILTER}) GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, q, GLES30.GL_LINEAR);
                for (int q : new int[]{GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_TEXTURE_WRAP_T}) GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, q, GLES30.GL_CLAMP_TO_EDGE);
                video[i] = new SurfaceTexture(texVideo[i]);
                video[i].setOnFrameAvailableListener(x -> queueEvent(() -> { if (llego != null && k < llego.length) { llego[k] = true; requestRender(); } }));
                s[i] = new android.view.Surface(video[i]);
            }
            listas.accept(s);
        };
        requestRender();
    }
    private volatile Runnable alDibujar;

    private void recibirVideos(long t) {
        boolean todos = true;
        for (int i = 0; i < video.length; i++) {
            if (llego[i]) { llego[i] = false; GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + 2 + i); video[i].updateTexImage(); video[i].getTransformMatrix(stVideo[i]); }
            todos &= video[i].getTimestamp() != 0;
        }
        if (todos) ultimo = t;
        if (video.length == 4 && todos) for (int k = 0; k < 4; k++) {
            // las mallas apuntan a la imagen apilada: aquí cada cámara es un video entero
            Matrix.setIdentityM(pasa, 0); pasa[5] = 4; pasa[13] = Calibracion.FRANJA[k] - 3;
            Matrix.multiplyMM(stCam[k], 0, stVideo[k], 0, pasa, 0);
        }
    }
    private final float[] pasa = new float[16];
    private final float[][] stCam = new float[4][16];

    // ---- cámaras de 1080p: llega una sola, entera ----
    private volatile boolean unas;
    private volatile int llega = -1;   // cuál es; -1 = se está cambiando y no se muestra nada
    private final float[] stUna = new float[16], pasaUna = new float[16];
    /** Tamaño de la imagen que llega, para sacar fotos. */
    volatile int anchoFoto = Calibracion.W, altoFoto = Calibracion.H * 4;
    void una(boolean si, int camara) { unas = si; llega = camara; requestRender(); }

    public boolean alaDerecha() { return aveDerecha; }
    /** Ya hay imagen de la cámara para mostrar. */
    public boolean conImagen() { return ultimo != 0; }
    /** La imagen ya se puede enseñar: los primeros cuadros de una cámara recién abierta suelen llegar oscuros. */
    public boolean asentada() { return nuevos >= 4 && (sitio == null || luz.tono >= 0); }
    private volatile int nuevos;
    void llegoCuadro() { hayCuadro = true; requestRender(); }
    void calibracion(final Calibracion c) {
        if (c == cal) return;
        cal = c;
        if (c == null) { requestRender(); return; }
        Thread t = new Thread(() -> { long a = SystemClock.uptimeMillis(); Gl.Hecha[][] m = mallas(c); Registro.anotar("unión de las cámaras calculada en " + (SystemClock.uptimeMillis() - a) + " ms"); if (cal == c) { hecha = m; deCual = c; requestRender(); } }, "union");
        t.setPriority(Thread.NORM_PRIORITY - 1);
        t.start();
    }
    private volatile Gl.Hecha[][] hecha;
    private volatile Calibracion deCual;
    void auto(Auto a) { auto = a; requestRender(); }
    void ver(int v, boolean completa) { ver(v, completa, false); }
    /** `gira`: da vueltas sola (solo la presentación al abrir). Si no, el carro se queda quieto y manda el dedo. */
    /**
     * El lugar en 3D alrededor del carro tal como se estaba viendo en el launcher: mismo ángulo, tamaño y sitio en la pantalla. Después manda el dedo.
     * `s`: rumbo (0 = de frente, 90 = lado izquierdo) y altura en grados, distancia, campo en grados y cuánto va corrido a la izquierda y hacia abajo.
     */
    void desde(float[] s) {
        if (sitio != s) { giro1 = 1; orbita = sube = 0; acerca = 1; luzNueva = true; }
        sitio = s; entera = gira = false; vista = Vistas.VUELTA; requestRender();
    }
    private volatile float[] sitio;
    private volatile boolean luzNueva;
    /** Cómo quedó el carro después de girarlo con el dedo, o null si se está viendo otra cosa. */
    public float[] sitioAhora() {
        float[] s = sitio;
        return s == null ? null : new float[]{s[0] + orbita, Math.max(SITIO_BAJO, Math.min(86, s[1] + sube)), s[2] * acerca, s[3], s[4], s[5]};
    }
    /** El mismo lugar, pero con el carro visto de atrás: los números de «atras» en Enfoque (launcher). */
    static float[] derecho(float[] s) { float[] r = s.clone(); r[0] = 180; r[1] = 17; r[2] = 8.2f; return r; }
    /** Gira el carro por el lado más corto hasta verlo de atrás, como avanzando. El dedo lo corta. */
    void enderezar() {
        queueEvent(() -> {
            float[] s = sitio;
            desdeGiro = new float[]{orbita, sube, acerca};
            hastaGiro = s == null ? new float[]{0, 0, 1} : new float[]{180 - s[0], 17 - s[1], 8.2f / s[2]};
            hastaGiro[0] = orbita + ((hastaGiro[0] - orbita) % 360 + 540) % 360 - 180;
            giro1 = 0; requestRender();
        });
    }
    private float[] desdeGiro, hastaGiro;
    private volatile float giro1 = 1;
    private static final float SITIO_BAJO = 4;
    /** Ya se puede mostrar el lugar en 3D con el carro: hay calibración y no se pidió ocultar el carro. */
    public boolean listaEn3D() { return deCual != null && deCual == cal && conCarro; }

    void ver(int v, boolean completa, boolean gira) { giro1 = 1; sitio = null; vista = v; entera = completa; this.gira = gira; orbita = sube = 0; acerca = 1; requestRender(); }
    /** Deja la vista 3D como si se hubiera girado con el dedo. */
    void girar(float grados, float altura, float cerca) { orbita = grados; sube = altura; acerca = cerca; requestRender(); }
    /** Cuánto se giró con el dedo: lo mismo que recibe {@link #girar}. */
    public float[] girada() { return new float[]{orbita, sube, acerca}; }
    private volatile boolean gira;
    private float acerca = 1, pinza;
    void ajustes(Ajuste a) {
        aveDerecha = a.si("ave_derecha"); espejo = a.si("espejo"); forma = a.num("forma_camara"); guiasDel = a.si("guias_del"); guiasTra = a.si("guias_tra"); invertir = a.si("guias_invertir"); regla = a.si("regla");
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
    }

    private void soltar() {
        if (tex != null && unida) try { tex.detachFromGLContext(); } catch (RuntimeException e) { amarrada = true; Log.w("Escena", "soltar", e); }
        unida = false; tex = null;
    }

    /** Con el dedo se gira alrededor del carro en las vistas 3D. */
    void arrastrar(MotionEvent e) {
        int a = e.getActionMasked();
        gira = false; giro1 = 1;
        if (e.getPointerCount() > 1) {   // dos dedos: acercar y alejar
            float d = (float) Math.hypot(e.getX(0) - e.getX(1), e.getY(0) - e.getY(1));
            if (a == MotionEvent.ACTION_MOVE && pinza > 0 && d > 0) { acerca = Math.max(.5f, Math.min(1.3f, acerca * pinza / d)); requestRender(); }
            pinza = a == MotionEvent.ACTION_POINTER_UP ? 0 : d; tx = Float.NaN;
            return;
        }
        pinza = 0;
        if (a == MotionEvent.ACTION_MOVE && !Float.isNaN(tx)) { orbita -= (e.getX() - tx) * .32f; sube += (e.getY() - ty) * .25f; requestRender(); }
        tx = e.getX(); ty = e.getY();
    }

    // ======================= OpenGL =======================
    /** El contexto de dibujo es nuevo: se sube todo otra vez. */
    public void nuevoContexto() {
        Gl.nuevoContexto();
        progC = Gl.programa(VC, FC); progL = Gl.programa(VL, FL);
        carro.nuevoContexto();
        int[] n = new int[1];
        GLES30.glGenTextures(1, n, 0); texId = n[0];
        if (unida) { amarrada = true; unida = false; tex = null; }
        fboLuz = 0; luzPedida = false; fboLejos = 0; lejosPedida = false;
        puesta = null; tazon = centro = piso = solo = suelo = null; cielo = null;
        Arrays.fill(rueda, null);
        preparar();
    }

    private void preparar() {
        Calibracion c = deCual; Gl.Hecha[][] m = hecha;
        if (c == null || m == null || c == puesta) return;
        boolean vivo = c.lejania != null;
        tazon = vivo ? subirDoble(m[0]) : subir(m[0]); pasoTazon = vivo ? 1 : 0; pasando = 0; tazonNuevo = null; centro = subir(m[1]); piso = subir(m[2]); solo = subir(m[3]); suelo = subir(m[4]);
        cielo = new Gl.Malla(); cielo.subir(m[5][0].v, m[5][0].nv, m[5][0].i, m[5][0].ni);
        puesta = c; lejos = null;
    }
    private static Gl.Malla[] subir(Gl.Hecha[] h) { Gl.Malla[] r = new Gl.Malla[4]; for (int k = 0; k < 4; k++) { r[k] = new Gl.Malla(); r[k].subir(h[k].v, h[k].nv, h[k].i, h[k].ni); } return r; }

    /** Antes de cada cuadro: recibe la imagen y mueve lo que se mueve. Devuelve si hay que seguir dibujando. */
    public boolean avanzar(long t) {
        float dt = antes == 0 || t - antes > 200 ? .016f : (t - antes) / 1000f;
        antes = t;
        Runnable x = alDibujar;
        if (x != null) { alDibujar = null; x.run(); }
        recibir(t);
        preparar();
        medirLuz(t);
        medirLejos(t, dt);
        Auto a = auto;
        return luz.mover(dt) | carro.mover(a.puerta, a.izquierda, a.derecha, a.emergencia, a.reversa(), a.velocidad, a.ruedas(), dt, t) | mover(dt);
    }

    /** Dibuja en lo que esté puesto como destino. */
    public void dibujar(int w, int h, float aparece) {
        ancho = w; alto = h; this.aparece = aparece;
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST);
        GLES30.glDisable(GLES30.GL_CULL_FACE);
        GLES30.glViewport(0, 0, w, h);
        GLES30.glClearColor(0, 0, 0, 1);
        GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT | GLES30.GL_DEPTH_BUFFER_BIT);
        GLES30.glEnable(GLES30.GL_SCISSOR_TEST);
        cajas = 0;
        repartir(puesta);
        dondeCarro = Arrays.copyOf(caja, cajas * 4);
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST);
        GLES30.glDisable(GLES30.GL_BLEND);
        GLES30.glViewport(0, 0, w, h);
    }

    private void recibir(long t) {
        if (video != null) { recibirVideos(t); return; }
        if (tex == null) return;
        try {
            if (!unida) {
                tex.attachToGLContext(texId);
                GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, texId);
                for (int k : new int[]{GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_TEXTURE_MAG_FILTER}) GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, k, GLES30.GL_LINEAR);
                for (int k : new int[]{GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_TEXTURE_WRAP_T}) GLES30.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, k, GLES30.GL_CLAMP_TO_EDGE);
                unida = true; vieja = hayCuadro = true;
            }
            if (hayCuadro) {
                hayCuadro = false;
                tex.updateTexImage();
                if (!giroAnotado && !vieja) {
                    giroAnotado = true;
                    float[] g = new float[16]; tex.getTransformMatrix(g);
                    giro = String.format(java.util.Locale.US, "%.2f %.2f / %.2f %.2f / %.2f %.2f", g[0], g[1], g[4], g[5], g[12], g[13]);
                    Registro.anotar("giro que Android pide para la imagen (no se aplica): " + giro);
                }
                if (!vieja && tex.getTimestamp() != 0) { ultimo = t; nuevos++; }
                vieja = false;
            }
        } catch (RuntimeException e) { if (!unida) { amarrada = true; tex = null; } Registro.falla("imagen de la cámara", e); }
        Foto f = pedida;
        if (f != null && ultimo != 0) { pedida = null; f.lista(copiar()); }
    }

    // ---- la luz del lugar: dos veces por segundo, sobre una copia de 32 × 32 ----
    private static final int LADO = 32;
    private final Luz luz = new Luz();
    private final int[] luzId = new int[3];
    private int fboLuz;
    private long luzT;
    private boolean luzPedida;

    private void medirLuz(long t) {
        if (sitio == null && !Vistas.tresD(vista) || video != null || ultimo == 0) return;
        if (luzNueva) { luzNueva = false; luz.olvidar(); luzPedida = false; luzT = 0; }
        if (luzPedida) {
            // se pide en un cuadro y se recoge después: pedirla y esperarla ahí mismo detendría a la tarjeta gráfica
            if (t - luzT < 80) return;
            luzPedida = false;
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, luzId[2]);
            java.nio.Buffer b = GLES30.glMapBufferRange(GLES30.GL_PIXEL_PACK_BUFFER, 0, LADO * LADO * 4, GLES30.GL_MAP_READ_BIT);
            byte[] q = new byte[LADO * LADO * 4];
            if (b instanceof ByteBuffer) { ((ByteBuffer) b).get(q); GLES30.glUnmapBuffer(GLES30.GL_PIXEL_PACK_BUFFER); }
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0);
            if (luz.medir(b == null ? 130 : Luz.delMedio(q))) Registro.anotar("luz de las cámaras " + luz.medida + ": fondo " + Luz.NOMBRE[luz.tono]);
            return;
        }
        if (t - luzT < 500 || nuevos < 3) return;
        luzT = t;
        if (fboLuz == 0) {
            int[] n = new int[1];
            GLES30.glGenTextures(1, luzId, 0); GLES30.glGenFramebuffers(1, n, 0); GLES30.glGenBuffers(1, luzId, 2); fboLuz = n[0];
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, luzId[0]);
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, LADO, LADO, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboLuz);
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, luzId[0], 0);
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, luzId[2]);
            GLES30.glBufferData(GLES30.GL_PIXEL_PACK_BUFFER, LADO * LADO * 4, null, GLES30.GL_STREAM_READ);
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboLuz);
        int[] vp = new int[4]; GLES30.glGetIntegerv(GLES30.GL_VIEWPORT, vp, 0);   // mientras se espera la imagen sigue dibujando el launcher, que no lo vuelve a poner
        GLES30.glViewport(0, 0, LADO, LADO);
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST); GLES30.glDisable(GLES30.GL_BLEND); GLES30.glDisable(GLES30.GL_DEPTH_TEST); GLES30.glDisable(GLES30.GL_CULL_FACE);
        rect(-1, -1, 1, 1, .1f, 0, .9f, 1, 1);   // las cuatro imágenes, sin los costados negros del lente
        float ap = aparece; aparece = 1;
        usarCamara(unas ? -1 : 0, NADA, 1, 0); enviar();
        aparece = ap;
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, luzId[2]);
        GLES30.glReadPixels(0, 0, LADO, LADO, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, 0);
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glViewport(vp[0], vp[1], vp[2], vp[3]);
        luzPedida = true;
    }

    // ---- a qué distancia está lo de cada esquina: una copia chica de la imagen cada tanto, y las cuentas en otro hilo ({@link Lejos}) ----
    private final int[] lejosId = new int[2];
    private int fboLejos;
    private long lejosT, lejosDicho;
    private boolean lejosPedida;
    private volatile boolean pensando;
    private volatile Lejos lejos;
    /** El tazón con las distancias nuevas, listo para subir. Se pasa de uno a otro de a poco: nunca se ve un salto. */
    private volatile Gl.Hecha[] tazonNuevo;
    private float pasoTazon, pasando;
    private static final java.util.concurrent.ExecutorService CUENTAS = java.util.concurrent.Executors.newSingleThreadExecutor(r -> { Thread t = new Thread(r, "lejos"); t.setDaemon(true); t.setPriority(Thread.NORM_PRIORITY - 2); return t; });

    private void medirLejos(long t, float dt) {
        if (pasoTazon < 1 && puesta != null && puesta.lejania != null) { pasoTazon = Math.min(1, pasoTazon + dt / .7f); requestRender(); }
        final Calibracion c = puesta;
        if (c == null || c.lejania == null || sitio == null && !Vistas.tresD(vista) || video != null || unas || ultimo == 0) { lejosPedida = false; return; }
        Gl.Hecha[] n = tazonNuevo;
        if (n != null && pasoTazon >= 1) { tazonNuevo = null; Gl.Malla[] v = tazon; tazon = subirDoble(n); pasoTazon = 0; for (Gl.Malla x : v) x.borrar(); }
        if (lejosPedida) {
            if (t - lejosT < 90) return;
            lejosPedida = false;
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, lejosId[1]);
            java.nio.Buffer b = GLES30.glMapBufferRange(GLES30.GL_PIXEL_PACK_BUFFER, 0, Lejos.W * Lejos.H * 4, GLES30.GL_MAP_READ_BIT);
            final byte[] q = b instanceof ByteBuffer ? new byte[Lejos.W * Lejos.H * 4] : null;
            if (q != null) { ((ByteBuffer) b).get(q); GLES30.glUnmapBuffer(GLES30.GL_PIXEL_PACK_BUFFER); }
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0);
            if (q != null) { pensando = true; CUENTAS.execute(() -> { try { pensar(c, q); } catch (RuntimeException e) { Registro.falla("distancias de la vista 3D", e); } finally { pensando = false; } }); }
            return;
        }
        if (pensando || tazonNuevo != null || t - lejosT < 500 || nuevos < 3) return;
        lejosT = t;
        if (fboLejos == 0) {
            int[] f = new int[1];
            GLES30.glGenTextures(1, lejosId, 0); GLES30.glGenFramebuffers(1, f, 0); GLES30.glGenBuffers(1, lejosId, 1); fboLejos = f[0];
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0);
            GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, lejosId[0]);
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RGBA8, Lejos.W, Lejos.H, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, null);
            GLES30.glTexParameteri(GLES30.GL_TEXTURE_2D, GLES30.GL_TEXTURE_MIN_FILTER, GLES30.GL_LINEAR);
            GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboLejos);
            GLES30.glFramebufferTexture2D(GLES30.GL_FRAMEBUFFER, GLES30.GL_COLOR_ATTACHMENT0, GLES30.GL_TEXTURE_2D, lejosId[0], 0);
            GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, lejosId[1]);
            GLES30.glBufferData(GLES30.GL_PIXEL_PACK_BUFFER, Lejos.W * Lejos.H * 4, null, GLES30.GL_STREAM_READ);
        }
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, fboLejos);
        int[] vp = new int[4]; GLES30.glGetIntegerv(GLES30.GL_VIEWPORT, vp, 0);
        GLES30.glViewport(0, 0, Lejos.W, Lejos.H);
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST); GLES30.glDisable(GLES30.GL_BLEND); GLES30.glDisable(GLES30.GL_DEPTH_TEST); GLES30.glDisable(GLES30.GL_CULL_FACE);
        rect(-1, -1, 1, 1, 0, 0, 1, 1, 1);   // de cabeza, como en copiar()
        float ap = aparece; aparece = 1; usarCamara(0, NADA, 1, 0); enviar(); aparece = ap;
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, lejosId[1]);
        GLES30.glReadPixels(0, 0, Lejos.W, Lejos.H, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, 0);
        GLES30.glBindBuffer(GLES30.GL_PIXEL_PACK_BUFFER, 0);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glViewport(vp[0], vp[1], vp[2], vp[3]);
        lejosPedida = true;
    }

    /** En el hilo de las cuentas. */
    private void pensar(Calibracion c, byte[] rgba) {
        Lejos l = lejos;
        if (l == null || l.c != c) { l = lejos = new Lejos(c); dibujado = l.inv.clone(); }
        byte[] g = new byte[Lejos.W * Lejos.H];
        for (int i = 0; i < g.length; i++) g[i] = rgba[i * 4 + 1];
        long a = SystemClock.uptimeMillis();
        l.mirar(g);
        float d = 0; for (int e = 0; e < 4; e++) d = Math.max(d, Math.abs(l.inv[e] - dibujado[e]));
        if (d < .004f) return;   // menos de medio grado: no se nota
        float[] n = l.inv.clone();
        Gl.Hecha[] x = tazon(c, lugares(c), dibujado, n);
        if (lejos != l) return;   // mientras tanto se puso otra calibración
        tazonNuevo = x; dibujado = n;
        if (a - lejosDicho > 20000) { lejosDicho = a; Registro.anotar(String.format(java.util.Locale.US, "vista 3D, metros por esquina: adelante %.0f y %.0f, atrás %.0f y %.0f · cuentas en %d ms", 1 / n[0], 1 / n[1], 1 / n[2], 1 / n[3], SystemClock.uptimeMillis() - a)); }
    }
    private float[] dibujado;

    /** Las cuatro cámaras apiladas, tal como llegan. */
    private Bitmap copiar() {
        int w = anchoFoto, h = altoFoto;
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
        float ap = aparece; aparece = 1;
        usarCamara(unas ? -1 : 0, NADA, 1, 0); enviar();
        aparece = ap;
        ByteBuffer b = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder());
        GLES30.glReadPixels(0, 0, w, h, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, b);
        GLES30.glBindFramebuffer(GLES30.GL_FRAMEBUFFER, 0);
        GLES30.glDeleteFramebuffers(1, n, 0); GLES30.glDeleteRenderbuffers(1, n, 1);
        Bitmap m = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        m.copyPixelsFromBuffer(b);
        return m;
    }

    // ======================= mallas =======================
    private static final float[] MEDIO = {45, 22};
    /** Cuánto pone cada cámara en un punto del piso: una sola en los costados y mezcla en las cuatro esquinas, donde diga la calibración. */
    private static void pesos(Calibracion c, float x, float y, float[] w) {
        float a = Math.abs(x) - c.ancho / 2, b = Math.abs(y) - c.largo / 2, f;
        boolean debajo = a <= 0 && b <= 0;
        if (!debajo && a <= 0) f = 1; else if (!debajo && b <= 0) f = 0;
        else { float[] u = debajo ? MEDIO : c.costura[(y >= 0 ? 0 : 2) + (x < 0 ? 0 : 1)]; float k = ((float) Math.toDegrees(debajo ? Math.atan2(-a, -b) : Math.atan2(b, a)) - u[0] + u[1] / 2) / u[1]; k = Math.max(0, Math.min(1, k)); f = k * k * (3 - 2 * k); }
        Arrays.fill(w, 0);
        w[y >= 0 ? Calibracion.DEL : Calibracion.TRA] = .004f + f;
        w[x < 0 ? Calibracion.IZQ : Calibracion.DER] = .004f + 1 - f;
    }

    /**
     * Fuera del contorno del carro, siempre la imagen real. Adentro ninguna cámara ve: se sostiene el último punto real del borde (lo tapa el carro y {@link #sombra}).
     * Nunca copiar ni reflejar el piso: un gato al lado del carro salía con dos caras.
     */
    private static void relleno(Calibracion c, int k, float x, float y, float[] m) {
        m[0] = x; m[1] = y;
        float bx = borde(c.ancho / 2, c.largo / 2, y), by = borde(c.largo / 2, c.ancho / 2, x);
        if (Math.abs(x) >= bx || Math.abs(y) >= by) return;
        if (k == Calibracion.DEL || k == Calibracion.TRA) m[1] = k == Calibracion.DEL ? by : -by;
        else m[0] = k == Calibracion.DER ? bx : -bx;
    }

    /** Radio de las esquinas del contorno: el carro no es un rectángulo y ahí las cámaras sí ven el piso. */
    private static final float ESQUINA = .38f;
    /** Hasta dónde llega el contorno del carro en un eje (`medio`), a la altura `v` del otro (`otro` = su medio). */
    private static float borde(float medio, float otro, float v) {
        float e = Math.abs(v) - (otro - ESQUINA);
        return e <= 0 ? medio : medio - ESQUINA + (float) Math.sqrt(Math.max(0, ESQUINA * ESQUINA - e * e));
    }

    /** Lo que nadie ve, debajo del carro: se oscurece de a poco desde el borde hacia adentro. */
    private void sombra(Calibracion c, float[] m, float d, float fuerza) {
        int arco = 10, n = 4 * (arco + 1), anillos = 5;
        int[][] a = new int[anillos + 1][n];
        vaciar();
        for (int j = 0; j <= anillos; j++) {
            float t = (float) j / anillos, r = ESQUINA - d * t;   // d < ESQUINA: cada anillo es el mismo contorno, más adentro
            for (int i = 0; i < n; i++) {
                int q = i / (arco + 1);
                double g = Math.PI / 2 * (q + (double) (i % (arco + 1)) / arco);
                float x = (c.ancho / 2 - ESQUINA) * (q == 0 || q == 3 ? 1 : -1), y = (c.largo / 2 - ESQUINA) * (q < 2 ? 1 : -1);
                a[j][i] = pt(x + r * (float) Math.cos(g), y + r * (float) Math.sin(g), 0, t * t * (3 - 2 * t));
            }
        }
        for (int j = 0; j < anillos; j++) for (int i = 0; i < n; i++) { int k = (i + 1) % n; cara(a[j][i], a[j][k], a[j + 1][k], a[j + 1][i]); }
        for (int i = 1, k = n - 2; i < k; i++, k--) cara(a[anillos][i - 1], a[anillos][i], a[anillos][k], a[anillos][k + 1]);
        mezclar(); pintar(m, .05f, .055f, .06f, fuerza);
    }

    private static Gl.Malla[] subirDoble(Gl.Hecha[] h) { Gl.Malla[] r = new Gl.Malla[4]; for (int k = 0; k < 4; k++) { r[k] = new Gl.Malla(); r[k].subir(h[k].v, h[k].nv, h[k].i, h[k].ni, true); } return r; }

    private static final int VUELTAS = 2 * (26 + 64) + 4 * 22, PASOS = 64;
    /** Los puntos del tazón: líneas que salen del contorno del carro; plano cerca y subiendo lejos. */
    private static float[] lugares(Calibracion c) {
        int lado = 26, arco = 22, largo = 64, vueltas = VUELTAS, pasos = PASOS;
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
        return xyz;
    }

    /** El tazón con las distancias de antes (`a`) y las nuevas (`b`) en cada punto: la tarjeta gráfica pasa de unas a otras. */
    private static Gl.Hecha[] tazon(Calibracion c, float[] xyz, float[] a, float[] b) {
        int nx = VUELTAS, ny = PASOS + 1, n = nx * ny;
        float[][] f = {fotos(c, xyz, n, a), a == b ? null : fotos(c, xyz, n, b)};
        if (f[1] == null) f[1] = f[0];
        Gl.Hecha[] m = new Gl.Hecha[4];
        int[] otro = new int[n], q = new int[4];
        for (int k = 0; k < 4; k++) {
            float[] v = new float[n * 9]; int[] ix = new int[n * 6]; int s = 0, t = 0;
            Arrays.fill(otro, -1);
            for (int j = 0; j < ny - 1; j++) for (int i = 0; i < nx; i++) {
                int i1 = (i + 1) % nx;
                q[0] = j * nx + i; q[1] = j * nx + i1; q[2] = q[0] + nx; q[3] = q[1] + nx;
                float ve = 0; for (int p : q) ve += f[0][(p * 4 + k) * 3 + 2] + f[1][(p * 4 + k) * 3 + 2];
                if (ve < .01f) continue;
                for (int p : q) if (otro[p] < 0) { otro[p] = s / 9; System.arraycopy(xyz, p * 3, v, s, 3); System.arraycopy(f[0], (p * 4 + k) * 3, v, s + 3, 3); System.arraycopy(f[1], (p * 4 + k) * 3, v, s + 6, 3); s += 9; }
                for (int p = 0; p < 6; p++) ix[t++] = otro[q[ORDEN[p]]];
            }
            m[k] = new Gl.Hecha(Arrays.copyOf(v, s), s, Arrays.copyOf(ix, t), t);
        }
        return m;
    }
    private static final int[] ORDEN = {0, 1, 2, 2, 1, 3};
    /** Para cada punto y cada cámara: lugar en la foto y cuánto pone. */
    private static float[] fotos(Calibracion c, float[] xyz, int n, float[] inv) {
        float[] r = new float[n * 12], w = new float[4], o = new float[3], l = new float[3];
        for (int i = 0; i < n; i++) {
            float x = xyz[i * 3], y = xyz[i * 3 + 1], z = xyz[i * 3 + 2], s = 0;
            pesos(c, x, y, w);
            if (z > 0) Calibracion.llevar(x, y, z, inv, l); else { l[0] = x; l[1] = y; l[2] = 0; }
            for (int k = 0; k < 4; k++) {
                if (w[k] == 0) continue;
                c.punto(k, l[0], l[1], l[2], o); w[k] *= o[2] * c.libre(k, o[0], o[1]); s += w[k];
                int p = (i * 4 + k) * 3; r[p] = Calibracion.s(o[0]); r[p + 1] = Calibracion.t(k, o[1]);
            }
            if (s > 0) for (int k = 0; k < 4; k++) r[(i * 4 + k) * 3 + 2] = w[k] / s;
        }
        return r;
    }
    private static float[] deFabrica(Calibracion c) { float[] r = new float[4]; for (int e = 0; e < 4; e++) r[e] = 1 / c.lejania[e]; return r; }

    private static Gl.Hecha[][] mallas(Calibracion c) {
        float[] xyz = lugares(c), inv = c.lejania == null ? null : deFabrica(c); float mx = c.ancho / 2, my = c.largo / 2; int vueltas = VUELTAS, pasos = PASOS;
        return new Gl.Hecha[][]{inv != null ? tazon(c, xyz, inv, inv) : porCamara(c, xyz, vueltas, pasos + 1, true, true), porCamara(c, reja(-mx, -my, mx, my, 40, 90), 40, 90, false, true),
                porCamara(c, reja(-3.4f, -5.9f, 3.4f, 5.9f, 86, 148), 86, 148, false, true), porCamara(c, reja(-4.2f, -6.4f, 4.2f, 6.4f, 106, 160), 106, 160, false, false),
                porCamara(c, reja(-8, -9.5f, 8, 9.5f, 100, 120), 100, 120, false, true), {cielo(c, xyz, vueltas, pasos + 1)}};
    }

    /** La parte del tazón que ninguna cámara alcanza a ver y su borde de arriba: se pinta del color del cielo, sin corte. */
    private static Gl.Hecha cielo(Calibracion c, float[] xyz, int nx, int ny) {
        float[] v = new float[nx * ny * 6], w = new float[4], o = new float[3], l = new float[3], inv = c.lejania == null ? null : deFabrica(c);
        for (int i = 0; i < nx * ny; i++) {
            float x = xyz[i * 3], y = xyz[i * 3 + 1], z = xyz[i * 3 + 2], s = 0;
            if (z > 0) { pesos(c, x, y, w); for (int k = 0; k < 4; k++) if (w[k] > 0) { if (inv == null) c.punto(k, x, y, z, o); else { Calibracion.llevar(x, y, z, inv, l); c.punto(k, l[0], l[1], l[2], o); } s = Math.max(s, o[2] * c.libre(k, o[0], o[1])); } } else s = 1;
            float b = Math.max(0, Math.min(1, (ny - 1 - i / nx) / 14f)), q = Math.min(b * b * (3 - 2 * b), Math.max(0, Math.min(1, (s - .1f) / .8f)));
            System.arraycopy(xyz, i * 3, v, i * 6, 3); v[i * 6 + 5] = 1 - q;
        }
        int[] ix = new int[nx * ny * 6]; int n = 0;
        for (int j = 0; j < ny - 1; j++) for (int i = 0; i < nx; i++) {
            int i1 = (i + 1) % nx, a = j * nx + i, b = j * nx + i1, e = a + nx, f = b + nx;
            if (v[a * 6 + 5] + v[b * 6 + 5] + v[e * 6 + 5] + v[f * 6 + 5] < .01f) continue;
            for (int p : new int[]{a, b, e, e, b, f}) ix[n++] = p;
        }
        return new Gl.Hecha(v, v.length, ix, n);
    }

    private static float[] reja(float x0, float y0, float x1, float y1, int nx, int ny) {
        float[] v = new float[nx * ny * 3];
        for (int j = 0; j < ny; j++) for (int i = 0; i < nx; i++) { v[(j * nx + i) * 3] = x0 + (x1 - x0) * i / (nx - 1); v[(j * nx + i) * 3 + 1] = y0 + (y1 - y0) * j / (ny - 1); }
        return v;
    }

    /** Una malla por cámara, solo con los pedazos que esa cámara muestra. */
    private static Gl.Hecha[] porCamara(Calibracion c, float[] xyz, int nx, int ny, boolean cierra, boolean mezcla) {
        Gl.Hecha[] m = new Gl.Hecha[4];
        float[] o = new float[3];
        int n = nx * ny;
        float[] foto = new float[n * 4 * 3], w = new float[4], lugar = new float[2];
        for (int i = 0; i < n; i++) {
            float x = xyz[i * 3], y = xyz[i * 3 + 1], z = xyz[i * 3 + 2], s = 0;
            if (mezcla) pesos(c, x, y, w); else Arrays.fill(w, 1);
            for (int k = 0; k < 4; k++) { if (mezcla) relleno(c, k, x, y, lugar); else { lugar[0] = x; lugar[1] = y; } c.punto(k, lugar[0], lugar[1], z, o); w[k] *= mezcla ? o[2] * c.libre(k, o[0], o[1]) : o[2]; s += w[k]; int p = (i * 4 + k) * 3; foto[p] = Calibracion.s(o[0]); foto[p + 1] = Calibracion.t(k, o[1]); foto[p + 2] = w[k]; }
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
            m[k] = new Gl.Hecha(Arrays.copyOf(v, a), a, Arrays.copyOf(ix, b), b);
        }
        return m;
    }

    // ======================= reparto de la pantalla =======================
    private void repartir(Calibracion c) {
        int v = vista, a = ancho / 3;
        if (v == Vistas.CUATRO) {
            for (int k = 0; k < 4; k++) {
                px = k % 2 * (ancho / 2); pw = ancho / 2 - 2; ph = alto / 2 - 2; int y = (1 - k / 2) * (alto / 2);
                GLES30.glViewport(px, y, pw, ph); GLES30.glScissor(px, y, pw, ph); cruda(null, k);
            }
            return;
        }
        if (c == null) { int k = v == Vistas.CAM_TRA || v == Vistas.SIN_CURVA_TRA ? Calibracion.TRA : v == Vistas.CAM_IZQ ? Calibracion.IZQ : v == Vistas.CAM_DER ? Calibracion.DER : Calibracion.DEL; panel(aveDerecha ? ancho - a : 0, a); arriba(false); ponerCarro(0, 0, 20); panel(aveDerecha ? 0 : a, ancho - a); cruda(null, k); return; }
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

    private int px, pw, ph;
    private void panel(int x, int w) { px = x; pw = w; ph = alto; GLES30.glViewport(x, 0, w, alto); GLES30.glScissor(x, 0, w, alto); }
    private void raya(int x) { GLES30.glScissor(x - 1, 0, 2, alto); GLES30.glClearColor(.16f * aparece, .18f * aparece, .2f * aparece, 1); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT); }

    private void usarCamara(int k, float[] m, float luz, float negro) {
        int id = video == null ? texId : texVideo[video.length == 4 ? k : 0];
        float[] st = video == null && unas && k >= 0 ? soloUna(k) : video == null ? this.st : video.length == 4 ? stCam[k] : stVideo[0];
        int pr = progC;
        GLES30.glUseProgram(pr);
        int lugar = video == null ? 0 : 2 + k;   // cada video en su propio lugar: turnarse uno solo mostraba siempre la misma cámara
        GLES30.glActiveTexture(GLES30.GL_TEXTURE0 + lugar);
        GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, id);
        GLES30.glUniform1i(Gl.u(pr, "s"), lugar);
        GLES30.glUniformMatrix4fv(Gl.u(pr, "m"), 1, false, m, 0);
        GLES30.glUniformMatrix4fv(Gl.u(pr, "st"), 1, false, st, 0);
        GLES30.glUniform4f(Gl.u(pr, "g"), luz * aparece, luz * aparece, luz * aparece, negro);
        GLES30.glUniform1f(Gl.u(pr, "k"), pasando);
    }

    /** Las cuentas apuntan a la imagen apilada: aquí la cámara `k` ocupa toda la imagen. */
    private float[] soloUna(int k) { Matrix.setIdentityM(pasaUna, 0); pasaUna[5] = 4; pasaUna[13] = Calibracion.FRANJA[k] - 3; Matrix.multiplyMM(stUna, 0, st, 0, pasaUna, 0); return stUna; }

    /** Adelante y atrás primero; los costados encima, con su parte de mezcla en las esquinas. */
    private void unir(Gl.Malla[] m, float[] pv) {
        if (m == null || ultimo == 0 || unas) return;
        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        GLES30.glDisable(GLES30.GL_BLEND);
        for (int k : new int[]{Calibracion.DEL, Calibracion.TRA, Calibracion.IZQ, Calibracion.DER}) {
            if (k == Calibracion.IZQ) { GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA); }
            usarCamara(k, pv, 1, 0); m[k].dibujar();
        }
    }

    // ---- desde arriba ----
    private void ave(Calibracion c, boolean girada) {
        arriba(girada);
        if (unas) { GLES30.glClearColor(.2f * aparece, .21f * aparece, .22f * aparece, 1); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT); radares(c, PV); ponerCarro(0, 0, 20); return; }   // sin las cuatro no hay piso que mostrar
        unir(piso, PV);
        sombra(c, PV, .35f, .8f);   // desde arriba el carro la tapa casi toda: suave, para que no se note un rectángulo negro
        radares(c, PV);
        guiasPiso(c, PV, .035f);
        ponerCarro(0, 0, 20);
    }

    private void arriba(boolean girada) {
        float h = girada ? 3.3f : 4.65f, w = h * pw / ph;
        if (girada) w = Math.min(w, 5.6f);
        Matrix.orthoM(P, 0, -w, w, -h, h, 1, 40);
        Matrix.setLookAtM(V, 0, 0, 0, 20, 0, 0, 0, girada ? -1 : 0, girada ? 0 : 1, 0);
        Matrix.multiplyMM(PV, 0, P, 0, V, 0);
    }

    /** Cuánto le cuesta a la tarjeta gráfica cada parte de la vista, en milésimas de segundo. Ensucia el cuadro: después hay que dibujarlo de nuevo. */
    public String medir(int w, int h) {
        Calibracion c = puesta;
        if (c == null || ultimo == 0) return null;
        ancho = w; alto = h; aparece = 1;
        StringBuilder s = new StringBuilder("tarjeta gráfica, ms por parte:");
        GLES30.glEnable(GLES30.GL_SCISSOR_TEST);
        espera();
        String[] n = {"nada", "piso unido", "guías del piso", "una cámara", "carro", "carro otra vez"};
        for (int i = 0; i < n.length; i++) {
            long a = System.nanoTime();
            for (int q = 0; q < 2; q++) {
                if (i != 3) { panel(0, w / 3); arriba(false); } else panel(w / 3, w - w / 3);
                GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT | GLES30.GL_DEPTH_BUFFER_BIT);
                if (i == 1) unir(piso, PV); else if (i == 2) guiasPiso(c, PV, .035f); else if (i == 3) cruda(c, Calibracion.DEL); else if (i >= 4) ponerCarro(0, 0, 20);
                espera();
            }
            s.append(' ').append(n[i]).append('=').append((System.nanoTime() - a) / 200000 / 10f);
        }
        GLES30.glDisable(GLES30.GL_SCISSOR_TEST);
        return s.toString();
    }
    private final ByteBuffer punto = ByteBuffer.allocateDirect(4);
    /** Espera a que la tarjeta termine de verdad: se le pide un punto de lo dibujado. */
    private void espera() { punto.clear(); GLES30.glReadPixels(ancho / 6, alto / 2, 1, 1, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, punto); GLES30.glFinish(); }

    private final float[] caja = new float[12], esquina = new float[4], punta = new float[4];
    private int cajas;
    private volatile float[] dondeCarro = new float[0];
    /** ¿Ahí está dibujado el carro? `x`, `y`: de 0 a 1, desde arriba a la izquierda. */
    boolean enCarro(float x, float y) {
        float[] c = dondeCarro;
        for (int i = 0; i + 3 < c.length; i += 4) if (x >= c[i] && x <= c[i + 2] && y >= c[i + 1] && y <= c[i + 3]) return true;
        return false;
    }

    private final float[] pvCarro = new float[16], ojoCarro = new float[3];
    private void ponerCarro(float x, float y, float z) {
        if (!conCarro) return;
        // dónde queda el carro en la pantalla, para saber si lo tocaron
        float x0 = 9, y0 = 9, x1 = -9, y1 = -9;
        for (int i = 0; i < 8; i++) {
            esquina[0] = (i & 1) == 0 ? -.95f : .95f; esquina[1] = (i & 2) == 0 ? -2.6f : 2.35f; esquina[2] = (i & 4) == 0 ? 0 : 1.7f; esquina[3] = 1;
            Matrix.multiplyMV(punta, 0, PV, 0, esquina, 0);
            if (punta[3] <= 0) continue;
            float a = punta[0] / punta[3], b = punta[1] / punta[3];
            x0 = Math.min(x0, a); x1 = Math.max(x1, a); y0 = Math.min(y0, b); y1 = Math.max(y1, b);
        }
        if (x1 > x0 && cajas < 3) { int k = cajas++ * 4; caja[k] = (px + (x0 + 1) / 2 * pw) / ancho; caja[k + 1] = (1 - y1) / 2; caja[k + 2] = (px + (x1 + 1) / 2 * pw) / ancho; caja[k + 3] = (1 - y0) / 2; }
        Matrix.multiplyMM(pvCarro, 0, PV, 0, AL_MUNDO, 0);
        ojoCarro[0] = y; ojoCarro[1] = z; ojoCarro[2] = x;
        carro.dibujar(pvCarro, ojoCarro, px, pw, ph);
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
        if (giro1 < 1) {
            float q = giro1 = Math.min(1, giro1 + dt / 1.4f); q = q * q * (3 - 2 * q);
            orbita = desdeGiro[0] + (hastaGiro[0] - desdeGiro[0]) * q; sube = desdeGiro[1] + (hastaGiro[1] - desdeGiro[1]) * q; acerca = desdeGiro[2] + (hastaGiro[2] - desdeGiro[2]) * q;
            requestRender();
        }
        if (gira) girando += dt * 24;
        if (viaje < 1) viaje = Math.min(1, viaje + dt / .7f);
        float k = 1 - (1 - viaje) * (1 - viaje) * (1 - viaje);
        for (int i = 0; i < 3; i++) { ojo[i] = ojo0[i] + (ojo1[i] - ojo0[i]) * k; mira[i] = mira0[i] + (mira1[i] - mira0[i]) * k; }
        return gira || viaje < 1 || giro1 < 1;
    }

    /** La misma cuenta que Carro3D.camara, llevada a los ejes de aquí: así el carro no se mueve ni un punto al pasar del launcher a la cámara. */
    private void enSitio(Calibracion c, float[] s) {
        sube = Math.max(SITIO_BAJO - s[1], Math.min(86 - s[1], sube));
        float[] q = {s[0] + orbita, s[1] + sube, s[2] * acerca};
        double a = Math.toRadians(q[0]), e = Math.toRadians(q[1]);
        float x = (float) (-Math.sin(a) * Math.cos(e) * q[2]), y = (float) (Math.cos(a) * Math.cos(e) * q[2]) - .02f, z = Math.max(.12f, (float) Math.sin(e) * q[2] + .72f);
        float al = (float) Math.tan(Math.toRadians(s[3] / 2)), an = al * pw / ph, cx = an * 2 * s[4], cy = -al * 2 * s[5];
        Matrix.frustumM(P, 0, -an + cx, an + cx, -al - cy, al - cy, 1, 130);
        Matrix.setLookAtM(V, 0, x, y, z, 0, -.02f, .72f, 0, 0, 1);
        Matrix.multiplyMM(PV, 0, P, 0, V, 0);
        GLES30.glClearColor(luz.gris, luz.gris, luz.gris, 1); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
        unir(suelo, PV);   // se mira desde más lejos que en la vista 3D: el piso sigue hasta quien mira
        alrededor(c, x, y, z);
    }

    private void tresD(Calibracion c) {
        float[] s = sitio;
        if (s != null) { enSitio(c, s); return; }
        double a = Math.toRadians(orbita + girando), cs = Math.cos(a), sn = Math.sin(a);
        float x = (float) (ojo[0] * cs - ojo[1] * sn), y = (float) (ojo[0] * sn + ojo[1] * cs), z;
        float mx = (float) (mira[0] * cs - mira[1] * sn), my = (float) (mira[0] * sn + mira[1] * cs);
        // alrededor del punto que se mira, a la misma distancia: de casi a ras del piso hasta justo encima
        float dx = x - mx, dy = y - my, dz = ojo[2] - mira[2], pl = (float) Math.hypot(dx, dy), R = (float) Math.hypot(pl, dz);
        float base = (float) Math.toDegrees(Math.atan2(dz, pl));
        sube = Math.max(6 - base, Math.min(86 - base, sube));
        double el = Math.toRadians(base + sube); R *= acerca;
        x = mx + dx / pl * R * (float) Math.cos(el); y = my + dy / pl * R * (float) Math.cos(el); z = mira[2] + R * (float) Math.sin(el);
        float n = .3f, h = (float) Math.tan(Math.toRadians(25)) * n, w = h * pw / ph;
        if (pw > ph * 1.3f) { h *= .86f; w *= .86f; }
        Matrix.frustumM(P, 0, -w, w, -h, h, n, 50);
        Matrix.setLookAtM(V, 0, x, y, z, mx, my, mira[2], 0, 0, 1);
        Matrix.multiplyMM(PV, 0, P, 0, V, 0);
        if (luz.tono >= 0) { GLES30.glClearColor(luz.gris * aparece, luz.gris * aparece, luz.gris * aparece, 1); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT); }
        unir(centro, PV);
        alrededor(c, x, y, z);
    }

    private void alrededor(Calibracion c, float x, float y, float z) {
        sombra(c, PV, .08f, .96f);
        // la pared del tazón que queda entre quien mira y el carro se ve por afuera: no se dibuja, para que no tape lo de adentro
        GLES30.glEnable(GLES30.GL_CULL_FACE); GLES30.glCullFace(GLES30.GL_BACK); GLES30.glFrontFace(GLES30.GL_CW);
        pasando = pasoTazon; unir(tazon, PV); pasando = 0;
        if (cielo != null && luz.tono >= 0) {
            mezclar(); GLES30.glUseProgram(progL);
            GLES30.glUniformMatrix4fv(Gl.u(progL, "m"), 1, false, PV, 0); GLES30.glUniform4f(Gl.u(progL, "c"), luz.gris, luz.gris, luz.gris, 1);
            cielo.dibujar();
        }
        GLES30.glFrontFace(GLES30.GL_CCW); GLES30.glDisable(GLES30.GL_CULL_FACE);
        radares(c, PV);
        guiasPiso(c, PV, .03f);
        ponerCarro(x, y, z);
    }

    // ---- una sola cámara ----
    private float[] f3 = new float[3], r3 = new float[3], u3 = new float[3];
    private float tanH, tanV, recX0, recY0, recX1, recY1;
    private boolean alReves;
    private volatile int forma;   // 0 llena el recuadro (así la muestra la app de fábrica: la imagen entera, estirada a lo alto), 1 en 4:3, 2 en 16:9, 3 recortada a los lados
    private int modoMapa;   // 1 foto directa, 2 sin curva

    /** La foto de la cámara como llega. La de atrás va como en un espejo. */
    private void cruda(Calibracion c, int k) {
        if (ultimo == 0 || unas && k != llega) return;
        boolean lado = k == Calibracion.IZQ || k == Calibracion.DER;
        alReves = k == Calibracion.TRA && espejo;
        recX0 = 24; recX1 = Calibracion.W - 24; recY0 = 6; recY1 = Calibracion.H - 6;
        float e = 1, ex = 1;   // parte del alto y del ancho del recuadro que ocupa la foto
        float asp = (float) pw / ph, w = recX1 - recX0, h = recY1 - recY0;
        // sin aplastar: se recorta lo que no entra, repartiendo la diferencia entre recortar y estirar un poco
        float quiero = h * asp * (lado ? 1.12f : 1.28f);
        if (forma == 1 || forma == 2) {   // entera y con esa forma; lo que sobra del recuadro queda negro
            float f = forma == 1 ? 4 / 3f : 16 / 9f, mx = (recX0 + recX1) / 2, my = (recY0 + recY1) / 2;
            if (asp > f) ex = f / asp; else e = asp / f;
            recX0 = mx - w / 2 / ex; recX1 = mx + w / 2 / ex; recY0 = my - h / 2 / e; recY1 = my + h / 2 / e;
        } else if (forma == 3 && quiero < w) { float x = c == null ? Calibracion.W / 2f : c.centro[k][0]; x = Math.max(recX0 + quiero / 2, Math.min(recX1 - quiero / 2, x)); recX0 = x - quiero / 2; recX1 = x + quiero / 2; }
        float x0 = Math.max(24, recX0), x1 = Math.min(Calibracion.W - 24, recX1);
        rect(-ex, e, ex, -e, Calibracion.s(alReves ? x1 : x0), Calibracion.t(k, Math.max(6, recY0)), Calibracion.s(alReves ? x0 : x1), Calibracion.t(k, Math.min(Calibracion.H - 6, recY1)), 1);
        GLES30.glDisable(GLES30.GL_BLEND); GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        usarCamara(k, NADA, 1, 0); enviar();
        modoMapa = 1;
        if (c != null && !lado && !unas) guiasCamara(c, k);   // la calibración es de las cámaras de 720p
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
        usarCamara(k, NADA, 1, 1); enviar();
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
        if (solo != null && ultimo != 0) { GLES30.glDisable(GLES30.GL_BLEND); GLES30.glDisable(GLES30.GL_DEPTH_TEST); usarCamara(k, PV, 1, 1); solo[k].dibujar(); }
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
        g *= ancho / 1280f;
        float nx = -dy / l * g / pw, ny = dx / l * g / ph;
        cara(pt(a[0] - nx, a[1] - ny, 0, 1), pt(b[0] - nx, b[1] - ny, 0, 1), pt(b[0] + nx, b[1] + ny, 0, 1), pt(a[0] + nx, a[1] + ny, 0, 1));
    }
    private void rect(float x0, float y0, float x1, float y1, float s0, float t0, float s1, float t1, float a) {
        vaciar();
        cara(punto6(x0, y0, 0, s0, t0, a), punto6(x1, y0, 0, s1, t0, a), punto6(x1, y1, 0, s1, t1, a), punto6(x0, y1, 0, s0, t1, a));
    }
    private final Gl.Malla[] rueda = new Gl.Malla[96];
    private int turno;
    /** Cada trazo va en un espacio distinto: reescribir uno que la tarjeta gráfica todavía está usando la obliga a cortar el cuadro y empezar de nuevo. */
    private void enviar() {
        if (ni == 0) return;
        turno = (turno + 1) % rueda.length;
        if (rueda[turno] == null) rueda[turno] = new Gl.Malla();
        rueda[turno].subir(tv, nv, ti, ni); rueda[turno].dibujar();
    }
    private void mezclar() { GLES30.glDisable(GLES30.GL_DEPTH_TEST); GLES30.glEnable(GLES30.GL_BLEND); GLES30.glBlendFunc(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA); }
    private void pintar(float[] m, float r, float g, float b, float a) {
        GLES30.glUseProgram(progL);
        GLES30.glUniformMatrix4fv(Gl.u(progL, "m"), 1, false, m, 0);
        GLES30.glUniform4f(Gl.u(progL, "c"), r, g, b, a * aparece);
        enviar();
    }
}
