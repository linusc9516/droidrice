package local.mocha.offset;

import android.content.Context;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Liked Songs membership for one track, read and written through the Spotify Web API. */
final class SpotifyLibrary {
    private static final String LIBRARY = "https://api.spotify.com/v1/me/library";

    static final class Failure extends IOException {
        private static final long serialVersionUID = 1L;
        Failure(String message) { super(message); }
    }

    static Boolean saved(Context context, String uri) throws Exception {
        String body = call(context,"GET",LIBRARY + "/contains?uris=" + SpotifyAccount.encode(uri),false);
        JSONArray result = new JSONArray(body);
        if (result.length() != 1) throw new Failure("Spotify returned an unexpected library answer.");
        return result.getBoolean(0);
    }

    static void setSavedAndVerify(Context context, String uri, boolean desired) throws Exception {
        call(context,desired ? "PUT" : "DELETE",
                LIBRARY + "?uris=" + SpotifyAccount.encode(uri),false);
        long[] delays = {1000,2000,4000};
        for (int attempt = 0; ; attempt++) {
            if (Boolean.valueOf(desired).equals(saved(context,uri))) return;
            if (attempt == delays.length) break;
            Thread.sleep(delays[attempt]);
        }
        throw new Failure("Spotify has not confirmed the change.");
    }

    private static String call(Context context, String method, String url, boolean retried)
            throws Exception {
        SpotifyAccount account = SpotifyAccount.get(context);
        if (account == null) throw new Failure("Connect Spotify in DroidRice settings.");
        HttpsURLConnection http = (HttpsURLConnection) new URL(url).openConnection();
        try {
            http.setConnectTimeout(7000);
            http.setReadTimeout(10000);
            http.setInstanceFollowRedirects(false);
            http.setUseCaches(false);
            http.setRequestMethod(method);
            http.setRequestProperty("Authorization","Bearer " + account.token(context));
            http.setRequestProperty("User-Agent","DroidRice/0.15.6 (Android wallpaper)");
            if (method.equals("PUT")) {
                // Parameters travel in the query string; send an explicit empty body.
                http.setDoOutput(true);
                http.setFixedLengthStreamingMode(0);
                http.getOutputStream().close();
            }
            int status = http.getResponseCode();
            String body = read(status < 400 ? http.getInputStream() : http.getErrorStream());
            if (status == 401 && !retried) {
                account.refresh(context);
                return call(context,method,url,true);
            }
            return switch (status) {
                case 200, 204 -> body;
                case 400 -> throw new Failure("Spotify rejected this track.");
                case 401, 403 -> throw new Failure("Reconnect Spotify in DroidRice settings.");
                case 429 -> throw new Failure("Spotify rate limit reached. Try later.");
                default -> throw new Failure("Could not reach Spotify.");
            };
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
