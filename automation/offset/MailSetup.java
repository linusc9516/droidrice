package local.mocha.offset;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.HashMap;
import java.util.Map;
import static java.nio.charset.StandardCharsets.UTF_8;

public final class MailSetup extends Activity {
    private static ServerSocket listener;
    private final Map<String, TextView> statusViews = new HashMap<>();
    private final Map<String, EditText> inputs = new HashMap<>();
    private final Map<String, EditText> secrets = new HashMap<>();
    private final Map<String, Button> buttons = new HashMap<>();
    private String pendingProvider, pendingClient, pendingRedirect, verifier, state;
    private int attempt;
    private static String lastError;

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
        statusViews.clear();
        inputs.clear();
        secrets.clear();
        buttons.clear();
        LinearLayout box = new LinearLayout(this);
        ScrollView scroll = SetupUi.scroll(this, box);
        SetupUi.header(box, "Mail", "Inbox widget accounts");
        addProvider(box, MailTokens.GOOGLE, "Gmail",
                "Create a Google Cloud OAuth client of type Desktop app, enable the Gmail API, "
                        + "then enter its client ID. DroidRice listens on 127.0.0.1 only while you log in.");
        addProvider(box, MailTokens.MICROSOFT, "Outlook",
                "Create an Entra app registration with redirect URI http://localhost, allow public "
                        + "client flows, add Mail.Read, then enter the application (client) ID. "
                        + "Only high-importance inbox mail is shown.");

        LinearLayout forwardedCard = SetupUi.card(box);
        SetupUi.cardTitle(forwardedCard, "Forwarded mail tag");
        SetupUi.body(forwardedCard, "Enter the address forwarded into Gmail. Mail whose To, Cc or "
                + "Delivered-To header contains it is tagged separately in the widget. Leave empty "
                + "to show every Gmail message as Gmail.");
        EditText forwarded = SetupUi.input(forwardedCard, "Forwarded address (optional)", false);
        forwarded.setText(MailFeed.forwarded(this));
        Button save = SetupUi.button(forwardedCard, "Save forwarded address", false, v -> {
            MailFeed.setForwarded(this, forwarded.getText().toString());
            Toast.makeText(this, "Forwarded address saved", Toast.LENGTH_SHORT).show();
            InboxWidget.refresh(this);
        });
        save.setContentDescription("Save forwarded address");

        Button refresh = SetupUi.button(box, "Refresh widgets", false, v -> {
            InboxWidget.refresh(this);
            WeatherWidget.refresh(this);
            Toast.makeText(this, "Refreshing widgets…", Toast.LENGTH_SHORT).show();
        });
        refresh.setContentDescription("Refresh widgets");
        SetupUi.body(box, "The client ID is not a secret. Tokens stay encrypted on this phone.");
        setContentView(scroll);
    }

    private void addProvider(LinearLayout box, String provider, String title, String help) {
        LinearLayout card = SetupUi.card(box);
        SetupUi.cardTitle(card, title);
        TextView status = SetupUi.status(card, "");
        statusViews.put(provider, status);
        MailTokens account = MailTokens.get(this, provider);
        if (account != null) {
            status.setText("Connected");
            status.setTextColor(Colors.sapphire);
            SetupUi.body(card, help);
            Button disconnect = SetupUi.button(card, "Disconnect " + title, false, v -> {
                MailTokens.disconnect(this, provider);
                MailFeed.clearCache(this);
                InboxWidget.refresh(this);
                show();
            });
            disconnect.setContentDescription("Disconnect " + title);
        } else {
            status.setText(lastError != null ? lastError : "Not connected");
            status.setTextColor(lastError != null ? Colors.peach : Colors.subtext);
            SetupUi.body(card, help);
            EditText input = SetupUi.input(card, "Client ID", false);
            inputs.put(provider, input);
            EditText secret = SetupUi.input(card,
                    MailTokens.GOOGLE.equals(provider)
                            ? "Client secret (Desktop app)" : "Client secret (optional)", true);
            secrets.put(provider, secret);
            Button connect = SetupUi.button(card, "Connect " + title, true, v -> authorize(provider));
            connect.setContentDescription("Connect " + title);
            buttons.put(provider, connect);
        }
    }

    private void setStatus(String provider, String text, boolean busy) {
        TextView status = statusViews.get(provider);
        if (status != null) {
            status.setText(text);
            status.setTextColor(busy ? Colors.lavender : Colors.peach);
        }
        Button button = buttons.get(provider);
        if (button != null) button.setEnabled(!busy);
    }

    private void authorize(String provider) {
        EditText input = inputs.get(provider);
        String id = input == null ? "" : input.getText().toString().trim();
        if (id.isEmpty()) {
            setStatus(provider, "Enter the client ID first.", false);
            return;
        }
        EditText secretInput = secrets.get(provider);
        String secret = secretInput == null ? "" : secretInput.getText().toString().trim();
        if (MailTokens.GOOGLE.equals(provider) && secret.isEmpty()) {
            setStatus(provider, "Enter the Desktop app client secret too.", false);
            return;
        }
        try {
            stopListening();
            pendingProvider = null;
            pendingClient = null;
            pendingRedirect = null;
            verifier = null;
            state = null;
            ServerSocket socket = loopback();
            String host = MailTokens.GOOGLE.equals(provider) ? "127.0.0.1" : "localhost";
            String redirect = "http://" + host + ":" + socket.getLocalPort();
            verifier = MailTokens.verifier();
            state = MailTokens.state();
            pendingProvider = provider;
            pendingClient = id;
            pendingRedirect = redirect;
            int current = ++attempt;
            String url = MailTokens.authorizeUrl(provider, id, state,
                    MailTokens.challenge(verifier), redirect);
            setStatus(provider, "Approve DroidRice in your browser, then return here.", true);
            listen(socket, current);
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (Exception error) {
            stopListening();
            setStatus(provider, "Could not start the " + MailTokens.label(provider) + " login.", false);
        }
    }

    private static ServerSocket loopback() throws Exception {
        InetAddress local = InetAddress.getByName("127.0.0.1");
        try {
            return new ServerSocket(5173, 1, local);
        } catch (Exception busy) {
            try {
                return new ServerSocket(8888, 1, local);
            } catch (Exception taken) {
                return new ServerSocket(0, 1, local);
            }
        }
    }

    private void listen(ServerSocket socket, int current) {
        listener = socket;
        new Thread(() -> {
            try (ServerSocket server = socket) {
                server.setSoTimeout(180000);
                try (Socket client = server.accept()) {
                    client.setSoTimeout(10000);
                    BufferedReader in = new BufferedReader(
                            new InputStreamReader(client.getInputStream(), UTF_8));
                    String request = in.readLine();
                    for (String line; (line = in.readLine()) != null && !line.isEmpty();) { }
                    String[] parts = request == null ? new String[0] : request.split(" ");
                    reply(client);
                    String target = parts.length < 2 ? "" : parts[1];
                    Uri data = parseCallback(target);
                    runOnUiThread(() -> finish(data, current));
                }
            } catch (Exception stopped) {
                runOnUiThread(() -> {
                    if (current != attempt || pendingProvider == null) return;
                    setStatus(pendingProvider, "Login timed out. Start again.", false);
                });
            }
        }, "Mail callback").start();
    }

    private static Uri parseCallback(String target) {
        String value = target;
        if (value.startsWith("/")) value = "http://localhost" + value;
        else if (!value.contains("://")) value = "http://localhost/" + value;
        return Uri.parse(value);
    }

    private static void reply(Socket client) throws Exception {
        byte[] page = ("<!doctype html><meta name=\"viewport\" content=\"width=device-width\">"
                + "<body style=\"font-family:sans-serif;padding:2em\">"
                + "DroidRice: you can return to the settings screen.</body>").getBytes(UTF_8);
        OutputStream out = client.getOutputStream();
        out.write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: "
                + page.length + "\r\nConnection: close\r\n\r\n").getBytes(UTF_8));
        out.write(page);
        out.flush();
    }

    private void finish(Uri data, int current) {
        String provider = pendingProvider;
        if (provider == null || current != attempt) return;
        String returned = data.getQueryParameter("state");
        String denied = data.getQueryParameter("error");
        String code = data.getQueryParameter("code");
        if (state == null || !state.equals(returned)) {
            setStatus(provider, "The login response did not match this screen. Start again.", false);
            return;
        }
        if (denied != null) {
            setStatus(provider, MailTokens.label(provider) + " login was not completed (" + denied + ").", false);
            return;
        }
        if (code == null || pendingClient == null || pendingRedirect == null) {
            setStatus(provider, "Start the connection again from this screen.", false);
            return;
        }
        String clientId = pendingClient, redirect = pendingRedirect, pendingVerifier = verifier;
        EditText secretInput = secrets.get(provider);
        String clientSecret = secretInput == null ? "" : secretInput.getText().toString().trim();
        pendingProvider = null;
        pendingClient = null;
        pendingRedirect = null;
        verifier = null;
        state = null;
        setStatus(provider, "Finishing the " + MailTokens.label(provider) + " connection…", true);
        new Thread(() -> {
            try {
                MailTokens.connect(this, provider, clientId, clientSecret, code, pendingVerifier, redirect);
                lastError = null;
                InboxWidget.refresh(this);
                runOnUiThread(() -> { if (!isDestroyed()) show(); });
            } catch (Exception error) {
                String message = error.getMessage();
                android.util.Log.w("DroidRice", "mail connect " + provider + " failed", error);
                lastError = message == null ? "Login failed." : message;
                runOnUiThread(() -> {
                    if (isDestroyed()) return;
                    setStatus(provider, lastError, false);
                });
            }
        }, "Mail authorization").start();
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
