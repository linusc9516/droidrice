package local.mocha.offset;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.media.session.MediaController;
import local.mocha.offset.NowPlaying.Control;
import local.mocha.offset.NowPlaying.Repeat;
import android.text.TextPaint;
import android.text.TextUtils;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Typeface;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static local.mocha.offset.Colors.*;
import static local.mocha.offset.Layout.*;

final class Dashboard {
    private static final int total = mediaHeight + calendarHeight + todoHeight + 2 * gap;
    private static final Typeface medium = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final DateTimeFormatter month = DateTimeFormatter.ofPattern("MMMM yyyy", Locale.ENGLISH);
    private static final DateTimeFormatter clock = DateTimeFormatter.ofPattern("HH:mm", Locale.ENGLISH);
    private static final DateTimeFormatter dayName = DateTimeFormatter.ofPattern("EEE", Locale.ENGLISH);
    private static final DateTimeFormatter nextDay = DateTimeFormatter.ofPattern("EEE d MMM", Locale.ENGLISH);
    private static final int CAL_WEEK_TOP = 72, CAL_WEEK_BOTTOM = 154;
    private static final int CAL_DAY_LABEL_Y = 98, CAL_DAY_NUM_Y = 130, CAL_DOTS_Y = 145;
    private static final int CAL_ROWS_TOP = 202;
    private static final int CAL_FOOTER_Y = 436;
    private final TextPaint p = new TextPaint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Paint bandPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private android.graphics.LinearGradient bandGradient;
    private final RectF[] cards = {new RectF(), new RectF(), new RectF()};
    private final int[] taps = new int[3];
    private final RectF artBounds = new RectF();
    private final RectF progressRect = new RectF();
    private final Rect srcPhoto = new Rect();
    private final RectF dstPhoto = new RectF(0, 0, width, mediaHeight);
    private final Path carouselClip = new Path();
    private final Path artClip = new Path();
    private final Path unitStar = new Path();
    private final Path heartPath = new Path();
    private final Path trianglePath = new Path();
    private final Path repeatPath = new Path();
    private final Path[] ridgePaths = new Path[9];
    private final android.graphics.LinearGradient[] sceneGradients =
            new android.graphics.LinearGradient[3];
    {
        carouselClip.addRoundRect(0, 0, width, mediaHeight, radius, radius, Path.Direction.CW);
        unitStar.moveTo(0, -1);
        unitStar.quadTo(0, 0, .8f, 0);
        unitStar.quadTo(0, 0, 0, 1);
        unitStar.quadTo(0, 0, -.8f, 0);
        unitStar.quadTo(0, 0, 0, -1);
        unitStar.close();
        heartPath.moveTo(0, 17);
        heartPath.cubicTo(-36, -5, -13, -27, 0, -12);
        heartPath.cubicTo(13, -27, 36, -5, 0, 17);
        heartPath.close();
        trianglePath.moveTo(-10, -17);
        trianglePath.lineTo(17, 0);
        trianglePath.lineTo(-10, 17);
        trianglePath.close();
        repeatPath.moveTo(-19, 0);
        repeatPath.lineTo(-19, -5);
        repeatPath.quadTo(-19, -12, -12, -12);
        repeatPath.lineTo(19, -12);
        repeatPath.moveTo(13, -18);
        repeatPath.lineTo(19, -12);
        repeatPath.lineTo(13, -6);
        repeatPath.moveTo(19, 0);
        repeatPath.lineTo(19, 5);
        repeatPath.quadTo(19, 12, 12, 12);
        repeatPath.lineTo(-19, 12);
        repeatPath.moveTo(-13, 18);
        repeatPath.lineTo(-19, 12);
        repeatPath.lineTo(-13, 6);
    }
    private float scale, left, top;
    final Gallery gallery = new Gallery();
    private static final int PREVIOUS = 3, NEXT = 4;
    static final int OPEN_PLAYER = 0, HEART = 5;
    static final int CAL_OPEN = 1, CAL_TODAY = 20, CAL_DAY_BASE = 21;
    static final int FOCUS_OPEN = 2, FOCUS_VIEW = 30;
    private static final int HEART_X = width - padding - 36;
    private static final int RESUME_PLAYER = 6, REPEAT = 7, FIRST_CONTROL = 8, SEEK = 12, CONTROL_Y = 294;
    private static final int PROGRESS_TOP = 380, PROGRESS_BOTTOM = 408, PROGRESS_LABEL_Y = 402;
    private static final int SEEK_TOUCH_PADDING = 10;
    private static final int REPEAT_X = padding + 40;
    private static final int SPECTRUM_LEFT = width - padding - spectrumWidth;
    private final Control[] controls = {Control.PREVIOUS, Control.PLAY, Control.NEXT};
    private MediaController displayed, pressed;
    private Repeat pressedRepeat;
    private int selected = -1;
    private final Heart lastFm;
    private final CalendarFeed calendar;
    private final FocusFeed focus;
    private final GalleryFeed galleryImages;
    private final Marquee titleMarquee = new Marquee();
    private final Marquee artistMarquee = new Marquee();
    private boolean scrollingText;
    private LocalDate selectedDay, lastToday;
    private int focusView;

    private static final class Marquee {
        private String value;
        private long started;

        float offset(String text, float textWidth, long now) {
            if (!text.equals(value)) {
                value = text;
                started = now;
            }
            float distance = textWidth + 36;
            long travel = (long) (distance / 30f * 1000);
            long phase = Math.max(0, now - started - 700) % (travel + 1400);
            return phase < travel ? distance * phase / travel : distance;
        }
    }

    Dashboard(Heart lastFm, CalendarFeed calendar, FocusFeed focus, GalleryFeed galleryImages) {
        this.lastFm = lastFm;
        this.calendar = calendar;
        this.focus = focus;
        this.galleryImages = galleryImages;
    }

    void resize(int w, int h) {
        float available = h * (100 - homeTopPercent - homeBottomPercent) / 100f;
        scale = Math.min((float) w / canvasWidth, available / total);
        left = (w - width * scale) / 2;
        top = h * homeTopPercent / 100f + (available - total * scale) / 2 + offsetY * scale;
        cards[0].set(0, 0, width, mediaHeight);
        cards[1].set(0, mediaHeight + gap, width, total - todoHeight - gap);
        cards[2].set(0, total - todoHeight, width, total);
        bandGradient = new android.graphics.LinearGradient(0, 0, 0, Math.max(1f, top),
                new int[]{mauve, mauve, crust}, new float[]{0f, 0.6f, 1f},
                android.graphics.Shader.TileMode.CLAMP);
    }

    int hit(float x, float y) {
        if (scale <= 0) return -1;
        float u = (x - left) / scale, v = (y - top) / scale;
        for (int i = 0; i < cards.length; i++) {
            RectF r = cards[i];
            if (!r.contains(u, v) || (i == 0 && v < 128 && u < 180)) continue;
            float dx = Math.max(0, Math.abs(u - r.centerX()) - r.width()/2 + radius);
            float dy = Math.max(0, Math.abs(v - r.centerY()) - r.height()/2 + radius);
            if (dx*dx + dy*dy > radius*radius) continue;
            if (i == 1) {
                float cv = v - cards[1].top;
                if (cv >= CAL_WEEK_TOP && cv <= CAL_WEEK_BOTTOM) {
                    int day = dayAt(u);
                    if (day >= 0) return CAL_DAY_BASE + day;
                }
                if (selectedDay != null && cv >= 30 && cv <= 78 && u >= width - padding - 96)
                    return CAL_TODAY;
                return CAL_OPEN;
            }
            if (i == 2) {
                float cv = v - cards[2].top;
                if (cv >= 18 && cv <= 80 && u >= width - padding - 200) return FOCUS_VIEW;
                return FOCUS_OPEN;
            }
            if (i != 0) return i;
            if (NowPlaying.galleryWait() != 0) {
                if (gallery.delay != 0 || displayed == null) return -1;
                RectF progress = progressBounds();
                if (NowPlaying.canSeek() && NowPlaying.position() >= 0
                        && v >= progress.top - SEEK_TOUCH_PADDING
                        && v <= progress.bottom + SEEK_TOUCH_PADDING
                        && u >= progress.left && u <= progress.right) return SEEK;
                if (Math.abs(v - CONTROL_Y) > 54) return OPEN_PLAYER;
                if (NowPlaying.repeat() != null && Math.abs(u - REPEAT_X) <= 46) return REPEAT;
                if (Math.abs(u - HEART_X) <= 54) return HEART;
                for (int j = 0; j < controls.length; j++) {
                    if (Math.abs(u - controlX(j)) <= 60)
                        return controls[j].enabled() ? FIRST_CONTROL + controls[j].ordinal() : -1;
                }
                return OPEN_PLAYER;
            }
            if (gallery.delay == 0) return -1;
            float edge = width * galleryEdgePercent / 100f;
            if (u < edge) return PREVIOUS;
            if (u >= width - edge) return NEXT;
            float resumeStart = width * (100 - galleryResumePercent) / 200f;
            if (u >= resumeStart && u < width - resumeStart && NowPlaying.galleryResumePlayer() != null) {
                return RESUME_PLAYER;
            }
        }
        return -1;
    }

    int press(float x, float y) {
        int target = hit(x, y);
        pressed = target == RESUME_PLAYER ? NowPlaying.galleryResumePlayer() : displayed;
        pressedRepeat = target == REPEAT ? NowPlaying.repeat() : null;
        return target;
    }

    MediaController pressedPlayer() {
        return pressed == NowPlaying.current() ? pressed : null;
    }

    void tap(int i, float x) {
        if (i == SEEK) {
            RectF progress = progressBounds();
            float u = (x - left) / scale;
            float fraction = Math.max(0, Math.min(1, (u - progress.left) / progress.width()));
            NowPlaying.seek(pressed, Math.round(NowPlaying.duration * fraction));
            return;
        }
        if (i == REPEAT) {
            if (pressedRepeat != null) pressedRepeat.cycle(pressed);
            return;
        }
        if (i == RESUME_PLAYER) {
            Control.PLAY.send(pressed);
            return;
        }
        if (i >= FIRST_CONTROL) {
            Control.values()[i - FIRST_CONTROL].send(pressed);
            return;
        }
        if (i == PREVIOUS || i == NEXT) {
            gallery.step(android.os.SystemClock.uptimeMillis(), i == NEXT ? 1 : -1);
            return;
        }
        selected = i;
        taps[i]++;
    }

    String counts() {
        return java.util.Arrays.toString(taps);
    }

    void selectDay(int day) {
        LocalDate today = LocalDate.now();
        LocalDate chosen = today.plusDays(day);
        selectedDay = chosen.equals(today) ? null : chosen;
    }

    void selectToday() {
        selectedDay = null;
    }

    void cycleFocusView() {
        focusView = (focusView + 1) % 4;
    }

    private int dayAt(float u) {
        float start = padding, cell = (width - 2f * padding) / 7f;
        if (u < start || u >= start + cell * 7) return -1;
        return (int) ((u - start) / cell);
    }

    private void label(Canvas c, String s, float x, float y, float size, int color) {
        p.setTextSize(size);
        p.setColor(color);
        p.setTypeface(medium);
        c.drawText(s, x, y, p);
    }

    private void star(Canvas c, float x, float y, float r, int color) {
        p.setColor(color);
        c.save();
        c.translate(x, y);
        c.scale(r, r);
        c.drawPath(unitStar, p);
        c.restore();
    }

    private static String time(long ms) {
        return String.format(Locale.ROOT, "%d:%02d", ms/60000, ms/1000%60);
    }

    private RectF progressBounds() {
        String current = time(Math.max(0, NowPlaying.position()));
        String totalTime = time(NowPlaying.duration);
        p.setTextSize(22);
        p.setTypeface(medium);
        float inset = Math.max(p.measureText(current), p.measureText(totalTime)) + 20;
        progressRect.set(padding + inset, PROGRESS_TOP, width - padding - inset, PROGRESS_BOTTOM);
        return progressRect;
    }

    private void line(Canvas c, String value, float x, float y, float limit, int size, int color) {
        p.setTextSize(size);
        p.setTypeface(medium);
        String flat = value.indexOf('\n') >= 0 ? value.replace('\n', ' ') : value;
        String shortened = TextUtils.ellipsize(flat,p,limit,TextUtils.TruncateAt.END).toString();
        label(c,shortened,x,y,size,color);
    }

    boolean scrollingText() { return scrollingText; }

    private void scrollLine(Canvas c, String value, float x, int y, float limit, int size, int color,
            Marquee marquee) {
        p.setTextSize(size);
        p.setTypeface(medium);
        String text = value.replace('\n',' ');
        float textWidth = p.measureText(text);
        if (textWidth <= limit) {
            marquee.value = null;
            line(c,text,x,y,limit,size,color);
            return;
        }
        scrollingText = true;
        float offset = marquee.offset(text,textWidth,android.os.SystemClock.uptimeMillis());
        c.save();
        c.clipRect(x,y-size,x+limit,y+4);
        p.setColor(color);
        c.drawText(text,x-offset,y,p);
        c.drawText(text,x-offset+textWidth+36,y,p);
        c.restore();
    }

    private static float controlX(int index) {
        return width / 2f + (index - 1) * 136;
    }

    private void drawControls(Canvas c) {
        displayed = NowPlaying.current();
        controls[1] = NowPlaying.playing() ? Control.PAUSE : Control.PLAY;
        Repeat repeat = NowPlaying.repeat();
        if (repeat != null) drawRepeat(c, repeat);
        c.save();
        c.translate(HEART_X, CONTROL_Y);
        Boolean loved = lastFm.state();
        p.setStyle(Boolean.TRUE.equals(loved) ? Paint.Style.FILL : Paint.Style.STROKE);
        p.setStrokeWidth(4);
        p.setColor(loved == null ? subtext : loved ? red : lavender);
        c.drawPath(heartPath,p);
        if (lastFm.pending()) c.drawCircle(0,0,2,p);
        p.setStyle(Paint.Style.FILL);
        c.restore();
        for (int i = 0; i < controls.length; i++) {
            Control control = controls[i];
            boolean enabled = control.enabled();
            c.save();
            c.translate(controlX(i), CONTROL_Y);
            if (i == 1) {
                p.setColor(enabled ? mauve : surface);
                c.drawCircle(0,0,44,p);
                p.setColor(enabled ? base : subtext);
            } else {
                p.setColor(enabled ? text : surface);
                if (control == Control.PREVIOUS) c.scale(-1,1);
                c.drawRoundRect(11,-16,17,16,3,3,p);
                c.translate(-5,0);
            }
            if (control == Control.PAUSE) {
                c.drawRoundRect(-13,-16,-4,16,3,3,p);
                c.drawRoundRect(4,-16,13,16,3,3,p);
            } else {
                c.drawPath(trianglePath,p);
            }
            c.restore();
        }
    }

    private void drawRepeat(Canvas c, Repeat repeat) {
        c.save();
        c.translate(REPEAT_X, CONTROL_Y);
        int color = repeat == Repeat.OFF ? subtext : mauve;
        p.setColor(color);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3);
        c.drawPath(repeatPath, p);
        p.setStyle(Paint.Style.FILL);
        if (repeat == Repeat.ONE) {
            p.setTextAlign(Paint.Align.CENTER);
            label(c, "1", 0, 5, 14, color);
            p.setTextAlign(Paint.Align.LEFT);
        }
        c.restore();
    }

    private void media(Canvas c, String output, WallpaperFft fft) {
        boolean idle = NowPlaying.galleryWait() == 0;
        int pages = galleryImages.count() > 0 ? galleryImages.count() : Gallery.BUILTIN;
        if (pages != gallery.pages) gallery.reset(pages);
        gallery.update(android.os.SystemClock.uptimeMillis(), idle);
        scrollingText = false;
        if (idle) {
            displayed = null;
            carousel(c);
            return;
        }
        int side = 176;
        artBounds.set(padding,padding,padding+side,padding+side);
        p.setColor(surface);
        c.drawRoundRect(artBounds,24,24,p);
        if (NowPlaying.cover == null) {
            label(c,"♫",artBounds.centerX()-32,artBounds.centerY()+22,68,lavender);
        } else {
            c.save();
            artClip.rewind();
            artClip.addRoundRect(artBounds,24,24,Path.Direction.CW);
            c.clipPath(artClip);
            c.drawBitmap(NowPlaying.cover,null,artBounds,p);
            c.restore();
        }
        int right = width-padding;
        label(c,NowPlaying.player,240,54,21,mauve);
        if (fft == null) {
            p.setTextAlign(Paint.Align.RIGHT);
            label(c,NowPlaying.state(),right,54,21,subtext);
            p.setTextAlign(Paint.Align.LEFT);
        } else {
            spectrum(c, fft);
        }
        int textRight = fft == null ? right : SPECTRUM_LEFT - 12;
        scrollLine(c,NowPlaying.title,240,110,textRight-240,36,text,titleMarquee);
        scrollLine(c,NowPlaying.artist,240,152,textRight-240,26,subtext,artistMarquee);
        line(c,output,240,198,textRight-240,20,sapphire);
        drawControls(c);
        long elapsed = NowPlaying.position();
        long duration = NowPlaying.duration;
        if (elapsed >= 0 && duration > 0) {
            String current = time(elapsed), totalTime = time(duration);
            label(c,current,padding,PROGRESS_LABEL_Y,22,text);
            p.setTextAlign(Paint.Align.RIGHT);
            label(c,totalTime,right,PROGRESS_LABEL_Y,22,subtext);
            p.setTextAlign(Paint.Align.LEFT);
            RectF progress = progressBounds();
            float start = progress.left, stop = progress.right;
            float end = start + (stop-start)*(float)elapsed/duration;
            p.setColor(surface);
            c.drawRoundRect(start,progress.top,stop,progress.bottom,14,14,p);
            c.save();
            c.clipRect(start,progress.top,end,progress.bottom);
            p.setColor(mauve);
            c.drawRoundRect(start,progress.top,stop,progress.bottom,14,14,p);
            c.restore();
        }
    }

    private void spectrum(Canvas c, WallpaperFft fft) {
        float columnWidth = (float) spectrumWidth / WallpaperFft.BAND_COUNT;
        float rowHeight = (float) spectrumHeight / spectrumDots;
        p.setColor(mauve);
        for (int band = 0; band < WallpaperFft.BAND_COUNT; band++) {
            float x = SPECTRUM_LEFT + (band + 0.5f) * columnWidth;
            for (int row = 0; row < fft.dots(band); row++) {
                float y = spectrumTop + spectrumHeight - (row + 0.5f) * rowHeight;
                c.drawCircle(x, y, spectrumDotRadius, p);
            }
        }
    }

    void spectrumBounds(Rect bounds) {
        bounds.set((int) Math.floor(left + SPECTRUM_LEFT * scale),
                (int) Math.floor(top + spectrumTop * scale),
                (int) Math.ceil(left + (SPECTRUM_LEFT + spectrumWidth) * scale),
                (int) Math.ceil(top + (spectrumTop + spectrumHeight) * scale));
    }

    void drawSpectrum(Canvas c, Rect bounds, WallpaperFft fft) {
        c.save();
        c.clipRect(bounds);
        c.drawColor(base);
        c.translate(left, top);
        c.scale(scale, scale);
        spectrum(c, fft);
        c.restore();
    }

    private void carousel(Canvas c) {
        c.save();
        c.clipPath(carouselClip);
        c.translate(width*gallery.shift,0);
        scene(c,gallery.index);
        if (gallery.shift != 0) {
            int direction = gallery.shift > 0 ? 1 : -1;
            c.translate(-direction*width,0);
            scene(c,(gallery.index+gallery.pages-direction)%gallery.pages);
        }
        c.restore();
    }

    private void scene(Canvas c, int page) {
        int custom = galleryImages.count();
        if (custom > 0) {
            Bitmap image = galleryImages.bitmap(page);
            if (image != null && !image.isRecycled()) {
                drawPhoto(c, image, page, custom);
                return;
            }
        }
        int variant = custom > 0 ? page % Gallery.BUILTIN : page;
        drawScene(c, variant, page, custom > 0 ? custom : Gallery.BUILTIN);
    }

    private void drawPhoto(Canvas c, Bitmap image, int page, int pages) {
        float iw = image.getWidth(), ih = image.getHeight();
        if (iw > 0 && ih > 0) {
            float cropScale = Math.max(width / iw, mediaHeight / ih);
            float cropWidth = width / cropScale, cropHeight = mediaHeight / cropScale;
            float sx = (iw - cropWidth) / 2f, sy = (ih - cropHeight) / 2f;
            int left = Math.max(0, Math.round(sx));
            int top = Math.max(0, Math.round(sy));
            int right = Math.min(image.getWidth(), Math.round(sx + cropWidth));
            int bottom = Math.min(image.getHeight(), Math.round(sy + cropHeight));
            if (right > left && bottom > top) {
                p.setShader(null);
                p.setStyle(Paint.Style.FILL);
                p.setColorFilter(null);
                srcPhoto.set(left, top, right, bottom);
                c.drawBitmap(image, srcPhoto, dstPhoto, p);
            }
        }
        drawDots(c, page, pages, mauve, true);
    }

    private void drawDots(Canvas c, int page, int pages, int accent, boolean outline) {
        int visible = Math.min(pages, 7);
        int start = pages <= visible ? 0 : Math.max(0, Math.min(page - visible / 2, pages - visible));
        for (int i = 0; i < visible; i++) {
            int dot = start + i;
            float x = width / 2f + (i - (visible - 1) / 2f) * 21;
            if (outline) {
                p.setColor(crust);
                c.drawCircle(x, 405, dot == page ? 7 : 5, p);
            }
            p.setColor(dot == page ? accent : subtext);
            c.drawCircle(x, 405, dot == page ? 5 : 3, p);
        }
    }

    private void drawScene(Canvas c, int variant, int page, int pages) {
        c.save();
        c.clipRect(0,0,width,mediaHeight);
        int accent = variant == 0 ? mauve : variant == 1 ? peach : sapphire;
        android.graphics.LinearGradient gradient = sceneGradients[variant];
        if (gradient == null) {
            gradient = new android.graphics.LinearGradient(0, 0, 0, 390, crust, accent,
                    android.graphics.Shader.TileMode.CLAMP);
            sceneGradients[variant] = gradient;
        }
        p.setShader(gradient);
        c.drawRect(0,0,width,mediaHeight,p);
        p.setShader(null);
        for (int i=0; i<68; i++) {
            p.setColor(text);
            c.drawCircle((i*113+11)%width,(i*i*13+29*i+19)%235,1+i%2,p);
        }
        star(c,48,81,12,text);
        star(c,width-93,55,10,accent);
        star(c,153,171,8,text);
        star(c,width-130,198,12,text);
        c.save();
        c.translate(width/2f-124,0);
        if (variant == 0) {
            p.setColor(text);
            c.drawCircle(131,169,63,p);
            p.setColor(0xff56506f);
            c.drawCircle(154,148,57,p);
            star(c,157,142,26,mauve);
        } else if (variant == 1) {
            p.setColor(peach);
            c.drawCircle(119,224,74,p);
            for (int y=218; y<280; y+=13) {
                p.setColor(base);
                c.drawRect(40,y,197,y+3,p);
            }
        } else {
            c.save();
            c.rotate(-27,124,172);
            p.setColor(sapphire);
            c.drawCircle(124,172,61,p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(5);
            p.setColor(lavender);
            c.drawOval(11,151,237,193,p);
            p.setStyle(Paint.Style.FILL);
            c.restore();
        }
        c.restore();
        for (int layer=0; layer<3; layer++) {
            int slot = variant * 3 + layer;
            Path ridge = ridgePaths[slot];
            if (ridge == null) {
                ridge = new Path();
                ridge.moveTo(0,mediaHeight);
                for (int j=0; j<=16; j++) {
                    ridge.lineTo(j*width/16f,218+layer*62+((j*j*13+j*17+variant*29+layer*43)%85));
                }
                ridge.lineTo(width,mediaHeight);
                ridge.close();
                ridgePaths[slot] = ridge;
            }
            p.setColor(layer==0 ? surface : layer==1 ? base : crust);
            c.drawPath(ridge,p);
        }
        drawDots(c, page, pages, accent, false);
        c.restore();
    }

    private void agenda(Canvas c) {
        LocalDate today = LocalDate.now();
        if (!today.equals(lastToday)) {
            lastToday = today;
            selectedDay = null;
        }
        LocalDate selected = selectedDay == null ? today : selectedDay;
        ZoneId zone = ZoneId.systemDefault();
        long now = System.currentTimeMillis();
        calendar.ensure(today);
        CalendarFeed.Snapshot snap = calendar.snapshot();
        int selectedIndex = (int) (selected.toEpochDay() - today.toEpochDay());

        label(c, selected.format(month), padding, 54, 34, text);
        if (selectedDay != null) {
            p.setTextAlign(Paint.Align.RIGHT);
            label(c, "TODAY", width - padding, 52, 20, mauve);
            p.setTextAlign(Paint.Align.LEFT);
        }
        p.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < 7; i++) {
            LocalDate day = today.plusDays(i);
            float x = padding + (width - 2 * padding) * (i + .5f) / 7;
            boolean onToday = i == 0;
            if (onToday) {
                p.setColor(mauve);
                c.drawRoundRect(x - 36, CAL_WEEK_TOP, x + 36, CAL_WEEK_BOTTOM, 24, 24, p);
            } else if (i == selectedIndex) {
                p.setColor(surface);
                c.drawRoundRect(x - 36, CAL_WEEK_TOP, x + 36, CAL_WEEK_BOTTOM, 24, 24, p);
            }
            label(c, day.format(dayName), x, CAL_DAY_LABEL_Y, 19, onToday ? crust : subtext);
            label(c, Integer.toString(day.getDayOfMonth()), x, CAL_DAY_NUM_Y, 28,
                    onToday ? crust : text);
            int dots = Math.min(3, countForDay(snap.events, day, zone));
            for (int d = 0; d < dots; d++) {
                p.setColor(onToday ? crust : (i == selectedIndex ? mauve : subtext));
                c.drawCircle(x + (d - (dots - 1) / 2f) * 11, CAL_DOTS_Y, 3.5f, p);
            }
        }
        p.setTextAlign(Paint.Align.LEFT);
        if (!"ready".equals(snap.status)) {
            drawCalendarMessage(c, snap.status);
            return;
        }
        List<CalendarFeed.Event> allDay = new ArrayList<>();
        List<CalendarFeed.Event> timed = new ArrayList<>();
        boolean hadTimed = false;
        for (CalendarFeed.Event event : snap.events) {
            if (!overlaps(event, selected, zone)) continue;
            if (event.allDay) {
                allDay.add(event);
                continue;
            }
            hadTimed = true;
            if (selected.equals(today) && event.end <= now) continue;
            timed.add(event);
        }
        timed.sort((a, b) -> Long.compare(a.begin, b.begin));
        allDay.sort((a, b) -> Long.compare(a.begin, b.begin));
        if (!allDay.isEmpty()) {
            p.setColor(surface);
            c.drawRoundRect(padding, 160, width - padding, 194, 17, 17, p);
            p.setColor(mauve);
            c.drawRoundRect(padding + 16, 168, padding + 22, 186, 3, 3, p);
            label(c, "ALL DAY", padding + 32, 182, 17, mauve);
            StringBuilder textAll = new StringBuilder();
            for (int i = 0; i < allDay.size(); i++) {
                if (i > 0) textAll.append(" · ");
                textAll.append(allDay.get(i).title);
            }
            line(c, textAll.toString(), padding + 106, 183, width - 2 * padding - 126, 24, text);
        }
        if (timed.isEmpty()) {
            boolean isToday = selected.equals(today);
            String title;
            if (isToday) title = hadTimed ? "Done for today" : allDay.isEmpty() ? "Free day" : "No timed events";
            else title = allDay.isEmpty() ? "No events" : "No timed events";
            drawEmptyAgenda(c, title, isToday ? nextEvent(snap.events, now) : null, zone, isToday,
                    CAL_ROWS_TOP);
            return;
        }
        int rowsTop = CAL_ROWS_TOP;
        int shown = Math.min(3, timed.size());
        int rowHeight = shown <= 2 ? 72 : 64;
        int rowStep = shown <= 2 ? 84 : 74;
        for (int i = 0; i < shown; i++) {
            drawEventRow(c, timed.get(i), rowsTop, i, rowHeight, rowStep,
                    selected.equals(today), now, zone);
        }
        int overflow = timed.size() - shown;
        if (overflow > 0) {
            p.setTextAlign(Paint.Align.RIGHT);
            label(c, "+" + overflow + " more", width - padding - 16, CAL_FOOTER_Y, 19, mauve);
            p.setTextAlign(Paint.Align.LEFT);
        }
    }

    private void drawCalendarMessage(Canvas c, String status) {
        String title;
        String detail;
        switch (status) {
            case "permission" -> {
                title = "Calendar permission needed";
                detail = "Grant access in DroidRice settings";
            }
            case "select" -> {
                title = "No calendars selected";
                detail = "Choose calendars in DroidRice settings";
            }
            case "error" -> {
                title = "Calendar unavailable";
                detail = "Check permission and sync";
            }
            default -> {
                title = "Loading calendar…";
                detail = "";
            }
        }
        p.setColor(surface);
        c.drawRoundRect(padding, 220, width - padding, 380, 26, 26, p);
        label(c, title, padding + 24, 286, 24, text);
        if (!detail.isEmpty()) label(c, detail, padding + 24, 324, 19, subtext);
    }

    private void drawEmptyAgenda(Canvas c, String title, CalendarFeed.Event next, ZoneId zone,
            boolean today, int rowsTop) {
        float shift = rowsTop - CAL_ROWS_TOP;
        p.setColor(surface);
        c.drawRoundRect(padding, rowsTop, width - padding, rowsTop + 160, 26, 26, p);
        label(c, title, padding + 24, 274 + shift, 25, text);
        if (next != null) {
            String when = Instant.ofEpochMilli(next.begin).atZone(zone).toLocalDate().format(nextDay);
            if (!next.allDay) {
                when += " · " + Instant.ofEpochMilli(next.begin).atZone(zone).toLocalTime().format(clock);
            }
            line(c, "Next " + when + " · " + next.title, padding + 24, 316 + shift,
                    width - 2 * padding - 48, 19, subtext);
        } else {
            label(c, today ? "No upcoming events" : "Nothing scheduled", padding + 24, 316 + shift,
                    19, subtext);
        }
    }

    private void drawEventRow(Canvas c, CalendarFeed.Event event, int rowsTop, int index,
            int rowHeight, int rowStep, boolean today, long now, ZoneId zone) {
        float top = rowsTop + index * rowStep;
        float bottom = top + rowHeight;
        p.setColor(surface);
        c.drawRoundRect(padding, top, width - padding, bottom, 22, 22, p);
        boolean ongoing = today && event.begin <= now && now < event.end;
        p.setColor(ongoing ? sapphire : lavender);
        c.drawRoundRect(padding + 16, top + 11, padding + 22, bottom - 11, 3, 3, p);
        float x = padding + 40;
        float titleOffset = rowHeight >= 72 ? 31 : 27;
        float detailOffset = rowHeight >= 72 ? 54 : 50;
        line(c, event.title, x, top + titleOffset, width - padding - x, 24, text);
        String start = Instant.ofEpochMilli(event.begin).atZone(zone).toLocalTime().format(clock);
        String end = Instant.ofEpochMilli(event.end).atZone(zone).toLocalTime().format(clock);
        StringBuilder detail = new StringBuilder(start).append("–").append(end);
        if (ongoing) detail.append(" · ").append(remaining(event.end - now));
        else if (today && event.begin > now) detail.append(" · in ").append(duration(event.begin - now));
        if (!event.location.isEmpty()) detail.append(" · ").append(event.location);
        line(c, detail.toString(), x, top + detailOffset, width - padding - x, 19, subtext);
        if (ongoing && event.end > event.begin) {
            float fraction = Math.max(0f, Math.min(1f,
                    (float) (now - event.begin) / (event.end - event.begin)));
            float trackLeft = x, trackRight = width - padding - 16, trackY = bottom - 4;
            p.setColor(crust);
            c.drawRoundRect(trackLeft, trackY, trackRight, trackY + 3, 1.5f, 1.5f, p);
            p.setColor(sapphire);
            c.drawRoundRect(trackLeft, trackY, trackLeft + (trackRight - trackLeft) * fraction,
                    trackY + 3, 1.5f, 1.5f, p);
        }
    }

    private static boolean overlaps(CalendarFeed.Event event, LocalDate day, ZoneId zone) {
        long start = day.atStartOfDay(zone).toInstant().toEpochMilli();
        long end = day.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli();
        if (event.end <= event.begin) return event.begin >= start && event.begin < end;
        return event.begin < end && event.end > start;
    }

    private static int countForDay(List<CalendarFeed.Event> events, LocalDate day, ZoneId zone) {
        int count = 0;
        for (CalendarFeed.Event event : events) {
            if (overlaps(event, day, zone)) count++;
        }
        return count;
    }

    private static CalendarFeed.Event nextEvent(List<CalendarFeed.Event> events, long now) {
        CalendarFeed.Event next = null;
        for (CalendarFeed.Event event : events) {
            if (event.begin <= now) continue;
            if (next == null || event.begin < next.begin) next = event;
        }
        return next;
    }

    private static String remaining(long ms) {
        long minutes = Math.max(1, (ms + 59999) / 60000);
        if (minutes < 60) return minutes + " min left";
        long hours = minutes / 60, rest = minutes % 60;
        return rest == 0 ? hours + " h left" : hours + " h " + rest + " min left";
    }

    private static String duration(long ms) {
        long minutes = Math.max(1, (ms + 59999) / 60000);
        if (minutes < 60) return minutes + " min";
        long hours = minutes / 60, rest = minutes % 60;
        return rest == 0 ? hours + " h" : hours + " h " + rest + " min";
    }

    private void focus(Canvas c) {
        LocalDate today = LocalDate.now();
        focus.ensure();
        FocusFeed.Snapshot snap = focus.snapshot();
        String main = mainSection(snap);
        String viewName;
        switch (focusView) {
            case 1 -> viewName = "DATES";
            case 2 -> viewName = "OVERDUE";
            case 3 -> viewName = "ALL";
            default -> viewName = main.toUpperCase(Locale.ENGLISH);
        }
        label(c, "Focus", padding, 58, 34, text);
        p.setTextSize(20);
        p.setTypeface(medium);
        String viewText = TextUtils.ellipsize(viewName, p, 200, TextUtils.TruncateAt.END).toString();
        p.setTextAlign(Paint.Align.RIGHT);
        label(c, viewText, width - padding, 56, 20, mauve);
        p.setTextAlign(Paint.Align.LEFT);
        if (!"ready".equals(snap.status)) {
            drawFocusMessage(c, snap);
            return;
        }
        List<FocusParser.Task> tasks = new ArrayList<>();
        switch (focusView) {
            case 1 -> {
                for (FocusParser.Task task : snap.tasks) if (task.dated()) tasks.add(task);
                tasks.sort((a, b) -> {
                    int date = a.primaryDate().compareTo(b.primaryDate());
                    if (date != 0) return date;
                    int priority = Integer.compare(b.priority, a.priority);
                    return priority != 0 ? priority : Integer.compare(a.order, b.order);
                });
            }
            case 2 -> {
                for (FocusParser.Task task : snap.tasks) if (task.overdue(today)) tasks.add(task);
                tasks.sort((a, b) -> {
                    int date = a.due.compareTo(b.due);
                    if (date != 0) return date;
                    int priority = Integer.compare(b.priority, a.priority);
                    return priority != 0 ? priority : Integer.compare(a.order, b.order);
                });
            }
            default -> {
                for (FocusParser.Task task : snap.tasks) {
                    if (focusView == 0 && !task.section.equals(main)) continue;
                    tasks.add(task);
                }
                tasks.sort((a, b) -> {
                    int priority = Integer.compare(b.priority, a.priority);
                    return priority != 0 ? priority : Integer.compare(a.order, b.order);
                });
            }
        }
        if (tasks.isEmpty()) {
            p.setColor(surface);
            c.drawRoundRect(padding, 96, width - padding, 232, 26, 26, p);
            label(c, focusView == 2 ? "No overdue tasks" : "No tasks here", padding + 24, 152, 24, text);
            label(c, focusView == 2 ? "All caught up" : "Nothing in this view", padding + 24, 188, 18, subtext);
        } else {
            int shown = Math.min(3, tasks.size());
            for (int i = 0; i < shown; i++) {
                drawTaskRow(c, tasks.get(i), i, today);
            }
        }
        int overdue = 0;
        for (FocusParser.Task task : snap.tasks) if (task.overdue(today)) overdue++;
        String pending = snap.tasks.size() + " pending";
        label(c, pending, padding, 276, 17, subtext);
        if (overdue > 0) {
            p.setTextSize(17);
            p.setTypeface(medium);
            label(c, " · " + overdue + " overdue", padding + p.measureText(pending), 276, 17, peach);
        }
        p.setTextAlign(Paint.Align.RIGHT);
        label(c, "Open note", width - padding, 276, 17, mauve);
        p.setTextAlign(Paint.Align.LEFT);
    }

    private static String mainSection(FocusFeed.Snapshot snap) {
        if (snap.sections.contains("Main")) return "Main";
        for (FocusParser.Task task : snap.tasks) if ("Main".equals(task.section)) return "Main";
        for (FocusParser.Task task : snap.tasks) return task.section;
        if (snap.firstSection != null && !snap.firstSection.isEmpty()) return snap.firstSection;
        return "Main";
    }

    private void drawFocusMessage(Canvas c, FocusFeed.Snapshot snap) {
        String title;
        String detail;
        switch (snap.status) {
            case "select" -> {
                title = "Focus not connected";
                detail = "Choose your Obsidian vault in DroidRice settings";
            }
            case "error" -> {
                title = "Could not read TODO.md";
                detail = snap.message.isEmpty() ? "Choose the folder again in DroidRice settings" : snap.message;
            }
            default -> {
                title = "Loading tasks…";
                detail = "";
            }
        }
        p.setColor(surface);
        c.drawRoundRect(padding, 96, width - padding, 232, 26, 26, p);
        line(c, title, padding + 24, 152, width - 2 * padding - 48, 24, text);
        if (!detail.isEmpty()) {
            line(c, detail, padding + 24, 188, width - 2 * padding - 48, 18, subtext);
        }
    }

    private void drawTaskRow(Canvas c, FocusParser.Task task, int index, LocalDate today) {
        float top = 80 + index * 61;
        float bottom = top + 52;
        p.setColor(surface);
        c.drawRoundRect(padding, top, width - padding, bottom, 18, 18, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3);
        p.setColor(task.overdue(today) ? peach : mauve);
        c.drawRoundRect(padding + 16, top + 17, padding + 34, top + 35, 5, 5, p);
        p.setStyle(Paint.Style.FILL);
        float x = padding + 48;
        String meta = taskMeta(task, today);
        boolean hasMeta = !meta.isEmpty();
        line(c, task.text, x, top + (hasMeta ? 23 : 33), width - padding - 16 - x, 21, text);
        if (hasMeta) {
            line(c, meta, x, top + 41, width - padding - 16 - x, 15,
                    task.overdue(today) ? peach : subtext);
        }
    }

    private static String taskMeta(FocusParser.Task task, LocalDate today) {
        String date;
        String time = "";
        if (task.due != null) {
            date = "Due " + task.due.format(nextDay);
            if (task.dueTime != null) time = " " + task.dueTime;
            if (task.due.isBefore(today)) return "Overdue · " + date + time;
            return date + time;
        }
        if (task.scheduled != null) {
            date = "Scheduled " + task.scheduled.format(nextDay);
            if (task.scheduledTime != null) time = " " + task.scheduledTime;
            return date + time;
        }
        if (task.start != null) return "Start " + task.start.format(nextDay);
        return "";
    }

    void draw(Canvas c, String output, WallpaperFft fft) {
        if (bandGradient != null && top > 0) {
            bandPaint.setShader(bandGradient);
            float w = c.getWidth();
            c.drawRect(0, 0, w, top, bandPaint);
            star(c, w * 0.20f, top * 0.84f, 6f, 0x99FFFFFF);
            star(c, w * 0.52f, top * 0.90f, 4f, 0x66FFFFFF);
            star(c, w * 0.81f, top * 0.85f, 5f, 0x99FFFFFF);
        }
        c.save();
        c.translate(left,top);
        c.scale(scale,scale);
        for (int i=0; i<cards.length; i++) {
            RectF r = cards[i];
            p.setColor(base);
            c.drawRoundRect(r,radius,radius,p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(stroke);
            p.setColor(i == selected ? mauve : surface);
            c.drawRoundRect(r,radius,radius,p);
            p.setStyle(Paint.Style.FILL);
            c.save();
            c.translate(0,r.top);
            if (i == 0) media(c, output, fft);
            else if (i == 1) agenda(c);
            else focus(c);
            c.restore();
        }
        c.restore();
    }
}
