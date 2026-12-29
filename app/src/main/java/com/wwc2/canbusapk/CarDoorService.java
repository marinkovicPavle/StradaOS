package com.wwc2.canbusapk;

import android.app.Service;
import android.content.Intent;
import android.os.Binder;
import android.os.IBinder;

/**
 * Prazan servis StradaOS-a, istog imena kao fabrički prozor za vrata. Dok radi, fabrički sistem misli da je njegov prozor
 * već otvoren i ne otvara ga. Zašto i kada: {@code com.stradaos.launcher.Takeover}.
 */
public final class CarDoorService extends Service {
    @Override public IBinder onBind(Intent i) { return new Binder(); }
}
