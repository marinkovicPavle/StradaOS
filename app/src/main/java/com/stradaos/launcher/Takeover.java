package com.stradaos.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.SystemClock;

/**
 * wwc2 jedinice: fabrički prozor umesto kog StradaOS crta svoj ({@link Doors}, {@link Climate}).
 *
 * Fabrički sistem pre otvaranja proveri da li servis sa imenom klase tog prozora već radi, i ako radi, ne pokreće ga. Ime
 * aplikacije pri tom ne gleda. Zato StradaOS, dok crta svoj prozor, drži uključen svoj prazan servis istog imena, pa se
 * fabrički ne pojavi ni na trenutak. Na jedinici se ništa ne menja: čim se opcija isključi, StradaOS ostane bez dozvole
 * za prozor ili prestane da radi, fabrički prozori se opet otvaraju sami.
 *
 * Provera gleda samo prvih 30 servisa sa spiska koji Android drži po imenu (paket i klasa), pa zamena može da ispadne iz
 * njega kad ih radi mnogo. Na jedinici je 2026-12-29 od 40 servisa zamena za vrata bila 8, a za klimu 29. Za taj slučaj
 * se fabrički prozor i dalje zaustavlja čim podatak stigne, i još nekoliko puta posle, jer na sporoj jedinici ume da se
 * pokrene kasnije.
 */
final class Takeover implements ServiceConnection {
    private static final int[] AGAIN = {60, 150, 300, 600, 1000, 2000, 3500};

    private final Class<?> stand;
    private final ComponentName factory;
    private boolean enabled, works = true, held;
    private Runnable tail;
    /** Za dijagnostiku: koliko puta je fabrički prozor ipak bio otvoren i posle koliko je zatvoren. */
    private int closed;
    private long closedMs = -1;

    Takeover(Class<?> stand) {
        this.stand = stand;
        factory = new ComponentName("com.wwc2.canbusapk", stand.getName());
    }

    /** Uključeno dok StradaOS prati podatke i ima dozvolu za prozor. */
    synchronized void enable(Context app, boolean on) {
        enabled = on;
        works = true;
        tail = null;
        hold(app);
    }

    /** Da li je naš prozor uspeo da se nacrta. Ako nije, fabrički se pušta: bolje on nego ništa. */
    synchronized void shown(Context app, boolean ok) {
        works = ok;
        hold(app);
    }

    private void hold(Context app) {
        boolean on = enabled && works;
        if (on == held) return;
        try {
            if (on) app.bindService(new Intent(app, stand), this, Context.BIND_AUTO_CREATE); else app.unbindService(this);
            held = on;
        } catch (Throwable e) { Guard.log("Zamena za " + stand.getSimpleName() + ": " + e); }
    }

    /** Zaustavlja fabrički prozor ako je otvoren; {@code at} je kad je stigao podatak zbog kog se otvorio. */
    synchronized void close(Context app, long at) {
        if (!enabled || !works) return;
        try {
            if (!app.stopService(new Intent().setComponent(factory))) return;
            closed++;
            closedMs = SystemClock.elapsedRealtime() - at;
        } catch (Throwable e) { Guard.log(stand.getSimpleName() + ": " + e); }
    }

    /** Sada i još nekoliko puta u naredne 3,5 s; novi poziv počinje iz početka. */
    synchronized void sweep(final Context app, final Handler b, final long at) {
        close(app, at);
        tail = new Runnable() {
            int i;
            public void run() {
                synchronized (Takeover.this) { if (tail != this) return; }
                close(app, at);
                if (++i < AGAIN.length) b.postDelayed(this, AGAIN[i] - AGAIN[i - 1]);
            }
        };
        b.postDelayed(tail, AGAIN[0]);
    }

    /** Fabrički prozor je bar jednom bio otvoren pored našeg. */
    synchronized boolean everClosed() { return closed > 0; }

    synchronized String report() {
        return (held ? "fabrički se ne otvara (zamena radi)" : "zamena ne radi")
            + ", ipak otvoren i zatvoren " + closed + " puta" + (closedMs >= 0 ? ", poslednji put posle " + closedMs + " ms" : "");
    }

    @Override public void onServiceConnected(ComponentName n, IBinder s) { }
    @Override public void onServiceDisconnected(ComponentName n) { }
}
