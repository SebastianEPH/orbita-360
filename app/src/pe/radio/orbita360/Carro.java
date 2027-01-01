package pe.radio.orbita360;

import android.content.Context;
import android.opengl.GLES30;
import android.opengl.Matrix;
import android.util.Log;

import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** El carro en 3D (assets/carro.bin, el mismo archivo que usa Órbita Lite), dibujado dentro de la escena de las cámaras. */
final class Carro {
    private static final int BAJA = 0, ALTA = 1, DIA = 2, POSICION = 3, NIEBLA = 4, GIRO_I = 5, GIRO_D = 6, COLA = 7, FRENO = 8, REVERSA = 9, TERCERA = 10, LUCES = 14;
    /** Coordenadas del carro (x adelante, y arriba, z derecha) a las del mundo (x derecha, y adelante, z arriba). */
    private static final float[] AL_MUNDO = {0, 1, 0, 0, 0, 0, 1, 0, 1, 0, 0, 0, 0, 0, 0, 1};

    private final Context ctx;
    private final Runnable listo;
    private final float[] abre = new float[5], brillo = new float[LUCES], quiere = new float[LUCES];
    private float guia, giroRueda, tenue = 1, az, el;
    private volatile Datos datos;
    private boolean subido;
    private int prog, vbo, ibo, texSombra, texCubo, vao;
    private final float[] PV = new float[16], M = new float[16], MVP = new float[16], ojo = new float[3], emis = new float[64 * 3];

    Carro(Context c, Runnable listo) { ctx = c.getApplicationContext(); this.listo = listo; new Thread(this::cargar, "carro").start(); }

    /** `grupos`: nodo, capa (1 = transparente), cuántos índices y desde qué ángulos se ve (96 bits); `ruedas`: lo mismo para cada rueda. */
    private static final class Datos { int verts, mats, niveles, sw, sh, grupos; int[] g, ruedas = new int[12];
        /** Del modelo: bisagras de puertas y maletera (x, y, z, eje, grados), ejes de las ruedas, radio y brazo de la repuesto (x, z, grados). */
        final float[][] bisagra = new float[5][5], eje = new float[4][3]; float[][] destellos, placas; final float[] brazo = new float[3]; float radio; float[] m; ByteBuffer sombra, cubo, v, i; }

    private void cargar() {
        try {
            InputStream in = ctx.getAssets().open("carro.bin");
            ByteBuffer cab = leer(in, 20 * 4);
            if (cab.getInt() != 0x4f524235) throw new IllegalStateException("carro.bin no corresponde");
            Datos d = new Datos();
            d.verts = cab.getInt(); int idx = cab.getInt(); d.mats = cab.getInt(); d.niveles = cab.getInt(); d.sw = cab.getInt(); d.sh = cab.getInt();
            d.grupos = cab.getInt();
            for (int i = 0; i < 12; i++) d.ruedas[i] = cab.getInt();
            d.g = new int[d.grupos * 6];
            leer(in, d.g.length * 4).asIntBuffer().get(d.g);
            java.nio.FloatBuffer mv = leer(in, 42 * 4).asFloatBuffer();
            for (float[] x : d.bisagra) mv.get(x);
            for (float[] x : d.eje) mv.get(x);
            d.radio = mv.get();
            mv.get(d.brazo);
            d.destellos = new float[(int) mv.get()][9];
            mv = leer(in, d.destellos.length * 9 * 4).asFloatBuffer();
            for (float[] x : d.destellos) mv.get(x);
            d.placas = new float[(int) leer(in, 4).getFloat()][10];
            mv = leer(in, d.placas.length * 40).asFloatBuffer();
            for (float[] x : d.placas) mv.get(x);
            d.m = new float[d.mats * 12];
            leer(in, d.m.length * 4).asFloatBuffer().get(d.m);
            d.sombra = leer(in, d.sw * d.sh * 2);
            int n = 0;
            for (int l = 0; l < d.niveles; l++) n += 6 * (128 >> l) * (128 >> l) * 4;
            d.cubo = leer(in, n);
            d.v = leer(in, d.verts * 16);
            d.i = leer(in, idx * 4);
            in.close();
            datos = d;
            listo.run();
        } catch (Exception e) { Log.e("Carro", "No se pudo leer el carro", e); }
    }

    private static ByteBuffer leer(InputStream in, int n) throws java.io.IOException {
        ByteBuffer b = ByteBuffer.allocateDirect(n).order(ByteOrder.nativeOrder());
        byte[] t = new byte[65536];
        while (b.hasRemaining()) { int k = in.read(t, 0, Math.min(t.length, b.remaining())); if (k < 0) throw new java.io.EOFException(); b.put(t, 0, k); }
        b.flip();
        return b;
    }

    private static final String LUZ = "vec3 tono(vec3 c){c*=1./.6;c=mat3(.59719,.076,.0284,.35458,.90834,.13383,.04823,.01566,.83777)*c;c=(c*(c+.0245786)-.000090537)/(c*(.983729*c+.4329510)+.238081);"
            + "c=clamp(mat3(1.60475,-.10208,-.00327,-.53108,1.10813,-.07276,-.07367,-.00605,1.07602)*c,0.,1.);return mix(c*12.92,1.055*pow(c,vec3(1./2.4))-.055,step(.0031308,c));}\n";

    private static final String VS = "#version 300 es\nprecision highp float;layout(location=0) in vec4 a;layout(location=1) in vec4 b;uniform mat4 mvp,m;uniform vec4 A[64],B[64];uniform vec3 E[64];uniform vec4 alarma;"
            + "out vec3 n,w,e;flat out vec4 c,d;out float o;void main(){vec3 p=a.xyz*(3./32767.);w=(m*vec4(p,1.)).xyz;n=mat3(m)*b.xyz;float ton=floor((a.w+.5)/64.);int i=int(a.w+.5-ton*64.);c=A[i];c.rgb*=ton/255.;d=B[i];e=E[i];"
            + "if(d.w>.5&&d.w<1.5&&alarma.a>0.){c.rgb=mix(c.rgb,vec3(.686,.032,.025),alarma.a);c.a*=1.-alarma.a;e+=vec3(.22,.005,.002)*alarma.a;}o=b.w;gl_Position=mvp*vec4(p,1.);}";
    private static final String FS = "#version 300 es\nprecision highp float;in vec3 n,w,e;flat in vec4 c,d;in float o;uniform vec3 ojo;uniform samplerCube cubo;uniform float amb;out vec4 f;\n" + LUZ
            + "vec3 env(vec3 r,float l){vec3 s=textureLod(cubo,r,l).rgb;return s*s*8.;}\n"
            + "vec3 sol(vec3 N,vec3 V,vec3 L,vec3 F,float a2){vec3 H=normalize(L+V);float h=max(dot(N,H),0.),l=max(dot(N,L),0.),v=max(dot(N,V),.05),k=h*h*(a2-1.)+1.;return F*(a2/(3.1416*k*k)*l*.25/max(mix(l*v,1.,.35),.05));}\n"
            + "void main(){vec3 N=normalize(n),V=normalize(ojo-w),al=c.rgb;float met=c.a,rug=max(d.x,.05),ao=clamp(o*.84+.16,0.,1.),bar=d.y;"
            + "if(!gl_FrontFacing){N=-N;if(d.w<1.5&&d.z>.99){al=vec3(.0075,.0091,.0103);met=0.;rug=.95;bar=0.;ao*=.6;}}"
            + "float nv=clamp(dot(N,V),.001,1.);vec3 R=reflect(-V,N),L1=vec3(.28,.874,.396),L2=vec3(-.811,.351,-.473);float s1=smoothstep(.12,.55,ao),so=clamp(ao*1.3+.02,0.,1.);"
            + "vec3 F0=mix(vec3(.04),al,met);vec4 r=rug*vec4(-1.,-.0275,-.572,.022)+vec4(1.,.0425,1.04,-.04);float q=min(r.x*r.x,exp2(-9.28*nv))*r.x+r.y;vec2 ab=vec2(-1.04,1.04)*q+r.zw;"
            + "vec3 dn=fwidth(N);rug=min(1.,sqrt(rug*rug+min(.12,dot(dn,dn)*.35)));float a2=rug*rug*rug*rug;if(d.w>3.5)so*=.55;else if(d.w>2.5)so*=.12;float ext=d.w>.5&&d.w<1.5?1.35:1.;vec3 dif=al*(1.-met)*ext*(env(N,6.)*ao*amb*mix(1.,1.25,step(1.1,ext))+(mix(1.5,1.9,step(1.1,ext))*max(dot(N,L1),0.)*s1+1.35*max(dot(N,L2),0.)*mix(.3,1.,s1))/3.1416);"
            + "vec3 esp=env(R,min(rug*5.,5.))*(F0*ab.x+ab.y)*so*amb+sol(N,V,L1,F0,a2)*(d.w>2.5?.25:1.9)*s1;vec3 x=dif+esp;"
            + "if(bar>.5){float k=.04+.96*pow(1.-nv,5.);x=x*(1.-k)+env(R,1.1)*k*so*amb+sol(N,V,L1,vec3(.04),.0001)*.4*s1;}"
            + "x+=e;float al2=d.z;if(al2<.99){float g=dot(env(R,.1),vec3(.33))*(.04+.96*pow(1.-nv,5.));al2=clamp(al2+g*.35,0.,1.);}f=vec4(tono(x),al2);}";
    /** El contexto de dibujo es nuevo: hay que volver a subir todo. */
    void nuevoContexto() { prog = Gl.programa(VS, FS); subido = false; }

    private void subir(Datos d) {
        int[] n = new int[2];
        GLES30.glGenVertexArrays(1, n, 0); vao = n[0];
        GLES30.glBindVertexArray(vao);
        GLES30.glGenBuffers(2, n, 0); vbo = n[0]; ibo = n[1];
        GLES30.glBindBuffer(GLES30.GL_ARRAY_BUFFER, vbo);
        GLES30.glBufferData(GLES30.GL_ARRAY_BUFFER, d.v.limit(), d.v, GLES30.GL_STATIC_DRAW);
        GLES30.glBindBuffer(GLES30.GL_ELEMENT_ARRAY_BUFFER, ibo);
        GLES30.glBufferData(GLES30.GL_ELEMENT_ARRAY_BUFFER, d.i.limit(), d.i, GLES30.GL_STATIC_DRAW);
        GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 4, GLES30.GL_SHORT, false, 16, 0);
        GLES30.glEnableVertexAttribArray(1); GLES30.glVertexAttribPointer(1, 4, GLES30.GL_SHORT, true, 16, 8);
        GLES30.glBindVertexArray(0);
        GLES30.glPixelStorei(GLES30.GL_UNPACK_ALIGNMENT, 1);
        GLES30.glGenTextures(2, n, 0); texSombra = n[0]; texCubo = n[1];
        GLES30.glBindTexture(GLES30.GL_TEXTURE_2D, texSombra);
        GLES30.glTexImage2D(GLES30.GL_TEXTURE_2D, 0, GLES30.GL_RG8, d.sw, d.sh, 0, GLES30.GL_RG, GLES30.GL_UNSIGNED_BYTE, d.sombra);
        param(GLES30.GL_TEXTURE_2D, GLES30.GL_LINEAR);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, texCubo);
        int p = 0;
        for (int l = 0; l < d.niveles; l++) for (int c = 0; c < 6; c++) {
            int t = 128 >> l;
            d.cubo.position(p); p += t * t * 4;
            GLES30.glTexImage2D(GLES30.GL_TEXTURE_CUBE_MAP_POSITIVE_X + c, l, GLES30.GL_RGBA8, t, t, 0, GLES30.GL_RGBA, GLES30.GL_UNSIGNED_BYTE, d.cubo);
        }
        param(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_LINEAR_MIPMAP_LINEAR);
        GLES30.glTexParameteri(GLES30.GL_TEXTURE_CUBE_MAP, GLES30.GL_TEXTURE_MAX_LEVEL, d.niveles - 1);
        float[] a = new float[256], b = new float[256];
        for (int i = 0; i < d.mats; i++) { System.arraycopy(d.m, i * 12, a, i * 4, 4); System.arraycopy(d.m, i * 12 + 4, b, i * 4, 4); }
        GLES30.glUseProgram(prog);
        GLES30.glUniform4fv(Gl.u(prog, "A"), 64, a, 0);
        GLES30.glUniform4fv(Gl.u(prog, "B"), 64, b, 0);
        GLES30.glUniform1i(Gl.u(prog, "cubo"), 1);
        subido = true;
    }

    private static void param(int t, int min) {
        GLES30.glTexParameteri(t, GLES30.GL_TEXTURE_MIN_FILTER, min);
        GLES30.glTexParameteri(t, GLES30.GL_TEXTURE_MAG_FILTER, GLES30.GL_LINEAR);
        GLES30.glTexParameteri(t, GLES30.GL_TEXTURE_WRAP_S, GLES30.GL_CLAMP_TO_EDGE);
        GLES30.glTexParameteri(t, GLES30.GL_TEXTURE_WRAP_T, GLES30.GL_CLAMP_TO_EDGE);
    }

    private static float hacia(float de, float a, float dt, float v) { float d = a - de; return Math.abs(d) < 0.003f ? a : de + d * (1 - (float) Math.exp(-dt * v)); }

    /** Avanza puertas, luces y ruedas. Devuelve si algo se sigue moviendo. */
    boolean mover(Auto a, float dt, long t) {
        boolean s = false, prende = t % 720 < 380, r = a.reversa();
        for (int i = 0; i < 5; i++) { float q = a.puerta[i] ? 1 : 0; if (abre[i] != q) { abre[i] = hacia(abre[i], q, dt, 8); s = true; } }
        quiere[GIRO_I] = (a.izquierda || a.emergencia) && prende ? 1 : 0;
        quiere[GIRO_D] = (a.derecha || a.emergencia) && prende ? 1 : 0;
        quiere[REVERSA] = r ? 1 : 0; quiere[FRENO] = quiere[TERCERA] = r && a.velocidad == 0 ? 1 : 0; quiere[DIA] = 1;
        s |= a.izquierda || a.derecha || a.emergencia;
        for (int i = 0; i < LUCES; i++) if (brillo[i] != quiere[i]) { brillo[i] = hacia(brillo[i], quiere[i], dt, 22); s = true; }
        float g = a.ruedas();
        if (guia != g) { guia = hacia(guia, g, dt, 10); s = true; }
        if (a.velocidad > 0) { giroRueda = (giroRueda - (float) Math.toDegrees((r ? -1 : 1) * a.velocidad / 3.6f * dt / 0.37f)) % 360; s = true; }
        return s;
    }

    /** `pvMundo`: proyección × vista de la escena; `ox, oy, oz`: el ojo en el mundo. */
    void dibujar(float[] pvMundo, float ox, float oy, float oz) {
        Datos d = datos;
        if (d == null || prog == 0) return;
        if (!subido) subir(d);
        Matrix.multiplyMM(PV, 0, pvMundo, 0, AL_MUNDO, 0);
        ojo[0] = oy; ojo[1] = oz; ojo[2] = ox;
        az = (float) Math.toDegrees(Math.atan2(-ojo[2], ojo[0]));
        el = (float) Math.toDegrees(Math.atan2(ojo[1] - 0.72f, Math.hypot(ojo[0], ojo[2])));
        GLES30.glEnable(GLES30.GL_DEPTH_TEST);
        GLES30.glDepthFunc(GLES30.GL_LEQUAL);
        GLES30.glDisable(GLES30.GL_BLEND);
        preparar(d);
        capa(d, 0);
        GLES30.glDepthMask(false);
        GLES30.glEnable(GLES30.GL_BLEND);
        GLES30.glBlendFuncSeparate(GLES30.GL_SRC_ALPHA, GLES30.GL_ONE_MINUS_SRC_ALPHA, GLES30.GL_ONE, GLES30.GL_ONE_MINUS_SRC_ALPHA);
        capa(d, 1);
        GLES30.glDepthMask(true);
        GLES30.glDisable(GLES30.GL_BLEND);
        GLES30.glDisable(GLES30.GL_DEPTH_TEST);
        GLES30.glBindVertexArray(0);
    }

    private void nodo(int n) {   // 0 cuerpo, 1..5 puertas, 7 brazo de la repuesto
        Matrix.setIdentityM(M, 0);
        if (n == 7) {   // se hace a un lado con la maletera, adelantado para dejarle libre el paso
            float q = 1 - abre[4];
            if (q == 1) return;
            float[] z = datos.brazo;
            Matrix.translateM(M, 0, z[0], 0, z[1]);
            Matrix.rotateM(M, 0, z[2] * (1 - q * q * q * q), 0, 1, 0);
            Matrix.translateM(M, 0, -z[0], 0, -z[1]);
            return;
        }
        if (n == 0 || abre[n - 1] == 0) return;
        float[] b = datos.bisagra[n - 1];
        Matrix.translateM(M, 0, b[0], b[1], b[2]);
        Matrix.rotateM(M, 0, b[4] * abre[n - 1], 0, b[3] == 0 ? 1 : 0, b[3] == 0 ? 0 : 1);
        Matrix.translateM(M, 0, -b[0], -b[1], -b[2]);
    }

    private void preparar(Datos d) {
        GLES30.glUseProgram(prog);
        GLES30.glBindVertexArray(vao);
        GLES30.glActiveTexture(GLES30.GL_TEXTURE1);
        GLES30.glBindTexture(GLES30.GL_TEXTURE_CUBE_MAP, texCubo);
        for (int i = 0; i < d.mats; i++) {
            int l = (int) d.m[i * 12 + 11];
            float k = l < 0 ? 1 : brillo[l];
            for (int j = 0; j < 3; j++) emis[i * 3 + j] = d.m[i * 12 + 8 + j] * k;
        }
        GLES30.glUniform3fv(Gl.u(prog, "E"), 64, emis, 0);
        GLES30.glUniform3fv(Gl.u(prog, "ojo"), 1, ojo, 0);
        GLES30.glUniform1f(Gl.u(prog, "amb"), tenue);
    }

    private int sector() {
        int a = (int) Math.floor((az % 360 + 360) % 360 / 15) % 24, c = el < 13 ? 0 : el < 27 ? 1 : el < 52 ? 2 : 3;
        return c * 24 + a;
    }

    private void capa(Datos d, int capa) {
        boolean todo = false;
        for (float x : abre) todo |= x > 0;
        int s = sector(), p = s >> 5, b = 1 << (s & 31), desde = 0, nodo = -1, ini = 0, n = 0;
        GLES30.glUseProgram(prog);
        GLES30.glBindVertexArray(vao);
        for (int i = 0; i <= d.grupos; i++) {
            boolean hay = i < d.grupos, va = hay && d.g[i * 6 + 1] == capa && (todo || d.g[i * 6] == 6 || d.g[i * 6] >= 8 || (d.g[i * 6 + 3 + p] & b) != 0);
            int este = hay ? d.g[i * 6] : -1, cuantos = hay ? d.g[i * 6 + 2] : 0;
            if (va && este == nodo && ini + n == desde) n += cuantos;   // seguidos: van en una sola pasada
            else {
                if (n > 0) { pieza(d, nodo, ini, n, todo, p, b); n = 0; }
                if (va) { nodo = este; ini = desde; n = cuantos; }
            }
            desde += cuantos;
        }
        GLES30.glDisable(GLES30.GL_CULL_FACE);
    }

    private void pieza(Datos d, int nodo, int ini, int n, boolean todo, int p, int b) {
        // Ruedas y repuesto tienen caras opuestas pegadas: sin descartar la de atrás se pelean y salen manchas
        if (nodo >= 6) GLES30.glEnable(GLES30.GL_CULL_FACE); else GLES30.glDisable(GLES30.GL_CULL_FACE);
        GLES30.glUniform4f(Gl.u(prog, "alarma"), 0, 0, 0, nodo >= 1 && nodo <= 5 ? abre[nodo - 1] : 0);
        if (nodo < 6 || nodo == 7) { nodo(nodo); dibujar(ini, n); return; }
        for (int r = nodo == 10 ? 1 : 0; r < (nodo == 9 ? 1 : nodo == 10 ? 2 : 4); r++) {
            if (!todo && (d.ruedas[r * 3 + p] & b) == 0) continue;
            boolean del = r < 2, izq = r % 2 == 1;
            Matrix.setIdentityM(M, 0);
            float[] e = d.eje[r];
            Matrix.translateM(M, 0, e[0], e[1], e[2]);
            if (del) Matrix.rotateM(M, 0, guia, 0, 1, 0);
            if (nodo >= 9) Matrix.translateM(M, 0, -e[0], -e[1], -e[2]);   // las mordazas ya están en su sitio: solo doblan
            else {
                if (nodo == 6) Matrix.rotateM(M, 0, giroRueda, 0, 0, 1);   // el neumático va aplastado contra el piso: no da vueltas
                if (izq) Matrix.rotateM(M, 0, 180, 0, 1, 0);
            }
            dibujar(ini, n);
        }
    }

    private void dibujar(int ini, int n) {
        Matrix.multiplyMM(MVP, 0, PV, 0, M, 0);
        GLES30.glUniformMatrix4fv(Gl.u(prog, "mvp"), 1, false, MVP, 0);
        GLES30.glUniformMatrix4fv(Gl.u(prog, "m"), 1, false, M, 0);
        GLES30.glDrawElements(GLES30.GL_TRIANGLES, n, GLES30.GL_UNSIGNED_INT, ini * 4);
    }

}
