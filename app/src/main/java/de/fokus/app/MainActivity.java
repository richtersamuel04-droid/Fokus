package de.fokus.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.AppOpsManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import static de.fokus.app.SettingsViews.*;

/**
 * Einstellungen im Stil einer gruppierten Liste: Statuskarte oben, darunter
 * Schutz, Homescreen, Tagesrhythmus (mit 24-h-Balken), Seite „Heute“ (mit
 * Vorschaubildern), Aussehen und Hilfe.
 */
public class MainActivity extends Activity {

    private static final int PICK_CONTACT = 42;
    private static final int MAX_HOME_APPS = Prefs.MAX_HOME_APPS;
    private static final int[] QUIET = {-1, 6, 7, 8, 9, 10};
    private static final int[] EVENING = {-1, 20, 21, 22, 23};

    private ScrollView scroll;
    private LinearLayout box;
    private int accent;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);
        scroll = new ScrollView(this);
        scroll.setBackgroundColor(BG);
        scroll.setVerticalScrollBarEnabled(false);
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), dp(52), dp(16), dp(40));
        scroll.addView(box);
        setContentView(scroll);
    }

    @Override
    protected void onResume() {
        super.onResume();
        build();
    }

    /** Baut die ganze Seite neu auf (nach jeder Änderung), die Scrollposition bleibt. */
    private void build() {
        int y = scroll.getScrollY();
        box.removeAllViews();
        accent = Game.accent(this);
        boolean blocker = isBlockerOn();

        TextView title = text("Einstellungen", 32, TEXT);
        title.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        title.setPadding(dp(4), 0, dp(4), dp(2));
        box.addView(title);
        TextView sub = text("Weniger Ablenkung, mehr geschafft.", 14, SUB);
        sub.setPadding(dp(4), 0, dp(4), 0);
        box.addView(sub);

        statusCard(blocker);

        // ---------- Schutz ----------
        LinearLayout c = group("Schutz");
        row(c, "Bedienungshilfe", null, blocker ? "Eingeschaltet" : "Einschalten",
                blocker ? accent : WARN,
                () -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        if (!blocker) {
            row(c, "Schalter gesperrt?", "App-Info → ⋮ → „Eingeschränkte Einstellungen zulassen“", null, 0,
                    () -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.parse("package:" + getPackageName()))));
        }
        switchRow(c, "Immer Gefolgt-Feed", "Instagram startet ohne Vorschläge",
                Prefs.followFeed(this), on -> Prefs.setFollowFeed(this, on));
        switchRow(c, "Vorschläge sperren", "Notlösung, falls das Umschalten scheitert",
                Prefs.suggestBlock(this), on -> Prefs.setSuggestBlock(this, on));
        end(c);

        // ---------- Homescreen ----------
        c = group("Homescreen");
        row(c, "Apps auf dem Homescreen", null, Prefs.homeApps(this).size() + " von " + MAX_HOME_APPS, SUB, () -> {
            Intent i = new Intent(this, AppListActivity.class);
            i.putExtra(AppListActivity.EXTRA_PICK, true);
            Ui.open(this, i);
        });
        row(c, "Schnellkontakte", null, QuickContacts.all(this).size() + " von " + QuickContacts.MAX, SUB,
                this::contactsDialog);
        row(c, "Gesten", null, "3 aktiv", SUB, () -> info("Gesten",
                "Nach oben wischen: Alle Apps\nNach unten wischen: Benachrichtigungen\n"
                        + "Doppeltipp auf eine leere Stelle: Bildschirm aus (braucht den aktiven Reels-Block)\n\n"
                        + "Lange drücken auf dem Homescreen öffnet diese Einstellungen."));
        boolean home = isDefaultHome();
        row(c, "Als Startbildschirm", null, home ? "Festgelegt" : "Festlegen", home ? accent : WARN,
                () -> startActivity(new Intent(Settings.ACTION_HOME_SETTINGS)));
        end(c);

        // ---------- Tagesrhythmus ----------
        groupTitle("Tagesrhythmus");
        rhythm();

        // ---------- Seite „Heute“ ----------
        groupTitle("Seite „Heute“");
        plannerPreviews();
        c = card();
        boolean cal = checkSelfPermission(android.Manifest.permission.READ_CALENDAR) == PackageManager.PERMISSION_GRANTED;
        row(c, "Kalender", "Termine und nächster Termin", cal ? "Erlaubt" : "Erlauben", cal ? accent : WARN, () -> {
            if (cal) toast("Kalender ist schon erlaubt");
            else requestPermissions(new String[]{android.Manifest.permission.READ_CALENDAR}, 1);
        });
        boolean usage = usageAllowed();
        row(c, "Bildschirmzeit", "Nutzungsdatenzugriff → Fokus", usage ? "Erlaubt" : "Freigeben",
                usage ? accent : WARN, () -> startActivity(new Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)));
        row(c, "Sechs-Monats-Planer öffnen", null, null, 0,
                () -> Ui.open(this, new Intent(this, PlannerActivity.class)));
        end(c);

        // ---------- Aussehen ----------
        c = group("Aussehen");
        colorRow(c);
        switchRow(c, "Jeden Tag neue Farbe", null, Game.autoColor(this), on -> {
            Game.setAutoColor(this, on);
            build();
        });
        end(c);

        // ---------- Hilfe ----------
        c = group("Hilfe");
        long kb = Protokoll.size(this) / 1024;
        switchRow(c, "Aufzeichnung", kb + " KB · nur technische Daten, keine Inhalte",
                Protokoll.on(this), on -> {
                    Protokoll.setOn(this, on);
                    build();
                });
        row(c, "Protokoll an Claude schicken", null, null, 0, () -> {
            Intent send = new Intent(Intent.ACTION_SEND);
            send.setType("text/plain");
            send.putExtra(Intent.EXTRA_SUBJECT, "Fokus-Protokoll");
            send.putExtra(Intent.EXTRA_TEXT, Protokoll.text(this));
            startActivity(Intent.createChooser(send, "Protokoll teilen"));
        });
        row(c, "Protokoll kopieren", null, null, 0, () -> {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            String t = Protokoll.text(this);
            if (t.length() > 90_000) t = t.substring(t.length() - 90_000);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("Fokus-Protokoll", t));
            toast("Kopiert – jetzt bei Claude einfügen");
        });
        row(c, "Protokoll leeren", null, null, 0, () -> {
            Protokoll.clear(this);
            build();
        });
        row(c, "Tipp: Graustufen", null, null, 0, () -> info("Graustufen",
                "Ein graues Handy lockt viel weniger.\n\nSamsung: Einstellungen → Digital Wellbeing → "
                        + "Schlafenszeitmodus → Graustufen (auch dauerhaft per Zeitplan).\n\n"
                        + "Andere Handys: Bedienungshilfen → Farbkorrektur/Graustufen."));
        end(c);

        TextView ver = text("Fokus " + versionName(), 12, HEAD);
        ver.setGravity(Gravity.CENTER);
        ver.setPadding(0, dp(28), 0, 0);
        box.addView(ver);

        scroll.post(() -> scroll.scrollTo(0, y));
    }

    // ---------- Statuskarte ----------

    private void statusCard(boolean on) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackground(round(CARD, 18));
        card.setPadding(dp(18), dp(18), dp(18), dp(18));
        int col = on ? accent : WARN;

        TextView icon = text(on ? "✓" : "!", 20, col);
        icon.setGravity(Gravity.CENTER);
        icon.setBackground(oval((col & 0x00FFFFFF) | 0x24000000));
        card.addView(icon, new LinearLayout.LayoutParams(dp(44), dp(44)));

        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(14), 0, 0, 0);
        TextView t = text(on ? "Reels-Block aktiv" : "Reels-Block aus", 16, TEXT);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        texts.addView(t);
        String detail = on
                ? Prefs.blockCount(this) + "× blockiert" + (Prefs.followFeed(this) ? " · Instagram startet im Gefolgt-Feed" : "")
                : "Antippen und „Fokus Reels-Block“ einschalten";
        TextView d = text(detail, 13, SUB);
        d.setPadding(0, dp(2), 0, 0);
        texts.addView(d);
        card.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));

        if (!on) {
            ripple(card);
            card.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(22);
        box.addView(card, lp);
    }

    // ---------- Tagesrhythmus: Balken + zwei Stepper ----------

    private void rhythm() {
        int q = Game.quietUntil(this), e = Game.eveningFrom(this);

        SettingsViews.RhythmBar bar = new SettingsViews.RhythmBar(this);
        bar.set(q, e, accent);
        box.addView(bar, new LinearLayout.LayoutParams(-1, dp(40)));

        LinearLayout scale = new LinearLayout(this);
        scale.setPadding(dp(2), dp(6), dp(2), 0);
        String[] marks = {"0", "6", "12", "18", "24"};
        for (int i = 0; i < marks.length; i++) {
            TextView m = text(marks[i], 11, HEAD);
            m.setGravity(i == 0 ? Gravity.START : i == marks.length - 1 ? Gravity.END : Gravity.CENTER);
            scale.addView(m, new LinearLayout.LayoutParams(0, -2, 1));
        }
        box.addView(scale);

        LinearLayout c = card();
        ((LinearLayout.LayoutParams) c.getLayoutParams()).topMargin = dp(12);
        stepper(c, "Ruhiger Start", "Bis dahin nur Uhr, Termine und deine Apps",
                q < 0 ? "Aus" : "bis " + q + ":00", QUIET, q, v -> Game.setQuietUntil(this, v));
        stepper(c, "Abendmodus", "Gedimmt und ruhiger bis 5 Uhr früh",
                e < 0 ? "Aus" : "ab " + e + ":00", EVENING, e, v -> Game.setEveningFrom(this, v));
        end(c);
    }

    private interface IntSetter { void set(int v); }

    private void stepper(LinearLayout card, String title, String sub, String value, int[] steps, int cur, IntSetter set) {
        int idx = 0;
        for (int i = 0; i < steps.length; i++) if (steps[i] == cur) idx = i;
        final int at = idx;

        LinearLayout r = rowBase(card);
        r.addView(labels(title, sub), new LinearLayout.LayoutParams(0, -2, 1));
        r.addView(roundButton("−", "Früher", at > 0, () -> { set.set(steps[at - 1]); build(); }));
        TextView v = text(value, 15, TEXT);
        v.setGravity(Gravity.CENTER);
        v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        r.addView(v, new LinearLayout.LayoutParams(dp(76), -2));
        r.addView(roundButton("+", "Später", at < steps.length - 1, () -> { set.set(steps[at + 1]); build(); }));
    }

    private TextView roundButton(String sign, String desc, boolean enabled, Runnable action) {
        TextView b = text(sign, 20, enabled ? TEXT : 0xFF5A5A60);
        b.setGravity(Gravity.CENTER);
        b.setBackground(oval(LINE));
        b.setContentDescription(desc);
        b.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        if (enabled) {
            b.setOnClickListener(x -> action.run());
        }
        b.setEnabled(enabled);
        return b;
    }

    // ---------- Sechs Monate: Vorschaubilder ----------

    private void plannerPreviews() {
        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.HORIZONTAL);
        int sel = PlannerActivity.style(this);
        String[] names = {"Kompakt", "Zeitstrahl", "Ring + Woche"};
        for (int i = 0; i < 3; i++) {
            final int s = i;
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setPadding(dp(12), dp(10), dp(12), dp(12));
            GradientDrawable bg = round(CARD, 14);
            bg.setStroke(dp(2), i == sel ? accent : CARD);
            cell.setBackground(bg);
            SettingsViews.PlannerPreview pv = new SettingsViews.PlannerPreview(this, i);
            pv.accent = accent;
            cell.addView(pv, new LinearLayout.LayoutParams(-1, dp(56)));
            TextView n = text(names[i], 12, i == sel ? TEXT : SUB);
            n.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            n.setPadding(0, dp(6), 0, 0);
            cell.addView(n);
            cell.setContentDescription("Ansicht " + names[i] + (i == sel ? ", ausgewählt" : ""));
            ripple(cell);
            cell.setOnClickListener(v -> {
                PlannerActivity.setStyle(this, s);
                build();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            if (i > 0) lp.leftMargin = dp(10);
            grid.addView(cell, lp);
        }
        box.addView(grid);
        TextView hint = text("Antippen wählt, was auf „Heute“ zu sehen ist.", 12, HEAD);
        hint.setPadding(dp(16), dp(8), dp(16), 0);
        box.addView(hint);
    }

    // ---------- Aussehen ----------

    private void colorRow(LinearLayout card) {
        LinearLayout r = rowBase(card);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(dp(16), dp(14), dp(16), dp(10));
        int current = Game.colorIndex(this);
        boolean auto = Game.autoColor(this);

        LinearLayout head = new LinearLayout(this);
        head.addView(text("Akzentfarbe", 15, TEXT), new LinearLayout.LayoutParams(0, -2, 1));
        head.addView(text(Content.COLOR_NAMES[current], 14, accent));
        r.addView(head, new LinearLayout.LayoutParams(-1, -2));

        // Raster mit 5 Farben pro Zeile, jeder Punkt hat 44 dp Tippfläche.
        final int perRow = 5;
        LinearLayout line = null;
        for (int i = 0; i < Content.COLORS.length; i++) {
            if (i % perRow == 0) {
                line = new LinearLayout(this);
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, dp(48));
                if (i == 0) llp.topMargin = dp(8);
                r.addView(line, llp);
            }
            final int idx = i;
            android.widget.FrameLayout cell = new android.widget.FrameLayout(this);
            View dot = new View(this);
            GradientDrawable g = oval(Content.COLORS[i]);
            if (i == current) g.setStroke(dp(3), 0xFFFFFFFF);
            dot.setBackground(g);
            dot.setAlpha(auto && i != current ? 0.35f : 1f);
            cell.addView(dot, new android.widget.FrameLayout.LayoutParams(dp(34), dp(34), Gravity.CENTER));
            cell.setContentDescription(Content.COLOR_NAMES[i] + (i == current ? ", ausgewählt" : ""));
            cell.setOnClickListener(v -> {
                Game.setAutoColor(this, false);
                Game.setColorIndex(this, idx);
                build();
            });
            line.addView(cell, new LinearLayout.LayoutParams(0, -1, 1));
        }
        // letzte Zeile auffüllen, damit die Punkte in Spalten stehen
        for (int i = Content.COLORS.length % perRow; i > 0 && i < perRow; i++) {
            line.addView(new View(this), new LinearLayout.LayoutParams(0, -1, 1));
        }
    }

    // ---------- Dialoge ----------

    private void contactsDialog() {
        java.util.List<String[]> list = QuickContacts.all(this);
        String[] items = new String[list.size()];
        for (int i = 0; i < items.length; i++) items[i] = list.get(i)[0] + "   " + list.get(i)[1];
        AlertDialog.Builder b = new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("Schnellkontakte");
        if (items.length == 0) b.setMessage("Noch keine Kontakte. Auf dem Homescreen: antippen = Anrufen oder WhatsApp.");
        else b.setItems(items, (d, which) -> new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(list.get(which)[0] + " entfernen?")
                .setPositiveButton("Entfernen", (d2, w2) -> {
                    QuickContacts.remove(this, which);
                    build();
                })
                .setNegativeButton("Abbrechen", null)
                .show());
        if (list.size() < QuickContacts.MAX) {
            b.setPositiveButton("Hinzufügen", (d, w) -> {
                try {
                    startActivityForResult(new Intent(Intent.ACTION_PICK,
                            android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI), PICK_CONTACT);
                } catch (Exception ignored) {
                }
            });
        }
        b.setNegativeButton("Fertig", null).show();
    }

    private void info(String title, String msg) {
        new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle(title).setMessage(msg).setPositiveButton("OK", null).show();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != PICK_CONTACT || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        String[] proj = {
                android.provider.ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                android.provider.ContactsContract.CommonDataKinds.Phone.NUMBER};
        try (android.database.Cursor c = getContentResolver().query(data.getData(), proj, null, null, null)) {
            if (c != null && c.moveToFirst()) QuickContacts.add(this, c.getString(0), c.getString(1));
        } catch (Exception ignored) {
        }
        build();
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        build();
    }

    // ---------- Bausteine der Liste ----------

    private void groupTitle(String s) {
        TextView t = text(s.toUpperCase(java.util.Locale.GERMAN), 12, HEAD);
        t.setLetterSpacing(0.05f);
        t.setPadding(dp(16), dp(28), dp(16), dp(8));
        box.addView(t);
    }

    private LinearLayout group(String title) {
        groupTitle(title);
        return card();
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(CARD, 14));
        c.setClipToOutline(true);
        box.addView(c, new LinearLayout.LayoutParams(-1, -2));
        return c;
    }

    /** Entfernt die Trennlinie unter der letzten Zeile einer Karte. */
    private void end(LinearLayout card) {
        int n = card.getChildCount();
        if (n > 0 && "sep".equals(card.getChildAt(n - 1).getTag())) card.removeViewAt(n - 1);
    }

    private LinearLayout rowBase(LinearLayout card) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setMinimumHeight(dp(52));
        r.setPadding(dp(16), dp(8), dp(16), dp(8));
        card.addView(r, new LinearLayout.LayoutParams(-1, -2));
        View sep = new View(this);
        sep.setTag("sep");
        sep.setBackgroundColor(LINE);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1) / 2));
        lp.leftMargin = dp(16);
        card.addView(sep, lp);
        return r;
    }

    private LinearLayout labels(String title, String sub) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.addView(text(title, 15, TEXT));
        if (sub != null) {
            TextView s = text(sub, 12, SUB);
            s.setPadding(0, dp(2), dp(8), 0);
            l.addView(s);
        }
        return l;
    }

    private void row(LinearLayout card, String title, String sub, String value, int valueColor, Runnable action) {
        LinearLayout r = rowBase(card);
        r.addView(labels(title, sub), new LinearLayout.LayoutParams(0, -2, 1));
        if (value != null) {
            TextView v = text(value, 14, valueColor);
            v.setPadding(dp(8), 0, dp(8), 0);
            r.addView(v);
        }
        r.addView(text("›", 20, 0xFF5A5A60));
        ripple(r);
        r.setOnClickListener(x -> action.run());
    }

    private interface Toggle { void set(boolean on); }

    private void switchRow(LinearLayout card, String title, String sub, boolean checked, Toggle t) {
        LinearLayout r = rowBase(card);
        r.addView(labels(title, sub), new LinearLayout.LayoutParams(0, -2, 1));
        Switch s = new Switch(this);
        s.setChecked(checked);
        s.setContentDescription(title);
        int[][] states = {{android.R.attr.state_checked}, {}};
        s.setThumbTintList(new ColorStateList(states, new int[]{0xFFFFFFFF, 0xFFD0D0D4}));
        s.setTrackTintList(new ColorStateList(states, new int[]{accent, 0xFF5A5A60}));
        s.setOnCheckedChangeListener((b, on) -> t.set(on));
        r.addView(s);
        r.setOnClickListener(x -> s.toggle());
    }

    // ---------- Hilfsfunktionen ----------

    private int dp(int v) { return Ui.dp(this, v); }

    private TextView text(String s, int sp, int color) { return Ui.text(this, s, sp, color); }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_SHORT).show(); }

    private GradientDrawable round(int color, int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private GradientDrawable oval(int color) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    private void ripple(View v) {
        TypedValue tv = new TypedValue();
        getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true);
        v.setForeground(getDrawable(tv.resourceId));
    }

    private String versionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            return "";
        }
    }

    private boolean isBlockerOn() {
        String enabled = Settings.Secure.getString(getContentResolver(),
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (enabled == null) return false;
        ComponentName cn = new ComponentName(this, ReelsBlockerService.class);
        String all = enabled.toLowerCase();
        return all.contains(cn.flattenToString().toLowerCase())
                || all.contains(cn.flattenToShortString().toLowerCase());
    }

    private boolean isDefaultHome() {
        Intent i = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME);
        ResolveInfo ri = getPackageManager().resolveActivity(i, PackageManager.MATCH_DEFAULT_ONLY);
        return ri != null && ri.activityInfo != null && getPackageName().equals(ri.activityInfo.packageName);
    }

    private boolean usageAllowed() {
        AppOpsManager ops = (AppOpsManager) getSystemService(APP_OPS_SERVICE);
        return ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), getPackageName())
                == AppOpsManager.MODE_ALLOWED;
    }

    @Override
    public void finish() {
        super.finish();
        Ui.close(this);
    }
}
