package com.stradaos.launcher;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.media.AudioManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.LinkedList;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Zvuk sa telefona na jedinicama wwc2, bez ulaska u fabrički Bluetooth.
 *
 * Muzika sa telefona ide kroz Android-ov mikser kao i plejer, ali je {@code com.wwc2.main} utiša čim se pusti, ako
 * Bluetooth nije izvor zvuka u pozadini ({@code CurBackSource}, 3 = Bluetooth). Izvor to postane tek kad se otvori
 * fabrička Bluetooth aplikacija: do tada pesma ide na telefonu, ali se ne čuje.
 *
 * Kad se na telefonu pusti pesma:
 * <ol>
 * <li>pošalje se {@link #ACQUIRE}, signal kojim aplikacije za povezivanje telefona traže njegov zvuk. Radi uz bilo koju
 *     aplikaciju na ekranu i važi i za sledeće pesme, do {@link #RELEASE}. Izvor pritom ostaje 16 (tišina), pa se uspeh
 *     vidi samo po tome što Android javlja da nešto svira. Ne šalje se dok je izvor Bluetooth: tada prekine pesmu;</li>
 * <li>ako se posle signala ne čuje ništa, a StradaOS je na ekranu, zatraži se Bluetooth muzika porukama fabričkog sistema (37 = pređi na muziku, 40 = pusti), bez otvaranja ičega;</li>
 * <li>ako jedinica ne potvrdi da je zvuk prešao, na trenutak se otvori fabrička {@code BTMusicActivity} (isto ono što
 *     korisnik radi rukom) i StradaOS se vrati napred.</li>
 * </ol>
 * Čuje se samo ono što je poslednje pušteno, a drugo se pauzira: telefon pauzira plejer na jedinici (AIMP), a kad posle
 * toga krene plejer, pauzira se telefon i izvor se oslobodi porukom koju fabrička aplikacija šalje na Back. Bez pauze bi
 * plejer svirao nečujno, ostao na ekranu i pri povratku u StradaOS sam preuzeo zvuk.
 * Za vreme CarPlay-a, poziva i kamere za rikverc ne radi ništa.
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
    private static final String ACQUIRE = "net.easyconn.a2dp.acquire", RELEASE = "net.easyconn.a2dp.release";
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
    /** Poslat je ACQUIRE, a RELEASE još nije: jedinica ne utišava telefon. */
    private static volatile boolean signal;
    /** Svira plejer na jedinici. */
    private static boolean local;
    private static int opens, camWaits, tries;
    private static long openedAt;
    /** Kad je plejer pauziran zbog telefona i koliko puta zaredom: sme sam da se nastavi, ali tada opet staje. */
    private static long quietAt = -1;
    private static int quiets;
    /** Kad je StradaOS sam poslao EXIT_APP; ista poruka od fabričke aplikacije znači da se iz nje izašlo na Back. */
    private static volatile long exitAt = -1;
    private static long pausedAt = -1;
    private static boolean again;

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
        for (Runnable r : new Runnable[]{begin, heard, second, third, home, release, check}) ui.removeCallbacks(r);
        busy = false;
    }

    // ───── koji izvor je jedinica izabrala (samo čitanje) ─────

    private static final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            try {
                Bundle x = i.getExtras();
                if (x == null) return;
                boolean common = COMMON.equals(i.getAction());
                if (common && x.getInt(Wwc2Bt.X_TO, -1) == C_EXIT && BT_PKG.equals(x.getString("pkgName"))
                        && (exitAt < 0 || SystemClock.elapsedRealtime() - exitAt > 1000)) ui.post(exited);
                if (x.getInt(Wwc2Bt.X_FROM, -1) < 0) return;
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
        if (was != BT && v == BT) ui.post(new Runnable() { public void run() { if (playing() && on(app)) quiet(); } });
        if ((was == BT || signal) && (v == 2 || v == 4 || v == 5 || v == 7 || v == 11)) ui.post(new Runnable() { public void run() {
            if (busy) return;
            taken = ours = false;
            drop();
        }});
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
        if (started) { fresh = true; tries = quiets = 0; again = false; }
        if (!playing()) {
            fresh = false;
            if (Wwc2Bt.hfp == 0) forget();
            else if (taken && ours && local) later(release, 1500);   // telefon je stao, a plejer na jedinici i dalje svira
            return;
        }
        if (started && taken && on(app)) quiet();
        // StradaOS je prebacio zvuk, a jedinica ga je posle povratka vratila: traži se još jednom, bez otvaranja aplikacije
        if (taken && ours && !signal && !busy && !again && back >= 0 && !onBt() && Main.isFront()) later(check, 1500);
        if (taken && !ours && back >= 0 && !onBt()) taken = false;   // iz fabričkog Bluetooth-a se izašlo na Back, koji gasi i zvuk
        if (!taken && !busy) later(begin, 500);   // između dve pesme stanje se na trenutak promeni
    }

    /** Telefon je otišao ili je kontakt ponovo upaljen: jedinica opet bira izvor od početka. */
    static void forget() { drop(); taken = ours = fresh = again = false; opens = quiets = 0; openedAt = 0; quietAt = -1; }

    /** Zvuk je na telefonu i pesma ide: na plejeru je ona, a ne ono što stoji na jedinici. */
    static boolean owns() { return app != null && taken && playing(); }

    /** Zaustavlja plejer na jedinici: dva izvora se ne mogu čuti zajedno. */
    private static void quiet() {
        if (Projection.inUse(app)) return;
        boolean ok = MediaWatcher.pausePlaying();
        AudioManager am = (AudioManager) app.getSystemService(Context.AUDIO_SERVICE);
        if (!ok && !local && (signal || !am.isMusicActive())) return;   // uz signal je ono što svira sam telefon
        quietAt = SystemClock.elapsedRealtime();
        if (!ok && Build.VERSION.SDK_INT >= 19) {   // bez pristupa obaveštenjima plejer se ne vidi: obična tipka „pauza"
            long t = SystemClock.uptimeMillis();
            for (int a : new int[]{KeyEvent.ACTION_DOWN, KeyEvent.ACTION_UP}) am.dispatchMediaKeyEvent(new KeyEvent(t, t, a, KeyEvent.KEYCODE_MEDIA_PAUSE, 0));
        }
        note("plejer na jedinici pauziran" + (ok ? "" : " tipkom"));
    }

    /** Iz fabričkog Bluetooth-a se izašlo na Back: jedinica tada ugasi i zvuk, iako telefon i dalje svira. */
    private static final Runnable exited = new Runnable() { public void run() {
        if (!on(app) || !playing()) return;
        note("izlaz iz fabričkog Bluetooth-a na Back gasi zvuk, traži se ponovo");
        ui.removeCallbacks(home);
        taken = ours = left = again = false;
        fresh = true;
        openedAt = 0;
        quiet();
        quietAt = SystemClock.elapsedRealtime();   // plejer ume da se nastavi čim fabrička aplikacija pusti zvuk
        later(begin, 900);   // ako StradaOS još nije na ekranu, nastavlja resumed()
    }};

    /** Plejer na jedinici (AIMP i drugi) je krenuo ili stao; null = nije javio. */
    static void local(Boolean on) {
        if (on == null || on == local) return;
        local = on;
        if (app == null) return;
        if (!on) { phone(false); return; }
        if (on(app) && playing() && !left && quietAt >= 0 && SystemClock.elapsedRealtime() - quietAt < 8000 && quiets++ < 3) {
            note("plejer se sam nastavio");   // nije ga niko pustio: otvaranje druge aplikacije bi postavilo left
            quiet();
            return;
        }
        fresh = false;
        if (taken && ours || signal || back == BT) later(release, 1500);
        taken = false;
    }

    /** StradaOS je ponovo na ekranu. */
    static void resumed(Activity a) {
        task = a.getTaskId();
        left = false;
        if (app != null) phone(false);
    }

    static void paused() { pausedAt = SystemClock.elapsedRealtime(); }

    /** Korisnik je iz StradaOS-a otvorio drugu aplikaciju: ne vraća se silom. */
    static void launched(Intent i) {
        left = true;
        String p = i == null ? null : i.getComponent() != null ? i.getComponent().getPackageName() : i.getPackage();
        if (BT_PKG.equals(p)) { taken = true; ours = false; }   // tamo zvuk prebaci sama jedinica
    }

    private static void later(Runnable r, long ms) { ui.removeCallbacks(r); ui.postDelayed(r, ms); }

    private static final String SOUND = "nešto se čuje sa jedinice", AWAY = "StradaOS nije na ekranu";

    /** Zašto se zvuk sada ne dira; null = može. */
    private static String obstacle() { return obstacle(true); }

    /** screen = false: za ono što ništa ne otvara, pa ne smeta aplikaciji na ekranu. */
    private static String obstacle(boolean screen) {
        if (!on(app)) return "isključeno";
        if (!playing()) return "telefon ne svira";
        if (screen && !Main.isFront()) return AWAY;
        if (Wwc2Bt.hfp >= 3 && Wwc2Bt.hfp <= 6) return "poziv";
        if (Projection.inUse(app)) return "CarPlay / Android Auto";
        if (!fresh && local) return "svira plejer na jedinici";
        if (!fresh && ((AudioManager) app.getSystemService(Context.AUDIO_SERVICE)).isMusicActive()) return SOUND;
        return null;
    }

    private static final Runnable begin = new Runnable() { public void run() {
        if (taken || busy) return;
        String why = obstacle();
        if (AWAY.equals(why) && fresh && !left && front == BT && pausedAt >= 0 && SystemClock.elapsedRealtime() - pausedAt < 60000) {
            took("jedinica je sama otvorila Bluetooth");   // čim se telefon poveže; povratak kao kad ga otvori StradaOS
            quiet();
            camWaits = 0;
            later(home, stay());
            return;
        }
        if (AWAY.equals(why) && fresh) why = obstacle(false);
        if (why != null) {
            note("ništa: " + why);
            if (SOUND.equals(why) && ++tries < 12) later(begin, 5000);   // može da bude i samo glas dobrodošlice ili navigacije
            return;
        }
        if (onBt()) { taken = true; fresh = false; note("zvuk je već na telefonu"); quiet(); return; }
        busy = true;
        left = false;
        camera(new Runnable() { public void run() { ask(); } }, new Runnable() { public void run() {
            busy = false;
            note("ništa: kamera za rikverc");
            later(begin, 5000);
        }});
    }};

    private static void ask() {
        if (obstacle(false) != null) { busy = false; return; }
        quiet();
        note("traži zvuk telefona signalom");
        signal = true;
        send(ACQUIRE);
        later(heard, 1500);
    }

    private static final Runnable heard = new Runnable() { public void run() {
        if (onBt()) { took("bez otvaranja aplikacije"); return; }
        if (!playing()) { busy = false; return; }
        if (((AudioManager) app.getSystemService(Context.AUDIO_SERVICE)).isMusicActive()) { took("signalom, bez otvaranja aplikacije"); return; }
        drop();
        if (obstacle() != null) { busy = false; note("signal nije upalio zvuk"); return; }
        note("signal nije upalio zvuk, traži Bluetooth muziku (37)");
        send(Wwc2Bt.LOGIC, C_TO_MUSIC, null);
        later(second, 800);
    }};

    /** Jedinica opet sama odlučuje da li se telefon čuje. Za vreme CarPlay-a se ne šalje ništa, pa signal ostaje za kasnije. */
    private static void drop() {
        if (!signal || Projection.inUse(app)) return;
        signal = false;
        send(RELEASE);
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
        later(home, stay());
    }

    private static int stay() { return app.getSharedPreferences("launcher", 0).getInt("bt_return_ms", 2500); }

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
            Wwc2Bt.refreshSource();
            later(check, 2000);
        }}, new Runnable() { public void run() { if (++camWaits < 60) later(home, 1000); } });
    }};

    /** Posle povratka: da li je zvuk ostao na telefonu. Ako nije, traži se još jednom porukama; Bluetooth se ne otvara opet. */
    private static final Runnable check = new Runnable() { public void run() {
        note("posle povratka" + sources());
        if (!playing() || !taken || busy || back < 0 || onBt() || again || Projection.inUse(app)) return;
        again = true;
        quiet();
        send(Wwc2Bt.LOGIC, C_TO_MUSIC, null);
        ui.postDelayed(new Runnable() { public void run() { if (playing() && !onBt()) send(Wwc2Bt.LOGIC, C_PLAY, null); Wwc2Bt.refreshSource(); } }, 800);
        ui.postDelayed(new Runnable() { public void run() { note((onBt() ? "zvuk je ponovo na telefonu" : "ZVUK NE OSTAJE van fabričkog Bluetooth-a") + sources()); } }, 2200);
    }};

    /** Izvor se vraća Androidu, inače se plejer na jedinici ne bi čuo: isto što i Back u fabričkoj aplikaciji. */
    private static final Runnable release = new Runnable() { public void run() {
        if (!local || !ours && !signal && back != BT || busy) return;
        if (taken && playing()) return;   // telefon je u međuvremenu nastavio
        if (on(app) && playing() && !Projection.inUse(app)) Wwc2Bt.command(0);   // inače bi pesma na telefonu išla nečujno
        taken = ours = false;
        boolean was = signal;
        drop();
        if (Projection.inUse(app) || was && back != BT || back >= 0 && back != BT) { note("plejer na jedinici" + sources()); return; }
        exitAt = SystemClock.elapsedRealtime();
        send(COMMON, C_EXIT, BT_PKG);
        note("plejer na jedinici: Bluetooth izvor pušten" + sources());
    }};

    /** Kamera za rikverc se pita u pozadini: odgovara fabrički proces, koji ume da kasni. */
    private static void camera(final Runnable off, final Runnable on) {
        Handler b = bg;
        if (b == null) { off.run(); return; }
        b.post(new Runnable() { public void run() { ui.post("true".equals(Wwc2.read(app, Wwc2.CAMERA)) ? on : off); } });
    }

    private static void send(String action) {
        try { app.sendBroadcast(new Intent(action)); } catch (Throwable e) { note(action + ": " + e); }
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
            while (log.size() > 16) log.removeFirst();
        }
    }

    static String report() {
        StringBuilder b = new StringBuilder("Zvuk sa telefona: ").append(app == null || on(app) ? "uključeno" : "isključeno")
            .append(taken ? " · prebačen" : "").append(signal ? " signalom" : "").append(local ? " · svira plejer na jedinici" : "").append(sources());
        synchronized (log) { for (String l : log) b.append("\n  ").append(l); }
        synchronized (seen) { for (Map.Entry<String, String> e : seen.entrySet()) b.append("\n  ").append(e.getKey()).append(" = ").append(e.getValue()); }
        return b.toString();
    }
}
