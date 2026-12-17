package local.mocha.offset;

import android.Manifest;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONObject;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Open-Meteo current conditions using the device location. */
final class WeatherFeed {
    private static final String PREFS = "mocha.widgets";
    private static final String CACHE = "weather";
    private static final String UA = "DroidRice/0.15.9 (Android widget)";

    static final class Snapshot {
        final double temp, feels, high, low;
        final int code;
        final long updated;
        final String error;
        final boolean valid;

        Snapshot(double temp, double feels, double high, double low, int code, long updated,
                String error, boolean valid) {
            this.temp = temp;
            this.feels = feels;
            this.high = high;
            this.low = low;
            this.code = code;
            this.updated = updated;
            this.error = error;
            this.valid = valid;
        }
    }

    private static final class Failure extends IOException {
        private static final long serialVersionUID = 1L;
        Failure(String message) { super(message); }
    }

    private WeatherFeed() {}

    static boolean hasPermission(Context context) {
        return context.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION)
                == PackageManager.PERMISSION_GRANTED
                || context.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    static boolean hasBackgroundPermission(Context context) {
        return context.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION)
                == PackageManager.PERMISSION_GRANTED;
    }

    private static double[] storedCoordinates(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        if (!prefs.contains("lat") || !prefs.contains("lon")) return null;
        return new double[]{Double.longBitsToDouble(prefs.getLong("lat", 0)),
                Double.longBitsToDouble(prefs.getLong("lon", 0))};
    }

    private static void storeCoordinates(Context context, double[] at) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putLong("lat", Double.doubleToLongBits(at[0]))
                .putLong("lon", Double.doubleToLongBits(at[1])).apply();
    }

    /**
     * Background widget updates cannot read location without background permission, so they reuse
     * the last coordinates captured while the setup screen was in the foreground.
     */
    static Snapshot refresh(Context context, boolean foreground) {
        long now = System.currentTimeMillis();
        if (!hasPermission(context)) {
            Snapshot snapshot = new Snapshot(0, 0, 0, 0, 0, now, "Location permission needed", false);
            save(context, snapshot);
            return snapshot;
        }
        double[] at = null;
        if (foreground || hasBackgroundPermission(context)) {
            try {
                at = location(context);
                if (at != null) storeCoordinates(context, at);
            } catch (Exception ignored) {
            }
        }
        if (at == null) at = storedCoordinates(context);
        if (at == null) {
            String reason = "Open DroidRice weather settings to set location";
            Snapshot previous = cached(context);
            Snapshot snapshot = previous != null && previous.valid
                    ? new Snapshot(previous.temp, previous.feels, previous.high, previous.low,
                            previous.code, previous.updated, reason, true)
                    : new Snapshot(0, 0, 0, 0, 0, now, reason, false);
            save(context, snapshot);
            return snapshot;
        }
        try {
            String url = String.format(Locale.ROOT,
                    "https://api.open-meteo.com/v1/forecast?latitude=%.4f&longitude=%.4f"
                            + "&current=temperature_2m,apparent_temperature,weather_code"
                            + "&daily=temperature_2m_max,temperature_2m_min&timezone=auto&forecast_days=1",
                    at[0], at[1]);
            JSONObject json = new JSONObject(get(url));
            JSONObject current = json.getJSONObject("current");
            double temp = current.getDouble("temperature_2m");
            double feels = current.optDouble("apparent_temperature", temp);
            int code = current.optInt("weather_code", 0);
            double high = temp, low = temp;
            JSONObject daily = json.optJSONObject("daily");
            if (daily != null) {
                JSONArray max = daily.optJSONArray("temperature_2m_max");
                JSONArray min = daily.optJSONArray("temperature_2m_min");
                if (max != null && max.length() > 0) high = max.getDouble(0);
                if (min != null && min.length() > 0) low = min.getDouble(0);
            }
            Snapshot snapshot = new Snapshot(temp, feels, high, low, code, now, null, true);
            save(context, snapshot);
            return snapshot;
        } catch (Exception error) {
            String message = error.getMessage();
            String reason = message == null || message.isEmpty() ? "Weather unavailable" : message;
            Snapshot previous = cached(context);
            Snapshot snapshot = previous != null && previous.valid
                    ? new Snapshot(previous.temp, previous.feels, previous.high, previous.low,
                            previous.code, previous.updated, reason, true)
                    : new Snapshot(0, 0, 0, 0, 0, now, reason, false);
            save(context, snapshot);
            return snapshot;
        }
    }

    static Snapshot cached(Context context) {
        String raw = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(CACHE, "");
        if (raw.isEmpty()) return null;
        try {
            JSONObject json = new JSONObject(raw);
            String error = json.isNull("error") ? null : json.optString("error");
            return new Snapshot(json.optDouble("temp"), json.optDouble("feels"),
                    json.optDouble("high"), json.optDouble("low"), json.optInt("code"),
                    json.optLong("updated"), error, json.optBoolean("valid", false));
        } catch (Exception invalid) {
            return null;
        }
    }

    private static void save(Context context, Snapshot snapshot) {
        try {
            JSONObject json = new JSONObject().put("temp", snapshot.temp).put("feels", snapshot.feels)
                    .put("high", snapshot.high).put("low", snapshot.low).put("code", snapshot.code)
                    .put("updated", snapshot.updated).put("valid", snapshot.valid)
                    .put("error", snapshot.error == null ? JSONObject.NULL : snapshot.error);
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(CACHE, json.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    private static double[] location(Context context) throws Exception {
        LocationManager manager = context.getSystemService(LocationManager.class);
        if (manager == null) throw new Failure("Location unavailable");
        Location best = null;
        for (String provider : new String[]{LocationManager.NETWORK_PROVIDER,
                LocationManager.GPS_PROVIDER, LocationManager.PASSIVE_PROVIDER}) {
            try {
                Location known = manager.getLastKnownLocation(provider);
                if (known != null && (best == null || known.getTime() > best.getTime())) best = known;
            } catch (SecurityException | IllegalArgumentException ignored) {
            }
        }
        if (best == null || System.currentTimeMillis() - best.getTime() > 30 * 60 * 1000L) {
            Location current = current(context, manager);
            if (current != null) best = current;
        }
        if (best == null) throw new Failure("Waiting for location");
        return new double[]{best.getLatitude(), best.getLongitude()};
    }

    private static Location current(Context context, LocationManager manager) {
        String provider = manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
                ? LocationManager.NETWORK_PROVIDER : LocationManager.GPS_PROVIDER;
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Location> found = new AtomicReference<>();
        try {
            manager.getCurrentLocation(provider, null, context.getMainExecutor(), location -> {
                found.set(location);
                latch.countDown();
            });
            latch.await(6, TimeUnit.SECONDS);
        } catch (Exception ignored) {
        }
        return found.get();
    }

    private static String get(String url) throws Exception {
        HttpsURLConnection http = (HttpsURLConnection) new URL(url).openConnection();
        try {
            http.setConnectTimeout(7000);
            http.setReadTimeout(10000);
            http.setInstanceFollowRedirects(false);
            http.setUseCaches(false);
            http.setRequestProperty("Accept", "application/json");
            http.setRequestProperty("User-Agent", UA);
            int status = http.getResponseCode();
            if (status >= 400) throw new Failure("Weather HTTP " + status);
            try (InputStream in = http.getInputStream()) {
                ByteArrayOutputStream data = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                for (int n; (n = in.read(buffer)) != -1;) {
                    if (data.size() + n > 262144) throw new IOException();
                    data.write(buffer, 0, n);
                }
                return new String(data.toByteArray(), UTF_8);
            }
        } finally {
            http.disconnect();
        }
    }

    static String condition(int code) {
        if (code == 0) return "Clear";
        if (code <= 2) return "Partly cloudy";
        if (code == 3) return "Overcast";
        if (code == 45 || code == 48) return "Fog";
        if (code >= 51 && code <= 57) return "Drizzle";
        if (code >= 61 && code <= 67) return "Rain";
        if (code >= 71 && code <= 77) return "Snow";
        if (code >= 80 && code <= 82) return "Showers";
        if (code == 85 || code == 86) return "Snow showers";
        if (code >= 95) return "Thunderstorm";
        return "Weather";
    }

    static String icon(int code) {
        if (code == 0) return "sun";
        if (code <= 2) return "partly";
        if (code == 3) return "cloud";
        if (code == 45 || code == 48) return "fog";
        if (code >= 51 && code <= 57) return "rain";
        if (code >= 61 && code <= 67) return "rain";
        if (code >= 71 && code <= 77) return "snow";
        if (code >= 80 && code <= 82) return "rain";
        if (code == 85 || code == 86) return "snow";
        if (code >= 95) return "storm";
        return "cloud";
    }
}
