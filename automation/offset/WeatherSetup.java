package local.mocha.offset;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class WeatherSetup extends Activity {
    private static final int REQUEST_LOCATION = 1;
    private TextView status;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        show();
    }

    @Override protected void onResume() {
        super.onResume();
        show();
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == REQUEST_LOCATION) {
            refresh(true);
        }
    }

    private void show() {
        LinearLayout box = new LinearLayout(this);
        ScrollView scroll = SetupUi.scroll(this, box);
        SetupUi.header(box, "Weather", "Open-Meteo on the device location");
        LinearLayout card = SetupUi.card(box);
        SetupUi.cardTitle(card, "Weather widget");
        status = SetupUi.status(card, "");
        boolean allowed = WeatherFeed.hasPermission(this);
        boolean background = WeatherFeed.hasBackgroundPermission(this);
        WeatherFeed.Snapshot snapshot = WeatherFeed.cached(this);
        if (!allowed) {
            status.setText("Location permission needed");
            status.setTextColor(Colors.peach);
            SetupUi.body(card, "DroidRice uses your device location only to request current weather "
                    + "from Open-Meteo. No location history is stored.");
            Button grant = SetupUi.button(card, "Allow location", true, v -> requestPermissions(
                    new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,
                            Manifest.permission.ACCESS_FINE_LOCATION}, REQUEST_LOCATION));
            grant.setContentDescription("Allow location");
        } else {
            status.setText(snapshot != null && snapshot.valid
                    ? Math.round(snapshot.temp) + "° · " + WeatherFeed.condition(snapshot.code)
                    : "Location allowed, no reading yet");
            status.setTextColor(Colors.sapphire);
            SetupUi.body(card, "Uses the device location to request current conditions, today's high "
                    + "and low and a condition icon from Open-Meteo. The widget reuses the last "
                    + "location captured here unless background location is allowed.");
            if (!background) {
                SetupUi.body(card, "Background location is optional. Without it, open this screen "
                        + "after travelling to refresh the location used by the widget.");
                Button settings = SetupUi.button(card, "Location settings", false, v -> {
                    Intent intent = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", getPackageName(), null));
                    startActivity(intent);
                });
                settings.setContentDescription("Location settings");
            }
            Button refresh = SetupUi.button(card, "Refresh weather", true, v -> refresh(false));
            refresh.setContentDescription("Refresh weather");
        }
        SetupUi.body(box, "Add the widget from the launcher: long-press Home, open Widgets and pick DroidRice Weather.");
        setContentView(scroll);
    }

    private void refresh(boolean afterPermission) {
        if (status != null) {
            status.setText("Refreshing…");
            status.setTextColor(Colors.lavender);
        }
        new Thread(() -> {
            WeatherFeed.Snapshot fresh = WeatherFeed.refresh(this, true);
            WeatherWidget.updateAll(this, fresh);
            runOnUiThread(() -> { if (!isDestroyed()) show(); });
        }, "DroidRice weather").start();
        if (afterPermission) show();
    }
}
