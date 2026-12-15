package local.mocha.offset;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Handler;
import java.io.IOException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class WallpaperFeed {
    static final String PREFS = "mocha.wallpaper";
    static final String KEY_URI = "uri";
    private static final int TARGET_MAX = 2048;

    private final Context context;
    private final Handler main;
    private final Runnable redraw;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final SharedPreferences prefs;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener =
            (shared, key) -> { if (KEY_URI.equals(key)) reload(); };
    private volatile Bitmap bitmap;
    private volatile int generation;
    private volatile boolean closed;
    private volatile boolean loading;
    private volatile boolean failed;

    WallpaperFeed(Context context, Handler main, Runnable redraw) {
        this.context = context;
        this.main = main;
        this.redraw = redraw;
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.registerOnSharedPreferenceChangeListener(listener);
        reload();
    }

    static String uri(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_URI, "");
    }

    static boolean hasCustom(Context context) {
        return !uri(context).isEmpty();
    }

    static void setUri(Context context, String value) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_URI, value).apply();
    }

    static void clear(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .remove(KEY_URI).apply();
    }

    static boolean hasAccess(Context context) {
        String value = uri(context);
        if (value.isEmpty()) return false;
        Uri target = Uri.parse(value);
        for (android.content.UriPermission permission
                : context.getContentResolver().getPersistedUriPermissions()) {
            if (target.equals(permission.getUri()) && permission.isReadPermission()) return true;
        }
        return false;
    }

    Bitmap bitmap() {
        return bitmap;
    }

    String summary() {
        return "custom=" + !uri(context).isEmpty() + " loaded=" + (bitmap != null)
                + (loading ? " loading" : "") + (failed ? " failed" : "");
    }

    void close() {
        closed = true;
        generation++;
        prefs.unregisterOnSharedPreferenceChangeListener(listener);
        worker.shutdownNow();
        recycle();
    }

    private void reload() {
        int token = ++generation;
        recycle();
        String value = uri(context);
        failed = false;
        if (value.isEmpty()) {
            loading = false;
            main.post(redraw);
            return;
        }
        loading = true;
        worker.execute(() -> {
            Bitmap decoded = decode(value);
            main.post(() -> {
                if (closed || token != generation) {
                    if (decoded != null) decoded.recycle();
                    return;
                }
                bitmap = decoded;
                loading = false;
                failed = decoded == null;
                redraw.run();
            });
        });
    }

    private void recycle() {
        Bitmap old = bitmap;
        bitmap = null;
        if (old != null && !old.isRecycled()) old.recycle();
    }

    private Bitmap decode(String value) {
        ContentResolver resolver = context.getContentResolver();
        try {
            ImageDecoder.Source source = ImageDecoder.createSource(resolver, Uri.parse(value));
            return ImageDecoder.decodeBitmap(source, (decoder, info, src) -> {
                decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                int width = info.getSize().getWidth();
                int height = info.getSize().getHeight();
                int longest = Math.max(width, height);
                if (longest > TARGET_MAX) {
                    float scale = TARGET_MAX / (float) longest;
                    decoder.setTargetSize(Math.max(1, Math.round(width * scale)),
                            Math.max(1, Math.round(height * scale)));
                }
            });
        } catch (IOException | RuntimeException | OutOfMemoryError error) {
            return null;
        }
    }
}
