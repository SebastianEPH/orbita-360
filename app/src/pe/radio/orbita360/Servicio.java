package pe.radio.orbita360;

import java.io.File;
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
    interface Pantalla { void carro(Auto a); void ir(int boton); /** Guarda la vista que eligió la persona, antes de que el carro la cambie. */ void recordar(); /** La vuelve a poner. */ void volver(); /** Endereza el carro 3D, sin cambiar de vista. */ void derecho(); void alFondo(); void estado(); void calibrada(Calibracion k); void imagen(); /** Solo en 1080p: ya llega la imagen de esa cámara. */ void una(int camara); }

    /** Cómo se muestra la cámara cuando el carro lo pide. El launcher pone el suyo; si no hay, se abre la pantalla propia. */
    public interface Abridor { void abrir(); }
    public static volatile Abridor abridor;

    final Handler ui = new Handler(Looper.getMainLooper());
    final Auto auto = new Auto();
    Ajuste aj;
    Almacen almacen;
    Grabador grabador;
    Camara camara;
    /** La cámara aparte de las cuatro. */
    CamAparte cam;
    SurfaceTexture imagen;
    volatile Calibracion cal;
    volatile boolean camaraViva;
    volatile String camaraError;
    private Surface pantallaS;
    private Pantalla pantalla;
    private boolean contacto = true, abiertaPorCarro;
    int pendiente = -1;
    /** Cuándo se abre y se cierra la cámara: todo está en {@link Reglas}; aquí solo se obedece. */
    final Reglas reglas = new Reglas();
    private String marcha = "";
    private SensorManager sensores;
    Tipo tipo;
    private int mira = Calibracion.TRA;   // en 1080p, la cámara que se está recibiendo: en espera, la de atrás, para que la reversa sea inmediata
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
        // el 360 es siempre de 720p (decisión del dueño, 02-01-2027). Si quedó guardado un modo de 1080p de las pruebas, se quita: encendía sin 360
        if (aj.num("tipo_camara") > 3) { aj.poner("tipo_camara", 0); Registro.anotar("quedaba guardado un modo de 1080p: se vuelve a 720p con 360"); }
        tipo = Tipo.de(aj);
        almacen = new Almacen(this);
        cal = almacen.cargar();
        if (cal == null && almacen.calibracionNueva() != null) try { cal = almacen.importar(almacen.calibracionNueva()); } catch (Exception e) { Log.w("Servicio", "calibración del USB", e); }
        traerCalibracion();
        nuevaImagen();
        reponer();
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
        Memoria.olvidar();
        IntentFilter q = new IntentFilter(Intent.ACTION_SCREEN_OFF); q.addAction(Intent.ACTION_SCREEN_ON);
        registerReceiver(reposo, q);
        cam = new CamAparte(this);
        yo = this;
        abrirCamara();
        cam.revisar();
    }

    /** Si el USB trae una calibración más nueva, se pone sola: el dueño la dejó en el USB para eso y se quedaba con la antigua sin saberlo. */
    private void traerCalibracion() {
        File f = almacen.calibracionMasNueva();
        if (f == null) return;
        try { calibrar(almacen.importar(f)); Registro.anotar("calibración más nueva traída del USB: " + cal.fecha); } catch (Exception e) { Registro.falla("calibración del USB", e); }
    }

    private void nuevaImagen() {
        imagen = new SurfaceTexture(false);
        imagen.setDefaultBufferSize(tipo.ancho, tipo.alto);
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
        camara = new Camara(this, tipo, mira, pantallaS, grabador, (viva, error) -> ui.post(() -> {
            if (este != turno) return;
            if (viva != camaraViva || error != null && !error.equals(camaraError)) Registro.anotar("cámara: " + (viva ? "con imagen" : error));
            camaraViva = viva; camaraError = error; if (viva) grabarSiToca(); else grabador.parar(); avisar();
            if (viva) avisarUna();
        }));
        camara.mostrar(pantalla != null);
        abrirCamara();
    }
    private void desarmar() { if (camara != null) camara.terminar(); if (grabador != null) grabador.terminar(); camara = null; grabador = null; }

    /** La persona eligió otro tipo de cámara: se suelta todo y se arma de nuevo con el tamaño que toca. */
    void cambiarTipo() {
        Tipo t = Tipo.de(aj);
        if (t.cual == tipo.cual) return;
        Registro.anotar("tipo de cámara: " + t.modo);
        tipo = t; camaraViva = false; camaraError = "Cambiando el tipo de cámara";
        desarmar(); avisar();
        ui.postDelayed(() -> { if (yo != this || camara != null) return; nuevaImagen(); montar(); if (pantalla != null) pantalla.imagen(); }, 500);   // que la anterior termine de cerrarse
    }
    /** Solo en 1080p: qué cámara se quiere ver. Avisa con {@link Pantalla#una} cuando ya llega. */
    void mirar(int c) {
        if (tipo.juntas) return;
        mira = c;
        if (camara == null) return;
        if (camara.recibe == c) avisarUna(); else camara.mirar(c);
    }
    /** Solo si lo que llega es de verdad la cámara pedida: nunca mostrar una con el nombre de otra. */
    private void avisarUna() { if (!tipo.juntas && camaraViva && pantalla != null && camara != null && camara.recibe == mira) pantalla.una(mira); }

    void calibrar(Calibracion k) { cal = k; if (pantalla != null) pantalla.calibrada(k); }

    @Override public int onStartCommand(Intent i, int f, int id) { abrirCamara(); return START_STICKY; }

    @Override public void onDestroy() {
        yo = null;
        if (cam != null) cam.terminar();
        unregisterReceiver(carro); unregisterReceiver(memoria); unregisterReceiver(reposo); sensores.unregisterListener(this);
        ui.removeCallbacksAndMessages(null);
        turno++; desarmar();
        super.onDestroy();
    }

    /** Otra pantalla ({@link PruebaCamara}) necesita la cámara para ella sola. */
    private static volatile boolean prestada;
    static void prestar(boolean si) {
        prestada = si;
        Servicio s = yo;
        if (s != null) s.ui.post(() -> {
            if (s.cam != null) { if (si) s.cam.revisar(); else s.cam.deNuevo(); }
            if (!si) { s.abrirCamara(); return; }
            if (s.grabador != null) s.grabador.parar();
            if (s.camara != null) s.camara.cerrar();
            s.camaraViva = false; s.camaraError = "Probando una cámara"; s.avisar();
        });
    }
    /** La prueba de una cámara se cortó a la mitad (se apagó el carro): antes de abrir se repone el modo de las cuatro. */
    private boolean reponer() {
        if (prestada || !ModoSensor.pendiente(this)) return false;
        prestada = true;
        new Thread(() -> { ModoSensor.restaurar(getApplicationContext()); prestar(false); }, "modo-camaras").start();
        return true;
    }

    /** Cam puede abrirse: hay contacto y nadie está probando cámaras. */
    boolean libreParaCam() { return contacto && !prestada; }
    /** Cam le quitó la imagen: se cierra y se abre de nuevo. */
    void reabrir360() { if (camara == null || prestada) return; camara.cerrar(); ui.postDelayed(this::abrirCamara, 500); }

    void abrirCamara() { if (!prestada && camara != null && contacto && checkSelfPermission("android.permission.CAMERA") == PackageManager.PERMISSION_GRANTED) camara.abrir(); }

    // ======================= cuándo no se graba, para no gastar la batería (pedido del dueño) =======================
    /** Lleva un rato en P. Sin saber la palanca, sigue valiendo lo último que se supo. */
    private volatile boolean estacionado;
    private boolean enP, dormida;
    private long dormidaEn;
    private final Runnable estaciono = () -> { estacionado = true; Registro.anotar("estacionado: se deja de grabar"); regrabar(); };
    boolean puedeGrabar() { return contacto && !estacionado && !dormida; }
    boolean estacionado() { return estacionado; }
    private void regrabar() { grabarSiToca(); if (cam != null) cam.revisar(); avisar(); }
    private void mirarEstacionado() {
        boolean anda = auto.sabeVelocidad && auto.velocidad > 0;
        if (auto.palanca.isEmpty() && !anda) return;
        boolean p = "P".equals(auto.palanca) && !anda;
        if (p == enP) return;
        enP = p; ui.removeCallbacks(estaciono);
        if (p) ui.postDelayed(estaciono, aj.num("espera_estacionado") * 1000L);
        else if (estacionado) { estacionado = false; Registro.anotar("en marcha: se vuelve a grabar"); regrabar(); }
    }
    /** La pantalla se apaga cuando la radio se duerme. Si el carro va andando, solo apagaron la pantalla y se sigue. */
    private final BroadcastReceiver reposo = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) {
        boolean d = Intent.ACTION_SCREEN_OFF.equals(i.getAction()) && !(auto.sabeVelocidad && auto.velocidad > 0);
        if (d == dormida) return;
        dormida = d;
        long ya = android.os.SystemClock.elapsedRealtime();
        if (d) dormidaEn = ya; else if (ya - dormidaEn > 60000) recienEncendida();
        Registro.anotar(d ? "la radio descansa: se deja de grabar" : "la radio despertó");
        regrabar();
    } };
    /** Cuenta como encender la radio: se vuelve a elegir la memoria y se espera un poco antes de grabar. */
    private void recienEncendida() {
        encendido = android.os.SystemClock.elapsedRealtime();
        Memoria.olvidar(); estacionado = false; enP = false; ui.removeCallbacks(estaciono);
    }

    private long encendido = android.os.SystemClock.elapsedRealtime();
    private final Runnable grabarLuego = this::grabarSiToca;
    /** Graba solo, pero no en los primeros segundos: al encender, la radio está ocupada con lo demás. */
    void grabarSiToca() {
        ui.removeCallbacks(grabarLuego);
        if (grabador == null) return;
        if (tipo.cual > 3 || !aj.si("grabar") || !Camara.GRABA || !camaraViva || !puedeGrabar()) { grabador.parar(); return; }
        long falta = encendido + aj.num("espera_grabar") * 1000L - android.os.SystemClock.elapsedRealtime();
        if (falta > 0) ui.postDelayed(grabarLuego, falta); else grabador.empezar();
    }

    // ======================= pantalla =======================
    void conectar(Pantalla p) {
        pantalla = p;
        if (pendiente < 0 && !abiertaPorCarro && !pausada) { reglas.aMano(); Registro.anotar("abierta a mano: no se quita sola"); }
        pausada = false;
        if (camara != null) camara.mostrar(true);
        p.carro(auto);
        if (pendiente >= 0) { p.ir(pendiente); pendiente = -1; }
        avisarUna();
        p.estado();
    }
    /** Se abrió una ventana de ajustes encima: al volver sigue todo igual. */
    private boolean pausada, cambiada;
    void pausar(Pantalla p) { if (pantalla == p) { pantalla = null; pausada = true; if (camara != null) camara.mostrar(false); } }
    void desconectar(Pantalla p) { if (pantalla == p) { pantalla = null; mirar(Calibracion.TRA); if (camara != null) camara.mostrar(false); ui.removeCallbacks(alFondo);
        abiertaPorCarro = cambiada = false;
        if (reglas.actual() != Reglas.Regla.NADA) Registro.anotar("la persona quitó la cámara (" + reglas.porque() + ")");
        reglas.quitar();
    } }
    /** La persona tocó algo: la pantalla ya no se cierra sola al terminar la maniobra. */
    /** Eligió una vista: esa es la suya, aunque el carro la hubiera cambiado. */
    void eligio() { cambiada = false; }
    void tocada() { abiertaPorCarro = false; ui.removeCallbacks(alFondo); }

    private final Runnable alFondo = () -> { if (pantalla != null && reglas.actual() == Reglas.Regla.NADA) { abiertaPorCarro = false; pantalla.alFondo(); } };

    private void avisar() { getSystemService(NotificationManager.class).notify(1, aviso(textoEstado())); if (pantalla != null) pantalla.estado(); }

    String textoEstado() {
        if (!camaraViva) return camaraError == null ? "Cámara apagada" : camaraError;
        if (grabador == null) return "Sin grabar";
        if (grabador.rendido()) return "Esta radio no pudo grabar";
        switch (grabador.estado) {
            case GRABANDO: return "Grabando";
            case SIN_MEMORIA: case SIN_ESPACIO: return "Sin grabar";   // lo más viejo se borra solo: aquí solo se llega si todo está lleno de otras cosas
            case ERROR: return "No se pudo grabar, reintentando";
            default: if (estacionado && aj.si("grabar")) return "En pausa: estacionado";
                return tipo.cual < 4 && aj.si("grabar") && Camara.GRABA ? "Lista" : "Grabación apagada";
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
        mirarEstacionado();
        decidir();
        if (pantalla != null) pantalla.carro(auto);
    }
    /** El launcher le cuenta lo que lee del carro, en la misma forma que los avisos de la radio. Devuelve si la cámara está lista. */
    public static boolean contar(android.os.Bundle b) { Servicio s = yo; if (s == null || s.cal == null && !s.camaraViva) return false; s.avisar(b); return true; }

    /** Otra pantalla tapó la cámara estando en reversa: se abre de nuevo, atrás. */
    public static boolean reabrirReversa() {
        Servicio s = yo;
        if (s == null || abridor == null || !s.auto.reversa() || !s.aj.si("abrir_reversa")) return false;
        s.reglas.retomar(); s.pendiente = Vistas.ATRAS; s.abiertaPorCarro = true; abridor.abrir(); return true;
    }

    private final BroadcastReceiver memoria = new BroadcastReceiver() { @Override public void onReceive(Context c, Intent i) {
        if (Intent.ACTION_MEDIA_EJECT.equals(i.getAction()) && Memoria.usa(i.getData() == null ? null : i.getData().getPath())) {
            Registro.anotar("se quitó el USB: se sigue grabando en la radio");
            if (grabador != null) grabador.parar();
            if (cam != null) { cam.grabador.parar(); ui.postDelayed(cam::revisar, 2500); }
        }
        ui.postDelayed(Servicio.this::grabarSiToca, 2500);
        if (Intent.ACTION_MEDIA_MOUNTED.equals(i.getAction())) ui.postDelayed(Servicio.this::traerCalibracion, 2000);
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
        if (si) recienEncendida();
        if (!si) reglas.apagado();
        if (cam != null) cam.contacto(si);
        ui.removeCallbacks(abrirLuego);
        if (si) ui.postDelayed(abrirLuego, aj.num("espera_camara") * 1000L);
        else { if (grabador != null) grabador.parar(); if (camara != null) camara.cerrar(); camaraViva = false; camaraError = "Carro apagado"; avisar(); }
    }
    private final Runnable abrirLuego = this::abrirCamara;

    private Reglas.Carro comoVa() {
        Reglas.Carro c = new Reglas.Carro();
        // de P a D se pasa por R un instante: mientras no se confirme, vale la marcha anterior
        if (auto.reversa()) marcha = "R"; else if (!auto.exacta) marcha = ""; else if (!"R".equals(auto.palanca)) marcha = auto.palanca;
        c.marcha = marcha; c.frenoMano = auto.frenoMano;
        c.velocidad = auto.velocidad; c.sabeVelocidad = auto.sabeVelocidad;
        c.izquierda = auto.izquierda; c.derecha = auto.derecha; c.emergencia = auto.emergencia; c.puerta = auto.puertas(); c.cerca = auto.radarMinimo();
        return c;
    }
    private void ajustarReglas() {
        Reglas.Numeros n = reglas.n;
        n.reversa = aj.si("abrir_reversa"); n.direccional = aj.si("abrir_direccional"); n.emergencia = aj.si("abrir_emergencia"); n.puerta = aj.si("abrir_puerta"); n.despacio = aj.si("abrir_lento");
        n.maniobraHasta = aj.num("maniobra_hasta"); n.direccionalHasta = aj.num("abrir_hasta"); n.cercaCm = aj.num("abrir_radar");
        n.despacioAbre = aj.num("lento_abre"); n.despacioCierra = aj.num("lento_cierra"); n.despacioRearma = aj.num("lento_rearma");
        n.esperaReversa = aj.num("espera_reversa"); n.esperaDireccional = aj.num("espera_direccional");
    }

    private void decidir() {
        ajustarReglas();
        Reglas.Regla antes = reglas.actual();
        Reglas.Decision d = reglas.mirar(comoVa());
        if (d.derecho && pantalla != null) pantalla.derecho();
        if (!d.cambio) return;
        Registro.anotar("regla " + d.regla + " · " + d.porque + (d.porque.startsWith("Terminó la maniobra") ? " · velocidad máxima durante la maniobra: " + Math.round(reglas.maxima) + " km/h" : ""));
        ui.removeCallbacks(alFondo);
        if (d.regla != Reglas.Regla.NADA) {
            if (pantalla != null) {
                boolean mano = reglas.abiertaAMano();
                if (mano && (d.regla == Reglas.Regla.DESPACIO || d.regla == Reglas.Regla.MANIOBRA && !cambiada)) { devolverVista(); return; }   // abierta a mano y yendo despacio: no se le cambia la vista
                if (d.vista == Reglas.MISMA || d.regla == Reglas.Regla.DESPACIO && antes == Reglas.Regla.NADA) return;
                if (mano && !cambiada) { cambiada = true; pantalla.recordar(); }
                pantalla.ir(d.vista); return;
            }
            if (!reglas.puedeAbrir() || d.vista == Reglas.MISMA) return;
            pendiente = d.vista; abiertaPorCarro = true;
            if (abridor != null) { abridor.abrir(); return; }
            startActivity(new Intent().setClassName(this, "pe.radio.orbita360.Principal").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP).putExtra("carro", true));
            return;
        }
        pendiente = -1;
        if (reglas.abiertaAMano()) { devolverVista(); return; }
        boolean cierra = abiertaPorCarro || d.cerrarSiempre;
        if (pantalla != null && (!cierra || d.cerrarEn > 1000)) pantalla.ir(Vistas.ADELANTE);
        if (cierra) ui.postDelayed(alFondo, Math.max(0, d.cerrarEn));
    }
    /** Lo que pidió el carro terminó: vuelve la vista que había elegido la persona. */
    private void devolverVista() { if (cambiada && pantalla != null) { cambiada = false; pantalla.volver(); } }

    /** Qué regla manda ahora y la lista completa, para verlas desde la vista previa. */
    public static String reglasJson() {
        Servicio s = yo;
        try {
            org.json.JSONArray l = new org.json.JSONArray();
            for (Reglas.Regla x : Reglas.Regla.values()) l.put(new org.json.JSONObject().put("id", x.name()).put("cuando", x.cuando).put("hace", x.hace));
            org.json.JSONObject o = new org.json.JSONObject().put("lista", l);
            if (s != null) o.put("regla", s.reglas.actual().name()).put("porque", s.reglas.porque()).put("maniobra", s.reglas.enManiobra()).put("abierta", s.pantalla != null)
                    .put("numeros", new org.json.JSONObject().put("maniobra", s.reglas.n.maniobraHasta).put("abre", s.reglas.n.despacioAbre).put("cierra", s.reglas.n.despacioCierra).put("rearma", s.reglas.n.despacioRearma));
            return o.toString();
        } catch (org.json.JSONException e) { return "{}"; }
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
        if (cam != null) cam.grabador.proteger();
        Log.i("Servicio", "golpe de " + d + " m/s²: el video queda protegido");
        if (pantalla != null) pantalla.estado();
    }
    @Override public void onAccuracyChanged(Sensor s, int a) { }

    /** Arranca con la radio. */
    public static final class Arranque extends BroadcastReceiver { @Override public void onReceive(Context c, Intent i) { if (Intent.ACTION_BOOT_COMPLETED.equals(i.getAction())) iniciar(c); } }
}
