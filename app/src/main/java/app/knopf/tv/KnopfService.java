package app.knopf.tv;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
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
     * Beim Abfangen wiederholt Android gehaltene Tasten nicht mehr, siehe {@link #hold} und {@link #pauseForVolume}.
     * Die YouTube-Umleitung braucht das Abfangen nicht.
     */
    public static void refresh() {
        KnopfService s = instance;
        if (s != null) s.main.post(s::updateFiltering);
    }

    private void updateFiltering() {
        AccessibilityServiceInfo info = getServiceInfo();
        if (info == null) return;
        boolean need = learner != null || (!volumePause && !Store.mappings(this).isEmpty());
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
        // Name der Konstante AudioManager.VOLUME_CHANGED_ACTION (nicht öffentlich)
        IntentFilter f = new IntentFilter("android.media.VOLUME_CHANGED_ACTION");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(volumeReceiver, f, Context.RECEIVER_EXPORTED);
        else registerReceiver(volumeReceiver, f);
        updateFiltering();
    }

    // ---------------- Lautstärke ----------------

    /** So lange nach der letzten Lautstärke-Änderung bleiben die Tasten unberührt. */
    private static final long VOLUME_PAUSE = 6_000;
    private boolean volumePause;
    /** Wie oft die Pause ausgelöst wurde, für die Anzeige in der App. */
    static volatile int volumePauses;

    private final Runnable endVolumePause = () -> {
        volumePause = false;
        updateFiltering();
    };

    /**
     * Viele Fernseher verarbeiten die Lautstärke vor den Apps, wiederholen eine gehaltene Taste aber
     * nicht mehr, sobald irgendein Dienst Tasten abfängt. Darum hört Knopf damit kurz auf, sobald
     * sich die Lautstärke ändert: einmal antippen, dann läuft das Halten normal durch.
     */
    private void pauseForVolume() {
        if (!volumePause) {
            volumePause = true;
            volumePauses++;
            stopHold(); // das Loslassen einer Taste käme während der Pause nicht mehr an
            swallowUpFor = -1;
            updateFiltering();
        }
        main.removeCallbacks(endVolumePause);
        main.postDelayed(endVolumePause, VOLUME_PAUSE);
    }

    private final BroadcastReceiver volumeReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            pauseForVolume();
        }
    };

    // ---------------- Gehaltenes Steuerkreuz ----------------

    private static final long HOLD_DELAY = 400, HOLD_STEP = 110, HOLD_MAX = 20_000;
    private int heldKey = -1;
    private long heldSince;

    private final Runnable repeat = new Runnable() {
        @Override
        public void run() {
            if (heldKey < 0 || SystemClock.uptimeMillis() - heldSince > HOLD_MAX) return;
            repeatKey(heldKey);
            main.postDelayed(this, HOLD_STEP);
        }
    };

    private void stopHold() {
        heldKey = -1;
        main.removeCallbacks(repeat);
    }

    /** Android wiederholt abgefangene Tasten nicht mehr selbst: beim Steuerkreuz hier nachholen. */
    private void hold(KeyEvent e) {
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (down && e.getKeyCode() == heldKey) return;
        stopHold();
        if (!down || e.getRepeatCount() > 0 || Build.VERSION.SDK_INT < 33) return;
        switch (e.getKeyCode()) {
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_DPAD_LEFT:
            case KeyEvent.KEYCODE_DPAD_RIGHT:
                heldKey = e.getKeyCode();
                heldSince = SystemClock.uptimeMillis();
                main.postDelayed(repeat, HOLD_DELAY);
                break;
            default:
                break;
        }
    }

    private void repeatKey(int code) {
        if (Build.VERSION.SDK_INT < 33) return;
        performGlobalAction(code == KeyEvent.KEYCODE_DPAD_UP ? GLOBAL_ACTION_DPAD_UP
                : code == KeyEvent.KEYCODE_DPAD_DOWN ? GLOBAL_ACTION_DPAD_DOWN
                : code == KeyEvent.KEYCODE_DPAD_LEFT ? GLOBAL_ACTION_DPAD_LEFT
                : GLOBAL_ACTION_DPAD_RIGHT);
    }

    @Override
    public void onDestroy() {
        stopHold();
        main.removeCallbacks(endVolumePause);
        try {
            unregisterReceiver(volumeReceiver);
        } catch (IllegalArgumentException ignored) { // war nie angemeldet
        }
        instance = null;
        super.onDestroy();
    }

    @Override
    protected boolean onKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;
        if (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN) {
            if (down) main.post(this::pauseForVolume);
            return false;
        }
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
