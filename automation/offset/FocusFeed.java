package local.mocha.offset;

import android.content.ContentResolver;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.DocumentsContract;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class FocusFeed {
    static final String PREFS = "mocha.focus";
    static final String KEY_TREE = "tree";
    static final String KEY_VAULT = "vault";
    private static final long STALE_MS = 60000;
    private static final int MAX_BYTES = 2_000_000;

    static final class Snapshot {
        final String status, message;
        final List<FocusParser.Task> tasks;
        final List<String> sections;
        final String firstSection;

        Snapshot(String status, String message, List<FocusParser.Task> tasks,
                List<String> sections, String firstSection) {
            this.status = status;
            this.message = message == null ? "" : message;
            this.tasks = Collections.unmodifiableList(tasks);
            this.sections = Collections.unmodifiableList(sections);
            this.firstSection = firstSection;
        }
    }

    private static final Snapshot EMPTY = new Snapshot("loading", "", Collections.emptyList(),
            Collections.emptyList(), null);

    private final Context context;
    private final Handler main;
    private final Runnable redraw;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final SharedPreferences prefs;
    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener;
    private String cachedTree;
    private Snapshot snapshot = EMPTY;
    private String loadedKey = "";
    private String loadingKey = "";
    private long loadedAt;
    private boolean loading;
    private int generation;
    private boolean closed;

    FocusFeed(Context context, Handler main, Runnable redraw) {
        this.context = context;
        this.main = main;
        this.redraw = redraw;
        prefListener = (shared, key) -> {
            if (!KEY_TREE.equals(key)) return;
            cachedTree = null;
            loadedKey = "";
            loadedAt = 0;
            redraw.run();
        };
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.registerOnSharedPreferenceChangeListener(prefListener);
    }

    void close() {
        closed = true;
        generation++;
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
        worker.shutdownNow();
    }

    Snapshot snapshot() {
        return snapshot;
    }

    String summary() {
        return snapshot.status + " tasks=" + snapshot.tasks.size()
                + " sections=" + snapshot.sections.size();
    }

    static String treeUri(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_TREE, "");
    }

    static void setTreeUri(Context context, Uri uri) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_TREE, uri.toString())
                .putString(KEY_VAULT, vaultFromTree(uri))
                .apply();
    }

    static String vaultName(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String vault = prefs.getString(KEY_VAULT, "");
        if (!vault.isEmpty()) return vault;
        String tree = treeUri(context);
        return tree.isEmpty() ? "" : vaultFromTree(Uri.parse(tree));
    }

    private static String vaultFromTree(Uri uri) {
        String id;
        try {
            id = DocumentsContract.getTreeDocumentId(uri);
        } catch (RuntimeException unavailable) {
            id = uri.getLastPathSegment();
        }
        if (id == null) return "";
        int slash = id.lastIndexOf('/');
        if (slash >= 0) id = id.substring(slash + 1);
        int colon = id.lastIndexOf(':');
        if (colon >= 0) id = id.substring(colon + 1);
        return id.trim();
    }

    void ensure() {
        if (closed) return;
        String tree = treeUri();
        if (tree.isEmpty()) {
            cancelQuery();
            snapshot = new Snapshot("select", "Choose your Obsidian vault in DroidRice settings",
                    Collections.emptyList(), Collections.emptyList(), null);
            return;
        }
        String key = tree;
        if (loading && key.equals(loadingKey)) return;
        if (key.equals(loadedKey) && SystemClock.elapsedRealtime() - loadedAt < STALE_MS) return;
        startQuery(key, Uri.parse(tree));
    }

    private String treeUri() {
        if (cachedTree == null) cachedTree = treeUri(context);
        return cachedTree;
    }

    private void cancelQuery() {
        if (loading) {
            loading = false;
            loadingKey = "";
            generation++;
        }
        loadedKey = "";
    }

    private void startQuery(String key, Uri tree) {
        loading = true;
        loadingKey = key;
        int ticket = ++generation;
        worker.execute(() -> {
            Snapshot result;
            try {
                String markdown = readTodo(tree);
                if (markdown == null) {
                    result = new Snapshot("error", "TODO.md not found in selected folder",
                            Collections.emptyList(), Collections.emptyList(), null);
                } else {
                    FocusParser.Parsed parsed = FocusParser.parse(markdown);
                    result = new Snapshot("ready", "", parsed.tasks, parsed.sections,
                            parsed.firstSection);
                }
            } catch (SecurityException denied) {
                result = new Snapshot("error", "Folder access lost; choose it again",
                        Collections.emptyList(), Collections.emptyList(), null);
            } catch (Exception error) {
                result = new Snapshot("error", "Could not read TODO.md",
                        Collections.emptyList(), Collections.emptyList(), null);
            }
            final Snapshot done = result;
            main.post(() -> {
                if (closed || ticket != generation) return;
                loading = false;
                loadedKey = key;
                loadedAt = SystemClock.elapsedRealtime();
                snapshot = done;
                redraw.run();
            });
        });
    }

    private String readTodo(Uri treeUri) throws Exception {
        ContentResolver resolver = context.getContentResolver();
        String treeId = DocumentsContract.getTreeDocumentId(treeUri);
        Uri children = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeId);
        String[] projection = {
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME
        };
        String docId = null;
        try (Cursor cursor = resolver.query(children, projection, null, null, null)) {
            if (cursor != null) {
                while (cursor.moveToNext()) {
                    String name = cursor.getString(1);
                    if ("TODO.md".equalsIgnoreCase(name)) {
                        docId = cursor.getString(0);
                        break;
                    }
                }
            }
        }
        if (docId == null) return null;
        Uri docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId);
        try (InputStream input = resolver.openInputStream(docUri)) {
            if (input == null) return null;
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            byte[] buffer = new byte[8192];
            int read;
            while ((read = input.read(buffer)) != -1) {
                output.write(buffer, 0, read);
                if (output.size() > MAX_BYTES) break;
            }
            String text = new String(output.toByteArray(), StandardCharsets.UTF_8);
            if (text.startsWith("\uFEFF")) text = text.substring(1);
            return text;
        }
    }
}
