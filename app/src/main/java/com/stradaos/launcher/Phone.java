package com.stradaos.launcher;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

/**
 * Telefon za karticu „CarPlay / Android Auto" na početnom ekranu: da li je povezan i kako se zove.
 *
 * Bluetooth vezu i ime daje jedinica (vidi {@link Wwc2Bt}). Kad se CarPlay poveže, wwc2 jedinica sama ugasi svoj Bluetooth
 * i upali ga tek kad se CarPlay prekine, pa se gleda i šta javlja ZLINK: emitovanje {@code com.zjinnova.zlink} sa
 * {@code status} (CONNECTED, DISCONNECT…) i {@code phoneMode} (carplay_wireless, auto_wired…), isto koje sluša i fabrički
 * sistem. CarPlay je povezan od CONNECTED do DISCONNECT; ENTER, MAIN_PAGE_SHOW, MAIN_PAGE_HIDDEN i ACTION_ZJ_PHONEFOUND stižu i
 * bez veze (snimljeno na jedinici 2026-12-29). Samo se sluša, ništa se ne šalje.
 */
final class Phone {
    private Phone() { }

    /** Zove se na glavnoj niti kad se veza ili ime promene. */
    static volatile Runnable changed;
    /** Način veze koji je ZLINK javio, "" ako ga nije naveo; null = nema veze. */
    static volatile String link;

    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static final Runnable teller = new Runnable() { public void run() { Runnable r = changed; if (r != null) r.run(); } };

    static void tell() {
        ui.removeCallbacks(teller);
        ui.post(teller);
    }

    static void zlink(Bundle x) {
        String st = x == null ? null : x.getString("status"), mode = x == null ? null : x.getString("phoneMode");
        // zvuk i poziv idu samo preko uspostavljene veze: važe i ako je CONNECTED stigao dok StradaOS nije slušao
        if ("CONNECTED".equals(st) || "MAIN_AUDIO_START".equals(st) || "PHONE_CALL_ON".equals(st)) set(mode != null ? mode : link != null ? link : "");
        else if ("DISCONNECT".equals(st)) set(null);
    }

    /** Jedinica se probudila posle dužeg stajanja: stara veza ne važi, nova će se javiti. */
    static void forget() { set(null); }

    private static void set(String mode) {
        String was = link;
        link = mode;
        if (was == null && mode != null) Wwc2Bt.askPhone();   // Bluetooth se gasi čim CarPlay krene: ime možda još nije pročitano
        if (mode == null ? was != null : !mode.equals(was)) tell();
    }

    static final String CARPLAY = "CarPlay", AUTO = "Android Auto";

    /** Koja projekcija radi; null ako nijedna, ili ako ZLINK nije rekao koja. */
    static String projection() {
        String l = link;
        return l == null ? null : l.startsWith("carplay") ? CARPLAY : l.startsWith("auto") ? AUTO : null;
    }

    /**
     * Stanje na kartici (ključ za prevod); {} je ime telefona. bt = telefon je povezan Bluetooth-om. „Povezan" se piše samo
     * uz CarPlay ili Android Auto: telefon koji je samo na Bluetooth-u još nije povezan sa onim što kartica otvara.
     */
    static String text(boolean bt) {
        boolean named = name(bt) != null;
        if (link != null) return named ? "{} · conectado" : "Celular conectado";
        if (bt) return named ? "{} · Bluetooth" : "Solo Bluetooth";
        return "Celular no conectado";
    }

    /** Ime telefona ili null. Uz vezu kablom bez Bluetooth-a ne važi: to može da bude i drugi telefon. */
    static String name(boolean bt) {
        String l = link;
        return bt || l != null && !l.endsWith("_wired") ? Wwc2Bt.phone : null;
    }
}
