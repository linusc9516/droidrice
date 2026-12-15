package local.mocha.offset;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class LastSetup extends Activity {
    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    }

    @Override protected void onResume() {
        super.onResume();
        show();
    }

    private void show() {
        LinearLayout box = new LinearLayout(this);
        ScrollView scroll = SetupUi.scroll(this, box);
        SetupUi.header(box, "Integrations", "Home wallpaper settings");

        SetupUi.section(box, "Music");
        LastAccount lastFm = LastAccount.get(this);
        addCard(box, "Last.fm hearts",
                lastFm == null ? "Not connected" : "Connected as " + lastFm.user,
                lastFm == null ? Colors.subtext : Colors.sapphire,
                "Reads the visible track and sends heart changes to Last.fm when you tap the heart.",
                "Manage Last.fm", LastFmSetup.class);
        addCard(box, "Spotify likes",
                SpotifyAccount.get(this) == null ? "Not connected" : "Connected",
                SpotifyAccount.get(this) == null ? Colors.subtext : Colors.sapphire,
                "Saves the current Spotify track to Liked Songs with the same heart tap.",
                "Manage Spotify", SpotifySetup.class);

        SetupUi.section(box, "Home content");
        int calendars = CalendarFeed.selected(this).size();
        boolean calendarPermission = CalendarFeed.hasPermission(this);
        addCard(box, "Calendar",
                !calendarPermission ? "Permission needed"
                        : calendars == 0 ? "No calendars selected"
                        : calendars + " calendar" + (calendars == 1 ? "" : "s") + " selected",
                !calendarPermission || calendars == 0 ? Colors.peach : Colors.sapphire,
                "Shows upcoming events from your synced Google calendars on the Home agenda card.",
                "Manage Calendar", CalendarSetup.class);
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

    private void addCard(LinearLayout box, String title, String statusText, int statusColor,
            String description, String actionText, Class<?> target) {
        LinearLayout card = SetupUi.card(box);
        SetupUi.cardTitle(card, title);
        TextView status = SetupUi.status(card, statusText);
        status.setTextColor(statusColor);
        SetupUi.body(card, description);
        Button action = SetupUi.button(card, actionText, false,
                v -> startActivity(new Intent(this, target)));
        action.setContentDescription(actionText);
    }
}
