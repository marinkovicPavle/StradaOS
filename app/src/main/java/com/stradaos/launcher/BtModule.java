package com.stradaos.launcher;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.ServiceConnection;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.Parcel;

/**
 * Paljenje i gašenje Bluetooth modula na wwc2 jedinicama. Telefon je na posebnom modulu (Goodocom), pa Androidov prekidač
 * za njega ne važi; isto radi i fabrička aplikacija: openBlueTooth i closeBlueTooth svog servisa. Modul ne javlja da je
 * ugašen, zato se pamti šta je poslednje poslato, i to samo dok StradaOS radi: posle paljenja jedinica ga sama upali.
 */
final class BtModule {
    private BtModule() { }

    private static final String PKG = "com.goodocom.gocsdk", SERVICE = PKG + ".service.GocsdkService", TOKEN = PKG + ".IGocsdkService";
    private static final int T_OPEN = 71, T_CLOSE = 72;
    static volatile boolean off;

    /** ok ili fail stižu na glavnoj niti; fail i kad servis ne odgovori za tri sekunde. */
    static void set(Activity a, final boolean on, final Runnable fail, final Runnable ok) {
        final Context app = a.getApplicationContext();
        final Handler h = new Handler(Looper.getMainLooper());
        final boolean[] done = {false};
        final ServiceConnection[] c = new ServiceConnection[1];
        final Runnable late = new Runnable() { public void run() { finish(app, c[0], done, fail); } };
        c[0] = new ServiceConnection() {
            public void onServiceConnected(ComponentName n, IBinder b) {
                if (done[0]) return;
                Parcel in = Parcel.obtain(), out = Parcel.obtain();
                boolean sent = false;
                try {
                    in.writeInterfaceToken(TOKEN);
                    sent = b.transact(on ? T_OPEN : T_CLOSE, in, out, 0);
                    out.readException();
                } catch (Throwable e) { sent = false; Guard.log("Bluetooth modul: " + e); }
                finally { in.recycle(); out.recycle(); }
                if (sent) off = !on;
                h.removeCallbacks(late);
                finish(app, this, done, sent ? ok : fail);
            }
            public void onServiceDisconnected(ComponentName n) { }
        };
        boolean bound = false;
        // bez BIND_AUTO_CREATE: servis drži fabrički sistem, StradaOS ga ne pokreće
        try { bound = app.bindService(new Intent(SERVICE).setComponent(new ComponentName(PKG, SERVICE)), c[0], 0); } catch (Throwable ignored) { }
        if (bound) h.postDelayed(late, 3000); else finish(app, c[0], done, fail);
    }

    private static void finish(Context app, ServiceConnection c, boolean[] done, Runnable then) {
        if (done[0]) return;
        done[0] = true;
        try { app.unbindService(c); } catch (Throwable ignored) { }
        if (then != null) then.run();
    }
}
