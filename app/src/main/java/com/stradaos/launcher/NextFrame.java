package com.stradaos.launcher;

import android.os.SystemClock;
import android.view.View;

/**
 * Sledeći kadar animacije, najviše jedan na čekanju. View.postInvalidateDelayed ne pamti da je kadar već zakazan: svaki
 * invalidate() sa strane (GPS, pesma) usred animacije pokrene još jedan niz kadrova, pa je mapa umesto najviše 30 puta u
 * sekundi crtana oko 45 (izmereno na Androidu 8.1).
 */
final class NextFrame implements Runnable {
    private final View v;
    private long due;   // kad stiže zakazani kadar, 0 = nijedan nije zakazan

    NextFrame(View v) { this.v = v; }

    void in(int ms) {
        long now = SystemClock.uptimeMillis();
        if (due != 0 && now < due + 500) return;   // 500: ako se poruka izgubila (pogled skinut sa ekrana), zakazuje se nov
        due = now + ms;
        v.removeCallbacks(this);
        v.postDelayed(this, ms);
    }

    @Override public void run() { due = 0; v.invalidate(); }
}
