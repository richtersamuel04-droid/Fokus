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

    /** Hakt den heutigen Tag ab oder nimmt den Haken wieder weg. */
    static void toggleToday(Context c) {
        try {
            String raw = Prefs.p(c).getString(KEY, "");
            JSONObject o;
            if (raw.isEmpty()) {
                o = new JSONObject();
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
            } else {
                o = new JSONObject(raw);
            }
            LocalDate start = LocalDate.parse(o.getString("start"));
            long days = ChronoUnit.DAYS.between(start, LocalDate.now());
            if (days < 0 || days >= 26 * 7) return;
            JSONArray d = o.getJSONArray("weeks").getJSONObject((int) (days / 7)).getJSONArray("d");
            int k = (int) (days % 7);
            d.put(k, d.optInt(k) != 0 ? 0 : 1);
            Prefs.p(c).edit().putString(KEY, o.toString()).apply();
        } catch (Exception ignored) {
        }
    }
}
