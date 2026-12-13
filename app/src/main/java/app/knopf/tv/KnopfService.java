package app.knopf.tv;

import android.accessibilityservice.AccessibilityService;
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
    }

    public static void stopLearning() {
        learner = null;
    }

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public void onDestroy() {
        instance = null;
        super.onDestroy();
    }

    @Override
    protected boolean onKeyEvent(KeyEvent e) {
        int code = e.getKeyCode();
        boolean down = e.getAction() == KeyEvent.ACTION_DOWN;

        // Das Loslassen einer bereits behandelten Taste ebenfalls schlucken
        if (!down && code == swallowUpFor) {
            swallowUpFor = -1;
            return true;
        }

        Learner l = learner;
        if (l != null && SystemClock.uptimeMillis() > learnerUntil) {
            learner = null;
            l = null;
        }
        if (l != null && !Store.isBlocked(code)) {
            if (down) {
                learner = null;
                swallowUpFor = code;
                final Learner target = l;
                main.post(() -> target.onKey(code));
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
