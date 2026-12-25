package cz.golem.phone;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONException;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyPairGenerator;
import java.security.KeyStore;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.ECGenParameterSpec;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Ke kterému počítači telefon patří a čím se mu prokazuje. Soukromý klíč vzniká v zabezpečeném
 * úložišti telefonu a nejde z něj vytáhnout; tady se ukládá jen adresa a otisk certifikátu.
 */
final class Pairing {
    private static final String KEY = "golem-phone";
    private static final String QR = "GOLEM1.";

    /** SHA-256 certifikátu počítače, hex. */
    final String fingerprint;
    final List<String> addresses;
    final int port;
    /** Jednorázový kód; po spárování null. */
    final String code;
    final String device;
    final String computer;

    private Pairing(String fingerprint, List<String> addresses, int port, String code, String device, String computer) {
        this.fingerprint = fingerprint;
        this.addresses = addresses;
        this.port = port;
        this.code = code;
        this.device = device;
        this.computer = computer;
    }

    private static SharedPreferences store(Context c) {
        return c.getSharedPreferences("pairing", Context.MODE_PRIVATE);
    }

    /** Uložený počítač, nebo null. */
    static Pairing load(Context c) {
        SharedPreferences s = store(c);
        String device = s.getString("device", null);
        String fingerprint = s.getString("fingerprint", null);
        if (device == null || fingerprint == null) return null;
        return new Pairing(fingerprint, list(s.getString("addresses", "[]")), s.getInt("port", 7710), null, device, s.getString("computer", ""));
    }

    /** Text z QR kódu: otisk (32 B), kód (16 B), port (2 B) a adresy IPv4 po 4 B. */
    static Pairing scan(String text) {
        String t = text == null ? "" : text.trim();
        if (!t.startsWith(QR)) return null;
        byte[] b;
        try {
            b = Base64.decode(t.substring(QR.length()), Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (b.length < 54 || (b.length - 50) % 4 != 0) return null;
        List<String> addresses = new ArrayList<>();
        for (int i = 50; i < b.length; i += 4)
            addresses.add((b[i] & 255) + "." + (b[i + 1] & 255) + "." + (b[i + 2] & 255) + "." + (b[i + 3] & 255));
        String code = Base64.encodeToString(Arrays.copyOfRange(b, 32, 48), Base64.URL_SAFE | Base64.NO_WRAP | Base64.NO_PADDING);
        return new Pairing(hex(Arrays.copyOf(b, 32)), addresses, (b[48] & 255) << 8 | b[49] & 255, code, null, "");
    }

    /** Počítač telefon přijal: zapamatovat a převzít adresy, které teď má. */
    Pairing accepted(Context c, String device, String computer, int port, JSONArray fresh) {
        List<String> all = fresh == null ? new ArrayList<>() : list(fresh.toString());
        // adresa, na které to právě vyšlo, zůstává, i kdyby ji počítač sám neznal (emulátor, vlastní VPN)
        for (String a : addresses) if (!all.contains(a) && all.size() < 12) all.add(a);
        Pairing p = new Pairing(fingerprint, all, port, null, device, computer);
        store(c).edit().putString("device", device).putString("fingerprint", fingerprint).putString("computer", computer)
                .putInt("port", port).putString("addresses", new JSONArray(all).toString()).apply();
        return p;
    }

    /** Ručně zadaná adresa počítače (třeba z vlastní VPN) se zkouší první. */
    Pairing with(Context c, String address) {
        List<String> all = new ArrayList<>(addresses);
        all.remove(address);
        all.add(0, address);
        store(c).edit().putString("addresses", new JSONArray(all).toString()).apply();
        return new Pairing(fingerprint, all, port, code, device, computer);
    }

    static void forget(Context c) {
        store(c).edit().clear().apply();
        try {
            keys().deleteEntry(KEY);
        } catch (Exception ignored) {
            // klíč ještě nevznikl
        }
    }

    private static KeyStore keys() throws Exception {
        KeyStore k = KeyStore.getInstance("AndroidKeyStore");
        k.load(null);
        return k;
    }

    /** Nový klíč pro nové párování; starý přestane platit. Vrací veřejnou část. */
    static String newKey() throws GeneralSecurityException {
        KeyPairGenerator g = KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore");
        g.initialize(new KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_SIGN)
                .setAlgorithmParameterSpec(new ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build());
        return Base64.encodeToString(g.generateKeyPair().getPublic().getEncoded(), Base64.NO_WRAP);
    }

    /** Podpis výzvy počítače; platí jen pro tohle spojení a tenhle počítač. */
    static String sign(String nonce, String fingerprint, String who) throws Exception {
        PrivateKey key = (PrivateKey) keys().getKey(KEY, null);
        if (key == null) throw new GeneralSecurityException("klíč telefonu chybí");
        Signature s = Signature.getInstance("SHA256withECDSA");
        s.initSign(key);
        s.update(("golem-phone-1\n" + nonce + "\n" + fingerprint + "\n" + who).getBytes(StandardCharsets.UTF_8));
        return Base64.encodeToString(s.sign(), Base64.NO_WRAP);
    }

    static String hex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte x : b) s.append(Character.forDigit(x >> 4 & 15, 16)).append(Character.forDigit(x & 15, 16));
        return s.toString();
    }

    private static List<String> list(String json) {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(json);
            for (int i = 0; i < a.length(); i++) if (!a.getString(i).isEmpty() && !out.contains(a.getString(i))) out.add(a.getString(i));
        } catch (JSONException ignored) {
            // poškozený seznam: telefon se spáruje znovu
        }
        return out;
    }
}
