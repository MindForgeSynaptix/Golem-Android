package cz.golem.phone;

import android.Manifest;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONException;
import org.json.JSONObject;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Jedno spojení pro celou aplikaci. Dokud je okno vidět, jdou zprávy počítače do něj; jinak z nich
 * vznikají oznámení. Na pozadí spojení drží `LinkService`.
 */
public final class App extends Application implements Link.Listener {
    static final String CH_LINK = "link";
    private static final String CH_ASK = "ask";
    private static final String CH_DONE = "done";
    static final int ID_LINK = 1;
    private static final int ID_DONE = 2;
    private static final int ID_ASK = 3;
    /** Bez hlídání na pozadí se spojení po odchodu z aplikace chvíli podrží (přepnutí a návrat). */
    private static final int LINGER_MS = 60_000;

    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable leave = this::leave;
    private Link link;
    private Link.Listener window;
    private Runnable service;
    /** Kroky, které čekají na povolení (id a žádost). */
    private final Map<String, JSONObject> waiting = new LinkedHashMap<>();
    private String running;
    private String shown;

    private void leave() {
        link.open(null);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        NotificationManager n = getSystemService(NotificationManager.class);
        NotificationChannel c = new NotificationChannel(CH_LINK, getString(R.string.channel_link), NotificationManager.IMPORTANCE_LOW);
        c.setDescription(getString(R.string.channel_link_about));
        c.setShowBadge(false);
        n.createNotificationChannel(c);
        n.createNotificationChannel(new NotificationChannel(CH_ASK, getString(R.string.channel_ask), NotificationManager.IMPORTANCE_HIGH));
        n.createNotificationChannel(new NotificationChannel(CH_DONE, getString(R.string.channel_done), NotificationManager.IMPORTANCE_DEFAULT));
        link = new Link(this, this);
    }

    Link link() {
        return link;
    }

    private SharedPreferences prefs() {
        return getSharedPreferences("app", MODE_PRIVATE);
    }

    boolean watching() {
        return prefs().getBoolean("watch", true);
    }

    void watch(boolean on) {
        prefs().edit().putBoolean("watch", on).apply();
        updateService();
    }

    /** Služba běží, když je telefon spárovaný a uživatel chce oznámení. */
    void updateService() {
        Intent i = new Intent(this, LinkService.class);
        boolean want = watching() && Pairing.load(this) != null;
        // spustit ji jde jen z aplikace na obrazovce
        if (want && service == null && window != null) startForegroundService(i);
        if (!want) stopService(i);
    }

    void serviceRuns(Runnable update) {
        service = update;
    }

    /** Okno je vidět (nebo null = zmizelo). */
    void show(Link.Listener w) {
        main.removeCallbacks(leave);
        window = w;
        link.seen = w != null;
        if (w != null) {
            NotificationManager n = getSystemService(NotificationManager.class);
            n.cancel(ID_DONE);
            for (String id : waiting.keySet()) n.cancel(id, ID_ASK);
            ensureOpen();
            updateService();
            return;
        }
        // na co neodpověděl v okně, to mu připomene oznámení
        for (JSONObject m : waiting.values()) ask(m);
        if (service == null) main.postDelayed(leave, LINGER_MS);
    }

    void ensureOpen() {
        Link.Phase p = link.state().phase;
        if (p == Link.Phase.OFF) link.open(Pairing.load(this));
        else if (p == Link.Phase.CLOSED) link.retryNow();
    }

    void unpair() {
        link.open(null);
        forgetWaiting();
        Pairing.forget(this);
        running = null;
        updateService();
    }

    String linkText() {
        Link.State s = link.state();
        switch (s.phase) {
            case OPEN:
                if (!waiting.isEmpty()) return getString(R.string.channel_ask);
                return running != null ? getString(R.string.working) : getString(R.string.link_on, s.pairing.computer);
            case DENIED:
                return getString(R.string.link_denied);
            default:
                return getString(R.string.link_off);
        }
    }

    @Override
    public void onState(Link.State state) {
        if (state.phase == Link.Phase.OPEN && window != null) updateService();
        if (service != null) service.run();
        if (window != null) window.onState(state);
    }

    @Override
    public void onMessage(String json) {
        // kousky odpovědi chodí i desítkykrát za vteřinu a oznámení z nich není
        if (!json.startsWith("{\"type\":\"event\"")) {
            try {
                follow(new JSONObject(json));
            } catch (JSONException ignored) {
                // novější Golem může poslat něco, co aplikace nezná
            }
        }
        if (window != null) window.onMessage(json);
    }

    private void follow(JSONObject m) throws JSONException {
        String was = running;
        NotificationManager n = getSystemService(NotificationManager.class);
        switch (m.getString("type")) {
            case "hello":
                running = m.isNull("running") ? null : m.getString("running");
                if (running == null) forgetWaiting();
                // skončil, když telefon nebyl připojený, a oznámení tím propásl
                if (was != null && running == null && window == null) post(CH_DONE, null, ID_DONE, getString(R.string.finished), getString(R.string.tap), was);
                break;
            case "run_started":
                running = m.getString("session_id");
                break;
            case "run_finished":
                running = null;
                forgetWaiting();
                break;
            case "approval_request":
                // po obnovení spojení přijde táž žádost znovu
                if (waiting.put(m.getString("request_id"), m) == null && window == null) ask(m);
                break;
            case "approval_resolved":
                waiting.remove(m.getString("request_id"));
                n.cancel(m.getString("request_id"), ID_ASK);
                break;
            case "notification": {
                JSONObject x = m.getJSONObject("notification");
                // žádosti o povolení mají vlastní oznámení výš
                if (window == null && !"approval".equals(x.optString("kind")))
                    post(CH_DONE, null, ID_DONE, x.getString("title"), x.optString("body"), x.isNull("session_id") ? null : x.getString("session_id"));
                break;
            }
            default:
                break;
        }
        if (service != null && !linkText().equals(shown)) {
            shown = linkText();
            service.run();
        }
    }

    private void ask(JSONObject m) {
        JSONObject args = m.optJSONObject("args");
        String what = args == null ? "" : args.optString("command", args.optString("path", ""));
        if (what.isEmpty()) what = m.optString("reason");
        String id = m.optString("request_id");
        post(CH_ASK, id, ID_ASK, getString(R.string.channel_ask), m.optString("tool") + ": " + what, m.isNull("session_id") ? null : m.optString("session_id"));
    }

    private void forgetWaiting() {
        NotificationManager n = getSystemService(NotificationManager.class);
        for (String id : waiting.keySet()) n.cancel(id, ID_ASK);
        waiting.clear();
    }

    PendingIntent openIntent(String session) {
        Intent i = new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (session != null) i.putExtra("session", session);
        return PendingIntent.getActivity(this, session == null ? 0 : session.hashCode(), i, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
    }

    private void post(String channel, String tag, int id, String title, String body, String session) {
        if (android.os.Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return;
        String text = body.length() > 400 ? body.substring(0, 400) + "…" : body;
        Notification hidden = new Notification.Builder(this, channel).setSmallIcon(R.drawable.status).setContentTitle(title).build();
        getSystemService(NotificationManager.class).notify(tag, id, new Notification.Builder(this, channel)
                .setSmallIcon(R.drawable.status)
                .setColor(0xff62b0ff)
                .setContentTitle(title)
                .setContentText(text)
                .setStyle(new Notification.BigTextStyle().bigText(text))
                .setContentIntent(openIntent(session))
                .setAutoCancel(true)
                // na zamčené obrazovce jen nadpis, ne příkaz a text odpovědi
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setPublicVersion(hidden)
                .build());
    }
}
