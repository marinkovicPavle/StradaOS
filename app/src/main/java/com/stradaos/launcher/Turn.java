package com.stradaos.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/**
 * Žmigavci kola na početnom ekranu: svetla na 3D autu i strelice iznad njega, koje se vide samo dok žmigavac radi.
 *
 * Stanje je {@code turn_light} iz fabričkog sistema ({@link Wwc2#turn}): 0 = ne radi, 1 i 2 = jedna i druga strana, 3 = sva
 * četiri. Iz koda se vidi da se 1 i 2 u CAN kutiji i u sistemu računaju obrnuto, ali ne i koja je leva; ovde je 2 leva, a
 * strane mogu da se zamene u podešavanjima ({@link #P_SWAP}).
 */
final class Turn {
    private Turn() { }

    static final int LEFT = 1, RIGHT = 2;
    static final String P_ON = "wwc2_turn", P_SWAP = "wwc2_turn_swap", P_SEEN = "wwc2_turn_seen";
    /** Pola treptaja; oko 90 treptaja u minutu, kao u kolima. */
    static final long HALF_MS = 340;
    /** Ako jedinica javlja svaki treptaj posebno, između dva je kratko 0: dotle žmigavac i dalje radi. */
    static final long HOLD_MS = 900;

    static int sides(int v, SharedPreferences p) {
        if (v <= 0 || !p.getBoolean(P_ON, true)) return 0;
        if (v > 2) return LEFT | RIGHT;
        return (v == 2) != p.getBoolean(P_SWAP, false) ? LEFT : RIGHT;
    }

    // ───── svetla na 3D autu ─────
    // Kadrovi su napravljeni poznatom kamerom (.github/scripts/car3d/render.py i pakuj.py), pa se mesto svakog svetla na
    // slici izračuna iz njegovog mesta na modelu, za bilo koji ugao. Mere su u metrima: x je leva strana kola, y ide ka
    // zadnjem kraju, z uvis. Svako svetlo je niz četvorougaonika; oni koji su okrenuti od kamere se ne crtaju.

    /** Kadar je širok 500 i visok 255 tačaka. */
    private static final float FW = 500, FH = 255;
    private static final double FOCAL = 85 / 36d * 800 * 0.648, DIST = 85 / 36d * 5.35, TILT = Math.toRadians(11), TARGET_Y = 0.13, TARGET_Z = 0.5;
    private static final float MID_Y = 224 * 0.648f - 27;

    /** Gornja i donja ivica svetla, tačka po tačka od unutrašnje strane ka spoljnoj: x, y, z gore, z dole. */
    private static final float[][] LAMPS = {
        {0.72f, -1.90f, 0.715f, 0.605f,  0.80f, -1.84f, 0.735f, 0.65f},                                            // far
        {0.875f, -0.53f, 1.045f, 1.012f,  1.03f, -0.42f, 1.053f, 1.018f,  1.055f, -0.37f, 1.045f, 1.015f},         // retrovizor
        {0.80f, 2.19f, 0.843f, 0.789f,  0.72f, 2.345f, 0.845f, 0.788f,  0.553f, 2.40f, 0.845f, 0.787f},            // stop svetlo
    };
    private static final int AMBER = 0xFFFFA11F, HOT = 0xFFFFD489;

    private static final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final Path path = new Path();
    private static final float[] a = new float[2], b = new float[2], c2 = new float[2], d = new float[2];

    /** dst = gde je na prikazu nacrtan ceo kadar; turn = deo kruga (0–1) za koji je kamera otišla oko auta. Samo glavna nit. */
    static void lamps(Canvas c, RectF dst, float turn, int sides) {
        for (int side = LEFT; side <= RIGHT; side++) {
            if ((sides & side) == 0) continue;
            for (float[] l : LAMPS) lamp(c, dst, turn, l, side == LEFT ? 1 : -1);
        }
    }

    private static void lamp(Canvas c, RectF dst, float turn, float[] l, int side) {
        float k = dst.width() / FW, x = 0, y = 0, seen = 0;
        path.rewind();
        for (int i = 0; i + 7 < l.length; i += 4) {
            float f = facing(turn, side, l, i);
            if (f <= 0.04f) continue;
            project(turn, side * l[i], l[i + 1], l[i + 2], a);
            project(turn, side * l[i + 4], l[i + 5], l[i + 6], b);
            project(turn, side * l[i + 4], l[i + 5], l[i + 7], c2);
            project(turn, side * l[i], l[i + 1], l[i + 3], d);
            path.moveTo(dst.left + a[0] * k, dst.top + a[1] * k);
            path.lineTo(dst.left + b[0] * k, dst.top + b[1] * k);
            path.lineTo(dst.left + c2[0] * k, dst.top + c2[1] * k);
            path.lineTo(dst.left + d[0] * k, dst.top + d[1] * k);
            path.close();
            x += f * (a[0] + b[0] + c2[0] + d[0]) / 4;
            y += f * (a[1] + b[1] + c2[1] + d[1]) / 4;
            seen += f;
        }
        if (seen <= 0) return;
        x = dst.left + x / seen * k;
        y = dst.top + y / seen * k;
        float v = Math.min(1, seen * 1.6f), r = FW * 0.066f * k * (0.6f + 0.4f * v);
        glow.setShader(new RadialGradient(x, y, r, new int[]{0xFFFF9A1F, 0x8CFF8A12, 0x2EFF8000, 0x00FF8000}, new float[]{0, 0.3f, 0.65f, 1}, Shader.TileMode.CLAMP));
        glow.setAlpha(Math.round(235 * v));
        c.drawCircle(x, y, r, glow);
        fill.setStyle(Paint.Style.FILL_AND_STROKE);
        fill.setStrokeJoin(Paint.Join.ROUND);
        fill.setColor(AMBER);
        fill.setStrokeWidth(3.2f * k);
        fill.setAlpha(Math.round(255 * v));
        c.drawPath(path, fill);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(HOT);
        fill.setAlpha(Math.round(255 * v));
        c.drawPath(path, fill);
    }

    /** Koliko je deo svetla okrenut ka kameri: 1 = pravo u nju, 0 ili manje = ne vidi se. */
    private static float facing(float turn, int side, float[] l, int i) {
        double t = turn * 2 * Math.PI, cx = DIST * Math.cos(TILT) * Math.sin(t), cy = TARGET_Y - DIST * Math.cos(TILT) * Math.cos(t);
        double mx = side * (l[i] + l[i + 4]) / 2, my = (l[i + 1] + l[i + 5]) / 2, vx = cx - mx, vy = cy - my;
        // spoljna strana: upravno na ivicu, dalje od sredine kola
        double nx = l[i + 5] - l[i + 1], ny = -side * (l[i + 4] - l[i]);
        if (nx * mx + ny * (my - TARGET_Y) < 0) { nx = -nx; ny = -ny; }
        return (float) ((nx * vx + ny * vy) / Math.sqrt((nx * nx + ny * ny) * (vx * vx + vy * vy)));
    }

    /** Mesto tačke sa modela u kadru od 500 × 255. */
    static void project(float turn, float x, float y, float z, float[] out) {
        double t = turn * 2 * Math.PI, dx = x, dy = y - TARGET_Y, dz = z - TARGET_Z;
        double right = dx * Math.cos(t) + dy * Math.sin(t), away = -dx * Math.sin(t) + dy * Math.cos(t);   // koso od kamere, u ravni poda
        double depth = DIST + away * Math.cos(TILT) - dz * Math.sin(TILT), up = away * Math.sin(TILT) + dz * Math.cos(TILT);
        out[0] = (float) (FW / 2 + FOCAL * right / depth);
        out[1] = (float) (MID_Y - FOCAL * up / depth);
    }

    /** Zelena strelica sa instrument table; vidi se samo dok žmigavac svetli. */
    static final class Arrow extends View {
        static final float W = 52, H = 48;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path arrow = new Path();
        private final float s;

        Arrow(Context c, float s, boolean left) {
            super(c);
            this.s = s;
            float m = left ? 1 : -1, cx = W / 2 * s, cy = H / 2 * s;
            float[] xy = {-16, 0, -2, -13, -2, -5.5f, 16, -5.5f, 16, 5.5f, -2, 5.5f, -2, 13};
            for (int i = 0; i < xy.length; i += 2) {
                float x = cx + m * xy[i] * s, y = cy + xy[i + 1] * s;
                if (i == 0) arrow.moveTo(x, y); else arrow.lineTo(x, y);
            }
            arrow.close();
            p.setStrokeJoin(Paint.Join.ROUND);
            setVisibility(INVISIBLE);
        }

        @Override protected void onDraw(Canvas c) {
            p.setColor(0xFF2ECC71);
            p.setStyle(Paint.Style.STROKE);
            for (int i = 4; i >= 1; i--) {   // sjaj: BlurMaskFilter se na ekranu sa grafičkom karticom ne crta
                p.setAlpha(22);
                p.setStrokeWidth(i * 4 * s);
                c.drawPath(arrow, p);
            }
            p.setAlpha(255);
            p.setStrokeWidth(2 * s);
            c.drawPath(arrow, p);
            p.setStyle(Paint.Style.FILL);
            c.drawPath(arrow, p);
        }
    }
}
