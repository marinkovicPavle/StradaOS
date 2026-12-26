package com.stradaos.launcher;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;

/**
 * Kako mapa prati kola, na jednom mestu: sever gore, u smeru vožnje (mapa se okreće sa kolima) ili u smeru vožnje sa
 * nagnutim 3D prikazom. Iste opcije postoje u Podešavanja → Mapa; ovde je okruglo dugme na samoj mapi, da ne mora u meni.
 * Crveni trougao na obodu dugmeta uvek pokazuje sever, a znak u sredini izabrani način.
 */
final class Follow {
    private Follow() { }

    static final int NORTH = 0, HEADING = 1, TILT = 2;
    private static final String[] NAMES = {"Norte arriba", "Según tu dirección", "Según tu dirección, vista 3D"};

    /**
     * Pri pokretanju: ko još nije birao, dobija mapu u smeru vožnje sa kolima nisko, da se vidi put ispred (original kreće
     * sa severom gore). Vraća i poslednji poznati smer, pa mapa posle paljenja stoji kao i kola.
     */
    static void init(SharedPreferences p) {
        if (!p.contains("map_heading")) {
            SharedPreferences.Editor e = p.edit().putBoolean("map_heading", true);
            if (!p.contains("map_car_pos")) e.putInt("map_car_pos", 1);
            e.apply();
        }
        LiveMapView.keepBr = p.getFloat("last_br", Float.NaN);
    }

    static int mode() { return !LiveMapView.headingUp ? NORTH : LiveMapView.tilt3d ? TILT : HEADING; }

    /** Sledeći način; vraća naziv za poruku. Dok traje vođenje, okretanje važi samo za tu rutu (kao u meniju rute). */
    static String next(SharedPreferences p) {
        int m = (mode() + 1) % 3;
        LiveMapView.headingUp = m != NORTH;
        LiveMapView.tilt3d = m == TILT;
        SharedPreferences.Editor e = p.edit().putBoolean("map_tilt", m == TILT);
        if (Nav.active == null) e.putBoolean("map_heading", m != NORTH);
        e.apply();
        return NAMES[m];
    }

    static final class Button extends View implements FocusRing.Shaped {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), line = new Paint(Paint.ANTI_ALIAS_FLAG), text = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path tri = new Path();
        private final float s;
        private float north;

        Button(Context c, float scale) {
            super(c);
            s = scale;
            line.setStyle(Paint.Style.STROKE);
            text.setTextAlign(Paint.Align.CENTER);
            text.setFakeBoldText(true);
        }

        /** Mapa javlja gde je sever (stepeni od vrha, u smeru kazaljke) pri svakom crtežu; sitne promene se preskaču. */
        void north(float deg) {
            float d = ((deg - north) % 360 + 540) % 360 - 180;
            if (Math.abs(d) < 1.5f) return;
            north = deg;
            postInvalidateOnAnimation();
        }

        private float radius() { return Math.min(getWidth(), getHeight()) / 2f - 2 * s; }

        @Override public float focusShape(RectF box) {
            float r = radius(), x = box.centerX(), y = box.centerY();
            box.set(x - r, y - r, x + r, y + r);
            return r;
        }

        @Override public void setPressed(boolean on) { super.setPressed(on); invalidate(); }

        @Override protected void onDraw(Canvas c) {
            boolean light = Main.MAP_LIGHT;
            float x = getWidth() / 2f, y = getHeight() / 2f, r = radius();
            fill.setColor(MapStyle.panel(light));
            if (isPressed()) fill.setAlpha(150);
            c.drawCircle(x, y, r, fill);
            line.setColor(MapStyle.labelEdge(light));
            line.setStrokeWidth(Math.max(1, s));
            c.drawCircle(x, y, r, line);
            // sever na obodu
            c.save();
            c.rotate(north, x, y);
            tri.reset();
            tri.moveTo(x, y - r + 2.5f * s);
            tri.lineTo(x + 4.5f * s, y - r + 9.5f * s);
            tri.lineTo(x - 4.5f * s, y - r + 9.5f * s);
            tri.close();
            fill.setColor(0xFFE5484D);
            c.drawPath(tri, fill);
            c.restore();
            int fg = light ? 0xFF1A1D24 : 0xFFFFFFFF, m = mode();
            if (m == HEADING) {   // ista strelica kao kola na mapi
                tri.reset();
                tri.moveTo(x, y - 7.5f * s);
                tri.lineTo(x + 6.5f * s, y + 7.5f * s);
                tri.lineTo(x, y + 4 * s);
                tri.lineTo(x - 6.5f * s, y + 7.5f * s);
                tri.close();
                fill.setColor(fg);
                c.drawPath(tri, fill);
            } else {
                text.setColor(fg);
                text.setTextSize((m == TILT ? 13 : 15) * s);
                Paint.FontMetrics fm = text.getFontMetrics();
                c.drawText(m == TILT ? "3D" : "N", x, y + (m == NORTH ? 2 * s : 0) - (fm.ascent + fm.descent) / 2f, text);
            }
        }
    }
}
