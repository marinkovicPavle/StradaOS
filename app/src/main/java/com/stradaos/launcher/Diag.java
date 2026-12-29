package com.stradaos.launcher;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.pm.ActivityInfo;
import android.os.Build;
import android.os.Environment;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.util.List;
import java.util.Locale;

/**
 * Izveštaj za podršku: folder StradaDiag u memoriji ekrana, nekoliko tekstualnih fajlova.
 *
 * Na USB se ništa ne upisuje i APK-ovi se ne kopiraju. Ranije je izvoz kopirao skoro sve fabričke aplikacije (338 MB na
 * wwc2 jedinici), pa sve to još jednom na USB sa kog je svirala muzika. Verovatno je za vreme tog upisa 2026-12-29 pao
 * USB drajver jedinice, posle čega se restartovala. Aplikacije se, kad zatrebaju, izvoze posebno ({@link BtExport}).
 */
public class Diag {

    static final String[] KEYS = {"bt", "blue", "music", "audio", "media", "radio", "mcu", "car", "avrcp",
            "a2dp", "goc", "syu", "can", "phone", "dial", "aux", "service", "launcher", "setting", "auto", "nav",
            "conn", "usb", "easy", "carbit", "link"};

    /** Vraća folder u kom je izveštaj. Fajlovi su uvek istog imena, pa se izveštaji ne gomilaju. */
    public static String export(Context c) {
        File out = new File(Canal.PLAY ? Store.root() : Environment.getExternalStorageDirectory(), "StradaDiag");
        out.mkdirs();
        // bez dozvole za memoriju (Android 6+ je traži posebno): u folder aplikacije, koji je ne traži (Android 4.4+)
        if (!out.canWrite()) {
            File app = c.getExternalFilesDir(null);
            if (app != null) { out = new File(app, "StradaDiag"); out.mkdirs(); }
        }
        PackageManager pm = c.getPackageManager();
        PrintWriter w = null;
        try {
            w = new PrintWriter(new FileOutputStream(new File(out, "info.txt")));
            w.println("Build: " + Build.MANUFACTURER + " / " + Build.MODEL + " / " + Build.DEVICE + " / " + Build.PRODUCT);
            w.println("Android: " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ") " + Build.DISPLAY);
            w.println("Fingerprint: " + Build.FINGERPRINT);
            w.println();
            w.println(NoAsk.report(c));
            w.println(Aot.report(c));
            w.println(Wwc2.report(c));
            List<ApplicationInfo> list = pm.getInstalledApplications(0);
            for (ApplicationInfo ai : list) {
                String label = String.valueOf(pm.getApplicationLabel(ai));
                boolean sys = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                w.println((sys ? "[sys] " : "[usr] ") + ai.packageName + " | " + label + " | " + ai.sourceDir);
                String key = (ai.packageName + " " + label).toLowerCase(Locale.US);
                boolean want = false;
                for (String k : KEYS) if (key.contains(k)) { want = true; break; }
                if (ai.packageName.startsWith("com.google.") || ai.packageName.equals(c.getPackageName())) want = false;
                if (!want) continue;
                try {
                    PackageInfo pi = pm.getPackageInfo(ai.packageName,
                            PackageManager.GET_SERVICES | PackageManager.GET_RECEIVERS | PackageManager.GET_PROVIDERS);
                    if (pi.services != null) for (ServiceInfo si : pi.services) w.println("      service  " + si.name + (si.exported ? " (exported)" : ""));
                    if (pi.receivers != null) for (ActivityInfo ri : pi.receivers) w.println("      receiver " + ri.name + (ri.exported ? " (exported)" : ""));
                    if (pi.providers != null) for (android.content.pm.ProviderInfo pr : pi.providers) w.println("      provider " + pr.name + " auth=" + pr.authority);
                } catch (Throwable ignored) { }
            }
        } catch (Throwable e) {
            if (w != null) w.println("ERROR: " + e);
        } finally {
            if (w != null) w.close();
        }
        // Bluetooth: servicios corriendo y eventos recientes (sirve para dar soporte a otras marcas)
        PrintWriter bw = null;
        try {
            bw = new PrintWriter(new FileOutputStream(new File(out, "bluetooth.txt")));
            bw.println("App Bluetooth Clinkway: " + (BtBridge.available(c) ? "sí" : "no") + " · activaciones: " + BtBridge.activations);
            bw.println("Pantalla FYT: " + (Fyt.detect(c) ? "sí (plataforma " + Fyt.platform() + ")" : "no") + " · luces (car_mode): " + Fyt.lights(c));
            bw.println();
            bw.println("Servicios corriendo ahora (haz el diagnóstico con el celular sonando por Bluetooth):");
            android.app.ActivityManager am = (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            List<android.app.ActivityManager.RunningServiceInfo> rs = am.getRunningServices(300);
            if (rs != null) for (android.app.ActivityManager.RunningServiceInfo r : rs) {
                bw.println("  " + r.service.flattenToShortString() + (r.foreground ? " [primer plano]" : "") + (r.started ? " [iniciado]" : "") + " clientes=" + r.clientCount);
            }
            bw.println();
            bw.println("Eventos Bluetooth de StradaOS:");
            bw.println(BtBridge.logText());
            bw.println();
            bw.println(Hcn.report());
            bw.println(Tw.report());
            bw.println("Volver a StradaOS al tocar Inicio: " + (NotifArt.guardOn(c) ? "activado" : "apagado")
                + " · accesibilidad " + (NotifArt.running ? "activa" : "apagada") + " · veces " + NotifArt.guardCount
                + " · launchers de fábrica " + NotifArt.otherHomes(c));
            bw.println("Bluetooth del sistema (AVRCP): " + NowPlaying.avrcpCount + " avisos · último: " + NowPlaying.avrcpLast);
        } catch (Throwable e) {
            if (bw != null) bw.println("ERROR: " + e);
        } finally {
            if (bw != null) bw.close();
        }
        return out.getAbsolutePath();
    }
}
