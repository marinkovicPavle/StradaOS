package com.stradaos.launcher;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.database.ContentObserver;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import android.provider.Settings;

/**
 * Jedinice sa fabričkim sistemom wwc2 ({@code com.wwc2.*}): kontakt i napon akumulatora, bez OBD-a. Samo čita.
 *
 * <ul>
 * <li><b>Kontakt:</b> {@code com.android.wwc2.wakeup} i {@code com.android.wwc2.main.wakeup} kad se upali,
 *     {@code com.android.wwc2.sleep} kad se ugasi, i isto to kao „true"/„false" u {@code acc_status}.</li>
 * <li><b>Napon:</b> {@code cur_voltage}, u 0,1 V. Neke jedinice ga ne mere i stalno vraćaju isti broj (W204: 12,0 V),
 *     pa se prikazuje tek kad se bar jednom promeni.</li>
 * </ul>
 * Vrednosti se čitaju neobično, kao tip adrese: {@code getType(content://com.wwc2.main.provider.logic/<naziv>)}.
 *
 * Nazivi su iz javnog koda jedne wwc2 aplikacije (github.com/Vampaire27/NetworksService2, 2020); kod nije preuzet.
 * Prelazak na originalni ekran kola i podaci sa CAN kutije su iz fabričke aplikacije com.wwc2.canmcusdk (2.133).
 * Ako ih neka jedinica nema, ništa se ne menja: Podešavanja → Tvoje vozilo → Jedinica tada piše da nema podataka.
 */
final class Wwc2 {
    private Wwc2() { }

    private static final String PKG = "com.wwc2.main", AUTH = "com.wwc2.main.provider.logic";
    private static final String ACC = "acc_status", VOLT = "cur_voltage";
    /** „true" dok je na ekranu slika kamere za rikverc. */
    static final String CAMERA = "camera_status";
    private static final String A_WAKE = "com.android.wwc2.wakeup", A_MAIN_WAKE = "com.android.wwc2.main.wakeup", A_SLEEP = "com.android.wwc2.sleep";
    private static final String P_OFF = "wwc2_off_up", P_OFF_BOOT = "wwc2_off_boot";

    /**
     * Kraće gašenje nije paljenje kola: dok se motor vergla, kontakt na trenutak nestane, pa bi StradaOS skočio preko
     * onoga što je u međuvremenu otvoreno.
     */
    private static final long MIN_OFF_MS = 60000;
    private static final long VOLT_EVERY_MS = 10000;

    interface Listener {
        /** Kontakt je upaljen posle dužeg stajanja (glavna nit). */
        void onIgnition();
        /** Stigao je nov napon ili stanje kontakta (glavna nit). */
        void onData();
    }

    static volatile Listener listener;
    /** 1 upaljen, 0 ugašen, -1 nepoznato. */
    static volatile int acc = -1;
    /** Napon u 0,1 V ili -1. */
    static volatile int voltDeci = -1;
    /** Napon se bar jednom promenio, znači da ga jedinica zaista meri. */
    static volatile boolean voltReal;
    /** Spoljna temperatura sa CAN kutije u 0,1 °C; NO_TEMP dok je kutija ne pošalje. */
    static final int NO_TEMP = Integer.MIN_VALUE;
    static volatile int tempDeci = NO_TEMP;
    private static final String P_VOLT = "wwc2_volt_first", P_VOLT_REAL = "wwc2_volt_real";

    private static Context app;
    private static Handler bg;
    private static boolean polling;
    private static final Handler ui = new Handler(Looper.getMainLooper());

    static boolean detect(Context c) {
        if (app != null) return true;
        try { c.getPackageManager().getPackageInfo(PKG, 0); return true; } catch (Throwable ignored) { }
        try { return c.getPackageManager().resolveContentProvider(AUTH, 0) != null; } catch (Throwable e) { return false; }
    }

    /**
     * Počinje da sluša, jednom po procesu i dok proces traje: kontakt mora da se čuje i kad Main nije otvoren. Android 8
     * ovakve signale ne isporučuje prijemniku iz manifesta dok aplikacija miruje, pa je ovo glavni put.
     */
    static synchronized void start(Context c) {
        if (app != null || !detect(c)) return;
        app = c.getApplicationContext();
        voltReal = app.getSharedPreferences("launcher", 0).getBoolean(P_VOLT_REAL, false);
        HandlerThread t = new HandlerThread("wwc2");   // odgovor daje proces proizvođača i ume da kasni: ne na glavnoj niti
        t.start();
        bg = new Handler(t.getLooper());
        try {
            IntentFilter f = new IntentFilter(A_WAKE);
            f.addAction(A_MAIN_WAKE);
            f.addAction(A_SLEEP);
            app.registerReceiver(new BroadcastReceiver() {
                @Override public void onReceive(Context x, Intent i) { if (i != null) onSignal(app, i.getAction()); }
            }, f, null, bg);
        } catch (Throwable e) { Guard.log("wwc2, signali: " + e); }
        ContentObserver o = new ContentObserver(bg) {
            @Override public void onChange(boolean self) { readAll(); }
        };
        for (String k : new String[]{ACC, VOLT})
            try { app.getContentResolver().registerContentObserver(uri(k), true, o); } catch (Throwable ignored) { }   // nema ga: ostaju signali
        bg.post(new Runnable() { public void run() { readAll(); } });
        Doors.refresh(app);
        Climate.refresh(app);
    }

    /** Nit na kojoj se čita iz fabričkih aplikacija; null dok {@link #start} nije prepoznao jedinicu. */
    static Handler handler() { return bg; }

    static boolean isSignal(String action) { return A_WAKE.equals(action) || A_MAIN_WAKE.equals(action) || A_SLEEP.equals(action); }

    static void onSignal(Context c, String action) {
        if (!isSignal(action)) return;
        ignition(c, !A_SLEEP.equals(action), action);
    }

    /** Dok se StradaOS vidi, napon i temperatura se čitaju na 10 s (ne zna se da li ih svaka jedinica sama javlja). */
    static void poll(boolean on) {
        final Handler b = bg;
        if (b == null || polling == on) return;
        polling = on;
        b.removeCallbacks(tick);
        if (on) b.post(tick);
    }

    /** Jedno čitanje sada (Podešavanja, dok je prikaz napona isključen). */
    static void refresh() {
        if (bg != null) bg.post(new Runnable() { public void run() { readAll(); } });
    }

    private static final Runnable tick = new Runnable() { public void run() {
        readAll();
        if (polling) bg.postDelayed(this, VOLT_EVERY_MS);
    }};

    static Uri uri(String key) { return Uri.parse("content://" + AUTH + "/" + key); }

    private static String read(String key) { return read(app, key); }

    static String read(Context c, String key) {
        try { return c.getContentResolver().getType(uri(key)); } catch (Throwable e) { return null; }
    }

    private static void readAll() {
        String a = read(ACC), v = read(VOLT);
        int vd = -1;
        try { vd = Integer.parseInt(v.trim()); } catch (Throwable ignored) { }
        if (vd < 60 || vd > 200) vd = -1;   // 6–20 V; van toga podatak nije ispravan
        boolean ch = vd != voltDeci;
        voltDeci = vd;
        if (ch && vd > 0 && !voltReal) {
            SharedPreferences p = app.getSharedPreferences("launcher", 0);
            int first = p.getInt(P_VOLT, -1);   // u podešavanjima: na stajanju je napon drugačiji nego dok motor radi
            if (first < 0) p.edit().putInt(P_VOLT, vd).apply();
            else if (first != vd) { voltReal = true; p.edit().putBoolean(P_VOLT_REAL, true).apply(); }
        }
        int td = readTemp();
        ch |= td != tempDeci;
        tempDeci = td;
        if ("true".equals(a) || "false".equals(a)) ignition(app, "true".equals(a), ACC);
        if (ch) tell(false);
    }

    /** Jedno stanje kontakta, odakle god da je stiglo; isti signal ume da dođe i emitovanjem i preko acc_status. */
    private static synchronized void ignition(Context c, boolean on, String what) {
        boolean ch = acc != (on ? 1 : 0);
        acc = on ? 1 : 0;
        SharedPreferences p = c.getSharedPreferences("launcher", 0);
        long up = SystemClock.elapsedRealtime();
        int boot = bootCount(c);
        // u podešavanjima, jer Android može da ugasi proces dok jedinica spava; posle pravog restarta više ne važi
        long off = p.getInt(P_OFF_BOOT, -1) == boot ? p.getLong(P_OFF, -1) : -1;
        if (off > up) off = -1;
        if (!on) {
            if (off < 0) p.edit().putLong(P_OFF, up).putInt(P_OFF_BOOT, boot).apply();
        } else if (p.contains(P_OFF)) {
            p.edit().remove(P_OFF).remove(P_OFF_BOOT).apply();
            if (off >= 0 && up - off >= MIN_OFF_MS) {
                BootReceiver.ignition(c, what);
                tell(true);
            }
        }
        if (ch) tell(false);
    }

    // ───── originalni ekran kola i podaci sa CAN kutije (com.wwc2.canmcusdk) ─────

    /** Oznaka u podešavanjima dugmeta: umesto aplikacije otvara originalni ekran kola. */
    static final String CAR = "wwc2:car";
    private static final String CAN_PKG = "com.wwc2.canmcusdk", A_CAR = "wwc2.com.wangyong.car";
    static final Uri CAN = Uri.parse("content://com.wwc2.canmcusdk.CanbusProvider");

    static boolean hasCar(Context c) {
        try { c.getPackageManager().getPackageInfo(CAN_PKG, 0); return detect(c); } catch (Throwable e) { return false; }
    }

    /** Prebacuje sliku na originalni sistem kola (radio, telefon, podešavanja vozila), istim signalom kao fabrički sistem. */
    static boolean goCar(Context c) {
        try { c.sendBroadcast(new Intent(A_CAR)); return true; } catch (Throwable e) { return false; }
    }

    /**
     * Fabrički servis upisuje vrednost tek kad se promeni od početne nule, pa bez ključa temperatura nije poznata.
     * Jedinica (AIR_TEMPERATURE_UNIT) je 1 za Farenhajt; tada je i broj u Farenhajtima.
     */
    private static int readTemp() {
        if (!hasCar(app)) return NO_TEMP;
        try {
            android.os.Bundle x = app.getContentResolver().call(CAN, "air_info", null, null);
            Object v = x == null ? null : x.get("OUT_CAR_TEMPERATURE"), u = x == null ? null : x.get("AIR_TEMPERATURE_UNIT");
            if (!(v instanceof Number)) return NO_TEMP;
            float t = ((Number) v).floatValue();
            if (u instanceof Number && ((Number) u).intValue() == 1) t = (t - 32) * 5f / 9f;
            return t < -50 || t > 63 ? NO_TEMP : Math.round(t * 10);   // 63,5 je najveći broj koji kutija ume da pošalje: nema senzora
        } catch (Throwable e) { return NO_TEMP; }
    }

    /** Šta CAN kutija trenutno šalje (brzina, obrtaji, gorivo, vrata…), naziv = vrednost; samo čita. Prazno = ništa. */
    static String canData(Context c) {
        StringBuilder b = new StringBuilder();
        for (String m : new String[]{"car_info", "air_info"}) {
            try {
                android.os.Bundle x = c.getContentResolver().call(CAN, m, null, null);
                if (x == null) continue;
                for (String k : new java.util.TreeSet<String>(x.keySet())) b.append(b.length() > 0 ? "\n" : "").append(k).append(" = ").append(x.get(k));
            } catch (Throwable e) { b.append(b.length() > 0 ? "\n" : "").append(m).append(": ").append(e); }
        }
        return b.toString();
    }

    /** Za dijagnostiku: sirove vrednosti, da se vidi koje od ovih naziva jedinica zaista ima. */
    static String report(Context c) {
        if (!detect(c)) return "wwc2: nije ta jedinica";
        StringBuilder b = new StringBuilder("wwc2:");
        for (String k : new String[]{ACC, "real_acc_status", VOLT, CAMERA, "version_app", "version_mcu"}) {
            String v;
            try { v = c.getContentResolver().getType(uri(k)); } catch (Throwable e) { v = String.valueOf(e); }
            b.append("\n  ").append(k).append(" = ").append(v);
        }
        b.append("\n  napon se menja: ").append(voltReal ? "da" : "ne");
        if (Doors.supported(c)) b.append("\n  ").append(Doors.report(c)).append("\n  ").append(Climate.report(c));
        if (hasCar(c)) b.append("\n  CAN kutija:\n    ").append(canData(c).replace("\n", "\n    "));
        return b.toString();
    }

    static int bootCount(Context c) {
        if (Build.VERSION.SDK_INT < 24) return 0;
        try { return Settings.Global.getInt(c.getContentResolver(), "boot_count", 0); } catch (Throwable e) { return 0; }
    }

    private static void tell(final boolean ignition) {
        ui.post(new Runnable() { public void run() {
            Listener l = listener;
            if (l == null) return;
            if (ignition) l.onIgnition(); else l.onData();
        }});
    }
}
