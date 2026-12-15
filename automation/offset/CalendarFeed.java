package local.mocha.offset;

import android.Manifest;
import android.content.ContentUris;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.database.ContentObserver;
import android.database.Cursor;
import android.net.Uri;
import android.os.Handler;
import android.os.SystemClock;
import android.provider.CalendarContract;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class CalendarFeed {
    static final String PREFS = "mocha.calendar";
    static final String KEY_IDS = "ids";
    private static final String GOOGLE_ACCOUNT = "com.google";
    private static final long STALE_MS = 60000;
    private static final String[] EVENT_PROJECTION = {
            CalendarContract.Instances.BEGIN,
            CalendarContract.Instances.END,
            CalendarContract.Instances.TITLE,
            CalendarContract.Instances.EVENT_LOCATION,
            CalendarContract.Instances.ALL_DAY,
            CalendarContract.Instances.CALENDAR_ID
    };

    static final class Event {
        final long begin, end;
        final boolean allDay;
        final String title, location;
        final long calendarId;

        Event(long begin, long end, boolean allDay, String title, String location, long calendarId) {
            this.begin = begin;
            this.end = end;
            this.allDay = allDay;
            this.title = title == null || title.trim().isEmpty() ? "Untitled" : title.trim();
            this.location = location == null ? "" : location.trim();
            this.calendarId = calendarId;
        }
    }

    static final class Snapshot {
        final String status;
        final List<Event> events;

        Snapshot(String status, List<Event> events) {
            this.status = status;
            this.events = Collections.unmodifiableList(new ArrayList<>(events));
        }
    }

    static final class CalendarInfo {
        final long id;
        final String name, account;
        final int color;

        CalendarInfo(long id, String name, String account, int color) {
            this.id = id;
            this.name = name;
            this.account = account;
            this.color = color;
        }
    }

    private final Context context;
    private final Handler main;
    private final Runnable redraw;
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private final ContentObserver observer;
    private final SharedPreferences prefs;
    private final SharedPreferences.OnSharedPreferenceChangeListener prefListener;
    private boolean observing;
    private Set<Long> selectedCache;
    private String dayKey;
    private Set<Long> dayKeyIds;
    private long dayKeyEpoch = Long.MIN_VALUE;
    private long dayStart, dayEnd;
    private Snapshot snapshot = new Snapshot("loading", Collections.emptyList());
    private String loadedKey = "";
    private String loadingKey = "";
    private long loadedAt;
    private boolean loading;
    private int generation;
    private boolean closed;

    CalendarFeed(Context context, Handler main, Runnable redraw) {
        this.context = context;
        this.main = main;
        this.redraw = redraw;
        prefListener = (shared, key) -> {
            if (!KEY_IDS.equals(key)) return;
            selectedCache = null;
            dayKey = null;
            loadedKey = "";
            loadedAt = 0;
            redraw.run();
        };
        observer = new ContentObserver(main) {
            @Override public void onChange(boolean selfChange) {
                if (closed) return;
                loadedKey = "";
                loadedAt = 0;
                redraw.run();
            }
        };
        prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        prefs.registerOnSharedPreferenceChangeListener(prefListener);
        if (hasPermission(context)) registerObserver();
    }

    void close() {
        closed = true;
        generation++;
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener);
        unregisterObserver();
        worker.shutdownNow();
    }

    private void registerObserver() {
        if (observing || closed) return;
        try {
            context.getContentResolver().registerContentObserver(
                    CalendarContract.CONTENT_URI, true, observer);
            observing = true;
        } catch (SecurityException denied) {
            observing = false;
        }
    }

    private void unregisterObserver() {
        if (!observing) return;
        try {
            context.getContentResolver().unregisterContentObserver(observer);
        } catch (RuntimeException ignored) {
        }
        observing = false;
    }

    Snapshot snapshot() {
        return snapshot;
    }

    String summary() {
        return snapshot.status + " selected=" + selected(context).size()
                + " events=" + snapshot.events.size();
    }

    static boolean hasPermission(Context context) {
        return context.checkSelfPermission(Manifest.permission.READ_CALENDAR)
                == PackageManager.PERMISSION_GRANTED;
    }

    static Set<Long> selected(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        Set<String> raw = prefs.getStringSet(KEY_IDS, Collections.emptySet());
        Set<Long> ids = new HashSet<>();
        for (String value : raw) {
            try {
                ids.add(Long.parseLong(value));
            } catch (NumberFormatException ignored) {
                // Ignore corrupt entries.
            }
        }
        return ids;
    }

    static void setSelected(Context context, Set<Long> ids) {
        Set<String> raw = new HashSet<>();
        for (Long id : ids) raw.add(Long.toString(id));
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putStringSet(KEY_IDS, raw).apply();
    }

    static List<CalendarInfo> googleCalendars(Context context) {
        List<CalendarInfo> out = new ArrayList<>();
        String[] projection = {
                CalendarContract.Calendars._ID,
                CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                CalendarContract.Calendars.ACCOUNT_NAME,
                CalendarContract.Calendars.CALENDAR_COLOR
        };
        try (Cursor cursor = context.getContentResolver().query(CalendarContract.Calendars.CONTENT_URI,
                projection,
                CalendarContract.Calendars.ACCOUNT_TYPE + "=?",
                new String[]{GOOGLE_ACCOUNT},
                CalendarContract.Calendars.ACCOUNT_NAME + " COLLATE NOCASE, "
                        + CalendarContract.Calendars.CALENDAR_DISPLAY_NAME + " COLLATE NOCASE")) {
            if (cursor == null) return out;
            int idColumn = cursor.getColumnIndexOrThrow(CalendarContract.Calendars._ID);
            int nameColumn = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME);
            int accountColumn = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.ACCOUNT_NAME);
            int colorColumn = cursor.getColumnIndexOrThrow(CalendarContract.Calendars.CALENDAR_COLOR);
            while (cursor.moveToNext()) {
                String name = cursor.getString(nameColumn);
                String account = cursor.getString(accountColumn);
                out.add(new CalendarInfo(cursor.getLong(idColumn),
                        name == null || name.trim().isEmpty() ? "Unnamed calendar" : name.trim(),
                        account == null ? "" : account, cursor.getInt(colorColumn)));
            }
        } catch (SecurityException denied) {
            out.clear();
        }
        return out;
    }

    void ensure(LocalDate today) {
        if (closed) return;
        if (!hasPermission(context)) {
            unregisterObserver();
            cancelQuery();
            snapshot = new Snapshot("permission", Collections.emptyList());
            return;
        }
        registerObserver();
        Set<Long> ids = selectedIds();
        if (ids.isEmpty()) {
            cancelQuery();
            snapshot = new Snapshot("select", Collections.emptyList());
            return;
        }
        long epoch = today.toEpochDay();
        if (dayKey == null || epoch != dayKeyEpoch || !ids.equals(dayKeyIds)) {
            ZoneId zone = ZoneId.systemDefault();
            dayStart = today.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
            dayEnd = today.plusDays(31).atStartOfDay(zone).toInstant().toEpochMilli();
            List<Long> sorted = new ArrayList<>(ids);
            Collections.sort(sorted);
            dayKey = sorted + ":" + dayStart + ":" + dayEnd;
            dayKeyIds = ids;
            dayKeyEpoch = epoch;
        }
        String key = dayKey;
        if (loading && key.equals(loadingKey)) return;
        if (key.equals(loadedKey) && SystemClock.elapsedRealtime() - loadedAt < STALE_MS) return;
        startQuery(key, new ArrayList<>(ids), dayStart, dayEnd);
    }

    private Set<Long> selectedIds() {
        if (selectedCache == null) selectedCache = Collections.unmodifiableSet(selected(context));
        return selectedCache;
    }

    private void cancelQuery() {
        if (loading) {
            loading = false;
            loadingKey = "";
            generation++;
        }
        loadedKey = "";
    }

    private void startQuery(String key, List<Long> ids, long start, long end) {
        loading = true;
        loadingKey = key;
        int ticket = ++generation;
        worker.execute(() -> {
            Snapshot result;
            try {
                Set<Long> allowed = allowedCalendarIds();
                ids.retainAll(allowed);
                result = ids.isEmpty()
                        ? new Snapshot("select", Collections.emptyList())
                        : new Snapshot("ready", query(ids, start, end));
            } catch (Exception error) {
                result = new Snapshot("error", Collections.emptyList());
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

    private Set<Long> allowedCalendarIds() {
        Set<Long> ids = new HashSet<>();
        String[] projection = {CalendarContract.Calendars._ID};
        try (Cursor cursor = context.getContentResolver().query(CalendarContract.Calendars.CONTENT_URI,
                projection,
                CalendarContract.Calendars.ACCOUNT_TYPE + "=?",
                new String[]{GOOGLE_ACCOUNT}, null)) {
            if (cursor == null) return ids;
            while (cursor.moveToNext()) ids.add(cursor.getLong(0));
        }
        return ids;
    }

    private List<Event> query(List<Long> ids, long start, long end) {
        StringBuilder selection = new StringBuilder(CalendarContract.Instances.CALENDAR_ID).append(" IN (");
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) selection.append(',');
            selection.append(ids.get(i));
        }
        selection.append(')');
        Uri.Builder uri = CalendarContract.Instances.CONTENT_URI.buildUpon();
        ContentUris.appendId(uri, start);
        ContentUris.appendId(uri, end);
        ZoneId zone = ZoneId.systemDefault();
        List<Event> events = new ArrayList<>();
        try (Cursor cursor = context.getContentResolver().query(uri.build(), EVENT_PROJECTION,
                selection.toString(), null, CalendarContract.Instances.BEGIN + " ASC")) {
            if (cursor == null) return events;
            int beginColumn = cursor.getColumnIndexOrThrow(CalendarContract.Instances.BEGIN);
            int endColumn = cursor.getColumnIndexOrThrow(CalendarContract.Instances.END);
            int titleColumn = cursor.getColumnIndexOrThrow(CalendarContract.Instances.TITLE);
            int locationColumn = cursor.getColumnIndexOrThrow(CalendarContract.Instances.EVENT_LOCATION);
            int allDayColumn = cursor.getColumnIndexOrThrow(CalendarContract.Instances.ALL_DAY);
            int calendarColumn = cursor.getColumnIndexOrThrow(CalendarContract.Instances.CALENDAR_ID);
            while (cursor.moveToNext()) {
                long begin = cursor.getLong(beginColumn);
                long finish = cursor.getLong(endColumn);
                boolean allDay = cursor.getInt(allDayColumn) != 0;
                if (allDay) {
                    LocalDate first = Instant.ofEpochMilli(begin).atZone(ZoneOffset.UTC).toLocalDate();
                    LocalDate last = finish > begin
                            ? Instant.ofEpochMilli(finish).atZone(ZoneOffset.UTC).toLocalDate()
                            : first.plusDays(1);
                    if (!last.isAfter(first)) last = first.plusDays(1);
                    begin = first.atStartOfDay(zone).toInstant().toEpochMilli();
                    finish = last.atStartOfDay(zone).toInstant().toEpochMilli();
                }
                if (finish < begin) finish = begin;
                events.add(new Event(begin, finish, allDay,
                        cursor.getString(titleColumn), cursor.getString(locationColumn),
                        cursor.getLong(calendarColumn)));
            }
        }
        events.sort((a, b) -> {
            int compare = Long.compare(a.begin, b.begin);
            if (compare != 0) return compare;
            return a.title.compareToIgnoreCase(b.title);
        });
        return events;
    }
}
