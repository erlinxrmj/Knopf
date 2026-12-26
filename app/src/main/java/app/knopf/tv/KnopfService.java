package app.knopf.tv;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.media.AudioManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;

/**
 * Läuft im Hintergrund und
 * 1. fängt belegte Tasten der Fernbedienung ab und öffnet die gewählte App,
 * 2. leitet auf Wunsch um: Startet YouTube, wird stattdessen MyTube geöffnet.
 *    Das klappt auch, wenn der Fernseher den YouTube-Knopf intern verarbeitet.
 */
public class KnopfService extends AccessibilityService {

    /** Für das Einlernen einer Taste in der App. */
    public interface Learner {
        void onKey(int keyCode);
    }

    private static volatile KnopfService instance;
    private static volatile Learner learner;
    private static volatile long learnerUntil;

    private final Handler main = new Handler(Looper.getMainLooper());
    private int swallowUpFor = -1;
    private long lastRedirect;

    public static boolean running() {
        return instance != null;
    }

    /** Die nächste gedrückte Taste wird an den Learner gemeldet statt ausgeführt (max. 15 s). */
    public static void learn(Learner l) {
        learner = l;
        learnerUntil = SystemClock.uptimeMillis() + 15_000;
        refresh();
    }

    public static void stopLearning() {
        learner = null;
        refresh();
    }

    /**
     * Tasten nur dann abfangen, wenn es eigene Belegungen gibt (oder gerade eine Taste eingelernt wird).
     * Beim Abfangen wiederholt Android gehaltene Tasten nicht mehr, das übernimmt dann {@link #hold}.
     * Die YouTube-Umleitung braucht das Abfangen nicht.
     */
    public static void refresh() {
        KnopfService s = instance;
        if (s != null) s.main.post(s::updateFiltering);
    }

    private void updateFiltering() {
        AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) return;
        boolean need = learner != null || !Store.mappings(this).isEmpty();
        int flags = need
                ? info.flags | AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
                : info.flags & ~AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS;
        if (flags != info.flags) {
            info.flags = flags;
            setServiceInfo(info);
        }
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        updateFiltering();
    }

    // ---------------- Gehaltene Tasten ----------------

    private static final long HOLD_DELAY = 400, HOLD_STEP = 110, HOLD_MAX = 20_000;
    private int heldKey = -1;
    private long heldSince;
    private int volStart, volLast, volMisses, volTicks, volDowns;
    private boolean volOtherWay;
    /** Messwerte vom letzten Halten der Lautstärke-Taste, für die Anzeige in der App. */
    static volatile String volReport = "";

    private final Runnable repeat = new Runnable() {
        @Override
        public void run() {
            if (heldKey < 0 || SystemClock.uptimeMillis() - heldSince > HOLD_MAX) return;
            repeatKey(heldKey);
            main.postDelayed(this, HOLD_STEP);
        }
    };

    /**
     * Der erste Druck geht normal ans System. Bleibt Lautstärke oder Steuerkreuz gedrückt, wird
     * er hier wiederholt, weil Android das bei abgefangenen Tasten nicht mehr selbst macht.
     */
    private void hold(KeyEvent e) {
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        boolean volume = isVolume(e.getKeyCode());
        if (down && e.getKeyCode() == heldKey) {
            // Manche Fernbedienungen melden beim Halten mehrfach „gedrückt“: Zeitmessung nicht neu beginnen
            volDowns++;
            return;
        }
        if (heldKey >= 0 && isVolume(heldKey)) report();
        main.removeCallbacks(repeat);
        heldKey = -1;
        if (!down || e.getRepeatCount() > 0) return;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_VOLUME_UP:
            case KeyEvent.KEYCODE_VOLUME_DOWN:
                break;
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (Build.VERSION.SDK_INT < 33) return;
                break;
            default:
                return;
        }
        heldKey = e.getKeyCode();
        heldSince = SystemClock.uptimeMillis();
        if (volume) {
            volStart = volLast = volumeNow();
            volMisses = volTicks = 0;
            volDowns = 1;
        }
        main.postDelayed(repeat, HOLD_DELAY);
    }

    private static boolean isVolume(int code) {
        return code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN;
    }

    private int volumeNow() {
        AudioManager am = getSystemService(AudioManager.class);
        return am == null ? -1 : am.getStreamVolume(AudioManager.STREAM_MUSIC);
    }

    private void report() {
        AudioManager am = getSystemService(AudioManager.class);
        volReport = (SystemClock.uptimeMillis() - heldSince) + " ms gehalten, " + volDowns + "× gemeldet, "
                + volTicks + "× wiederholt, Lautstärke " + volStart + " → " + volumeNow()
                + (am != null && am.isVolumeFixed() ? ", fest" : "") + (volOtherWay ? ", Weg B" : ", Weg A");
    }

    /** Lautstärke einen Schritt ändern. Bewegt sich zweimal nichts, den jeweils anderen Weg nehmen. */
    private void volumeStep(boolean up) {
        AudioManager am = getSystemService(AudioManager.class);
        if (am == null) return;
        int now = am.getStreamVolume(AudioManager.STREAM_MUSIC);
        boolean atEnd = up ? now >= am.getStreamMaxVolume(AudioManager.STREAM_MUSIC) : now <= 0;
        volMisses = volTicks > 0 && now == volLast && !atEnd ? volMisses + 1 : 0;
        if (volMisses >= 2) {
            volOtherWay = !volOtherWay;
            volMisses = 0;
        }
        volLast = now;
        volTicks++;
        int dir = up ? AudioManager.ADJUST_RAISE : AudioManager.ADJUST_LOWER;
        try {
            if (volOtherWay) am.adjustSuggestedStreamVolume(dir, AudioManager.USE_DEFAULT_STREAM_TYPE, AudioManager.FLAG_SHOW_UI);
            else am.adjustStreamVolume(AudioManager.STREAM_MUSIC, dir, AudioManager.FLAG_SHOW_UI);
        } catch (RuntimeException ignored) { // z. B. „Nicht stören“
        }
    }

    private void repeatKey(int code) {
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) {
            volumeStep(code == KeyEvent.KEYCODE_VOLUME_UP);
        } else if (Build.VERSION.SDK_INT >= 33) {
            performGlobalAction(code == KeyEvent.KEYCODE_DPAD_UP ? GLOBAL_ACTION_DPAD_UP
                    : code == KeyEvent.KEYCODE_DPAD_DOWN ? GLOBAL_ACTION_DPAD_DOWN
                    : code == KeyEvent.KEYCODE_DPAD_LEFT ? GLOBAL_ACTION_DPAD_LEFT
                    : GLOBAL_ACTION_DPAD_RIGHT);
        }
    }

    @Override
    public void onDestroy() {
        heldKey = -1;
        main.removeCallbacks(repeat);
        instance = null;
        super.onDestroy();
    }

    @Override
    protected boolean onKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        hold(e);

        // Das Loslassen einer bereits behandelten Taste ebenfalls schlucken
        if (!down && code == swallowUpFor) {
            swallowUpFor = -1;
            return true;
        }

        Learner l = learner;
        if (l != null && SystemClock.uptimeMillis() > learnerUntil) {
            learner = null;
            l = null;
            main.post(this::updateFiltering);
        }
        if (l != null && !Store.isBlocked(code)) {
            if (down) {
                learner = null;
                swallowUpFor = code;
                final Learner target = l;
                main.post(() -> target.onKey(code));
                main.post(this::updateFiltering);
            }
            return true;
        }

        String pkg = Store.mapping(this, code);
        if (pkg == null) return false;
        if (down) {
            if (e.getRepeatCount() == 0) Store.launch(this, pkg);
            swallowUpFor = code;
        }
        return true;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        if (event.getPackageName() == null || !Store.redirectOn(this)) return;
        String pkg = event.getPackageName().toString();
        if (!Store.YOUTUBE_APPS.contains(pkg)) return;
        String target = Store.redirectTarget(this);
        if (target.equals(pkg)) return;
        long now = SystemClock.uptimeMillis();
        if (now - lastRedirect < 1500) return;
        lastRedirect = now;
        Store.launch(this, target);
    }

    @Override
    public void onInterrupt() {}
}
