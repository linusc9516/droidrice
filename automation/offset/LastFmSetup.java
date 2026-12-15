package local.mocha.offset;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONArray;

public final class LastFmSetup extends Activity {
    private TextView status;
    private EditText key, secret;
    private Button action;
    private String token;

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        show();
    }

    private void show() {
        LinearLayout box = new LinearLayout(this);
        ScrollView scroll = SetupUi.scroll(this, box);
        SetupUi.header(box, "Last.fm", "Heart tracks from the Home media card");

        LinearLayout card = SetupUi.card(box);
        SetupUi.cardTitle(card, "Last.fm account");
        status = SetupUi.status(card, "");
        LastAccount account = LastAccount.get(this);
        if (account != null) {
            status.setText("Connected as " + account.user);
            status.setTextColor(Colors.sapphire);
            SetupUi.body(card, "DroidRice checks the visible track's artist and title with Last.fm "
                    + "and sends heart changes only when you tap. It does not scrobble.");
            action = SetupUi.button(card, "Disconnect on this phone", false, v -> {
                LastAccount.disconnect(this);
                token = null;
                show();
            });
        } else {
            status.setText("Not connected");
            SetupUi.body(card, "Use your Last.fm API credentials. DroidRice checks the visible "
                    + "track's artist and title with Last.fm and sends heart changes only when you tap. "
                    + "It does not scrobble.");
            key = SetupUi.input(card, "API key", true);
            secret = SetupUi.input(card, "Shared secret", true);
            action = SetupUi.button(card, "Authorize in browser", true, v -> authorize());
        }
        setContentView(scroll);
    }

    private void authorize() {
        String id = key.getText().toString().trim();
        String shared = secret.getText().toString().trim();
        if (!id.matches("[a-fA-F0-9]{32}") || !shared.matches("[a-fA-F0-9]{32}")) {
            status.setText("Enter both 32-character API credentials.");
            status.setTextColor(Colors.peach);
            return;
        }
        String pending = token;
        action.setEnabled(false);
        key.setEnabled(false);
        secret.setEnabled(false);
        status.setText("Connecting to Last.fm…");
        new Thread(() -> {
            try {
                LastFm api = new LastFm(id, shared, LastFm::https);
                if (pending == null) {
                    String fresh = api.token();
                    runOnUiThread(() -> {
                        if (isFinishing() || isDestroyed()) return;
                        token = fresh;
                        action.setText("Finish connection");
                        action.setEnabled(true);
                        status.setText("Approve access in your browser, then return here and finish connecting.");
                        status.setTextColor(Colors.text);
                        try {
                            startActivity(new Intent(Intent.ACTION_VIEW,
                                    Uri.parse("https://www.last.fm/api/auth/")
                                            .buildUpon().appendQueryParameter("api_key", id)
                                            .appendQueryParameter("token", fresh).build()));
                        } catch (ActivityNotFoundException | SecurityException unavailable) {
                            token = null;
                            action.setText("Authorize in browser");
                            key.setEnabled(true);
                            secret.setEnabled(true);
                            status.setText("Could not open a browser for Last.fm authorization.");
                            status.setTextColor(Colors.peach);
                        }
                    });
                } else {
                    var session = api.session(pending);
                    LastAccount.save(this, new JSONArray().put(id).put(shared)
                            .put(LastFm.value(session, "name")).put(LastFm.value(session, "key")));
                    runOnUiThread(() -> { if (!isDestroyed()) show(); });
                }
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    status.setText(LastFm.message(error));
                    status.setTextColor(Colors.peach);
                    action.setEnabled(true);
                    if (pending == null || !LastFm.message(error).startsWith("Approve")) {
                        token = null;
                        action.setText("Authorize in browser");
                        key.setEnabled(true);
                        secret.setEnabled(true);
                    }
                });
            }
        }, "Last.fm authorization").start();
    }
}
