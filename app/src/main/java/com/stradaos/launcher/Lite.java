package com.stradaos.launcher;

import android.app.ActivityManager;
import android.content.Context;
import android.graphics.Bitmap;

/**
 * Skromne jedinice (do oko 1,5 GB RAM-a, npr. MT6580 sa 1 GB): StradaOS uzima manje memorije i ređe crta mapu, da
 * CarPlay i muzika ispred njega imaju dovoljno. Na jačim ekranima sve ostaje kao u originalu.
 */
final class Lite {
    private Lite() { }

    private static int ram;   // MB, 0 = još nije pročitano

    static void init(Context c) {
        if (ram > 0) return;
        try {
            ActivityManager.MemoryInfo m = new ActivityManager.MemoryInfo();
            ((ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).getMemoryInfo(m);
            ram = (int) (m.totalMem >> 20);
        } catch (Throwable ignored) { }
    }

    static int ramMb() { return ram; }

    static boolean on() { return ram > 0 && ram <= 1536; }

    /** Najveća strana omota pesme u memoriji: plejer ga crta u najviše 300-tinak piksela, a aplikacije šalju i 1500x1500 (9 MB). */
    private static final int ART = 480;

    /** Omot smanjen na meru koja se vidi (po pola, da ostane oštar); ako ne može, isti kakav je stigao. */
    static Bitmap art(Bitmap b) {
        if (b == null) return null;
        try {
            int w = b.getWidth(), h = b.getHeight();
            if (Math.max(w, h) <= ART) return b;
            Bitmap out = b;
            while (Math.max(w, h) > ART) {
                float k = Math.max(0.5f, ART / (float) Math.max(w, h));
                w = Math.max(1, Math.round(w * k));
                h = Math.max(1, Math.round(h * k));
                Bitmap n = Bitmap.createScaledBitmap(out, w, h, true);
                if (out != b && n != out) out.recycle();
                out = n;
            }
            return out;
        } catch (Throwable e) { return b; }
    }

    /** Otisak slike (mere i 144 tačke): ista slika stigne kao nova pri svakom obaveštenju o pesmi. 0 = ne može da se pročita. */
    static long mark(Bitmap b) {
        try {
            int w = b.getWidth(), h = b.getHeight();
            long m = 31L * w + h;
            for (int i = 0; i < 12; i++)
                for (int j = 0; j < 12; j++) m = m * 1000003L + b.getPixel((int) ((i + 0.5f) * w / 12), (int) ((j + 0.5f) * h / 12));
            return m == 0 ? 1 : m;
        } catch (Throwable e) { return 0; }
    }
}
