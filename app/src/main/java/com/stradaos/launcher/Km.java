package com.stradaos.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.View;

import java.util.Calendar;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * Pređeni kilometri po danima i od paljenja, iz ukupne kilometraže koju javlja CAN kutija ({@link Wwc2#odoDeci}).
 *
 * Pamti se poslednji viđen broj, a razlika do sledećeg se dodaje današnjem danu. Zato se računa i ono što je pređeno dok
 * je preko StradaOS-a bio otvoren CarPlay, ili dok StradaOS nije ni radio.
 *
 * Vreme vožnje se meri samo dok StradaOS prati kilometražu. Ako za deo puta nije pratio, vreme se ne prikazuje, da ne bi
 * pisao broj koji nije tačan.
 *
 * Sve je u 0,1 km. Zove se samo sa niti iz {@link Wwc2}; prikaz čita {@link #snap}.
 */
final class Km {
    private Km() { }

    static final String P_ON = "wwc2_km";
    private static final String FILE = "km";
    /** Veći skok od poslednjeg viđenog broja (2000 km) nije vožnja, nego druga kutija ili pogrešan broj. */
    private static final int MAX_JUMP = 20000;
    /** Dva čitanja razmaknuta više od ovoga nisu praćenje: Android je gasio StradaOS ili je jedinica spavala. */
    private static final long GAP_MS = 100000, SAVE_MS = 60000;
    private static final int KEEP_DAYS = 70;
    private static final int DECI = 0, SEC = 1, MEAS = 2, TRIPS = 3;

    private static SharedPreferences store;
    /** Dan (20261228) → pređeno, sekunde vožnje, koliko od pređenog je pokriveno vremenom, broj vožnji. */
    private static final TreeMap<Integer, int[]> days = new TreeMap<Integer, int[]>();
    private static int last = -1, since;
    /** Poslednji broj od kutije. Ispred je {@link #last} dok se ne zna kom danu razlika pripada. */
    private static int seen = -1;
    /** Kilometraža na početku vožnje; -1 dok posle paljenja ne stigne prvi broj. */
    private static int tripBase = -1, tripSec, tripMeas;
    private static boolean tripCounted;
    private static long movedAt, readAt, savedAt;
    private static boolean dirty;

    private static void open(Context c) {
        if (store != null) return;
        store = c.getSharedPreferences(FILE, 0);
        last = seen = store.getInt("last", -1);
        since = store.getInt("since", 0);
        days.clear();
        for (String x : store.getString("days", "").split(";")) {
            String[] p = x.split(":");
            if (p.length < 5) continue;
            try {
                int[] d = new int[4];
                for (int i = 0; i < 4; i++) d[i] = Integer.parseInt(p[i + 1]);
                days.put(Integer.parseInt(p[0]), d);
            } catch (NumberFormatException ignored) { }
        }
        // posle pravog restarta jedinice počinje nova vožnja; ako je Android ugasio samo StradaOS, nastavlja se ista
        if (store.getInt("trip_boot", -1) == Wwc2.bootCount(c)) {
            tripBase = store.getInt("trip", -1);
            tripSec = store.getInt("trip_sec", 0);
            tripMeas = store.getInt("trip_meas", 0);
            tripCounted = store.getBoolean("trip_counted", false);
        }
    }

    /** Paljenje posle stajanja: vožnja počinje od sledećeg broja koji kutija javi. */
    static synchronized void ignition(Context c) {
        open(c);
        tripBase = -1;
        tripSec = tripMeas = 0;
        tripCounted = false;
        movedAt = 0;
        dirty = true;
    }

    /** Potvrđena ukupna kilometraža; zove se posle svakog čitanja, i kad se broj nije promenio. */
    static void odo(Context c, int v) { odo(c, v, Calendar.getInstance()); }

    static synchronized void odo(Context c, int v, Calendar cal) {
        open(c);
        long now = SystemClock.elapsedRealtime();
        boolean fresh = tripBase < 0;
        if (fresh) { tripBase = v; dirty = true; }
        seen = v;
        cal = Clock.fix(c, cal);
        if (cal == null) {   // razlika se već vidi, a danu se upiše kad datum bude tačan
            if (now - savedAt >= SAVE_MS) save(c);
            return;
        }
        int d = v - last;
        if (last < 0 || d < 0 || d > MAX_JUMP) {
            if (last < 0 || since == 0) since = key(cal);
            else if (!fresh) tripBase = v - Math.max(0, last - tripBase);   // vožnja u toku zadržava ono što je do sada prešla
            last = v;
            dirty = true;
        } else if (d > 0) {
            int[] t = days.get(key(cal));
            if (t == null) days.put(key(cal), t = new int[4]);
            long gap = now - movedAt, step = now - readAt, ms = -1;
            if (movedAt > 0 && gap <= GAP_MS) ms = gap;
            else if (readAt > 0 && step <= GAP_MS) ms = step;   // krenuo posle stajanja
            t[DECI] += d;
            if (ms >= 0) {
                int sec = Math.round(ms / 1000f);
                t[SEC] += sec; t[MEAS] += d;
                tripSec += sec; tripMeas += d;
            }
            if (!tripCounted && v > tripBase) { tripCounted = true; t[TRIPS]++; }
            movedAt = now;
            last = v;
            dirty = true;
            while (days.size() > KEEP_DAYS) days.remove(days.firstKey());
        }
        readAt = now;
        if (now - savedAt >= SAVE_MS) save(c);
    }

    static synchronized void save(Context c) {
        if (!dirty || store == null) return;
        StringBuilder b = new StringBuilder();
        for (Map.Entry<Integer, int[]> e : days.entrySet()) {
            b.append(b.length() > 0 ? ";" : "").append(e.getKey());
            for (int x : e.getValue()) b.append(':').append(x);
        }
        // sve odjednom: ako nestane struje pre upisa, razlika se računa od starog broja i ništa se ne gubi
        store.edit().putInt("last", last).putInt("since", since).putString("days", b.toString())
            .putInt("trip", tripBase).putInt("trip_sec", tripSec).putInt("trip_meas", tripMeas).putBoolean("trip_counted", tripCounted)
            .putInt("trip_boot", Wwc2.bootCount(c)).apply();
        savedAt = SystemClock.elapsedRealtime();
        dirty = false;
    }

    private static int key(Calendar c) { return c.get(Calendar.YEAR) * 10000 + (c.get(Calendar.MONTH) + 1) * 100 + c.get(Calendar.DAY_OF_MONTH); }

    /** Vreme važi samo ako pokriva bar 90 % puta; inače -1. */
    private static int time(int deci, int sec, int meas) { return sec > 0 && meas * 10L >= deci * 9L ? sec : -1; }

    /** Stanje za prikaz. */
    static final class Snap {
        /** Ukupna kilometraža, danas i od paljenja, u 0,1 km. */
        int total, today, trip;
        /** Sekunde vožnje; -1 = ne zna se. */
        int todaySec, tripSec;
        int trips;
        /** Poslednjih 7 dana, danas poslednji; -1 za dane pre nego što je brojanje počelo. */
        final int[] week = new int[7];
        /** Dan u nedelji za svaki od njih, kao Calendar.DAY_OF_WEEK. */
        final int[] weekday = new int[7];
        int weekSum, weekDays;
        int month;
        /** Prošli mesec; -1 ako nije ceo izbrojan. */
        int prevMonth;
        /** Od kog dana se broji (20261228), ako je to u ovom mesecu; 0 = ceo mesec je tu. */
        int since;
        /** Dan za koji sve ovo važi, sa ispravljenim datumom ({@link Clock}). */
        Calendar day;
    }

    /** null dok kutija bar jednom ne javi kilometražu. */
    static Snap snap(Context c) { return snap(c, Calendar.getInstance()); }

    static synchronized Snap snap(Context c, Calendar cal) {
        open(c);
        if (last < 0) return null;
        Calendar ok = Clock.fix(c, cal);
        if (ok != null) cal = ok;
        Snap s = new Snap();
        int day = key(cal), m = day / 100;
        int wait = seen - last;   // pređeno, a još nije upisano nijednom danu jer je datum pogrešan
        if (wait < 0 || wait > MAX_JUMP) wait = 0;
        s.day = cal;
        s.total = last + wait;
        int[] t = days.get(day);
        s.today = (t == null ? 0 : t[DECI]) + wait;
        s.todaySec = t == null ? -1 : time(s.today, t[SEC], t[MEAS]);
        s.trips = t == null ? 0 : t[TRIPS];
        s.trip = tripBase < 0 ? 0 : Math.max(0, last + wait - tripBase);
        s.tripSec = time(s.trip, tripSec, tripMeas);
        Calendar d = (Calendar) cal.clone();
        d.add(Calendar.DAY_OF_MONTH, -6);
        for (int i = 0; i < 7; i++) {
            int k = key(d);
            int[] x = days.get(k);
            s.week[i] = k < since ? -1 : x == null ? 0 : x[DECI];
            if (i == 6 && wait > 0) s.week[i] = Math.max(0, s.week[i]) + wait;
            s.weekday[i] = d.get(Calendar.DAY_OF_WEEK);
            if (s.week[i] >= 0) { s.weekSum += s.week[i]; s.weekDays++; }
            d.add(Calendar.DAY_OF_MONTH, 1);
        }
        int pm = m % 100 == 1 ? m - 89 : m - 1;
        for (Map.Entry<Integer, int[]> e : days.entrySet()) {
            int em = e.getKey() / 100;
            if (em == m) s.month += e.getValue()[DECI];
            else if (em == pm) s.prevMonth += e.getValue()[DECI];
        }
        s.month += wait;
        if (since > pm * 100 + 1) s.prevMonth = -1;
        if (since > m * 100 + 1) s.since = since;
        return s;
    }

    static synchronized String report(Context c) {
        Snap s = snap(c);
        return s == null ? "nema" : "danas " + s.today + ", od paljenja " + s.trip + ", 7 dana " + s.weekSum + ", mesec " + s.month + " (u 0,1 km, od " + since + (seen > last ? ", čeka datum " + (seen - last) : "") + "), sat: " + Clock.report(c);
    }

    /** „0:52 h" ili "" ako se vreme ne zna. */
    static String time(int sec) { return sec < 60 ? "" : String.format(Locale.US, "%d:%02d h", sec / 3600, sec / 60 % 60); }

    /** Broj sa jednom decimalom, zarezom ili tačkom kako se piše na jeziku prikaza; od 1000 bez decimale. */
    static String num(float v) { return String.format(I18n.num, v < 999.95f ? "%.1f" : "%.0f", v); }

    /** Brojčanik kao na instrument tabli: pločica za svaku cifru, plava za desetinku, i zarez između njih. */
    static final class Tiles extends View {
        /** Visina pločice, i cele slike: rep zareza ide malo ispod pločica. */
        static final float H = 34, FULL = 41;
        private static final float W = 22.5f, GAP = 2.5f, DOT = 11.5f, UNIT_GAP = 7;
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), digit = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final float s;
        private final Shader dark, accent;
        private final int text, line;
        private String num = "", unit = "km";

        Tiles(Context c, float s, boolean light, int text, int muted, int color) {
            super(c);
            this.s = s;
            this.text = text;
            float h = H * s;
            float[] at = {0, 0.5f, 1};
            dark = new LinearGradient(0, 0, 0, h, light ? new int[]{0xFFD3D9E3, 0xFFF4F6FA, 0xFFD3D9E3} : new int[]{0xFF23272F, 0xFF3D434F, 0xFF23272F}, at, Shader.TileMode.CLAMP);
            accent = new LinearGradient(0, 0, 0, h, new int[]{shade(color, 0.68f), shade(color, 1.08f), shade(color, 0.68f)}, at, Shader.TileMode.CLAMP);
            line = light ? 0x24000000 : 0x73000000;
            digit.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            digit.setTextAlign(Paint.Align.CENTER);
            digit.setTextSize(21.5f * s);
            small.setTypeface(Typeface.create("sans-serif", Typeface.NORMAL));
            small.setTextAlign(Paint.Align.RIGHT);
            small.setTextSize(14 * s);
            small.setColor(muted);
        }

        private static int shade(int c, float k) {
            int r = Math.min(255, Math.round((c >> 16 & 0xFF) * k)), g = Math.min(255, Math.round((c >> 8 & 0xFF) * k)), b = Math.min(255, Math.round((c & 0xFF) * k));
            return 0xFF000000 | r << 16 | g << 8 | b;
        }

        /** true ako se promenila širina. */
        boolean set(String n, String u) {
            if (n.equals(num) && u.equals(unit)) return false;
            float was = width();
            num = n;
            unit = u;
            invalidate();
            return Math.abs(width() - was) > 0.5f;
        }

        String shown() { return num + " " + unit; }

        /** Širina u pikselima. */
        float width() {
            float w = 0;
            for (int i = 0; i < num.length(); i++) w += !Character.isDigit(num.charAt(i)) ? DOT - GAP : W + (i + 1 < num.length() ? GAP : 0);
            return (w + UNIT_GAP) * s + small.measureText(unit);
        }

        @Override protected void onDraw(Canvas c) {
            float right = getWidth(), h = H * s, x = right - width();
            Paint.FontMetrics fm = digit.getFontMetrics();
            float base = h / 2 - (fm.ascent + fm.descent) / 2;
            boolean frac = false;
            for (int i = 0; i < num.length(); i++) {
                char ch = num.charAt(i);
                if (!Character.isDigit(ch)) {
                    digit.setColor(text);
                    digit.setTextSize(26 * s);
                    c.drawText(num, i, i + 1, x + (DOT - GAP - GAP) / 2 * s, h, digit);
                    digit.setTextSize(21.5f * s);
                    x += (DOT - GAP) * s;
                    frac = true;
                    continue;
                }
                r.set(x, 0, x + W * s, h);
                fill.setColor(0xFFFFFFFF);
                fill.setShader(frac ? accent : dark);
                c.drawRoundRect(r, 5 * s, 5 * s, fill);
                digit.setColor(frac ? 0xFFFFFFFF : text);
                c.drawText(num, i, i + 1, r.centerX(), base, digit);
                fill.setShader(null);
                fill.setColor(line);
                c.drawRect(x, h / 2 - 0.6f * s, x + W * s, h / 2 + 0.6f * s, fill);
                x += (W + GAP) * s;
            }
            c.drawText(unit, right, h - 5.5f * s, small);
        }
    }

    /** Stubići za poslednjih sedam dana; današnji je u boji. */
    static final class Bars extends View {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), num = new Paint(Paint.ANTI_ALIAS_FLAG), day = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final float s;
        private final float[] val;
        private final String[] name;
        private final int text, soft, muted, bar, accent;

        /** val: -1 = tog dana se još nije brojalo. */
        Bars(Context c, float s, float[] val, String[] name, int text, int soft, int muted, int bar, int accent) {
            super(c);
            this.s = s; this.val = val; this.name = name; this.text = text; this.soft = soft; this.muted = muted; this.bar = bar; this.accent = accent;
            for (Paint p : new Paint[]{num, day}) { p.setTextAlign(Paint.Align.CENTER); p.setTextSize(14 * s); }
        }

        /** Deblji stubići, za pregled na mapi preko celog ekrana. */
        Bars wide() { wide = true; for (Paint p : new Paint[]{num, day}) p.setTextSize(16 * s); return this; }
        private boolean wide;

        @Override protected void onDraw(Canvas c) {
            float max = 1;
            for (float v : val) max = Math.max(max, v);
            float step = getWidth() / 7f, bw = Math.min((wide ? 45 : 34) * s, step * (wide ? 0.77f : 0.52f)), bottom = getHeight() - 26 * s, room = bottom - 24 * s;
            for (int i = 0; i < 7; i++) {
                boolean today = i == 6;
                Typeface t = Typeface.create(today ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL);
                num.setTypeface(t);
                day.setTypeface(t);
                num.setColor(today ? text : val[i] < 0 ? muted : soft);
                day.setColor(today ? text : muted);
                float x = step * (i + 0.5f), h = val[i] <= 0 ? 3 * s : Math.max(6 * s, room * val[i] / max);
                c.drawText(name[i], x, getHeight() - 5 * s, day);
                if (val[i] >= 0) {
                    r.set(x - bw / 2, bottom - h, x + bw / 2, bottom);
                    fill.setColor(today ? accent : bar);
                    float rad = Math.min(7 * s, h / 2);
                    c.drawRoundRect(r, rad, rad, fill);
                }
                c.drawText(val[i] < 0 ? "–" : val[i] > 0 && val[i] < 0.95f ? String.format(I18n.num, "%.1f", val[i]) : String.valueOf(Math.round(val[i])), x, (val[i] < 0 ? bottom : bottom - h) - 8 * s, num);
            }
        }
    }
}
