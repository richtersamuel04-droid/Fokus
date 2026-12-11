package de.fokus.app;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** „Sechs Monate Fokus“: Halbjahres-Planer, Haken liegen nur auf dem Handy. */
public class PlannerActivity extends Activity {

    static final String KEY = "planer_json";

    private WebView web;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().setNavigationBarColor(Color.BLACK);
        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        web.addJavascriptInterface(new Bridge(getApplicationContext()), "Fokus");
        setContentView(web);
        web.loadUrl("file:///android_asset/planer.html");
        Protokoll.log(this, "PLANER", "Planer geöffnet");
    }

    @Override
    public void finish() {
        super.finish();
        Ui.close(this);
    }

    /** „Zurück“ geht im Einrichtungs-Assistenten erst einen Schritt zurück, dann raus. */
    @Override
    public void onBackPressed() {
        if (web == null) {
            super.onBackPressed();
            return;
        }
        web.evaluateJavascript("(window.fokusBack&&fokusBack())?'1':'0'", v -> {
            if (!"\"1\"".equals(v)) finish();
        });
    }

    @Override
    protected void onDestroy() {
        if (web != null) web.destroy();
        super.onDestroy();
    }

    static final class Bridge {
        private final Context c;
        Bridge(Context c) { this.c = c; }

        @JavascriptInterface
        public String load() {
            return Prefs.p(c).getString(KEY, "");
        }

        @JavascriptInterface
        public void save(String json) {
            if (json != null && json.length() < 200_000) {
                Prefs.p(c).edit().putString(KEY, json).apply();
            }
        }
    }

    /** Kurzer Stand für den Homescreen: {Zeile 1, Zeile 2, heute abgehakt ? "1" : "0"} oder null. */
    static String[] summary(Context c) {
        try {
            String raw = Prefs.p(c).getString(KEY, "");
            LocalDate start = LocalDate.parse("2026-12-07");
            JSONObject o = raw.isEmpty() ? null : new JSONObject(raw);
            if (o != null && o.has("start")) start = LocalDate.parse(o.getString("start"));
            LocalDate today = LocalDate.now();
            long days = ChronoUnit.DAYS.between(start, today);
            if (days < 0) return new String[]{"Startet am " + start.getDayOfMonth() + "." + start.getMonthValue() + ".", "", "0"};
            int week = (int) (days / 7);
            if (week >= 26) return new String[]{"Sechs Monate geschafft", "", "0"};
            int dow = (int) (days % 7);
            int done = 0;
            boolean todayOn = false;
            String goal = "";
            if (o != null) {
                JSONObject w = o.getJSONArray("weeks").getJSONObject(week);
                JSONArray d = w.getJSONArray("d");
                for (int i = 0; i < d.length(); i++) if (d.optInt(i) != 0) done++;
                todayOn = d.optInt(dow) != 0;
                goal = w.optString("goal", "").trim();
            }
            String line1 = "Woche " + (week + 1) + " von 26  ·  " + done + "/7";
            return new String[]{line1, goal, todayOn ? "1" : "0"};
        } catch (Exception e) {
            return null;
        }
    }

    /** Leerer Planer im selben Format wie planer.html. */
    static JSONObject blank() throws org.json.JSONException {
        JSONObject o = new JSONObject();
        o.put("start", "2026-12-07");
        JSONArray goals = new JSONArray();
        for (int i = 0; i < 6; i++) goals.put("");
        o.put("goals", goals);
        JSONArray weeks = new JSONArray();
        for (int i = 0; i < 26; i++) {
            JSONObject w = new JSONObject();
            w.put("goal", "");
            JSONArray d = new JSONArray();
            for (int j = 0; j < 7; j++) d.put(0);
            w.put("d", d);
            w.put("done", 0);
            weeks.put(w);
        }
        o.put("weeks", weeks);
        o.put("tasks", new JSONArray());
        return o;
    }

    static JSONObject loadObj(Context c) {
        try {
            String raw = Prefs.p(c).getString(KEY, "");
            return raw.isEmpty() ? blank() : new JSONObject(raw);
        } catch (Exception e) {
            return null;
        }
    }

    static LocalDate start(JSONObject o) {
        try {
            return LocalDate.parse(o.optString("start", "2026-12-07"));
        } catch (Exception e) {
            return LocalDate.parse("2026-12-07");
        }
    }

    /** Hakt den heutigen Tag ab oder nimmt den Haken wieder weg. */
    static void toggleToday(Context c) {
        try {
            JSONObject o = loadObj(c);
            if (o == null) return;
            LocalDate start = start(o);
            long days = ChronoUnit.DAYS.between(start, LocalDate.now());
            if (days < 0 || days >= 26 * 7) return;
            JSONArray d = o.getJSONArray("weeks").getJSONObject((int) (days / 7)).getJSONArray("d");
            int k = (int) (days % 7);
            d.put(k, d.optInt(k) != 0 ? 0 : 1);
            Prefs.p(c).edit().putString(KEY, o.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    // ---------- Aufgaben und Meilensteine (mit Datum) ----------

    static final class Task {
        String id, text;
        LocalDate date;
        boolean milestone, done;
    }

    /** Alle Aufgaben, nach Datum sortiert. */
    static List<Task> tasks(Context c) {
        List<Task> out = new ArrayList<>();
        JSONObject o = loadObj(c);
        if (o == null) return out;
        JSONArray a = o.optJSONArray("tasks");
        if (a == null) return out;
        for (int i = 0; i < a.length(); i++) {
            JSONObject t = a.optJSONObject(i);
            if (t == null) continue;
            try {
                Task k = new Task();
                k.id = t.optString("id", String.valueOf(i));
                k.text = t.optString("t", "").trim();
                k.date = LocalDate.parse(t.getString("date"));
                k.milestone = t.optInt("ms") != 0;
                k.done = t.optInt("done") != 0;
                if (!k.text.isEmpty()) out.add(k);
            } catch (Exception ignored) {
            }
        }
        Collections.sort(out, (x, y) -> x.date.compareTo(y.date));
        return out;
    }

    static void toggleTask(Context c, String id) {
        try {
            JSONObject o = loadObj(c);
            JSONArray a = o == null ? null : o.optJSONArray("tasks");
            if (a == null) return;
            for (int i = 0; i < a.length(); i++) {
                JSONObject t = a.optJSONObject(i);
                if (t != null && id.equals(t.optString("id"))) {
                    t.put("done", t.optInt("done") != 0 ? 0 : 1);
                    break;
                }
            }
            Prefs.p(c).edit().putString(KEY, o.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    /** Ansicht auf der „Heute“-Seite: 0 = kompakte Zeile, 1 = Zeitstrahl, 2 = Ring + Wochenliste. */
    static final String STYLE_KEY = "planer_stil";
    static final String[] STYLE_NAMES = {"Kompakte Zeile", "Zeitstrahl mit Meilensteinen", "Ring + Wochenliste"};

    static int style(Context c) {
        return Prefs.p(c).getInt(STYLE_KEY, 2);
    }

    static void setStyle(Context c, int s) {
        Prefs.p(c).edit().putInt(STYLE_KEY, s).apply();
    }
}
