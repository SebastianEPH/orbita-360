package pe.radio.orbita360;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.SurfaceTexture;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;
import android.view.Surface;

/** Vive siempre en segundo plano: tiene la cámara, graba y abre la pantalla cuando el carro lo pide. */
public final class Servicio extends Service implements SensorEventListener {
    static volatile Servicio yo;
    private static final String CONTACTO = "com.nwd.action.ACTION_MCU_STATE_CHANGE", CANAL = "orbita360";

    /** Lo que la pantalla necesita saber. */
    interface Pantalla { void carro(Auto a); void ir(int boton); void alFondo(); void estado(); void calibrada(Calibracion k); void imagen(); }

    /** Cómo se muestra la cámara cuando el carro lo pide. El launcher pone el suyo; si no hay, se abre la pantalla propia. */
    public interface Abridor { void abrir(); }
    public static volatile Abridor abridor;

    final Handler ui = new Handler(Looper.getMainLooper());
    final Auto auto = new Auto();
    Ajuste aj;
    Almacen almacen;
    Grabador grabador;
    Camara camara;
    SurfaceTexture imagen;
    volatile Calibracion cal;
    volatile boolean camaraViva;
    volatile String camaraError;
    private Surface pantallaS;
    private Pantalla pantalla;
    private boolean contacto = true, abiertaPorCarro;
    private int motivo = -1, pendiente = -1;
    private boolean lento, porLento;   // va despacio; la cámara se abrió (o quedó) por eso
    private SensorManager sensores;
    private float base = 9.81f;
    private long golpe;

    public static void iniciar(Context c) { c.startForegroundService(new Intent(c, Servicio.class)); }

    @Override public IBinder onBind(Intent i) { return null; }

    @Override public void onCreate() {
        super.onCreate();
        NotificationChannel k = new NotificationChannel(CANAL, "Cámara 360", NotificationManager.IMPORTANCE_LOW);
        k.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(k);
        startForeground(1, aviso("Iniciando"));
        Registro.iniciar(this);
        aj = new Ajuste(this);
        almacen = new Almacen(this);
        cal = almacen.cargar();
        if (cal == null && almacen.calibracionNueva() != null) try { cal = almacen.importar(almacen.calibracionNueva()); } catch (Exception e) { Log.w("Servicio", "calibración del USB", e); }
        nuevaImagen();
        montar();
        IntentFilter f = new IntentFilter(Auto.ACCION);
        f.addAction(Auto.ACCION_DATOS); f.addAction(CONTACTO);
        registerReceiver(carro, f);
        IntentFilter m = new IntentFilter(Intent.ACTION_MEDIA_MOUNTED);
        m.addAction(Intent.ACTION_MEDIA_EJECT); m.addDataScheme("file");
        registerReceiver(memoria, m);
        sensores = (SensorManager) getSystemService(SENSOR_SERVICE);
        Sensor s = sensores.getDefaultSensor(Sensor.TYPE_ACCELEROMETER);
        if (s != null) sensores.registerListener(this, s, SensorManager.SENSOR_DELAY_NORMAL);
        yo = this;
        abrirCamara();
    }

    private void nuevaImagen() {
        imagen = new SurfaceTexture(false);
        imagen.setDefaultBufferSize(Calibracion.W, Calibracion.H * 4);
        pantallaS = new Surface(imagen);
    }

    /** La imagen anterior quedó inservible (pantalla en negro): se arma todo de nuevo con otra. */
    void otraImagen() {
        desarmar();
        nuevaImagen(); montar();
        if (pantalla != null) pantalla.imagen();
    }

    private int turno;
    private void montar() {
        final int este = ++turno;
        grabador = new Grabador(almacen, aj, e -> ui.post(() -> { if (este != turno || camara == null) return; camara.grabar(e == Grabador.Estado.GRABANDO); Registro.anotar("grabación: " + e); avisar(); }));
        camara = new Camara(this, pantallaS, grabador, (viva, error) -> ui.post(() -> {
            if (este != turno) return;
            if (viva != camaraViva || error != null && !error.equals(camaraError)) Registro.anotar("cámara: " + (viva ? "con imagen" : error));
            camaraViva = viva; camaraError = error; if (viva) grabarSiToca(); else grabador.parar(); avisar();
        }));
        camara.mostrar(pantalla != null);
        abrirCamara();
    }
    private void desarmar() { if (camara != null) camara.terminar(); if (grabador != null) grabador.terminar(); camara = null; grabador = null; }

    void calibrar(Calibracion k) { cal = k; if (pantalla != null) pantalla.calibrada(k); }

    @Override public int onStartCommand(Intent i, int f, int id) { abrirCamara(); return START_STICKY; }

    @Override public void onDestroy() {
        yo = null;
        unregisterReceiver(carro); unregisterReceiver(memoria); sensores.unregisterListener(this);
        ui.removeCallbacksAndMessages(null);
        turno++; desarmar();
        super.onDestroy();
    }

    void abrirCamara() { if (camara != null && contacto && checkSelfPermission("android.permission.CAMERA") == PackageManager.PERMISSION_GRANTED) camara.abrir(); }

    private long encendido = android.os.SystemClock.elapsedRealtime();
    private final Runnable grabarLuego = this::grabarSiToca;
    /** Graba solo, pero no en los primeros segundos: al encender, la radio está ocupada con lo demás. */
    void grabarSiToca() {
        ui.removeCallbacks(grabarLuego);
        if (grabador == null) return;
        if (!aj.si("grabar") || !Camara.GRABA || !camaraViva || !contacto) { grabador.parar(); return; }
        long falta = encendido + aj.num("espera_grabar") * 1000L - android.os.SystemClock.elapsedRealtime();
        if (falta > 0) ui.postDelayed(grabarLuego, falta); else grabador.empezar();
    }

    /** Milisegundos que faltan para que empiece a grabar sola; 0 si no va a empezar o ya debería estar grabando. */
    long contarGrabar() { return !aj.si("grabar") || !Camara.GRABA || !contacto || grabador == null || grabador.rendido() ? 0 : Math.max(0, encendido + aj.num("espera_grabar") * 1000L - android.os.SystemClock.elapsedRealtime()); }

    // ======================= pantalla =======================
    void conectar(Pantalla p) {
        pantalla = p;
        if (camara != null) camara.mostrar(true);
        p.carro(auto);
        if (pendiente >= 0) { p.ir(pendiente); pendiente = -1; }
        p.estado();
    }
    /** Se abrió una ventana de ajustes encima: al volver sigue todo igual. */
    void pausar(Pantalla p) { if (pantalla == p) { pantalla = null; if (camara != null) camara.mostrar(false); } }
    void desconectar(Pantalla p) { if (pantalla == p) { pantalla = null; if (camara != null) camara.mostrar(false); ui.removeCallbacks(alFondo); porLento = false; if (lento) { descartado = true; motivo = queToca(); Registro.anotar("la persona la quitó yendo despacio: no vuelve hasta pasar de " + aj.num("lento_rearma") + " km/h"); } } }
    /** La persona tocó algo: la pantalla ya no se cierra sola al terminar la maniobra. */
    void tocada() { abiertaPorCarro = false; ui.removeCallbacks(alFondo); }

    private final Runnable alFondo = () -> { if (pantalla != null && (abiertaPorCarro || porLento) && motivo < 0) { abiertaPorCarro = porLento = false; pantalla.alFondo(); } };

    private void avisar() { getSystemService(NotificationManager.class).notify(1, aviso(textoEstado())); if (pantalla != null) pantalla.estado(); }

    String textoEstado() {
        if (!camaraViva) return camaraError == null ? "Cámara apagada" : camaraError;
        if (grabador == null) return "Sin grabar";
        if (grabador.rendido()) return "Esta radio no pudo grabar";
        switch (grabador.estado) {
            case GRABANDO: return "Grabando";
            case SIN_MEMORIA: return "Sin memoria para grabar";
            case SIN_ESPACIO: return "Sin espacio para grabar";
            case ERROR: return "No se pudo grabar, reintentando";
            default: return aj.si("grabar") && Camara.GRABA ? "Lista" : "La grabación está apagada";
        }
    }

    private Notification aviso(String t) {
        PendingIntent p = PendingIntent.getActivity(this, 0, getPackageManager().getLaunchIntentForPackage(getPackageName()), PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this, CANAL).setSmallIcon(R.drawable.icono).setContentTitle("Órbita 360").setContentText(t).setContentIntent(p).setOngoing(true).build();
    }

    // ======================= el carro =======================
    private final BroadcastReceiver carro = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) {
        if (CONTACTO.equals(i.getAction())) { Object e = i.getExtras() == null ? null : i.getExtras().get("extra_mcu_state"); if (e instanceof Number) contacto(((Number) e).intValue()); return; }
        if (i.getExtras() == null) return;
        avisar(i.getExtras());
    } };

    /** Lo que dice el carro, venga de la radio o del launcher. */
    private void avisar(android.os.Bundle b) {
        auto.leer(b);
        decidir();
        if (pantalla != null) pantalla.carro(auto);
    }
    /** El launcher le cuenta lo que lee del carro, en la misma forma que los avisos de la radio. Devuelve si la cámara está lista. */
    public static boolean contar(android.os.Bundle b) { Servicio s = yo; if (s == null || s.cal == null && !s.camaraViva) return false; s.avisar(b); return true; }

    /** Otra pantalla tapó la cámara estando en reversa: se abre de nuevo, atrás. */
    public static boolean reabrirReversa() {
        Servicio s = yo;
        if (s == null || abridor == null || !s.auto.reversa() || !s.aj.si("abrir_reversa")) return false;
        s.pendiente = Vistas.ATRAS; s.abiertaPorCarro = true; abridor.abrir(); return true;
    }

    private final BroadcastReceiver memoria = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) {
        if (Intent.ACTION_MEDIA_EJECT.equals(i.getAction()) && grabador != null) grabador.parar();
        ui.postDelayed(Servicio.this::grabarSiToca, 2500);
    } };

    /** 1 = contacto puesto; 3, 2 y 0 = apagándose. */
    /** La radio está despierta, aunque no haya llegado el aviso de contacto. */
    public static void despertar() { Servicio s = yo; if (s != null) s.ui.post(() -> s.contacto(1)); }

    private int avisado = -1;
    private void contacto(int e) {
        if (e < 0) return;
        boolean si = e == 1;
        if (e != avisado) { avisado = e; Registro.anotar("contacto: la radio dice " + e); }
        if (si == contacto) return;
        contacto = si;
        if (si) encendido = android.os.SystemClock.elapsedRealtime();
        if (!si) descartado = lento = false;
        ui.removeCallbacks(abrirLuego);
        if (si) ui.postDelayed(abrirLuego, aj.num("espera_camara") * 1000L);
        else { if (grabador != null) grabador.parar(); if (camara != null) camara.cerrar(); camaraViva = false; camaraError = "Carro apagado"; avisar(); }
    }
    private final Runnable abrirLuego = this::abrirCamara;

    private static final int LENTO = 100;   // no es un botón: muestra la cámara de adelante
    /** La persona quitó la cámara yendo despacio: no se le vuelve a abrir hasta pasar de `lento_rearma` (30 km/h) o apagar el carro. Regla del dueño: aunque suba a 15 y vuelva a bajar, no. */
    boolean descartado;

    /** Abre por debajo de una velocidad y se va recién al pasar otra más alta: así no aparece y desaparece en el tráfico. */
    private void medirLento() {
        boolean avanza = "D".equals(auto.marcha) || "S".equals(auto.marcha);
        if (!aj.si("abrir_lento") || auto.velocidad > aj.num("lento_rearma")) descartado = false;
        if (!aj.si("abrir_lento") || "P".equals(auto.marcha) || auto.velocidad > aj.num("lento_cierra")) lento = false;
        else if (avanza && auto.sabeMarcha && auto.sabeVelocidad && auto.velocidad < aj.num("lento_abre")) lento = true;
    }

    /** Qué está pasando, de lo más a lo menos importante: reversa, direccional, emergencia, algo cerca, puerta. Devuelve el botón que toca, o −1. */
    private int queToca() {
        if (auto.reversa()) return Vistas.ATRAS;
        if (auto.izquierda) return Vistas.IZQUIERDA;
        if (auto.derecha) return Vistas.DERECHA;
        if (auto.emergencia) return Vistas.ANCHO_B;
        int r = aj.num("abrir_radar");
        if (r > 0 && auto.velocidad <= 20 && auto.radarMinimo() * 100 <= r) return Vistas.LIBRE;
        if (aj.si("abrir_puerta") && auto.puertas()) return Vistas.PUERTA;
        if (lento && !descartado) return LENTO;
        return -1;
    }

    private boolean puedeAbrir(int m) {
        switch (m) {
            case Vistas.ATRAS: return aj.si("abrir_reversa");
            case Vistas.IZQUIERDA: case Vistas.DERECHA: { int h = aj.num("abrir_hasta"); return aj.si("abrir_direccional") && (h == 0 || auto.velocidad < h); }
            case Vistas.ANCHO_B: return aj.si("abrir_emergencia");
            default: return true;
        }
    }

    private void decidir() {
        int antes = motivo;
        medirLento();
        motivo = queToca();
        int cerrar = aj.num("cerrar_desde");
        if (cerrar > 0 && auto.velocidad > cerrar && pantalla != null && motivo != Vistas.ATRAS) { pantalla.alFondo(); return; }
        if (motivo == antes) return;
        ui.removeCallbacks(alFondo);
        if (motivo >= 0) {
            int b = motivo == Vistas.PUERTA || motivo == LENTO ? Vistas.ADELANTE : motivo == Vistas.ANCHO_B ? Vistas.ATRAS : motivo;   // con las luces de emergencia importa quién viene atrás
            if (motivo == LENTO) porLento = true;
            if (pantalla != null) { if (motivo != LENTO || antes >= 0) pantalla.ir(b); return; }
            if (!puedeAbrir(motivo)) return;
            pendiente = b; abiertaPorCarro = true;
            Registro.anotar("el carro pide la cámara: " + (motivo == LENTO ? "va despacio" : motivo == Vistas.ATRAS ? "reversa" : "botón " + motivo));
            if (abridor != null) { abridor.abrir(); return; }
            startActivity(new Intent().setClassName(this, "pe.radio.orbita360.Principal").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("carro", true));
            return;
        }
        pendiente = -1;
        if (pantalla != null) pantalla.ir(Vistas.ADELANTE);
        if (abiertaPorCarro || porLento) ui.postDelayed(alFondo, aj.num(antes == Vistas.ATRAS ? "espera_reversa" : "espera_direccional") * 1000L + 300);
    }

    // ======================= golpes =======================
    @Override public void onSensorChanged(SensorEvent e) {
        int s = aj.num("golpes");
        float g = (float) Math.sqrt(e.values[0] * e.values[0] + e.values[1] * e.values[1] + e.values[2] * e.values[2]);
        float d = Math.abs(g - base);
        base += (g - base) * .05f;
        if (s == 0 || d < (s == 1 ? 14 : s == 2 ? 9 : 6) || System.currentTimeMillis() - golpe < 5000) return;
        golpe = System.currentTimeMillis();
        if (grabador != null) grabador.proteger();
        Log.i("Servicio", "golpe de " + d + " m/s²: el video queda protegido");
        if (pantalla != null) pantalla.estado();
    }
    @Override public void onAccuracyChanged(Sensor s, int a) { }

    /** Arranca con la radio. */
    public static final class Arranque extends BroadcastReceiver { @Override public void onReceive(Context c, Intent i) { if (Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) iniciar(c); } }
}
