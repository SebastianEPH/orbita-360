package pe.radio.orbita360;

import android.app.Activity;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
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
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;


/** Videos, videos protegidos y fotos. Cada video son cuatro, uno por cámara: se ven juntos, de a uno, o unidos en la vista desde arriba y en 3D, que se arma en el momento. */
public final class Grabaciones extends Activity {
    private static final int TEXTO = 0xFFF0F3F5, TENUE = 0xFF9AA5AD, AZUL = 0xFF1E8CFF;
    private final String[] GRUPO = {"Videos", "Protegidos", "Fotos", "Cam"};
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
            t.setText(String.format(Locale.US, "%s   %s   %.0f MB", f.getParentFile().getName(), f.getName().substring(0, Math.min(8, f.getName().length())).replace('-', ':'), Almacen.tamano(f) / 1e6));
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
        for (int i = 0; i < GRUPO.length; i++) { int k = i; TextView t = texto(GRUPO[i], 21, TEXTO); t.setGravity(Gravity.CENTER); t.setOnClickListener(x -> { grupo = k; llenar(); }); grupos.addView(t, px(180), px(64)); }
        v.addView(grupos, -1, px(64));
        FrameLayout c = new FrameLayout(this);
        ListView l = new ListView(this); l.setAdapter(filas); l.setOnItemClickListener((p, q, i, id) -> ver(i)); c.addView(l, -1, -1);
        vacio = texto("", 20, TENUE); c.addView(vacio, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
        v.addView(c, -1, -1);
        raiz.addView(v, -1, -1);
        setContentView(raiz);
        if (getIntent().getBooleanExtra("cam", false)) grupo = 3;
        llenar();
    }
    @Override public void onWindowFocusChanged(boolean si) { super.onWindowFocusChanged(si); if (si) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION); }
    @Override public void onBackPressed() { if (visor != null) cerrar(); else super.onBackPressed(); }
    @Override protected void onStop() { cerrar(); super.onStop(); }

    private int px(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
    private TextView texto(String s, int sp, int c) { TextView t = new TextView(this); t.setText(s); t.setTextSize(sp); t.setTextColor(c); return t; }

    private void llenar() {
        lista.clear();
        List<File> f = al.lista(grupo == 3 ? "cam" : grupo == 2 ? "foto" : "video");
        if (grupo == 1) f.addAll(al.lista("cam"));
        if (grupo == 3 && !f.isEmpty() && Servicio.yo != null && Servicio.yo.cam != null && Servicio.yo.cam.grabador.estado == Grabador.Estado.GRABANDO) f.remove(0);
        if (grupo == 0 && !f.isEmpty() && Servicio.yo != null && Servicio.yo.grabador != null && Servicio.yo.grabador.estado == Grabador.Estado.GRABANDO) f.remove(0);   // el que se está grabando
        for (File x : f) if (grupo != 1 || Almacen.protegido(x)) lista.add(x);
        vacio.setText(lista.isEmpty() ? grupo == 2 ? "Todavía no hay fotos" : grupo == 1 ? "Ningún video protegido" : "Todavía no hay videos terminados" : "");
        for (int i = 0; i < GRUPO.length; i++) ((TextView) grupos.getChildAt(i + 1)).setTextColor(i == grupo ? AZUL : TEXTO);
        filas.notifyDataSetChanged();
    }

    // ======================= ver =======================
    private Reproductor rep;
    private int vista;
    private EscenaVista dibujo;
    private LinearLayout vistas;
    private static final Object[][] VISTAS = {{"4 cámaras", Vistas.CUATRO}, {"Adelante", Vistas.CAM_DEL}, {"Atrás", Vistas.CAM_TRA}, {"Izquierda", Vistas.CAM_IZQ}, {"Derecha", Vistas.CAM_DER}, {"Desde arriba", Vistas.ARRIBA_GIRADA}, {"3D", Vistas.RONDA_ADELANTE}};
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
            if (deCam(f)) unaSola(f); else {
            dibujo = new EscenaVista(this);
            dibujo.setOnTouchListener((v, e) -> {
                if (Vistas.tresD(vista)) dibujo.escena.arrastrar(e);
                else if (e.getActionMasked() == MotionEvent.ACTION_UP) poner(vista != Vistas.CUATRO ? Vistas.CUATRO : (Integer) VISTAS[1 + (e.getY() > v.getHeight() / 2f ? 2 : 0) + (e.getX() > v.getWidth() / 2f ? 1 : 0)][1]);
                return true;
            });
            visor.addView(dibujo, -1, -1);
            File k = new File(f, "calibracion.json");
            Calibracion cal = null;
            try { cal = k.exists() ? new Calibracion(Almacen.leer(k)) : al.cargar(); } catch (Exception e) { Registro.falla("calibración del video", e); }
            dibujo.escena.calibracion(cal);
            dibujo.escena.videos(f.isDirectory() ? 4 : 1, s -> runOnUiThread(() -> tocar(f, s)));
            vistas = new LinearLayout(this);
            final boolean une = cal != null;
            for (Object[] q : VISTAS) { int n = (Integer) q[1]; if (!une && (n == Vistas.ARRIBA_GIRADA || n == Vistas.RONDA_ADELANTE)) continue; TextView t = boton(vistas, (String) q[0], () -> poner(n)); t.setTag(n); t.setBackgroundColor(0x80000000); }
            visor.addView(vistas, new FrameLayout.LayoutParams(-2, px(60), Gravity.TOP | Gravity.CENTER_HORIZONTAL));
            poner(Vistas.CUATRO);
            }
            pausa = boton(b, "❚❚", () -> andar(rep != null && (!rep.anda() || rep.termino())));
            barra = new SeekBar(this);
            barra.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                public void onProgressChanged(SeekBar s, int p, boolean yo) { if (yo && rep != null) rep.ir(p * 1000L); }
                public void onStartTrackingTouch(SeekBar s) { }
                public void onStopTrackingTouch(SeekBar s) { }
            });
            b.addView(barra, new LinearLayout.LayoutParams(0, px(64), 1));
            tiempo = texto("", 17, TEXTO); b.addView(tiempo);
            boolean pr = Almacen.protegido(f);
            boton(b, pr ? "Quitar protección" : "Proteger", () -> { File n = new File(pr ? f.getPath().replace(Almacen.PROTEGIDO, "") : f.isDirectory() ? f.getPath() + Almacen.PROTEGIDO : f.getPath().replace(".ts", Almacen.PROTEGIDO + ".ts")); boolean si = f.renameTo(n); cerrar(); llenar(); Toast.makeText(this, si ? pr ? "Ya no está protegido" : "Protegido: no se borrará solo" : "No se pudo cambiar", Toast.LENGTH_SHORT).show(); });
        }
        if (puesto + 1 < lista.size()) boton(b, "Anterior", () -> ver(puesto + 1));
        if (puesto > 0) boton(b, "Siguiente", () -> ver(puesto - 1));
        boton(b, "Borrar", () -> new Cuadro(this).aviso("¿Borrar este archivo?", "No se puede recuperar.", "Borrar", () -> { cerrar(); Almacen.borrar(f); llenar(); }, "Cancelar"));
        visor.addView(b, new FrameLayout.LayoutParams(-1, px(76), Gravity.BOTTOM));
        raiz.addView(visor, -1, -1);
    }

    private static boolean deCam(File f) { return new File(f, "cam.ts").exists(); }
    /** Los de Cam son un solo video, ya recortado: se ve entero, con su forma. */
    private void unaSola(File f) {
        android.view.TextureView t = new android.view.TextureView(this);
        int w = 1920, a = 1080;
        android.media.MediaMetadataRetriever m = new android.media.MediaMetadataRetriever();
        try { m.setDataSource(new File(f, "cam.ts").getPath()); w = Integer.parseInt(m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)); a = Integer.parseInt(m.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)); } catch (Exception e) { Registro.falla("forma del video de Cam", e); }
        try { m.release(); } catch (Exception e) { }
        float e = Math.min(raiz.getWidth() / (float) w, raiz.getHeight() / (float) a);
        final FrameLayout mio = visor;
        t.setSurfaceTextureListener(new android.view.TextureView.SurfaceTextureListener() {
            public void onSurfaceTextureAvailable(android.graphics.SurfaceTexture s, int x, int y) { if (visor != mio) return; rep = new Reproductor(new File[]{new File(f, "cam.ts")}, new Surface[]{new Surface(s)}, () -> runOnUiThread(() -> tiempo.setText("No se pudo reproducir"))); barra.post(avance); }
            public void onSurfaceTextureSizeChanged(android.graphics.SurfaceTexture s, int x, int y) { }
            public boolean onSurfaceTextureDestroyed(android.graphics.SurfaceTexture s) { return true; }
            public void onSurfaceTextureUpdated(android.graphics.SurfaceTexture s) { }
        });
        visor.addView(t, new FrameLayout.LayoutParams(Math.round(w * e), Math.round(a * e), Gravity.CENTER));
    }

    private TextView boton(LinearLayout b, String s, Runnable r) { TextView t = texto(s, 19, TEXTO); t.setGravity(Gravity.CENTER); t.setPadding(px(18), 0, px(18), 0); t.setMinWidth(px(64)); t.setOnClickListener(v -> r.run()); b.addView(t, -2, px(76)); return t; }

    private void poner(int v) {
        vista = v;
        dibujo.escena.ver(v, true);
        for (int i = 0; i < vistas.getChildCount(); i++) ((TextView) vistas.getChildAt(i)).setTextColor((Integer) vistas.getChildAt(i).getTag() == v ? AZUL : TEXTO);
    }

    private void tocar(File f, Surface[] s) {
        if (visor == null || dibujo == null) { for (Surface x : s) x.release(); return; }
        File[] q = new File[s.length];
        for (int i = 0; i < q.length; i++) q[i] = f.isDirectory() ? new File(f, Grabador.NOMBRE[i]) : f;
        rep = new Reproductor(q, s, () -> runOnUiThread(() -> tiempo.setText("No se pudo reproducir")));
        barra.post(avance);
    }

    private void andar(boolean si) { if (rep == null) return; if (si && rep.termino()) rep.ir(0); rep.andar(si); }

    private final Runnable avance = new Runnable() { public void run() {
        if (rep == null) return;
        if (rep.duracion > 0) {
            int y = (int) (rep.posicion() / 1000), d = (int) (rep.duracion / 1000);
            barra.setMax(d); barra.setProgress(y); tiempo.setText(String.format(Locale.US, "%d:%02d / %d:%02d", y / 60000, y / 1000 % 60, d / 60000, d / 1000 % 60));
            pausa.setText(rep.anda() && !rep.termino() ? "❚❚" : "▶");
        }
        barra.postDelayed(this, 300);
    } };

    private void cerrar() {
        if (rep != null) { rep.cerrar(); rep = null; }
        if (dibujo != null) { dibujo.onPause(); dibujo = null; }
        if (visor != null) { raiz.removeView(visor); visor = null; }
    }
}
