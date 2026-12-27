package com.stradaos.launcher;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.Resources;
import android.os.SystemClock;
import android.provider.Settings;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * „Bez pitanja koji launcher": za ekrane koji pri svakom paljenju ponovo pitaju, iako je izabrano „Uvek".
 *
 * Android čuva „Uvek" zajedno sa spiskom launchera koji su tada postojali i briše izbor čim se na spisku pojavi novi.
 * Firmver nekih jedinica to izazove pri svakom paljenju, a obična aplikacija izbor ne može sama da vrati. Zato se ovde
 * uklanja razlog za pitanje: StradaOS ugasi svoj HOME (alias `Home` u manifestu), ostane samo fabrički launcher, pa
 * Android nema šta da pita. StradaOS se onda otvara preko njega: BootReceiver pri paljenju, NotifArt na tasteru Početak.
 * Fabrički launcher se ne menja; opcija se gasi istim prekidačem.
 *
 * Android stanje komponente čuva u istoj datoteci kao „Uvek", pa se može izgubiti zajedno sa njim (ili posle ponovne
 * instalacije i vraćanja kopije podešavanja). Zato je izbor zapisan i u podešavanjima ({@link #wanted}), a {@link #heal}
 * pri svakom pokretanju vraća stanje na izabrano.
 */
final class NoAsk {
    private NoAsk() { }

    private static final String ALIAS = "com.stradaos.launcher.Home";
    /** P_BOOT i P_GUARD pamte kako je bilo pre uključivanja; dok P_BOOT postoji, opcija je izabrana. */
    private static final String P_BOOT = "noask_boot", P_GUARD = "noask_guard", P_LOG = "home_log";
    /** Izbor „Uvek" je bar jednom važio: ako posle ne važi, Android ga je zaboravio. */
    static final String P_WAS = "home_was";
    /** Od uključivanja opcije: koliko je bilo paljenja i pitanja. Prefiks home_log ih izuzima iz kopije podešavanja. */
    private static final String P_BOOTS = "home_log_boots", P_BOOT_ID = "home_log_boot_id", P_BOOT_AT = "home_log_boot_at", P_ASKS = "home_log_asks";
    /** Pristupačnost je radila; ako je na sledećem paljenju nema na Android-ovom spisku, ugasila ju je jedinica. */
    private static final String P_ACC = "home_log_acc", P_ACC_OFF = "home_log_acc_off";

    private static ComponentName alias(Context c) { return new ComponentName(c, ALIAS); }

    private static Intent home() { return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME); }

    /** true dok StradaOS nije među launcherima (u manifestu je alias ugašen, pa to važi i za neodređeno stanje). */
    static boolean on(Context c) {
        try {
            return c.getPackageManager().getComponentEnabledSetting(alias(c)) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED;
        } catch (Throwable e) { return false; }
    }

    /** Opcija je izabrana, bez obzira na to da li je jedinica sačuvala stanje. */
    static boolean wanted(Context c) { return c.getSharedPreferences("launcher", 0).contains(P_BOOT); }

    private static void state(Context c, boolean home) {
        c.getPackageManager().setComponentEnabledSetting(alias(c), home ? PackageManager.COMPONENT_ENABLED_STATE_ENABLED
            : PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
    }

    private static void forgetAlways(Context c) {
        try { c.getPackageManager().clearPackagePreferredActivities(c.getPackageName()); } catch (Throwable ignored) { }
    }

    /**
     * {@link FakeHome} sme da bude uključen samo dok traje izbor (Main.makeDefaultHome). Na jedinici iz W204 je ostao
     * uključen i zapamćen kao „Uvek", pa je Početak otvarao praznu stranicu, zatim fabrički meni, pa tek onda StradaOS.
     * Izbor se briše samo ako pokazuje baš na nju.
     */
    private static void dropFake(Context c) {
        try {
            PackageManager pm = c.getPackageManager();
            ComponentName fake = new ComponentName(c, FakeHome.class);
            if (pm.getComponentEnabledSetting(fake) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return;
            boolean chosen = current(c).equals(name(fake.getPackageName(), fake.getClassName()));
            pm.setComponentEnabledSetting(fake, PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
            if (chosen) forgetAlways(c);
            note(c, "uklonjena prazna početna stranica", true);
        } catch (Throwable e) { Guard.log("NoAsk: " + e); }
    }

    /**
     * Prvo što radi svako pokretanje (Main, NotifArt, BootReceiver): stanje aliasa vraća na ono što je izabrano. Bez
     * drugog launchera StradaOS uvek ostaje na spisku, da ekran ne bi ostao bez početnog.
     */
    static synchronized void heal(Context c) {
        dropFake(c);
        NotifArt.restore(c);
        try {
            int st = c.getPackageManager().getComponentEnabledSetting(alias(c));
            if (st == PackageManager.COMPONENT_ENABLED_STATE_DISABLED) return;
            if (!wanted(c) || NotifArt.otherHomes(c).isEmpty()) {
                if (st == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT) state(c, true);
                return;
            }
            note(c, "izgubljeno stanje opcije", true);
            forgetAlways(c);
            state(c, false);
            note(c, "opcija vraćena");
        } catch (Throwable e) { Guard.log("NoAsk: " + e); }
    }

    /** Posle vraćanja kopije podešavanja: opcija ostaje ako je bila uključena ovde ili u kopiji. */
    static void restored(Context c, boolean was) {
        if (was && !wanted(c)) remember(c);
        heal(c);
        NotifArt.refresh();
    }

    /** Upis je odmah na disku (commit): jedinica ume da ostane bez struje čim se ugasi kontakt. */
    private static void remember(Context c) {
        SharedPreferences p = c.getSharedPreferences("launcher", 0);
        SharedPreferences.Editor e = p.edit();
        if (!p.contains(P_BOOT)) e.putBoolean(P_BOOT, p.getBoolean("boot_open", false)).putBoolean(P_GUARD, p.getBoolean("home_guard", false));
        e.putBoolean("boot_open", true).putBoolean("home_guard", true).commit();
    }

    /** Fabrički meni ima ko da skloni: pristupačnost, ili HomeWatch na Androidu 5 do 8.1. */
    static boolean guarded() { return NotifArt.running || HomeWatch.supported(); }

    static void accessOn(Context c) {
        SharedPreferences p = c.getSharedPreferences("launcher", 0);
        if (!p.getBoolean(P_ACC, false)) p.edit().putBoolean(P_ACC, true).apply();
    }

    /** Pri paljenju: beleži da je jedinica ugasila pristupačnost, da se to na slici ekrana razlikuje od „nije pokrenuta". */
    static void accessAtBoot(Context c) {
        SharedPreferences p = c.getSharedPreferences("launcher", 0);
        if (NotifArt.running || !p.getBoolean(P_ACC, false) || NotifArt.enabled(c)) return;
        p.edit().putBoolean(P_ACC, false).putInt(P_ACC_OFF, p.getInt(P_ACC_OFF, 0) + 1).commit();
        note(c, "pristupačnost ugašena pri paljenju", true);
    }

    /** StradaOS se zaista sam otvara preko fabričkog launchera: bez čuvara ili „otvori pri paljenju" ostaje fabrički. */
    static boolean opens(Context c) {
        return on(c) && guarded() && c.getSharedPreferences("launcher", 0).getBoolean("boot_open", false);
    }

    /**
     * Kraj paljenja, dok je opcija uključena. Bez ovog broja prazan dnevnik ne govori da li je bilo mirno ili jedinica od
     * uključivanja nije ni paljena. Signal stiže i posle spavanja, pa se od Androida 7 broji samo novo podizanje sistema.
     */
    static void booted(Context c) {
        if (!on(c)) return;
        try {
            SharedPreferences p = c.getSharedPreferences("launcher", 0);
            int id = Settings.Global.getInt(c.getContentResolver(), "boot_count", -1);
            if (id >= 0 && id == p.getInt(P_BOOT_ID, -1)) return;
            p.edit().putInt(P_BOOT_ID, id).putInt(P_BOOTS, p.getInt(P_BOOTS, 0) + 1).putString(P_BOOT_AT, now()).commit();
        } catch (Throwable ignored) { }
    }

    private static String now() { return new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date()); }

    /** Sa ili bez StradaOS-a među launcherima. Pri gašenju opcije vraća „otvori pri paljenju" i „vrati se" kako su bili. */
    static boolean set(Context c, boolean on) {
        if (on == on(c) && on == wanted(c)) return true;
        try {
            if (on) forgetAlways(c);
            state(c, !on);
        } catch (Throwable e) { return false; }
        if (on) {
            remember(c);
            c.getSharedPreferences("launcher", 0).edit().remove(P_BOOTS).remove(P_BOOT_AT).remove(P_ASKS).commit();
        } else {
            SharedPreferences p = c.getSharedPreferences("launcher", 0);
            SharedPreferences.Editor e = p.edit();
            if (p.contains(P_BOOT)) e.putBoolean("boot_open", p.getBoolean(P_BOOT, false)).putBoolean("home_guard", p.getBoolean(P_GUARD, false));
            e.remove(P_BOOT).remove(P_GUARD).remove(P_WAS).commit();
        }
        NotifArt.refresh();
        note(c, on ? "StradaOS nije launcher" : "StradaOS je launcher");
        return true;
    }

    /** Alias se gasi i pri „Isključi StradaOS" (Main je tada ugašen, a launcher koji ne radi ne sme da ostane na spisku). */
    static void disableAlias(Context c) {
        try { state(c, false); } catch (Throwable ignored) { }
    }

    /**
     * Instalirani launcheri koji nisu fabrički (npr. redovna verzija StradaOS-a pored probne): dok ih ima, ostaju bar dva
     * launchera i Android i dalje pita. {paket, naziv}
     */
    static List<String[]> extra(Context c) {
        List<String[]> out = new ArrayList<String[]>();
        try {
            PackageManager pm = c.getPackageManager();
            for (ResolveInfo r : pm.queryIntentActivities(home(), 0)) {
                String p = r.activityInfo.packageName;
                if (p.equals(c.getPackageName()) || (r.activityInfo.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM) != 0) continue;
                out.add(new String[]{p, String.valueOf(r.loadLabel(pm))});
            }
        } catch (Throwable ignored) { }
        return out;
    }

    /** Naslov Android-ovog pitanja „koji launcher": da se ne zameni sa pitanjem za neku drugu radnju. */
    static boolean isQuestion(Context c, CharSequence title) {
        String t = title == null ? "" : title.toString().trim();
        if (t.length() == 0) return current(c).contains("ResolverActivity");
        for (String n : new String[]{"whichHomeApplication", "whichHomeApplicationNamed"}) {
            try {
                int id = Resources.getSystem().getIdentifier(n, "string", "android");
                String s = id == 0 ? "" : Resources.getSystem().getString(id);
                int k = s.indexOf("%1$s");
                if (k < 0 ? s.length() > 0 && t.equals(s) : t.startsWith(s.substring(0, k)) && t.endsWith(s.substring(k + 4))) return true;
            } catch (Throwable ignored) { }
        }
        return false;
    }

    // ───── dnevnik launchera: jedini način da se na ekranu bez adb-a vidi šta Android-u obriše izbor „Uvek" ─────

    private static String name(String pkg, String cls) {
        return pkg + "/" + (cls.startsWith(pkg) ? cls.substring(pkg.length()) : cls);
    }

    private static List<String> candidates(Context c, int flags) {
        List<String> out = new ArrayList<String>();
        try {
            for (ResolveInfo r : c.getPackageManager().queryIntentActivities(home(), flags))
                out.add(name(r.activityInfo.packageName, r.activityInfo.name) + (r.priority != 0 ? " (p" + r.priority + ")" : ""));
        } catch (Throwable ignored) { }
        Collections.sort(out);
        return out;
    }

    /** Šta se trenutno otvara na Početak; ResolverActivity znači da Android pita. */
    private static String current(Context c) {
        try {
            ResolveInfo r = c.getPackageManager().resolveActivity(home(), PackageManager.MATCH_DEFAULT_ONLY);
            return r == null || r.activityInfo == null ? "ništa" : name(r.activityInfo.packageName, r.activityInfo.name);
        } catch (Throwable e) { return String.valueOf(e); }
    }

    /** Upisuje stanje samo ako se od poslednjeg upisa promenilo; čuva poslednjih 16. */
    static void note(Context c, String when) { note(c, when, false); }

    /** Android je pitao: upisuje se svaki put, sa naslovom prozora, da se vidi koje je pitanje i ko je bio na spisku. */
    static void noteAsked(Context c, CharSequence title) {
        SharedPreferences p = c.getSharedPreferences("launcher", 0);
        boolean home = isQuestion(c, title);
        if (on(c) && home) p.edit().putInt(P_ASKS, p.getInt(P_ASKS, 0) + 1).apply();
        note(c, (home ? "PITANJE „" : "pitanje za nešto drugo „") + (title == null ? "" : title) + "“", true);
    }

    private static synchronized void note(Context c, String when, boolean always) {
        try {
            SharedPreferences p = c.getSharedPreferences("launcher", 0);
            String state = "otvara " + current(c) + " · launcheri " + candidates(c, 0);
            String log = p.getString(P_LOG, "");
            int nl = log.lastIndexOf('\n');
            String last = nl < 0 ? log : log.substring(nl + 1);
            if (!always && last.endsWith(state)) return;
            String line = now() + " · " + SystemClock.elapsedRealtime() / 1000 + " s od paljenja · " + when + " · " + state;
            String[] old = log.length() == 0 ? new String[0] : log.split("\n");
            StringBuilder b = new StringBuilder();
            for (int i = Math.max(0, old.length - 15); i < old.length; i++) b.append(old[i]).append('\n');
            p.edit().putString(P_LOG, b.append(line).toString()).apply();
        } catch (Throwable ignored) { }
    }

    /** Za dijagnostiku: svi launcheri (i ugašeni), zapamćeni izbori „Uvek" i dnevnik promena. */
    static String report(Context c) {
        StringBuilder b = new StringBuilder("Launcheri\n");
        SharedPreferences p = c.getSharedPreferences("launcher", 0);
        int st = -1;
        try { st = c.getPackageManager().getComponentEnabledSetting(alias(c)); } catch (Throwable ignored) { }
        b.append("  bez pitanja: ").append(on(c) ? "uključeno" : "isključeno").append(" · izabrano: ").append(wanted(c) ? "da" : "ne").append(" · stanje ").append(st).append('\n');
        if (on(c)) b.append("  od uključivanja: paljenja ").append(p.getInt(P_BOOTS, 0)).append(p.contains(P_BOOT_AT) ? " (poslednje " + p.getString(P_BOOT_AT, "") + ")" : "")
            .append(" · pitanja ").append(p.getInt(P_ASKS, 0)).append('\n');
        b.append("  pristupačnost: ").append(NotifArt.running ? "radi" : NotifArt.enabled(c) ? "uključena, a sistem je nije pokrenuo" : "ISKLJUČENA")
            .append(" · jedinica ju je ugasila ").append(p.getInt(P_ACC_OFF, 0)).append(" puta\n");
        b.append("  bez pristupačnosti: ").append(HomeWatch.supported() ? "StradaOS prati ekran, vraćen " + HomeWatch.count + " puta" : "ne može na ovom Androidu")
            .append(" · pristup obaveštenjima: ").append(android.os.Build.VERSION.SDK_INT < 21 || !Modern.notificationAccess(c) ? "ne" : MediaListener.connected ? "da, radi" : "da, a sistem ga nije pokrenuo").append('\n');
        b.append("  paljenje: ").append(BootReceiver.report(c)).append(" · otvori pri paljenju: ").append(p.getBoolean("boot_open", false) ? "da" : "ne")
            .append(" · vrati se na Početak: ").append(p.getBoolean("home_guard", false) ? "da" : "ne").append('\n');
        b.append("  otvara se: ").append(current(c)).append(on(c) ? " · StradaOS namerno nije launcher" : "").append('\n');
        b.append("  uključeni: ").append(candidates(c, 0)).append('\n');
        b.append("  svi, i ugašeni: ").append(candidates(c, PackageManager.GET_DISABLED_COMPONENTS)).append('\n');
        try {
            List<IntentFilter> f = new ArrayList<IntentFilter>();
            List<ComponentName> a = new ArrayList<ComponentName>();
            c.getPackageManager().getPreferredActivities(f, a, null);
            for (int i = 0; i < f.size() && i < a.size(); i++)
                if (f.get(i).hasCategory(Intent.CATEGORY_HOME)) b.append("  „Uvek“: ").append(a.get(i).flattenToShortString()).append('\n');
        } catch (Throwable e) { b.append("  „Uvek“: ").append(e).append('\n'); }
        String log = p.getString(P_LOG, "");
        if (log.length() > 0) {
            b.append("  promene, najnovije prvo:\n");   // na slici ekrana se vidi samo početak
            String[] l = log.split("\n");
            for (int i = l.length - 1; i >= 0; i--) b.append("    ").append(l[i]).append('\n');
        }
        return b.toString();
    }
}
