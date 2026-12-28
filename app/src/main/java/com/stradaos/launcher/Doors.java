package com.stradaos.launcher;

import android.accessibilityservice.AccessibilityService;
import android.annotation.SuppressLint;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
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

import java.io.InputStream;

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
    private static final String[] TEXT = {"Puerta delantera izquierda", "Puerta delantera derecha",
        "Puerta trasera izquierda", "Puerta trasera derecha", "Maletero", "Capó"};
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

    /**
     * Prozor preko drugih aplikacija ide kroz pristupačnost, a kad je jedinica ugasi (HomeWatch), kroz dozvolu „Prikaz preko
     * drugih aplikacija", koju jedinica ne dira. Vraća ono preko čega prozor može da se nacrta; null ako nema nijedno.
     */
    static Context host(Context c) {
        AccessibilityService s = NotifArt.service();
        return s != null ? s : Build.VERSION.SDK_INT >= 26 && Modern.canOverlay(c) ? c.getApplicationContext() : null;
    }

    static boolean allowed(Context c) { return host(c) != null; }

    /** Uključuje ili isključuje praćenje prema podešavanju i dozvoli za prozor. */
    static synchronized void refresh(Context c) {
        final Context app = c.getApplicationContext();
        final Handler b = Wwc2.handler();
        boolean run = b != null && host(app) != null && on(app) && supported(app);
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
                if (update(app, now, c, opened) && opened) for (int d : CLOSE_AT) b.postDelayed(new Runnable() { public void run() { closePopup(app, at); } }, d);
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
    private static boolean update(Context app, int now, boolean cam, boolean opened) {
        mask = now;
        camera = cam;
        if (opened || now == 0) hidden = 0;
        if (now == 0 || cam || hidden != 0) { hide(); return false; }
        return show(app);
    }

    private static boolean show(Context app) {
        Context s = host(app);
        if (s == null || watch == null) return false;
        try {
            if (view != null && view.getContext() != s) hide();   // pristupačnost je u međuvremenu upaljena ili ugašena
            if (view != null) { ((Card) view).set(mask); wm.updateViewLayout(view, params(s, (Card) view)); return true; }
            I18n.init(s, s.getSharedPreferences("launcher", 0));
            Card v = new Card(s);
            v.set(mask);
            v.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { hidden = mask; hide(); } });
            WindowManager w = (WindowManager) s.getSystemService(Context.WINDOW_SERVICE);
            view = v;
            w.addView(v, params(s, v));
            wm = w;
            return true;
        } catch (Throwable e) { view = null; Guard.log("Vrata, prikaz: " + e); return false; }
    }

    private static WindowManager.LayoutParams params(Context c, Card v) {
        WindowManager.LayoutParams p = window(c, v.width(), v.height(), "StradaOS: vrata");
        p.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        p.y = Math.round(6 * v.u);
        return p;
    }

    /** Prozor preko svih aplikacija (i CarPlay-a) koji ne uzima fokus, a dodir pored njega propušta. */
    @SuppressLint("InlinedApi")
    static WindowManager.LayoutParams window(Context c, int width, int height, String title) {
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(width, height, c instanceof AccessibilityService
                ? WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY : WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT);
        p.setTitle(title);
        return p;
    }

    private static void hide() {
        View v = view;
        view = null;
        if (v != null) try { wm.removeView(v); } catch (Throwable ignored) { }
    }

    /** Šta je otvoreno, prevedeno: jedan ili dva naziva, a za više od toga zbirni (koja su, vidi se na slici). */
    static String[] names(int m) {
        if (Integer.bitCount(m) > 2) return new String[]{I18n.t("Varias puertas")};
        String[] out = new String[Integer.bitCount(m)];
        for (int i = 0, n = 0; i < TEXT.length; i++) if ((m & 1 << i) != 0) out[n++] = I18n.t(TEXT[i]);
        return out;
    }

    static String report(Context c) {
        return "malo obaveštenje o vratima: " + (on(c) ? "uključeno" : "isključeno") + (watch != null ? ", prati" : ", ne prati")
            + (NotifArt.service() != null ? " (pristupačnost)" : allowed(c) ? " (prikaz preko drugih aplikacija)" : " (nema dozvolu za prozor)") + " · otvoreno " + Integer.toBinaryString(seen)
            + " · fabričko zatvoreno " + closed + " puta" + (closedMs >= 0 ? ", poslednji put posle " + closedMs + " ms" : "");
    }

    /**
     * Auto odozgo, sa otvorenim i crvenim delovima, i nazivi onoga što je otvoreno. Mere su za ekran visine 480.
     *
     * Stanje se sastavlja od dve slike istog kadra (assets/doors): isečak otvorenog dela je iz `open`, ostalo iz `closed`.
     * Model: „Mercedes-Benz W204 2007-2014", autor Mercedesiarz_2025 (sketchfab.com/szymonpasterczyk), CC BY 4.0; slike
     * pravi .github/scripts/doors_render.py (Blender).
     */
    private static final class Card extends View {
        private static final int WARN = 0xFFFF5A4F;
        /** Isečci u pikselima slike, redom kao KEYS: levo, gore, desno, dole. */
        private static final int[][] CUT = {{0, 151, 147, 262}, {253, 151, 400, 262}, {0, 262, 147, 405}, {253, 262, 400, 405}, {0, 405, 400, 480}, {0, 0, 400, 151}};
        /** Visina samog auta u slici i na kartici. */
        private static final float CAR_PX = 457, CAR_H = 122;
        final float u;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF r = new RectF();
        private Shader back, glow;
        private Bitmap closed, open, car;
        private String[] t = {};
        private String state = "";

        Card(Context c) {
            super(c);
            android.util.DisplayMetrics d = c.getResources().getDisplayMetrics();
            u = Math.min(d.widthPixels, d.heightPixels) / 480f;
            closed = load(c, "closed");
            open = load(c, "open");
        }

        private static Bitmap load(Context c, String name) {
            InputStream in = null;
            try {
                in = c.getAssets().open("doors/" + name + ".webp");
                BitmapFactory.Options o = new BitmapFactory.Options();
                o.inScaled = false;
                return BitmapFactory.decodeStream(in, null, o);
            } catch (Throwable e) {
                Guard.log("Vrata, slika: " + e);
                return null;
            } finally {
                if (in != null) try { in.close(); } catch (Throwable ignored) { }
            }
        }

        void set(int mask) {
            t = names(mask);
            state = I18n.t("Abierto");
            StringBuilder b = new StringBuilder();
            for (String x : t) b.append(b.length() > 0 ? ", " : "").append(x);
            setContentDescription(b.append(": ").append(state));
            car = compose(mask);
            invalidate();
        }

        /** Slika stanja u veličini za karticu. Smanjuje se u koracima do pola, inače ivice na malom ekranu trepere. */
        private Bitmap compose(int mask) {
            if (closed == null || open == null) return null;
            try {
                Bitmap b = closed.copy(Bitmap.Config.ARGB_8888, true);
                Canvas c = new Canvas(b);
                Paint copy = new Paint();
                copy.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC));
                Rect q = new Rect();
                for (int i = 0; i < CUT.length; i++) if ((mask & 1 << i) != 0) {
                    q.set(CUT[i][0], CUT[i][1], CUT[i][2], CUT[i][3]);
                    c.drawBitmap(open, q, q, copy);
                }
                float k = CAR_H * u / CAR_PX;
                int w = Math.round(b.getWidth() * k), h = Math.round(b.getHeight() * k);
                while (b.getWidth() / 2 >= w) b = Bitmap.createScaledBitmap(b, b.getWidth() / 2, b.getHeight() / 2, true);
                return Bitmap.createScaledBitmap(b, w, h, true);
            } catch (Throwable e) { Guard.log("Vrata, slika: " + e); return null; }
        }

        private void font(boolean name) {
            p.setTypeface(Typeface.create(name ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
            p.setTextSize((name ? t.length > 1 ? 20 : 22 : 15) * u);
        }

        int width() {
            font(false);
            float w = p.measureText(state) + 16 * u;
            font(true);
            for (String x : t) w = Math.max(w, p.measureText(x));
            return Math.round(w + 170 * u);
        }

        int height() { return Math.round(138 * u); }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            back = new LinearGradient(0, 0, 0, h, 0xFA2A2F39, 0xFA171A20, Shader.TileMode.CLAMP);
            glow = new RadialGradient(74 * u, h / 2f, 69 * u, 0x40FF453A, 0x00FF453A, Shader.TileMode.CLAMP);
        }

        @Override protected void onDraw(Canvas c) {
            float h = getHeight(), ra = 26 * u;
            r.set(0, 0, getWidth(), h);
            p.setColor(0xFFFFFFFF);
            p.setStyle(Paint.Style.FILL);
            p.setShader(back);
            c.drawRoundRect(r, ra, ra, p);
            p.setShader(glow);
            c.drawCircle(74 * u, h / 2, 69 * u, p);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1, u));
            p.setColor(0x30FFFFFF);
            r.inset(p.getStrokeWidth() / 2, p.getStrokeWidth() / 2);
            c.drawRoundRect(r, ra, ra, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFFFFFFF);
            if (car != null) c.drawBitmap(car, Math.round(74 * u - car.getWidth() / 2f), Math.round((h - car.getHeight()) / 2), p);

            float x = 142 * u, y = h / 2 - (t.length > 1 ? 16 : 2) * u;
            font(true);
            p.setColor(0xFFF5F6F8);
            for (String s : t) { c.drawText(s, x, y, p); y += 26 * u; }
            y += (t.length > 1 ? -1 : 1) * u;
            font(false);
            p.setColor(WARN);
            c.drawCircle(x + 5 * u, y - 5 * u, 4.5f * u, p);
            c.drawText(state, x + 16 * u, y, p);
        }
    }
}
