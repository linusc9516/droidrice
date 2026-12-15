package local.mocha.offset;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLEncoder;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.SecureRandom;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONObject;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Spotify PKCE login and token storage. No client secret: this is a public native client. */
final class SpotifyAccount {
    static final String LOOPBACK = "http://127.0.0.1:5173/callback";
    static final String SCOPES = "user-library-read user-library-modify";
    private static final String AUTHORIZE = "https://accounts.spotify.com/authorize";
    private static final String TOKEN = "https://accounts.spotify.com/api/token";
    private static final String ALIAS = "mocha.spotify";
    private static SpotifyAccount account;
    private static boolean loaded;

    final String clientId;
    private String access, refresh;
    private long expires;

    static final class Failure extends IOException {
        private static final long serialVersionUID = 1L;
        Failure(String message) { super(message); }
    }

    private SpotifyAccount(String clientId) { this.clientId = clientId; }

    private SpotifyAccount(JSONObject fields) {
        clientId = fields.optString("client");
        access = fields.optString("access");
        refresh = fields.optString("refresh");
        expires = fields.optLong("expires");
    }

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(ALIAS,Context.MODE_PRIVATE);
    }

    private static SecretKey key() throws Exception {
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(ALIAS)) return (SecretKey) store.getKey(ALIAS,null);
        KeyGenerator generator = KeyGenerator.getInstance("AES","AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());
        return generator.generateKey();
    }

    static synchronized SpotifyAccount get(Context context) {
        if (!loaded) {
            SharedPreferences p = prefs(context);
            try {
                if (p.contains("data")) {
                    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                    cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,
                            Base64.decode(p.getString("iv",""),Base64.NO_WRAP)));
                    byte[] raw = cipher.doFinal(Base64.decode(p.getString("data",""),Base64.NO_WRAP));
                    account = new SpotifyAccount(new JSONObject(new String(raw,UTF_8)));
                }
            } catch (Exception unavailable) {
                return null;
            }
            loaded = true;
        }
        return account;
    }

    private void store(Context context) throws Exception {
        JSONObject fields = new JSONObject().put("client",clientId).put("access",access)
                .put("refresh",refresh).put("expires",expires);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key());
        byte[] data = cipher.doFinal(fields.toString().getBytes(UTF_8));
        if (!prefs(context).edit().putString("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP))
                .putString("data",Base64.encodeToString(data,Base64.NO_WRAP)).commit())
            throw new IOException();
        account = this;
        loaded = true;
    }

    static synchronized void disconnect(Context context) {
        prefs(context).edit().clear().apply();
        account = null;
        loaded = true;
    }

    static String verifier() {
        byte[] bytes = new byte[64];
        new SecureRandom().nextBytes(bytes);
        return base64(bytes);
    }

    static String state() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        return base64(bytes);
    }

    static String challenge(String verifier) throws Exception {
        return base64(MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(UTF_8)));
    }

    private static String base64(byte[] bytes) {
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String authorizeUrl(String clientId, String state, String challenge, String redirect)
            throws Exception {
        return AUTHORIZE + "?response_type=code&client_id=" + encode(clientId)
                + "&scope=" + encode(SCOPES) + "&redirect_uri=" + encode(redirect)
                + "&state=" + encode(state) + "&code_challenge_method=S256"
                + "&code_challenge=" + encode(challenge);
    }

    static SpotifyAccount connect(Context context, String clientId, String code, String verifier,
            String redirect) throws Exception {
        JSONObject json = token(form("grant_type","authorization_code","code",code,
                "redirect_uri",redirect,"client_id",clientId,"code_verifier",verifier));
        SpotifyAccount fresh = new SpotifyAccount(clientId);
        fresh.adopt(json);
        if (fresh.refresh.isEmpty()) throw new Failure("Spotify did not return a refresh token.");
        fresh.store(context);
        return fresh;
    }

    private void adopt(JSONObject json) throws Exception {
        access = json.getString("access_token");
        expires = System.currentTimeMillis() + json.getLong("expires_in") * 1000;
        if (json.has("refresh_token")) refresh = json.getString("refresh_token");
    }

    /** Returns a valid access token, refreshing first when it is about to expire. */
    synchronized String token(Context context) throws Exception {
        if (access != null && !access.isEmpty() && System.currentTimeMillis() < expires - 60000)
            return access;
        return refresh(context);
    }

    synchronized String refresh(Context context) throws Exception {
        if (refresh == null || refresh.isEmpty()) throw new Failure("Reconnect Spotify in DroidRice settings.");
        adopt(token(form("grant_type","refresh_token","refresh_token",refresh,"client_id",clientId)));
        store(context);
        return access;
    }

    static String form(String... pairs) throws Exception {
        StringBuilder form = new StringBuilder();
        for (int i = 0; i < pairs.length; i += 2) {
            if (form.length() > 0) form.append('&');
            form.append(encode(pairs[i])).append('=').append(encode(pairs[i+1]));
        }
        return form.toString();
    }

    static String encode(String value) throws Exception {
        return URLEncoder.encode(value,"UTF-8");
    }

    private static JSONObject token(String form) throws Exception {
        HttpsURLConnection http = (HttpsURLConnection) new URL(TOKEN).openConnection();
        try {
            http.setConnectTimeout(7000);
            http.setReadTimeout(10000);
            http.setInstanceFollowRedirects(false);
            http.setUseCaches(false);
            http.setRequestMethod("POST");
            http.setRequestProperty("Content-Type","application/x-www-form-urlencoded");
            http.setRequestProperty("User-Agent","DroidRice/0.15.4 (Android wallpaper)");
            byte[] body = form.getBytes(UTF_8);
            http.setDoOutput(true);
            http.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = http.getOutputStream()) { out.write(body); }
            int status = http.getResponseCode();
            String text = read(status < 400 ? http.getInputStream() : http.getErrorStream());
            JSONObject json = text.isEmpty() ? new JSONObject() : new JSONObject(text);
            if (status != 200) {
                String reason = json.optString("error_description",json.optString("error"));
                throw new Failure(reason.isEmpty() ? "Spotify login failed (" + status + ")."
                        : "Spotify: " + reason);
            }
            return json;
        } finally {
            http.disconnect();
        }
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) return "";
        try (InputStream stream = in) {
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int n; (n = stream.read(buffer)) != -1;) {
                if (data.size() + n > 262144) throw new IOException();
                data.write(buffer,0,n);
            }
            return new String(data.toByteArray(),UTF_8);
        }
    }
}
