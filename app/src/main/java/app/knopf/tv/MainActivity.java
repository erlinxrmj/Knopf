package app.knopf.tv;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ComponentName;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;
import java.util.Map;

/** Einstellungen von Knopf: Dienst einschalten, YouTube-Umleitung, Tasten belegen. */
public class MainActivity extends Activity {

    private static final int BG = 0xFF0F0F0F;
    private static final int TEXT2 = 0xFFAAAAAA;
    private static final int ACCENT = 0xFF0A6CFF;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private LinearLayout list;
    private AlertDialog learnDialog;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView sv = new ScrollView(this);
        sv.setBackgroundColor(BG);
        sv.setClipToPadding(false);
        sv.setPadding(dp(80), dp(40), dp(80), dp(60));
        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list);
        setContentView(sv);
    }

    @Override
    protected void onResume() {
        super.onResume();
        build();
        // Nach dem Einschalten in den Systemeinstellungen kurz warten, bis der Dienst läuft
        handler.postDelayed(this::build, 800);
    }

    @Override
    protected void onPause() {
        super.onPause();
        KnopfService.stopLearning();
        if (learnDialog != null) learnDialog.dismiss();
    }

    // ------------------------------------------------------------------

    private boolean serviceEnabled() {
        if (KnopfService.running()) return true;
        String enabled = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        String me = new ComponentName(this, KnopfService.class).flattenToString();
        TextUtils.SimpleStringSplitter s = new TextUtils.SimpleStringSplitter(':');
        s.setString(enabled);
        while (s.hasNext()) if (s.next().equalsIgnoreCase(me)) return true;
        return false;
    }

    private void build() {
        View focused = getCurrentFocus();
        Object focusTag = focused != null ? focused.getTag() : null;
        list.removeAllViews();

        TextView title = text(34, Color.WHITE, true);
        title.setText("Knopf");
        list.addView(title);
        TextView sub = text(16, TEXT2, false);
        sub.setText("Belege Tasten deiner Fernbedienung mit deinen Apps – Version 1.4, entwickelt von Erlin Ramaj");
        sub.setPadding(0, dp(6), 0, dp(10));
        list.addView(sub);

        boolean on = serviceEnabled();

        // 1. Dienst
        section("Schritt 1: Dienst einschalten");
        if (on) {
            row("Dienst ist aktiv ✓", "Knopf hört auf deine Fernbedienung", "svc", this::openAccessibility);
        } else {
            note("Damit Knopf Tasten abfangen kann, muss der Dienst einmalig in den Bedienungshilfen "
                    + "eingeschaltet werden: Einstellungen → Geräteeinstellungen → Bedienungshilfen → Knopf → An.");
            row("Bedienungshilfen öffnen", "Dort „Knopf“ auswählen und einschalten", "svc", this::openAccessibility);
        }

        // 2. YouTube-Umleitung
        section("YouTube-Knopf → " + Store.appName(this, Store.redirectTarget(this)));
        note("Sobald YouTube startet (z. B. über den YouTube-Knopf), öffnet Knopf sofort stattdessen deine gewählte App. "
                + "Das funktioniert auch, wenn der Fernseher den Knopf selbst verarbeitet.");
        row("Umleitung", Store.redirectOn(this) ? "An" : "Aus", "redir", () -> {
            if (!Store.redirectOn(this) && !Store.installed(this, Store.redirectTarget(this))) {
                toast("Die Ziel-App ist nicht installiert – bitte zuerst unten auswählen");
                return;
            }
            Store.redirectOn(this, !Store.redirectOn(this));
            if (Store.redirectOn(this) && !serviceEnabled()) toast("Bitte noch den Dienst in Schritt 1 einschalten");
            build();
        });
        row("Stattdessen öffnen", Store.appName(this, Store.redirectTarget(this)), "target",
                () -> pickApp("Welche App statt YouTube?", pkg -> {
                    Store.redirectTarget(this, pkg);
                    build();
                }));

        // 3. Eigene Tasten
        section("Eigene Tastenbelegungen");
        note("Wähle „Neue Taste belegen“, drücke die gewünschte Taste auf der Fernbedienung und wähle dann eine App. "
                + "Steuerkreuz, OK, Zurück, Home, Lautstärke und Ein/Aus lassen sich nicht belegen, damit die Fernbedienung bedienbar bleibt. "
                + "Lautstärke: einmal antippen, dann halten. Die belegten Tasten machen danach ein paar Sekunden Pause. Öffnet der YouTube-Knopf trotz Umleitung nichts, belege ihn hier.");
        row("+  Neue Taste belegen", on ? "Taste drücken, dann App wählen" : "Zuerst den Dienst einschalten", "learn", () -> {
            if (!serviceEnabled() || !KnopfService.running()) {
                toast("Bitte zuerst den Dienst in Schritt 1 einschalten");
                return;
            }
            learnKey();
        });
        Map<Integer, String> maps = Store.mappings(this);
        for (Map.Entry<Integer, String> e : maps.entrySet()) {
            final int code = e.getKey();
            row(Store.keyName(code) + "  →  " + Store.appName(this, e.getValue()), "Ändern oder entfernen",
                    "map" + code, () -> editMapping(code));
        }

        if (KnopfService.running()) {
            TextView vol = text(13, 0xFF777777, false);
            vol.setText("Lautstärke-Pause: " + KnopfService.volumePauses + "× ausgelöst");
            vol.setPadding(dp(4), dp(20), 0, 0);
            list.addView(vol);
        }

        TextView tip = text(13, 0xFF777777, false);
        tip.setText("Tipp: Falls die Einstellungen-Seite der Bedienungshilfen auf deinem Fernseher fehlt, "
                + "lässt sich der Dienst per ADB einschalten:\nadb shell settings put secure enabled_accessibility_services "
                + "app.knopf.tv/app.knopf.tv.KnopfService");
        tip.setPadding(dp(4), dp(36), 0, 0);
        tip.setTextIsSelectable(false);
        list.addView(tip);

        // Fokus wiederherstellen
        View target = focusTag != null ? list.findViewWithTag(focusTag) : null;
        if (target == null) target = list.findViewWithTag(on ? "redir" : "svc");
        if (target != null) target.requestFocus();
    }

    private void openAccessibility() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (Exception e) {
            new AlertDialog.Builder(this)
                    .setTitle("Bedienungshilfen nicht gefunden")
                    .setMessage("Dein Fernseher zeigt diese Seite nicht direkt an. Suche in den Einstellungen nach "
                            + "„Bedienungshilfen“ oder „Accessibility“ und schalte dort „Knopf“ ein.\n\n"
                            + "Alternativ per ADB:\nadb shell settings put secure enabled_accessibility_services "
                            + "app.knopf.tv/app.knopf.tv.KnopfService\nadb shell settings put secure accessibility_enabled 1")
                    .setPositiveButton("OK", null)
                    .show();
        }
    }

    // ------------------------------------------------------------------ Taste einlernen

    private void learnKey() {
        learnDialog = new AlertDialog.Builder(this)
                .setTitle("Drücke jetzt die Taste")
                .setMessage("Drücke auf der Fernbedienung die Taste, die du belegen möchtest (z. B. den YouTube-Knopf).\n\n"
                        + "Wartet 15 Sekunden. Abbrechen mit „Zurück“.")
                .setOnDismissListener(d -> KnopfService.stopLearning())
                .create();
        learnDialog.show();
        final long started = System.currentTimeMillis();
        KnopfService.learn(code -> {
            if (learnDialog != null) {
                learnDialog.setOnDismissListener(null);
                learnDialog.dismiss();
            }
            pickApp(Store.keyName(code) + " öffnet …", pkg -> {
                Store.setMapping(this, code, pkg);
                toast(Store.keyName(code) + " öffnet jetzt " + Store.appName(this, pkg));
                build();
            });
        });
        handler.postDelayed(() -> {
            if (learnDialog != null && learnDialog.isShowing() && System.currentTimeMillis() - started >= 15_000) {
                learnDialog.dismiss();
                new AlertDialog.Builder(this)
                        .setTitle("Keine Taste erkannt")
                        .setMessage("Diese Taste wird vom Fernseher selbst verarbeitet und erreicht keine App. "
                                + "Für den YouTube-Knopf nutze stattdessen oben die YouTube-Umleitung – die klappt trotzdem.")
                        .setPositiveButton("OK", null)
                        .show();
            }
        }, 15_100);
    }

    private void editMapping(int code) {
        new AlertDialog.Builder(this)
                .setTitle(Store.keyName(code))
                .setItems(new String[]{"Andere App wählen", "Belegung entfernen"}, (d, which) -> {
                    if (which == 0) {
                        pickApp(Store.keyName(code) + " öffnet …", pkg -> {
                            Store.setMapping(this, code, pkg);
                            build();
                        });
                    } else {
                        Store.setMapping(this, code, null);
                        build();
                    }
                })
                .show();
    }

    private interface Picked {
        void on(String pkg);
    }

    private void pickApp(String title, Picked picked) {
        List<Store.App> apps = Store.launchableApps(this);
        String[] labels = new String[apps.size()];
        for (int i = 0; i < apps.size(); i++) labels[i] = apps.get(i).label;
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setItems(labels, (d, which) -> picked.on(apps.get(which).pkg))
                .show();
    }

    // ------------------------------------------------------------------ Bausteine

    private void section(String s) {
        TextView t = text(16, ACCENT, true);
        t.setText(s);
        t.setPadding(dp(4), dp(28), 0, dp(8));
        list.addView(t);
    }

    private void note(String s) {
        TextView t = text(14, TEXT2, false);
        t.setText(s);
        t.setLineSpacing(dp(3), 1f);
        t.setPadding(dp(4), 0, dp(120), dp(10));
        list.addView(t);
    }

    private void row(String label, String value, String tag, Runnable click) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setFocusable(true);
        r.setClickable(true);
        r.setTag(tag);
        r.setPadding(dp(20), dp(16), dp(20), dp(16));
        TextView l = text(17, 0xFFF1F1F1, false);
        l.setText(label);
        r.addView(l, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView v = text(15, TEXT2, false);
        v.setText(value);
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-2, -2);
        vlp.leftMargin = dp(24);
        r.addView(v, vlp);
        r.setOnFocusChangeListener((view, has) -> {
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(dp(12));
            g.setColor(has ? Color.WHITE : 0x00000000);
            r.setBackground(g);
            l.setTextColor(has ? Color.BLACK : 0xFFF1F1F1);
            v.setTextColor(has ? 0xFF444444 : TEXT2);
        });
        r.setOnClickListener(view -> click.run());
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(2);
        list.addView(r, lp);
    }

    private TextView text(float sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setTypeface(Typeface.create(bold ? "sans-serif-medium" : "sans-serif", Typeface.NORMAL));
        return t;
    }

    private void toast(String s) {
        android.widget.Toast.makeText(this, s, android.widget.Toast.LENGTH_LONG).show();
    }

    private int dp(float v) {
        return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }
}
