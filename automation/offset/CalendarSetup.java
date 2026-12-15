package local.mocha.offset;

import android.Manifest;
import android.app.Activity;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.CheckBox;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;
import java.util.Set;

public final class CalendarSetup extends Activity {
    private static final int REQUEST_CALENDAR = 1;
    private LinearLayout box;
    private TextView status;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        show();
    }

    private void show() {
        box = new LinearLayout(this);
        ScrollView scroll = SetupUi.scroll(this, box);
        SetupUi.header(box, "Calendar", "Agenda on the Home calendar card");

        LinearLayout card = SetupUi.card(box);
        SetupUi.cardTitle(card, "Google calendars");
        status = SetupUi.status(card, "");
        if (!CalendarFeed.hasPermission(this)) {
            status.setText("Permission needed");
            status.setTextColor(Colors.peach);
            SetupUi.body(card, "DroidRice reads the selected Google calendars from Android's "
                    + "synced calendar store. Grant calendar read access, then choose which calendars "
                    + "appear on Home.");
            SetupUi.button(card, "Grant calendar access", true, v -> requestPermissions(
                    new String[]{Manifest.permission.READ_CALENDAR}, REQUEST_CALENDAR));
            setContentView(scroll);
            return;
        }
        SetupUi.body(card, "Tick the Google calendars to show on Home. "
                + "Changes save immediately.");
        setContentView(scroll);
        load();
    }

    private void load() {
        status.setText("Loading calendars…");
        new Thread(() -> {
            List<CalendarFeed.CalendarInfo> calendars = CalendarFeed.googleCalendars(this);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                populate(calendars);
            });
        }, "Calendar list").start();
    }

    private void populate(List<CalendarFeed.CalendarInfo> calendars) {
        if (calendars.isEmpty()) {
            status.setText("No calendars found");
            status.setTextColor(Colors.peach);
            SetupUi.body(box, "No Google calendars found. Add a Google account and sync Calendar first.");
            return;
        }
        Set<Long> selected = CalendarFeed.selected(this);
        updateStatus(selected.size());
        SetupUi.section(box, "Choose calendars");
        LinearLayout list = SetupUi.card(box);
        for (CalendarFeed.CalendarInfo info : calendars) {
            CheckBox check = SetupUi.check(list, info.name + "\n" + info.account);
            check.setChecked(selected.contains(info.id));
            check.setOnCheckedChangeListener((button, checked) -> {
                Set<Long> ids = CalendarFeed.selected(this);
                if (checked) ids.add(info.id);
                else ids.remove(info.id);
                CalendarFeed.setSelected(this, ids);
                updateStatus(ids.size());
            });
        }
    }

    private void updateStatus(int count) {
        status.setText(count == 0 ? "No calendars selected"
                : count + " calendar" + (count == 1 ? "" : "s") + " selected");
        status.setTextColor(count == 0 ? Colors.peach : Colors.sapphire);
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == REQUEST_CALENDAR) show();
    }
}
