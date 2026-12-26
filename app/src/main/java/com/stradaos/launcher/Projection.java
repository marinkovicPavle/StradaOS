package com.stradaos.launcher;

import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

/**
 * 2.30 (#50): apps de Android Auto / CarPlay con una notificación activa (ZLink, AutoKit, Open Headunit…), que llena
 * MediaListener. Va en una clase aparte y simple porque MediaListener extiende NotificationListenerService, que no existe
 * en Android 4.1 y 4.2: tocarla desde ahí cierra la app.
 */
final class Projection {
    private Projection() { }

    /** Todas las apps de proyección con notificación (para el diagnóstico). */
    static final Set<String> any = Collections.synchronizedSet(new HashSet<String>());
    /** Las mismas, solo con notificación multimedia (están reproduciendo algo del celular). Es la que usa ▶. */
    static final Set<String> media = Collections.synchronizedSet(new HashSet<String>());

    static boolean isProjection(String pkg) {
        if (pkg == null) return false;
        String p = pkg.toLowerCase(java.util.Locale.US);
        if (p.equals(Main.PKG_HUR) || p.equals("gb.xxy.hr")) return true;
        for (String k : new String[]{"zlink", "carlink", "autokit", "carplay", "phonemirror", "speedplay", "tlink.", "androidauto", "android.projection"})
            if (p.contains(k)) return true;
        return false;
    }

    static void clear() { any.clear(); media.clear(); notes.clear(); }

    private static final String P_OPEN = "proj_open";

    /**
     * StradaOS je otvorio CarPlay / Android Auto. Važi dok se StradaOS ponovo ne pojavi na ekranu. Upisuje se u
     * podešavanja jer Android može da ugasi proces dok jedinica spava. Ne traži pristup obaveštenjima, za razliku od media.
     */
    static void launched(android.content.Context c, android.content.Intent i) {
        try {
            String p = i == null ? null : i.getComponent() != null ? i.getComponent().getPackageName() : i.getPackage();
            if (isProjection(p)) c.getSharedPreferences("launcher", 0).edit().putBoolean(P_OPEN, true).apply();
        } catch (Throwable ignored) { }
    }

    /** StradaOS je ponovo na ekranu. */
    static void closed(android.content.Context c) {
        android.content.SharedPreferences p = c.getSharedPreferences("launcher", 0);
        if (p.contains(P_OPEN)) p.edit().remove(P_OPEN).apply();
    }

    /** CarPlay / Android Auto svira ili je poslednje otvoren: posle buđenja jedinice ne diraju se ni ekran ni zvuk. */
    static boolean inUse(android.content.Context c) {
        return !media.isEmpty() || c.getSharedPreferences("launcher", 0).getBoolean(P_OPEN, false);
    }

    // ── 2.54: qué dicen esas apps (solo para el diagnóstico: con esto se sabe si la canción viene por ahí) ──

    /** Última notificación de cada app de proyección: título, texto y subtexto. */
    private static final java.util.Map<String, String> notes = Collections.synchronizedMap(new java.util.TreeMap<String, String>());
    /** Último aviso (broadcast) de cada una, con todos sus datos. */
    private static final java.util.Map<String, String> casts = Collections.synchronizedMap(new java.util.TreeMap<String, String>());

    static void note(String pkg, android.app.Notification n) {
        StringBuilder b = new StringBuilder();
        try {
            if (android.os.Build.VERSION.SDK_INT >= 19 && n.extras != null)
                for (String k : new String[]{"android.title", "android.text", "android.subText", "android.infoText", "android.bigText"}) {
                    CharSequence v = n.extras.getCharSequence(k);
                    if (v != null && v.length() > 0) b.append(b.length() > 0 ? " | " : "").append(k.substring(8)).append("=").append(cut(v.toString()));
                }
            if (n.tickerText != null && n.tickerText.length() > 0) b.append(b.length() > 0 ? " | " : "").append("ticker=").append(cut(n.tickerText.toString()));
            if (n.largeIcon != null) b.append(b.length() > 0 ? " | " : "").append("imagen ").append(n.largeIcon.getWidth()).append("x").append(n.largeIcon.getHeight());
        } catch (Throwable ignored) { }
        notes.put(pkg, b.length() == 0 ? "(sin textos)" : b.toString());
    }

    static void cast(String action, android.os.Bundle x) {
        StringBuilder b = new StringBuilder(new java.text.SimpleDateFormat("HH:mm:ss", java.util.Locale.US).format(new java.util.Date()));
        try {
            if (x != null) for (String k : new java.util.TreeSet<String>(x.keySet())) {
                if (b.length() > 600) { b.append(" …"); break; }
                b.append(" · ").append(k).append("=").append(cut(String.valueOf(x.get(k))));
            }
        } catch (Throwable e) { b.append(" · ").append(e.getClass().getSimpleName()); }
        casts.put(action, b.toString());
    }

    private static String cut(String s) {
        s = s.replace('\n', ' ');
        return s.length() > 90 ? s.substring(0, 90) + "…" : s;
    }

    private static void list(StringBuilder b, String head, java.util.Map<String, String> m) {
        synchronized (m) {
            b.append(head);
            if (m.isEmpty()) { b.append("ninguno"); return; }
            b.append(m.size());
            for (java.util.Map.Entry<String, String> e : m.entrySet()) b.append("\n  ").append(e.getKey()).append(": ").append(e.getValue());
        }
    }

    /** Lo que se vio, para el diagnóstico del reproductor. */
    static String report() {
        StringBuilder b = new StringBuilder();
        list(b, "Textos de sus notificaciones: ", notes);
        list(b, "\nAvisos de Z-Link / NowaLink: ", casts);
        return b.toString();
    }

    static String describe(Set<String> s) {
        synchronized (s) { return s.isEmpty() ? "ninguna" : s.toString(); }
    }
}
