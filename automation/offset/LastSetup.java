package local.mocha.offset;

import android.Manifest;
import android.app.Activity;
import android.app.NotificationManager;
import android.app.WallpaperInfo;
import android.app.WallpaperManager;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

public final class LastSetup extends Activity {
    private static final int REQUEST_CALENDAR = 1;
    private static final int REQUEST_MIC = 2;
    private static final String SECURE_SETTINGS_COMMAND =
            "adb shell pm grant local.mocha.offset android.permission.WRITE_SECURE_SETTINGS";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    @Override protected void onResume() {
        super.onResume();
        show();
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == REQUEST_CALENDAR || request == REQUEST_MIC) show();
    }

    private void show() {
        LinearLayout box = new LinearLayout(this);
        ScrollView scroll = SetupUi.scroll(this, box);
        SetupUi.header(box, "Setup", "Home wallpaper and integrations");

        SetupUi.section(box, "Get started");
        boolean liveWallpaper = liveWallpaperActive();
        addActionCard(box, "Live wallpaper",
                liveWallpaper ? "Active" : "Not active",
                liveWallpaper ? Colors.sapphire : Colors.peach,
                "DroidRice must be set as the Home live wallpaper. Your lock screen wallpaper is left unchanged.",
                liveWallpaper ? "Change live wallpaper" : "Set live wallpaper", !liveWallpaper,
                this::chooseLiveWallpaper);
        boolean notificationAccess = notificationAccess();
        addActionCard(box, "Notification access",
                notificationAccess ? "Allowed" : "Needed for media card",
                notificationAccess ? Colors.sapphire : Colors.peach,
                "Lets the media card read the active player and controls. Notification content is filtered out.",
                notificationAccess ? "Manage notification access" : "Enable notification access",
                !notificationAccess, this::openNotificationAccess);
        boolean calendarPermission = CalendarFeed.hasPermission(this);
        int calendars = CalendarFeed.selected(this).size();
        String calendarStatus;
        int calendarColor;
        if (!calendarPermission) {
            calendarStatus = "Permission needed";
            calendarColor = Colors.peach;
        } else if (calendars == 0) {
            calendarStatus = "Permission granted, no calendars selected";
            calendarColor = Colors.peach;
        } else {
            calendarStatus = calendars + " calendar" + (calendars == 1 ? "" : "s") + " selected";
            calendarColor = Colors.sapphire;
        }
        addActionCard(box, "Calendar", calendarStatus, calendarColor,
                "Reads selected Google calendars from Android's synced calendar store, read-only.",
                calendarPermission ? "Choose calendars" : "Grant calendar access",
                !calendarPermission || calendars == 0,
                calendarPermission ? () -> startActivity(new Intent(this, CalendarSetup.class))
                        : () -> requestPermissions(new String[]{Manifest.permission.READ_CALENDAR},
                                REQUEST_CALENDAR));
        boolean microphone = checkSelfPermission(Manifest.permission.RECORD_AUDIO)
                == PackageManager.PERMISSION_GRANTED;
        addActionCard(box, "Visualizer microphone",
                microphone ? "Allowed" : "Optional",
                microphone ? Colors.sapphire : Colors.subtext,
                "Optional. Lets the media card show a real audio spectrum during local playback.",
                microphone ? null : "Allow microphone", false,
                microphone ? null : () -> requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO},
                        REQUEST_MIC));
        boolean secureSettings = checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                == PackageManager.PERMISSION_GRANTED;
        addActionCard(box, "Home-page scrolling",
                secureSettings ? "Granted" : "Optional ADB grant",
                secureSettings ? Colors.sapphire : Colors.subtext,
                secureSettings
                        ? "DroidRice can restore Home-page scrolling after unlock."
                        : "Only needed on some launchers, including HyperOS, if scrolling resets after reboot. "
                                + "Run this once over ADB:\n" + SECURE_SETTINGS_COMMAND,
                secureSettings ? null : "Copy ADB command", false,
                secureSettings ? null : this::copySecureSettingsCommand);

        SetupUi.section(box, "Widgets");
        boolean gmail = MailTokens.get(this, MailTokens.GOOGLE) != null;
        boolean outlook = MailTokens.get(this, MailTokens.MICROSOFT) != null;
        String mailStatus;
        if (gmail && outlook) mailStatus = "Gmail and Outlook connected";
        else if (gmail) mailStatus = "Gmail connected, Outlook not connected";
        else if (outlook) mailStatus = "Outlook connected, Gmail not connected";
        else mailStatus = "Not connected";
        addCard(box, "Inbox widget", mailStatus,
                gmail || outlook ? Colors.sapphire : Colors.subtext,
                "Recent Gmail, forwarded linus@ mail and high-importance Outlook mail.",
                "Manage mail", MailSetup.class);
        boolean weatherAllowed = WeatherFeed.hasPermission(this);
        addCard(box, "Weather widget",
                weatherAllowed ? "Location allowed" : "Location permission needed",
                weatherAllowed ? Colors.sapphire : Colors.subtext,
                "Current conditions from Open-Meteo using the device location.",
                "Manage weather", WeatherSetup.class);
        SetupUi.body(box, "Add widgets from the launcher: long-press Home, open Widgets and pick DroidRice.");

        SetupUi.section(box, "Music");
        LastAccount lastFm = LastAccount.get(this);
        addCard(box, "Last.fm hearts",
                lastFm == null ? "Not connected" : "Connected as " + lastFm.user,
                lastFm == null ? Colors.subtext : Colors.sapphire,
                "Reads the visible track and sends heart changes to Last.fm when you tap the heart.",
                "Manage Last.fm", LastFmSetup.class);
        boolean spotifyConnected = SpotifyAccount.get(this) != null;
        addCard(box, "Spotify likes",
                spotifyConnected ? "Connected" : "Not connected",
                spotifyConnected ? Colors.sapphire : Colors.subtext,
                "Saves the current Spotify track to Liked Songs with the same heart tap.",
                "Manage Spotify", SpotifySetup.class);

        SetupUi.section(box, "Home content");
        boolean focusChosen = !FocusFeed.treeUri(this).isEmpty();
        addCard(box, "Obsidian Focus",
                focusChosen ? "Vault folder selected" : "Vault folder not selected",
                focusChosen ? Colors.sapphire : Colors.subtext,
                "Shows pending tasks from TODO.md in your Obsidian vault, read-only.",
                "Manage Focus", FocusSetup.class);

        SetupUi.section(box, "Visuals");
        boolean customWallpaper = WallpaperFeed.hasCustom(this);
        addCard(box, "Wallpaper",
                customWallpaper ? "Custom image selected" : "Default wallpaper",
                customWallpaper ? Colors.sapphire : Colors.subtext,
                "Fills the screen behind your app pages. The Home widget page keeps its dark background.",
                "Manage Wallpaper", WallpaperSetup.class);
        String album = GalleryFeed.albumName(this);
        addCard(box, "Gallery album",
                album.isEmpty() ? "Built-in scenes" : "Album: " + album,
                album.isEmpty() ? Colors.subtext : Colors.sapphire,
                "Autoscrolls images from one album in your gallery while nothing is playing.",
                "Manage Gallery", GallerySetup.class);

        SetupUi.body(box, "DroidRice runs as the Home live wallpaper. "
                + "Changes here apply the next time Home redraws.");
        setContentView(scroll);
    }

    private boolean liveWallpaperActive() {
        WallpaperManager manager = WallpaperManager.getInstance(this);
        WallpaperInfo info = Build.VERSION.SDK_INT >= 34
                ? manager.getWallpaperInfo(WallpaperManager.FLAG_SYSTEM)
                : manager.getWallpaperInfo();
        return info != null && getPackageName().equals(info.getPackageName());
    }

    private boolean notificationAccess() {
        NotificationManager manager = getSystemService(NotificationManager.class);
        return manager != null && manager.isNotificationListenerAccessGranted(
                new ComponentName(this, NowPlaying.class));
    }

    private void chooseLiveWallpaper() {
        Intent intent = new Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
                .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT,
                        new ComponentName(this, OffsetService.class));
        try {
            startActivity(intent);
        } catch (ActivityNotFoundException | SecurityException first) {
            try {
                startActivity(new Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER));
            } catch (ActivityNotFoundException | SecurityException second) {
                Toast.makeText(this, "Open Settings > Wallpaper > Live wallpapers",
                        Toast.LENGTH_LONG).show();
            }
        }
    }

    private void openNotificationAccess() {
        Intent detail = new Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS)
                .putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME,
                        new ComponentName(this, NowPlaying.class).flattenToString());
        try {
            startActivity(detail);
        } catch (ActivityNotFoundException | SecurityException first) {
            try {
                startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
            } catch (ActivityNotFoundException | SecurityException second) {
                Toast.makeText(this, "Open Settings > Notification access", Toast.LENGTH_LONG).show();
            }
        }
    }

    private void copySecureSettingsCommand() {
        ClipboardManager clipboard = getSystemService(ClipboardManager.class);
        if (clipboard == null) return;
        clipboard.setPrimaryClip(ClipData.newPlainText("DroidRice ADB command",
                SECURE_SETTINGS_COMMAND));
        Toast.makeText(this, "ADB command copied", Toast.LENGTH_SHORT).show();
    }

    private void addCard(LinearLayout box, String title, String statusText, int statusColor,
            String description, String actionText, Class<?> target) {
        addActionCard(box, title, statusText, statusColor, description, actionText, false,
                () -> startActivity(new Intent(this, target)));
    }

    private void addActionCard(LinearLayout box, String title, String statusText, int statusColor,
            String description, String actionText, boolean primary, Runnable action) {
        LinearLayout card = SetupUi.card(box);
        SetupUi.cardTitle(card, title);
        TextView status = SetupUi.status(card, statusText);
        status.setTextColor(statusColor);
        SetupUi.body(card, description);
        if (actionText != null && action != null) {
            Button button = SetupUi.button(card, actionText, primary, v -> action.run());
            button.setContentDescription(actionText);
        }
    }
}
