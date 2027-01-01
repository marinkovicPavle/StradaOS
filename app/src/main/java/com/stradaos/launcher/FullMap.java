package com.stradaos.launcher;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * Raspored „mapa preko celog ekrana": delovi koji ne zavise od početnog ekrana. Gornja traka je zamagljena mapa koja se dole
 * gubi, ulje je prsten, a kartica auta se sama skloni u vožnji. Sve ih slaže {@code Main.buildFull}.
 */
final class FullMap {
    private FullMap() { }

    static final int GREEN = 0xFF2DBE6C;

    // ── kartica auta: kad se sama skloni, a kad vrati ──

    /**
     * Skloni se posle {@link #GO_MS} iznad {@link #GO} km/h, vrati posle {@link #BACK_MS} stajanja. Kad je neko pomeri rukom,
     * tako ostaje do sledećeg kretanja posle stajanja. Dok se brzina ne zna, ništa se ne menja.
     */
    static final class Auto {
        static final float GO = 10, STOP = 3;
        static final long GO_MS = 2000, STOP_MS = 3000, BACK_MS = 30000;
        boolean shown = true;
        private boolean hand, stood = true;
        private long fastAt = -1, slowAt = -1;
        private float last = Float.NaN;

        /** true ako kartica treba da promeni mesto. */
        boolean step(float kmh, long now) {
            last = kmh;
            if (Float.isNaN(kmh)) { fastAt = -1; return false; }
            boolean want = shown;
            if (kmh > GO) {
                slowAt = -1;
                if (fastAt < 0) fastAt = now;
                if (now - fastAt >= GO_MS) {
                    if (stood) { stood = false; hand = false; }
                    if (!hand) want = false;
                }
            } else {
                fastAt = -1;
                if (kmh >= STOP) slowAt = -1;
                else {
                    if (slowAt < 0) slowAt = now;
                    if (now - slowAt >= STOP_MS) stood = true;
                    if (now - slowAt >= BACK_MS && !hand) want = true;
                }
            }
            if (want == shown) return false;
            shown = want;
            return true;
        }

        /** Ručica: važi do sledeće vožnje. */
        void hand(boolean show) {
            shown = show;
            hand = true;
            if (!(last > GO)) stood = true;
        }
    }

    // ── gornja traka ──

    /**
     * Zamagljena mapa ispod gornje trake: puna do {@code solid}, pa se meko gubi do dna. Mapa se crta u slici osam puta manjoj,
     * kao staklo teme Cristal, i samo kad se zaista promenila: na skromnoj jedinici se slika obnavlja ređe što duže traje.
     */
    static final class TopBlur extends View {
        private static final int Q = 8, FINE = 4;
        private final List<View> src = new ArrayList<View>();
        private final Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG);
        private final RectF at = new RectF();
        private final float s, solid;
        private final int veil, base;
        private Bitmap small, shown;
        private int[] px, out;
        private int seq = -1;
        private long cost = 8;

        /** solid: dokle je traka puna (px); veil: boja preko mape; base: boja dok mape nema. */
        TopBlur(Context c, float s, float solid, int veil, int base) {
            super(c);
            this.s = s;
            this.solid = solid;
            this.veil = veil;
            this.base = base;
        }

        void from(View v) { if (v != null) src.add(v); }

        private long every() { return Math.max(350, Math.min(3000, cost * 30)); }

        private final Runnable shoot = new Runnable() { public void run() {
            try { if (isShown()) take(false); } catch (Throwable e) { Guard.log("Gornja traka: " + e); }
            postDelayed(this, every());
        }};

        @Override protected void onAttachedToWindow() { super.onAttachedToWindow(); post(shoot); }
        @Override protected void onDetachedFromWindow() { removeCallbacks(shoot); super.onDetachedFromWindow(); }
        @Override protected void onSizeChanged(int w, int h, int ow, int oh) { shown = null; }

        void take(boolean force) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            LiveMapView map = null;
            for (View v : src) if (v instanceof LiveMapView && v.getVisibility() == VISIBLE) map = (LiveMapView) v;
            int now = map != null ? map.drawSeq : -2;
            if (!force && shown != null && now == seq) return;
            long t0 = SystemClock.uptimeMillis();
            // ispod vidljivog dela ide još malo mape, da zamagljenje na dnu ne uzima samo poslednji red
            int bw = Math.max(16, w / Q), bh = Math.max(4, h / Q + 3);
            if (small == null || small.getWidth() != bw || small.getHeight() != bh) small = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(small);
            c.drawColor(base | 0xFF000000);
            c.scale(bw / (float) w, 1f / Q);
            if (map != null) map.snapshotPlain(c);
            else for (View v : src) if (v.getVisibility() == VISIBLE) v.draw(c);
            Mirage.boxBlur(small, Math.max(2, Math.round(9 * s / Q)), 3);
            bake(bw, bh, h);
            seq = now;
            cost = (cost * 3 + SystemClock.uptimeMillis() - t0) / 4;
            invalidate();
        }

        /** Življe boje, veo i meko dno odmah u jednoj maloj slici: crta se kao jedna slika, bez slojeva. */
        private void bake(int bw, int bh, int h) {
            int oh = Math.max(4, h / FINE);
            if (px == null || px.length != bw * bh) px = new int[bw * bh];
            if (out == null || out.length != bw * oh) out = new int[bw * oh];
            small.getPixels(px, 0, bw, 0, 0, bw, bh);
            float va = (veil >>> 24) / 255f;
            int vr = (veil >> 16) & 255, vg = (veil >> 8) & 255, vb = veil & 255;
            for (int y = 0; y < oh; y++) {
                float yy = (y + 0.5f) * h / oh, a = fade(yy, solid, h);
                float sy = Math.max(0, Math.min(bh - 1.001f, yy / Q - 0.5f));
                int y0 = (int) sy;
                float f = sy - y0;
                for (int x = 0; x < bw; x++) {
                    int p = px[y0 * bw + x], q = px[(y0 + 1) * bw + x];
                    float r = ((p >> 16) & 255) * (1 - f) + ((q >> 16) & 255) * f, g = ((p >> 8) & 255) * (1 - f) + ((q >> 8) & 255) * f,
                        b = (p & 255) * (1 - f) + (q & 255) * f, l = 0.299f * r + 0.587f * g + 0.114f * b;
                    out[y * bw + x] = Math.round(a * 255) << 24 | mix(sat(r, l), vr, va) << 16 | mix(sat(g, l), vg, va) << 8 | mix(sat(b, l), vb, va);
                }
            }
            if (shown == null || shown.getWidth() != bw || shown.getHeight() != oh) shown = Bitmap.createBitmap(bw, oh, Bitmap.Config.ARGB_8888);
            shown.setPixels(out, 0, bw, 0, 0, bw, oh);
        }

        private static float sat(float v, float l) { return Math.max(0, Math.min(255, l + (v - l) * 1.5f)); }
        private static int mix(float v, int to, float k) { return Math.round(v * (1 - k) + to * k); }

        @Override protected void onDraw(Canvas c) {
            if (shown == null) {   // mape još nema: ista traka u boji
                GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{base & 0xFFFFFF | 0xED000000, base & 0xFFFFFF | 0xED000000, base & 0xFFFFFF});
                g.setBounds(0, 0, getWidth(), getHeight());
                g.draw(c);
                return;
            }
            at.set(0, 0, getWidth(), getHeight());
            c.drawBitmap(shown, null, at, paint);
        }
    }

    /** Neprovidnost po glatkoj krivoj: 1 do y0, 0 od y1. */
    static float fade(float y, float y0, float y1) {
        float u = y1 <= y0 ? 1 : Math.max(0, Math.min(1, (y - y0) / (y1 - y0)));
        return 1 - u * u * (3 - 2 * u);
    }

    // ── ulje ──

    /** Deo kartice koji se dodiruje ceo (kilometri danas, ulje): okvir točkića je ivica polja koje se oboji kad je otvoren. */
    static final class Field extends FrameLayout implements FocusRing.Shaped {
        private final float s;

        Field(Context c, float s) { super(c); this.s = s; }

        @Override public float focusShape(RectF box) {
            float in = 5.5f * s;   // FocusRing širi okvir za razmak i liniju: ovako legne tačno na ivicu polja
            box.inset(in, in);
            return 14 * s - in;
        }
    }

    /** Ručica uz ivicu: zaobljena samo sa spoljne strane; `under` je deo koji je zaklonjen karticom. */
    static final class Side extends GradientDrawable implements FocusRing.Shaped, FocusRing.Flat {
        private final float r, under;
        private final boolean right;

        Side(int color, float r, boolean right, float under) {
            this.r = r;
            this.right = right;
            this.under = under;
            setColor(color);
            setCornerRadii(right ? new float[]{0, 0, r, r, r, r, 0, 0} : new float[]{r, r, 0, 0, 0, 0, r, r});
        }

        @Override public float focusShape(RectF box) {
            if (right) box.left += under; else box.right -= under;
            return r;
        }

        @Override public int flatSide() { return right ? -1 : 1; }
    }

    /** Prsten koji se prazni: koliko je od intervala ostalo do zamene. U sredini stoji ikona. */
    static final class Ring extends FrameLayout {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final int back;
        private float left;
        private int color = GREEN;

        Ring(Context c, float stroke, int back) {
            super(c);
            this.back = back;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeWidth(stroke);
            setWillNotDraw(false);
        }

        void set(float left, int color) {
            left = Math.max(0, Math.min(1, left));
            if (this.left == left && this.color == color) return;
            this.left = left;
            this.color = color;
            invalidate();
        }

        float left() { return left; }

        @Override protected void onDraw(Canvas c) {
            float w = p.getStrokeWidth() / 2;
            r.set(w, w, getWidth() - w, getHeight() - w);
            p.setColor(back);
            c.drawArc(r, 0, 360, false, p);
            if (left <= 0) return;
            p.setColor(color);
            c.drawArc(r, -90, 360 * left, false, p);
        }
    }

    // ── klizač osvetljenosti ──

    interface Level { void on(int pct, boolean done); }

    /** Klizač preko cele širine: puni se dokle je prst; sadržaj (ikona, naziv i broj) je dete ovog okvira. */
    static final class Slider extends FrameLayout {
        static final int MIN = 5;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF r = new RectF();
        private final float radius;
        private final int back, fill;
        private int pct;
        private Level cb;

        Slider(Context c, float radius, int back, int fill) {
            super(c);
            this.radius = radius;
            this.back = back;
            this.fill = fill;
            setWillNotDraw(false);
        }

        void set(int pct) { this.pct = Math.max(MIN, Math.min(100, pct)); invalidate(); }
        void onLevel(Level cb) { this.cb = cb; }
        int pct() { return pct; }

        @Override public boolean onTouchEvent(MotionEvent e) {
            if (cb == null) return false;
            int a = e.getActionMasked();
            if (a == MotionEvent.ACTION_DOWN) getParent().requestDisallowInterceptTouchEvent(true);
            if (a == MotionEvent.ACTION_CANCEL) { cb.on(pct, true); return true; }
            set(Math.round(e.getX() * 100f / Math.max(1, getWidth())));
            cb.on(pct, a == MotionEvent.ACTION_UP);
            return true;
        }

        @Override protected void onDraw(Canvas c) {
            r.set(0, 0, getWidth(), getHeight());
            p.setColor(back);
            c.drawRoundRect(r, radius, radius, p);
            c.save();
            c.clipRect(0, 0, getWidth() * pct / 100f, getHeight());
            p.setColor(fill);
            c.drawRoundRect(r, radius, radius, p);
            c.restore();
        }
    }

    // ── pločice koje se prevlače (izbor brzih prekidača u podešavanjima) ──

    interface Moved { void on(int from, int to); }

    /** Mreža istih polja. Pločica se zadrži i prevuče na drugo mesto; ostale joj se sklone još dok je prst na ekranu. */
    static final class Grid extends FrameLayout {
        static final int HOLD_MS = 350;
        private final int cols, slop;
        private final float cw, ch;
        private final List<View> tiles = new ArrayList<View>();
        private final Moved cb;
        private float x0, y0, x, y;
        private int from = -1, to;
        private View held;

        Grid(Context c, int cols, float cw, float ch, Moved cb) {
            super(c);
            this.cols = cols;
            this.cw = cw;
            this.ch = ch;
            this.cb = cb;
            slop = android.view.ViewConfiguration.get(c).getScaledTouchSlop();
        }

        /** Pločica na sledećem polju; fixed ostaje gde jeste (prazno mesto). */
        void add(View v, boolean fixed) {
            int i = getChildCount();
            LayoutParams lp = new LayoutParams((int) cw, (int) ch);
            lp.leftMargin = (int) (i % cols * cw);
            lp.topMargin = (int) (i / cols * ch);
            addView(v, lp);
            if (!fixed) tiles.add(v);
        }

        static int cell(float x, float y, float cw, float ch, int cols, int n) {
            int c = Math.max(0, Math.min(cols - 1, (int) Math.floor(x / cw))), r = Math.max(0, (int) Math.floor(y / ch));
            return Math.max(0, Math.min(n - 1, r * cols + c));
        }

        static <T> List<T> moved(List<T> l, int from, int to) {
            List<T> r = new ArrayList<T>(l);
            r.add(to, r.remove(from));
            return r;
        }

        private final Runnable hold = new Runnable() { public void run() {
            if (tiles.size() < 2) return;
            for (int i = 0; i < tiles.size(); i++) {
                View v = tiles.get(i);
                if (x0 < v.getLeft() || x0 >= v.getRight() || y0 < v.getTop() || y0 >= v.getBottom()) continue;
                from = to = i;
                held = v;
                getParent().requestDisallowInterceptTouchEvent(true);
                performHapticFeedback(android.view.HapticFeedbackConstants.LONG_PRESS);
                v.bringToFront();
                v.animate().scaleX(1.06f).scaleY(1.06f).alpha(0.92f).setDuration(120);
                return;
            }
        }};

        @Override public boolean onInterceptTouchEvent(MotionEvent e) { follow(e); return held != null; }
        @Override public boolean onTouchEvent(MotionEvent e) {
            if (e.getActionMasked() != MotionEvent.ACTION_DOWN) follow(e);
            return true;
        }

        private void follow(MotionEvent e) {
            int a = e.getActionMasked();
            x = e.getX();
            y = e.getY();
            if (a == MotionEvent.ACTION_DOWN) {
                x0 = x;
                y0 = y;
                removeCallbacks(hold);
                postDelayed(hold, HOLD_MS);
            } else if (a == MotionEvent.ACTION_MOVE) {
                if (held == null) { if (Math.abs(x - x0) > slop || Math.abs(y - y0) > slop) removeCallbacks(hold); return; }
                held.setTranslationX(x - x0);
                held.setTranslationY(y - y0);
                int t = cell(x, y, cw, ch, cols, tiles.size());
                if (t != to) { to = t; shift(); }
            } else if (a == MotionEvent.ACTION_UP || a == MotionEvent.ACTION_CANCEL) {
                removeCallbacks(hold);
                if (held == null) return;
                held.animate().scaleX(1).scaleY(1).alpha(1).setDuration(120);
                held = null;
                int f = from;
                from = -1;
                if (a == MotionEvent.ACTION_UP && to != f) cb.on(f, to);
                else for (View v : tiles) v.animate().translationX(0).translationY(0).setDuration(120);
            }
        }

        private void shift() {
            for (int i = 0; i < tiles.size(); i++) {
                if (i == from) continue;
                int at = i > from && i <= to ? i - 1 : i < from && i >= to ? i + 1 : i;
                tiles.get(i).animate().translationX((at % cols - i % cols) * cw).translationY((at / cols - i / cols) * ch).setDuration(150);
            }
        }

        @Override protected void onDetachedFromWindow() { removeCallbacks(hold); super.onDetachedFromWindow(); }
    }
}
