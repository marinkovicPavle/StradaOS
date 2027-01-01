package com.stradaos.launcher;

import android.app.ActivityManager;
import android.content.ComponentName;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import java.util.List;

/**
 * StradaOS ostaje napred i bez pristupačnosti.
 *
 * Neke jedinice (wwc2) pri gašenju kontakta prinudno zaustave aplikacije, a Android tada briše njihovu pristupačnost sa
 * spiska uključenih. Tako posle svakog paljenja nema ko da skloni fabrički meni, a aplikacija pristupačnost ne sme sama
 * da uključi. Zato se ovde, dok pristupačnost ne radi, prati koji je zadatak napred.
 *
 * Android 5 do 8.1 običnoj aplikaciji na spisku zadataka pokazuje samo dve vrste: njene i zadatak početnog ekrana, od
 * najskorije aktivnog. Kad je napred neka druga aplikacija, prvi je zadatak StradaOS-a; kad je napred fabrički meni, prvi
 * je njegov. Od Androida 9 redosled više nije pouzdan, pa tamo ostaje samo pristupačnost (NotifArt).
 *
 * Pravila su ista kao u NotifArt: vraća se samo sa fabričkog menija, i ne ako ga je vozač otvorio iz StradaOS-a.
 */
final class HomeWatch {
    private HomeWatch() { }

    /** Često odmah po izlasku iz StradaOS-a (taster Početak), ređe dok je druga aplikacija dugo otvorena. */
    private static final long FAST_MS = 400, SLOW_MS = 1000, FAST_FOR_MS = 15000;

    private static final Handler ui = new Handler(Looper.getMainLooper());
    // samo glavna nit
    private static Context app;
    private static boolean on;
    private static long since, lastWall;
    /** Koliko puta je StradaOS vraćen ovim putem, za „Stanje launchera". */
    static volatile int count;

    static boolean supported() { return !Canal.PLAY && Build.VERSION.SDK_INT >= 21 && Build.VERSION.SDK_INT <= 27; }

    /** Zove se kad StradaOS prestane da se vidi, pri paljenju i kad pristupačnost stane; sme više puta zaredom. */
    static void start(final Context c) {
        if (!supported()) return;
        ui.post(new Runnable() { public void run() {
            app = c.getApplicationContext();
            since = SystemClock.elapsedRealtime();
            if (on || !needed()) return;
            on = true;
            ui.postDelayed(tick, FAST_MS);
        }});
    }

    private static boolean needed() { return !NotifArt.running && !Main.isFront() && NotifArt.guardOn(app); }

    private static final Runnable tick = new Runnable() { public void run() {
        on = needed();
        if (!on) return;   // ponovo ga pokreće Main kad ode sa ekrana
        if (!NotifArt.factoryAllowed && factoryInFront(app) && NotifArt.back(app, "zadatak")) count++;
        ui.postDelayed(this, SystemClock.elapsedRealtime() - since < FAST_FOR_MS ? FAST_MS : SLOW_MS);
    }};

    /**
     * Fabrički meni je na ekranu. Bez zadatka StradaOS-a na spisku redosled ne govori ništa (druga aplikacija se ne vidi),
     * a ne govori ni kad se sat vrati unazad, jer Android vreme poslednje aktivnosti meri satom. U oba slučaja: ne dirati.
     */
    static boolean factoryInFront(Context c) {
        long now = System.currentTimeMillis();
        if (now < lastWall - 1000) return false;
        lastWall = Math.max(lastWall, now);
        try {
            List<ActivityManager.RunningTaskInfo> l = ((ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getRunningTasks(20);
            if (l == null || l.isEmpty() || !isFactory(c, l.get(0).topActivity)) return false;
            for (ActivityManager.RunningTaskInfo t : l) if (t.baseActivity != null && c.getPackageName().equals(t.baseActivity.getPackageName())) return true;
        } catch (Throwable ignored) { }
        return false;
    }

    /** Dovoljan je paket: na spisku su samo zadaci početnog ekrana, a fabrički meni ume da otvori i svoju drugu stranu. */
    private static boolean isFactory(Context c, ComponentName n) {
        if (n == null || n.getPackageName().equals(c.getPackageName())) return false;
        for (String h : NotifArt.otherHomes(c)) if (h.startsWith(n.getPackageName() + "/")) return true;
        return false;
    }
}
