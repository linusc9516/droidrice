package local.mocha.offset;

import android.content.Context;
import android.content.SharedPreferences;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;
import android.util.Base64;
import java.security.KeyStore;
import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import org.json.JSONArray;
import static java.nio.charset.StandardCharsets.UTF_8;

final class LastAccount {
    private static final String ALIAS = "mocha.lastfm";
    private static LastAccount account;
    private static boolean loaded;
    final LastFm api;
    final String user, session;

    private LastAccount(JSONArray fields) throws Exception {
        api = new LastFm(fields.getString(0),fields.getString(1),LastFm::https);
        user = fields.getString(2);
        session = fields.getString(3);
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

    static synchronized LastAccount get(Context context) {
        if (!loaded) {
            SharedPreferences p = prefs(context);
            try {
                if (p.contains("data")) {
                    Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
                    cipher.init(Cipher.DECRYPT_MODE,key(),new GCMParameterSpec(128,
                            Base64.decode(p.getString("iv",""),Base64.NO_WRAP)));
                    byte[] raw = cipher.doFinal(Base64.decode(p.getString("data",""),Base64.NO_WRAP));
                    account = new LastAccount(new JSONArray(new String(raw,UTF_8)));
                }
            } catch (Exception unavailable) {
                return null;
            }
            loaded = true;
        }
        return account;
    }

    static synchronized void save(Context context, JSONArray fields) throws Exception {
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.ENCRYPT_MODE,key());
        byte[] data = cipher.doFinal(fields.toString().getBytes(UTF_8));
        if (!prefs(context).edit().putString("iv",Base64.encodeToString(cipher.getIV(),Base64.NO_WRAP))
                .putString("data",Base64.encodeToString(data,Base64.NO_WRAP)).commit())
            throw new java.io.IOException();
        account = new LastAccount(fields);
        loaded = true;
    }

    static synchronized void disconnect(Context context) {
        prefs(context).edit().clear().apply();
        account = null;
        loaded = true;
    }
}
