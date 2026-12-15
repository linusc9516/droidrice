package local.mocha.offset;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class WallpaperSetup extends Activity {
    private static final int REQUEST_PICK = 1;
    private String notice = "";

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        show();
    }

    private void show() {
        LinearLayout box = new LinearLayout(this);
        ScrollView scroll = SetupUi.scroll(this, box);
        SetupUi.header(box, "Wallpaper", "Background for your app pages");

        boolean custom = WallpaperFeed.hasCustom(this);
        boolean accessible = !custom || WallpaperFeed.hasAccess(this);
        if (custom && !accessible && notice.isEmpty()) {
            notice = "Image access was lost. Choose it again.";
        }
        LinearLayout card = SetupUi.card(box);
        SetupUi.cardTitle(card, "App pages wallpaper");
        TextView status = SetupUi.status(card, !custom
                ? "Using the default wallpaper"
                : accessible ? "Custom image selected" : "Custom image unavailable");
        status.setTextColor(!custom ? Colors.subtext : accessible ? Colors.sapphire : Colors.peach);
        SetupUi.body(card, custom
                ? "This image fills the screen behind your app pages. It is center-cropped to fit."
                : "Pick an image from your device gallery for the app pages. The Home widget page "
                        + "keeps its dark background.");
        if (!notice.isEmpty()) {
            TextView message = SetupUi.body(card, notice);
            message.setTextColor(Colors.peach);
        }
        SetupUi.button(card, custom ? "Choose different image" : "Choose image", true,
                v -> pick());
        if (custom) {
            SetupUi.button(card, "Use default wallpaper", false, v -> {
                release(WallpaperFeed.uri(this));
                WallpaperFeed.clear(this);
                notice = "";
                show();
            });
        }
        SetupUi.body(box, "DroidRice reads the chosen image through Android's document picker "
                + "and stores only a read-only reference. No copies are stored on this phone.");
        setContentView(scroll);
    }

    private void pick() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT)
                .addCategory(Intent.CATEGORY_OPENABLE)
                .setType("image/*")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                        | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
        try {
            startActivityForResult(intent, REQUEST_PICK);
        } catch (RuntimeException unavailable) {
            notice = "No document picker is available on this device.";
            show();
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != REQUEST_PICK || result != RESULT_OK || data == null) return;
        Uri uri = data.getData();
        if (uri == null) return;
        String value = uri.toString();
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException unavailable) {
            notice = "Could not keep access to that image. Choose it again.";
            show();
            return;
        }
        String old = WallpaperFeed.uri(this);
        WallpaperFeed.setUri(this, value);
        if (!old.isEmpty() && !old.equals(value)) release(old);
        notice = "";
        show();
    }

    private void release(String value) {
        if (value.isEmpty()) return;
        try {
            getContentResolver().releasePersistableUriPermission(
                    Uri.parse(value), Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (RuntimeException ignored) {
            // Permission may already be gone after an uninstall or provider change.
        }
    }
}
