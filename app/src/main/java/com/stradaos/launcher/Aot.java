package com.stradaos.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.os.Build;
import android.util.Log;

import java.io.InputStream;

/**
 * Jednom posle svake instalacije zamoli Android da StradaOS prevede u mašinski kod (`cmd package compile`, samo ovaj paket).
 * Android 7 do 9 to inače radi noću, kad uređaj miruje na punjaču, a ekran u autu tad nema struju: aplikacija iz APK-a
 * zato ostane da se tumači u hodu, što se na četiri slaba jezgra oseti pri paljenju. Radi u pozadini, slabim prioritetom,
 * i važi od sledećeg otvaranja. Ako ekran ne dozvoli, sve ostaje kako je bilo.
 */
final class Aot {
    private Aot() { }

    private static final String P = "aot_done", P_LOG = "aot_log";
    private static boolean started;

    static void maybe(final Context c) {
        if (started || Build.VERSION.SDK_INT < 24 || Build.VERSION.SDK_INT > 28 || !Lite.on()) return;
        final SharedPreferences p = c.getSharedPreferences("launcher", 0);
        final long stamp;
        try {
            PackageInfo i = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            stamp = i.lastUpdateTime;
        } catch (Throwable e) { return; }
        if (p.getLong(P, 0) == stamp) return;
        started = true;
        // upisuje se pre pokušaja: ako nešto zapne, ne ponavlja se pri svakom paljenju
        p.edit().putLong(P, stamp).apply();
        final String pkg = c.getPackageName();
        Thread t = new Thread(new Runnable() {
            public void run() {
                long t0 = android.os.SystemClock.elapsedRealtime();
                String out;
                try {
                    Process pr = new ProcessBuilder("cmd", "package", "compile", "-m", "speed", "-f", pkg).redirectErrorStream(true).start();
                    pr.getOutputStream().close();
                    InputStream in = pr.getInputStream();
                    java.io.ByteArrayOutputStream b = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[512];
                    int n;
                    while ((n = in.read(buf)) > 0 && b.size() < 4096) b.write(buf, 0, n);
                    out = b.toString("UTF-8").trim() + " (" + pr.waitFor() + ")";
                } catch (Throwable e) { out = String.valueOf(e); }
                out = out.replace('\n', ' ') + " · " + (android.os.SystemClock.elapsedRealtime() - t0) / 1000 + " s";
                Log.i("StradaOS", "prevod u mašinski kod: " + out);
                p.edit().putString(P_LOG, out).apply();
            }
        }, "aot");
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /** Za dijagnostiku. */
    static String report(Context c) {
        return "RAM: " + Lite.ramMb() + " MB" + (Lite.on() ? " (skromna jedinica)" : "") + " · prevod u mašinski kod: "
            + c.getSharedPreferences("launcher", 0).getString(P_LOG, "nije rađen");
    }
}
