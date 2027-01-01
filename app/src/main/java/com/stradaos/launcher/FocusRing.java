package com.stradaos.launcher;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.InsetDrawable;
import android.os.Build;
import android.text.Layout;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.AbsListView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;

import java.lang.ref.WeakReference;

/**
 * Okvir oko onoga što je izabrano točkićem ili strelicama: prati oblik koji se vidi, a ne nevidljivu oblast za dodir.
 *
 *  - dugme, kartica ili pločica sa sopstvenom pozadinom: isti oblik, malo veći, sa tankim razmakom;
 *  - ikona u krugu sa natpisom ispod (donji red): okvir ide samo oko kruga;
 *  - tekst i ikone bez pozadine: blago obojeno polje sa jednakim razmakom oko sadržaja, unutar kartice u kojoj su;
 *  - stavka liste: cela širina reda, sa istim zaobljenjem kao kad se dodirne.
 *
 * Boja je akcenat teme; na dugmetu koje je i samo u boji akcenta okvir je u boji teksta da se vidi. Između dva
 * elementa okvir kratko klizi. Crta se iznad svega (ViewOverlay, Android 4.3+), pa ne pomera raspored.
 */
final class FocusRing {
    /** Element ili pozadina koja sama crta svoj oblik: po potrebi suzi `box` i vraća poluprečnik uglova (px). */
    interface Shaped { float focusShape(RectF box); }

    /** Pozadina kojoj je jedna strana ravna (naslonjena na karticu ili ivicu ekrana): -1 leva, 1 desna. */
    interface Flat { int flatSide(); }

    /** Providna oblast za dodir iznad nečeg okruglog (mapa u temi Cockpit): okvir je krug. */
    static final class Disc extends View implements Shaped {
        Disc(android.content.Context c) { super(c); }
        @Override public float focusShape(RectF box) { return Math.min(box.width(), box.height()) / 2; }
    }

    private static final long SLIDE_MS = 140;

    private final ViewGroup decor;
    private final Ring ring = new Ring();
    private final int[] loc = new int[2];
    private final RectF box = new RectF(), part = new RectF(), clip = new RectF(), limit = new RectF();
    private WeakReference<View> last = new WeakReference<View>(null);
    private ValueAnimator anim;
    private boolean shown, onAccent, fill;
    private float radius;
    private int accent, contrast, halo, flat;
    private float s = 1f;

    FocusRing(ViewGroup decor) { this.decor = decor; }

    /** Boje teme i razmera; sledeći crtež ga postavlja iznova. */
    void style(int accent, int contrast, int background, float scale) {
        this.accent = accent;
        this.contrast = contrast;
        halo = (background & 0x00FFFFFF) | 0x99000000;
        s = scale > 0 ? scale : 1f;
        hide();
    }

    void hide() {
        if (anim != null) { anim.cancel(); anim = null; }
        last.clear();
        if (!shown || Build.VERSION.SDK_INT < 18) return;
        shown = false;
        decor.getOverlay().remove(ring);
    }

    /** Poziva se pre svakog crtanja: `v` je izabrani element (u listi: njen izabrani red), null = ništa. */
    void track(View v) {
        if (Build.VERSION.SDK_INT < 18) return;
        if (v == null || !measure(v)) { hide(); return; }
        boolean other = v != last.get();
        if (other) {
            last = new WeakReference<View>(v);
            reveal(v);
        }
        int color = onAccent ? contrast : accent;
        ring.flat(flat);
        if (!shown) {
            shown = true;
            decor.getOverlay().add(ring);
            ring.clip.set(clip);
            ring.look(color, halo, fill ? (accent & 0x00FFFFFF) | 0x26000000 : 0, s);
            ring.from(box, radius, 5 * s);   // pojavljuje se malo veći i „sedne" na mesto
            slide();
            return;
        }
        ring.look(color, halo, fill ? (accent & 0x00FFFFFF) | 0x26000000 : 0, s);
        if (!ring.clip.equals(clip)) { ring.clip.set(clip); ring.invalidateSelf(); }
        if (ring.to.equals(box) && ring.toR == radius) return;
        if (other) { ring.from(ring.now, ring.nowR, 0); ring.to(box, radius); slide(); }
        else { ring.to(box, radius); if (anim == null) ring.step(1f); }   // isti element (skrolovanje): prati ga bez kašnjenja
    }

    private void slide() {
        if (anim != null) anim.cancel();
        ring.to(box, radius);
        final ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        anim = a;
        a.setDuration(SLIDE_MS);
        a.setInterpolator(new DecelerateInterpolator(1.6f));
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            public void onAnimationUpdate(ValueAnimator v) { ring.step((Float) v.getAnimatedValue()); }
        });
        a.addListener(new AnimatorListenerAdapter() {
            @Override public void onAnimationEnd(Animator v) { if (anim == a) { anim = null; ring.step(1f); } }
        });
        ring.step(0f);
        a.start();
    }

    /** Izabrani red na samoj ivici liste: lista se pomeri još malo, da se vidi ceo okvir. */
    private void reveal(final View v) {
        if (!(scroller(v) instanceof ScrollView)) return;
        int m = (int) (14 * s);
        v.requestRectangleOnScreen(new Rect(0, -m, v.getWidth(), v.getHeight() + m), false);
    }

    // ───────────────────────── oblik ─────────────────────────

    /** Računa okvir u koordinatama prozora (box, radius, fill, onAccent, clip). false = nema šta da se uokviri. */
    private boolean measure(View v) {
        int w = v.getWidth(), h = v.getHeight();
        if (w <= 0 || h <= 0) return false;
        float line = Math.max(2f, 2.5f * s), gap = 3 * s;
        onAccent = false;
        fill = true;
        flat = 0;
        clip.set(0, 0, decor.getWidth(), decor.getHeight());
        View sc = scroller(v);
        if (sc != null) {
            window(sc, part);
            part.inset(-12 * s, -2 * s);
            if (!clip.intersect(part)) return false;
        }
        window(v, box);
        float ox = box.left, oy = box.top;

        if (v.getParent() instanceof ListView && own(v, part, s) < 0) {
            boolean dialog = w > decor.getWidth() * 0.9f;   // u prozorima lista ide do ivice kartice
            box.inset(dialog ? 10 * s : line / 2, 1 * s + line / 2);
            radius = Math.min(14 * s, box.height() / 2);
            return true;
        }
        float r = own(v, part, s);
        View shape = v;
        float below = Float.MAX_VALUE;
        if (r < 0) {
            View t = tile(v);
            if (t != null) {
                r = own(t, part, s);
                shape = t;
                window(t, box);
                ox = box.left; oy = box.top;
                below = labelTop(v, t) - (oy + part.bottom);
            }
        }
        if (r >= 0) {
            float kx = shape.getScaleX(), ky = shape.getScaleY();   // smanjen instrument (Cockpit sa velikom mapom)
            box.set(ox + part.left * kx, oy + part.top * ky, ox + part.right * kx, oy + part.bottom * ky);
            r *= Math.min(kx, ky);
            onAccent = close(fillOf(shape.getBackground()), accent);
            if (shape.getBackground() instanceof Flat) flat = ((Flat) shape.getBackground()).flatSide();
            fill = !onAccent && !(shape instanceof PlayerArt) && box.width() * box.height() < 24000 * s * s;
            // razmak se smanjuje ako je natpis odmah ispod ili je element uz ivicu svoje kartice
            float out = Math.min(gap + line, below - 1 * s);
            if (enclosing(v, limit)) out = Math.min(out, Math.min(Math.min(box.left - limit.left, limit.right - box.right),
                    Math.min(box.top - limit.top, limit.bottom - box.bottom)));
            out = Math.max(out, 0) - line / 2;
            box.inset(-out, -out);
            if (flat < 0) box.left += out + line / 2; else if (flat > 0) box.right -= out + line / 2;   // uz karticu, ne preko nje
            radius = r <= 0 ? 0 : Math.max(2 * s, r + out);
            return true;
        }
        // bez sopstvenog oblika: polje oko sadržaja
        part.setEmpty();
        boolean any = content(v, 0, 0, part);
        if (!any) part.set(0, 0, w, h);
        float px = 8 * s, py = 6 * s;
        if (rowLike(v)) {
            part.left = v.getPaddingLeft() >= 6 * s ? px : 0;
            part.right = v.getPaddingRight() >= 6 * s ? w - px : w;
        }
        part.inset(-px, -py);
        float min = Math.min(part.width(), part.height()), max = Math.max(part.width(), part.height());
        boolean round = max - min < 8 * s && max < 64 * s && !hasText(v);   // sama ikona: krug; ikona sa natpisom ostaje polje
        if (round) part.inset((part.width() - max) / 2, (part.height() - max) / 2);
        box.set(ox + part.left, oy + part.top, ox + part.right, oy + part.bottom);
        if (enclosing(v, limit)) {
            limit.inset(line, line);
            if (limit.contains(box.centerX(), box.centerY())) box.intersect(limit);
        }
        fill = box.width() * box.height() < 48000 * s * s;
        radius = round ? Math.min(box.width(), box.height()) / 2 : Math.min(12 * s, box.height() / 2);
        return true;
    }

    /** Red preko cele širine svoje kartice (Podešavanja, bočni meni). */
    private static boolean rowLike(View v) {
        if (!(v instanceof LinearLayout) || ((LinearLayout) v).getOrientation() != LinearLayout.HORIZONTAL) return false;
        if (!(v.getParent() instanceof LinearLayout)) return false;
        LinearLayout p = (LinearLayout) v.getParent();
        return p.getOrientation() == LinearLayout.VERTICAL && v.getWidth() >= p.getWidth() - p.getPaddingLeft() - p.getPaddingRight() - 2;
    }

    /** Pločica ili krug sa ikonom u elementu bez pozadine (donji red): jedini takav potomak, približno kvadratan. */
    private View tile(View v) {
        if (!(v instanceof ViewGroup)) return null;
        if (v instanceof LinearLayout && ((LinearLayout) v).getOrientation() == LinearLayout.HORIZONTAL) return null;
        ViewGroup g = (ViewGroup) v;
        View found = null;
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c.getVisibility() != View.VISIBLE || own(c, part, s) < 0) continue;
            float a = part.width(), b = part.height();
            if (Math.min(a, b) < 26 * s || Math.abs(a - b) > Math.min(a, b) * 0.2f) continue;
            if (found != null) return null;
            found = c;
        }
        return found;
    }

    /** Gde u prozoru počinje tekst ispod pločice. */
    private float labelTop(View v, View tile) {
        float top = Float.MAX_VALUE;
        ViewGroup g = (ViewGroup) v;
        RectF r = new RectF();
        for (int i = 0; i < g.getChildCount(); i++) {
            View c = g.getChildAt(i);
            if (c == tile || !(c instanceof TextView)) continue;
            r.setEmpty();
            if (!content(c, 0, 0, r)) continue;
            c.getLocationInWindow(loc);
            if (loc[1] + r.top >= box.centerY()) top = Math.min(top, loc[1] + r.top);
        }
        return top;
    }

    /** Najbliža kartica (predak sa sopstvenim oblikom) u kojoj je element. */
    private boolean enclosing(View v, RectF out) {
        for (Object p = v.getParent(); p instanceof View && p != decor; p = ((View) p).getParent()) {
            View c = (View) p;
            if (!(c.getParent() instanceof View) || own(c, part, s) < 0) continue;
            float l = part.left, t = part.top, r = part.right, b = part.bottom;
            window(c, out);
            out.set(out.left + l, out.top + t, out.left + r, out.top + b);
            return true;
        }
        return false;
    }

    private void window(View v, RectF out) {
        v.getLocationInWindow(loc);
        out.set(loc[0], loc[1], loc[0] + v.getWidth(), loc[1] + v.getHeight());
    }

    private static View scroller(View v) {
        for (Object p = v.getParent(); p instanceof View; p = ((View) p).getParent())
            if (p instanceof ScrollView || p instanceof HorizontalScrollView || p instanceof AbsListView) return (View) p;
        return null;
    }

    /** Ono što se u elementu zaista vidi (tekst, ikone, obojeni delovi), u njegovim koordinatama. */
    private static boolean content(View v, float x, float y, RectF out) {
        int w = v.getWidth(), h = v.getHeight();
        if (v.getVisibility() != View.VISIBLE || v.getAlpha() < 0.05f || w <= 0 || h <= 0) return false;
        RectF b = new RectF();
        if (own(v, b, 1f) >= 0) { add(out, x + b.left, y + b.top, x + b.right, y + b.bottom); return true; }
        if (v instanceof TextView) {
            TextView t = (TextView) v;
            Layout l = t.getLayout();
            if (l == null || t.length() == 0) return false;
            float left = Float.MAX_VALUE, right = 0;
            for (int i = 0; i < l.getLineCount(); i++) {
                left = Math.min(left, l.getLineLeft(i));
                right = Math.max(right, l.getLineRight(i));
            }
            int pl = t.getCompoundPaddingLeft(), pr = t.getCompoundPaddingRight(), pt = t.getExtendedPaddingTop(), pb = t.getExtendedPaddingBottom();
            left = Math.max(pl, pl + left - t.getScrollX());
            right = Math.min(w - pr, pl + right - t.getScrollX());
            if (t.getCompoundDrawables()[0] != null) left = t.getPaddingLeft();
            if (t.getCompoundDrawables()[2] != null) right = w - t.getPaddingRight();
            int g = t.getGravity() & Gravity.VERTICAL_GRAVITY_MASK, free = Math.max(0, h - pt - pb - l.getHeight());
            float top = pt + (g == Gravity.CENTER_VERTICAL ? free / 2f : g == Gravity.BOTTOM ? free : 0);
            if (right <= left) return false;
            add(out, x + left, y + top, x + right, y + Math.min(h, top + l.getHeight()));
            return true;
        }
        if (v instanceof ImageView) {
            if (((ImageView) v).getDrawable() == null) return false;
            add(out, x + v.getPaddingLeft(), y + v.getPaddingTop(), x + w - v.getPaddingRight(), y + h - v.getPaddingBottom());
            return true;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            boolean any = false;
            for (int i = 0; i < g.getChildCount(); i++) {
                View c = g.getChildAt(i);
                any |= content(c, x + c.getLeft() + c.getTranslationX() - g.getScrollX(), y + c.getTop() + c.getTranslationY() - g.getScrollY(), out);
            }
            return any;
        }
        if (v.getClass() == View.class) return false;   // prazan razmak
        add(out, x, y, x + w, y + h);
        return true;
    }

    private static boolean hasText(View v) {
        if (v.getVisibility() != View.VISIBLE) return false;
        if (v instanceof TextView) return ((TextView) v).length() > 0;
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) if (hasText(((ViewGroup) v).getChildAt(i))) return true;
        return false;
    }

    private static void add(RectF o, float l, float t, float r, float b) {
        if (o.isEmpty()) o.set(l, t, r, b); else o.union(l, t, r, b);
    }

    /** Oblik koji element sam crta: suzi `b` i vraća poluprečnik uglova, ili -1 ako nema pozadinu koja se vidi. */
    private static float own(View v, RectF b, float s) {
        b.set(0, 0, v.getWidth(), v.getHeight());
        if (v instanceof Shaped) return ((Shaped) v).focusShape(b);
        return shapeOf(v.getBackground(), b, s);
    }

    private static float shapeOf(Drawable d, RectF b, float s) {
        for (int i = 0; d != null && i < 4 && d.getCurrent() != d; i++) d = d.getCurrent();   // stanje „pritisnuto" i slično
        if (d == null) return -1;
        float half = Math.min(b.width(), b.height()) / 2;
        if (d instanceof Shaped) return ((Shaped) d).focusShape(b);
        if (d instanceof ColorDrawable) return Color.alpha(((ColorDrawable) d).getColor()) < 16 ? -1 : 0;
        if (d instanceof InsetDrawable && Build.VERSION.SDK_INT >= 19) {
            Rect p = new Rect();
            d.getPadding(p);
            b.set(b.left + p.left, b.top + p.top, b.right - p.right, b.bottom - p.bottom);
            return shapeOf(((InsetDrawable) d).getDrawable(), b, s);
        }
        if (d instanceof GradientDrawable && Build.VERSION.SDK_INT >= 24) {
            GradientDrawable g = (GradientDrawable) d;
            return g.getShape() == GradientDrawable.OVAL ? half : Math.min(half, g.getCornerRadius());
        }
        // stariji Android ne otkriva oblik: kvadratno je kod nas uvek krug, ostalo ima blago zaobljene uglove
        return Math.abs(b.width() - b.height()) < half * 0.3f ? half : Math.min(half, 14 * s);
    }

    private static int fillOf(Drawable d) {
        for (int i = 0; d != null && i < 4 && d.getCurrent() != d; i++) d = d.getCurrent();
        if (d instanceof GradientDrawable && Build.VERSION.SDK_INT >= 24) {
            ColorStateList c = ((GradientDrawable) d).getColor();
            return c != null ? c.getDefaultColor() : 0;
        }
        return 0;
    }

    private static boolean close(int a, int b) {
        return Color.alpha(a) > 160 && Math.abs(Color.red(a) - Color.red(b)) + Math.abs(Color.green(a) - Color.green(b))
            + Math.abs(Color.blue(a) - Color.blue(b)) < 90;
    }

    // ───────────────────────── prozori ─────────────────────────

    /** Isti okvir i u prozorima (liste izbora i dugmad); sivo isticanje iz Androida 8 se gasi. */
    static void attach(final ViewGroup decor, float scale) {
        if (Build.VERSION.SDK_INT < 18) return;
        final FocusRing r = new FocusRing(decor);
        r.style(Main.RED, Main.TEXT, Main.CARD, scale);
        noHighlight(decor);
        decor.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            public boolean onPreDraw() {
                try { r.track(selected(decor.findFocus(), decor)); } catch (Throwable ignored) { }
                return true;
            }
        });
    }

    private static void noHighlight(View v) {
        Rotary.noHighlight(v);
        if (v instanceof ViewGroup) for (int i = 0; i < ((ViewGroup) v).getChildCount(); i++) noHighlight(((ViewGroup) v).getChildAt(i));
    }

    /** Šta se uokviruje za fokus `f` (u listi njen izabrani red), ili null ako okvir ne treba da se vidi. */
    static View selected(View f, View decor) {
        if (!Rotary.used || f == null || f == decor || f.isInTouchMode()) return null;
        AbsListView lv = Rotary.listOf(f);
        if (lv != null) f = lv.getSelectedView();
        return f != null && f.isShown() && f.getGlobalVisibleRect(new Rect()) ? f : null;
    }

    // ───────────────────────── crtež ─────────────────────────

    private static final class Ring extends Drawable {
        final RectF now = new RectF(), to = new RectF(), clip = new RectF();
        float nowR, toR;
        private final RectF start = new RectF(), d = new RectF();
        private float startR, line = 2;
        private int color, under, tint, flat;
        private final Path path = new Path();
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Rect dirty = new Rect();

        void look(int color, int under, int tint, float s) {
            float ln = Math.max(2f, 2.5f * s);
            if (color == this.color && under == this.under && tint == this.tint && ln == line) return;
            this.color = color; this.under = under; this.tint = tint;
            line = ln;
            invalidateSelf();
        }

        void flat(int side) { if (side != flat) { flat = side; invalidateSelf(); } }

        private void shape(Canvas c) {
            if (flat == 0) { c.drawRoundRect(now, nowR, nowR, p); return; }
            float l = flat < 0 ? 0 : nowR, r = flat < 0 ? nowR : 0;
            path.rewind();
            path.addRoundRect(now, new float[]{l, l, r, r, r, r, l, l}, Path.Direction.CW);
            c.drawPath(path, p);
        }

        void from(RectF b, float r, float grow) {
            start.set(b);
            start.inset(-grow, -grow);
            startR = r + grow;
        }

        void to(RectF b, float r) { to.set(b); toR = r; }

        void step(float k) {
            now.set(start.left + (to.left - start.left) * k, start.top + (to.top - start.top) * k,
                start.right + (to.right - start.right) * k, start.bottom + (to.bottom - start.bottom) * k);
            nowR = startR + (toR - startR) * k;
            // osvežava se i staro i novo mesto; sama promena granica bi ostavila trag starog okvira
            Rect old = new Rect(dirty);
            int m = (int) Math.ceil(line * 1.5f) + 2;
            dirty.set((int) now.left - m, (int) now.top - m, (int) now.right + m, (int) now.bottom + m);
            Rect all = new Rect(dirty);
            if (!old.isEmpty()) all.union(old);
            setBounds(all);
            invalidateSelf();
        }

        @Override public void draw(Canvas c) {
            int save = c.save();
            c.clipRect(clip);
            if (tint != 0) {
                p.setStyle(Paint.Style.FILL);
                p.setColor(tint);
                shape(c);
            }
            p.setStyle(Paint.Style.STROKE);
            p.setColor(under);           // tanka tamnija ivica: okvir se vidi i preko mape i preko fotografije
            p.setStrokeWidth(line + 2);
            shape(c);
            p.setColor(color);
            p.setStrokeWidth(line);
            shape(c);
            c.restoreToCount(save);
        }

        @Override public void setAlpha(int a) { }
        @Override public void setColorFilter(ColorFilter f) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
