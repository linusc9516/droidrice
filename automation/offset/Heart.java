package local.mocha.offset;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.widget.Toast;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

final class Heart {
    private final Context context;
    private final Runnable redraw;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService requests = Executors.newSingleThreadExecutor();
    private LastAccount account;
    private SpotifyAccount spotifyAccount;
    private String artist, title, player, uri;
    private volatile int generation;
    private int pressed;
    private long nextTap, checked;
    private boolean busy;
    private Boolean loved, saved;
    private String error;

    Heart(Context context, Runnable redraw) {
        this.context = context;
        this.redraw = redraw;
    }

    void close() {
        generation++;
        requests.shutdownNow();
    }

    Boolean state() {
        if (!spotifyTrack()) return loved;
        if (account == null) return saved;
        if (loved == null || saved == null) return null;
        return loved && saved;
    }

    Boolean saved() { return saved; }
    boolean pending() { return busy; }

    private boolean spotifyTrack() {
        return "SPOTIFY".equals(player) && uri != null && SpotifyAccount.get(context) != null;
    }

    private boolean matches() {
        return artist != null && artist.equals(NowPlaying.artist.trim())
                && title.equals(NowPlaying.title.trim()) && player.equals(NowPlaying.player)
                && java.util.Objects.equals(uri,NowPlaying.mediaId);
    }

    void update() {
        LastAccount current = LastAccount.get(context);
        SpotifyAccount currentSpotify = SpotifyAccount.get(context);
        if (matches() && current == account && currentSpotify == spotifyAccount) {
            if (!busy && checked > 0 && SystemClock.elapsedRealtime()-checked > 300000
                    && (account != null || spotifyTrack()))
                request(null,false);
            return;
        }
        generation++;
        artist = NowPlaying.artist.trim();
        title = NowPlaying.title.trim();
        player = NowPlaying.player;
        uri = NowPlaying.mediaId;
        account = current;
        spotifyAccount = currentSpotify;
        busy = false;
        checked = 0;
        loved = null;
        saved = null;
        error = null;
        if (account == null && !spotifyTrack())
            error = "Connect Last.fm or Spotify in DroidRice settings.";
        else if (artist.isEmpty() || title.isEmpty() || title.equals("Unknown track"))
            error = "Missing track title or artist.";
        else request(null,false);
    }

    void press() { pressed = busy ? -1 : generation; }

    void tap() {
        long now = SystemClock.elapsedRealtime();
        if (pressed != generation || busy || !matches() || now < nextTap
                || account != LastAccount.get(context)) return;
        nextTap = now + 1200;
        if (error != null) {
            Toast.makeText(context,error,Toast.LENGTH_SHORT).show();
            return;
        }
        request(!Boolean.TRUE.equals(state()),true);
    }

    private void request(Boolean desired, boolean interactive) {
        int ticket = ++generation;
        String a = artist, t = title, u = uri;
        boolean spotify = spotifyTrack();
        LastAccount login = account;
        SpotifyAccount nativeAccount = spotify ? SpotifyAccount.get(context) : null;
        busy = true;
        if (interactive) {
            loved = null;
            saved = null;
        }
        requests.execute(() -> {
            if (ticket != generation) return;
            try {
                if (nativeAccount != null && SpotifyAccount.get(context) != nativeAccount) {
                    finish(ticket, null, null, null, nativeAccount);
                    return;
                }
                if (desired != null) {
                    if (spotify) SpotifyLibrary.setSavedAndVerify(context,u,desired);
                    if (login != null) login.api.setLovedAndVerify(login.session,login.user,a,t,desired);
                }
                Boolean membership = spotify ? SpotifyLibrary.saved(context,u) : null;
                Boolean lovedNow = login == null ? null : login.api.loved(login.user,a,t);
                finish(ticket,membership,lovedNow,null,nativeAccount);
            } catch (Exception e) {
                finish(ticket,null,null,interactive ? message(e) : null,nativeAccount);
            }
        });
    }

    private void finish(int ticket, Boolean membership, Boolean lovedNow, String message,
            SpotifyAccount nativeAccount) {
        main.post(() -> {
            if (ticket != generation) return;
            busy = false;
            if (!matches() || account != LastAccount.get(context)) return;
            if (nativeAccount != null && SpotifyAccount.get(context) != nativeAccount) return;
            checked = SystemClock.elapsedRealtime();
            saved = membership;
            loved = lovedNow;
            if (message != null) Toast.makeText(context,message,Toast.LENGTH_SHORT).show();
            redraw.run();
        });
    }

    private static String message(Exception e) {
        if (e instanceof LastFm.Failure || e instanceof SpotifyLibrary.Failure
                || e instanceof SpotifyAccount.Failure) return e.getMessage();
        return "Could not verify the change. Try again.";
    }
}
