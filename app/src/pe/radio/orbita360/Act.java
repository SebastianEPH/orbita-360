package pe.radio.orbita360;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageInstaller;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Busca el último Release en GitHub y lo instala encima. */
final class Act {
    private static final String REPO = "SebastianEPH/orbita-360", WEB = "https://github.com/" + REPO + "/releases", ACTION_STATUS = "pe.radio.orbita360.INSTALL_STATUS";

    private final Activity act;
    private final int style = android.R.style.Theme_Material_Dialog_Alert;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private AlertDialog progress;

    Act(Activity act) { this.act = act; }

    public static String currentVersion(Context c) {
        try { return c.getPackageManager().getPackageInfo(c.getPackageName(), 0).versionName; }
        catch (Exception e) { return "?"; }
    }

    void check() {
        progress = new AlertDialog.Builder(act, style).setTitle("Buscar actualización").setMessage("Consultando GitHub…").setCancelable(false).show();
        new Thread(() -> {
            try {
                String tag, notas = "", apk = null;
                try {
                    JSONObject rel = new JSONObject(new String(get("https://api.github.com/repos/" + REPO + "/releases/latest"), "UTF-8"));
                    tag = rel.getString("tag_name");
                    notas = rel.optString("body", "");
                    JSONArray as = rel.getJSONArray("assets");
                    for (int i = 0; i < as.length(); i++) if (as.getJSONObject(i).getString("name").endsWith(".apk")) apk = as.getJSONObject(i).getString("browser_download_url");
                } catch (Exception e) {
                    // La API de GitHub admite pocas consultas por hora; la página web no tiene ese límite
                    tag = ultimaPorWeb();
                    if (tag == null) { fail("Todavía no hay ninguna versión publicada."); return; }
                    apk = WEB + "/download/" + tag + "/Orbita360-" + tag + ".apk";
                    if (!existe(apk)) apk = null;
                }
                final String t = tag, n = notas, u = apk;
                ui.post(() -> publicada(t, n, u));
            } catch (Exception e) { fail("No se pudo consultar GitHub. Revisa que la radio tenga internet.\n\n" + e.getMessage()); }
        }).start();
    }

    private void publicada(String tag, String notas, String apk) {
        progress.dismiss();
        if (act.isFinishing()) return;
        String mia = "v" + currentVersion(act);
        if (apk == null) { fail("La versión " + tag + " todavía no tiene APK publicado. Intenta en unos minutos."); return; }
        if (tag.equals(mia)) { fail("Estás al día (" + mia + ")."); return; }
        new AlertDialog.Builder(act, style).setTitle("Nueva versión " + tag + " (tienes " + mia + ")").setMessage(notas.isEmpty() ? "¿Instalarla ahora?" : notas)
                .setNegativeButton("Ahora no", null).setPositiveButton("Descargar e instalar", (d, w) -> download(apk)).show();
    }

    private void download(final String apkUrl) {
        // Android 8+: la app necesita permiso para "instalar apps desconocidas" (se pide una sola vez).
        if (Build.VERSION.SDK_INT >= 26 && !act.getPackageManager().canRequestPackageInstalls()
                && act.checkSelfPermission("android.permission.INSTALL_PACKAGES") != android.content.pm.PackageManager.PERMISSION_GRANTED) {
            new AlertDialog.Builder(act, style).setTitle("Falta un permiso")
                    .setMessage("Para actualizarse solo, la app necesita permiso para instalar apps.\n\n"
                            + "Activa \"Permitir de esta fuente\" en la pantalla que se abrirá, vuelve atrás "
                            + "y pulsa otra vez \"Buscar actualización\".")
                    .setPositiveButton("Abrir permiso", new DialogInterface.OnClickListener() {
                        public void onClick(DialogInterface d, int w) {
                            act.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                    Uri.parse("package:" + act.getPackageName())));
                        }
                    }).setNegativeButton("Cancelar", null).show();
            return;
        }
        progress = new AlertDialog.Builder(act, style).setTitle("Descargando actualización")
                .setMessage("0 %").setCancelable(false).show();
        new Thread(new Runnable() {
            public void run() {
                PackageInstaller.Session session = null;
                try {
                    HttpURLConnection c = open(apkUrl);
                    long total = c.getContentLength();
                    PackageInstaller pi = act.getPackageManager().getPackageInstaller();
                    PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                    sp.setAppPackageName(act.getPackageName());
                    session = pi.openSession(pi.createSession(sp));
                    InputStream in = c.getInputStream();
                    OutputStream out = session.openWrite("orbita360.apk", 0, total);
                    byte[] buf = new byte[64 * 1024];
                    long done = 0;
                    int n, lastPct = -1;
                    while ((n = in.read(buf)) > 0) {
                        out.write(buf, 0, n);
                        done += n;
                        final int pct = total > 0 ? (int) (done * 100 / total) : -1;
                        if (pct != lastPct) {
                            lastPct = pct;
                            ui.post(new Runnable() { public void run() { progress.setMessage(pct >= 0 ? pct + " %" : "Descargando…"); } });
                        }
                    }
                    session.fsync(out);
                    out.close();
                    in.close();
                    ui.post(new Runnable() { public void run() { progress.setMessage("Instalando…"); } });
                    listenForResult();
                    Intent status = new Intent(ACTION_STATUS).setPackage(act.getPackageName());
                    session.commit(PendingIntent.getBroadcast(act, 0, status, PendingIntent.FLAG_UPDATE_CURRENT).getIntentSender());
                    session.close();
                } catch (Exception e) {
                    if (session != null) session.abandon();
                    fail("Falló la descarga: " + e.getMessage());
                }
            }
        }).start();
    }

    private void listenForResult() {
        act.getApplicationContext().registerReceiver(new BroadcastReceiver() {
            public void onReceive(Context c, Intent i) {
                int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
                if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                    // Android muestra su pantalla de confirmación; al aceptar, la app se reinicia ya actualizado.
                    Intent confirm = (Intent) i.getParcelableExtra(Intent.EXTRA_INTENT);
                    if (confirm != null) act.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
                    return;
                }
                try { c.unregisterReceiver(this); } catch (Exception e) { }
                if (st != PackageInstaller.STATUS_SUCCESS)
                    fail("Android no instaló la actualización: " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE));
                else if (progress != null) progress.dismiss();
            }
        }, new IntentFilter(ACTION_STATUS));
    }

    private void fail(final String msg) {
        ui.post(new Runnable() {
            public void run() {
                if (progress != null) progress.dismiss();
                if (act.isFinishing()) return;
                new AlertDialog.Builder(act, style).setTitle("Actualización").setMessage(msg).setPositiveButton("OK", null).show();
            }
        });
    }

    /** La página «último Release» redirige a …/tag/vX: de ahí sale el número. Null si no hay ninguno. */
    private static String ultimaPorWeb() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(WEB + "/latest").openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(15000); c.setReadTimeout(30000);
        int r = c.getResponseCode();
        String l = c.getHeaderField("Location");
        c.disconnect();
        if (l != null && l.contains("/tag/")) return l.substring(l.lastIndexOf('/') + 1);
        if (r == 404 || l != null) return null;
        throw new Exception("GitHub no respondió (HTTP " + r + ")");
    }

    private static boolean existe(String url) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod("HEAD"); c.setConnectTimeout(15000); c.setReadTimeout(30000);
            boolean si = c.getResponseCode() == 200;
            c.disconnect();
            return si;
        } catch (Exception e) { return false; }
    }

    private static HttpURLConnection open(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setRequestProperty("User-Agent", "Orbita-360");
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setInstanceFollowRedirects(true);
        if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
        return c;
    }

    private static byte[] get(String url) throws Exception {
        InputStream in = open(url).getInputStream();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0) bo.write(b, 0, n);
        in.close();
        return bo.toByteArray();
    }
}
