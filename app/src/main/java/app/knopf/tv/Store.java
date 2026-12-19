package app.knopf.tv;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.view.KeyEvent;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Speichert die Tastenbelegungen und die YouTube-Umleitung (nur auf diesem Gerät). */
public final class Store {

    /** Apps, die bei der Umleitung abgefangen werden (offizielle YouTube-Apps). */
    public static final List<String> YOUTUBE_APPS = Arrays.asList(
            "com.google.android.youtube.tv",
            "com.google.android.youtube.tvunplugged",
            "com.google.android.youtube.googletv",
            "com.google.android.youtube");

    public static final String MYTUBE = "app.mytube.tv";

    /** Diese Tasten werden zum Bedienen gebraucht und dürfen nicht belegt werden. */
    private static final List<Integer> BLOCKED = Arrays.asList(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_DPAD_LEFT,
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER,
            KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_HOME,
            KeyEvent.KEYCODE_POWER, KeyEvent.KEYCODE_VOLUME_UP, KeyEvent.KEYCODE_VOLUME_DOWN,
            KeyEvent.KEYCODE_VOLUME_MUTE);

    private Store() {}

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("knopf", Context.MODE_PRIVATE);
    }

    public static boolean isBlocked(int keyCode) {
        return BLOCKED.contains(keyCode);
    }

    // ---------------- Tastenbelegungen ----------------

    public static String mapping(Context c, int keyCode) {
        return sp(c).getString("k_" + keyCode, null);
    }

    public static void setMapping(Context c, int keyCode, String pkg) {
        if (pkg == null) sp(c).edit().remove("k_" + keyCode).commit();
        else sp(c).edit().putString("k_" + keyCode, pkg).commit();
        KnopfService.refresh();
    }

    /** Alle Belegungen: Tastencode → App-Paket. */
    public static Map<Integer, String> mappings(Context c) {
        Map<Integer, String> out = new TreeMap<>();
        for (Map.Entry<String, ?> e : sp(c).getAll().entrySet()) {
            if (!e.getKey().startsWith("k_") || !(e.getValue() instanceof String)) continue;
            try {
                out.put(Integer.parseInt(e.getKey().substring(2)), (String) e.getValue());
            } catch (NumberFormatException ignored) {
            }
        }
        return out;
    }

    // ---------------- YouTube-Umleitung ----------------

    public static boolean redirectOn(Context c) {
        return sp(c).getBoolean("redirect_on", false);
    }

    public static void redirectOn(Context c, boolean v) {
        sp(c).edit().putBoolean("redirect_on", v).apply();
    }

    public static String redirectTarget(Context c) {
        return sp(c).getString("redirect_to", MYTUBE);
    }

    public static void redirectTarget(Context c, String pkg) {
        sp(c).edit().putString("redirect_to", pkg).apply();
    }

    // ---------------- Hilfen ----------------

    /** Startet eine App – bevorzugt ihre Fernseh-Version. */
    public static boolean launch(Context c, String pkg) {
        PackageManager pm = c.getPackageManager();
        Intent i = pm.getLeanbackLaunchIntentForPackage(pkg);
        if (i == null) i = pm.getLaunchIntentForPackage(pkg);
        if (i == null) return false;
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
        try {
            c.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static String appName(Context c, String pkg) {
        try {
            PackageManager pm = c.getPackageManager();
            return pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString();
        } catch (Exception e) {
            return pkg + " (nicht installiert)";
        }
    }

    public static boolean installed(Context c, String pkg) {
        try {
            c.getPackageManager().getApplicationInfo(pkg, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Verständlicher Name für eine Taste. */
    public static String keyName(int keyCode) {
        switch (keyCode) {
            case KeyEvent.KEYCODE_PROG_RED: return "Rote Taste";
            case KeyEvent.KEYCODE_PROG_GREEN: return "Grüne Taste";
            case KeyEvent.KEYCODE_PROG_YELLOW: return "Gelbe Taste";
            case KeyEvent.KEYCODE_PROG_BLUE: return "Blaue Taste";
            case KeyEvent.KEYCODE_MENU: return "Menü-Taste";
            case KeyEvent.KEYCODE_SETTINGS: return "Einstellungen-Taste";
            case KeyEvent.KEYCODE_GUIDE: return "Guide-Taste";
            case KeyEvent.KEYCODE_INFO: return "Info-Taste";
            case KeyEvent.KEYCODE_TV_INPUT: return "Quelle/Input-Taste";
            case KeyEvent.KEYCODE_SEARCH: return "Such-Taste";
            case KeyEvent.KEYCODE_ASSIST:
            case KeyEvent.KEYCODE_VOICE_ASSIST: return "Mikrofon/Assistant-Taste";
            case KeyEvent.KEYCODE_BOOKMARK: return "Favoriten-Taste";
            case KeyEvent.KEYCODE_EXPLORER: return "Browser-Taste";
            case KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE: return "Play/Pause-Taste";
            case KeyEvent.KEYCODE_MEDIA_FAST_FORWARD: return "Vorspulen-Taste";
            case KeyEvent.KEYCODE_MEDIA_REWIND: return "Zurückspulen-Taste";
            case KeyEvent.KEYCODE_ALL_APPS: return "Apps-Taste";
            default:
                break;
        }
        if (keyCode >= KeyEvent.KEYCODE_0 && keyCode <= KeyEvent.KEYCODE_9) {
            return "Zifferntaste " + (keyCode - KeyEvent.KEYCODE_0);
        }
        String raw = KeyEvent.keyCodeToString(keyCode);
        if (raw.startsWith("KEYCODE_")) raw = raw.substring(8);
        if (raw.matches("\\d+")) return "Sondertaste " + raw;
        return raw.replace('_', ' ').toLowerCase();
    }

    /** Eine App, die sich starten lässt. */
    public static class App {
        public final String pkg;
        public final String label;

        App(String pkg, String label) {
            this.pkg = pkg;
            this.label = label;
        }
    }

    public static List<App> launchableApps(Context c) {
        PackageManager pm = c.getPackageManager();
        TreeMap<String, App> byPkg = new TreeMap<>();
        for (String cat : new String[]{Intent.CATEGORY_LEANBACK_LAUNCHER, Intent.CATEGORY_LAUNCHER}) {
            Intent q = new Intent(Intent.ACTION_MAIN).addCategory(cat);
            for (android.content.pm.ResolveInfo ri : pm.queryIntentActivities(q, 0)) {
                String pkg = ri.activityInfo.packageName;
                if (pkg.equals(c.getPackageName()) || byPkg.containsKey(pkg)) continue;
                byPkg.put(pkg, new App(pkg, ri.loadLabel(pm).toString()));
            }
        }
        List<App> out = new ArrayList<>(byPkg.values());
        out.sort((a, b) -> a.label.compareToIgnoreCase(b.label));
        return out;
    }
}
