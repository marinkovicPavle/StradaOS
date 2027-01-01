package com.stradaos.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Parcel;
import android.view.View;

/**
 * Baterija i signal telefona povezanog Bluetooth-om na wwc2 jedinicama, preko root-a.
 *
 * Bluetooth modul (Goodocom) oba broja dobija od telefona, ali ih fabrička aplikacija zbog svoje greške ne prosleđuje:
 * „PS0203" (signal 2, baterija 3) odbaci kao nepoznato stanje uparivanja. Ostane samo red u sistemskom logu. Dozvolu za
 * log ovaj firmver ne prihvata (pm grant ne upiše ništa), pa ga čita root: jedna kratka komanda na svakih {@link #EVERY}
 * ms, i to samo dok je telefon na Bluetooth-u. Ništa ne ostaje da radi između dva čitanja, ni ako jedinica ugasi
 * StradaOS. Iz loga izlaze samo redovi sa vezom i ta dva broja, bez poziva i imena.
 *
 * Dok radi CarPlay, jedinica gasi svoj Bluetooth, pa podatka nema.
 */
final class PhoneLevel {
    private PhoneLevel() { }

    static final String P_ON = "phone_level";
    static final long EVERY = 30000;
    private static final String PKG = "com.goodocom.gocsdk", SERVICE = "com.goodocom.gocsdk.service.GocsdkService";
    private static final String I_SERVICE = "com.goodocom.gocsdk.IGocsdkService", ROW = "onSerialCommand:", END = "kraj";
    private static final int T_ASK = 112;
    /** IA = veza prekinuta, IB = telefon povezan, PSssbb = signal i baterija. Red se bira po tekstu, ne po oznaci u logu. */
    private static final String READ = "p=$(/system/bin/pidof " + PKG + ") && /system/bin/logcat -d -b main -v raw --pid=$p"
        + " | /system/bin/grep -E '^" + ROW + "(I[AB]|PS[0-9]{4})' | /system/bin/tail -n 20; echo " + END;

    /** 0–5; -1 dok telefon ne javi. */
    static volatile int signal = -1, battery = -1;

    private static Context app;
    private static volatile Handler h;
    private static boolean on, bound;
    private static int fails;
    // dijagnostika
    private static volatile String state = "telefon nije povezan", raw = "";
    private static volatile int reads;

    /** Samo jedinice na kojima je ovo provereno: wwc2 sa Goodocom modulom i root-om. */
    static boolean supported(Context c) { return !Canal.PLAY && Wwc2Bt.present && new java.io.File(NotifArt.su).canExecute(); }

    static boolean wanted(Context c) { return supported(c) && c.getSharedPreferences("launcher", 0).getBoolean(P_ON, true); }

    /** Telefon se povezao na Bluetooth jedinice ili je otišao; sme da se zove i kad se ništa nije promenilo. */
    static synchronized void linked(Context c, boolean yes) {
        if (!yes || !wanted(c)) { stop(); return; }
        if (on) return;
        on = true;
        fails = 0;
        app = c.getApplicationContext();
        state = "čeka se prvo čitanje";
        HandlerThread t = new HandlerThread("telefon-log", android.os.Process.THREAD_PRIORITY_BACKGROUND);   // root ume da kasni: nikad na niti pesme
        t.start();
        h = new Handler(t.getLooper());
        ask();
        h.postDelayed(new Read(h), 4000);
    }

    static synchronized void stop() {
        if (!on) return;
        on = false;
        h.removeCallbacksAndMessages(null);
        h.getLooper().quit();
        h = null;
        unbind();
        state = "telefon nije povezan";
        set(-1, -1);
    }

    private static final class Read implements Runnable {
        private final Handler mine;
        Read(Handler mine) { this.mine = mine; }

        public void run() {
            String out = null;
            try { out = NotifArt.root(READ); } catch (Throwable e) { state = "root: " + e; }
            synchronized (PhoneLevel.class) {
                if (h != mine) return;   // telefon je u međuvremenu otišao
                boolean ok = out != null && out.contains(END);
                if (ok) { fails = 0; reads++; take(out); }
                else if (++fails > 1 || out != null) state = "root ne odgovara (" + fails + ")";
                // pri paljenju root ume da krene kasnije od StradaOS-a; ako ga ni posle nema, pita se retko
                mine.postDelayed(this, fails > 5 ? 10 * EVERY : EVERY);
            }
        }
    }

    /** Važi samo ono što je stiglo posle poslednjeg povezivanja: isti red u logu ostane i kad telefon ode. */
    static void take(String out) {
        int s = -1, b = -1;
        boolean fresh = false;
        for (String line : out.split("\n")) {
            int i = line.indexOf(ROW);
            if (i < 0) continue;
            String cmd = line.substring(i + ROW.length()).trim();
            if (cmd.matches("PS\\d{4}.*")) {
                s = Integer.parseInt(cmd.substring(2, 4));
                b = Integer.parseInt(cmd.substring(4, 6));
                fresh = true;
                raw = s + "/" + b;
            } else if (cmd.startsWith("IA") || cmd.startsWith("IB")) { s = b = -1; fresh = false; }
        }
        state = "čita se";
        if (fresh) set(s, b);   // log se briše: kad reda više nema, važi poslednje pročitano
    }

    /** Skala je 0–5, kako telefoni javljaju preko Bluetooth-a; za svaki slučaj se prihvata i procenat. */
    static int level(int v) { return v < 0 || v > 100 ? -1 : v <= 5 ? v : (v + 19) / 20; }

    private static void set(int s, int b) {
        s = level(s);
        b = level(b);
        if (s == signal && b == battery) return;
        signal = s;
        battery = b;
        Phone.tell();
    }

    /** Telefon javlja samo promenu, pa se modul posle povezivanja jednom pita za trenutno stanje; odgovor opet ide u log. */
    private static void ask() {
        try {
            // bez BIND_AUTO_CREATE: servis drži fabrički sistem, StradaOS ga nikad sam ne pokreće
            bound = app.bindService(new Intent(SERVICE).setComponent(new ComponentName(PKG, SERVICE)), conn, 0);
            if (!bound) app.unbindService(conn);   // i odbijenu vezu Android pamti dok se ne vrati
        } catch (Throwable ignored) { }
    }

    private static void unbind() {
        if (!bound) return;
        bound = false;
        try { app.unbindService(conn); } catch (Throwable ignored) { }
    }

    private static final ServiceConnection conn = new ServiceConnection() {
        public void onServiceConnected(ComponentName n, final IBinder b) {
            Handler x = h;
            if (x != null) x.postDelayed(new Runnable() { public void run() {
                Parcel in = Parcel.obtain(), out = Parcel.obtain();
                try {
                    in.writeInterfaceToken(I_SERVICE);
                    b.transact(T_ASK, in, out, 0);
                } catch (Throwable ignored) { }
                finally { in.recycle(); out.recycle(); }
                synchronized (PhoneLevel.class) { unbind(); }
            }}, 2000);
        }
        public void onServiceDisconnected(ComponentName n) { }
    };

    static String report() { return state + ", čitanja " + reads + ", signal/baterija " + (raw.length() > 0 ? raw : "nije stiglo"); }

    /**
     * iPhone crta 4 crtice, a preko Bluetooth-a javlja 0–5: 1. 1. 2027. su 3 crtice na telefonu stigle kao 3. Pet je, kao i
     * četiri, pun signal. Za bateriju stiže samo petina (58 % kao 3), pa procenta nema: Pavle neće približan.
     */
    static int bars(int signal) { return Math.min(signal, 4); }

    /** Četiri crtice signala i baterija od pet delova, uz Bluetooth ikonu na gornjoj traci. */
    static final class Bars extends View {
        static final float W = 64, H = 20;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final float s;
        private final int text, off, ok, low;
        private int sig = -1, bat = -1;

        Bars(Context c, float s, int text, int off, boolean light) {
            super(c);
            this.s = s;
            this.text = text;
            this.off = off;
            ok = light ? 0xFF1FA95A : 0xFF2ECC71;
            low = light ? 0xFFE07B00 : 0xFFFF9F1A;
        }

        void set(int signal, int battery) {
            if (sig == signal && bat == battery) return;
            sig = signal;
            bat = battery;
            invalidate();
        }

        @Override protected void onDraw(Canvas c) {
            float mid = getHeight() / 2f;
            if (sig >= 0) for (int i = 0; i < 4; i++) {
                float x = i * 5.6f * s, h = (4.8f + i * 3) * s;
                p.setStyle(Paint.Style.FILL);
                p.setColor(i < bars(sig) ? text : off);
                r.set(x, mid + 7 * s - h, x + 3.9f * s, mid + 7 * s);
                c.drawRoundRect(r, 1.2f * s, 1.2f * s, p);
            }
            if (bat < 0) return;
            float x = (sig >= 0 ? 31 : 0) * s, w = 28 * s, h = 14.5f * s, st = 1.6f * s;
            int col = bat <= 1 ? low : ok;
            p.setColor(col);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(st);
            r.set(x + st / 2, mid - h / 2 + st / 2, x + w - st / 2, mid + h / 2 - st / 2);
            c.drawRoundRect(r, 4 * s, 4 * s, p);
            p.setStyle(Paint.Style.FILL);
            r.set(x + w + 0.9f * s, mid - 2.6f * s, x + w + 2.9f * s, mid + 2.6f * s);
            c.drawRoundRect(r, s, s, p);
            float in = 3.2f * s, gap = 1.1f * s, cw = (w - 2 * in - 4 * gap) / 5;
            for (int i = 0; i < bat; i++) {
                float cx = x + in + i * (cw + gap);
                r.set(cx, mid - h / 2 + in, cx + cw, mid + h / 2 - in);
                c.drawRoundRect(r, 0.8f * s, 0.8f * s, p);
            }
        }
    }
}
