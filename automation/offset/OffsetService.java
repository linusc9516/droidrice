package local.mocha.offset;

import android.Manifest;
import android.app.KeyguardManager;
import android.app.WallpaperColors;
import android.app.WallpaperManager;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.media.session.MediaController;
import android.widget.Toast;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.os.UserManager;
import android.provider.Settings;
import android.service.wallpaper.WallpaperService;
import android.view.SurfaceHolder;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import java.io.IOException;
import java.io.InputStream;
import java.io.FileDescriptor;
import java.io.PrintWriter;

public final class OffsetService extends WallpaperService {
    private static final String SCROLL = "pref_key_wallpaper_screen_scrolled_span";

    @Override public Engine onCreateEngine() {
        return new Probe();
    }

    private final class Probe extends Engine {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Handler handler = new Handler(Looper.getMainLooper());
        private final PowerManager power = getSystemService(PowerManager.class);
        private final KeyguardManager keyguard = getSystemService(KeyguardManager.class);
        private final WallpaperFft fft = new WallpaperFft(handler, this::canShowSpectrum, this::redrawSpectrum);
        private final Runnable tick = () -> {
            if (this.ready && isVisible() && home()) render();
        };
        private final Runnable contentChanged = () -> {
            if (this.ready && isVisible()) render();
        };
        private final Runnable retry = this::render;
        private final Runnable scrollRetry = this::retryScrolling;
        private final Runnable colorsNotify = this::notifyColors;
        private final Heart heart = new Heart(OffsetService.this,tick);
        private final CalendarFeed calendar = new CalendarFeed(OffsetService.this,handler,tick);
        private final FocusFeed focus = new FocusFeed(OffsetService.this,handler,tick);
        private final GalleryFeed galleryImages = new GalleryFeed(OffsetService.this,handler,tick);
        private final WallpaperFeed wallpaperImages = new WallpaperFeed(OffsetService.this,handler,contentChanged);
        private final Dashboard dashboard = new Dashboard(heart,calendar,focus,galleryImages);
        private final RectF crop = new RectF();
        private final Rect spectrumBounds = new Rect();
        private final Rect dirty = new Rect();
        private String outputLabel = "";
        private long spectrumFrames, fullSpectrumFrames, spectrumDrawNs;
        private Bitmap defaultWallpaper;
        private Bitmap croppedBitmap;
        private int surfaceWidth, surfaceHeight, cropWidth, cropHeight;
        private float downX, downY;
        private int candidate = -1;
        private int pendingOpen = -1;
        private long pendingOpenAt;
        private int slop, downs, appDowns;
        private boolean wasHome;
        private float x = Float.NaN;
        private float step;
        private int count;
        private int zero;
        private int positive;
        private boolean ready;
        private String scrollStatus = "pending";
        private boolean checked;
        private int colorStep;

        @Override public void onCreate(SurfaceHolder holder) {
            super.onCreate(holder);
            if (!isPreview()) NowPlaying.observe(tick);
            slop = ViewConfiguration.get(OffsetService.this).getScaledTouchSlop();
            setTouchEventsEnabled(true);
            paint.setFilterBitmap(true);
            try (InputStream stream = getAssets().open("app-pages.jpg")) {
                defaultWallpaper = BitmapFactory.decodeStream(stream);
            } catch (IOException missing) {
                defaultWallpaper = null;
            }
        }

        @Override public WallpaperColors onComputeColors() {
            return new WallpaperColors(Color.valueOf(Colors.mauve), Color.valueOf(Colors.mauve),
                    Color.valueOf(Colors.mauve));
        }

        // Repeat the colour publish after attach; the launcher's colour listener can register late.
        private static final long[] COLOR_RETRY_MS = {1500, 2500, 5000, 8000};

        private void scheduleColors() {
            handler.removeCallbacks(colorsNotify);
            colorStep = 0;
            handler.postDelayed(colorsNotify, COLOR_RETRY_MS[0]);
        }

        private void notifyColors() {
            notifyColorsChanged();
            if (++colorStep < COLOR_RETRY_MS.length)
                handler.postDelayed(colorsNotify, COLOR_RETRY_MS[colorStep]);
        }

        @Override public void onDestroy() {
            fft.stop();
            NowPlaying.remove(tick);
            heart.close();
            calendar.close();
            focus.close();
            galleryImages.close();
            wallpaperImages.close();
            if (defaultWallpaper != null && !defaultWallpaper.isRecycled()) defaultWallpaper.recycle();
            defaultWallpaper = null;
            handler.removeCallbacks(tick);
            handler.removeCallbacks(retry);
            handler.removeCallbacks(scrollRetry);
            handler.removeCallbacks(colorsNotify);
            super.onDestroy();
        }

        private boolean home() {
            return x == 0;
        }

        private boolean canShowSpectrum() {
            return ready && !isPreview() && isVisible() && home() && NowPlaying.playingLocally()
                    && Build.VERSION.SDK_INT >= 34 && getWallpaperFlags() == WallpaperManager.FLAG_SYSTEM
                    && power.isInteractive() && !keyguard.isKeyguardLocked()
                    && checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
        }

        @Override public void onTouchEvent(MotionEvent e) {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                downs++;
                if (!home()) appDowns++;
            }
            if (!home() || isPreview() || !isVisible() || e.getPointerCount() != 1
                    || action == MotionEvent.ACTION_CANCEL) {
                candidate = -1;
                return;
            }
            if (action == MotionEvent.ACTION_DOWN) {
                downX = e.getX();
                downY = e.getY();
                candidate = dashboard.press(downX, downY);
                if (candidate == Dashboard.HEART) heart.press();
                return;
            }
            if (candidate < 0) return;
            if (Math.hypot(e.getX()-downX, e.getY()-downY) > slop
                    || e.getEventTime()-e.getDownTime() >= ViewConfiguration.getLongPressTimeout()) {
                candidate = -1;
            } else if (action == MotionEvent.ACTION_UP) {
                if (dashboard.hit(e.getX(), e.getY()) == candidate) {
                    if (candidate >= Dashboard.CAL_DAY_BASE && candidate < Dashboard.CAL_DAY_BASE + 7) {
                        dashboard.selectDay(candidate - Dashboard.CAL_DAY_BASE);
                    } else if (candidate == Dashboard.CAL_TODAY) {
                        dashboard.selectToday();
                    } else if (candidate == Dashboard.CAL_OPEN) {
                        if (doubleTap(candidate)) openCalendar();
                    } else if (candidate == Dashboard.FOCUS_VIEW) {
                        dashboard.cycleFocusView();
                    } else if (candidate == Dashboard.FOCUS_OPEN) {
                        if (doubleTap(candidate)) openFocusNote();
                    } else if (candidate == Dashboard.HEART) heart.tap();
                    else if (candidate == Dashboard.OPEN_PLAYER) {
                        if (doubleTap(candidate)) openPlayer();
                    }
                    else dashboard.tap(candidate, e.getX());
                    render();
                }
                candidate = -1;
            }
        }


        private static final long OPEN_DOUBLE_TAP_MS = 400;

        private boolean doubleTap(int target) {
            long now = SystemClock.uptimeMillis();
            boolean second = pendingOpen == target && now - pendingOpenAt <= OPEN_DOUBLE_TAP_MS;
            pendingOpen = second ? -1 : target;
            pendingOpenAt = now;
            return second;
        }

        private void openPlayer() {
            MediaController player = dashboard.pressedPlayer();
            if (player == null) return;
            try {
                Intent intent = getPackageManager().getLaunchIntentForPackage(player.getPackageName());
                if (intent == null) throw new ActivityNotFoundException();
                startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                Toast.makeText(OffsetService.this, "Cannot open player", Toast.LENGTH_SHORT).show();
            }
        }

        private void openFocusNote() {
            try {
                android.net.Uri.Builder link = new android.net.Uri.Builder()
                        .scheme("obsidian")
                        .authority("open")
                        .appendQueryParameter("file", "TODO.md");
                String vault = FocusFeed.vaultName(OffsetService.this);
                if (!vault.isEmpty()) link.appendQueryParameter("vault", vault);
                Intent intent = new Intent(Intent.ACTION_VIEW, link.build())
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                Toast.makeText(OffsetService.this, "Cannot open Obsidian", Toast.LENGTH_SHORT).show();
            }
        }

        private void openCalendar() {
            try {
                Intent intent = new Intent(Intent.ACTION_MAIN)
                        .addCategory(Intent.CATEGORY_APP_CALENDAR)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(intent);
            } catch (ActivityNotFoundException | SecurityException unavailable) {
                Toast.makeText(OffsetService.this, "Cannot open calendar", Toast.LENGTH_SHORT).show();
            }
        }

        @Override public void onOffsetsChanged(float horizontal, float vertical,
                float dx, float dy, int pixelsX, int pixelsY) {
            x = horizontal;
            step = dx;
            count++;
            if (x == 0) zero++;
            if (x > 0) positive++;
            if (!home()) {
                candidate = -1;
                pendingOpen = -1;
            }
            if (home() != wasHome) render();
            else fft.update();
        }

        @Override public void onSurfaceChanged(SurfaceHolder holder, int format, int w, int h) {
            dashboard.resize(w, h);
            dashboard.spectrumBounds(spectrumBounds);
            surfaceWidth = w;
            surfaceHeight = h;
            ready = true;
            scheduleColors();
            render();
        }

        private void drawWallpaper(Canvas c) {
            Bitmap image = wallpaperImages.bitmap();
            if (image == null) image = defaultWallpaper;
            if (image == null || image.isRecycled()) {
                croppedBitmap = null;
                cropWidth = 0;
                cropHeight = 0;
                return;
            }
            if ((image != croppedBitmap || surfaceWidth != cropWidth || surfaceHeight != cropHeight)
                    && surfaceWidth > 0 && surfaceHeight > 0) {
                croppedBitmap = image;
                cropWidth = surfaceWidth;
                cropHeight = surfaceHeight;
                float scale = Math.max((float) surfaceWidth / image.getWidth(),
                        (float) surfaceHeight / image.getHeight());
                float dx = (surfaceWidth - image.getWidth() * scale) / 2;
                float dy = (surfaceHeight - image.getHeight() * scale) / 2;
                crop.set(dx, dy, surfaceWidth - dx, surfaceHeight - dy);
            }
            if (croppedBitmap == image) c.drawBitmap(image, null, crop, paint);
        }

        @Override public void onSurfaceDestroyed(SurfaceHolder holder) {
            ready = false;
            fft.stop();
        }

        @Override public void onSurfaceRedrawNeeded(SurfaceHolder holder) {
            render();
        }

        @Override public void onVisibilityChanged(boolean visible) {
            candidate = -1;
            pendingOpen = -1;
            if (!visible) {
                handler.removeCallbacks(tick);
                handler.removeCallbacks(retry);
                handler.removeCallbacks(scrollRetry);
                fft.stop();
                return;
            }
            restoreScrolling();
            scheduleColors();
            render();
        }

        private void retryScrolling() {
            restoreScrolling();
            if (home()) render();
        }

        private void restoreScrolling() {
            handler.removeCallbacks(scrollRetry);
            if (checked || isPreview()) return;
            if (Build.VERSION.SDK_INT < 34
                    || getWallpaperFlags() != WallpaperManager.FLAG_SYSTEM
                    || !getSystemService(UserManager.class).isUserUnlocked()) {
                scrollStatus = "enabled";
                return;
            }
            if (checkSelfPermission("android.permission.WRITE_SECURE_SETTINGS")
                    != PackageManager.PERMISSION_GRANTED) {
                scrollStatus = "needs-grant";
                if (isVisible() && !isPreview()) handler.postDelayed(scrollRetry, 5000);
                return;
            }
            checked = true;
            try {
                int current = Settings.Secure.getInt(getContentResolver(), SCROLL, -1);
                if (current != 0) {
                    scrollStatus = current == 1 ? "enabled" : "unknown";
                    return;
                }
                boolean written = Settings.Secure.putInt(getContentResolver(), SCROLL, 1);
                scrollStatus = written && Settings.Secure.getInt(getContentResolver(), SCROLL, -1) == 1
                        ? "restored" : "failed";
            } catch (SecurityException denied) {
                scrollStatus = "denied";
            }
        }

        private String mode() {
            if (isPreview()) return "PREVIEW";
            if (!(x >= 0 && x <= 1)) return "WAIT";
            return home() ? "HOME" : "APPS";
        }

        private void render() {
            handler.removeCallbacks(tick);
            handler.removeCallbacks(retry);
            fft.update();
            if (!ready) return;
            if (home() && isVisible() && !isPreview() && NowPlaying.galleryWait() != 0) heart.update();
            SurfaceHolder holder = getSurfaceHolder();
            Canvas c = holder.lockCanvas();
            if (c == null) {
                if (isVisible() && !isPreview()) handler.postDelayed(retry, 100);
                return;
            }
            try {
                wasHome = home();
                c.drawColor(Colors.crust);
                if (wasHome || isPreview()) {
                    outputLabel = NowPlaying.output();
                    dashboard.draw(c, outputLabel, fft.active() ? fft : null);
                } else {
                    drawWallpaper(c);
                }
            } finally {
                holder.unlockCanvasAndPost(c);
            }
            if (!wasHome || !isVisible() || isPreview()) return;
            if (dashboard.scrollingText() && NowPlaying.playing()) handler.postDelayed(tick, 50);
            else if (dashboard.gallery.delay > 0) handler.postDelayed(tick, dashboard.gallery.delay);
            else if (NowPlaying.galleryWait() >= 0) handler.postDelayed(tick, NowPlaying.galleryWait());
            else if (NowPlaying.playing() && NowPlaying.position() >= 0) handler.postDelayed(tick, 1000);
            else handler.postDelayed(tick, calendarDelay());
        }

        private long calendarDelay() {
            long delay = 60000 - (System.currentTimeMillis() % 60000);
            return Math.max(1000, delay + 100);
        }

        private void redrawSpectrum() {
            if (!ready || !isVisible() || !home() || isPreview()) return;
            if (!fft.active()) {
                render();
                return;
            }
            if (spectrumBounds.isEmpty()) return;
            SurfaceHolder holder = getSurfaceHolder();
            dirty.set(spectrumBounds);
            long start = System.nanoTime();
            Canvas c = holder.lockCanvas(dirty);
            if (c == null) return;
            try {
                if (dirty.equals(spectrumBounds)) {
                    dashboard.drawSpectrum(c, dirty, fft);
                } else {
                    c.drawColor(Colors.crust);
                    dashboard.draw(c, outputLabel, fft);
                    fullSpectrumFrames++;
                }
            } finally {
                holder.unlockCanvasAndPost(c);
            }
            spectrumDrawNs += System.nanoTime() - start;
            spectrumFrames++;
        }

        @Override protected void dump(String prefix, FileDescriptor fd, PrintWriter out, String[] args) {
            super.dump(prefix, fd, out, args);
            out.println(prefix + "MochaRepeat mode=" + NowPlaying.repeat());
            out.println(prefix + "MochaFFT permission="
                    + (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
                    + " " + fft.summary() + " draws=" + spectrumFrames + " fullDraws=" + fullSpectrumFrames
                    + " avgDrawUs=" + (spectrumDrawNs / Math.max(1, spectrumFrames) / 1000));
            String output = NowPlaying.output();
            out.println(prefix + "MochaMedia player=" + NowPlaying.player + " state=" + NowPlaying.state()
                    + " heart=" + (heart.pending() ? "pending" : String.valueOf(heart.state()))
                    + " saved=" + heart.saved()
                    + " art=" + (NowPlaying.cover != null) + " elapsed=" + NowPlaying.position()
                    + " remote=" + (output.startsWith("Connect · ") || "Spotify Connect".equals(output) || "Remote".equals(output))
                    + " namedReceiver=" + output.startsWith("Connect · ")
                    + " duration=" + NowPlaying.duration + " source=" + NowPlaying.source
                    + " id=" + NowPlaying.mediaId
                    + " gallery=" + (dashboard.gallery.delay > 0 ? dashboard.gallery.index : "off"));
            out.println(prefix + "MochaCalendar " + calendar.summary());
            out.println(prefix + "MochaFocus " + focus.summary());
            out.println(prefix + "MochaGallery " + galleryImages.summary());
            out.println(prefix + "MochaWallpaper " + wallpaperImages.summary());
            out.println(prefix + "MochaColors "
                    + WallpaperManager.getInstance(OffsetService.this)
                            .getWallpaperColors(WallpaperManager.FLAG_SYSTEM));
            out.println(prefix + "MochaOffset mode=" + mode() + " x=" + x + " step=" + step
                    + " count=" + count + " zero=" + zero + " positive=" + positive
                    + " scroll=" + scrollStatus + " bitmap=" + (defaultWallpaper != null)
                    + " downs=" + downs + " appDowns=" + appDowns + " taps=" + dashboard.counts());
        }
    }
}
