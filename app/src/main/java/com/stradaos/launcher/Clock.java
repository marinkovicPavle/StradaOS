package com.stradaos.launcher;

import android.content.Context;

import java.util.Calendar;
import java.util.Date;

/**
 * Datum i vreme i kad ih je jedinica dobila od GPS-a sa starom greškom.
 *
 * GPS broji nedelje samo do 1024, pa počne iz početka. Stariji čip posle toga javlja datum 1024 nedelje (oko 19,6 godina)
 * unazad: 1. 1. 2027. je na jedinici u W204 pisalo petak, 18. maj 2007. Dan u nedelji i sat na ekranu su pri tome tačni:
 * pročitano je 17:13 po letnjem vremenu dok je stvarno bilo 17:13 po zimskom. Zato se dodaju dani, a sat ostaje kakav jeste.
 *
 * Ovde se sat jedinice ne menja, samo se za prikaz i brojanje doda ono što fali. Dodaje se jedino ako rezultat pada
 * blizu poslednjeg tačnog datuma; svaki drugi pogrešan datum (1970. odmah posle paljenja) ostaje nepoznat.
 */
final class Clock {
    private Clock() { }

    private static final long DAY = 86400000L;
    private static final int ROLL_DAYS = 1024 * 7;
    /** 1. 1. 2026: raniji datum sigurno nije tačan. 29. 12. 2026: od kog se traži dok se tačan još nije video. */
    private static final long OK = 1767225600000L, FIRST = 1798502400000L;

    private static long good, saved;

    /** Tačno vreme za dato vreme jedinice, ili -1 ako se ne zna. */
    static synchronized long fix(Context c, long t) {
        if (good == 0) good = saved = c.getSharedPreferences("clock", 0).getLong("good", FIRST);
        if (t < OK) {
            Calendar x = Calendar.getInstance();
            x.setTimeInMillis(t);
            x.add(Calendar.DAY_OF_YEAR, ROLL_DAYS);   // isti sat na ekranu, i preko letnjeg vremena
            t = x.getTimeInMillis();
            if (t < good - 2 * DAY || t > good + 400 * DAY) return -1;
        }
        good = t;
        if (Math.abs(t - saved) > DAY / 2) { saved = t; c.getSharedPreferences("clock", 0).edit().putLong("good", t).apply(); }
        return t;
    }

    /** Ispravljen kalendar; null ako se datum ne zna. */
    static Calendar fix(Context c, Calendar cal) {
        long t = fix(c, cal.getTimeInMillis());
        if (t < 0) return null;
        Calendar r = (Calendar) cal.clone();
        r.setTimeInMillis(t);
        return r;
    }

    /** Sada, za prikaz; ako se tačan datum ne zna, ono što jedinica kaže. */
    static Calendar cal(Context c) {
        Calendar now = Calendar.getInstance(), r = fix(c, now);
        return r != null ? r : now;
    }

    static Date date(Context c) { return cal(c).getTime(); }

    static String report(Context c) {
        long now = System.currentTimeMillis(), t = fix(c, now);
        return t == now ? "tačan" : t < 0 ? "pogrešan datum, ne zna se tačan" : "GPS greška, ispravljeno na " + String.format(java.util.Locale.US, "%tF %<tR", t);
    }
}
