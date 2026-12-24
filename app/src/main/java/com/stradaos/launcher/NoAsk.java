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
 * Fabrički launcher se ne menja; opcija se gasi istim prekidačem. Stanje je sama komponenta, ne podešavanje.
 */
final class NoAsk {
    private NoAsk() { }

    private static final String ALIAS = "com.stradaos.launcher.Home";
    private static final String P_BOOT = "noask_boot", P_GUARD = "noask_guard", P_LOG = "home_log";
    /** Izbor „Uvek" je bar jednom važio: ako posle ne važi, Android ga je zaboravio. */
    static final String P_WAS = "home_was";

    private static ComponentName alias(Context c) { return new ComponentName(c, ALIAS); }

    private static Intent home() { return new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME); }

    /** true dok StradaOS nije među launcherima. */
    static boolean on(Context c) {
        try {
            return c.getPackageManager().getComponentEnabledSetting(alias(c)) == PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
        } catch (Throwable e) { return false; }
    }

    /** Sa ili bez StradaOS-a među launcherima. Pri gašenju opcije vraća „otvori pri paljenju" i „vrati se" kako su bili. */
    static boolean set(Context c, boolean on) {
        if (on == on(c)) return true;
        SharedPreferences p = c.getSharedPreferences("launcher", 0);
        PackageManager pm = c.getPackageManager();
        try {
            if (on) { try { pm.clearPackagePreferredActivities(c.getPackageName()); } catch (Throwable ignored) { } }
            pm.setComponentEnabledSetting(alias(c), on ? PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                : PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP);
        } catch (Throwable e) { return false; }
        SharedPreferences.Editor e = p.edit();
        if (on) {
            e.putBoolean(P_BOOT, p.getBoolean("boot_open", false)).putBoolean(P_GUARD, p.getBoolean("home_guard", false))
                .putBoolean("boot_open", true).putBoolean("home_guard", true);
        } else {
            e.putBoolean("boot_open", p.getBoolean(P_BOOT, false)).putBoolean("home_guard", p.getBoolean(P_GUARD, false))
                .remove(P_BOOT).remove(P_GUARD).remove(P_WAS);
        }
        e.apply();
        NotifArt.refresh();
        note(c, on ? "StradaOS nije launcher" : "StradaOS je launcher");
        return true;
    }

    /** Alias se gasi i pri „Isključi StradaOS" (Main je tada ugašen, a launcher koji ne radi ne sme da ostane na spisku). */
    static void disableAlias(Context c) {
        try {
            c.getPackageManager().setComponentEnabledSetting(alias(c), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP);
        } catch (Throwable ignored) { }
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
    static void noteAsked(Context c, CharSequence title) { note(c, "PITANJE „" + (title == null ? "" : title) + "“", true); }

    private static synchronized void note(Context c, String when, boolean always) {
        try {
            SharedPreferences p = c.getSharedPreferences("launcher", 0);
            String state = "otvara " + current(c) + " · launcheri " + candidates(c, 0);
            String log = p.getString(P_LOG, "");
            int nl = log.lastIndexOf('\n');
            String last = nl < 0 ? log : log.substring(nl + 1);
            if (!always && last.endsWith(state)) return;
            String line = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(new Date())
                + " · " + SystemClock.elapsedRealtime() / 1000 + " s od paljenja · " + when + " · " + state;
            String[] old = log.length() == 0 ? new String[0] : log.split("\n");
            StringBuilder b = new StringBuilder();
            for (int i = Math.max(0, old.length - 15); i < old.length; i++) b.append(old[i]).append('\n');
            p.edit().putString(P_LOG, b.append(line).toString()).apply();
        } catch (Throwable ignored) { }
    }

    /** Za dijagnostiku: svi launcheri (i ugašeni), zapamćeni izbori „Uvek" i dnevnik promena. */
    static String report(Context c) {
        StringBuilder b = new StringBuilder("Launcheri\n");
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
        String log = c.getSharedPreferences("launcher", 0).getString(P_LOG, "");
        if (log.length() > 0) b.append("  promene:\n    ").append(log.replace("\n", "\n    ")).append('\n');
        return b.toString();
    }
}
