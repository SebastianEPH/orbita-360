package pe.radio.orbita360;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;

/** La cámara 360 cuando va instalada sola. Dentro del launcher no existe: {@link Vista360} va en la misma pantalla del launcher. */
public final class Principal extends Activity implements Vista360.Anfitrion {
    private EscenaVista dibujo;
    private Vista360 v;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Registro.iniciar(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        FrameLayout r = new FrameLayout(this);
        dibujo = new EscenaVista(this);
        r.addView(dibujo);
        v = new Vista360(this, dibujo.escena, this, true);
        r.addView(v);
        setContentView(r);
    }
    @Override public void salir() { moveTaskToBack(true); }
    @Override public void tocarCarro() { salir(); }
    @Override public void alMenu() { }
    @Override public android.view.SurfaceView dibujo() { return dibujo; }
    @Override public void onBackPressed() { salir(); }
    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); setIntent(i); }
    @Override public void onRequestPermissionsResult(int c, String[] p, int[] r) { v.permisos(); }
    @Override protected void onStart() { super.onStart(); dibujo.onResume(); v.arrancar(getIntent().getBooleanExtra("carro", false)); }
    @Override protected void onResume() { super.onResume(); v.alVolver(); }
    @Override protected void onStop() { v.soltar(); dibujo.onPause(); super.onStop(); }

    @Override public void onWindowFocusChanged(boolean si) {
        super.onWindowFocusChanged(si);
        if (si) getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
    }
}
