package com.stradaos.launcher;

import android.content.Context;
import android.database.ContentObserver;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

/**
 * wwc2 jedinice: traka klime pri dnu ekrana umesto fabričke, u istom stilu kao obaveštenje o vratima ({@link Doors}).
 *
 * Fabričku traku crta servis {@code com.wwc2.canbusapk.AirconditionerService}. Pokrene se kad vozač nešto promeni na
 * klimi, stoji 5 s od poslednje promene i za to vreme hvata svaki dodir po celom ekranu. Dok je opcija uključena,
 * StradaOS prati iste podatke ({@code air_info}), pokazuje svoju traku i ne da fabričkoj da se otvori ({@link Takeover}).
 * Dodir pored trake ide aplikaciji ispod. Traka samo prikazuje: klimi i CAN kutiji se ništa ne šalje.
 *
 * Ako se fabrička ipak otvori i bude zaustavljena, fabrički sistem misli da je i dalje otvorena i ne pokreće je ponovo
 * do sledećeg rikverca ili paljenja. Tada se i posle isključivanja opcije vraća tek posle toga.
 *
 * Preko kamere za rikverc se ne crta ({@code camera_status}), kao ni fabrička traka.
 */
final class Climate {
    private Climate() { }

    static final String P_ON = "climate_bar";
    /** Upisano kad jačina ventilacije prvi put stigne. */
    private static final String P_FAN = "climate_fan";
    private static final Takeover factory = new Takeover(com.wwc2.canbusapk.AirconditionerService.class);
    private static final long SHOW_MS = 5000, GAP_MS = 80, SETTLE_MS = 2000;

    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static volatile ContentObserver watch;
    private static volatile int shown;

    // samo pozadinska nit
    private static boolean pending;
    private static long readAt;
    /** Poslednje pročitano stanje; null = još nije, pa se prvo samo zapamti. */
    private static State seen;
    /** Do kada se ističe samo temperatura: posle paljenja vrednosti mogu da stignu i jedna po jedna, a to nije okrenuo vozač. */
    private static long settle;

    // samo glavna nit
    private static View view;
    private static WindowManager wm;

    static boolean supported(Context c) { return Doors.supported(c); }

    /** Dok korisnik ne izabere drugačije, prati obaveštenje o vratima: ko je zamenio jedno, hoće i drugo. */
    static boolean on(Context c) { return c.getSharedPreferences("launcher", 0).getBoolean(P_ON, Doors.on(c)); }

    static synchronized void refresh(Context c) {
        final Context app = c.getApplicationContext();
        final Handler b = Wwc2.handler();
        boolean run = b != null && Doors.allowed(app) && on(app) && supported(app);
        if (run == (watch != null)) return;
        if (run) {
            watch = new ContentObserver(b) { @Override public void onChange(boolean self) { soon(app, b); } };
            try {
                app.getContentResolver().registerContentObserver(Uri.withAppendedPath(Wwc2.CAN, "air_info"), true, watch);
                app.getContentResolver().registerContentObserver(Wwc2.uri(Wwc2.CAMERA), true, watch);
            } catch (Throwable e) { Guard.log("Klima: " + e); }
            b.post(new Runnable() { public void run() {
                I18n.ensure(app, app.getSharedPreferences("launcher", 0));
                seen = state(app);   // zatečeno stanje; može da bude i prazno, jer kutija šalje klimu tek na prvu promenu
            }});
        } else {
            try { app.getContentResolver().unregisterContentObserver(watch); } catch (Throwable ignored) { }
            watch = null;
            ui.post(hide);
        }
        factory.enable(app, run);
    }

    /** Pozadinska nit: prva promena se čita odmah, a ostale iz istog okreta dugmeta jednim čitanjem posle. */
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

    private static State state(Context app) {
        try {
            Bundle x = app.getContentResolver().call(Wwc2.CAN, "air_info", null, null);
            if (x != null) return new State(x);
        } catch (Throwable ignored) { }
        return new State(new Bundle());
    }

    private static void read(final Context app, final Handler b, final long at) {
        final State now = state(app), old = seen != null ? seen : new State(new Bundle());
        if (!now.known() && old.known()) return;   // čitanje nije uspelo
        seen = now;
        if ("true".equals(Wwc2.read(app, Wwc2.CAMERA))) { ui.post(hide); return; }
        int k = now.changed(old);
        if (k == 0) return;
        // Prva poruka posle paljenja: traka izlazi kao i svaki put, ali bez isticanja, jer se ne zna šta je vozač okrenuo.
        if (!old.known()) { settle = at + SETTLE_MS; k = State.REST; }
        else if (at < settle && (k &= (old.left == old.left ? State.LEFT : 0) | (old.right == old.right ? State.RIGHT : 0)) == 0) k = State.REST;
        final int what = k;
        factory.sweep(app, b, at);
        final boolean fan = fan(app, now);
        ui.post(new Runnable() { public void run() { if (watch != null) factory.shown(app, show(app, now, old, what, fan)); } });
    }

    /** Da li ova kutija uopšte šalje jačinu ventilacije: dok ne stigne prvi put, traka je ne crta (inače bi stajala nula). */
    private static boolean fan(Context app, State s) {
        android.content.SharedPreferences p = app.getSharedPreferences("launcher", 0);
        if (p.contains(P_FAN)) return true;
        if (s.fan == 0) return false;
        p.edit().putBoolean(P_FAN, true).apply();
        return true;
    }

    /** Glavna nit; vraća true ako je traka na ekranu. */
    private static boolean show(Context app, State s, State old, int what, boolean fan) {
        Context c = Doors.host(app);
        if (c == null) return false;
        // pristupačnost je u međuvremenu upaljena ili ugašena, ili je prvi put stigla ventilacija pa je traka šira
        if (view != null && (view.getContext() != c || ((Bar) view).fan != fan)) hide.run();
        ui.removeCallbacks(hide);
        ui.postDelayed(hide, SHOW_MS);
        try {
            if (view != null) { ((Bar) view).set(s, old, what); return true; }
            I18n.ensure(c, c.getSharedPreferences("launcher", 0));
            Bar v = new Bar(c, fan);
            v.set(s, old, what);
            v.setOnClickListener(new View.OnClickListener() { public void onClick(View x) { hide.run(); } });
            WindowManager.LayoutParams p = Doors.window(c, v.width(), v.height(), "StradaOS: klima");
            p.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            p.y = Math.round(12 * v.u);
            p.windowAnimations = android.R.style.Animation_InputMethod;   // izađe odozdo i vrati se dole
            WindowManager w = (WindowManager) c.getSystemService(Context.WINDOW_SERVICE);
            view = v;
            w.addView(v, p);
            wm = w;
            shown++;
            return true;
        } catch (Throwable e) { view = null; Guard.log("Klima, prikaz: " + e); return false; }
    }

    private static final Runnable hide = new Runnable() { public void run() {
        ui.removeCallbacks(this);
        View v = view;
        view = null;
        if (v != null) try { wm.removeView(v); } catch (Throwable ignored) { }
    }};

    /** Posle isključivanja opcije fabrička traka se ne vraća odmah (vidi opis klase). */
    static boolean factoryLater() { return watch == null && factory.everClosed(); }

    static String report(Context c) {
        return "traka klime: " + (on(c) ? "uključena" : "isključena") + (watch != null ? ", prati" : ", ne prati") + " · prikazana " + shown
            + " puta · ventilacija " + (c.getSharedPreferences("launcher", 0).contains(P_FAN) ? "stiže" : "još nije stigla") + " · fabrička traka: " + factory.report();
    }

    /** Stanje klime. Kutija upisuje vrednost tek kad se promeni od početne nule, pa ključ koji nedostaje znači nulu. */
    static final class State {
        static final int LEFT = 1, RIGHT = 2, FAN = 4, AIR = 8, AC = 16, AUTO = 32, DEFROST = 64, POWER = 128;
        /** Promena koja se ne ističe: suvozačeva strana, koju traka ne crta, ili se ne zna šta je tačno okrenuto. */
        static final int REST = 256;
        /** Vazduh ka šoferšajbni; AIR su lice i noge. */
        static final int GLASS = 512;
        /** Temperature kako ih šalje kutija: 0 = LO, 128 ili 255 = HI; NaN = nema podatka. */
        final float left, right;
        /** Ventilacija 0–14, u pola stepena. */
        final int fan;
        /** Ventilacija i smer kod suvozača: na njihovu promenu se fabrička traka otvara, pa izlazi i naša. */
        private final int other;
        final boolean up, face, feet, ac, auto, defrost, power, fahrenheit;

        State(Bundle x) {
            left = temp(x, "LEFT_TEMPERATURE");
            right = temp(x, "RIGHT_TEMPERATURE");
            fan = Math.max(0, Math.min(14, x.getInt("LEFT_WIND_LEVEL", 0)));
            other = x.getInt("RIGHT_WIND_LEVEL", 0) << 8 | x.getInt("RIGHT_WIND_MODE", 0) & 0xFF;
            int m = x.getInt("LEFT_WIND_MODE", 0);
            up = (m & 0x80) != 0;
            face = (m & 0x40) != 0;
            feet = (m & 0x20) != 0;
            ac = x.getBoolean("AC_INDICATE", false);
            auto = x.getBoolean("MODE_AUTO", false);
            defrost = x.getBoolean("FRONT_WINDOW_HEAT", false);
            power = x.getBoolean("AIRCONDITION_SWITCH", true);
            fahrenheit = x.getInt("AIR_TEMPERATURE_UNIT", 0) == 1;
        }

        private static float temp(Bundle x, String key) { return x.containsKey(key) ? x.getFloat(key, Float.NaN) : Float.NaN; }

        boolean known() { return left == left || right == right; }

        /**
         * Šta je vozač promenio, da se to na traci istakne; 0 = ništa što traka pokazuje (npr. samo spoljna temperatura).
         * Jedan pritisak menja i ostalo (AUTO pokrene ventilator, ventilator ugasi AUTO), pa se ističe ono što ga je izazvalo.
         * Obe temperature se vraćaju zajedno kad se menjaju zajedno.
         */
        int changed(State o) {
            if (power != o.power) return POWER;
            int t = (Float.compare(left, o.left) != 0 ? LEFT : 0) | (Float.compare(right, o.right) != 0 ? RIGHT : 0);
            int air = (up != o.up ? GLASS : 0) | (face != o.face || feet != o.feet ? AIR : 0);
            // odmrzavanje samo preuzme smer, a kad se isključi vidi se i kuda vazduh sada ide
            return t != 0 ? t : defrost != o.defrost ? DEFROST | (defrost ? 0 : air) : auto && !o.auto ? AUTO : fan != o.fan ? FAN
                : air != 0 ? air : ac != o.ac ? AC : auto != o.auto ? AUTO : other != o.other ? REST : 0;
        }

        /** Da li je sa {@code a} na {@code b} toplije (1) ili hladnije (−1); 0 ako se ne zna. */
        static int trend(float a, float b) { return Float.compare(order(a), order(b)) * (a == a && b == b ? -1 : 0); }

        private static float order(float t) { return t == 0 ? -1 : t == 128 || t == 255 ? 999 : t; }

        /** Natpis bez znaka stepena, kao na klimi u kolima. */
        String text(float t) {
            if (t == 0) return "LO";
            if (t == 128 || t == 255) return "HI";
            if (!(t >= 10 && t <= 99)) return "–";
            return t == (int) t || fahrenheit ? String.valueOf((int) t) : String.format(I18n.num, "%.1f", t);
        }

        /** −1 najhladnije, 0 prijatno (22 °C), 1 najtoplije. */
        float warmth(float t) {
            if (t == 0) return -1;
            if (t == 128 || t == 255) return 1;
            if (!(t >= 10 && t <= 99)) return 0;
            float c = fahrenheit ? (t - 32) * 5 / 9 : t;
            return Math.max(-1, Math.min(1, (c - 22) / 5));
        }
    }

    /** Zaobljena traka: leva temperatura, ventilacija, šoferšajbna, putnik (lice i noge), A/C, AUTO, desna temperatura. Mere su za visinu 480. */
    static final class Bar extends View {
        private static final int BLUE = 0xFF4DA3FF, GREEN = 0xFF46C98B, AMBER = 0xFFFFB347, WHITE = 0xFFF5F6F8, SOFT = 0xFFA4ABB6, OFF = 0x2EFFFFFF, WARM = 0xFFFF7A4D, BODY = 0xFFC9CED6, DIM = 0x4CFFFFFF;
        final float u;
        /** Crta se i jačina ventilacije; bez nje je traka uža, a ostalo pomereno na sredinu. */
        final boolean fan;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final Path q = new Path(), clip = new Path();
        private final Typeface light = Typeface.create("sans-serif-light", Typeface.NORMAL), medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
        private Shader back;
        private State s;
        private int what, trendLeft, trendRight;

        Bar(Context c, boolean fan) {
            super(c);
            this.fan = fan;
            android.util.DisplayMetrics d = c.getResources().getDisplayMetrics();
            u = Math.min(d.widthPixels, d.heightPixels) / 480f;
        }

        void set(State now, State old, int changed) {
            s = now;
            what = changed;
            trendLeft = State.trend(old.left, now.left);
            trendRight = State.trend(old.right, now.right);
            StringBuilder b = new StringBuilder();
            if (!s.power) b.append(I18n.t("Climatización apagada"));
            else b.append(degrees(s.left)).append(" · ").append(degrees(s.right))
                .append(fan ? " · " + I18n.t("Ventilación") + ' ' + (s.fan % 2 == 0 ? String.valueOf(s.fan / 2) : String.format(I18n.num, "%.1f", s.fan / 2f)) : "").append(s.ac ? " · A/C" : "").append(s.auto ? " · AUTO" : "");
            setContentDescription(b);
            invalidate();
        }

        private String degrees(float t) {
            String v = s.text(t);
            return Character.isDigit(v.charAt(0)) ? v + "°" : v;
        }

        /** Na užem ekranu se skuplja da stane, sa razmakom od ivica. */
        int width() { return Math.min(Math.round((fan ? 860 : 700) * u), getResources().getDisplayMetrics().widthPixels - Math.round(24 * u)); }

        int height() { return Math.round(92 * u); }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            back = new LinearGradient(0, 0, 0, h, 0xFF2A2F39, 0xFF171A20, Shader.TileMode.CLAMP);
            r.set(0, 0, w, h);
            clip.reset();
            clip.addRoundRect(r, h / 2f, h / 2f, Path.Direction.CW);
        }

        @Override protected void onDraw(Canvas c) {
            if (s == null) return;
            float k = getHeight() / 92f, w = getWidth() / k, h = 92, m = w / 2, y = h / 2;
            fill(WHITE);
            p.setShader(back);
            r.set(0, 0, getWidth(), getHeight());
            c.drawRoundRect(r, getHeight() / 2f, getHeight() / 2f, p);
            p.setShader(null);
            c.save();
            c.clipPath(clip);
            c.scale(k, k);
            if (s.power) {
                glow(c, 66, y, s.warmth(s.left));
                glow(c, w - 66, y, s.warmth(s.right));
            }
            c.restore();
            c.save();
            c.scale(k, k);
            line(0x30FFFFFF, 1);
            r.set(.5f, .5f, w - .5f, h - .5f);
            c.drawRoundRect(r, h / 2, h / 2, p);
            if (!s.power) {
                fan(c, m - 118, y, 34, SOFT);
                p.setTypeface(medium);
                p.setTextSize(22);
                fill(WHITE);
                String t = I18n.t("Climatización apagada");
                c.drawText(t, m - 88, y + 8, p);
                c.restore();
                return;
            }
            int tl = trendLeft > 0 ? WARM : BLUE, tr = trendRight > 0 ? WARM : BLUE;
            if (is(State.LEFT)) { lit(c, 7, 177, tl); chevron(c, 156, y, trendLeft, tl); }
            if (is(State.RIGHT)) { lit(c, w - 177, w - 7, tr); chevron(c, w - 156, y, trendRight, tr); }
            temp(c, s.left, 34, y + 16, false, is(State.LEFT));
            temp(c, s.right, w - 34, y + 16, true, is(State.RIGHT));
            fill(0x1EFFFFFF);
            c.drawRect(184, 24, 185, h - 24, p);
            c.drawRect(w - 185, 24, w - 184, h - 24, p);
            if (fan) {
                if (is(State.FAN)) lit(c, m - 226, m - 48, BLUE);
                fan(c, m - 194, y, 34, is(State.FAN) ? WHITE : SOFT);
                bars(c, m - 163, y + 15);
            }
            float g = fan ? m - 17 : m - 112;   // šoferšajbna, pa udesno putnik, A/C i AUTO
            boolean glass = is(State.GLASS | State.DEFROST);
            if (glass || is(State.AIR)) lit(c, glass ? g - 35 : g + 39, is(State.AIR) ? g + 106 : g + 35, glass && s.defrost ? AMBER : BLUE);
            if (is(State.AC)) lit(c, g + 107, g + 177, BLUE);
            if (is(State.AUTO)) lit(c, g + 175, g + 257, GREEN);
            glass(c, g, y);
            seat(c, g + 75, y);
            chip(c, "A/C", g + 142, y, s.ac, BLUE);
            chip(c, "AUTO", g + 216, y, s.auto, GREEN);
            c.restore();
        }

        private boolean is(int part) { return (what & part) != 0; }

        /** Osvetljeno polje sa okvirom iza onoga što se upravo menja. */
        private void lit(Canvas c, float x0, float x1, int color) {
            r.set(x0, 7, x1, 85);
            fill(color & 0xFFFFFF | 0x30000000);
            c.drawRoundRect(r, 39, 39, p);
            line(color, 2.2f);
            c.drawRoundRect(r, 39, 39, p);
        }

        /** Strelica pored temperature: gore kad je toplije, dole kad je hladnije. */
        private void chevron(Canvas c, float x, float y, int trend, int color) {
            if (trend == 0) return;
            line(color, 3.6f);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            q.reset();
            q.moveTo(x - 7, y + 3.5f * trend);
            q.lineTo(x, y - 3.5f * trend);
            q.lineTo(x + 7, y + 3.5f * trend);
            c.drawPath(q, p);
            p.setStrokeCap(Paint.Cap.BUTT);
            p.setStrokeJoin(Paint.Join.MITER);
        }

        private void fill(int color) { p.setStyle(Paint.Style.FILL); p.setColor(color); }

        private void line(int color, float width) { p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(width); p.setColor(color); }

        /** Sjaj iza temperature: oko 22 °C ga nema, jači je što je hladnije ili toplije. */
        private void glow(Canvas c, float x, float y, float warmth) {
            int a = Math.round(0x40 * Math.abs(warmth)), rgb = warmth < 0 ? 0x2F8FFF : 0xFF5F33;
            if (a < 4) return;
            fill(WHITE);
            p.setShader(new RadialGradient(x, y, 130, a << 24 | rgb, rgb, Shader.TileMode.CLAMP));
            c.drawCircle(x, y, 130, p);
            p.setShader(null);
        }

        private void temp(Canvas c, float t, float x, float y, boolean right, boolean now) {
            String v = s.text(t);
            boolean number = Character.isDigit(v.charAt(0));
            p.setTypeface(now ? Typeface.DEFAULT : light);
            fill(now ? WHITE : SOFT);
            p.setTextSize(28);
            float d = number ? p.measureText("°") + 1 : 0;
            p.setTextSize(46);
            float w = p.measureText(v), x0 = right ? x - w - d : x;
            c.drawText(v, x0, y, p);
            if (!number) return;
            p.setTextSize(28);
            c.drawText("°", x0 + w + 1, y - 12, p);
        }

        /** Ventilator: tri lopatice oko glave. */
        private void fan(Canvas c, float x, float y, float size, int color) {
            c.save();
            c.translate(x, y);
            c.scale(size / 24, size / 24);
            fill(color);
            q.reset();
            q.moveTo(-.9f, -2.9f);
            q.cubicTo(-3.2f, -6.2f, -2.6f, -11.4f, 2.6f, -11.9f);
            q.cubicTo(7.6f, -12.2f, 9.4f, -7.4f, 6.2f, -5.4f);
            q.cubicTo(4.4f, -4.4f, 2.8f, -3.9f, 2, -2.2f);
            q.cubicTo(1.2f, -2.9f, .1f, -3.2f, -.9f, -2.9f);
            q.close();
            for (int i = 0; i < 3; i++) { c.drawPath(q, p); c.rotate(120); }
            c.drawCircle(0, 0, 1.9f, p);
            c.restore();
        }

        /** Sedam stubića; pola stepena puni pola stubića. */
        private void bars(Canvas c, float x, float bottom) {
            for (int i = 0; i < 7; i++, x += 14) {
                float top = bottom - 9 - 3.5f * i, full = Math.max(0, Math.min(1, s.fan / 2f - i));
                r.set(x, top, x + 8, bottom);
                fill(OFF);
                c.drawRoundRect(r, 4, 4, p);
                if (full <= 0) continue;
                c.save();
                c.clipRect(x, bottom - (bottom - top) * full, x + 8, bottom);
                p.setColor(BLUE);
                c.drawRoundRect(r, 4, 4, p);
                c.restore();
            }
        }

        /** Šoferšajbna i tri mlaza vazduha, kao na dugmetu u kolima: plavo kad vazduh ide na staklo, žuto za odmrzavanje. */
        private void glass(Canvas c, float x, float y) {
            boolean on = s.up || s.defrost;
            c.save();
            c.translate(x, y);
            c.scale(.95f, .95f);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            line(!on ? DIM : s.defrost ? AMBER : BODY, 2.8f);
            q.reset();
            q.moveTo(-18.2f, 8.4f);
            q.lineTo(-20, 9);
            q.lineTo(-27, -11);
            q.quadTo(0, -25, 27, -11);
            q.lineTo(20, 9);
            q.lineTo(18.2f, 8.4f);
            c.drawPath(q, p);
            line(air(on), 2.6f);
            q.reset();
            for (int i = -1; i <= 1; i++) {
                float a = i * 11.5f;
                q.moveTo(a, 21);
                q.cubicTo(a - 5.5f, 14.5f, a + 5.5f, 9, a, 2.5f);
                q.lineTo(a, -6.5f);
                tip(a, -7, -Math.PI / 2, 4.8f);
            }
            c.drawPath(q, p);
            c.restore();
            p.setStrokeCap(Paint.Cap.BUTT);
            p.setStrokeJoin(Paint.Join.MITER);
        }

        /** Putnik u sedištu i strelice vazduha u lice i u noge. */
        private void seat(Canvas c, float x, float y) {
            c.save();
            c.translate(x, y);
            c.scale(1.2f, 1.2f);
            fill(BODY);
            c.drawCircle(7, -13, 4.6f, p);
            line(BODY, 6.4f);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            q.reset();
            q.moveTo(8, -3.5f);
            q.lineTo(10, 8);
            q.lineTo(-2, 8.6f);
            q.lineTo(-6, 18);
            c.drawPath(q, p);
            arrow(c, s.face && !s.defrost, -21, -6, -5, -6);
            arrow(c, s.feet && !s.defrost, -20, 4, -12.5f, 14.5f);
            p.setStrokeCap(Paint.Cap.BUTT);
            p.setStrokeJoin(Paint.Join.MITER);
            c.restore();
        }

        private void arrow(Canvas c, boolean on, float x0, float y0, float x1, float y1) {
            line(air(on), 2.8f);
            q.reset();
            q.moveTo(x0, y0);
            q.lineTo(x1, y1);
            tip(x1, y1, Math.atan2(y1 - y0, x1 - x0), 5.6f);
            c.drawPath(q, p);
        }

        private int air(boolean on) { return !on ? DIM : s.defrost ? AMBER : BLUE; }

        /** Dodaje na putanju vrh strelice okrenut pod uglom {@code a}. */
        private void tip(float x, float y, double a, float size) {
            for (int i = -1; i <= 1; i += 2) {
                q.moveTo(x, y);
                q.lineTo(x - (float) (size * Math.cos(a + i * .72)), y - (float) (size * Math.sin(a + i * .72)));
            }
        }

        private void pill(Canvas c, float x, float y, float w, boolean on, int color) {
            r.set(x - w / 2, y - 13.5f, x + w / 2, y + 13.5f);
            if (on) { fill(color & 0xFFFFFF | 0x33000000); c.drawRoundRect(r, 13.5f, 13.5f, p); }
            line(on ? color : 0x34FFFFFF, 1.4f);
            c.drawRoundRect(r, 13.5f, 13.5f, p);
        }

        private void chip(Canvas c, String t, float x, float y, boolean on, int color) {
            p.setTypeface(medium);
            p.setTextSize(15);
            float w = p.measureText(t);
            pill(c, x, y, w + 22, on, color);
            fill(on ? WHITE : 0x70FFFFFF);
            c.drawText(t, x - w / 2, y + 5.4f, p);
        }
    }
}
