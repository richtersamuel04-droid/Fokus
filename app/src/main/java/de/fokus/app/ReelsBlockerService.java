package de.fokus.app;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Rect;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;
import android.widget.Toast;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Beobachtet nur Instagram. Sobald Reels sichtbar sind (Reels-Tab oder
 * Vollbild-Reels aus Feed/DMs), wird man sofort zurückgeschickt.
 */
public class ReelsBlockerService extends AccessibilityService {

    private static final String IG = "com.instagram.android";

    /** Ansichten, die nur im Reels-Player vorkommen. */
    private static final String[] REELS_VIEW_IDS = {
            IG + ":id/clips_viewer_view_pager",
            IG + ":id/clips_viewer_container",
            IG + ":id/clips_video_container",
            IG + ":id/root_clips_layout",
            IG + ":id/clips_swipe_refresh_container",
    };
    private static final String REELS_TAB_ID = IG + ":id/clips_tab";
    private static final String FEED_TAB_ID = IG + ":id/feed_tab";

    private static final int NONE = 0, PLAYER = 1, TAB = 2;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean checkPending = false;
    private long lastBlock = 0;
    private long lastToast = 0;
    private final StringBuilder lastBig = new StringBuilder();
    private String lastReason = "", lastSummary = "";

    private final Runnable check = () -> {
        checkPending = false;
        try {
            List<AccessibilityNodeInfo> roots = instagramRoots();
            if (roots.isEmpty()) {
                Protokoll.log(this, "REELS", "Ereignis da, aber kein Instagram-Fenster lesbar");
                return;
            }
            if (Game.focusActive(this)) {
                Protokoll.log(this, "REELS", "Fokusblock aktiv → Instagram geschlossen");
                blockAll();
                return;
            }
            boolean diag = Diagnose.on(this);
            for (AccessibilityNodeInfo root : roots) {
                lastBig.setLength(0);
                lastReason = "";
                int where = detectReels(root, diag);
                if (where != NONE) {
                    Protokoll.log(this, "REELS", "ERKANNT (" + (where == PLAYER ? "Player" : "Tab") + ") durch: "
                            + lastReason + " | Fenster: " + roots.size());
                    block(root, where);
                    return;
                }
            }
            // Vorschläge gar nicht erst sehen: Startfeed → „Gefolgt“-Feed (nur Accounts, denen man folgt).
            boolean follow = Prefs.followFeed(this);
            if (follow) {
                for (AccessibilityNodeInfo root : roots) {
                    if (handleFollowing(root)) return;
                }
            }
            // Notlösung: alte Vorschlags-Sperre, wenn das Umschalten nicht klappt oder ausgeschaltet ist.
            if (!Prefs.suggestBlock(this) || (follow && !followingBroken())) return;
            for (AccessibilityNodeInfo root : roots) {
                AccessibilityNodeInfo label = findSuggestion(root);
                if (label != null) {
                    blockSuggestion(label);
                    return;
                }
            }
            if (Protokoll.on(this)) {
                String sum = "kein Reel erkannt | Fenster: " + roots.size() + " | große Ansichten: "
                        + (lastBig.length() == 0 ? "–" : lastBig.toString());
                if (!sum.equals(lastSummary)) {
                    lastSummary = sum;
                    Protokoll.log(this, "REELS", sum);
                }
            }
        } catch (Exception e) {
            Protokoll.fehler(this, "Reels-Prüfung", e);
        }
    };

    /** Alle sichtbaren Instagram-Fenster (nicht nur das aktive). */
    private List<AccessibilityNodeInfo> instagramRoots() {
        List<AccessibilityNodeInfo> out = new ArrayList<>();
        try {
            for (AccessibilityWindowInfo w : getWindows()) {
                AccessibilityNodeInfo r = w.getRoot();
                if (r != null && r.getPackageName() != null && IG.equals(r.getPackageName().toString())) out.add(r);
            }
        } catch (Exception ignored) {
        }
        if (out.isEmpty()) {
            AccessibilityNodeInfo r = getRootInActiveWindow();
            if (r != null && r.getPackageName() != null && IG.equals(r.getPackageName().toString())) out.add(r);
        }
        return out;
    }

    private long lastEventLog = 0;

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (event.getPackageName() == null) return;
        if (!IG.equals(event.getPackageName().toString())) return;
        long t = SystemClock.uptimeMillis();
        if (t - lastEventLog > 10_000) {
            lastEventLog = t;
            Protokoll.log(this, "DIENST", "Instagram-Ereignis empfangen (Typ " + event.getEventType() + ")");
        }
        if (event.getEventType() == AccessibilityEvent.TYPE_VIEW_SCROLLED) noteScroll(event);
        if (!checkPending) {
            checkPending = true;
            handler.postDelayed(check, 100);
        }
    }

    /**
     * Erkennung in drei Stufen:
     * 1. bekannte IDs des Reels-Players,
     * 2. jede sichtbare Ansicht mit "clips" in der ID, die fast den ganzen Bildschirm füllt
     *    (Vollbild-Reel aus Feed, DMs, Suche, Profil),
     * 3. ausgewählter Reels-Tab (per ID oder Name).
     */
    private int detectReels(AccessibilityNodeInfo root, boolean diag) {
        for (String id : REELS_VIEW_IDS) {
            if (anyVisible(root.findAccessibilityNodeInfosByViewId(id))) {
                lastReason = "bekannte ID " + id.substring(id.indexOf(":id/") + 4);
                return PLAYER;
            }
        }
        int screenH = getResources().getDisplayMetrics().heightPixels;
        Rect r = new Rect();
        ArrayDeque<AccessibilityNodeInfo> stack = new ArrayDeque<>();
        stack.push(root);
        int visited = 0;
        int result = NONE;
        while (!stack.isEmpty() && visited < 4000) {
            AccessibilityNodeInfo n = stack.pop();
            visited++;
            if (n == null) continue;
            String id = n.getViewIdResourceName();
            boolean visible = n.isVisibleToUser();
            if (visible) n.getBoundsInScreen(r);
            if (diag && id != null && visible) Diagnose.record(this, id, r.height() * 100 / Math.max(1, screenH), n.isSelected());

            if (visible && id != null) {
                String low = id.toLowerCase(Locale.ROOT);
                if (r.height() >= screenH * 0.5 && lastBig.length() < 600) {
                    lastBig.append(id.substring(id.indexOf(":id/") + 4)).append('(')
                            .append(r.height() * 100 / Math.max(1, screenH)).append("%) ");
                }
                if (low.contains("clips") && !low.contains("clips_tab") && r.height() >= screenH * 0.6) {
                    if (result == NONE) lastReason = "Vollbild-Ansicht " + id.substring(id.indexOf(":id/") + 4)
                            + " (" + (r.height() * 100 / Math.max(1, screenH)) + "%)";
                    result = PLAYER;
                    if (!diag) return result;
                }
                if (low.endsWith(":id/clips_tab") && n.isSelected()) {
                    if (result == NONE) {
                        result = TAB;
                        lastReason = "Reels-Tab ausgewählt";
                    }
                    if (!diag) return result;
                }
            }
            if (visible && n.isSelected()) {
                CharSequence cd = n.getContentDescription(), tx = n.getText();
                if ((cd != null && cd.toString().trim().equalsIgnoreCase("Reels"))
                        || (tx != null && tx.toString().trim().equalsIgnoreCase("Reels"))) {
                    if (result == NONE) {
                        result = TAB;
                        lastReason = "ausgewählter Knopf „Reels“";
                    }
                    if (!diag) return result;
                }
            }
            for (int i = n.getChildCount() - 1; i >= 0; i--) {
                AccessibilityNodeInfo child;
                try {
                    child = n.getChild(i);
                } catch (Exception e) {
                    child = null;
                }
                if (child != null) stack.push(child); // Instagram liefert manchmal leere Kinder
            }
        }
        return result;
    }

    private static boolean anyVisible(List<AccessibilityNodeInfo> nodes) {
        if (nodes == null) return false;
        for (AccessibilityNodeInfo n : nodes) {
            if (n != null && n.isVisibleToUser()) return true;
        }
        return false;
    }

    private void block(AccessibilityNodeInfo root, int where) {
        long now = SystemClock.uptimeMillis();
        if (now - lastBlock < 700) return;
        lastBlock = now;

        boolean done = false;
        if (where == TAB) {
            // Im Reels-Tab: zurück auf den normalen Feed
            List<AccessibilityNodeInfo> feed = root.findAccessibilityNodeInfosByViewId(FEED_TAB_ID);
            if (feed != null) {
                for (AccessibilityNodeInfo n : feed) {
                    if (n != null && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                        done = true;
                        break;
                    }
                }
            }
        }
        if (!done) performGlobalAction(GLOBAL_ACTION_BACK);
        Protokoll.log(this, "REELS", done ? "→ zum Feed gewechselt" : "→ Zurück gedrückt");

        Prefs.incBlockCount(this);
        if (now - lastToast > 4000) {
            lastToast = now;
            Toast.makeText(this, "Reels sind blockiert", Toast.LENGTH_SHORT).show();
        }
        // Nachprüfen: Falls man noch in Reels ist, wird erneut zurückgeschickt.
        handler.postDelayed(check, 800);
    }

    // ---------- Automatisch in den „Gefolgt“-Feed ----------

    private long menuUntil = 0, lastLogoClick = 0, lastFollowFail = 0;
    private int followFails = 0;

    private static boolean isFollowingText(CharSequence cs) {
        if (cs == null) return false;
        String s = cs.toString().trim().toLowerCase(Locale.GERMAN);
        return s.equals("gefolgt") || s.equals("following") || s.equals("folge ich");
    }

    private static boolean isFavoritesText(CharSequence cs) {
        if (cs == null) return false;
        String s = cs.toString().trim().toLowerCase(Locale.GERMAN);
        return s.equals("favoriten") || s.equals("favorites");
    }

    /** Ergebnis eines Durchlaufs durch das Instagram-Fenster. */
    private static class FeedScan {
        AccessibilityNodeInfo logo, menuFollowing;
        boolean menuFavorites, followingTitle, feedTabSelected, feedTabSeen;
    }

    private FeedScan scanFeed(AccessibilityNodeInfo root) {
        FeedScan f = new FeedScan();
        int screenH = getResources().getDisplayMetrics().heightPixels;
        Rect r = new Rect();
        ArrayDeque<AccessibilityNodeInfo> stack = new ArrayDeque<>();
        stack.push(root);
        int visited = 0;
        while (!stack.isEmpty() && visited < 4000) {
            AccessibilityNodeInfo n = stack.pop();
            visited++;
            if (n == null) continue;
            if (n.isVisibleToUser()) {
                n.getBoundsInScreen(r);
                String id = n.getViewIdResourceName();
                String low = id == null ? "" : id.toLowerCase(Locale.ROOT);
                CharSequence tx = n.getText(), cd = n.getContentDescription();
                if (low.endsWith(":id/feed_tab")) {
                    f.feedTabSeen = true;
                    if (n.isSelected()) f.feedTabSelected = true;
                }
                boolean inTopBar = r.top < screenH * 0.15 && r.bottom < screenH * 0.2;
                if (f.logo == null && inTopBar) {
                    String desc = cd == null ? "" : cd.toString().trim().toLowerCase(Locale.ROOT);
                    if (low.contains("title_logo") || low.contains("action_bar_logo")
                            || desc.equals("instagram") || desc.startsWith("instagram ")
                            || desc.startsWith("instagram,")) {
                        f.logo = n;
                    }
                }
                if (isFollowingText(tx) || isFollowingText(cd)) {
                    if (r.top < screenH * 0.12) f.followingTitle = true;
                    if (f.menuFollowing == null) f.menuFollowing = n;
                }
                if (isFavoritesText(tx) || isFavoritesText(cd)) f.menuFavorites = true;
            }
            for (int i = n.getChildCount() - 1; i >= 0; i--) {
                AccessibilityNodeInfo child;
                try {
                    child = n.getChild(i);
                } catch (Exception e) {
                    child = null;
                }
                if (child != null) stack.push(child);
            }
        }
        return f;
    }

    /** Klickt die Ansicht selbst oder den nächsten anklickbaren Elternteil. */
    private static boolean clickUp(AccessibilityNodeInfo n) {
        for (int i = 0; n != null && i < 5; i++) {
            if (n.isClickable() && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true;
            n = n.getParent();
        }
        return false;
    }

    /** Hat das Umschalten mehrmals nicht geklappt? Dann 10 Minuten lang die alte Sperre nutzen. */
    private boolean followingBroken() {
        if (followFails >= 3 && SystemClock.uptimeMillis() - lastFollowFail > 10 * 60_000) followFails = 0;
        return followFails >= 3;
    }

    /**
     * Ist der normale Startfeed offen, tippt der Dienst oben auf das Instagram-Logo und
     * wählt im Menü „Gefolgt“. Dort gibt es keine Vorschläge, also muss nichts
     * übersprungen werden und nichts scrollt von allein.
     * @return true, wenn gerade umgeschaltet wird (dann keine weitere Prüfung).
     */
    private boolean handleFollowing(AccessibilityNodeInfo root) {
        long now = SystemClock.uptimeMillis();
        FeedScan f = scanFeed(root);

        if (menuUntil != 0) {
            // „Favoriten“ muss mit im Menü stehen – so wird nie ein „Gefolgt“-Knopf auf einem Profil (= Entfolgen) erwischt.
            if (f.menuFollowing != null && f.menuFavorites && clickUp(f.menuFollowing)) {
                menuUntil = 0;
                followFails = 0;
                Protokoll.log(this, "GEFOLGT", "→ „Gefolgt“-Feed geöffnet");
                handler.postDelayed(check, 900);
                return true;
            }
            if (now < menuUntil) return true; // Menü geht noch auf
            menuUntil = 0;
            followFails++;
            lastFollowFail = now;
            Protokoll.log(this, "GEFOLGT", "Menü mit „Gefolgt“ nicht gefunden (Fehlversuch " + followFails + ")");
            if (followFails == 3) {
                Protokoll.log(this, "GEFOLGT", "3 Fehlversuche → 10 Min. alte Vorschlags-Sperre");
            }
            return false;
        }

        if (followingBroken()) return false;
        if (f.followingTitle) return false;                    // schon im „Gefolgt“-Feed
        if (f.feedTabSeen && !f.feedTabSelected) return false; // anderer Tab (Profil, Suche …)
        if (f.logo == null) return false;                      // kein Startfeed
        if (now - lastLogoClick < 2500) return true;

        if (clickUp(f.logo)) {
            lastLogoClick = now;
            menuUntil = now + 2000;
            Protokoll.log(this, "GEFOLGT", "Startfeed erkannt → Logo angetippt");
            handler.postDelayed(check, 450);
            handler.postDelayed(check, 1100);
            handler.postDelayed(check, 2100);
            return true;
        }
        Protokoll.log(this, "GEFOLGT", "Logo gefunden, aber nicht antippbar");
        followFails++;
        lastFollowFail = now;
        return false;
    }

    // ---------- Vorgeschlagene Beiträge im Feed (Notlösung) ----------

    /**
     * Instagram markiert fremde Beiträge im Feed z. B. mit „Für dich vorgeschlagen“,
     * „Vorgeschlagen für dich“, „Vorgeschlagene Reels“ oder „Suggested for you“.
     * Daher: jeder kurze Text, der „vorgeschlagen“ bzw. „suggested“ enthält.
     */
    private static boolean isSuggestionLabel(CharSequence cs) {
        if (cs == null) return false;
        String s = cs.toString().trim().toLowerCase(Locale.GERMAN);
        if (s.length() > 60) return false; // keine langen Bildunterschriften
        return s.contains("vorgeschlagen") || s.contains("suggested");
    }

    /** Letzte Scrollrichtung im Feed: true = nach unten (weiter), false = nach oben. */
    private boolean scrollingDown = true;
    private int lastFromIndex = -1;

    private void noteScroll(AccessibilityEvent e) {
        if (Build.VERSION.SDK_INT >= 28 && e.getScrollDeltaY() != 0) {
            scrollingDown = e.getScrollDeltaY() > 0;
        } else if (e.getFromIndex() >= 0 && lastFromIndex >= 0 && e.getFromIndex() != lastFromIndex) {
            scrollingDown = e.getFromIndex() > lastFromIndex;
        }
        if (e.getFromIndex() >= 0) lastFromIndex = e.getFromIndex();
    }

    /** Sucht eine sichtbare Vorschlags-Überschrift im Feed. */
    private AccessibilityNodeInfo findSuggestion(AccessibilityNodeInfo root) {
        int screenH = getResources().getDisplayMetrics().heightPixels;
        Rect r = new Rect();
        ArrayDeque<AccessibilityNodeInfo> stack = new ArrayDeque<>();
        stack.push(root);
        int visited = 0;
        while (!stack.isEmpty() && visited < 4000) {
            AccessibilityNodeInfo n = stack.pop();
            visited++;
            if (n == null) continue;
            if (n.isVisibleToUser() && (isSuggestionLabel(n.getText()) || isSuggestionLabel(n.getContentDescription()))) {
                n.getBoundsInScreen(r);
                if (r.top < screenH * 0.85) return n;
            }
            for (int i = n.getChildCount() - 1; i >= 0; i--) {
                AccessibilityNodeInfo child;
                try {
                    child = n.getChild(i);
                } catch (Exception e) {
                    child = null;
                }
                if (child != null) stack.push(child);
            }
        }
        return null;
    }

    // Überspringen läuft in mehreren Schritten, bis der vorgeschlagene Beitrag weg ist.
    private AccessibilityNodeInfo skipList, skipPost;
    private boolean skipDown;
    private int skipSteps;
    private long skipStreakStart = 0, lastSkipEnd = 0;
    private int skipStreak = 0;

    /**
     * Springt in Scrollrichtung über den vorgeschlagenen Beitrag hinweg. So bleiben die
     * Beiträge von Leuten, denen man folgt, darüber und darunter erreichbar.
     * Kommen ganz viele Vorschläge hintereinander (Ende des Feeds), ist dort Schluss.
     */
    private void blockSuggestion(AccessibilityNodeInfo label) {
        long now = SystemClock.uptimeMillis();
        if (skipList != null || now - lastBlock < 400) return;
        lastBlock = now;

        // Feed-Liste und der Beitrag (direktes Kind der Liste), zu dem die Überschrift gehört.
        AccessibilityNodeInfo post = label, list = label.getParent();
        for (int depth = 0; list != null && depth < 25 && !list.isScrollable(); depth++) {
            post = list;
            list = list.getParent();
        }
        CharSequence t = label.getText() != null ? label.getText() : label.getContentDescription();
        if (list == null) {
            Protokoll.log(this, "VORSCHLAG", "erkannt „" + t + "“ → keine scrollbare Liste");
            return;
        }

        if (now - lastSkipEnd > 6000) {
            skipStreak = 0;
            skipStreakStart = now;
        }
        skipStreak++;
        boolean down = scrollingDown;
        boolean endOfFeed = down && skipStreak > 4 && now - skipStreakStart < 20_000;
        if (endOfFeed) {
            // Ab hier nur noch Vorschläge: zurückschieben statt endlos weiterspringen.
            list.performAction(AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
            lastSkipEnd = now;
            Protokoll.log(this, "VORSCHLAG", "Ende des Feeds – nur noch Vorschläge → zurück");
            toast(now, "Ab hier kommen nur noch Vorschläge");
            return;
        }

        skipList = list;
        skipPost = post;
        skipDown = down;
        skipSteps = 0;
        Protokoll.log(this, "VORSCHLAG", "erkannt „" + t + "“ → überspringen nach " + (down ? "unten" : "oben"));
        Prefs.incBlockCount(this);
        toast(now, "Vorschlag übersprungen");
        skipStep.run();
    }

    private final Runnable skipStep = new Runnable() {
        @Override
        public void run() {
            try {
                if (skipList == null) return;
                int screenH = getResources().getDisplayMetrics().heightPixels;
                boolean stillThere = false;
                if (skipSteps > 0 && skipPost != null && skipPost.refresh() && skipPost.isVisibleToUser()) {
                    Rect r = new Rect();
                    skipPost.getBoundsInScreen(r);
                    stillThere = r.height() > screenH * 0.12;
                }
                if (skipSteps == 0 || (stillThere && skipSteps < 4)) {
                    skipList.refresh();
                    boolean ok = skipList.performAction(skipDown
                            ? AccessibilityNodeInfo.ACTION_SCROLL_FORWARD
                            : AccessibilityNodeInfo.ACTION_SCROLL_BACKWARD);
                    skipSteps++;
                    if (ok) {
                        handler.postDelayed(this, 350);
                        return;
                    }
                }
            } catch (Exception e) {
                Protokoll.fehler(ReelsBlockerService.this, "Vorschlag überspringen", e);
            }
            skipList = null;
            skipPost = null;
            lastSkipEnd = SystemClock.uptimeMillis();
            handler.postDelayed(check, 300);
        }
    };

    private void toast(long now, String text) {
        if (now - lastToast > 4000) {
            lastToast = now;
            Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
        }
    }

    /** Während eines Fokusblocks ist Instagram komplett gesperrt. */
    private void blockAll() {
        long now = SystemClock.uptimeMillis();
        if (now - lastBlock < 700) return;
        lastBlock = now;
        performGlobalAction(GLOBAL_ACTION_HOME);
        long min = Math.max(1, (Game.focusEnd(this) - System.currentTimeMillis() + 59_999) / 60_000);
        if (now - lastToast > 4000) {
            lastToast = now;
            Toast.makeText(this, "Fokusblock läuft noch " + min + " Min – Instagram ist gesperrt",
                    Toast.LENGTH_SHORT).show();
        }
    }

    // ---------- Für Wischgesten auf dem Homescreen ----------
    private static ReelsBlockerService instance;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
        Protokoll.log(this, "DIENST", "Reels-Block verbunden");
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        instance = null;
        Protokoll.log(this, "DIENST", "Reels-Block getrennt");
        return super.onUnbind(intent);
    }

    /** Führt eine System-Aktion aus (z. B. Bildschirm sperren). false, wenn der Dienst nicht läuft. */
    /** Läuft der Dienst gerade wirklich (nicht nur eingeschaltet)? */
    static boolean running() {
        return instance != null;
    }

    static boolean global(int action) {
        return instance != null && instance.performGlobalAction(action);
    }

    @Override
    public void onInterrupt() {}
}
