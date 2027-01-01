package com.stradaos.launcher;

import android.accessibilityservice.AccessibilityService;
import android.app.Notification;
import android.graphics.Bitmap;
import android.os.Parcelable;
import android.view.View;
import android.view.ViewGroup;
import android.view.accessibility.AccessibilityEvent;
import android.widget.FrameLayout;
import android.widget.RemoteViews;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * Lee SOLO la notificación de Open Headunit (pista + carátula de Android Auto).
 * Hay que activarlo una vez en Ajustes → Accesibilidad → "Carátula de Android Auto".
 */
public class NotifArt extends AccessibilityService {

    public interface Listener {
        void onAaNotification(Bitmap art, List<String> texts);
        /** Pritisnut je Početak dok StradaOS nije launcher (NoAsk): zatvori ono što je otvoreno preko početnog ekrana. */
        void onHome();
    }

    static Listener listener;
    static Bitmap lastArt;
    static List<String> lastTexts = new ArrayList<String>();
    static long lastAt;
    static boolean running;

    /*
     * Pista leída de la notificación multimedia de Open Headunit: título, artista, «mm:ss / mm:ss» y el botón
     * del medio («Pausa» = sonando). Sirve cuando el celular de Android Auto NO está emparejado por Bluetooth:
     * ahí la notificación es la única fuente de la canción.
     */
    static String lastTitle, lastArtist;
    static long lastPosMs = -1, lastDurMs = -1;
    static Boolean lastPlaying;

    private static final java.util.regex.Pattern PROGRESS =
            java.util.regex.Pattern.compile("^(\\d{1,3}):(\\d{2})(?:\\s*/\\s*(\\d{1,3}):(\\d{2}))?$");
    private static final java.util.regex.Pattern PROGRESS_FULL =
            java.util.regex.Pattern.compile("^\\d{1,3}:\\d{2}\\s*/\\s*\\d{1,3}:\\d{2}$");
    // Textos del botón del medio en los idiomas de Open Headunit.
    private static final String[] PAUSE = {"pause", "pausa", "pausar", "pauze", "pauza", "pauză", "пауза", "pozastavit",
            "szünet", "jeda", "duraklat", "tạm dừng", "暫停", "暂停", "一時停止", "일시중지", "إيقاف مؤقت", "रोकें",
            "หยุดชั่วคราว", "პაუზა"};
    private static final String[] PLAY = {"play", "reproducir", "wiedergabe", "lecture", "riproduci", "afspelen",
            "odtwórz", "reproduzir", "redare", "воспроизвести", "відтворити", "přehrát", "lejátszás", "putar", "oynat",
            "phát", "播放", "再生", "재생", "تشغيل", "चलाएं", "เล่น", "დაკვრა"};

    /** Lo que se saca de los textos de la notificación. */
    private static class Parsed {
        String title, sub;
        final List<String> others = new ArrayList<String>();
        final List<String> buttons = new ArrayList<String>();
    }

    @Override
    protected void onServiceConnected() {
        running = true;
        self = this;
        NoAsk.accessOn(this);
        getSharedPreferences("launcher", 0).edit().putBoolean(P_KEEP, true).apply();
        NoAsk.heal(this);   // pre otvaranja: jedinica je možda pri paljenju zaboravila da StradaOS nije launcher
        applyGuard();
        Wwc2.start(this);   // ovaj servis drži proces živim i kad je preko StradaOS-a otvorena druga aplikacija
        Doors.refresh(this);   // Wwc2 je možda već pokrenuo Main, a obaveštenje o vratima crta tek ovaj servis
        Climate.refresh(this);
        // Bez StradaOS-a među launcherima („Bez pitanja koji launcher"): Android pokreće ovaj servis pre nego što javi
        // kraj paljenja, pa se StradaOS otvara odmah, umesto da fabrički meni stoji dok ne stigne BOOT_COMPLETED.
        openAtBoot(this);
    }

    /** Prvi od servisa koje pokreće sam sistem (ovaj ili MediaListener) otvara StradaOS, jednom po paljenju. */
    static void openAtBoot(android.content.Context c) {
        if (bootOpened || !NoAsk.on(c) || !guardOn(c) || listener != null || android.os.SystemClock.elapsedRealtime() >= 180000) return;
        bootOpened = true;
        openMain(c);
    }

    /** StradaOS je već otvoren pri ovom paljenju: BootReceiver ne treba ponovo da ga dovodi napred. */
    static volatile boolean bootOpened;

    private static void openMain(android.content.Context c) {
        try {
            c.startActivity(new android.content.Intent(c, Main.class)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK | android.content.Intent.FLAG_ACTIVITY_REORDER_TO_FRONT));
        } catch (Throwable ignored) { }
    }

    // ───── 2.47: «Volver a StradaOS si aparece el menú de fábrica» (pantallas que no respetan el launcher elegido) ─────
    private static NotifArt self;
    /** Servis dok je uključen, za prozor preko drugih aplikacija bez posebne dozvole (Doors). */
    static android.accessibilityservice.AccessibilityService service() { return self; }
    /** true mientras el usuario abrió el launcher de fábrica desde StradaOS (Salir de StradaOS): no se le saca de ahí. */
    static volatile boolean factoryAllowed;
    static volatile long guardAt;
    static volatile int guardCount;
    /** «paquete/actividad» de las otras pantallas de inicio; solo esas ventanas cuentan (no sus otras pantallas ni ventanitas). */
    static volatile java.util.HashSet<String> homes = new java.util.HashSet<String>();

    /** StradaOS abre otra app: si es el launcher de fábrica (Salir de StradaOS, el cajón de apps), se deja ahí. */
    static void noteLaunch(android.content.Context c, android.content.Intent i) {
        if (i == null) return;
        if (homes.isEmpty() && !running && HomeWatch.supported() && guardOn(c)) homes = otherHomes(c);
        if (homes.isEmpty()) return;
        try {
            String p = i.getComponent() != null ? i.getComponent().getPackageName() : i.getPackage();
            if (p == null && i.getCategories() != null && i.getCategories().contains(android.content.Intent.CATEGORY_HOME)) { factoryAllowed = true; return; }
            if (p != null) for (String h : homes) if (h.startsWith(p + "/")) { factoryAllowed = true; return; }
        } catch (Throwable ignored) { }
    }

    static boolean guardOn(android.content.Context c) {
        return !Canal.PLAY && c.getSharedPreferences("launcher", 0).getBoolean("home_guard", false);
    }

    /** Vuelve a leer el ajuste: con la vuelta activa escucha también las ventanas que se abren (de todas las apps). */
    static void refresh() {
        NotifArt s = self;
        if (s != null && running) s.applyGuard();
    }

    private void applyGuard() {
        try {
            android.accessibilityservice.AccessibilityServiceInfo info = getServiceInfo();
            if (info == null) return;
            boolean on = guardOn(this);
            if (on) {
                info.eventTypes = AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED | AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED;
                homes = otherHomes(this);
                // Android 8 (i još neki) pakete samo dodaje na one iz accessibility_service.xml: sa null bi ostao jedino Open
                // Headunit i fabrički meni se nikad ne bi video. Zato se navode redom: on, StradaOS i svi drugi launcheri.
                java.util.HashSet<String> pk = new java.util.HashSet<String>();
                pk.add("com.andrerinas.headunitrevived");
                pk.add(getPackageName());
                for (String h : homes) pk.add(h.substring(0, h.indexOf('/')));
                pk.add("android");   // Android-ovo pitanje koji launcher (ResolverActivity)
                info.packageNames = pk.toArray(new String[0]);
                info.notificationTimeout = 0;   // bez čekanja od 200 ms: fabrički meni se vidi kraće
            } else {
                info.notificationTimeout = 200;
                info.eventTypes = AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED;
                info.packageNames = new String[]{"com.andrerinas.headunitrevived"};
            }
            setServiceInfo(info);
        } catch (Throwable ignored) { }
    }

    /** Actividades («paquete/clase») de las otras pantallas de inicio (el launcher de fábrica). */
    static java.util.HashSet<String> otherHomes(android.content.Context c) {
        java.util.HashSet<String> out = new java.util.HashSet<String>();
        try {
            android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME);
            for (android.content.pm.ResolveInfo r : c.getPackageManager().queryIntentActivities(i, 0)) {
                String p = r.activityInfo.packageName, n = r.activityInfo.name;
                if (c.getPackageName().equals(p) || p.startsWith("com.stradaos.") || n.endsWith("FallbackHome")
                        || "com.android.provision".equals(p) || "com.android.settings".equals(p) || r.priority < 0) continue;
                out.add(p + "/" + n);
                if (r.activityInfo.targetActivity != null) out.add(p + "/" + r.activityInfo.targetActivity);
            }
            // fabrički launcher ume da se prijavi pod jednim imenom, a da na ekranu bude druga njegova strana (wwc2:
            // .entry.MainActivity i .ui.MainActivity); ta druga stoji u zapamćenom izboru
            java.util.List<android.content.IntentFilter> f = new ArrayList<android.content.IntentFilter>();
            java.util.List<android.content.ComponentName> a = new ArrayList<android.content.ComponentName>();
            c.getPackageManager().getPreferredActivities(f, a, null);
            for (int k = 0; k < f.size() && k < a.size(); k++) {
                if (!f.get(k).hasCategory(android.content.Intent.CATEGORY_HOME)) continue;
                for (String h : new ArrayList<String>(out)) if (h.startsWith(a.get(k).getPackageName() + "/")) out.add(a.get(k).getPackageName() + "/" + a.get(k).getClassName());
            }
        } catch (Throwable ignored) { }
        return out;
    }

    private void onWindow(AccessibilityEvent e) {
        String pkg = String.valueOf(e.getPackageName());
        if (getPackageName().equals(pkg)) { factoryAllowed = false; return; }
        boolean asks = "android".equals(pkg) && String.valueOf(e.getClassName()).endsWith(".ResolverActivity");
        if (asks) {
            CharSequence title = e.getText().isEmpty() ? null : e.getText().get(0);
            NoAsk.noteAsked(this, title);
            asks = NoAsk.on(this) && NoAsk.isQuestion(this, title);   // dok opcija nije uključena, na pitanje odgovara vozač
        }
        if (factoryAllowed && !asks || !asks && !homes.contains(pkg + "/" + e.getClassName()) || !guardOn(this)) return;
        back(this, pkg);
    }

    /** Fabrički meni je napred: vraća StradaOS. Zove ga i HomeWatch, dok ovaj servis ne radi. */
    static boolean back(android.content.Context c, String what) {
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - guardAt < 1500) return false;
        guardAt = now;
        guardCount++;
        // Posle tastera Početak Android 5 s zadržava aplikacije koje se same otvaraju; sopstveni zadatak ne zadržava
        if (android.os.Build.VERSION.SDK_INT < 21 || !Modern.ownTaskToFront(c)) openMain(c);
        if (listener != null && NoAsk.on(c)) listener.onHome();
        BtBridge.log("Inicio: apareció " + what + " y se volvió a StradaOS");
        return true;
    }

    /** Pristupačnost je na Android-ovom spisku uključenih; ako jeste a {@link #running} nije, sistem je još nije pokrenuo. */
    static boolean enabled(android.content.Context c) {
        try {
            String s = android.provider.Settings.Secure.getString(c.getContentResolver(), "enabled_accessibility_services");
            return s != null && s.contains(c.getPackageName() + "/");
        } catch (Throwable e) { return false; }
    }

    /** false = korisnik je sam isključio pristupačnost, pa se ne vraća. */
    private static final String P_KEEP = "home_log_acc_keep";

    /** Root na jedinici u W204 (su je klijent, odgovara mu sudaemon). Nije final zbog testova. */
    static String su = "/system/xbin/su";
    private static volatile boolean asking;

    /** StradaOS je uključen, a pristupačnost mu je ugašena i nije je ugasio korisnik. */
    private static boolean wanted(android.content.Context c) {
        return !running && !enabled(c) && c.getSharedPreferences("launcher", 0).getBoolean(P_KEEP, true)
            && c.getPackageManager().getComponentEnabledSetting(new android.content.ComponentName(c, Main.class))
                != android.content.pm.PackageManager.COMPONENT_ENABLED_STATE_DISABLED;
    }

    /** Spisak uključenih servisa sa StradaOS-om na kraju; ostali servisi na njemu se ne diraju. */
    private static String withMe(android.content.Context c) {
        String all = android.provider.Settings.Secure.getString(c.getContentResolver(), "enabled_accessibility_services");
        String me = new android.content.ComponentName(c, NotifArt.class).flattenToString();
        return all == null || all.length() == 0 || "null".equals(all) ? me : all + ":" + me;
    }

    /**
     * Jedinica pre spavanja prinudno zaustavi aplikacije, a Android zaustavljenoj obriše pristupačnost sa spiska
     * uključenih. StradaOS se vraća na spisak sam, sa dozvolom WRITE_SECURE_SETTINGS (daje se jednom preko adb-a), a na
     * jedinici koja je ne prihvata preko root-a. Bez dozvole i bez root-a ne radi ništa.
     */
    static void restore(final android.content.Context c) {
        try {
            if (!wanted(c)) return;
            if (c.checkCallingOrSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                NoAsk.accessAtBoot(c);   // broji gašenje dok se na spisku još vidi
                android.content.ContentResolver r = c.getContentResolver();
                android.provider.Settings.Secure.putString(r, "enabled_accessibility_services", withMe(c));
                android.provider.Settings.Secure.putInt(r, "accessibility_enabled", 1);
                NoAsk.note(c, "pristupačnost vraćena");
            } else if (!Canal.PLAY && !asking && Wwc2.detect(c) && new java.io.File(su).canExecute()) {
                NoAsk.accessAtBoot(c);
                asking = true;
                byRoot(c.getApplicationContext());
            }
        } catch (Throwable e) { Guard.log("Pristupačnost: " + e); }
    }

    /** Pri paljenju sudaemon ume da krene posle StradaOS-a, pa se pokušava nekoliko puta. Root radi samo ovu komandu. */
    private static void byRoot(final android.content.Context c) {
        new Thread("pristupacnost") { @Override public void run() {
            try {
                for (int i = 0; i < 6; i++) {
                    if (i > 0) Thread.sleep(5000);
                    if (!wanted(c)) return;
                    String list = withMe(c);
                    if (!list.matches("[\\w.$/:]+")) return;   // u komandu ide samo spisak servisa, ništa drugo
                    root("/system/bin/settings put secure enabled_accessibility_services '" + list
                        + "' && /system/bin/settings put secure accessibility_enabled 1");
                    if (enabled(c)) { NoAsk.note(c, "pristupačnost vraćena preko root-a"); return; }
                }
                Guard.log("Pristupačnost: root nije odgovorio");
            } catch (Throwable e) { Guard.log("Pristupačnost: " + e); }
            finally { asking = false; }
        }}.start();
    }

    /** Pušta jednu komandu preko root-a i vraća šta je ispisala; null ako ne završi za 10 s. Ne zvati sa glavne niti. */
    static String root(String cmd) throws Exception {
        Process p = new ProcessBuilder(su, "-c", cmd).redirectErrorStream(true).start();
        try {
            p.getOutputStream().close();
            java.io.InputStream in = p.getInputStream();
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            for (int i = 0; i < 200; i++) {
                boolean done = true;
                try { p.exitValue(); } catch (IllegalThreadStateException e) { done = false; }
                while (in.available() > 0) { int n = in.read(buf); if (n <= 0) break; out.write(buf, 0, n); }
                if (done) return out.toString("UTF-8");
                Thread.sleep(50);
            }
            return null;
        } finally { p.destroy(); }
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        running = false;
        self = null;
        final android.content.Context app = getApplicationContext();
        // Kad jedinica zaustavi aplikaciju, proces nestane pre ove provere; ako je i dalje živ, isključio ju je korisnik.
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() { public void run() {
            if (!running && !enabled(app)) app.getSharedPreferences("launcher", 0).edit().putBoolean(P_KEEP, false).apply();
        }}, 2000);
        HomeWatch.start(this);
        Doors.refresh(this);
        Climate.refresh(this);
        return super.onUnbind(intent);
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        try {
            if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) { onWindow(e); return; }
            if (e.getEventType() != AccessibilityEvent.TYPE_NOTIFICATION_STATE_CHANGED) return;
            if (!"com.andrerinas.headunitrevived".equals(String.valueOf(e.getPackageName()))) return;
            Parcelable p = e.getParcelableData();
            if (!(p instanceof Notification)) return;
            Notification n = (Notification) p;
            List<String> texts = new ArrayList<String>();
            Parsed pr = new Parsed();
            for (CharSequence cs : e.getText()) if (cs != null && cs.length() > 0) texts.add(cs.toString());
            collect(n.contentView, texts, pr);
            try { collect(n.bigContentView, texts, pr); } catch (Throwable ignored) { }
            if (n.tickerText != null) texts.add(n.tickerText.toString());
            readExtras(n, pr);
            // Open Headunit también avisa la navegación, el arranque, etc. Solo sirve la de música:
            // trae carátula, el tiempo «mm:ss / mm:ss» o los botones anterior/pausa/siguiente.
            String[] act = actionTitles(n);
            boolean progress = false;
            for (String t : texts) if (PROGRESS_FULL.matcher(t.trim()).matches()) progress = true;
            if (pr.sub != null && PROGRESS.matcher(pr.sub.trim()).matches()) progress = true;
            if (n.largeIcon == null && !progress && act.length < 3 && pr.buttons.size() < 3) return;
            parse(pr, texts, act);
            lastArt = n.largeIcon;
            lastTexts = texts;
            lastAt = android.os.SystemClock.elapsedRealtime();
            if (listener != null) listener.onAaNotification(lastArt, texts);
        } catch (Throwable ignored) { }
    }

    private void collect(RemoteViews rv, List<String> out, Parsed pr) {
        if (rv == null) return;
        try {
            FrameLayout parent = new FrameLayout(this);
            View v = rv.apply(this, parent);
            walk(v, out, pr);
        } catch (Throwable ignored) { }
    }

    private static int sysId(String name) {
        try { return android.content.res.Resources.getSystem().getIdentifier(name, "id", "android"); }
        catch (Throwable e) { return 0; }
    }

    private void walk(View v, List<String> out, Parsed pr) {
        if (v instanceof TextView) {
            CharSequence t = ((TextView) v).getText();
            if (t != null && t.length() > 0) {
                String s = t.toString();
                out.add(s);
                int id = v.getId();
                if (v instanceof android.widget.Button) pr.buttons.add(s);
                else if (id == android.R.id.title) { if (pr.title == null) pr.title = s; }
                else if (id != 0 && id == sysId("time")) { /* hora del sistema */ }
                else if (v.getClass().getName().contains("DateTimeView") || v instanceof android.widget.Chronometer) { }
                else pr.others.add(s);
            }
        } else if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) walk(g.getChildAt(i), out, pr);
        }
    }

    /** Android 4.4+: título, texto y subtexto vienen ordenados en los extras. */
    private static void readExtras(Notification n, Parsed pr) {
        try {
            android.os.Bundle b = null;
            if (android.os.Build.VERSION.SDK_INT >= 19) b = n.extras;
            else {
                java.lang.reflect.Field f = Notification.class.getDeclaredField("extras");
                f.setAccessible(true);
                b = (android.os.Bundle) f.get(n);
            }
            if (b == null) return;
            CharSequence ti = b.getCharSequence("android.title"), tx = b.getCharSequence("android.text"),
                    su = b.getCharSequence("android.subText");
            if (ti != null && ti.length() > 0) pr.title = ti.toString();
            if (tx != null && tx.length() > 0) pr.others.add(0, tx.toString());
            if (su != null && su.length() > 0) pr.sub = su.toString();
        } catch (Throwable ignored) { }
    }

    /** Títulos de los botones de la notificación (en Android 4.1–4.3 el campo existe pero está oculto). */
    private static String[] actionTitles(Notification n) {
        try {
            java.lang.reflect.Field f = Notification.class.getDeclaredField("actions");
            f.setAccessible(true);
            Object[] a = (Object[]) f.get(n);
            if (a == null) return new String[0];
            String[] out = new String[a.length];
            for (int i = 0; i < a.length; i++) {
                java.lang.reflect.Field tf = a[i].getClass().getDeclaredField("title");
                tf.setAccessible(true);
                Object t = tf.get(a[i]);
                out[i] = t != null ? t.toString() : null;
            }
            return out;
        } catch (Throwable e) {
            return new String[0];
        }
    }

    private static boolean isClock(String s) {
        String x = s.trim().toLowerCase(java.util.Locale.ROOT);
        return x.matches("^\\d{1,2}:\\d{2}(\\s*(a|p)\\.?\\s*m\\.?)?$");
    }

    private static int labelState(String s) {
        if (s == null) return 0;
        String x = s.trim().toLowerCase(java.util.Locale.ROOT);
        for (String p : PAUSE) if (x.equals(p)) return 1;
        for (String p : PLAY) if (x.equals(p)) return 2;
        return 0;
    }

    private static void parse(Parsed pr, List<String> texts, String[] act) {
        String title = pr.title;
        String prog = null;
        if (pr.sub != null && PROGRESS.matcher(pr.sub.trim()).matches()) prog = pr.sub.trim();
        if (prog == null) for (String t : texts) if (PROGRESS_FULL.matcher(t.trim()).matches()) { prog = t.trim(); break; }
        if (prog == null) for (String t : pr.others) if (PROGRESS.matcher(t.trim()).matches() && !isClock(t)) { prog = t.trim(); break; }
        java.util.Set<String> labels = new java.util.HashSet<String>(pr.buttons);
        for (String a : act) if (a != null) labels.add(a);
        String artist = null;
        for (String t : pr.others) {
            String x = t.trim();
            if (x.length() == 0 || labels.contains(t) || x.equals(prog) || PROGRESS.matcher(x).matches()) continue;
            if (title == null) { title = x; continue; }
            if (x.equalsIgnoreCase(title.trim())) continue;
            artist = x;
            break;
        }
        long pos = -1, dur = -1;
        if (prog != null) {
            java.util.regex.Matcher m = PROGRESS.matcher(prog);
            if (m.matches()) {
                pos = (Long.parseLong(m.group(1)) * 60 + Long.parseLong(m.group(2))) * 1000;
                if (m.group(3) != null) dur = (Long.parseLong(m.group(3)) * 60 + Long.parseLong(m.group(4))) * 1000;
            }
        }
        // El botón del medio (anterior · pausa/reproducir · siguiente).
        int st = 0;
        if (act.length >= 3) st = labelState(act[1]);
        if (st == 0) for (String a : act) if ((st = labelState(a)) != 0) break;
        if (st == 0) for (String b : pr.buttons) if ((st = labelState(b)) != 0) break;
        lastTitle = title;
        lastArtist = artist;
        lastPosMs = pos;
        lastDurMs = dur;
        lastPlaying = st == 1 ? Boolean.TRUE : st == 2 ? Boolean.FALSE : null;
    }

    @Override
    public void onInterrupt() { }
}
