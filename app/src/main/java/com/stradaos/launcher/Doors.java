package com.stradaos.launcher;

import android.accessibilityservice.AccessibilityService;
import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.database.ContentObserver;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * wwc2 jedinice: malo obaveštenje o otvorenim vratima umesto fabričkog, koje prekrije ceo ekran.
 *
 * Fabrički prikaz crta servis {@code com.wwc2.canbusapk.CarDoorService}, koji se pokrene svaki put kad se neka vrata
 * otvore i nema svoj prekidač. Dok je opcija uključena, StradaOS prati iste podatke (vrata u {@code car_info}), pokaže
 * svoje obaveštenje i tek onda zaustavi taj servis, isto što uradi i dodir po njemu. Podešavanja i CAN kutija se ne
 * diraju, pa je bez opcije sve kao pre. Bez pristupačnosti nema gde da se crta: tada ostaje fabrički prikaz.
 *
 * Preko kamere za rikverc se ne crta ({@code camera_status}), kao ni fabrički prikaz.
 */
final class Doors {
    private Doors() { }

    static final String P_ON = "doors_mini";
    private static final String[] KEYS = {"LEFT_FRONT_DOOR", "RIGHT_FRONT_DOOR", "LEFT_BACK_DOOR", "RIGHT_BACK_DOOR", "TRUNK_DOOR", "CAR_HOOD"};
    private static final String[] TEXT = {"Puerta delantera izquierda abierta", "Puerta delantera derecha abierta",
        "Puerta trasera izquierda abierta", "Puerta trasera derecha abierta", "Maletero abierto", "Capó abierto"};
    static final int LF = 1, RF = 2, LB = 4, RB = 8, TRUNK = 16, HOOD = 32;
    private static final ComponentName POPUP = new ComponentName("com.wwc2.canbusapk", "com.wwc2.canbusapk.CarDoorService");
    /** Kad se gasi fabrički prikaz posle otvaranja: pokreće se tek pošto podaci stignu, na sporoj jedinici i kasnije. */
    private static final int[] CLOSE_AT = {0, 100, 250, 500, 1000, 2000, 3500};
    /** Dok motor radi, podaci se menjaju više puta u sekundi (obrtaji): ne čita se češće od ovoga. */
    private static final long GAP_MS = 300;

    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static volatile ContentObserver watch;
    private static boolean pending;
    private static long readAt;
    private static volatile int seen;
    private static boolean seenCamera;
    /** Poslednje otvaranje, za dijagnostiku: koliko puta je fabrički prikaz zatvoren i posle koliko. */
    private static volatile int closed;
    private static volatile long closedMs = -1;

    // samo glavna nit
    private static View view;
    private static WindowManager wm;
    private static int mask, hidden;
    private static boolean camera;

    static boolean supported(Context c) { return !Canal.PLAY && Build.VERSION.SDK_INT >= 22 && Wwc2.hasCar(c); }

    static boolean on(Context c) { return c.getSharedPreferences("launcher", 0).getBoolean(P_ON, false); }

    /** Uključuje ili isključuje praćenje prema podešavanju i pristupačnosti. */
    static synchronized void refresh(Context c) {
        final Context app = c.getApplicationContext();
        final Handler b = Wwc2.handler();
        boolean run = b != null && NotifArt.service() != null && on(app) && supported(app);
        if (run == (watch != null)) return;
        if (run) {
            watch = new ContentObserver(b) { @Override public void onChange(boolean self) { soon(app, b); } };
            try {
                app.getContentResolver().registerContentObserver(Uri.withAppendedPath(Wwc2.CAN, "car_info"), true, watch);
                app.getContentResolver().registerContentObserver(Wwc2.uri(Wwc2.CAMERA), true, watch);
            } catch (Throwable e) { Guard.log("Vrata: " + e); }
            b.post(new Runnable() { public void run() { seen = 0; soon(app, b); } });
        } else {
            try { app.getContentResolver().unregisterContentObserver(watch); } catch (Throwable ignored) { }
            watch = null;
            ui.post(new Runnable() { public void run() { mask = hidden = 0; hide(); } });
        }
    }

    /** Pozadinska nit: jedno čitanje za sve promene koje stignu zajedno. */
    private static void soon(final Context app, final Handler b) {
        if (pending) return;
        pending = true;
        long wait = GAP_MS - (SystemClock.elapsedRealtime() - readAt);
        b.postDelayed(new Runnable() { public void run() {
            pending = false;
            readAt = SystemClock.elapsedRealtime();
            if (watch != null) read(app, b);
        }}, Math.max(30, Math.min(GAP_MS, wait)));
    }

    private static void read(final Context app, final Handler b) {
        int m = 0;
        try {
            Bundle x = app.getContentResolver().call(Wwc2.CAN, "car_info", null, null);
            if (x != null) for (int i = 0; i < KEYS.length; i++) if (x.getBoolean(KEYS[i], false)) m |= 1 << i;
        } catch (Throwable ignored) { }
        boolean cam = m != 0 && "true".equals(Wwc2.read(app, Wwc2.CAMERA));
        if (m != seen || cam != seenCamera) {
            final int now = m;
            final boolean opened = (m & ~seen) != 0, c = cam;
            final long at = SystemClock.elapsedRealtime();
            seen = m;
            seenCamera = cam;
            ui.post(new Runnable() { public void run() {
                if (update(now, c, opened) && opened) for (int d : CLOSE_AT) b.postDelayed(new Runnable() { public void run() { closePopup(app, at); } }, d);
            }});
        }
        // dok je nešto otvoreno, proverava se i bez javljanja: obaveštenje ne sme da ostane posle zatvaranja ni preko kamere
        if (m != 0) b.postDelayed(new Runnable() { public void run() { if (watch != null) soon(app, b); } }, 1000);
    }

    private static void closePopup(Context app, long at) {
        if (watch == null) return;
        try {
            if (!app.stopService(new Intent().setComponent(POPUP))) return;
            closed++;
            closedMs = SystemClock.elapsedRealtime() - at;
        } catch (Throwable e) { Guard.log("Vrata: " + e); }
    }

    /** Glavna nit; vraća true ako je obaveštenje na ekranu (samo tada se fabričko sklanja). */
    private static boolean update(int now, boolean cam, boolean opened) {
        mask = now;
        camera = cam;
        if (opened || now == 0) hidden = 0;
        if (now == 0 || cam || hidden != 0) { hide(); return false; }
        return show();
    }

    private static boolean show() {
        AccessibilityService s = NotifArt.service();
        if (s == null || watch == null) return false;
        try {
            if (view != null) { ((Card) view).set(mask); wm.updateViewLayout(view, params(s)); return true; }
            I18n.init(s, s.getSharedPreferences("launcher", 0));
            Card v = new Card(s);
            v.set(mask);
            v.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { hidden = mask; hide(); } });
            WindowManager w = (WindowManager) s.getSystemService(Context.WINDOW_SERVICE);
            view = v;
            w.addView(v, params(s));
            wm = w;
            return true;
        } catch (Throwable e) { view = null; Guard.log("Vrata, prikaz: " + e); return false; }
    }

    @SuppressLint("InlinedApi")
    private static WindowManager.LayoutParams params(Context c) {
        Card v = (Card) view;
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(v.width(), v.height(), WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        p.y = Math.round(6 * v.u);
        p.setTitle("StradaOS: vrata");
        return p;
    }

    private static void hide() {
        View v = view;
        view = null;
        if (v != null) try { wm.removeView(v); } catch (Throwable ignored) { }
    }

    static String text(int m) {
        for (int i = 0; i < TEXT.length; i++) if (m == 1 << i) return TEXT[i];
        return "Hay varias puertas abiertas";
    }

    static String report(Context c) {
        return "malo obaveštenje o vratima: " + (on(c) ? "uključeno" : "isključeno") + (watch != null ? ", prati" : ", ne prati") + " · otvoreno " + Integer.toBinaryString(seen)
            + " · fabričko zatvoreno " + closed + " puta" + (closedMs >= 0 ? ", poslednji put posle " + closedMs + " ms" : "");
    }

    /** Auto odozgo sa crvenim otvorenim vratima, i naziv onoga što je otvoreno. Mere su za ekran visine 480. */
    private static final class Card extends View {
        private static final int WARN = 0xFFFF453A;
        final float u;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path path = new Path();
        private int m;
        private String t = "";

        Card(Context c) {
            super(c);
            android.util.DisplayMetrics d = c.getResources().getDisplayMetrics();
            u = Math.min(d.widthPixels, d.heightPixels) / 480f;
        }

        void set(int mask) {
            m = mask;
            t = I18n.t(text(mask));
            setContentDescription(t);
            invalidate();
        }

        private void font() {
            p.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            p.setTextSize(20 * u);
        }

        int width() { font(); return Math.round(p.measureText(t) + 100 * u); }

        int height() { return Math.round(76 * u); }

        @Override protected void onDraw(Canvas c) {
            float h = getHeight(), w = getWidth();
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xF21B1E25);
            r.set(0, 0, w, h);
            c.drawRoundRect(r, 20 * u, 20 * u, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(1.5f * u);
            p.setColor(0x66FF453A);
            r.inset(p.getStrokeWidth() / 2, p.getStrokeWidth() / 2);
            c.drawRoundRect(r, 19 * u, 19 * u, p);
            p.setStyle(Paint.Style.FILL);
            car(c, 42 * u, h / 2);
            font();
            p.setColor(0xFFF2F3F5);
            c.drawText(t, 80 * u, h / 2 - (p.ascent() + p.descent()) / 2, p);
        }

        private void car(Canvas c, float x, float y) {
            float a = 12 * u, b = 30 * u;   // pola širine i pola dužine
            door(c, x - a, y - 10 * u, -1, LF);
            door(c, x + a, y - 10 * u, 1, RF);
            door(c, x - a, y + 4 * u, -1, LB);
            door(c, x + a, y + 4 * u, 1, RB);
            p.setColor(0xFFD5D9DF);
            r.set(x - a, y - b, x + a, y + b);
            c.drawRoundRect(r, 8 * u, 9 * u, p);
            if ((m & HOOD) != 0) { p.setColor(WARN); r.set(x - a + 2 * u, y - b + 1.5f * u, x + a - 2 * u, y - 14 * u); c.drawRoundRect(r, 6 * u, 6 * u, p); }
            if ((m & TRUNK) != 0) { p.setColor(WARN); r.set(x - a + 2 * u, y + 20 * u, x + a - 2 * u, y + b - u); c.drawRoundRect(r, 5 * u, 5 * u, p); }
            p.setColor(0xFF2A2F38);   // prednje i zadnje staklo
            glass(c, x, y - 13 * u, 9.5f * u, y - 6 * u, 7.5f * u);
            glass(c, x, y + 18 * u, 9 * u, y + 12 * u, 7.5f * u);
        }

        private void glass(Canvas c, float x, float y1, float w1, float y2, float w2) {
            path.reset();
            path.moveTo(x - w1, y1);
            path.lineTo(x + w1, y1);
            path.lineTo(x + w2, y2);
            path.lineTo(x - w2, y2);
            path.close();
            c.drawPath(path, p);
        }

        /** Otvorena vrata: šarka je napred, pa su zakrenuta ka zadnjem delu. */
        private void door(Canvas c, float x, float y, int side, int bit) {
            if ((m & bit) == 0) return;
            p.setColor(WARN);
            c.save();
            c.rotate(-side * 50, x, y);
            r.set(x - 1.8f * u, y, x + 1.8f * u, y + 15 * u);
            c.drawRoundRect(r, 1.5f * u, 1.5f * u, p);
            c.restore();
        }
    }
}
