package com.stradaos.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.Binder;
import android.os.Handler;
import android.os.IBinder;
import android.os.Parcel;
import android.view.View;

/**
 * Baterija i signal telefona povezanog Bluetooth-om na wwc2 jedinicama.
 *
 * Bluetooth modul (Goodocom) to dobija od telefona, a fabrički sistem ne koristi. Servis {@code GocsdkService} ga javlja
 * svakome ko mu se prijavi, zajedno sa svim ostalim; ovde se čita samo ta jedna poruka, a ostale se ni ne otvaraju. Servisu
 * se šalje samo prijava i pitanje za ta dva broja. Ako ga nema ili odbije vezu, ništa se ne prikazuje.
 *
 * Dok radi CarPlay, jedinica gasi svoj Bluetooth, pa podatka nema. Brojevi poruka su iz fabričke aplikacije com.wwc2.main;
 * kod nije preuzet.
 */
final class PhoneLevel {
    private PhoneLevel() { }

    static final String P_ON = "phone_level";
    private static final String PKG = "com.goodocom.gocsdk", SERVICE = "com.goodocom.gocsdk.service.GocsdkService";
    private static final String I_SERVICE = "com.goodocom.gocsdk.IGocsdkService", I_CALLBACK = "com.goodocom.gocsdk.IGocsdkCallback";
    private static final int T_REGISTER = 1, T_UNREGISTER = 2, T_ASK = 112, C_LEVEL = 62;

    /** 0–5; -1 dok telefon ne javi. */
    static volatile int signal = -1, battery = -1;

    private static Context app;
    private static Handler bg;
    private static IBinder service;
    private static boolean bound;
    // dijagnostika
    private static volatile String state = "nije povezano", raw = "";

    /** Servis zove i čeka odgovor, pa se ovde ne sme ništa raditi: vrednosti se zapamte i odmah se vraća. */
    private static final Binder callback = new Binder() {
        @Override protected boolean onTransact(int code, Parcel in, Parcel out, int flags) throws android.os.RemoteException {
            if (code == INTERFACE_TRANSACTION) { if (out != null) out.writeString(I_CALLBACK); return true; }
            if (code < FIRST_CALL_TRANSACTION || code > LAST_CALL_TRANSACTION) return super.onTransact(code, in, out, flags);
            if (code == C_LEVEL) try {
                in.enforceInterface(I_CALLBACK);
                int s = in.readInt(), b = in.readInt();
                raw = s + "/" + b;
                set(s, b);
            } catch (Throwable ignored) { }
            if (out != null) out.writeNoException();
            return true;
        }
    };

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

    static synchronized void start(Context c, Handler thread) {
        if (bound || thread == null || !c.getSharedPreferences("launcher", 0).getBoolean(P_ON, true)) return;
        app = c.getApplicationContext();
        bg = thread;
        try {
            // bez BIND_AUTO_CREATE: servis drži fabrički sistem, StradaOS ga nikad sam ne pokreće
            bound = app.bindService(new Intent(SERVICE).setComponent(new ComponentName(PKG, SERVICE)), conn, 0);
            state = bound ? "čeka se servis" : "servis nije dostupan";
            if (!bound) app.unbindService(conn);   // i odbijenu vezu Android pamti dok se ne vrati
        } catch (Throwable e) { if (bound) state = "servis: " + e; else state = "servis nije dostupan: " + e; }
    }

    static synchronized void stop() {
        if (!bound) return;
        final IBinder b = service;
        service = null;
        bound = false;
        if (b != null) call(b, T_UNREGISTER, true);
        try { app.unbindService(conn); } catch (Throwable ignored) { }
        state = "isključeno";
        set(-1, -1);
    }

    private static final ServiceConnection conn = new ServiceConnection() {
        public void onServiceConnected(ComponentName n, final IBinder b) {
            service = b;
            bg.post(new Runnable() { public void run() {
                state = call(b, T_REGISTER, true) ? "prijavljeno" : "prijava nije uspela";
                call(b, T_ASK, false);
            }});
        }
        public void onServiceDisconnected(ComponentName n) { service = null; state = "veza prekinuta"; set(-1, -1); }
    };

    /** Telefon se povezao ili je otišao. Bez pitanja bi se čekalo da se nešto od ta dva promeni. */
    static void linked(boolean on) {
        if (!on) { set(-1, -1); return; }
        final IBinder b = service;
        if (b == null || bg == null) return;
        bg.postDelayed(new Runnable() { public void run() { if (service == b) call(b, T_ASK, false); } }, 3000);
    }

    private static boolean call(IBinder b, int code, boolean withCallback) {
        Parcel in = Parcel.obtain(), out = Parcel.obtain();
        try {
            in.writeInterfaceToken(I_SERVICE);
            if (withCallback) in.writeStrongBinder(callback);
            if (!b.transact(code, in, out, 0)) return false;
            out.readException();
            return true;
        } catch (Throwable e) { state = "poziv " + code + ": " + e; return false; }
        finally { in.recycle(); out.recycle(); }
    }

    static String report() { return state + ", signal/baterija " + (raw.length() > 0 ? raw : "nije stiglo"); }

    /** Stubići signala i baterija od pet delova, uz Bluetooth ikonu na gornjoj traci. */
    static final class Bars extends View {
        static final float W = 68, H = 20;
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
            if (sig >= 0) for (int i = 0; i < 5; i++) {
                float x = i * 5 * s, h = (4.5f + i * 2.4f) * s;
                p.setStyle(Paint.Style.FILL);
                p.setColor(i < sig ? text : off);
                r.set(x, mid + 7 * s - h, x + 3.4f * s, mid + 7 * s);
                c.drawRoundRect(r, 1.2f * s, 1.2f * s, p);
            }
            if (bat < 0) return;
            float x = (sig >= 0 ? 35 : 0) * s, w = 28 * s, h = 14.5f * s, st = 1.6f * s;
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
