package local.mocha.offset;

import android.app.Activity;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.List;

public final class GallerySetup extends Activity {
    private static final int REQUEST_PERMISSION = 1;
    private String notice = "";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        show();
    }

    private void show() {
        LinearLayout box = new LinearLayout(this);
        ScrollView scroll = SetupUi.scroll(this, box);
        SetupUi.header(box, "Gallery", "Album from your device gallery");

        String album = GalleryFeed.albumName(this);
        LinearLayout card = SetupUi.card(box);
        SetupUi.cardTitle(card, "Autoscroll album");
        TextView status = SetupUi.status(card, album.isEmpty()
                ? "Using built-in scenes"
                : "Album: " + album);
        status.setTextColor(album.isEmpty() ? Colors.subtext : Colors.sapphire);
        SetupUi.body(card, album.isEmpty()
                ? "Pick one album from your gallery. Its images autoscroll in the Home media card "
                        + "every 30 seconds when nothing is playing."
                : "Images from this album autoscroll in the Home media card every 30 seconds when "
                        + "nothing is playing. Images are center-cropped to the 3:2 card.");
        if (!notice.isEmpty()) {
            TextView message = SetupUi.body(card, notice);
            message.setTextColor(Colors.peach);
        }
        if (!GalleryFeed.hasPhotoPermission(this)) {
            SetupUi.button(card, "Grant photo access", true, v -> requestPermissions(
                    new String[]{GalleryFeed.photoPermission()}, REQUEST_PERMISSION));
        } else if (!album.isEmpty()) {
            SetupUi.button(card, "Use built-in scenes", false, v -> {
                GalleryFeed.clearAlbum(this);
                notice = "";
                show();
            });
        }
        SetupUi.body(box, "DroidRice reads images from the selected album through Android's "
                + "gallery. No copies are stored on this phone.");

        if (!GalleryFeed.hasPhotoPermission(this)) {
            setContentView(scroll);
            return;
        }
        if (!GalleryFeed.hasFullPhotoPermission(this)) {
            SetupUi.body(box, "Limited photo access is on. Grant full photo access to see every "
                    + "album in your gallery.");
        }
        SetupUi.section(box, "Albums");
        LinearLayout list = SetupUi.card(box);
        SetupUi.body(list, "Loading albums…");
        setContentView(scroll);
        String selectedId = GalleryFeed.albumId(this);
        new Thread(() -> {
            List<GalleryFeed.Album> albums = GalleryFeed.albums(this);
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                populate(list, albums, selectedId);
            });
        }, "Gallery albums").start();
    }

    private void populate(LinearLayout list, List<GalleryFeed.Album> albums, String selectedId) {
        list.removeAllViews();
        if (albums.isEmpty()) {
            SetupUi.body(list, "No albums found. Make sure your gallery has images and photo "
                    + "access is granted.");
            return;
        }
        for (GalleryFeed.Album album : albums) {
            Button row = new Button(this);
            row.setAllCaps(false);
            row.setText(album.name + "\n" + album.count + (album.count == 1 ? " image" : " images"));
            row.setTextSize(16);
            row.setGravity(Gravity.START | Gravity.CENTER_VERTICAL);
            row.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
            boolean selected = album.id.equals(selectedId);
            row.setTextColor(selected ? Colors.mauve : Colors.text);
            row.setMinHeight(SetupUi.dp(this, 68));
            row.setMinimumHeight(SetupUi.dp(this, 68));
            row.setPadding(SetupUi.dp(this, 16), SetupUi.dp(this, 10),
                    SetupUi.dp(this, 16), SetupUi.dp(this, 10));
            GradientDrawable shape = new GradientDrawable();
            shape.setColor(Colors.base);
            shape.setCornerRadius(SetupUi.dp(this, 14));
            shape.setStroke(SetupUi.dp(this, selected ? 2 : 1),
                    selected ? Colors.mauve : 0x22CDD6F4);
            row.setBackground(new RippleDrawable(
                    ColorStateList.valueOf(0x33FFFFFF), shape, null));
            row.setOnClickListener(v -> {
                GalleryFeed.setAlbum(this, album.id, album.name);
                notice = "";
                show();
            });
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            params.bottomMargin = SetupUi.dp(this, 10);
            list.addView(row, params);
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request != REQUEST_PERMISSION) return;
        if (!GalleryFeed.hasPhotoPermission(this)) {
            notice = "Photo access is needed to list albums.";
        }
        show();
    }
}
