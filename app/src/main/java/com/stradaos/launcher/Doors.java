package com.stradaos.launcher;

import android.accessibilityservice.AccessibilityService;
import android.annotation.SuppressLint;
import android.content.Context;
import android.database.ContentObserver;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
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
 * otvore i nema svoj prekidač. Dok je opcija uključena, StradaOS prati iste podatke (vrata u {@code car_info}), pokazuje
 * svoje obaveštenje i ne da fabričkom da se otvori ({@link Takeover}). Podešavanja i CAN kutija se ne diraju, pa je bez
 * opcije sve kao pre. Bez dozvole za prozor nema gde da se crta: tada ostaje fabrički prikaz.
 *
 * Preko kamere za rikverc se ne crta ({@code camera_status}), kao ni fabrički prikaz.
 */
final class Doors {
    private Doors() { }

    static final String P_ON = "doors_mini";
    private static final String[] KEYS = {"LEFT_FRONT_DOOR", "RIGHT_FRONT_DOOR", "LEFT_BACK_DOOR", "RIGHT_BACK_DOOR", "TRUNK_DOOR", "CAR_HOOD"};
    private static final String[] TEXT = {"Puerta delantera izquierda", "Puerta delantera derecha",
        "Puerta trasera izquierda", "Puerta trasera derecha", "Maletero", "Capó"};
    private static final Takeover factory = new Takeover(com.wwc2.canbusapk.CarDoorService.class);
    /** Dok motor radi, podaci se menjaju više puta u sekundi (obrtaji): ne čita se češće od ovoga. */
    private static final long GAP_MS = 150;

    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static volatile ContentObserver watch;
    private static volatile int seen;

    // samo pozadinska nit
    private static boolean pending, seenCamera;
    private static long readAt;
    /** Čitanje na svaku sekundu dok je nešto otvoreno. */
    private static Runnable poll;
    /** Slike auta (v. {@link #picture}); narandžaste su učitane unapred, da obaveštenje ne čeka na njih. */
    private static Bitmap[] cars;
    private static boolean seenMoving;
    /** Kilometraža kad se nešto otvorilo i kad je poslednji put porasla. */
    private static int odo = -1;
    private static long odoAt;

    // samo glavna nit
    private static View view;
    private static WindowManager wm;
    private static int mask, hidden;
    private static boolean moving;
    private static Bitmap car;

    /** Poslednja brzina sa GPS-a; javlja je početni ekran dok se vidi. */
    private static volatile float gps;
    private static volatile long gpsAt;

    static void speed(float kmh) { gps = kmh; gpsAt = SystemClock.elapsedRealtime(); }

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
            b.post(new Runnable() { public void run() {
                seen = 0;
                poll = new Runnable() { public void run() { if (poll == this) soon(app, b); } };
                soon(app, b);
                I18n.ensure(app, app.getSharedPreferences("launcher", 0));
                for (int i = 0; i < 4; i++) car(app, i);
            }});
        } else {
            try { app.getContentResolver().unregisterContentObserver(watch); } catch (Throwable ignored) { }
            watch = null;
            ui.post(new Runnable() { public void run() { mask = hidden = 0; car = null; hide(); } });
            if (b != null) b.post(new Runnable() { public void run() { if (watch == null) { poll = null; cars = null; } } });
        }
        factory.enable(app, run);
    }

    /** Pozadinska nit: prva promena se čita odmah, a sve što stigne u narednih {@link #GAP_MS} jednim čitanjem posle. */
    private static void soon(final Context app, final Handler b) {
        if (pending) return;
        final long at = SystemClock.elapsedRealtime(), wait = readAt == 0 ? 0 : GAP_MS - (at - readAt);
        if (wait <= 0) { readAt = at; if (watch != null) read(app, b, at); return; }
        pending = true;
        b.postDelayed(new Runnable() { public void run() {
            pending = false;
            readAt = SystemClock.elapsedRealtime();
            if (watch != null) read(app, b, at);
        }}, wait);
    }

    private static void read(final Context app, final Handler b, final long at) {
        int m = 0, km = -1;
        try {
            Bundle x = app.getContentResolver().call(Wwc2.CAN, "car_info", null, null);
            if (x != null) for (int i = 0; i < KEYS.length; i++) if (x.getBoolean(KEYS[i], false)) m |= 1 << i;
            if (x != null) km = x.getInt("TRAVLLE_DISTANCE", -1);
        } catch (Throwable ignored) { }
        final boolean drives = m != 0 && drives(km), started = drives && !seenMoving;
        if (m == 0) { odo = -1; odoAt = 0; }
        final boolean cam = m != 0 && "true".equals(Wwc2.read(app, Wwc2.CAMERA)), opened = (m & ~seen) != 0;
        // I kad su vrata ista kao pre: zatvorena pa brzo otvorena, fabrički prikaz se otvori opet, a ovde se razlika ne vidi.
        if (m != 0 && !cam) { if (opened) factory.sweep(app, b, at); else factory.close(app, at); }
        if (m != seen || cam != seenCamera || drives != seenMoving) {
            final int now = m;
            final Bitmap pic = m != 0 && !cam ? picture(app, m, drives) : null;
            seen = m;
            seenCamera = cam;
            seenMoving = drives;
            ui.post(new Runnable() { public void run() { moving = drives; update(app, now, cam, opened || started, pic); } });
        }
        // dok je nešto otvoreno, proverava se i bez javljanja: obaveštenje ne sme da ostane posle zatvaranja ni preko kamere
        b.removeCallbacks(poll);
        if (m != 0) b.postDelayed(poll, 1000);
    }

    /**
     * Vozi li se dok je nešto otvoreno. Dok se vidi početni ekran zna se brzina sa GPS-a, a preko druge aplikacije (CarPlay)
     * samo kilometraža iz kola: menja se na 100 m, pa se crveno tu pojavi tek posle prvih sto metara.
     */
    private static boolean drives(int km) {
        long now = SystemClock.elapsedRealtime();
        if (km > 0 && km != odo) { if (odo > 0 && km > odo) odoAt = now; odo = km; }
        if (gpsAt > 0 && now - gpsAt < 5000) return gps > (seenMoving ? 3 : 5);
        return odoAt > 0 && now - odoAt < 45000;
    }

    /** Glavna nit. */
    private static void update(Context app, int now, boolean cam, boolean opened, Bitmap pic) {
        mask = now;
        car = pic;
        if (opened || now == 0) hidden = 0;
        if (now == 0 || cam || hidden != 0) hide(); else if (watch != null) factory.shown(app, show(app));
    }

    private static boolean show(Context app) {
        Context s = host(app);
        if (s == null) return false;
        try {
            if (view != null && view.getContext() != s) hide();   // pristupačnost je u međuvremenu upaljena ili ugašena
            if (view != null) { ((Card) view).set(mask, moving, car); wm.updateViewLayout(view, params(s, (Card) view)); return true; }
            I18n.ensure(s, s.getSharedPreferences("launcher", 0));
            Card v = new Card(s);
            v.set(mask, moving, car);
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
        p.y = Math.round((62 - Card.UP) * v.u);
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

    /** Šta je otvoreno, prevedeno: jedna vrata imenom, više njih brojem, pa hauba i gepek. */
    static String names(int m) {
        StringBuilder b = new StringBuilder();
        int doors = Integer.bitCount(m & 15);
        if (doors > 1) b.append(I18n.f("%s puertas", doors));
        for (int i : new int[]{0, 1, 2, 3, 5, 4}) {
            if ((m & 1 << i) == 0 || i < 4 && doors > 1) continue;
            String t = I18n.t(TEXT[i]);
            // nemački imenice piše velikim slovom i usred rečenice
            if (b.length() > 0) b.append(", ").append("de".equals(I18n.loc.getLanguage()) ? t : t.toLowerCase(I18n.loc)); else b.append(t);
        }
        return b.toString();
    }

    static String report(Context c) {
        return "malo obaveštenje o vratima: " + (on(c) ? "uključeno" : "isključeno") + (watch != null ? ", prati" : ", ne prati")
            + (NotifArt.service() != null ? " (pristupačnost)" : allowed(c) ? " (prikaz preko drugih aplikacija)" : " (nema dozvolu za prozor)") + " · otvoreno " + Integer.toBinaryString(seen) + (seenMoving ? " u vožnji" : "")
            + " · fabrički prozor: " + factory.report();
    }

    private static float unit(Context c) {
        android.util.DisplayMetrics d = c.getResources().getDisplayMetrics();
        return Math.min(d.widthPixels, d.heightPixels) / 480f;
    }

    /** 0 zatvoreno, pa po tri slike sa otvorenim delovima: 1–3 narandžaste, 4–6 crvene. */
    private static final String[] PIC = {"closed", "a1", "a2", "a3", "r1", "r2", "r3"};

    private static Bitmap car(Context c, int i) {
        if (cars == null) cars = new Bitmap[PIC.length];
        if (cars[i] == null) cars[i] = load(c, PIC[i]);
        return cars[i];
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

    /**
     * Auto sa otvorenim delovima, u veličini za kapsulu. Slike 1–3 imaju otvorena prednja vrata, haubu i gepek; zadnja vrata;
     * sva četvora. Ništa otvoreno ne prelazi iz jednog polja (CUT) u drugo, pa se svako uzme sa slike koja mu odgovara.
     */
    static Bitmap picture(Context app, int mask, boolean red) {
        Bitmap base = car(app, 0);
        if (base == null) return null;
        try {
            Bitmap b = base.copy(Bitmap.Config.ARGB_8888, true);
            Canvas c = new Canvas(b);
            Paint copy = new Paint();
            copy.setXfermode(new PorterDuffXfermode(PorterDuff.Mode.SRC));
            Rect q = new Rect();
            int[] from = {mask & 1 | mask >> 1 & 2, mask >> 1 & 1 | mask >> 2 & 2, mask >> 5 & 1, mask >> 4 & 1};   // levo, desno, hauba, gepek
            for (int i = 0; i < from.length; i++) {
                Bitmap s = from[i] == 0 ? null : car(app, from[i] + (red ? 3 : 0));
                if (s == null) continue;
                for (int[] z : Card.CUT[i]) { q.set(z[0], z[1], z[2], z[3]); c.drawBitmap(s, q, q, copy); }
            }
            int w = Math.round(Card.CAR_W * unit(app)), h = Math.round((float) b.getHeight() * w / b.getWidth());
            while (b.getWidth() / 2 >= w) b = Bitmap.createScaledBitmap(b, b.getWidth() / 2, b.getHeight() / 2, true);
            return b.getWidth() == w ? b : Bitmap.createScaledBitmap(b, w, h, true);
        } catch (Throwable e) { Guard.log("Vrata, slika: " + e); return null; }
    }

    /**
     * Kapsula sa autom otpozadi i nazivima onoga što je otvoreno: narandžasta dok kola stoje, crvena u vožnji. Boje prate
     * temu, mere su za ekran visine 480. Auto viri iznad i ispod nje, pa je prozor veći od same kapsule.
     *
     * Model: „Mercedes-Benz W204 2007-2014", autor Mercedesiarz_2025 (sketchfab.com/szymonpasterczyk), CC BY 4.0; slike
     * pravi .github/scripts/car3d/vrata.sh (Blender).
     */
    private static final class Card extends View {
        /** Polja slike za levu i desnu stranu, haubu i gepek: levo, gore, desno, dole. */
        private static final int[][][] CUT = {{{0, 0, 64, 266}, {64, 83, 80, 190}, {64, 190, 70, 266}}, {{172, 0, 236, 266}, {156, 83, 172, 190}, {166, 190, 172, 266}}, {{64, 0, 172, 83}, {80, 83, 156, 105}}, {{70, 190, 166, 266}}};
        /** Širina auta u kapsuli, koliko viri iznad nje, i mesto za senku oko nje. */
        private static final float CAR_W = 118, UP = 18, SIDE = 14, H = 100;
        final float u;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF r = new RectF();
        private Bitmap car;
        private String t = "", state = "";
        private int color;

        Card(Context c) {
            super(c);
            u = unit(c);
            setLayerType(LAYER_TYPE_SOFTWARE, null);   // senka; crta se jednom, kad se nešto promeni
        }

        void set(int mask, boolean moving, Bitmap picture) {
            t = names(mask);
            state = I18n.t(moving ? "Abierto en marcha" : "Abierto");
            color = Main.LIGHT ? moving ? 0xFFD92D34 : 0xFFC97A00 : moving ? 0xFFFF5A5F : 0xFFFFB020;
            setContentDescription(t + ": " + state);
            car = picture;
            invalidate();
        }

        private void font(float size) {
            p.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
            p.setTextSize(size * u);
        }

        int width() {
            font(15);
            float w = p.measureText(state) + 16 * u;
            font(21);
            return Math.round(Math.max(404 * u, Math.max(w, p.measureText(t)) + 200 * u) + 2 * SIDE * u);
        }

        int height() { return Math.round((UP + H + 24) * u); }

        @Override protected void onDraw(Canvas c) {
            float x = SIDE * u, y = UP * u, w = getWidth() - 2 * x, h = H * u, ra = h / 2;
            r.set(x, y, x + w, y + h);
            p.setStyle(Paint.Style.FILL);
            p.setColor(Main.LIGHT ? 0xFFFFFFFF : 0xFF1C1F26);
            p.setShadowLayer(11 * u, 0, 4 * u, Main.LIGHT ? 0x40000000 : 0x8C000000);
            c.drawRoundRect(r, ra, ra, p);
            p.clearShadowLayer();
            int rgb = color & 0xFFFFFF;
            p.setColor(0xFFFFFFFF);
            p.setShader(new LinearGradient(x, 0, x + 404 * .62f * u, 0, 0x3D000000 | rgb, rgb, Shader.TileMode.CLAMP));
            c.drawRoundRect(r, ra, ra, p);
            p.setShader(null);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(Math.max(1, 1.5f * u));
            p.setColor(0x99000000 | rgb);
            r.inset(p.getStrokeWidth() / 2, p.getStrokeWidth() / 2);
            c.drawRoundRect(r, ra, ra, p);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFFFFFFF);
            if (car != null) c.drawBitmap(car, Math.round(x + 18 * u), Math.round(y + h / 2 - car.getHeight() / 2f - u), p);
            x += 156 * u;
            font(21);
            p.setColor(Main.LIGHT ? 0xFF14161B : 0xFFF4F5F8);
            c.drawText(t, x, y + 44.5f * u, p);
            font(15);
            p.setColor(color);
            c.drawCircle(x + 4.5f * u, y + 63 * u, 4.5f * u, p);
            c.drawText(state, x + 16 * u, y + 68.5f * u, p);
        }
    }
}
