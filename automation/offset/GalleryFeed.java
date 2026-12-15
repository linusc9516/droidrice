package local.mocha.offset;

import android.Manifest;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.provider.MediaStore;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class GalleryFeed {
    static final String PREFS = "mocha.gallery";
    static final String KEY_ALBUM_ID = "album_id";
    static final String KEY_ALBUM_NAME = "album_name";
    private static final int TARGET_MAX = 1024;
    private static final int CACHE_SIZE = 4;

    static final class Album {
        final String id;
        final String name;
        final int count;

        Album(String id, String name, int count) {
            this.id = id;
            this.name = name;
            this.count = count;
        }
    }

    private final Context context;
    private final Handler main;
    private final Runnable redraw;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final SharedPreferences prefs;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener =
            (shared, key) -> { if (KEY_ALBUM_ID.equals(key) || KEY_ALBUM_NAME.equals(key)) reload(); };
    private List<String> selected = Collections.emptyList();
    private final LinkedHashMap<Integer, Bitmap> cache = new LinkedHashMap<>(CACHE_SIZE, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<Integer, Bitmap> eldest) {
            if (size() <= CACHE_SIZE) return false;
            Bitmap bitmap = eldest.getValue();
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
            return true;
        }
    };
    private final Set<Integer> pending = new HashSet<>();
    private final Set<Integer> failed = new HashSet<>();
    private String albumId = "";
    private String albumName = "";
    private volatile int generation;
    private volatile boolean closed;
    private boolean loading;

    GalleryFeed(Context context, Handler main, Runnable redraw) {
        this.context = context;
        this.main = main;
        this.redraw = redraw;
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.registerOnSharedPreferenceChangeListener(listener);
        reload();
    }

    static String albumName(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_ALBUM_NAME, "");
    }

    static String albumId(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_ALBUM_ID, "");
    }

    static boolean hasAlbum(Context context) {
        return !albumId(context).isEmpty();
    }

    static void setAlbum(Context context, String id, String name) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_ALBUM_ID, id)
                .putString(KEY_ALBUM_NAME, name)
                .apply();
    }

    static void clearAlbum(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .remove(KEY_ALBUM_ID)
                .remove(KEY_ALBUM_NAME)
                .apply();
    }

    static String photoPermission() {
        return Build.VERSION.SDK_INT >= 33
                ? Manifest.permission.READ_MEDIA_IMAGES
                : Manifest.permission.READ_EXTERNAL_STORAGE;
    }

    static boolean hasPhotoPermission(Context context) {
        if (Build.VERSION.SDK_INT >= 33) {
            if (context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED) return true;
            return Build.VERSION.SDK_INT >= 34
                    && context.checkSelfPermission("android.permission.READ_MEDIA_VISUAL_USER_SELECTED")
                    == android.content.pm.PackageManager.PERMISSION_GRANTED;
        }
        return context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    static boolean hasFullPhotoPermission(Context context) {
        if (Build.VERSION.SDK_INT >= 33) {
            return context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES)
                    == android.content.pm.PackageManager.PERMISSION_GRANTED;
        }
        return context.checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE)
                == android.content.pm.PackageManager.PERMISSION_GRANTED;
    }

    static List<Album> albums(Context context) {
        Map<String, Album> byId = new HashMap<>();
        String[] projection = {
                MediaStore.Images.Media.BUCKET_ID,
                MediaStore.Images.Media.BUCKET_DISPLAY_NAME
        };
        try (Cursor cursor = context.getContentResolver().query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                MediaStore.Images.Media.BUCKET_ID + " IS NOT NULL",
                null,
                MediaStore.Images.Media.DATE_ADDED + " DESC")) {
            if (cursor == null) return Collections.emptyList();
            int idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_ID);
            int nameColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media.BUCKET_DISPLAY_NAME);
            while (cursor.moveToNext()) {
                String id = cursor.getString(idColumn);
                if (id == null || id.isEmpty()) continue;
                String name = cursor.getString(nameColumn);
                if (name == null || name.isEmpty()) name = "Unnamed album";
                Album existing = byId.get(id);
                if (existing == null) byId.put(id, new Album(id, name, 1));
                else byId.put(id, new Album(id, existing.name, existing.count + 1));
            }
        } catch (RuntimeException unavailable) {
            return Collections.emptyList();
        }
        List<Album> result = new ArrayList<>(byId.values());
        result.sort((a, b) -> {
            int countOrder = Integer.compare(b.count, a.count);
            return countOrder != 0 ? countOrder : a.name.compareToIgnoreCase(b.name);
        });
        return result;
    }

    int count() {
        return selected.size();
    }

    Bitmap bitmap(int index) {
        if (selected.isEmpty() || index < 0 || index >= selected.size()) return null;
        Bitmap cached = cache.get(index);
        if (cached != null) return cached;
        request(index);
        request((index + 1) % selected.size());
        request((index - 1 + selected.size()) % selected.size());
        return null;
    }

    String summary() {
        return "album=" + (albumName.isEmpty() ? "none" : albumName)
                + " images=" + selected.size() + " cached=" + cache.size()
                + " failed=" + failed.size() + (loading ? " loading" : "");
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
        albumId = albumId(context);
        albumName = albumName(context);
        if (albumId.isEmpty()) {
            selected = Collections.emptyList();
            loading = false;
            main.post(redraw);
            return;
        }
        loading = true;
        worker.execute(() -> {
            List<String> found = albumImages(albumId);
            main.post(() -> {
                if (closed || token != generation) return;
                selected = found;
                loading = false;
                redraw.run();
            });
        });
    }

    private List<String> albumImages(String id) {
        List<String> out = new ArrayList<>();
        String[] projection = {MediaStore.Images.Media._ID};
        try (Cursor cursor = context.getContentResolver().query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                projection,
                MediaStore.Images.Media.BUCKET_ID + "=?",
                new String[]{id},
                MediaStore.Images.Media.DATE_ADDED + " DESC, " + MediaStore.Images.Media._ID + " DESC")) {
            if (cursor == null) return out;
            int idColumn = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID);
            while (cursor.moveToNext()) {
                long imageId = cursor.getLong(idColumn);
                out.add(ContentUris.withAppendedId(
                        MediaStore.Images.Media.EXTERNAL_CONTENT_URI, imageId).toString());
            }
        } catch (RuntimeException unavailable) {
            return out;
        }
        return out;
    }

    private void request(int index) {
        if (closed || index < 0 || index >= selected.size()
                || cache.containsKey(index) || pending.contains(index) || failed.contains(index)) return;
        final int token = generation;
        final String uri = selected.get(index);
        pending.add(index);
        worker.execute(() -> {
            Bitmap decoded = decode(uri);
            main.post(() -> {
                if (closed || token != generation) {
                    if (decoded != null) decoded.recycle();
                    return;
                }
                pending.remove(index);
                if (decoded == null) {
                    failed.add(index);
                } else {
                    Bitmap old = cache.put(index, decoded);
                    if (old != null && old != decoded && !old.isRecycled()) old.recycle();
                }
                redraw.run();
            });
        });
    }

    private void recycle() {
        for (Bitmap bitmap : cache.values()) {
            if (bitmap != null && !bitmap.isRecycled()) bitmap.recycle();
        }
        cache.clear();
        pending.clear();
        failed.clear();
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
