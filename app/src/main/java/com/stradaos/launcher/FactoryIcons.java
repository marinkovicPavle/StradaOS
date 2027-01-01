package com.stradaos.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffColorFilter;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;

import java.io.InputStream;
import java.util.HashMap;

/**
 * Ikonice fabričkih aplikacija u stilu StradaOS-a. Fabričke aplikacije wwc2 jedinice uglavnom imaju zelenog robota iz
 * Android Studija ili staru ikonicu sa senkama, pa odskaču u traci i u spisku aplikacija. Same aplikacije se ne diraju
 * (potpisao ih je proizvođač): StradaOS samo crta drugu sliku. Ikonica koju je korisnik sam izabrao i pack ikonica imaju
 * prednost, a aplikacije sa svojim znakom (YouTube, AIMP, ZLINK…) ostaju kakve jesu.
 */
final class FactoryIcons {
    static final String PREF = "fab_icons";
    /** Stil: 0 = u boji, 1 = jednobojne kao donja traka (podrazumevano), 2 = fabričke. */
    static final int COLOR = 0, MONO = 1, FACTORY = 2;

    /** Paket ili paket/aktivnost → crtež iz assets/ic i boja pločice. */
    private static final Object[][] MAP = {
        {"com.wwc2.bluetooth/com.wwc2.bluetooth.ui.BTMusicActivity", "headphones", 0xFFD6336C},
        {"com.wwc2.bluetooth", "bluetooth", 0xFF2979FF},
        {"com.wwc2.settings", "settings", 0xFF5C6675},
        {"com.wwc2.launcher", "home", 0xFF364FC7},
        {"com.wwc2.main", "memory", 0xFF4C5566},
        {"com.wwc2.mainui", "tune", 0xFF4C5566},
        {"com.wwc2.audio", "music_note", 0xFFD6336C},
        {"com.wwc2.video", "movie", 0xFFE03131},
        {"com.wwc2.radio", "radio", 0xFFE8590C},
        {"com.wwc2.dvr", "videocam", 0xFF0B8F6A},
        {"com.wwc2.canbusapk", "directions_car", 0xFF1C7ED6},
        {"com.wwc2.canmcusdk", "memory", 0xFF1971C2},
        {"com.wwc2.canmcuupdate", "system_update", 0xFF1971C2},
        {"com.wwc2.mcuupdate", "system_update", 0xFF1971C2},
        {"com.wwc2.fota", "system_update", 0xFF2F9E44},
        {"com.wwc2.systemupdate_apk", "system_update", 0xFF2F9E44},
        {"com.wwc2.autotest", "science", 0xFF862E9C},
        {"com.wwc2.imei_tool", "sim_card", 0xFF5F6B7A},
        {"com.wwc2.poweroff", "power_settings_new", 0xFFC2255C},
        {"com.wwc2.systempermission", "verified_user", 0xFF5C6675},
        {"com.wwc2.black", "dark_mode", 0xFF364FC7},
        {"com.android.settings", "tune", 0xFF5C6675},
        {"com.android.contacts", "person", 0xFF1C7ED6},
        {"com.android.dialer", "call", 0xFF2F9E44},
        {"com.android.mms", "chat", 0xFF2F9E44},
        {"com.android.messaging", "chat", 0xFF2F9E44},
        {"com.android.email", "mail", 0xFF1971C2},
        {"com.android.documentsui", "download", 0xFF1098AD},
        {"com.android.providers.downloads.ui", "download", 0xFF1098AD},
        {"com.android.gallery3d", "photo_library", 0xFF7048E8},
        {"com.android.camera2", "photo_camera", 0xFF0B8F6A},
        {"com.android.browser", "public", 0xFF1971C2},
        {"com.android.music", "music_note", 0xFFD6336C},
        {"com.android.calculator2", "calculate", 0xFFF08C00},
        {"com.android.calendar", "calendar_month", 0xFF1C7ED6},
        {"com.android.deskclock", "alarm", 0xFF364FC7},
        {"com.android.soundrecorder", "mic", 0xFFE03131},
        {"com.mediatek.filemanager", "folder", 0xFFE67700},
        {"com.mediatek.fmradio", "radio", 0xFFE8590C},
        {"com.android.fmradio", "radio", 0xFFE8590C},
    };
    private static final int OTHER = 0xFF4C5566;

    /** Gotove pločice (malo ih je, 192 × 192); ključ nosi stil i temu. */
    private static final HashMap<String, Bitmap> cache = new HashMap<String, Bitmap>();

    private static Object[] find(String pkg, String cls) {
        if (pkg == null) return null;
        String full = pkg + "/" + (cls != null && cls.startsWith(".") ? pkg + cls : cls);
        Object[] byPkg = null;
        for (Object[] m : MAP) {
            if (m[0].equals(full)) return m;
            if (m[0].equals(pkg)) byPkg = m;
        }
        // fabrička aplikacija koju ne poznajemo: bolje neutralna pločica nego zeleni robot
        return byPkg != null ? byPkg : pkg.startsWith("com.wwc2.") ? new Object[]{pkg, "apps", OTHER} : null;
    }

    static int style(Context c) { return Obd.prefs(c).getInt(PREF, MONO); }

    /** Ikonica za fabričku aplikaciju, ili null ako je nemamo ili su izabrane fabričke. Radi i van glavne niti. */
    static Drawable icon(Context c, String pkg, String cls, int circle, int ink) {
        int st = style(c);
        if (st == FACTORY) return null;
        Object[] m = find(pkg, cls);
        if (m == null) return null;
        try {
            int bg = st == MONO ? circle : (Integer) m[2], fg = st == MONO ? ink : 0xFFFFFFFF;
            Bitmap b = tile(c, (String) m[1], bg, fg);
            return b != null ? new BitmapDrawable(c.getResources(), b) : null;
        } catch (Throwable e) { Guard.log("Fabrička ikonica " + pkg + ": " + e); return null; }
    }

    static Drawable icon(Context c, ComponentName cn, int circle, int ink) {
        return cn != null ? icon(c, cn.getPackageName(), cn.getClassName(), circle, ink) : null;
    }

    private static synchronized Bitmap tile(Context c, String glyph, int bg, int fg) throws Exception {
        String k = glyph + "#" + bg + "#" + fg;
        Bitmap b = cache.get(k);
        if (b != null) return b;
        InputStream in = c.getAssets().open("ic/" + glyph + ".png");
        Bitmap g;
        try { g = BitmapFactory.decodeStream(in); } finally { in.close(); }
        if (g == null) return null;
        int z = AppIcons.SIZE;
        b = Bitmap.createBitmap(z, z, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(b);
        Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        p.setColor(bg);
        cv.drawRoundRect(new RectF(z * 0.04f, z * 0.04f, z * 0.96f, z * 0.96f), z * 0.23f, z * 0.23f, p);
        p.setColorFilter(new PorterDuffColorFilter(fg, PorterDuff.Mode.SRC_IN));
        cv.drawBitmap(g, null, new RectF(z * 0.2f, z * 0.2f, z * 0.8f, z * 0.8f), p);
        cache.put(k, b);
        return b;
    }

    private FactoryIcons() { }
}
