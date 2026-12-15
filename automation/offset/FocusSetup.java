package local.mocha.offset;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class FocusSetup extends Activity {
    private static final int REQUEST_TREE = 1;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        show();
    }

    private void show() {
        LinearLayout box = new LinearLayout(this);
        ScrollView scroll = SetupUi.scroll(this, box);
        SetupUi.header(box, "Obsidian Focus", "Read-only tasks on the Home Focus card");

        LinearLayout card = SetupUi.card(box);
        SetupUi.cardTitle(card, "Vault folder");
        TextView status = SetupUi.status(card, "");
        String tree = FocusFeed.treeUri(this);
        if (tree.isEmpty()) {
            status.setText("Not selected");
            SetupUi.body(card, "Choose your Obsidian vault folder. DroidRice reads TODO.md from it "
                    + "read-only and never edits your vault.");
        } else {
            Uri uri = Uri.parse(tree);
            String name = uri.getLastPathSegment();
            status.setText("Selected: " + (name == null ? tree : Uri.decode(name)));
            status.setTextColor(Colors.sapphire);
            SetupUi.body(card, "DroidRice reads TODO.md from this folder read-only and never edits your vault.");
        }
        SetupUi.button(card, tree.isEmpty() ? "Choose vault folder" : "Change folder", true, v -> {
            Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE);
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION
                    | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            startActivityForResult(intent, REQUEST_TREE);
        });
        setContentView(scroll);
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request != REQUEST_TREE || result != RESULT_OK || data == null || data.getData() == null) {
            return;
        }
        Uri uri = data.getData();
        try {
            getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
        } catch (SecurityException ignored) {
            // The folder still works for this process if the provider refused persistence.
        }
        FocusFeed.setTreeUri(this, uri);
        show();
    }
}
