package local.mocha.offset;

import android.content.ComponentName;
import android.content.pm.PackageManager;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.ImageDecoder;
import android.media.AudioDeviceInfo;
import android.media.AudioManager;
import android.media.MediaRouter2;
import android.media.MediaRoute2Info;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.media.MediaMetadata;
import android.media.session.MediaController;
import android.media.session.MediaSessionManager;
import android.media.session.PlaybackState;
import android.os.SystemClock;
import android.service.notification.NotificationListenerService;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class NowPlaying extends NotificationListenerService {
    private static final String AUXIO_PACKAGE = "org.oxycblt.auxio";
    private static final String AUXIO_REPEAT_ACTION = AUXIO_PACKAGE + ".action.LOOP";
    private static final List<Runnable> observers = new ArrayList<>();
    private static NowPlaying connected;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService images = Executors.newSingleThreadExecutor();
    private Uri requested;
    private int generation;
    private MediaRouter2 router;
    private final List<MediaController> players = new ArrayList<>();
    private final MediaSessionManager.OnActiveSessionsChangedListener sessions = this::replace;
    private final MediaController.Callback updates = new MediaController.Callback() {
        @Override public void onMetadataChanged(MediaMetadata data) { refresh(); }
        @Override public void onPlaybackStateChanged(PlaybackState state) { refresh(); }
        @Override public void onAudioInfoChanged(MediaController.PlaybackInfo info) { refresh(); }
        @Override public void onSessionDestroyed() { query(); }
    };

    static String player = "MEDIA", title = "Media unavailable", artist = "Check notification access";
    static Bitmap cover;
    static long duration;
    static String source = "none";
    static String mediaId;
    private static MediaController active;
    private static PlaybackState playback;
    private static boolean playingLocally;
    private static Repeat repeat;
    private static final Gallery.Pause pause = new Gallery.Pause();
    // Routing and Bluetooth changes can arrive without a media-session callback; a one-second stale label is acceptable.
    private static final long OUTPUT_CACHE_MS = 1000;
    private static String outputCache;
    private static long outputCacheAt;

    static void observe(Runnable observer) { observers.add(observer); }
    static void remove(Runnable observer) { observers.remove(observer); }

    static boolean playing() {
        return playback != null && playback.getState() == PlaybackState.STATE_PLAYING;
    }

    static boolean playingLocally() { return playingLocally; }

    static boolean canSeek() {
        return active != null && playback != null && duration > 0
                && (playback.getActions() & PlaybackState.ACTION_SEEK_TO) != 0;
    }

    static void seek(MediaController target, long position) {
        if (target == null || target != active || !canSeek() || galleryWait() == 0) return;
        try {
            target.getTransportControls().seekTo(Math.max(0, Math.min(position, duration)));
        } catch (SecurityException | IllegalStateException unavailable) {
            if (connected != null) connected.query();
        }
    }

    enum Control {
        PREVIOUS(PlaybackState.ACTION_SKIP_TO_PREVIOUS),
        PLAY(PlaybackState.ACTION_PLAY | PlaybackState.ACTION_PLAY_PAUSE),
        PAUSE(PlaybackState.ACTION_PAUSE | PlaybackState.ACTION_PLAY_PAUSE),
        NEXT(PlaybackState.ACTION_SKIP_TO_NEXT);

        final long actions;
        Control(long actions) { this.actions = actions; }

        boolean enabled() {
            return playback != null && (playback.getActions() & actions) != 0
                    && (this != PLAY || playback.getState() == PlaybackState.STATE_PAUSED)
                    && (this != PAUSE || playing());
        }

        void send(MediaController target) {
            if (target == null || target != active || !enabled()) return;
            if (galleryWait() == 0 && (this != PLAY || target != galleryResumePlayer())) return;
            try {
                MediaController.TransportControls controls = target.getTransportControls();
                switch (this) {
                    case PREVIOUS -> controls.skipToPrevious();
                    case PLAY -> controls.play();
                    case PAUSE -> controls.pause();
                    case NEXT -> controls.skipToNext();
                }
            } catch (SecurityException | IllegalStateException unavailable) {
                if (connected != null) connected.query();
            }
        }
    }

    static MediaController current() { return active; }

    enum Repeat {
        OFF("TURN_REPEAT_ALL_ON"), ALL("TURN_REPEAT_ONE_ON"), ONE("TURN_REPEAT_OFF");

        private final String spotifyAction;

        Repeat(String spotifyAction) { this.spotifyAction = spotifyAction; }

        static Repeat advertisedBySpotify(PlaybackState state) {
            if (state == null || state.getCustomActions() == null) return null;
            for (PlaybackState.CustomAction action : state.getCustomActions()) {
                for (Repeat mode : values()) {
                    if (mode.spotifyAction.equals(action.getAction())) return mode;
                }
            }
            return null;
        }

        void cycle(MediaController target) {
            if (target == null || target != active || this != repeat || galleryWait() == 0) return;
            String action = AUXIO_PACKAGE.equals(target.getPackageName()) ? AUXIO_REPEAT_ACTION : spotifyAction;
            try {
                target.getTransportControls().sendCustomAction(action, null);
            } catch (SecurityException | IllegalStateException unavailable) {
                if (connected != null) connected.query();
            }
        }
    }

    static Repeat repeat() { return repeat; }

    private Repeat auxioRepeatMode(PlaybackState state) {
        if (state == null || state.getCustomActions() == null) return null;
        for (PlaybackState.CustomAction action : state.getCustomActions()) {
            if (!AUXIO_REPEAT_ACTION.equals(action.getAction())) continue;
            try {
                Resources resources = getPackageManager().getResourcesForApplication(AUXIO_PACKAGE);
                return switch (resources.getResourceEntryName(action.getIcon())) {
                    case "ic_repeat_off_24" -> Repeat.OFF;
                    case "ic_repeat_on_24" -> Repeat.ALL;
                    case "ic_repeat_one_24" -> Repeat.ONE;
                    default -> null;
                };
            } catch (PackageManager.NameNotFoundException | Resources.NotFoundException unavailable) {
                return null;
            }
        }
        return null;
    }

    static MediaController galleryResumePlayer() {
        return Control.PLAY.enabled() && galleryWait() == 0 ? active : null;
    }

    private String receiver(MediaController.PlaybackInfo info) {
        if (Build.VERSION.SDK_INT < 35 || info.getVolumeControlId() == null) return "";
        try {
            if (router == null) {
                router = MediaRouter2.getInstance(this, "com.spotify.music", getMainExecutor(), () -> {
                    router = null;
                    if (connected == this) refresh();
                });
            }
            if (router == null) return "";
            MediaRouter2.RoutingController controller = router.getController(info.getVolumeControlId());
            if (controller == null || controller == router.getSystemController()) return "";
            List<MediaRoute2Info> routes = controller.getSelectedRoutes();
            if (routes.size() == 1) return routes.get(0).getName().toString().trim();
        } catch (SecurityException | IllegalArgumentException | IllegalStateException unavailable) {
            router = null;
        }
        return "";
    }

    static String output() {
        long now = SystemClock.elapsedRealtime();
        if (outputCache != null && now - outputCacheAt < OUTPUT_CACHE_MS) return outputCache;
        String value = computeOutput();
        outputCache = value;
        outputCacheAt = now;
        return value;
    }

    private static String computeOutput() {
        if (connected == null || active == null) return "";
        MediaController.PlaybackInfo info = active.getPlaybackInfo();
        if (info == null) return "";
        if (info.getPlaybackType() == MediaController.PlaybackInfo.PLAYBACK_TYPE_REMOTE) {
            if (!"SPOTIFY".equals(player)) return "Remote";
            String name = connected.receiver(info);
            return name.isEmpty() ? "Spotify Connect" : "Connect · " + name;
        }
        if (Build.VERSION.SDK_INT < 33) return "Local";
        List<AudioDeviceInfo> devices = connected.getSystemService(AudioManager.class)
                .getAudioDevicesForAttributes(info.getAudioAttributes());
        if (devices.size() != 1) return devices.isEmpty() ? "Local" : "Multiple outputs";
        AudioDeviceInfo device = devices.get(0);
        String product = device.getProductName().toString().trim();
        return switch (device.getType()) {
            case AudioDeviceInfo.TYPE_BUILTIN_SPEAKER, AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> "Phone speaker";
            case AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                    AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER ->
                    product.isEmpty() || product.equals(Build.MODEL) ? "Bluetooth" : "BT · " + product;
            case AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_WIRED_HEADPHONES -> "Wired";
            case AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_HEADSET -> "USB audio";
            default -> "Local";
        };
    }

    static long galleryWait() {
        return playback == null ? 0 : pause.remaining(SystemClock.elapsedRealtime());
    }

    static long position() {
        if (playback == null || playback.getPosition() < 0) return -1;
        long ms = playback.getPosition();
        if (playing() && playback.getLastPositionUpdateTime() > 0) {
            long elapsed = SystemClock.elapsedRealtime() - playback.getLastPositionUpdateTime();
            ms += Math.round(elapsed * (double) playback.getPlaybackSpeed());
        }
        return Math.max(0, duration > 0 ? Math.min(ms, duration) : ms);
    }

    static String state() {
        if (playback == null) return "";
        return switch (playback.getState()) {
            case PlaybackState.STATE_PLAYING -> "Playing";
            case PlaybackState.STATE_PAUSED -> "Paused";
            case PlaybackState.STATE_BUFFERING -> "Buffering";
            case PlaybackState.STATE_CONNECTING -> "Connecting";
            default -> "Idle";
        };
    }

    @Override public void onListenerConnected() {
        if (connected == this) return;
        connected = this;
        try {
            getSystemService(MediaSessionManager.class).addOnActiveSessionsChangedListener(
                    sessions, new ComponentName(this, NowPlaying.class));
            query();
        } catch (SecurityException denied) {
            disconnect();
        }
    }

    private void query() {
        if (connected != this) return;
        try {
            replace(getSystemService(MediaSessionManager.class).getActiveSessions(
                    new ComponentName(this, NowPlaying.class)));
        } catch (SecurityException denied) {
            disconnect();
        }
    }

    @Override public void onListenerDisconnected() { disconnect(); }
    @Override public void onDestroy() {
        disconnect();
        images.shutdownNow();
        super.onDestroy();
    }

    private void disconnect() {
        if (connected != this) return;
        connected = null;
        getSystemService(MediaSessionManager.class).removeOnActiveSessionsChangedListener(sessions);
        replace(null);
    }

    private static String name(MediaController controller) {
        return switch (controller.getPackageName()) {
            case "com.spotify.music" -> "Spotify";
            case "com.soundcloud.android" -> "SoundCloud";
            case AUXIO_PACKAGE -> "Auxio";
            default -> "";
        };
    }

    private void replace(List<MediaController> list) {
        for (MediaController controller : players) controller.unregisterCallback(updates);
        players.clear();
        if (connected == this && list != null) {
            for (MediaController controller : list) {
                if (name(controller).isEmpty()) continue;
                players.add(controller);
                controller.registerCallback(updates);
            }
        }
        refresh();
    }

    private void artwork(MediaMetadata data) {
        Bitmap embedded = data == null ? null : data.getDescription().getIconBitmap();
        if (embedded == null && data != null) embedded = data.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART);
        Uri uri = data == null ? null : data.getDescription().getIconUri();
        if (embedded != null || uri == null || !"content".equals(uri.getScheme())) {
            generation++;
            requested = null;
            cover = embedded;
            source = embedded == null ? "none" : "embedded";
            return;
        }
        if (Objects.equals(requested, uri)) return;
        requested = uri;
        int token = ++generation;
        cover = null;
        source = "loading";
        load(uri, token, 0);
    }

    private void load(Uri uri, int token, int attempt) {
        if (connected != this || token != generation) return;
        images.execute(() -> {
            try {
                Bitmap image = ImageDecoder.decodeBitmap(ImageDecoder.createSource(getContentResolver(), uri),
                        (decoder, info, src) -> {
                            decoder.setAllocator(ImageDecoder.ALLOCATOR_SOFTWARE);
                            int side = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                            decoder.setTargetSampleSize(Math.max(1, side / 320));
                        });
                main.post(() -> finish(token, image, "content"));
            } catch (IOException | RuntimeException error) {
                if (error instanceof IOException && attempt < 2) {
                    main.postDelayed(() -> load(uri, token, attempt + 1), 750L << attempt);
                    return;
                }
                String reason = error.getClass().getSimpleName() + " provider=" + uri.getAuthority();
                main.post(() -> finish(token, null, reason));
            }
        });
    }

    private void finish(int token, Bitmap image, String status) {
        if (connected != this || token != generation) return;
        cover = image;
        source = status;
        for (Runnable observer : observers) observer.run();
    }

    private void refresh() {
        MediaController best = null;
        int rank = 0;
        playback = null;
        for (MediaController controller : players) {
            PlaybackState current = controller.getPlaybackState();
            if (current == null) continue;
            int priority = switch (current.getState()) {
                case PlaybackState.STATE_PLAYING -> 3;
                case PlaybackState.STATE_BUFFERING, PlaybackState.STATE_CONNECTING -> 2;
                case PlaybackState.STATE_PAUSED -> 1;
                default -> 0;
            };
            if (priority > rank) {
                best = controller;
                playback = current;
                rank = priority;
            }
        }
        active = best;
        outputCache = null;
        pause.observe(playback != null && playback.getState() == PlaybackState.STATE_PAUSED,
                playback == null ? 0 : playback.getLastPositionUpdateTime(), SystemClock.elapsedRealtime());
        player = best == null ? "MEDIA" : name(best).toUpperCase(Locale.ROOT);
        repeat = switch (player) {
            case "SPOTIFY" -> Repeat.advertisedBySpotify(playback);
            case "AUXIO" -> auxioRepeatMode(playback);
            default -> null;
        };
        MediaController.PlaybackInfo info = best != null && playing() ? best.getPlaybackInfo() : null;
        playingLocally = info != null && info.getPlaybackType() == MediaController.PlaybackInfo.PLAYBACK_TYPE_LOCAL;
        title = connected == null ? "Media unavailable" : best == null ? "Nothing playing" : "Unknown track";
        artist = connected == null ? "Check notification access" : best == null ? "Start a music player" : "";
        duration = 0;
        mediaId = null;
        MediaMetadata data = best == null ? null : best.getMetadata();
        artwork(data);
        if (data != null) {
            if (data.getDescription().getTitle() != null) title = data.getDescription().getTitle().toString();
            if (data.getDescription().getSubtitle() != null) artist = data.getDescription().getSubtitle().toString();
            duration = data.getLong(MediaMetadata.METADATA_KEY_DURATION);
            mediaId = data.getString(MediaMetadata.METADATA_KEY_MEDIA_ID);
        }
        for (Runnable observer : observers) observer.run();
    }
}
