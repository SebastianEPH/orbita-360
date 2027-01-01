package pe.radio.orbita360;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.SurfaceTexture;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.opengl.GLES11Ext;
import android.opengl.GLES30;
import android.opengl.GLSurfaceView;
import android.os.Bundle;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.View;
import android.view.WindowManager;
import android.widget.BaseAdapter;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.nio.FloatBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.microedition.khronos.egl.EGLConfig;
import javax.microedition.khronos.opengles.GL10;

/** Videos, videos protegidos y fotos. El video muestra las cuatro cámaras; tocar una la agranda. */
public final class Grabaciones extends Activity {
    private static final int TEXTO = 0xFFF0F3F5, TENUE = 0xFF9AA5AD, AZUL = 0xFF1E8CFF;
    private final String[] GRUPO = {"Videos", "Protegidos", "Fotos"};
    private final List<File> lista = new ArrayList<>();
    private Almacen al;
    private int grupo, puesto = -1;
    private LinearLayout grupos;
    private TextView vacio;
    private FrameLayout raiz, visor;
    private final BaseAdapter filas = new BaseAdapter() {
        public int getCount() { return lista.size(); }
        public Object getItem(int i) { return lista.get(i); }
        public long getItemId(int i) { return i; }
        public View getView(int i, View v, android.view.ViewGroup g) {
            TextView t = v instanceof TextView ? (TextView) v : texto("", 20, TEXTO);
            File f = lista.get(i);
            t.setPadding(px(24), px(17), px(24), px(17));
            t.setText(String.format(Locale.US, "%s   %s   %.0f MB", f.getParentFile().getName(), f.getName().substring(0, Math.min(8, f.getName().length())).replace('-', ':'), f.length() / 1e6));
            return t;
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        al = new Almacen(this);
        raiz = new FrameLayout(this); raiz.setBackgroundColor(Color.BLACK);
        LinearLayout v = new LinearLayout(this); v.setOrientation(LinearLayout.VERTICAL);
        grupos = new LinearLayout(this); grupos.setGravity(Gravity.CENTER_VERTICAL); grupos.setBackgroundColor(0xFF15181B);
        TextView a = texto("←", 34, TEXTO); a.setGravity(Gravity.CENTER); a.setContentDescription("Volver"); a.setOnClickListener(x -> onBackPressed());
        grupos.addView(a, px(84), px(64));
        for (int i = 0; i < 3; i++) { int k = i; TextView t = texto(GRUPO[i], 21, TEXTO); t.setGravity(Gravity.CENTER); t.setOnClickListener(x -> { grupo = k; llenar(); }); grupos.addView(t, px(180), px(64)); }
        v.addView(grupos, -1, px(64));
        FrameLayout c = new FrameLayout(this);
        ListView l = new ListView(this); l.setAdapter(filas); l.setOnItemClickListener((p, q, i, id) -> ver(i)); c.addView(l, -1, -1);
        vacio = texto("", 20, TENUE); c.addView(vacio, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        v.addView(c, -1, -1);
        raiz.addView(v, -1, -1);
        setContentView(raiz);
        llenar();
    }
    @Override public void onWindowFocusChanged(boolean si) { super.onWindowFocusChanged(si); if (si) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION); }
    @Override public void onBackPressed() { if (visor != null) cerrar(); else super.onBackPressed(); }
    @Override protected void onStop() { cerrar(); super.onStop(); }

    private int px(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private TextView texto(String s, int sp, int c) { TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(c); return t; }

    private void llenar() {
        lista.clear();
        List<File> f = al.lista(grupo == 2 ? "foto" : "video");
        if (grupo == 0 && !f.isEmpty() && Servicio.yo != null && Servicio.yo.grabador.estado == Grabador.Estado.GRABANDO) f.remove(0);   // el que se está grabando
        for (File x : f) if (grupo != 1 || x.getName().endsWith(Almacen.PROTEGIDO)) lista.add(x);
        vacio.setText(lista.isEmpty() ? grupo == 2 ? "Todavía no hay fotos" : grupo == 1 ? "Ningún video protegido" : "Todavía no hay videos terminados" : "");
        for (int i = 0; i < 3; i++) ((TextView) grupos.getChildAt(i + 1)).setTextColor(i == grupo ? AZUL : TEXTO);
        filas.notifyDataSetChanged();
    }

    // ======================= ver =======================
    private MediaPlayer mp;
    private Mosaico mosaico;
    private SeekBar barra;
    private TextView pausa, tiempo;

    private void ver(int i) {
        cerrar();
        puesto = i;
        File f = lista.get(i);
        visor = new FrameLayout(this); visor.setBackgroundColor(Color.BLACK); visor.setClickable(true);
        LinearLayout b = new LinearLayout(this); b.setGravity(Gravity.CENTER_VERTICAL); b.setPadding(px(10), 0, px(16), 0);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, new int[]{0xD0000000, 0x60000000}); b.setBackground(g);
        boton(b, "←", this::cerrar);
        if (grupo == 2) {
            ImageView m = new ImageView(this);
            BitmapFactory.Options o = new BitmapFactory.Options(); o.inSampleSize = 2;
            Bitmap k = BitmapFactory.decodeFile(f.getPath(), o);
            if (k == null) Toast.makeText(this, "No se pudo abrir la foto", Toast.LENGTH_SHORT).show(); else m.setImageBitmap(k);
            visor.addView(m, -1, -1);
            b.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1));
        } else {
            mosaico = new Mosaico(s -> runOnUiThread(() -> tocar(f, s)));
            visor.addView(mosaico, -1, -1);
            pausa = boton(b, "❚❚", () -> { if (mp != null) { if (mp.isPlaying()) mp.pause(); else mp.start(); pausa.setText(mp.isPlaying() ? "❚❚" : "▶"); } });
            barra = new SeekBar(this);
            barra.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(SeekBar s, int p, boolean yo) { if (yo && mp != null) mp.seekTo(p); }
                public void onStartTrackingTouch(SeekBar s) { }
                public void onStopTrackingTouch(SeekBar s) { }
            });
            b.addView(barra, new LinearLayout.LayoutParams(0, px(64), 1));
            tiempo = texto("", 17, TEXTO); b.addView(tiempo);
            boolean pr = f.getName().endsWith(Almacen.PROTEGIDO);
            boton(b, pr ? "Quitar protección" : "Proteger", () -> { File n = new File(pr ? f.getPath().replace(Almacen.PROTEGIDO, ".ts") : f.getPath().replace(".ts", Almacen.PROTEGIDO)); boolean si = f.renameTo(n); cerrar(); llenar(); Toast.makeText(this, si ? pr ? "Ya no está protegido" : "Protegido: no se borrará solo" : "No se pudo cambiar", Toast.LENGTH_SHORT).show(); });
        }
        if (puesto + 1 < lista.size()) boton(b, "Anterior", () -> ver(puesto + 1));
        if (puesto > 0) boton(b, "Siguiente", () -> ver(puesto - 1));
        boton(b, "Borrar", () -> new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert).setTitle("¿Borrar este archivo?").setMessage("No se puede recuperar.").setNegativeButton("Cancelar", null)
                .setPositiveButton("Borrar", (d, w) -> { cerrar(); Almacen.borrar(f); llenar(); }).show());
        visor.addView(b, new FrameLayout.LayoutParams(-1, px(76), Gravity.BOTTOM));
        raiz.addView(visor, -1, -1);
    }

    private TextView boton(LinearLayout b, String s, Runnable r) { TextView t = texto(s, 19, TEXTO); t.setGravity(Gravity.CENTER); t.setPadding(px(18), 0, px(18), 0); t.setMinWidth(px(64)); t.setOnClickListener(v -> r.run()); b.addView(t, -2, px(76)); return t; }

    private void tocar(File f, Surface s) {
        if (visor == null || mosaico == null) { s.release(); return; }
        try {
            mp = new MediaPlayer();
            mp.setDataSource(f.getPath());
            mp.setSurface(s);
            mp.setLooping(false);
            mp.setOnPreparedListener(m -> { if (m != mp) return; barra.setMax(m.getDuration()); m.start(); barra.post(avance); });
            mp.setOnCompletionListener(m -> pausa.setText("▶"));
            mp.setOnErrorListener((m, a, b) -> { if (m == mp) { mp = null; pausa.setText("▶"); tiempo.setText("No se pudo reproducir"); } m.release(); return true; });
            mp.prepareAsync();
        } catch (Exception e) { Log.e("Grabaciones", "video", e); Toast.makeText(this, "No se pudo abrir el video", Toast.LENGTH_LONG).show(); }
        s.release();
    }
    private final Runnable avance = new Runnable() { public void run() {
        if (mp == null) return;
        int p = mp.getCurrentPosition() / 1000, d = mp.getDuration() / 1000;
        barra.setProgress(mp.getCurrentPosition()); tiempo.setText(String.format(Locale.US, "%d:%02d / %d:%02d", p / 60, p % 60, d / 60, d % 60));
        barra.postDelayed(this, 400);
    } };

    private void cerrar() {
        if (mp != null) { mp.release(); mp = null; }
        if (mosaico != null) { mosaico.onPause(); mosaico = null; }
        if (visor != null) { raiz.removeView(visor); visor = null; }
    }

    /** El video apilado, repartido en cuatro cuadros. */
    private final class Mosaico extends GLSurfaceView implements GLSurfaceView.Renderer {
        private final java.util.function.Consumer<Surface> lista;
        private SurfaceTexture t;
        private int prog, tex, w, h;
        private volatile boolean hay;
        private volatile int sola = -1;
        private final float[] st = new float[16];
        private final FloatBuffer q = Gl.floats(new float[]{0, 0, 1, 0, 0, 1, 1, 1}, 8);

        Mosaico(java.util.function.Consumer<Surface> lista) { super(Grabaciones.this); this.lista = lista; setEGLContextClientVersion(3); setRenderer(this); setRenderMode(RENDERMODE_WHEN_DIRTY); }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() == MotionEvent.ACTION_UP) { sola = sola >= 0 ? -1 : (e.getY() > getHeight() / 2f ? 2 : 0) + (e.getX() > getWidth() / 2f ? 1 : 0); requestRender(); }
            return true;
        }
        @Override public void onSurfaceCreated(GL10 g, EGLConfig c) {
            Gl.nuevoContexto();
            prog = Gl.programa("#version 100\nattribute vec2 p;uniform vec4 f;uniform mat4 st;varying vec2 t;void main(){t=(st*vec4(p.x,1.-(f.x+p.y*f.y),0.,1.)).xy;gl_Position=vec4(p.x*2.-1.,1.-p.y*2.,0.,1.);}",
                    "#version 100\n#extension GL_OES_EGL_image_external : require\nprecision mediump float;varying vec2 t;uniform samplerExternalOES s;void main(){gl_FragColor=texture2D(s,t);}");
            int[] n = new int[1];
            GLES30.glGenTextures(1, n, 0); tex = n[0];
            t = new SurfaceTexture(tex);
            t.setOnFrameAvailableListener(x -> { hay = true; requestRender(); });
            lista.accept(new Surface(t));
        }
        @Override public void onSurfaceChanged(GL10 g, int w, int h) { this.w = w; this.h = h; }
        @Override public void onDrawFrame(GL10 g) {
            GLES30.glViewport(0, 0, w, h); GLES30.glClearColor(0, 0, 0, 1); GLES30.glClear(GLES30.GL_COLOR_BUFFER_BIT);
            if (hay) { hay = false; t.updateTexImage(); t.getTransformMatrix(st); }
            if (t.getTimestamp() == 0) return;
            GLES30.glUseProgram(prog);
            GLES30.glActiveTexture(GLES30.GL_TEXTURE0); GLES30.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, tex);
            GLES30.glUniformMatrix4fv(Gl.u(prog, "st"), 1, false, st, 0);
            GLES30.glEnableVertexAttribArray(0); GLES30.glVertexAttribPointer(0, 2, GLES30.GL_FLOAT, false, 0, q);
            int a = Math.min(w, h * 16 / 9), b = a * 9 / 16, x = (w - a) / 2, y = (h - b) / 2, s = sola;
            for (int k = 0; k < 4; k++) {
                if (s >= 0 && s != k) continue;
                GLES30.glUniform4f(Gl.u(prog, "f"), (Calibracion.FRANJA[k] + .002f) / 4f, .249f, 0, 0);
                if (s >= 0) GLES30.glViewport(x, y, a, b); else GLES30.glViewport(x + k % 2 * (a / 2), y + (1 - k / 2) * (b / 2), a / 2 - 2, b / 2 - 2);
                GLES30.glDrawArrays(GLES30.GL_TRIANGLE_STRIP, 0, 4);
            }
        }
    }
}
