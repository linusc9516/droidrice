package local.mocha.offset;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLEncoder;
import java.security.MessageDigest;
import java.util.Map;
import java.util.TreeMap;
import java.util.StringJoiner;
import javax.net.ssl.HttpsURLConnection;
import javax.xml.parsers.DocumentBuilderFactory;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import static java.nio.charset.StandardCharsets.UTF_8;

final class LastFm {
    interface Transport {
        byte[] request(boolean write, String form) throws Exception;
    }

    private final String key, secret;
    private final Transport transport;

    LastFm(String key, String secret, Transport transport) {
        this.key = key;
        this.secret = secret;
        this.transport = transport;
    }

    static byte[] https(boolean write, String form) throws Exception {
        URL url = new URL("https://ws.audioscrobbler.com/2.0/" + (write ? "" : "?" + form));
        HttpsURLConnection http = (HttpsURLConnection) url.openConnection();
        try {
            http.setConnectTimeout(7000);
            http.setReadTimeout(10000);
            http.setInstanceFollowRedirects(false);
            http.setUseCaches(false);
            http.setRequestProperty("User-Agent", "DroidRice/0.15.8 (Android wallpaper)");
            if (write) {
                byte[] body = form.getBytes(UTF_8);
                http.setRequestMethod("POST");
                http.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
                http.setDoOutput(true);
                http.setFixedLengthStreamingMode(body.length);
                try (OutputStream out = http.getOutputStream()) { out.write(body); }
            }
            int status = http.getResponseCode();
            try (InputStream in = status == 200 ? http.getInputStream() : http.getErrorStream()) {
                if (in == null) throw new IOException();
                java.io.ByteArrayOutputStream data = new java.io.ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                for (int n; (n = in.read(buf)) != -1;) {
                    if (data.size() + n > 524288) throw new IOException();
                    data.write(buf,0,n);
                }
                if (status != 200) {
                    parse(data.toByteArray());
                    throw new IOException();
                }
                return data.toByteArray();
            }
        } finally {
            http.disconnect();
        }
    }

    static final class Failure extends IOException {
        private static final long serialVersionUID = 1L;
        Failure(String message) { super(message); }
    }

    static Element parse(byte[] bytes) throws Exception {
        if (new String(bytes, UTF_8).contains("<!DOCTYPE")) throw new IOException();
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setExpandEntityReferences(false);
        var builder = factory.newDocumentBuilder();
        builder.setEntityResolver((publicId, systemId) -> { throw new IOException(); });
        var source = new org.xml.sax.InputSource(new ByteArrayInputStream(bytes));
        source.setEncoding("UTF-8");
        Element root = builder.parse(source).getDocumentElement();
        if (!"lfm".equals(root.getTagName())) throw new IOException();
        if (!"ok".equals(root.getAttribute("status"))) {
            String code = child(root,"error").getAttribute("code");
            throw new Failure(switch (code) {
                case "9", "4" -> "Reconnect Last.fm in DroidRice settings.";
                case "10", "13" -> "Check your API key and shared secret.";
                case "14" -> "Approve access in your browser first.";
                case "15" -> "Token expired. Start again.";
                case "6" -> "Last.fm could not match this track.";
                case "29" -> "Last.fm rate limit reached. Try later.";
                default -> "Last.fm rejected the request.";
            });
        }
        return root;
    }

    static Element child(Element parent, String name) throws IOException {
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling())
            if (node instanceof Element && node.getNodeName().equals(name)) return (Element) node;
        throw new Failure("Last.fm returned incomplete data.");
    }

    static String value(Element parent, String name) throws IOException {
        String text = child(parent,name).getTextContent().trim();
        if (text.isEmpty()) throw new IOException();
        return text;
    }

    private Element call(String method, boolean write, String... args) throws Exception {
        Map<String,String> params = new TreeMap<>();
        params.put("api_key", key);
        params.put("method", method);
        for (int i = 0; i < args.length; i += 2) params.put(args[i],args[i+1]);
        if (!method.equals("track.getInfo")) {
            StringBuilder raw = new StringBuilder();
            params.forEach((k,v) -> raw.append(k).append(v));
            byte[] digest = MessageDigest.getInstance("MD5").digest(raw.append(secret).toString().getBytes(UTF_8));
            StringBuilder sig = new StringBuilder();
            for (byte b : digest) sig.append(Integer.toHexString(256 + (b & 255)).substring(1));
            params.put("api_sig",sig.toString());
        }
        StringJoiner form = new StringJoiner("&");
        for (Map.Entry<String,String> entry : params.entrySet())
            form.add(entry.getKey() + "=" + URLEncoder.encode(entry.getValue(),"UTF-8"));
        return parse(transport.request(write,form.toString()));
    }

    String token() throws Exception { return value(call("auth.getToken",false),"token"); }

    Element session(String token) throws Exception {
        return child(call("auth.getSession",false,"token",token),"session");
    }

    boolean loved(String user, String artist, String title) throws Exception {
        Element track = child(call("track.getInfo",false,"username",user,"artist",artist,
                "track",title,"autocorrect","0"),"track");
        if (!value(track,"name").equalsIgnoreCase(title)
                || !value(child(track,"artist"),"name").equalsIgnoreCase(artist))
            throw new Failure("Last.fm returned a different track.");
        return switch (value(track,"userloved")) {
            case "1" -> true;
            case "0" -> false;
            default -> throw new Failure("Unknown Last.fm heart status.");
        };
    }

    void setLoved(String session, String artist, String title, boolean love) throws Exception {
        call(love ? "track.love" : "track.unlove",true,"sk",session,"artist",artist,"track",title);
    }

    void setLovedAndVerify(String session, String user, String artist, String title, boolean love)
            throws Exception {
        setLoved(session,artist,title,love);
        long[] delays = {1000,2000,4000,8000};
        for (int attempt = 0; ; attempt++) {
            if (loved(user,artist,title) == love) return;
            if (attempt == delays.length) break;
            Thread.sleep(delays[attempt]);
        }
        throw new Failure("Last.fm has not confirmed the change.");
    }

    static String message(Exception e) {
        return e instanceof Failure ? e.getMessage() : "Could not verify Last.fm. Try again.";
    }
}
