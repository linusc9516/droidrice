package local.mocha.offset;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import static java.nio.charset.StandardCharsets.UTF_8;

public final class SpotifySetup extends Activity {
    private static String verifier, state, pendingClient, pendingRedirect;
    private static ServerSocket listener;
    private TextView status;
    private EditText client;
    private Button action;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
        show();
    }

    @Override protected void onDestroy() {
        stopListening();
        super.onDestroy();
    }

    private void show() {
        LinearLayout box = new LinearLayout(this);
        ScrollView scroll = SetupUi.scroll(this, box);
        SetupUi.header(box, "Spotify", "Liked Songs from the Home heart");

        LinearLayout card = SetupUi.card(box);
        SetupUi.cardTitle(card, "Spotify account");
        status = SetupUi.status(card, "");
        SpotifyAccount account = SpotifyAccount.get(this);
        if (account != null) {
            status.setText("Connected");
            status.setTextColor(Colors.sapphire);
            SetupUi.body(card, "Play a Spotify track on Home and tap the heart to save it to Liked Songs. "
                    + "Last.fm still receives its own heart change for the same tap.");
            action = SetupUi.button(card, "Disconnect on this phone", false, v -> {
                SpotifyAccount.disconnect(this);
                show();
            });
        } else {
            status.setText("Not connected");
            SetupUi.body(card, "Use the Spotify developer app that lists " + SpotifyAccount.LOOPBACK
                    + " as a redirect URI, then enter its client ID here. DroidRice listens on 127.0.0.1"
                    + " only while you log in. The client ID is not a secret; the tokens stay on this phone.");
            client = SetupUi.input(card, "Client ID", false);
            action = SetupUi.button(card, "Connect in browser", true, v -> authorize());
        }
        setContentView(scroll);
    }

    private void authorize() {
        if (SpotifyAccount.get(this) != null) {
            show();
            return;
        }
        String id = client.getText().toString().trim();
        if (!id.matches("[A-Za-z0-9]{16,64}")) {
            status.setText("Enter the client ID from your Spotify app.");
            return;
        }
        try {
            stopListening();
            ServerSocket socket = loopback();
            String redirect = "http://127.0.0.1:" + socket.getLocalPort() + "/callback";
            verifier = SpotifyAccount.verifier();
            state = SpotifyAccount.state();
            pendingClient = id;
            pendingRedirect = redirect;
            String url = SpotifyAccount.authorizeUrl(id,state,SpotifyAccount.challenge(verifier),redirect);
            action.setEnabled(false);
            status.setText("Approve DroidRice in your browser, then return here.");
            listen(socket);
            startActivity(new Intent(Intent.ACTION_VIEW,Uri.parse(url)));
        } catch (Exception error) {
            stopListening();
            status.setText("Could not start the Spotify login.");
            action.setEnabled(true);
        }
    }

    private static ServerSocket loopback() throws Exception {
        InetAddress local = InetAddress.getByName("127.0.0.1");
        try {
            return new ServerSocket(5173,1,local);
        } catch (Exception busy) {
            try {
                return new ServerSocket(8888,1,local);
            } catch (Exception taken) {
                return new ServerSocket(0,1,local);
            }
        }
    }

    private void listen(ServerSocket socket) {
        listener = socket;
        new Thread(() -> {
            try (ServerSocket server = socket) {
                server.setSoTimeout(180000);
                try (Socket client = server.accept()) {
                    BufferedReader in = new BufferedReader(new InputStreamReader(client.getInputStream(),UTF_8));
                    String request = in.readLine();
                    for (String line; (line = in.readLine()) != null && !line.isEmpty();) { }
                    String[] parts = request == null ? new String[0] : request.split(" ");
                    reply(client);
                    String target = parts.length < 2 ? "" : parts[1];
                    runOnUiThread(() -> finish(Uri.parse(target)));
                }
            } catch (Exception stopped) {
                runOnUiThread(() -> {
                    if (verifier == null || status == null || action == null) return;
                    status.setText("Spotify login timed out. Start again.");
                    action.setEnabled(true);
                });
            }
        },"Spotify callback").start();
    }

    private static void reply(Socket client) throws Exception {
        byte[] page = ("<!doctype html><meta name=\"viewport\" content=\"width=device-width\">"
                + "<body style=\"font-family:sans-serif;padding:2em\">"
                + "DroidRice: you can return to the wallpaper settings.</body>").getBytes(UTF_8);
        OutputStream out = client.getOutputStream();
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: "
                + page.length + "\r\nConnection: close\r\n\r\n").getBytes(UTF_8));
        out.write(page);
        out.flush();
    }

    private void finish(Uri data) {
        if (status == null || action == null) return;
        String returned = data.getQueryParameter("state");
        String denied = data.getQueryParameter("error");
        String code = data.getQueryParameter("code");
        if (verifier == null || state == null || !state.equals(returned)) {
            status.setText("The login response did not match this screen. Start again.");
            action.setEnabled(true);
            return;
        }
        if (denied != null) {
            status.setText("Spotify login was not completed (" + denied + ").");
            action.setEnabled(true);
            return;
        }
        if (code == null || pendingClient == null || pendingRedirect == null) {
            status.setText("Start the connection again from this screen.");
            action.setEnabled(true);
            return;
        }
        String clientId = pendingClient, redirect = pendingRedirect, pendingVerifier = verifier;
        verifier = null;
        state = null;
        pendingClient = null;
        pendingRedirect = null;
        action.setEnabled(false);
        status.setText("Finishing the Spotify connection…");
        new Thread(() -> {
            try {
                SpotifyAccount.connect(this,clientId,code,pendingVerifier,redirect);
                runOnUiThread(() -> { if (!isDestroyed()) show(); });
            } catch (Exception error) {
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    status.setText(error.getMessage() == null ? "Spotify login failed." : error.getMessage());
                    action.setEnabled(true);
                });
            }
        },"Spotify authorization").start();
    }

    private static void stopListening() {
        ServerSocket socket = listener;
        listener = null;
        if (socket == null) return;
        try {
            socket.close();
        } catch (Exception closed) {
        }
    }
}
