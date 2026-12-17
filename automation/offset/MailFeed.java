package local.mocha.offset;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import javax.net.ssl.HttpsURLConnection;
import org.json.JSONArray;
import org.json.JSONObject;
import static java.nio.charset.StandardCharsets.UTF_8;

/** Fetches and merges Gmail, forwarded mail and high-importance Outlook mail. */
final class MailFeed {
    static final int LIMIT = 6;
    private static final String PREFS = "mocha.widgets";
    private static final String CACHE = "inbox";
    private static final String SETTINGS = "mocha.mail.settings";
    private static final String FORWARDED = "forwarded";
    private static final String VIEW = "inbox_view";
    private static final String UA = "DroidRice/0.15.9 (Android widget)";

    static final class Message {
        final String source, sender, subject;
        final long time;
        final boolean unread;

        Message(String source, String sender, String subject, long time, boolean unread) {
            this.source = source;
            this.sender = sender;
            this.subject = subject;
            this.time = time;
            this.unread = unread;
        }

        JSONObject json() throws Exception {
            return new JSONObject().put("source", source).put("sender", sender)
                    .put("subject", subject).put("time", time).put("unread", unread);
        }

        static Message parse(JSONObject o) {
            return new Message(o.optString("source"), o.optString("sender"),
                    o.optString("subject"), o.optLong("time"), o.optBoolean("unread"));
        }
    }

    static final class Result {
        final List<Message> messages;
        final String error;
        final long updated;

        Result(List<Message> messages, String error, long updated) {
            this.messages = messages;
            this.error = error;
            this.updated = updated;
        }
    }

    private static final class Unauthorized extends IOException {
        private static final long serialVersionUID = 1L;
    }

    private static final class Failure extends IOException {
        private static final long serialVersionUID = 1L;
        Failure(String message) { super(message); }
    }

    private MailFeed() {}

    static String forwarded(Context context) {
        return context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE)
                .getString(FORWARDED, "").trim();
    }

    static String view(Context context) {
        return context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(VIEW, "gmail");
    }

    static String toggleView(Context context) {
        String next = "outlook".equals(view(context)) ? "gmail" : "outlook";
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putString(VIEW, next).apply();
        return next;
    }

    static void setForwarded(Context context, String address) {
        context.getSharedPreferences(SETTINGS, Context.MODE_PRIVATE).edit()
                .putString(FORWARDED, address == null ? "" : address.trim()).apply();
    }

    static Result refresh(Context context) {
        Result cached = cached(context);
        List<Message> previous = cached == null ? new ArrayList<>() : cached.messages;
        String forwarded = forwarded(context);
        List<Message> merged = new ArrayList<>();
        List<String> problems = new ArrayList<>();
        MailTokens google = MailTokens.get(context, MailTokens.GOOGLE);
        if (google != null) {
            try {
                merged.addAll(gmail(google, context, forwarded));
            } catch (Exception error) {
                problems.add("Gmail: " + describe(error));
                keepSource(merged, previous, "gmail", "linus");
            }
        }
        MailTokens microsoft = MailTokens.get(context, MailTokens.MICROSOFT);
        if (microsoft != null) {
            try {
                merged.addAll(outlook(microsoft, context));
            } catch (Exception error) {
                problems.add("Outlook: " + describe(error));
                keepSource(merged, previous, "outlook");
            }
        }
        if (google == null && microsoft == null)
            problems.add("Connect Gmail or Outlook in DroidRice settings.");
        merged.sort((a, b) -> Long.compare(b.time, a.time));
        String error = problems.isEmpty() ? null : String.join(" · ", problems);
        long updated = System.currentTimeMillis();
        save(context, merged, error, updated);
        return new Result(merged, error, updated);
    }

    private static void keepSource(List<Message> merged, List<Message> previous, String... sources) {
        for (Message message : previous) {
            for (String source : sources) {
                if (source.equals(message.source)) {
                    merged.add(message);
                    break;
                }
            }
        }
    }

    static Result cached(Context context) {
        SharedPreferences prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        String raw = prefs.getString(CACHE, "");
        if (raw.isEmpty()) return null;
        try {
            JSONObject json = new JSONObject(raw);
            JSONArray array = json.optJSONArray("messages");
            List<Message> messages = new ArrayList<>();
            if (array != null)
                for (int i = 0; i < array.length(); i++) messages.add(Message.parse(array.getJSONObject(i)));
            String error = json.isNull("error") ? null : json.optString("error");
            return new Result(messages, error, json.optLong("updated"));
        } catch (Exception invalid) {
            return null;
        }
    }

    static void clearCache(Context context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove(CACHE).apply();
    }

    private static void save(Context context, List<Message> messages, String error, long updated) {
        try {
            JSONArray array = new JSONArray();
            for (Message message : messages) array.put(message.json());
            JSONObject json = new JSONObject().put("messages", array).put("updated", updated)
                    .put("error", error == null ? JSONObject.NULL : error);
            context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putString(CACHE, json.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    private static String describe(Exception error) {
        String message = error.getMessage();
        return message == null || message.isEmpty() ? "unavailable" : message;
    }

    private static List<Message> gmail(MailTokens account, Context context, String forwarded)
            throws Exception {
        try {
            return gmail(account.token(context), forwarded);
        } catch (Unauthorized expired) {
            return gmail(account.refresh(context), forwarded);
        }
    }

    private static List<Message> gmail(String token, String forwarded) throws Exception {
        String listUrl = "https://gmail.googleapis.com/gmail/v1/users/me/messages?maxResults=8&q="
                + URLEncoder.encode("in:inbox", "UTF-8");
        JSONObject list = get(listUrl, token);
        JSONArray ids = list.optJSONArray("messages");
        List<Message> out = new ArrayList<>();
        if (ids == null) return out;
        for (int i = 0; i < ids.length(); i++) {
            String id = ids.getJSONObject(i).getString("id");
            String detail = "https://gmail.googleapis.com/gmail/v1/users/me/messages/"
                    + URLEncoder.encode(id, "UTF-8")
                    + "?format=metadata&metadataHeaders=From&metadataHeaders=Subject"
                    + "&metadataHeaders=To&metadataHeaders=Cc&metadataHeaders=Delivered-To";
            JSONObject message = get(detail, token);
            JSONObject payload = message.optJSONObject("payload");
            JSONArray headers = payload == null ? null : payload.optJSONArray("headers");
            String from = "", subject = "", recipients = "";
            if (headers != null) {
                for (int h = 0; h < headers.length(); h++) {
                    JSONObject header = headers.getJSONObject(h);
                    String name = header.optString("name");
                    String value = header.optString("value");
                    if (name.equalsIgnoreCase("From")) from = value;
                    else if (name.equalsIgnoreCase("Subject")) subject = value;
                    else if (name.equalsIgnoreCase("To") || name.equalsIgnoreCase("Cc")
                            || name.equalsIgnoreCase("Delivered-To")) recipients += " " + value;
                }
            }
            long time = 0;
            try {
                time = Long.parseLong(message.optString("internalDate", "0"));
            } catch (NumberFormatException ignored) {
            }
            boolean unread = false;
            boolean promotion = false;
            JSONArray labels = message.optJSONArray("labelIds");
            if (labels != null) {
                for (int l = 0; l < labels.length(); l++) {
                    String label = labels.optString(l);
                    if ("UNREAD".equals(label)) unread = true;
                    if ("CATEGORY_PROMOTIONS".equals(label) || "CATEGORY_SOCIAL".equals(label)
                            || "CATEGORY_FORUMS".equals(label)) promotion = true;
                }
            }
            if (promotion) continue;
            boolean isForwarded = !forwarded.isEmpty()
                    && recipients.toLowerCase(Locale.ROOT).contains(forwarded.toLowerCase(Locale.ROOT));
            out.add(new Message(isForwarded ? "linus" : "gmail", senderName(decodeHeader(from)),
                    clean(decodeHeader(subject)), time, unread));
        }
        return out;
    }

    private static List<Message> outlook(MailTokens account, Context context) throws Exception {
        try {
            return outlook(account.token(context));
        } catch (Unauthorized expired) {
            return outlook(account.refresh(context));
        }
    }

    private static List<Message> outlook(String token) throws Exception {
        String url = "https://graph.microsoft.com/v1.0/me/mailFolders/inbox/messages"
                + "?$filter=" + URLEncoder.encode("importance eq 'high'", "UTF-8")
                + "&$top=6&$select=from,subject,receivedDateTime,isRead";
        JSONObject list = get(url, token);
        JSONArray values = list.optJSONArray("value");
        List<Message> out = new ArrayList<>();
        if (values == null) return out;
        for (int i = 0; i < values.length(); i++) {
            JSONObject item = values.getJSONObject(i);
            JSONObject from = item.optJSONObject("from");
            JSONObject address = from == null ? null : from.optJSONObject("emailAddress");
            String sender = "Outlook";
            if (address != null) {
                String name = address.optString("name", "").trim();
                sender = name.isEmpty() ? address.optString("address", "Outlook") : name;
            }
            long time = 0;
            try {
                time = OffsetDateTime.parse(item.optString("receivedDateTime")).toInstant().toEpochMilli();
            } catch (Exception ignored) {
            }
            out.add(new Message("outlook", sender, clean(item.optString("subject")), time,
                    !item.optBoolean("isRead", true)));
        }
        return out;
    }

    private static JSONObject get(String url, String token) throws Exception {
        HttpsURLConnection http = (HttpsURLConnection) new URL(url).openConnection();
        try {
            http.setConnectTimeout(5000);
            http.setReadTimeout(7000);
            http.setInstanceFollowRedirects(false);
            http.setUseCaches(false);
            http.setRequestProperty("Authorization", "Bearer " + token);
            http.setRequestProperty("Accept", "application/json");
            http.setRequestProperty("User-Agent", UA);
            int status = http.getResponseCode();
            String text = read(status < 400 ? http.getInputStream() : http.getErrorStream());
            if (status == 401) throw new Unauthorized();
            if (status >= 400) throw new Failure("HTTP " + status);
            return text.isEmpty() ? new JSONObject() : new JSONObject(text);
        } finally {
            http.disconnect();
        }
    }

    private static String read(InputStream in) throws IOException {
        if (in == null) return "";
        try (InputStream stream = in) {
            ByteArrayOutputStream data = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            for (int n; (n = stream.read(buffer)) != -1;) {
                if (data.size() + n > 524288) throw new IOException();
                data.write(buffer, 0, n);
            }
            return new String(data.toByteArray(), UTF_8);
        }
    }

    private static String senderName(String header) {
        String value = header == null ? "" : header.trim();
        int open = value.indexOf('<');
        if (open > 0) {
            String name = value.substring(0, open).trim().replace("\"", "");
            if (!name.isEmpty()) return name;
        }
        int start = value.indexOf('<');
        int end = value.indexOf('>');
        if (start >= 0 && end > start) return value.substring(start + 1, end).trim();
        return value.isEmpty() ? "Unknown sender" : value;
    }

    private static String clean(String text) {
        if (text == null) return "";
        String value = text.replace('\n', ' ').replace('\r', ' ').trim();
        return value.isEmpty() ? "(no subject)" : value;
    }

    /** Decodes RFC 2047 encoded words such as =?UTF-8?B?...?=. */
    static String decodeHeader(String text) {
        if (text == null || !text.contains("=?")) return text == null ? "" : text;
        StringBuilder out = new StringBuilder();
        int index = 0;
        while (index < text.length()) {
            int start = text.indexOf("=?", index);
            if (start < 0) {
                out.append(text, index, text.length());
                break;
            }
            out.append(text, index, start);
            int charsetEnd = text.indexOf('?', start + 2);
            int encodingEnd = charsetEnd < 0 ? -1 : text.indexOf('?', charsetEnd + 1);
            int dataEnd = encodingEnd < 0 ? -1 : text.indexOf("?=", encodingEnd + 1);
            if (charsetEnd < 0 || encodingEnd < 0 || dataEnd < 0) {
                out.append(text, start, text.length());
                break;
            }
            String charset = text.substring(start + 2, charsetEnd);
            String encoding = text.substring(charsetEnd + 1, encodingEnd);
            String data = text.substring(encodingEnd + 1, dataEnd);
            try {
                byte[] bytes;
                if ("B".equalsIgnoreCase(encoding)) {
                    bytes = Base64.decode(data, Base64.DEFAULT);
                } else if ("Q".equalsIgnoreCase(encoding)) {
                    bytes = decodeQuotedPrintable(data);
                } else {
                    out.append(text, start, dataEnd + 2);
                    index = dataEnd + 2;
                    continue;
                }
                Charset decoded = Charset.forName(charset);
                out.append(new String(bytes, decoded));
            } catch (Exception invalid) {
                out.append(text, start, dataEnd + 2);
            }
            index = dataEnd + 2;
        }
        return out.toString();
    }

    private static byte[] decodeQuotedPrintable(String data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (int i = 0; i < data.length(); i++) {
            char c = data.charAt(i);
            if (c == '_') {
                out.write(' ');
            } else if (c == '=' && i + 2 < data.length()) {
                int hi = Character.digit(data.charAt(i + 1), 16);
                int lo = Character.digit(data.charAt(i + 2), 16);
                if (hi >= 0 && lo >= 0) {
                    out.write((hi << 4) | lo);
                    i += 2;
                } else {
                    out.write('=');
                }
            } else {
                out.write((byte) c);
            }
        }
        return out.toByteArray();
    }
}
