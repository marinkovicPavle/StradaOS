package com.wwc2.canbusapk;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;

/**
 * Prazan servis StradaOS-a, istog imena kao fabrička traka klime. Dok radi, fabrički sistem misli da je njegova traka
 * već otvorena i ne otvara je. Zašto i kada: {@code com.stradaos.launcher.Takeover}.
 */
public final class AirconditionerService extends Service {
    @Override public IBinder onBind(Intent i) { return new Binder(); }
}
