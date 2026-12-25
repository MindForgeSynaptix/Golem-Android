package cz.golem.phone;

import android.annotation.SuppressLint;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletionService;
import java.util.concurrent.ExecutorCompletionService;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;

/**
 * Spojení s Golemem na počítači (docs/11 kap. 3a v repozitáři Golem): TLS 1.3, certifikát podle otisku z QR kódu,
 * přihlášení podpisem. Rámec = délka (4 B) a JSON, prázdný rámec jen drží spojení. Po výpadku se
 * připojuje samo.
 */
final class Link {
    /** Volá se vždy v hlavním vlákně. */
    interface Listener {
        void onState(State state);

        void onMessage(String json);
    }

    enum Phase { OFF, CONNECTING, OPEN, CLOSED, DENIED }

    static final class State {
        final Phase phase;
        /** Důvod odmítnutí od počítače, nebo `other_computer`. */
        final String reason;
        final Pairing pairing;

        State(Phase phase, String reason, Pairing pairing) {
            this.phase = phase;
            this.reason = reason;
            this.pairing = pairing;
        }
    }

    private static final int MAX_FRAME = 64 << 20;
    private static final int CONNECT_MS = 5000;
    /** Počítač posílá prázdný rámec po 40 s. */
    private static final int SILENCE_MS = 100_000;
    /** Nejdelší pauza mezi pokusy: s otevřenou aplikací krátká, na pozadí šetří baterii. */
    private static final int WAIT_SEEN_MS = 5_000;
    private static final int WAIT_HIDDEN_MS = 300_000;

    private final Context context;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Listener listener;
    private final Object lock = new Object();
    private final ExecutorService out = Executors.newSingleThreadExecutor();
    private final ConnectivityManager net;
    private final ConnectivityManager.NetworkCallback changes = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onAvailable(Network n) {
            retryNow();
        }
    };

    private Pairing pairing;
    private Thread worker;
    private Socket socket;
    private DataOutputStream stream;
    private boolean hurry;
    /** Aplikace je na obrazovce. */
    volatile boolean seen;
    private volatile State state = new State(Phase.OFF, null, null);

    Link(Context context, Listener listener) {
        this.context = context.getApplicationContext();
        this.listener = listener;
        net = context.getSystemService(ConnectivityManager.class);
        net.registerDefaultNetworkCallback(changes);
    }

    State state() {
        return state;
    }

    /** Připojí se k počítači a drží spojení; `null` = odpojit. */
    void open(Pairing p) {
        synchronized (lock) {
            stopLocked();
            pairing = p;
            if (p == null) {
                set(new State(Phase.OFF, null, null));
                return;
            }
            set(new State(Phase.CONNECTING, null, p));
            worker = new Thread(this::run, "golem-link");
            worker.start();
        }
    }

    void close() {
        open(null);
        out.shutdown();
        try {
            net.unregisterNetworkCallback(changes);
        } catch (IllegalArgumentException ignored) {
            // už odhlášeno
        }
    }

    private void stopLocked() {
        Thread w = worker;
        worker = null;
        if (w != null) w.interrupt();
        quietly(socket);
        socket = null;
        stream = null;
    }

    /** Nečekat na další pokus (změna sítě, otevření aplikace). */
    void retryNow() {
        synchronized (lock) {
            hurry = true;
            lock.notifyAll();
        }
    }

    void send(String json) {
        out.execute(() -> {
            DataOutputStream s;
            Socket k;
            synchronized (lock) {
                s = stream;
                k = socket;
            }
            if (s == null) return;
            try {
                write(s, json);
            } catch (IOException e) {
                quietly(k);
            }
        });
    }

    private static void write(DataOutputStream s, String json) throws IOException {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        synchronized (s) {
            s.writeInt(b.length);
            s.write(b);
            s.flush();
        }
    }

    private static String read(DataInputStream s) throws IOException {
        int n = s.readInt();
        if (n < 0 || n > MAX_FRAME) throw new IOException("rámec " + n);
        byte[] b = new byte[n];
        s.readFully(b);
        return new String(b, StandardCharsets.UTF_8);
    }

    private boolean mine() {
        synchronized (lock) {
            return worker == Thread.currentThread();
        }
    }

    /** Stav z pracovního vlákna, které už nahradilo jiné, se zahodí. */
    private void report(State s) {
        synchronized (lock) {
            if (worker == Thread.currentThread()) set(s);
        }
    }

    private void set(State s) {
        state = s;
        main.post(() -> listener.onState(s));
    }

    private void run() {
        int wait = 500;
        while (mine()) {
            String reason = null;
            synchronized (lock) {
                hurry = false;
            }
            Pairing p = pairing;
            try {
                if (talk(p)) wait = 500;
            } catch (Denied d) {
                reason = d.getMessage();
                // v cizí síti může na stejné adrese být někdo jiný; doma to zase vyjde
                if (p.code != null || !"other_computer".equals(reason)) {
                    // bez zásahu uživatele se nic nezmění, nemá smysl to zkoušet dál
                    report(new State(Phase.DENIED, reason, p));
                    return;
                }
            } catch (Exception e) {
                if (p.code != null) {
                    report(new State(Phase.DENIED, "unreachable", p));
                    return;
                }
            }
            if (!mine()) return;
            report(new State(Phase.CLOSED, reason, pairing));
            synchronized (lock) {
                try {
                    if (!hurry) lock.wait(wait);
                } catch (InterruptedException e) {
                    return;
                }
                // změna sítě: začít zase od krátkých pauz
                wait = hurry ? 500 : Math.min(seen ? WAIT_SEEN_MS : WAIT_HIDDEN_MS, wait * 2);
            }
        }
    }

    private static final class Denied extends Exception {
        Denied(String reason) {
            super(reason);
        }
    }

    /** Jedno spojení od začátku do konce; true = počítač telefon přijal. */
    private boolean talk(Pairing p) throws Exception {
        boolean open = false;
        SSLSocket s = connect(p);
        try {
            DataInputStream in = new DataInputStream(s.getInputStream());
            DataOutputStream to = new DataOutputStream(new BufferedOutputStream(s.getOutputStream()));
            s.setSoTimeout(15_000);
            JSONObject hello = new JSONObject(read(in));
            if (hello.optInt("protocol") != 1) throw new Denied("other_version");
            String nonce = hello.getString("nonce");
            JSONObject first = new JSONObject();
            if (p.code != null) {
                first.put("type", "pair").put("code", p.code).put("name", name()).put("key", Pairing.newKey());
                first.put("sig", Pairing.sign(nonce, p.fingerprint, p.code));
            } else {
                first.put("type", "auth").put("device", p.device).put("sig", Pairing.sign(nonce, p.fingerprint, p.device));
            }
            write(to, first.toString());
            JSONObject answer = new JSONObject(read(in));
            if (!"welcome".equals(answer.optString("type"))) throw new Denied(answer.optString("reason", "unknown_device"));
            synchronized (lock) {
                if (worker != Thread.currentThread()) return false;
                pairing = p.accepted(context, answer.getString("device"), answer.optString("computer"), answer.optInt("port", p.port), answer.optJSONArray("addresses"));
                stream = to;
                set(new State(Phase.OPEN, null, pairing));
            }
            open = true;
            s.setSoTimeout(SILENCE_MS);
            while (mine()) {
                String m = read(in);
                if (m.isEmpty()) {
                    write(to, "");
                    continue;
                }
                main.post(() -> {
                    if (state.phase == Phase.OPEN) listener.onMessage(m);
                });
            }
        } catch (IOException e) {
            if (!open) throw e;
        } finally {
            quietly(s);
            synchronized (lock) {
                if (socket == s) {
                    socket = null;
                    stream = null;
                }
            }
        }
        return open;
    }

    /** Zkusí všechny adresy najednou, vyhrává první, kde odpoví správný počítač. */
    private SSLSocket connect(Pairing p) throws Exception {
        SSLContext tls = pinned(p.fingerprint);
        ExecutorService pool = Executors.newFixedThreadPool(Math.max(1, Math.min(6, p.addresses.size())));
        List<Socket> tried = new ArrayList<>();
        CompletionService<SSLSocket> race = new ExecutorCompletionService<>(pool);
        int left = 0;
        try {
            for (String host : p.addresses) {
                Socket raw = new Socket();
                synchronized (tried) {
                    tried.add(raw);
                }
                race.submit(() -> {
                    raw.setTcpNoDelay(true);
                    raw.connect(new InetSocketAddress(host, p.port), CONNECT_MS);
                    raw.setSoTimeout(CONNECT_MS);
                    SSLSocket s = (SSLSocket) tls.getSocketFactory().createSocket(raw, host, p.port, true);
                    s.setEnabledProtocols(new String[]{"TLSv1.3"});
                    s.startHandshake();
                    return s;
                });
                left++;
            }
            Exception last = new IOException("žádná adresa");
            boolean other = false;
            while (left-- > 0) {
                try {
                    var f = race.poll(2L * CONNECT_MS + 2000, TimeUnit.MILLISECONDS);
                    if (f == null) break;
                    SSLSocket s = f.get();
                    synchronized (lock) {
                        if (worker != Thread.currentThread()) {
                            quietly(s);
                            throw new IOException("zrušeno");
                        }
                        socket = s;
                    }
                    synchronized (tried) {
                        tried.removeIf(r -> r.getInetAddress() != null && r.getInetAddress().equals(s.getInetAddress()));
                    }
                    return s;
                } catch (java.util.concurrent.ExecutionException e) {
                    for (Throwable t = e.getCause(); t != null; t = t.getCause()) other |= t instanceof OtherComputer;
                    last = new IOException(e.getCause());
                }
            }
            // na všech adresách nikdo, nebo někdo jiný (přeinstalovaný Golem má nový certifikát)
            if (other) throw new Denied("other_computer");
            throw last;
        } finally {
            pool.shutdownNow();
            synchronized (tried) {
                for (Socket r : tried) quietly(r);
            }
        }
    }

    private static final class OtherComputer extends CertificateException {
        OtherComputer() {
            super("jiný počítač");
        }
    }

    /** Důvěra jen certifikátu s otiskem z QR kódu; jméno ani úřady nehrají roli. */
    @SuppressLint({"CustomX509TrustManager", "TrustAllX509TrustManager"})
    private static SSLContext pinned(String fingerprint) throws Exception {
        SSLContext c = SSLContext.getInstance("TLSv1.3");
        c.init(null, new TrustManager[]{new X509TrustManager() {
            @Override
            public void checkClientTrusted(X509Certificate[] chain, String type) throws CertificateException {
                throw new OtherComputer();
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String type) throws CertificateException {
                try {
                    byte[] seen = MessageDigest.getInstance("SHA-256").digest(chain[0].getEncoded());
                    if (Pairing.hex(seen).equals(fingerprint)) return;
                } catch (java.security.NoSuchAlgorithmException e) {
                    throw new CertificateException(e);
                }
                throw new OtherComputer();
            }

            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }
        }}, null);
        return c;
    }

    private static String name() {
        String maker = Build.MANUFACTURER, model = Build.MODEL;
        if (model.toLowerCase().startsWith(maker.toLowerCase())) return model;
        return Character.toUpperCase(maker.charAt(0)) + maker.substring(1) + " " + model;
    }

    private static void quietly(Socket s) {
        if (s == null) return;
        // zavření TLS může čekat na síť, hlavní vlákno ne
        Thread t = new Thread(() -> {
            try {
                s.close();
            } catch (IOException ignored) {
                // už je zavřený
            }
        }, "golem-close");
        t.start();
    }
}
