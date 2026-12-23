package lazni;
import android.app.*;
import android.content.*;
import android.database.Cursor;
import android.media.session.MediaSession;
import android.net.Uri;
import android.os.*;
import android.util.Log;
import java.util.concurrent.ConcurrentHashMap;

/** Samo za probu: wwc2 provajder (vrednost je „tip" adrese) i lažni CarPlay sa muzičkim obaveštenjem. */
public class L {
    public static class P extends ContentProvider {
        static final ConcurrentHashMap<String, String> v = new ConcurrentHashMap<String, String>();
        public boolean onCreate() { v.put("acc_status", "true"); v.put("real_acc_status", "true"); v.put("cur_voltage", "126"); v.put("version_app", "PROBA"); return true; }
        public String getType(Uri u) { return v.get(u.getLastPathSegment()); }
        /** content call --uri … --method set|tiho --arg naziv=vrednost */
        public Bundle call(String m, String a, Bundle b) {
            int i = a.indexOf('=');
            v.put(a.substring(0, i), a.substring(i + 1));
            if ("set".equals(m)) getContext().getContentResolver().notifyChange(Uri.parse("content://com.wwc2.main.provider.logic/" + a.substring(0, i)), null);
            return null;
        }
        public Cursor query(Uri u, String[] a, String b, String[] c, String d) { return null; }
        public Uri insert(Uri u, ContentValues x) { return null; }
        public int delete(Uri u, String a, String[] b) { return 0; }
        public int update(Uri u, ContentValues x, String a, String[] b) { return 0; }
    }
    public static class Taster extends BroadcastReceiver {
        public void onReceive(Context c, Intent i) { Log.i("LAZNI", c.getPackageName() + " taster " + i.getParcelableExtra(Intent.EXTRA_KEY_EVENT)); }
    }
    public static class CarPlay extends Activity {
        MediaSession s;
        protected void onCreate(Bundle b) {
            super.onCreate(b);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel("z", "z", NotificationManager.IMPORTANCE_LOW));
            s = new MediaSession(this, "z"); s.setActive(true);
            nm.notify(1, new Notification.Builder(this, "z").setSmallIcon(android.R.drawable.ic_media_play).setContentTitle("CarPlay")
                .setStyle(new Notification.MediaStyle().setMediaSession(s.getSessionToken())).build());
        }
    }
    /** Lažni plejer za slike: naslov, izvođač i nacrtan omot, bez zvuka. */
    public static class Plejer extends Activity {
        protected void onCreate(Bundle b) { super.onCreate(b); startForegroundService(new Intent(this, Muzika.class)); finish(); }
    }
    public static class Muzika extends Service {
        MediaSession s;
        public IBinder onBind(Intent i) { return null; }
        public int onStartCommand(Intent i, int f, int id) {
            android.graphics.Bitmap o = android.graphics.Bitmap.createBitmap(400, 400, android.graphics.Bitmap.Config.ARGB_8888);
            android.graphics.Canvas c = new android.graphics.Canvas(o); android.graphics.Paint p = new android.graphics.Paint(1);
            p.setShader(new android.graphics.LinearGradient(0, 0, 400, 400, 0xFF1B3A6B, 0xFFD9772B, android.graphics.Shader.TileMode.CLAMP)); c.drawRect(0, 0, 400, 400, p);
            p.setShader(null); p.setColor(0x33FFFFFF); for (int r = 60; r < 320; r += 50) c.drawCircle(290, 130, r, p);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            nm.createNotificationChannel(new NotificationChannel("m", "m", NotificationManager.IMPORTANCE_LOW));
            s = new MediaSession(this, "m"); s.setFlags(3);
            s.setMetadata(new android.media.MediaMetadata.Builder().putString("android.media.metadata.TITLE", "Primer pesme")
                .putString("android.media.metadata.ARTIST", "Ime izvođača").putString("android.media.metadata.ALBUM", "Album")
                .putLong("android.media.metadata.DURATION", 214000).putBitmap("android.media.metadata.ALBUM_ART", o).build());
            s.setPlaybackState(new android.media.session.PlaybackState.Builder().setActions(567).setState(3, 73000, 1f).build());
            s.setActive(true);
            startForeground(1, new Notification.Builder(this, "m").setSmallIcon(android.R.drawable.ic_media_play).setLargeIcon(o).setContentTitle("Primer pesme")
                .setContentText("Ime izvođača").setStyle(new Notification.MediaStyle().setMediaSession(s.getSessionToken())).build());
            return START_NOT_STICKY;
        }
    }
}
