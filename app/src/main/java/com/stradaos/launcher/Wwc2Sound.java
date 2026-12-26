package com.stradaos.launcher;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedList;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Zvuk sa telefona na jedinicama wwc2, bez ulaska u fabrički Bluetooth.
 *
 * Bluetooth je tu poseban modul sa svojim izlazom, a zvučni čip pušta samo jedan izvor: ili Android, ili Bluetooth.
 * Izvor bira {@code com.wwc2.main} i javlja ga čipu ({@code CurBackSource}, 3 = Bluetooth). Na jedinici iz W204 na
 * Bluetooth pređe tek kad se otvori fabrička Bluetooth aplikacija: do tada pesma ide na telefonu, ali se ne čuje.
 *
 * Kad se na telefonu pusti pesma dok je StradaOS na ekranu:
 * <ol>
 * <li>zatraži se Bluetooth muzika porukama fabričkog sistema (37 = pređi na muziku, 40 = pusti), bez otvaranja ičega;</li>
 * <li>ako jedinica ne potvrdi da je zvuk prešao, na trenutak se otvori fabrička {@code BTMusicActivity} (isto ono što
 *     korisnik radi rukom) i StradaOS se vrati napred.</li>
 * </ol>
 * Čuje se ono što je poslednje pušteno: kad posle toga krene plejer na jedinici, izvor se oslobodi porukom koju fabrička
 * aplikacija šalje na Back. Za vreme CarPlay-a, poziva i kamere za rikverc ne radi ništa.
 *
 * Nazivi poruka su iz fabričkih aplikacija sa jedinice; kod nije preuzet. Sve osim {@link #read} ide na glavnoj niti.
 */
final class Wwc2Sound {
    private Wwc2Sound() { }

    static final String P_ON = "wwc2_bt_sound";
    static final String COMMON = "com.wwc2.main.common.CommonLogic";
    private static final String VOICE = "com.wwc2.main.voice_assistant.VoiceAssistantLogic";
    private static final String BT_PKG = "com.wwc2.bluetooth", BT_MUSIC = "com.wwc2.bluetooth.ui.BTMusicActivity";
    private static final String K_FRONT = "CurSource", K_BACK = "CurBackSource";
    private static final int BT = 3;
    private static final int C_TO_MUSIC = 37, C_PLAY = 40, C_EXIT = 1000103;
    /** Otvaranje fabričke aplikacije se vidi na ekranu, pa ne sme da se ponavlja. */
    private static final long OPEN_EVERY_MS = 8000, OPEN_WINDOW_MS = 300000;
    private static final int OPEN_MAX = 4;

    /** Izvor aplikacije na ekranu i izvor zvuka, kako ih javlja jedinica; -1 = nije javila. */
    static volatile int front = -1, back = -1;

    private static Context app;
    private static Handler bg;
    private static boolean registered;
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static int task = -1;

    /** Pesma je upravo puštena na telefonu (nije zatečena dok svira). */
    private static boolean fresh;
    /** Zvuk je na telefonu; ours = prebacio ga je StradaOS. */
    private static boolean taken, ours;
    private static boolean busy, left;
    /** Svira plejer na jedinici. */
    private static boolean local;
    private static int opens, camWaits, tries;
    private static long openedAt;

    private static final LinkedList<String> log = new LinkedList<String>();
    private static final Map<String, String> seen = new TreeMap<String, String>();

    static boolean on(Context c) { return c.getSharedPreferences("launcher", 0).getBoolean(P_ON, true); }

    static synchronized void start(Context c, Handler h) {
        app = c.getApplicationContext();
        bg = h;
        if (registered) return;
        front = back = -1;
        try {
            IntentFilter f = new IntentFilter(COMMON);
            f.addAction(VOICE);
            app.registerReceiver(receiver, f, null, bg);
            registered = true;
        } catch (Throwable e) { note("prijemnik: " + e); }
    }

    static synchronized void stop() {
        if (registered) try { app.unregisterReceiver(receiver); } catch (Throwable ignored) { }
        registered = false;
        for (Runnable r : new Runnable[]{begin, second, third, home, release}) ui.removeCallbacks(r);
        busy = false;
    }

    // ───── koji izvor je jedinica izabrala (samo čitanje) ─────

    private static final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            try {
                Bundle x = i.getExtras();
                if (x == null || x.getInt(Wwc2Bt.X_FROM, -1) < 0) return;
                boolean common = COMMON.equals(i.getAction());
                int id = x.getInt(Wwc2Bt.X_ID, -1);
                for (String k : x.keySet()) {
                    if (Wwc2Bt.control(k)) continue;
                    Object v = x.get(k);
                    if (v instanceof Integer) {
                        if (K_FRONT.equals(k)) front = (Integer) v;
                        else if (K_BACK.equals(k)) source((Integer) v);
                    }
                    if (common && id >= 0 && id <= 8 || K_BACK.equals(k)) synchronized (seen) { seen.put((common ? "c" : "v") + id + " " + k, String.valueOf(v)); }
                }
            } catch (Throwable ignored) { }   // vrednosti u nepoznatim klasama: ne trebaju
        }
    };

    private static void source(int v) {
        int was = back;
        back = v;
        // radio, muzika, video, AUX ili CarPlay su preuzeli zvuk: sledeća pesma sa telefona opet treba da ga prebaci
        if (was == BT && (v == 2 || v == 4 || v == 5 || v == 7 || v == 11)) ui.post(new Runnable() { public void run() { if (!busy) taken = ours = false; } });
    }

    /** Isto pitanje servisu kao za pesmu (Wwc2Bt), na niti u pozadini. */
    static void read(IBinder b) {
        byte[] raw = Wwc2Bt.query(b, COMMON);
        if (raw == null) return;
        int f = Wwc2Bt.number(raw, K_FRONT), k = Wwc2Bt.number(raw, K_BACK);
        if (f >= 0) front = f;
        if (k >= 0) source(k);
    }

    private static boolean onBt() { return back == BT || front == BT; }

    // ───── šta se dešava oko zvuka ─────

    private static boolean playing() { return Boolean.TRUE.equals(Wwc2Bt.playing()); }

    /** Stiglo je novo stanje sa telefona; started = pesma je upravo puštena. */
    static void phone(boolean started) {
        if (app == null) return;
        if (started) { fresh = true; tries = 0; }
        if (!playing()) {
            fresh = false;
            if (Wwc2Bt.hfp == 0) forget();
            else if (taken && ours && local) later(release, 1500);   // telefon je stao, a plejer na jedinici i dalje svira
            return;
        }
        if (taken && !ours && back >= 0 && !onBt()) taken = false;   // iz fabričkog Bluetooth-a se izašlo na Back, koji gasi i zvuk
        if (!taken && !busy) later(begin, 500);   // između dve pesme stanje se na trenutak promeni
    }

    /** Telefon je otišao ili je kontakt ponovo upaljen: jedinica opet bira izvor od početka. */
    static void forget() { taken = ours = fresh = false; opens = 0; openedAt = 0; }

    /** Plejer na jedinici (AIMP i drugi) je krenuo ili stao; null = nije javio. */
    static void local(Boolean on) {
        if (on == null || on == local) return;
        local = on;
        if (app == null) return;
        if (!on) { phone(false); return; }
        fresh = false;
        if (taken && ours) later(release, 1500);
        taken = false;
    }

    /** StradaOS je ponovo na ekranu. */
    static void resumed(Activity a) {
        task = a.getTaskId();
        if (app != null) phone(false);
    }

    /** Korisnik je iz StradaOS-a otvorio drugu aplikaciju: ne vraća se silom. */
    static void launched(Intent i) {
        left = true;
        String p = i == null ? null : i.getComponent() != null ? i.getComponent().getPackageName() : i.getPackage();
        if (BT_PKG.equals(p)) { taken = true; ours = false; }   // tamo zvuk prebaci sama jedinica
    }

    private static void later(Runnable r, long ms) { ui.removeCallbacks(r); ui.postDelayed(r, ms); }

    private static final String SOUND = "nešto se čuje sa jedinice";

    /** Zašto se zvuk sada ne dira; null = može. */
    private static String obstacle() {
        if (!on(app)) return "isključeno";
        if (!playing()) return "telefon ne svira";
        if (!Main.isFront()) return "StradaOS nije na ekranu";
        if (Wwc2Bt.hfp >= 3 && Wwc2Bt.hfp <= 6) return "poziv";
        if (Projection.inUse(app)) return "CarPlay / Android Auto";
        if (!fresh && local) return "svira plejer na jedinici";
        if (!fresh && ((AudioManager) app.getSystemService(Context.AUDIO_SERVICE)).isMusicActive()) return SOUND;
        return null;
    }

    private static final Runnable begin = new Runnable() { public void run() {
        if (taken || busy) return;
        String why = obstacle();
        if (why != null) {
            note("ništa: " + why);
            if (SOUND.equals(why) && ++tries < 12) later(begin, 5000);   // može da bude i samo glas dobrodošlice ili navigacije
            return;
        }
        if (onBt()) { taken = true; note("zvuk je već na telefonu"); return; }
        busy = true;
        left = false;
        camera(new Runnable() { public void run() { ask(); } }, new Runnable() { public void run() {
            busy = false;
            note("ništa: kamera za rikverc");
            later(begin, 5000);
        }});
    }};

    private static void ask() {
        if (obstacle() != null) { busy = false; return; }
        note("traži Bluetooth muziku (37)");
        send(Wwc2Bt.LOGIC, C_TO_MUSIC, null);
        later(second, 800);
    }

    private static final Runnable second = new Runnable() { public void run() {
        if (onBt()) { took("bez otvaranja aplikacije"); return; }
        if (!playing()) { busy = false; return; }
        send(Wwc2Bt.LOGIC, C_PLAY, null);
        Wwc2Bt.refreshSource();   // ako jedinica izvor ne javlja sama
        later(third, 900);
    }};

    private static final Runnable third = new Runnable() { public void run() {
        if (onBt()) { took("bez otvaranja aplikacije"); return; }
        if (!Main.isFront()) {
            if (left) { busy = false; note("prekinuto: otvorena je druga aplikacija"); return; }
            took("jedinica je sama otvorila Bluetooth");   // povratak kao kad ga otvori StradaOS
            later(home, 1200);
            return;
        }
        String why = obstacle();
        if (why != null) { busy = false; note("prekinuto: " + why); return; }
        open();
    }};

    private static void open() {
        long now = SystemClock.elapsedRealtime();
        if (now - openedAt > OPEN_WINDOW_MS) opens = 0;
        if (opens >= OPEN_MAX || openedAt > 0 && now - openedAt < OPEN_EVERY_MS) { busy = false; note("Bluetooth je već otvaran, ne ponavlja se"); return; }
        try {
            app.startActivity(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setClassName(BT_PKG, BT_MUSIC)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } catch (Throwable e) { busy = false; note("Bluetooth se ne otvara: " + e); return; }
        opens++;
        openedAt = now;
        took("otvoren fabrički Bluetooth");
        camWaits = 0;
        later(home, app.getSharedPreferences("launcher", 0).getInt("bt_return_ms", 2500));
    }

    private static void took(String how) {
        taken = ours = true;
        busy = fresh = false;
        note("zvuk na telefon: " + how + sources());
    }

    private static final Runnable home = new Runnable() { public void run() {
        if (left || Main.isFront()) { note("povratak nije potreban" + sources()); return; }
        camera(new Runnable() { public void run() {
            if (left || Main.isFront()) return;
            try { if (task >= 0) ((ActivityManager) app.getSystemService(Context.ACTIVITY_SERVICE)).moveTaskToFront(task, 0); } catch (Throwable ignored) { }
            try {
                app.startActivity(new Intent(app, Main.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
            } catch (Throwable e) { note("povratak: " + e); }
            ui.postDelayed(new Runnable() { public void run() { note("posle povratka" + sources()); } }, 2000);
        }}, new Runnable() { public void run() { if (++camWaits < 60) later(home, 1000); } });
    }};

    /** Izvor se vraća Androidu, inače se plejer na jedinici ne bi čuo: isto što i Back u fabričkoj aplikaciji. */
    private static final Runnable release = new Runnable() { public void run() {
        if (!local || !ours || busy) return;
        if (taken && playing()) return;   // telefon je u međuvremenu nastavio
        taken = ours = false;
        if (Projection.inUse(app) || back >= 0 && back != BT) { note("plejer na jedinici" + sources()); return; }
        send(COMMON, C_EXIT, BT_PKG);
        note("plejer na jedinici: Bluetooth izvor pušten" + sources());
    }};

    /** Kamera za rikverc se pita u pozadini: odgovara fabrički proces, koji ume da kasni. */
    private static void camera(final Runnable off, final Runnable on) {
        Handler b = bg;
        if (b == null) { off.run(); return; }
        b.post(new Runnable() { public void run() { ui.post("true".equals(Wwc2.read(app, Wwc2.CAMERA)) ? on : off); } });
    }

    private static void send(String logic, int id, String pkg) {
        try {
            Intent i = new Intent(logic).putExtra(Wwc2Bt.X_ID, id).putExtra(Wwc2Bt.X_TO, id);
            if (pkg != null) i.putExtra("pkgName", pkg);
            app.sendBroadcast(i);
        } catch (Throwable e) { note("poruka " + id + ": " + e); }
    }

    // ───── dijagnostika ─────

    private static String sources() { return " · izvor na ekranu " + front + ", zvuk " + back; }

    private static void note(String m) {
        synchronized (log) {
            if (!log.isEmpty() && log.getLast().endsWith(" " + m)) return;
            log.addLast(new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date()) + " " + m);
            while (log.size() > 12) log.removeFirst();
        }
    }

    static String report() {
        StringBuilder b = new StringBuilder("Zvuk sa telefona: ").append(app == null || on(app) ? "uključeno" : "isključeno")
            .append(taken ? " · prebačen" : "").append(local ? " · svira plejer na jedinici" : "").append(sources());
        synchronized (log) { for (String l : log) b.append("\n  ").append(l); }
        synchronized (seen) { for (Map.Entry<String, String> e : seen.entrySet()) b.append("\n  ").append(e.getKey()).append(" = ").append(e.getValue()); }
        return b.toString();
    }
}
