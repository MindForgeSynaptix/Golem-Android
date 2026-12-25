package cz.golem.phone;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Insets;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebMessage;
import android.webkit.WebMessagePort;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.window.OnBackInvokedDispatcher;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/**
 * Okno aplikace: stránka z balíčku (golem/apps/desktop/src/mobile) a most ke spojení. Stránka
 * nemá přístup k síti; co se má poslat počítači, pošle `Link`.
 */
public final class MainActivity extends Activity implements Link.Listener {
    /** Vymyšlená adresa: nic se z ní nestahuje, soubory dává `serve` z balíčku. */
    private static final String HOST = "golem.phone.invalid";
    private static final String ORIGIN = "https://" + HOST;
    private static final String CSP = "default-src 'none'; script-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; font-src 'self'; media-src blob: mediastream:; connect-src 'self'; base-uri 'none'; form-action 'none'";
    private static final int ASK_CAMERA = 1;
    private static final int PICK = 3;
    private static final int ASK_NOTIFY = 2;

    private App app;
    private WebView web;
    private WebMessagePort port;
    private PermissionRequest camera;
    private ValueCallback<Uri[]> picked;
    /** Chat z oznámení, dokud ho stránka nepřevezme. */
    private String wanted;

    @Override
    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        app = (App) getApplication();
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.rock));
        root.setOnApplyWindowInsetsListener((v, in) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                Insets i = in.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
                return WindowInsets.CONSUMED;
            }
            v.setPadding(in.getSystemWindowInsetLeft(), in.getSystemWindowInsetTop(), in.getSystemWindowInsetRight(), in.getSystemWindowInsetBottom());
            return in.consumeSystemWindowInsets();
        });
        WebView.setWebContentsDebuggingEnabled((getApplicationInfo().flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0);
        web = new WebView(this);
        web.setBackgroundColor(getColor(R.color.rock));
        web.setOverScrollMode(WebView.OVER_SCROLL_NEVER);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        // vybrané obrázky; jiný obsah stránce zakazuje CSP
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(new Bridge(), "golemPhone");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return serve(r.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                // stránka se po přepnutí jazyka načítá znovu, všechno ostatní patří do prohlížeče
                if ((ORIGIN + "/mobile.html").equals(r.getUrl().toString())) return false;
                openOutside(r.getUrl().toString());
                return true;
            }

            @Override
            public boolean onRenderProcessGone(WebView v, android.webkit.RenderProcessGoneDetail d) {
                // systém stránku ukončil kvůli paměti; spojení běží dál, okno se sestaví znovu
                recreate();
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(PermissionRequest r) {
                boolean video = r.getResources().length == 1 && PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(r.getResources()[0]);
                if (!video || !HOST.equals(r.getOrigin().getHost())) {
                    r.deny();
                } else if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                    r.grant(r.getResources());
                } else {
                    camera = r;
                    requestPermissions(new String[]{Manifest.permission.CAMERA}, ASK_CAMERA);
                }
            }

            /** Obrázky ke zprávě. */
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> done, FileChooserParams p) {
                if (picked != null) picked.onReceiveValue(null);
                picked = done;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("image/*")
                        .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, p.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
                try {
                    startActivityForResult(i, PICK);
                } catch (ActivityNotFoundException e) {
                    picked = null;
                    return false;
                }
                return true;
            }
        });
        root.addView(web, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        if (Build.VERSION.SDK_INT >= 33) getOnBackInvokedDispatcher().registerOnBackInvokedCallback(OnBackInvokedDispatcher.PRIORITY_DEFAULT, this::back);
        take(getIntent());
        web.loadUrl(ORIGIN + "/mobile.html");
    }

    @Override
    protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        take(i);
        openWanted();
    }

    private void take(Intent i) {
        String s = i == null ? null : i.getStringExtra("session");
        if (s != null && s.matches("[0-9A-Za-z]{1,40}")) wanted = s;
    }

    private void openWanted() {
        if (wanted == null || port == null) return;
        try {
            port.postMessage(new WebMessage(new JSONObject().put("open", wanted).toString()));
            wanted = null;
        } catch (JSONException ignored) {
            // text z vlastního oznámení
        }
    }

    @Override
    protected void onStart() {
        super.onStart();
        web.onResume();
        app.show(this);
        if (port != null) {
            // co přišlo mezitím, šlo do oznámení; stránka si stav načte znovu
            tell("resume", app.link().state());
            openWanted();
        }
    }

    @Override
    protected void onStop() {
        app.show(null);
        // stránka na pozadí nic nekreslí ani neposílá; oznámení dělá aplikace
        web.onPause();
        super.onStop();
    }

    @Override
    protected void onDestroy() {
        port = null;
        web.destroy();
        super.onDestroy();
    }

    /** Zpět zavře, co je otevřené ve stránce; z úvodní obrazovky odejde z aplikace. */
    private void back() {
        web.evaluateJavascript("!!(window.golemBack && window.golemBack())", done -> {
            if (!"true".equals(done)) moveTaskToBack(true);
        });
    }

    @Override
    @SuppressLint({"MissingSuperCall", "GestureBackNavigation"})
    public void onBackPressed() {
        back();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] names, int[] results) {
        super.onRequestPermissionsResult(code, names, results);
        if (code != ASK_CAMERA || camera == null) return;
        if (results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED) camera.grant(camera.getResources());
        else camera.deny();
        camera = null;
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != PICK || picked == null) return;
        Uri[] files = null;
        if (result == RESULT_OK && data != null) {
            ClipData many = data.getClipData();
            if (many != null) {
                files = new Uri[many.getItemCount()];
                for (int i = 0; i < files.length; i++) files[i] = many.getItemAt(i).getUri();
            } else if (data.getData() != null) files = new Uri[]{data.getData()};
        }
        picked.onReceiveValue(files);
        picked = null;
    }

    // ------------------------------------------------------------ stránka

    private WebResourceResponse serve(Uri u) {
        String path = u.getPath() == null ? "" : u.getPath();
        if ("https".equals(u.getScheme()) && HOST.equals(u.getHost()) && !path.contains("..")) {
            try {
                Map<String, String> h = new HashMap<>();
                h.put("Content-Security-Policy", CSP);
                h.put("X-Content-Type-Options", "nosniff");
                return new WebResourceResponse(mime(path), "utf-8", 200, "OK", h, getAssets().open("www" + path));
            } catch (IOException ignored) {
                // soubor v balíčku není
            }
        }
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", new HashMap<>(), new ByteArrayInputStream(new byte[0]));
    }

    private static String mime(String path) {
        if (path.endsWith(".html")) return "text/html";
        if (path.endsWith(".js")) return "text/javascript";
        if (path.endsWith(".css")) return "text/css";
        if (path.endsWith(".webp")) return "image/webp";
        if (path.endsWith(".png")) return "image/png";
        if (path.endsWith(".svg")) return "image/svg+xml";
        return "application/octet-stream";
    }

    private void openOutside(String url) {
        Uri u = Uri.parse(url);
        if (!"https".equals(u.getScheme()) && !"http".equals(u.getScheme())) return;
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, u).addCategory(Intent.CATEGORY_BROWSABLE));
        } catch (ActivityNotFoundException ignored) {
            // telefon bez prohlížeče
        }
    }

    @Override
    public void onState(Link.State state) {
        tell("state", state);
    }

    @Override
    public void onMessage(String json) {
        // celá zpráva počítače; zprávy aplikace samotné mají místo `type` klíč `state`, `resume` nebo `open`
        if (port != null) port.postMessage(new WebMessage(json));
    }

    private void tell(String key, Link.State s) {
        if (port == null) return;
        try {
            port.postMessage(new WebMessage(new JSONObject().put(key, describe(s)).toString()));
        } catch (JSONException ignored) {
            // jen vlastní texty
        }
    }

    private JSONObject describe(Link.State s) throws JSONException {
        JSONObject o = new JSONObject().put("phase", s.phase.name().toLowerCase(java.util.Locale.ROOT)).put("watch", app.watching());
        if (s.reason != null) o.put("reason", s.reason);
        if (s.pairing != null) {
            o.put("computer", s.pairing.computer).put("port", s.pairing.port).put("addresses", new JSONArray(s.pairing.addresses));
            o.put("pairing", s.pairing.code != null);
        }
        return o;
    }

    /** Volá stránka; běží mimo hlavní vlákno. */
    private final class Bridge {
        @JavascriptInterface
        public void ready() {
            runOnUiThread(() -> {
                WebMessagePort[] c = web.createWebMessageChannel();
                port = c[0];
                web.postWebMessage(new WebMessage("golem", new WebMessagePort[]{c[1]}), Uri.parse(ORIGIN));
                tell("resume", app.link().state());
                openWanted();
            });
        }

        @JavascriptInterface
        public void send(String json) {
            app.link().send(json);
        }

        /** Text z QR kódu; false = není to kód Golema. */
        @JavascriptInterface
        public boolean pair(String text) {
            Pairing p = Pairing.scan(text);
            if (p == null) return false;
            runOnUiThread(() -> app.link().open(p));
            return true;
        }

        @JavascriptInterface
        public void unpair() {
            runOnUiThread(() -> {
                app.unpair();
                // chaty odpojeného počítače ve stránce nezůstanou
                web.loadUrl(ORIGIN + "/mobile.html");
            });
        }

        @JavascriptInterface
        public void retry() {
            runOnUiThread(() -> {
                Link.State s = app.link().state();
                if (s.phase == Link.Phase.DENIED || s.phase == Link.Phase.OFF) app.link().open(Pairing.load(app));
                else app.link().retryNow();
            });
        }

        @JavascriptInterface
        public void address(String host) {
            String h = host.trim();
            if (!h.matches("[A-Za-z0-9.-]{1,253}")) return;
            runOnUiThread(() -> {
                Pairing p = Pairing.load(app);
                if (p != null) app.link().open(p.with(app, h));
            });
        }

        @JavascriptInterface
        public void watch(boolean on) {
            runOnUiThread(() -> {
                app.watch(on);
                tell("state", app.link().state());
                if (on) askNotifications();
            });
        }

        /** Po spárování: bez povolení by telefon na pozadí mlčel. */
        @JavascriptInterface
        public void notifications() {
            runOnUiThread(MainActivity.this::askNotifications);
        }

        @JavascriptInterface
        public void open(String url) {
            runOnUiThread(() -> openOutside(url));
        }
    }

    private void askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, ASK_NOTIFY);
    }
}
