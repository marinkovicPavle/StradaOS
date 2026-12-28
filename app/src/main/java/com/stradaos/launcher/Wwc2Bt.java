package com.stradaos.launcher;

import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.ServiceConnection;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;

import java.util.Map;
import java.util.TreeMap;

/**
 * Bluetooth muzika sa telefona na jedinicama sa fabričkim sistemom wwc2 ({@code com.wwc2.bluetooth}).
 *
 * Bluetooth je tu poseban modul, pa Android ne vidi ni telefon ni pesmu. Fabrička Bluetooth aplikacija sve dobija od
 * {@code com.wwc2.main}, a StradaOS sluša isto to:
 * <ul>
 * <li><b>Promene:</b> emitovanje čiji je naziv {@link #LOGIC}; {@code BroadcastMessageId} kaže šta je stiglo
 *     (12 = svira ili stoji, 13 = izvođač, 14 = pesma, 2 = veza sa telefonom, 8 = ime telefona), a
 *     {@code com.wwc2.MAIN_TO_APK} da je od sistema ka aplikacijama.</li>
 * <li><b>Pesma koja već svira</b> kad se StradaOS otvori: jedno pitanje servisu {@code com.wwc2.main.MainService}, samo
 *     čitanje.</li>
 * <li><b>Dugmad:</b> isto emitovanje u drugom smeru (4 = pusti ili pauziraj, 5 = prethodna, 6 = sledeća), samo kad se
 *     pritisnu.</li>
 * </ul>
 * Da se pesma i čuje, a ne samo vidi, brine {@link Wwc2Sound}.
 * Format poruka je viđen u fabričkoj aplikaciji sa jedinice (1.2.54); kod nije preuzet. Na drugim jedinicama ne radi ništa.
 */
final class Wwc2Bt {
    private Wwc2Bt() { }

    static final String LOGIC = "com.wwc2.main.bluetooth.BluetoothLogic";
    private static final String BT_PKG = "com.wwc2.bluetooth", MAIN = "com.wwc2.main", SERVICE = "com.wwc2.main.MainService";
    private static final String IFACE = "com.wwc2.main.IMainAidlInterface";
    static final String X_ID = "BroadcastMessageId", X_FROM = "com.wwc2.MAIN_TO_APK", X_TO = "com.wwc2.APK_TO_MAIN";
    private static final int GET_INFO = 1000003;
    private static final int HFP = 2, PHONE = 8, STATUS = 12, ARTIST = 13, SONG = 14, ALBUM = 15;
    private static final int C_PLAY_PAUSE = 4, C_PREV = 5, C_NEXT = 6;
    private static final String K_SONG = "MusicSongName", K_ARTIST = "MusicArtistName", K_STATUS = "MusicStatus", K_HFP = "HFPStatus";
    private static final String K_PHONE = "PairingName", K_MAC = "PairingMacAddr";
    /** Klasa stavke u spisku uparenih telefona: ceo broj, ime, adresa. */
    private static final String PAIRED = "com.wwc2.corelib.model.custom.IntegerSS";
    /** Događaji čija vrednost sme u dijagnostiku; ostali nose imenik, brojeve i adrese, pa se beleži samo naziv polja. */
    private static final int[] PLAIN = {1, HFP, STATUS, ALBUM, 16, 18, 19, 34, 35, 36, 39};

    interface Listener { void onWwc2Bt(); }   // na glavnoj niti

    static boolean present;
    static volatile String title, artist, album;
    /**
     * Ime povezanog telefona; null dok ga jedinica ne javi. Ostaje i kad se Bluetooth prekine, jer CarPlay radi bez njega
     * (vidi {@link Phone}). Ne ide u dijagnostiku.
     */
    static volatile String phone;
    /** 1 svira, 2 pauza, 3 stoji, 4 prelazi u pauzu, 5 prelazi u puštanje, -1 nepoznato. */
    static volatile int status = -1;
    /** Telefonska veza: 0 = nije povezan, -1 = nepoznato. */
    static volatile int hfp = -1;

    private static Context app;
    private static Listener listener;
    private static Handler bg;
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static IBinder main;
    private static boolean bound, registered;
    /** Pesma je upravo puštena na telefonu; troši ga {@link #teller}. */
    private static volatile boolean started;

    // dijagnostika
    private static volatile String state = "nije povezano", info = "nije pitano";
    private static volatile int got;
    private static final Map<Integer, String> seen = new TreeMap<Integer, String>();

    static boolean check(Context c) {
        boolean p = false;
        try { c.getPackageManager().getPackageInfo(BT_PKG, 0); p = Wwc2.detect(c); } catch (Throwable ignored) { }
        present = p;
        return p;
    }

    static synchronized void start(Context c, Listener l) {
        listener = l;
        if (!present || registered) return;
        app = c.getApplicationContext();
        if (bg == null) {
            HandlerThread t = new HandlerThread("wwc2-bt");   // uz pesme istim putem stiže i ceo imenik: ne na glavnoj niti
            t.start();
            bg = new Handler(t.getLooper());
        }
        try {
            app.registerReceiver(receiver, new IntentFilter(LOGIC), null, bg);
            registered = true;
        } catch (Throwable e) { state = "prijemnik: " + e; }
        Wwc2Sound.start(app, bg);
        bind();
        PhoneLevel.start(app, bg);
    }

    static Handler handler() { return bg; }

    static synchronized void stop() {
        listener = null;
        Wwc2Sound.stop();
        PhoneLevel.stop();
        if (registered) try { app.unregisterReceiver(receiver); } catch (Throwable ignored) { }
        registered = false;
        if (bound) try { app.unbindService(conn); } catch (Throwable ignored) { }
        bound = false;
        main = null;
    }

    private static void bind() {
        try {
            bound = app.bindService(new Intent(SERVICE).setComponent(new ComponentName(MAIN, SERVICE)), conn, Context.BIND_AUTO_CREATE);
            if (!bound) state = "servis nije dostupan";
        } catch (Throwable e) { state = "servis: " + e; }
    }

    private static final ServiceConnection conn = new ServiceConnection() {
        public void onServiceConnected(ComponentName n, IBinder b) { main = b; state = "povezano"; refresh(); }
        public void onServiceDisconnected(ComponentName n) { main = null; state = "veza prekinuta"; }
    };

    /** Pita šta sada svira: dok StradaOS nije slušao, pesma je mogla da se promeni. */
    static void refresh() {
        final IBinder b = main;
        if (b != null && bg != null) bg.post(new Runnable() { public void run() { ask(b); Wwc2Sound.read(b); } });
    }

    /** Pita samo koji izvor zvuka je izabran; pesma se ne dira. */
    static void refreshSource() {
        final IBinder b = main;
        if (b != null && bg != null) bg.post(new Runnable() { public void run() { Wwc2Sound.read(b); } });
    }

    private static void ask(IBinder b) {
        byte[] raw = query(b, LOGIC);
        if (raw != null) take(raw);
    }

    /** Pita jedan deo fabričkog sistema za trenutno stanje (samo čitanje); null = nema odgovora. */
    static byte[] query(IBinder b, String logic) {
        Parcel d = Parcel.obtain(), r = Parcel.obtain();
        String out;
        byte[] raw = null;
        try {
            Bundle q = new Bundle();
            q.putInt(X_TO, GET_INFO);
            d.writeInterfaceToken(IFACE);
            d.writeString(logic);
            d.writeInt(GET_INFO);
            d.writeInt(1);
            q.writeToParcel(d, 0);
            b.transact(IBinder.FIRST_CALL_TRANSACTION, d, r, 0);
            r.readException();
            if (r.readInt() == 0) out = "prazan odgovor";
            else { raw = r.marshall(); out = raw.length + " bajtova"; }
        } catch (Throwable e) {
            out = String.valueOf(e);
        } finally {
            d.recycle();
            r.recycle();
        }
        if (LOGIC.equals(logic)) info = out;
        return raw;
    }

    /**
     * U odgovoru je i imenik, u klasama koje postoje samo u fabričkoj aplikaciji, pa Bundle ne može da se otvori (Android
     * bi bacio grešku zbog nepoznate klase). Zato se u sirovim podacima traže samo potrebna polja.
     */
    static void take(byte[] raw) {
        String s = text(raw, K_SONG), a = text(raw, K_ARTIST);
        int st = number(raw, K_STATUS), h = number(raw, K_HFP);
        title = clean(s);
        artist = clean(a);
        if (st > 0) status = st;
        if (h >= 0) hfp = h;
        if (h == 0) PhoneLevel.linked(false);
        takePhone(raw);
        tell();
    }

    private static void takePhone(byte[] raw) {
        String who = clean(paired(raw, clean(text(raw, K_MAC))));
        if (who == null) who = clean(text(raw, K_PHONE));
        if (who != null) phone = who;
    }

    /** Ime iz spiska uparenih telefona za adresu onog koji je povezan; tako ga prikazuje i fabrička aplikacija. */
    private static String paired(byte[] b, String mac) {
        if (mac == null) return null;
        for (int p = after(b, PAIRED, 0); p >= 0; p = after(b, PAIRED, p)) {
            int name = p + 4;   // posle celog broja
            if (name + 4 > b.length) return null;
            int n = i32(b, name);
            if (n > 0 && n <= 4096 && mac.equals(string(b, name + size(n)))) return string(b, name);
        }
        return null;
    }

    /** Koliko bajtova zauzima tekst: dužina, slova po dva bajta, nula na kraju, dopuna do 4. */
    private static int size(int n) { return (4 + (n + 1) * 2 + 3) & ~3; }

    /** Mesto odmah iza prvog pojavljivanja teksta od mesta from; -1 ako ga nema. */
    private static int after(byte[] b, String key, int from) {
        int n = key.length(), size = size(n);
        for (int i = from; i + size + 4 <= b.length; i += 4) {
            if (i32(b, i) != n) continue;
            int k = 0;
            while (k < n && (b[i + 4 + k * 2] & 0xFF | (b[i + 5 + k * 2] & 0xFF) << 8) == key.charAt(k)) k++;
            if (k == n) return i + size;
        }
        return -1;
    }

    /** Mesto vrednosti posle naziva polja, ako je vrednost traženog tipa (0 = tekst, 1 = ceo broj); inače -1. */
    private static int find(byte[] b, String key, int type) {
        for (int p = after(b, key, 0); p >= 0; p = after(b, key, p)) if (i32(b, p) == type) return p + 4;
        return -1;
    }

    static String text(byte[] b, String key) { return string(b, find(b, key, 0)); }

    private static String string(byte[] b, int p) {
        if (p < 0 || p + 4 > b.length) return null;
        int n = i32(b, p);
        if (n <= 0 || n > 4096 || p + 4 + n * 2 > b.length) return null;
        StringBuilder s = new StringBuilder(n);
        for (int k = 0; k < n; k++) s.append((char) (b[p + 4 + k * 2] & 0xFF | (b[p + 5 + k * 2] & 0xFF) << 8));
        return s.toString();
    }

    static int number(byte[] b, String key) {
        int p = find(b, key, 1);
        return p < 0 || p + 4 > b.length ? -1 : i32(b, p);
    }

    private static int i32(byte[] b, int i) {
        return b[i] & 0xFF | (b[i + 1] & 0xFF) << 8 | (b[i + 2] & 0xFF) << 16 | (b[i + 3] & 0xFF) << 24;
    }

    private static final BroadcastReceiver receiver = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) {
            try { event(i.getExtras()); } catch (Throwable ignored) { }   // spiskovi u nepoznatim klasama: ne trebaju
        }
    };

    private static void event(Bundle x) {
        if (x == null || x.getInt(X_FROM, -1) < 0) return;   // naša dugmad idu istim putem, u drugom smeru
        int id = x.getInt(X_ID, -1);
        got++;
        note(id, x);
        if (id == SONG) title = clean(x.getString(K_SONG));
        else if (id == ARTIST) artist = clean(x.getString(K_ARTIST));
        else if (id == ALBUM) album = clean(onlyText(x));
        else if (id == STATUS) {
            boolean was = Boolean.TRUE.equals(playing());
            status = x.getInt(K_STATUS, status);
            if (!was && Boolean.TRUE.equals(playing())) started = true;
        }
        else if (id == PHONE) {
            String who = clean(x.getString(K_PHONE));
            if (who != null) phone = who;
        }
        else if (id == HFP) {
            boolean was = hfp >= 2;
            hfp = x.getInt(K_HFP, hfp);
            if (!was && hfp >= 2) { askPhone(); PhoneLevel.linked(true); }   // ime ne stiže uvek kao događaj (isti telefon kao prošli put), pa se pita
            if (hfp == 0) PhoneLevel.linked(false);
            if (hfp == 0) { title = artist = album = null; status = -1; }   // telefon je otišao: pesma ne sme da sačeka sledeći
        }
        else return;
        tell();
    }

    static void askPhone() {
        Handler b = bg;
        if (b == null) return;
        b.removeCallbacks(askWho);
        b.postDelayed(askWho, 500);
    }

    private static final Runnable askWho = new Runnable() { public void run() {
        IBinder b = main;
        byte[] raw = b == null ? null : query(b, LOGIC);
        if (raw == null) return;
        takePhone(raw);   // samo ime: pesma koja je u međuvremenu stigla ostaje
        Phone.tell();
    }};

    static boolean control(String k) { return X_ID.equals(k) || X_FROM.equals(k) || X_TO.equals(k); }

    private static String onlyText(Bundle x) {
        for (String k : x.keySet()) if (!control(k) && x.get(k) instanceof String) return x.getString(k);
        return null;
    }

    private static void note(int id, Bundle x) {
        boolean plain = false;
        for (int p : PLAIN) if (p == id) plain = true;
        StringBuilder b = new StringBuilder();
        for (String k : x.keySet()) if (!control(k)) b.append(b.length() > 0 ? ", " : "").append(k).append(plain ? "=" + x.get(k) : "");
        synchronized (seen) { seen.put(id, b.toString()); }
    }

    private static String clean(String s) {
        s = s == null ? "" : s.trim();
        return s.length() == 0 ? null : s;
    }

    /** Pesma, izvođač i stanje stižu odvojeno, jedno za drugim: sačeka se da stigne sve, pa se prikaže odjednom. */
    private static void tell() {
        ui.removeCallbacks(teller);
        ui.postDelayed(teller, 150);
    }

    private static final Runnable teller = new Runnable() { public void run() {
        Listener l = listener;
        if (l != null) l.onWwc2Bt();
        Phone.tell();
        boolean s = started;
        started = false;
        Wwc2Sound.phone(s);
    }};

    /** Neki telefoni povežu samo zvuk, bez telefonskog dela (hfp = 0): tada važi pesma koja svira. */
    static boolean hasSong() { return present && title != null && (hfp != 0 || Boolean.TRUE.equals(playing())); }

    /** Telefon je povezan (i kad je samo zvuk, vidi {@link #hasSong}). */
    static boolean linked() { return present && (hfp >= 2 || Boolean.TRUE.equals(playing())); }

    /** null dok jedinica ne javi. */
    static Boolean playing() { return status < 0 ? null : status == 1 || status == 5; }

    /** Svira pesma sa telefona. */
    static boolean sounding() { return hasSong() && Boolean.TRUE.equals(playing()); }

    /** -1 prethodna, 1 sledeća, 0 pusti ili pauziraj; false = nije ta jedinica ili nema pesme sa telefona. */
    static boolean command(int dir) {
        if (!hasSong() || app == null) return false;
        int id = dir > 0 ? C_NEXT : dir < 0 ? C_PREV : C_PLAY_PAUSE;
        try {
            app.sendBroadcast(new Intent(LOGIC).putExtra(X_ID, id).putExtra(X_TO, id));
            BtBridge.log("wwc2: dugme " + (dir > 0 ? "sledeća" : dir < 0 ? "prethodna" : "pusti/pauza"));
            return true;
        } catch (Throwable e) { return false; }
    }

    static String report() {
        if (!present) return "Bluetooth wwc2 (com.wwc2.bluetooth): nije ta jedinica";
        StringBuilder b = new StringBuilder("Bluetooth wwc2 (com.wwc2.bluetooth): ").append(state).append(" · odgovor: ").append(info)
            .append(" · događaja ").append(got).append("\n  pesma: ").append(title).append(" — ").append(artist)
            .append(" · stanje ").append(status).append(" · telefon ").append(hfp);
        synchronized (seen) { for (Map.Entry<Integer, String> e : seen.entrySet()) b.append("\n  događaj ").append(e.getKey()).append(": ").append(e.getValue()); }
        return b.append('\n').append(Wwc2Sound.report()).toString();
    }
}
