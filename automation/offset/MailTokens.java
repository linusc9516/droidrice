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

/** PKCE login and encrypted token storage for the inbox widget. No client secret. */
final class MailTokens {
    static final String GOOGLE = "google";
    static final String MICROSOFT = "microsoft";
    private static final String GOOGLE_SCOPE = "https://www.googleapis.com/auth/gmail.readonly";
    private static final String MICROSOFT_SCOPE = "offline_access Mail.Read";
    private static final String GOOGLE_AUTH = "https://accounts.google.com/o/oauth2/v2/auth";
    private static final String GOOGLE_TOKEN = "https://oauth2.googleapis.com/token";
    private static final String MICROSOFT_AUTH =
            "https://login.microsoftonline.com/common/oauth2/v2.0/authorize";
    private static final String MICROSOFT_TOKEN =
            "https://login.microsoftonline.com/common/oauth2/v2.0/token";
    private static final String PREFS = "mocha.mail.";
    private static final String KEY = "mocha.mail.";
    private static final String UA = "DroidRice/0.15.9 (Android widget)";

    private static long generation;

    final String provider, clientId, clientSecret;
    private String access, refresh;
    private long expires;
    private long createdGeneration;

    static final class Failure extends IOException {
        private static final long serialVersionUID = 1L;
        Failure(String message) { super(message); }
    }

    private MailTokens(String provider, String clientId, String clientSecret) {
        this.provider = provider;
        this.clientId = clientId;
        this.clientSecret = clientSecret == null ? "" : clientSecret;
    }

    private MailTokens(String provider, JSONObject fields) {
        this.provider = provider;
        clientId = fields.optString("client");
        clientSecret = fields.optString("secret");
        access = fields.optString("access");
        refresh = fields.optString("refresh");
        expires = fields.optLong("expires");
    }

    static String label(String provider) {
        return GOOGLE.equals(provider) ? "Gmail" : "Outlook";
    }

    private static SharedPreferences prefs(Context context, String provider) {
        return context.getSharedPreferences(PREFS + provider, Context.MODE_PRIVATE);
    }

    private static SecretKey key(String provider) throws Exception {
        String alias = KEY + provider;
        KeyStore store = KeyStore.getInstance("AndroidKeyStore");
        store.load(null);
        if (store.containsAlias(alias)) return (SecretKey) store.getKey(alias, null);
        KeyGenerator generator = KeyGenerator.getInstance("AES", "AndroidKeyStore");
        generator.init(new KeyGenParameterSpec.Builder(alias,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes("GCM").setEncryptionPaddings("NoPadding").build());
        return generator.generateKey();
    }

    static synchronized MailTokens get(Context context, String provider) {
        SharedPreferences p = prefs(context, provider);
        try {
            if (!p.contains("data")) return null;
            Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
            cipher.init(Cipher.DECRYPT_MODE, key(provider), new GCMParameterSpec(128,
                    Base64.decode(p.getString("iv", ""), Base64.NO_WRAP)));
            byte[] raw = cipher.doFinal(Base64.decode(p.getString("data", ""), Base64.NO_WRAP));
            MailTokens account = new MailTokens(provider, new JSONObject(new String(raw, UTF_8)));
            account.createdGeneration = generation;
            return account;
        } catch (Exception unavailable) {
            return null;
        }
    }

    private void store(Context context) throws Exception {
        if (createdGeneration != generation) throw new Failure("Account was disconnected.");
        JSONObject fields = new JSONObject().put("client", clientId).put("secret", clientSecret)
                .put("access", access).put("refresh", refresh).put("expires", expires);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE, key(provider));
        byte[] data = cipher.doFinal(fields.toString().getBytes(UTF_8));
        if (!prefs(context, provider).edit()
                .putString("iv", Base64.encodeToString(cipher.getIV(), Base64.NO_WRAP))
                .putString("data", Base64.encodeToString(data, Base64.NO_WRAP)).commit())
            throw new IOException();
    }

    static synchronized void disconnect(Context context, String provider) {
        generation++;
        prefs(context, provider).edit().clear().commit();
    }

    static String verifier() {
        byte[] bytes = new byte[64];
        new SecureRandom().nextBytes(bytes);
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String state() {
        byte[] bytes = new byte[16];
        new SecureRandom().nextBytes(bytes);
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    static String challenge(String verifier) throws Exception {
        return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(UTF_8)));
    }

    static String authorizeUrl(String provider, String clientId, String state, String challenge,
            String redirect) throws Exception {
        boolean google = GOOGLE.equals(provider);
        String url = (google ? GOOGLE_AUTH : MICROSOFT_AUTH)
                + "?response_type=code&client_id=" + encode(clientId)
                + "&redirect_uri=" + encode(redirect)
                + "&scope=" + encode(google ? GOOGLE_SCOPE : MICROSOFT_SCOPE)
                + "&state=" + encode(state)
                + "&code_challenge_method=S256&code_challenge=" + encode(challenge);
        return url + (google ? "&access_type=offline&prompt=consent" : "&response_mode=query");
    }

    static MailTokens connect(Context context, String provider, String clientId, String clientSecret,
            String code, String verifier, String redirect) throws Exception {
        JSONObject json = token(provider, form("grant_type", "authorization_code", "code", code,
                "redirect_uri", redirect, "client_id", clientId, "code_verifier", verifier,
                "client_secret", clientSecret == null ? "" : clientSecret));
        MailTokens fresh = new MailTokens(provider, clientId, clientSecret);
        fresh.createdGeneration = generation;
        fresh.adopt(json);
        if (fresh.refresh.isEmpty())
            throw new Failure(label(provider) + " did not return a refresh token.");
        fresh.store(context);
        return fresh;
    }

    private void adopt(JSONObject json) throws Exception {
        access = json.getString("access_token");
        expires = System.currentTimeMillis() + json.getLong("expires_in") * 1000;
        if (json.has("refresh_token")) refresh = json.getString("refresh_token");
    }

    String token(Context context) throws Exception {
        synchronized (MailTokens.class) {
            if (access != null && !access.isEmpty() && System.currentTimeMillis() < expires - 60000)
                return access;
            return refresh(context);
        }
    }

    String refresh(Context context) throws Exception {
        synchronized (MailTokens.class) {
            if (refresh == null || refresh.isEmpty())
                throw new Failure("Reconnect " + label(provider) + " in DroidRice settings.");
            adopt(token(provider, form("grant_type", "refresh_token", "refresh_token", refresh,
                    "client_id", clientId, "client_secret", clientSecret)));
            store(context);
            return access;
        }
    }

    static String form(String... pairs) throws Exception {
        StringBuilder form = new StringBuilder();
        for (int i = 0; i < pairs.length; i += 2) {
            if (form.length() > 0) form.append('&');
            form.append(encode(pairs[i])).append('=').append(encode(pairs[i + 1]));
        }
        return form.toString();
    }

    static String encode(String value) throws Exception {
        return URLEncoder.encode(value, "UTF-8");
    }

    private static JSONObject token(String provider, String form) throws Exception {
        URL url = new URL(GOOGLE.equals(provider) ? GOOGLE_TOKEN : MICROSOFT_TOKEN);
        HttpsURLConnection http = (HttpsURLConnection) url.openConnection();
        try {
            http.setConnectTimeout(7000);
            http.setReadTimeout(10000);
            http.setInstanceFollowRedirects(false);
            http.setUseCaches(false);
            http.setRequestMethod("POST");
            http.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            http.setRequestProperty("User-Agent", UA);
            byte[] body = form.getBytes(UTF_8);
            http.setDoOutput(true);
            http.setFixedLengthStreamingMode(body.length);
            try (OutputStream out = http.getOutputStream()) { out.write(body); }
            int status = http.getResponseCode();
            String text = read(status < 400 ? http.getInputStream() : http.getErrorStream());
            JSONObject json = text.isEmpty() ? new JSONObject() : new JSONObject(text);
            if (status != 200) {
                android.util.Log.w("DroidRice", "token " + provider + " status=" + status);
                String reason = json.optString("error_description", json.optString("error"));
                throw new Failure(reason.isEmpty()
                        ? label(provider) + " login failed (" + status + ")."
                        : label(provider) + ": " + reason);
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
                data.write(buffer, 0, n);
            }
            return new String(data.toByteArray(), UTF_8);
        }
    }
}
