package com.stradaos.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

/**
 * «Abrir StradaOS al encender»: para pantallas que siempre arrancan en su menú de fábrica (funciona en Android 4 a 9).
 *
 * Pored običnog paljenja (BOOT_COMPLETED) sluša i buđenje MediaTek jedinica iz sna (IPO) i signale paljenja kontakta
 * (ACC) kod nekih proizvođača, po listi iz LiteDash-a (BootLaunch.kt, GPL-3.0, github.com/IrvingGuerra/litedash).
 * Signali wwc2 jedinica idu preko Wwc2, koji preskače kratak nestanak kontakta dok se motor vergla.
 * Čeka 3 s da sistem otvori svoj launcher pa izlazi ispred njega; više signala zaredom otvara samo jednom.
 * Posle otvaranja proverava da li je StradaOS zaista na ekranu, a HomeWatch ga vraća ako preko njega dođe fabrički meni.
 * Pamti poslednji signal (Podešavanja → Sistem → „Poslednje paljenje") da se vidi šta ekran šalje.
 * Lista mora da se poklapa sa intent-filterom u AndroidManifest.xml.
 */
public class BootReceiver extends BroadcastReceiver {
    static final String P_ACTION = "boot_last_action", P_OK = "boot_last_ok";
    private static final String P_UP = "boot_last_up", P_BOOT = "boot_last_id";
    private static final long DELAY_MS = 3000, DEBOUNCE_MS = 30000;
    /** Koliko se najduže čeka da se StradaOS stvarno pojavi: na 1 GB memorije prvo otvaranje posle paljenja ume da potraje. */
    private static final int SEEN_TRIES = 20;
    /**
     * Vreme poslednjeg signala, samo u ovom procesu. Ranije je stajalo u podešavanjima, pa je novo paljenje, čiji signal
     * stiže u skoro istoj sekundi kao prošli put, ličilo na ponovljen signal i StradaOS se nije otvarao.
     */
    private static long lastUp = -1;

    @Override public void onReceive(Context c, Intent i) {
        final String action = i == null ? null : i.getAction();
        if (action == null) return;
        if (Wwc2.isSignal(action)) { Wwc2.onSignal(c.getApplicationContext(), action); return; }
        open(c, action, this);
    }

    /** Kontakt je upaljen, a signal nije stigao kroz ovaj prijemnik (Wwc2). */
    static void ignition(Context c, String action) { open(c, action, null); }

    private static void open(Context c, final String action, BootReceiver from) {
        final Context app = c.getApplicationContext();
        final SharedPreferences p = app.getSharedPreferences("launcher", 0);
        // vreme od paljenja, ne sat: mnoge jedinice nemaju bateriju za sat i pale se u 1970.
        long up = SystemClock.elapsedRealtime();
        synchronized (BootReceiver.class) {
            if (lastUp >= 0 && up - lastUp < DEBOUNCE_MS) return;
            lastUp = up;
        }
        p.edit().putLong(P_UP, up).putInt(P_BOOT, Wwc2.bootCount(app)).putString(P_ACTION, action).remove(P_OK).apply();
        NoAsk.heal(app);
        NoAsk.booted(app);
        NoAsk.accessAtBoot(app);
        NoAsk.note(app, action.substring(action.lastIndexOf('.') + 1));
        if (!p.getBoolean("boot_open", false)) return;
        final PendingResult pending = from != null ? from.goAsync() : null;
        final boolean wwc2 = from == null;
        final Handler h = new Handler(Looper.getMainLooper());
        h.postDelayed(new Runnable() { public void run() {
            boolean ok = NotifArt.bootOpened;   // već ga je otvorio sistemski servis; za to vreme je možda otvoreno nešto drugo
            NotifArt.bootOpened = false;
            HomeWatch.start(app);   // fabrički meni ume da se otvori i posle StradaOS-a
            // jedinica je samo spavala: CarPlay koji je bio otvoren ostaje na ekranu
            if (wwc2 && Projection.inUse(app)) { p.edit().putBoolean(P_OK, true).apply(); return; }
            if (!ok) try {
                app.startActivity(new Intent(app, Main.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            } catch (Throwable ignored) { }
            seen(h, p, SEEN_TRIES);
            if (pending != null) try { pending.finish(); } catch (Throwable ignored) { }
        }}, DELAY_MS);
    }

    /** „Otvoren" se upisuje tek kad je StradaOS zaista na ekranu, a ne kad je samo zatraženo otvaranje. */
    private static void seen(final Handler h, final SharedPreferences p, final int left) {
        if (Main.isFront() || left == 0) { p.edit().putBoolean(P_OK, Main.isFront()).apply(); return; }
        h.postDelayed(new Runnable() { public void run() { seen(h, p, left - 1); } }, 1000);
    }

    /** Pre koliko minuta je stigao signal ovog paljenja; -1 ako u ovom paljenju nije stigao nijedan. */
    static long minutesAgo(Context c) {
        SharedPreferences p = c.getSharedPreferences("launcher", 0);
        long up = SystemClock.elapsedRealtime(), at = p.getLong(P_UP, -1);
        return at < 0 || at > up || p.getInt(P_BOOT, -1) != Wwc2.bootCount(c) ? -1 : (up - at) / 60000;
    }

    static String report(Context c) {
        SharedPreferences p = c.getSharedPreferences("launcher", 0);
        String a = p.getString(P_ACTION, "");
        long up = SystemClock.elapsedRealtime() / 1000;
        if (a.length() == 0 || minutesAgo(c) < 0) return "nijedan signal, a uključena je " + up + " s";
        return a.substring(a.lastIndexOf('.') + 1) + " posle " + p.getLong(P_UP, 0) / 1000 + " s, StradaOS "
            + (!p.contains(P_OK) ? "nije proveren" : p.getBoolean(P_OK, false) ? "otvoren" : "NIJE NA EKRANU") + ", sada " + up + " s";
    }
}
