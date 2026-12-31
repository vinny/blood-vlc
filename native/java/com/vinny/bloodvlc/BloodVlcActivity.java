package com.vinny.bloodvlc;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.util.Log;
import android.util.TypedValue;
import android.view.GestureDetector;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Minimalist blood-vlc Android player styled with native blooding_core tokens,
 * Lucide vector icons, AAudio/AMediaCodec playback, per-video SRT/VTT subtitles,
 * landscape fullscreen toggle, and SQLite library persistence.
 */
public class BloodVlcActivity extends Activity {
    private static final String TAG = "blood-vlc";
    private static final int REQ_OPEN_MEDIA = 1001;
    private static final int REQ_OPEN_SUB = 1002;

    static {
        System.loadLibrary("bloodvlc");
    }

    private static native int nativePaletteBg(int modeId);
    private static native int nativePaletteSurface(int modeId);
    private static native int nativePaletteAccent(int modeId);
    private static native int nativePaletteText(int modeId);
    private static native int nativePaletteTextSecondary(int modeId);
    private static native int nativePaletteBorder(int modeId);
    private static native int nativeDefaultVolume();
    private static native int nativeProbeKind(int code);
    static native int[] nativeRasterIcon(int slot, int size);

    private static native boolean nativeMediaStartFd(int fd, long size, Surface surface);
    private static native void nativeMediaStop();
    private static native void nativeMediaSetPaused(boolean paused);
    private static native void nativeMediaSeekMs(long ms);
    private static native long nativeMediaPositionMs();
    private static native long nativeMediaDurationMs();
    private static native long nativeMediaFramesRendered();
    private static native long nativeMediaFramesDropped();
    private static native int nativeMediaVideoWidth();
    private static native int nativeMediaVideoHeight();
    private static native void nativeMediaSetSpeed(int speedPercent);
    private static native int nativeMediaGetSpeed();
    private static native boolean nativeMediaIsPlaying();
    private static native boolean nativeMediaIsActive();
    private static native void nativeSetVolume(int volumePercent);

    private static final class SubtitleCue {
        final long startMs;
        final long endMs;
        final String text;
        SubtitleCue(long startMs, long endMs, String text) {
            this.startMs = startMs;
            this.endMs = endMs;
            this.text = text;
        }
    }

    private MediaDb mediaDb;
    private int themeMode = 1; // 0=Light, 1=Dark, 2=OLED (native blooding_core)
    private int activeTab = 0; // 0=Player, 1=Library, 2=Playlists, 3=Settings
    private boolean paused = false;
    private boolean seeking = false;
    private boolean fullscreen = false;
    private boolean controlsVisible = true;
    private boolean subtitlesEnabled = true;
    private int lastVideoW = 0;
    private int lastVideoH = 0;
    private int speedIndex = 1; // 0=50%, 1=100%, 2=150%, 3=200%
    private static final int[] SPEEDS = {50, 100, 150, 200};
    private static final String[] SPEED_LABELS = {"0.5x", "1x", "1.5x", "2x"};
    private float touchStartY = 0f;
    private float touchStartX = 0f;
    private float startBrightness = 0.5f;
    private int startVolume = 100;
    private boolean draggingVertical = false;
    private Surface activeSurface = null;
    private ParcelFileDescriptor activePfd = null;
    private Uri pendingUri = null;
    private String currentUri = null;
    private final List<SubtitleCue> cues = new ArrayList<>();

    private LinearLayout root;
    private FrameLayout contentHost;
    private LinearLayout playerPage;
    private FrameLayout viewport;
    private ScrollView libraryPage;
    private ScrollView playlistsPage;
    private ScrollView settingsPage;
    private LinearLayout libraryList;
    private LinearLayout playlistsList;
    private LinearLayout navBar;
    private View navDivider;

    private SurfaceView surfaceView;
    private TextView subtitleOverlay;
    private TextView gestureOverlay;
    private TextView mediaTitleView;
    private TextView speedBtn;
    private TextView timeCurrentView;
    private TextView timeTotalView;
    private TextView volLabel;
    private TextView statsView;
    private TextView themeLabel;
    private TextView subToggleLabel;
    private SeekBar seekBar;
    private SeekBar volBar;
    private ImageButton playPauseBtn;
    private ImageButton fsBtn;
    private final ImageButton[] navButtons = new ImageButton[4];
    private final TextView[] navLabels = new TextView[4];
    private LinearLayout controlCard;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable uiTick = new Runnable() {
        @Override
        public void run() {
            long pos = nativeMediaPositionMs();
            long dur = nativeMediaDurationMs();
            long rendered = nativeMediaFramesRendered();
            long dropped = nativeMediaFramesDropped();
            int vw = nativeMediaVideoWidth();
            int vh = nativeMediaVideoHeight();
            if (vw > 0 && vh > 0 && (vw != lastVideoW || vh != lastVideoH)) {
                lastVideoW = vw;
                lastVideoH = vh;
                updateSurfaceAspect(vw, vh);
            }
            timeCurrentView.setText(formatMs(pos));
            timeTotalView.setText(formatMs(dur));
            statsView.setText("Rendered: " + rendered + " · Dropped: " + dropped
                    + " · " + vw + "x" + vh + " · Cues: " + cues.size());
            if (dur > 0 && !seeking) {
                seekBar.setProgress((int) Math.min(1000L, (pos * 1000L) / dur));
            }
            updateSubtitleOverlay(pos);
            handler.postDelayed(this, 200);
        }
    };

    private int dp(int v) {
        return (int) TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mediaDb = new MediaDb(this);
        if (mediaDb.listPlaylists().isEmpty()) {
            mediaDb.createPlaylist("Favorites");
        }

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        // Respect Android system status/navigation bars so nothing overlaps them.
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (Build.VERSION.SDK_INT >= 30) {
                Insets bars = insets.getInsets(WindowInsets.Type.systemBars());
                if (fullscreen) {
                    v.setPadding(0, 0, 0, 0);
                } else {
                    v.setPadding(bars.left, bars.top, bars.right, bars.bottom);
                }
            } else {
                if (fullscreen) {
                    v.setPadding(0, 0, 0, 0);
                } else {
                    v.setPadding(
                            insets.getSystemWindowInsetLeft(),
                            insets.getSystemWindowInsetTop(),
                            insets.getSystemWindowInsetRight(),
                            insets.getSystemWindowInsetBottom());
                }
            }
            return insets;
        });

        contentHost = new FrameLayout(this);
        root.addView(contentHost, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        buildPlayerPage();
        buildLibraryPage();
        buildPlaylistsPage();
        buildSettingsPage();
        buildNavBar();

        applyTheme();
        switchTab(0);
        setContentView(root);
        handler.post(uiTick);
        handleViewIntent(getIntent());
    }

    private void buildPlayerPage() {
        playerPage = new LinearLayout(this);
        playerPage.setOrientation(LinearLayout.VERTICAL);

        viewport = new FrameLayout(this);
        viewport.setBackgroundColor(Color.BLACK);
        final GestureDetector gestureDetector = new GestureDetector(this, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onSingleTapConfirmed(MotionEvent e) {
                if (fullscreen) {
                    controlsVisible = !controlsVisible;
                    controlCard.setVisibility(controlsVisible ? View.VISIBLE : View.GONE);
                }
                return true;
            }

            @Override
            public boolean onDoubleTap(MotionEvent e) {
                int w = viewport.getWidth();
                if (w <= 0) return true;
                long dur = nativeMediaDurationMs();
                long pos = nativeMediaPositionMs();
                if (e.getX() < w * 0.45f) {
                    nativeMediaSeekMs(Math.max(0L, pos - 10_000L));
                    showGestureToast("-10s");
                } else if (e.getX() > w * 0.55f) {
                    long target = pos + 10_000L;
                    if (dur > 0 && target > dur) target = dur;
                    nativeMediaSeekMs(target);
                    showGestureToast("+10s");
                } else {
                    paused = !paused;
                    nativeMediaSetPaused(paused);
                    updatePlayPauseIcon();
                    showGestureToast(paused ? "Paused" : "Playing");
                }
                return true;
            }
        });
        viewport.setOnTouchListener((v, ev) -> {
            gestureDetector.onTouchEvent(ev);
            switch (ev.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    touchStartX = ev.getX();
                    touchStartY = ev.getY();
                    draggingVertical = false;
                    float curB = getWindow().getAttributes().screenBrightness;
                    startBrightness = curB < 0f ? 0.5f : curB;
                    startVolume = volBar != null ? volBar.getProgress() : nativeDefaultVolume();
                    break;
                case MotionEvent.ACTION_MOVE: {
                    float dy = touchStartY - ev.getY();
                    float dx = Math.abs(ev.getX() - touchStartX);
                    if (!draggingVertical && Math.abs(dy) > dp(18) && Math.abs(dy) > dx * 1.4f) {
                        draggingVertical = true;
                    }
                    if (draggingVertical && viewport.getHeight() > 0) {
                        float delta = dy / (float) viewport.getHeight();
                        if (touchStartX < viewport.getWidth() * 0.5f) {
                            float nb = Math.max(0.05f, Math.min(1.0f, startBrightness + delta));
                            WindowManager.LayoutParams lp = getWindow().getAttributes();
                            lp.screenBrightness = nb;
                            getWindow().setAttributes(lp);
                            showGestureToast("Brightness " + Math.round(nb * 100f) + "%");
                        } else {
                            int nv = Math.max(0, Math.min(200, startVolume + Math.round(delta * 200f)));
                            nativeSetVolume(nv);
                            if (volBar != null) volBar.setProgress(nv);
                            if (volLabel != null) volLabel.setText(nv + "%");
                            showGestureToast("Volume " + nv + "%");
                        }
                    }
                    break;
                }
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    draggingVertical = false;
                    break;
            }
            return true;
        });

        surfaceView = new SurfaceView(this);
        FrameLayout.LayoutParams svlp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        svlp.gravity = Gravity.CENTER;
        viewport.addView(surfaceView, svlp);
        surfaceView.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder h) {
                activeSurface = h.getSurface();
                if (pendingUri != null) {
                    Uri u = pendingUri;
                    pendingUri = null;
                    playUri(u);
                }
            }
            @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int ht) {
                activeSurface = h.getSurface();
                if (lastVideoW > 0 && lastVideoH > 0) updateSurfaceAspect(lastVideoW, lastVideoH);
            }
            @Override public void surfaceDestroyed(SurfaceHolder h) { activeSurface = null; }
        });

        subtitleOverlay = new TextView(this);
        subtitleOverlay.setTextColor(Color.WHITE);
        subtitleOverlay.setTextSize(15);
        subtitleOverlay.setGravity(Gravity.CENTER);
        subtitleOverlay.setPadding(dp(12), dp(6), dp(12), dp(6));
        GradientDrawable subBg = new GradientDrawable();
        subBg.setColor(0xB8000000);
        subBg.setCornerRadius(dp(6));
        subtitleOverlay.setBackground(subBg);
        subtitleOverlay.setVisibility(View.GONE);
        FrameLayout.LayoutParams subLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        subLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        subLp.bottomMargin = dp(12);
        subLp.leftMargin = dp(16);
        subLp.rightMargin = dp(16);
        viewport.addView(subtitleOverlay, subLp);

        gestureOverlay = new TextView(this);
        gestureOverlay.setTextColor(Color.WHITE);
        gestureOverlay.setTextSize(14);
        gestureOverlay.setTypeface(Typeface.DEFAULT_BOLD);
        gestureOverlay.setPadding(dp(14), dp(8), dp(14), dp(8));
        GradientDrawable gBg = new GradientDrawable();
        gBg.setColor(0xC0000000);
        gBg.setCornerRadius(dp(18));
        gestureOverlay.setBackground(gBg);
        gestureOverlay.setVisibility(View.GONE);
        FrameLayout.LayoutParams gLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        gLp.gravity = Gravity.CENTER;
        viewport.addView(gestureOverlay, gLp);

        viewport.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> {
            if (lastVideoW > 0 && lastVideoH > 0) updateSurfaceAspect(lastVideoW, lastVideoH);
        });

        playerPage.addView(viewport, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        controlCard = new LinearLayout(this);
        controlCard.setOrientation(LinearLayout.VERTICAL);
        controlCard.setPadding(dp(16), dp(14), dp(16), dp(12));
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardLp.setMargins(dp(12), dp(10), dp(12), dp(10));

        // Title + fullscreen rotate toggle row
        LinearLayout titleRow = new LinearLayout(this);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        mediaTitleView = new TextView(this);
        mediaTitleView.setText("No media selected");
        mediaTitleView.setTextSize(14);
        mediaTitleView.setTypeface(Typeface.DEFAULT_BOLD);
        mediaTitleView.setSingleLine(true);
        titleRow.addView(mediaTitleView, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        speedBtn = new TextView(this);
        speedBtn.setText(SPEED_LABELS[speedIndex]);
        speedBtn.setTextSize(12);
        speedBtn.setTypeface(Typeface.DEFAULT_BOLD);
        speedBtn.setPadding(dp(10), dp(4), dp(10), dp(4));
        speedBtn.setOnClickListener(v -> {
            speedIndex = (speedIndex + 1) % SPEEDS.length;
            nativeMediaSetSpeed(SPEEDS[speedIndex]);
            speedBtn.setText(SPEED_LABELS[speedIndex]);
            showGestureToast("Speed " + SPEED_LABELS[speedIndex]);
        });
        titleRow.addView(speedBtn);
        fsBtn = makeRoundIconBtn(LucideIcons.MAXIMIZE, 34, false, v -> toggleFullscreen());
        titleRow.addView(fsBtn);
        controlCard.addView(titleRow);

        seekBar = new SeekBar(this);
        seekBar.setMax(1000);
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sblp.topMargin = dp(6);
        seekBar.setLayoutParams(sblp);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean fromUser) { }
            @Override public void onStartTrackingTouch(SeekBar b) { seeking = true; }
            @Override public void onStopTrackingTouch(SeekBar b) {
                seeking = false;
                long dur = nativeMediaDurationMs();
                if (dur > 0) nativeMediaSeekMs((dur * b.getProgress()) / 1000L);
            }
        });
        controlCard.addView(seekBar);

        LinearLayout times = new LinearLayout(this);
        times.setOrientation(LinearLayout.HORIZONTAL);
        timeCurrentView = new TextView(this);
        timeCurrentView.setText("00:00");
        timeCurrentView.setTextSize(11);
        timeTotalView = new TextView(this);
        timeTotalView.setText("00:00");
        timeTotalView.setTextSize(11);
        timeTotalView.setGravity(Gravity.END);
        times.addView(timeCurrentView, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        times.addView(timeTotalView, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        controlCard.addView(times);

        // Centered minimalist transport controls
        LinearLayout transport = new LinearLayout(this);
        transport.setOrientation(LinearLayout.HORIZONTAL);
        transport.setGravity(Gravity.CENTER);
        transport.setPadding(0, dp(10), 0, dp(6));

        ImageButton openBtn = makeRoundIconBtn(LucideIcons.FOLDER, 42, false, v -> openMediaPicker());
        ImageButton rewBtn = makeRoundIconBtn(LucideIcons.REWIND, 42, false, v -> {
            long p = Math.max(0L, nativeMediaPositionMs() - 10_000L);
            nativeMediaSeekMs(p);
        });
        playPauseBtn = makeRoundIconBtn(LucideIcons.PAUSE, 54, true, v -> {
            if (!nativeMediaIsActive()) {
                if (currentUri != null) {
                    playUri(Uri.parse(currentUri));
                } else {
                    openMediaPicker();
                }
                return;
            }
            paused = !paused;
            nativeMediaSetPaused(paused);
            updatePlayPauseIcon();
        });
        ImageButton fwdBtn = makeRoundIconBtn(LucideIcons.FORWARD, 42, false, v -> {
            long dur = nativeMediaDurationMs();
            long target = nativeMediaPositionMs() + 10_000L;
            if (dur > 0 && target > dur) target = dur;
            nativeMediaSeekMs(target);
        });
        ImageButton subBtn = makeRoundIconBtn(LucideIcons.SUBTITLE, 42, false, v -> openSubtitlePicker());
        transport.addView(openBtn);
        transport.addView(rewBtn);
        transport.addView(playPauseBtn);
        transport.addView(fwdBtn);
        transport.addView(subBtn);
        controlCard.addView(transport);

        // Volume row (0–200%)
        LinearLayout volRow = new LinearLayout(this);
        volRow.setOrientation(LinearLayout.HORIZONTAL);
        volRow.setGravity(Gravity.CENTER_VERTICAL);
        ImageButton stopMini = makeRoundIconBtn(LucideIcons.STOP, 34, false, v -> {
            if (currentUri != null) mediaDb.saveResume(currentUri, nativeMediaPositionMs());
            nativeMediaStop();
            paused = true;
            updatePlayPauseIcon();
            subtitleOverlay.setVisibility(View.GONE);
            mediaTitleView.setText("Stopped");
        });
        volRow.addView(stopMini);
        volBar = new SeekBar(this);
        volBar.setMax(200);
        volBar.setProgress(nativeDefaultVolume());
        volLabel = new TextView(this);
        volLabel.setText(nativeDefaultVolume() + "%");
        volLabel.setTextSize(11);
        volLabel.setMinimumWidth(dp(42));
        volLabel.setGravity(Gravity.END);
        volBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar b, int p, boolean u) {
                nativeSetVolume(p);
                volLabel.setText(p + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar b) { }
            @Override public void onStopTrackingTouch(SeekBar b) { }
        });
        volRow.addView(volBar, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        volRow.addView(volLabel);
        controlCard.addView(volRow);

        playerPage.addView(controlCard, cardLp);
        contentHost.addView(playerPage);
    }

    private void updateSurfaceAspect(int vw, int vh) {
        int pw = viewport.getWidth();
        int ph = viewport.getHeight();
        if (pw <= 0 || ph <= 0 || vw <= 0 || vh <= 0) return;
        float videoRatio = (float) vw / (float) vh;
        float boxRatio = (float) pw / (float) ph;
        int targetW, targetH;
        if (videoRatio > boxRatio) {
            targetW = pw;
            targetH = Math.round(pw / videoRatio);
        } else {
            targetH = ph;
            targetW = Math.round(ph * videoRatio);
        }
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) surfaceView.getLayoutParams();
        if (lp.width != targetW || lp.height != targetH) {
            lp.width = targetW;
            lp.height = targetH;
            lp.gravity = Gravity.CENTER;
            surfaceView.setLayoutParams(lp);
        }
    }

    private void toggleFullscreen() {
        fullscreen = !fullscreen;
        if (fullscreen) {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE);
            navDivider.setVisibility(View.GONE);
            navBar.setVisibility(View.GONE);
            controlsVisible = false;
            controlCard.setVisibility(View.GONE);
            if (Build.VERSION.SDK_INT >= 30 && getWindow().getInsetsController() != null) {
                getWindow().getInsetsController().hide(WindowInsets.Type.systemBars());
                getWindow().getInsetsController().setSystemBarsBehavior(
                        WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            setRequestedOrientation(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED);
            navDivider.setVisibility(View.VISIBLE);
            navBar.setVisibility(View.VISIBLE);
            controlsVisible = true;
            controlCard.setVisibility(View.VISIBLE);
            if (Build.VERSION.SDK_INT >= 30 && getWindow().getInsetsController() != null) {
                getWindow().getInsetsController().show(WindowInsets.Type.systemBars());
            }
        }
        root.requestApplyInsets();
    }

    private void buildLibraryPage() {
        libraryPage = new ScrollView(this);
        libraryList = new LinearLayout(this);
        libraryList.setOrientation(LinearLayout.VERTICAL);
        libraryList.setPadding(dp(16), dp(16), dp(16), dp(16));
        libraryPage.addView(libraryList);
        contentHost.addView(libraryPage);
    }

    private void buildPlaylistsPage() {
        playlistsPage = new ScrollView(this);
        playlistsList = new LinearLayout(this);
        playlistsList.setOrientation(LinearLayout.VERTICAL);
        playlistsList.setPadding(dp(16), dp(16), dp(16), dp(16));
        playlistsPage.addView(playlistsList);
        contentHost.addView(playlistsPage);
    }

    private void buildSettingsPage() {
        settingsPage = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(16), dp(16), dp(24));

        TextView heading = new TextView(this);
        heading.setText("Settings");
        heading.setTextSize(20);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setTextColor(0xFF000000 | nativePaletteText(themeMode));
        heading.setPadding(dp(4), 0, 0, dp(12));
        body.addView(heading);

        themeLabel = makeSettingsRow(body, "Theme", "Dark (blooding_core)", v -> {
            themeMode = (themeMode + 1) % 3;
            applyTheme();
            refreshLibraryUi();
            refreshPlaylistsUi();
        });

        subToggleLabel = makeSettingsRow(body, "Subtitles", "Enabled (cleared per video)", v -> {
            subtitlesEnabled = !subtitlesEnabled;
            subToggleLabel.setText(subtitlesEnabled ? "Enabled (cleared per video)" : "Disabled");
            if (!subtitlesEnabled) subtitleOverlay.setVisibility(View.GONE);
        });

        makeSettingsRow(body, "Load subtitle file", "Pick .srt or .vtt for current media", v -> openSubtitlePicker());
        makeSettingsRow(body, "Clear subtitles", "Remove active subtitle track", v -> {
            cues.clear();
            subtitleOverlay.setVisibility(View.GONE);
        });

        statsView = makeSettingsRow(body, "Playback stats", "Rendered: 0 · Dropped: 0 · Cues: 0", null);

        makeSettingsRow(body, "About blood-vlc",
                "Inspired by VLC media player (videolan.org/vlc). Independent Blood 0.0.29 project.", null);

        settingsPage.addView(body);
        contentHost.addView(settingsPage);
    }

    private TextView makeSettingsRow(LinearLayout parent, String title, String sub, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.VERTICAL);
        row.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = dp(10);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xFF000000 | nativePaletteSurface(themeMode));
        bg.setStroke(1, 0xFF000000 | nativePaletteBorder(themeMode));
        bg.setCornerRadius(dp(12));
        row.setBackground(bg);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(14);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(0xFF000000 | nativePaletteText(themeMode));
        row.addView(t);

        TextView s = new TextView(this);
        s.setText(sub);
        s.setTextSize(12);
        s.setTextColor(0xFF000000 | nativePaletteTextSecondary(themeMode));
        s.setPadding(0, dp(3), 0, 0);
        row.addView(s);

        if (click != null) row.setOnClickListener(click);
        parent.addView(row, lp);
        return s;
    }

    private void buildNavBar() {
        navDivider = new View(this);
        root.addView(navDivider, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 1));

        navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setPadding(dp(8), dp(8), dp(8), dp(8));
        String[] labels = {"Player", "Library", "Playlists", "Settings"};
        int[] icons = {LucideIcons.PLAY, LucideIcons.FILM, LucideIcons.LIST, LucideIcons.SETTINGS};
        for (int i = 0; i < 4; i++) {
            final int tabIdx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            item.setPadding(0, dp(4), 0, dp(4));
            ImageButton ib = new ImageButton(this);
            ib.setBackgroundColor(Color.TRANSPARENT);
            ib.setImageDrawable(LucideIcons.create(icons[i], Color.GRAY, dp(20)));
            ib.setOnClickListener(v -> switchTab(tabIdx));
            TextView lbl = new TextView(this);
            lbl.setText(labels[i]);
            lbl.setTextSize(11);
            lbl.setGravity(Gravity.CENTER);
            item.addView(ib);
            item.addView(lbl);
            item.setOnClickListener(v -> switchTab(tabIdx));
            navButtons[i] = ib;
            navLabels[i] = lbl;
            navBar.addView(item, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        }
        root.addView(navBar);
    }

    private ImageButton makeRoundIconBtn(int iconKind, int sizeDp, boolean primary, View.OnClickListener click) {
        ImageButton b = new ImageButton(this);
        int sz = dp(sizeDp);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(sz, sz);
        lp.leftMargin = dp(5);
        lp.rightMargin = dp(5);
        b.setLayoutParams(lp);
        b.setBackgroundColor(Color.TRANSPARENT);
        b.setImageDrawable(LucideIcons.create(iconKind, primary ? Color.WHITE : (0xFF000000 | nativePaletteText(themeMode)), dp(primary ? 22 : 19)));
        b.setOnClickListener(click);
        return b;
    }

    private void switchTab(int idx) {
        activeTab = idx;
        playerPage.setVisibility(idx == 0 ? View.VISIBLE : View.GONE);
        libraryPage.setVisibility(idx == 1 ? View.VISIBLE : View.GONE);
        playlistsPage.setVisibility(idx == 2 ? View.VISIBLE : View.GONE);
        settingsPage.setVisibility(idx == 3 ? View.VISIBLE : View.GONE);
        if (idx == 1) refreshLibraryUi();
        if (idx == 2) refreshPlaylistsUi();
        applyNavColors();
    }

    private void refreshLibraryUi() {
        libraryList.removeAllViews();
        int surface = 0xFF000000 | nativePaletteSurface(themeMode);
        int border = 0xFF000000 | nativePaletteBorder(themeMode);
        int text = 0xFF000000 | nativePaletteText(themeMode);
        int secondary = 0xFF000000 | nativePaletteTextSecondary(themeMode);

        TextView heading = new TextView(this);
        heading.setText("Library");
        heading.setTextSize(20);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setTextColor(text);
        heading.setPadding(dp(4), 0, 0, dp(12));
        libraryList.addView(heading);

        List<MediaDb.Entry> entries = mediaDb.listAll();
        if (entries.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No media indexed yet. Open a file from Player to save it here.");
            empty.setTextColor(secondary);
            empty.setTextSize(13);
            empty.setPadding(dp(4), dp(8), dp(4), dp(8));
            libraryList.addView(empty);
            return;
        }
        for (MediaDb.Entry e : entries) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(16), dp(14), dp(16), dp(14));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(8);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(surface);
            bg.setStroke(1, border);
            bg.setCornerRadius(dp(12));
            row.setBackground(bg);

            TextView t = new TextView(this);
            t.setText(e.title);
            t.setTextColor(text);
            t.setTextSize(14);
            t.setTypeface(Typeface.DEFAULT_BOLD);
            row.addView(t);

            TextView s = new TextView(this);
            s.setText("Resume: " + formatMs(e.resumeMs));
            s.setTextColor(secondary);
            s.setTextSize(12);
            row.addView(s);

            row.setOnClickListener(v -> {
                switchTab(0);
                playUri(Uri.parse(e.uri));
            });
            libraryList.addView(row, lp);
        }
    }

    private void refreshPlaylistsUi() {
        playlistsList.removeAllViews();
        int surface = 0xFF000000 | nativePaletteSurface(themeMode);
        int border = 0xFF000000 | nativePaletteBorder(themeMode);
        int text = 0xFF000000 | nativePaletteText(themeMode);

        TextView heading = new TextView(this);
        heading.setText("Playlists");
        heading.setTextSize(20);
        heading.setTypeface(Typeface.DEFAULT_BOLD);
        heading.setTextColor(text);
        heading.setPadding(dp(4), 0, 0, dp(12));
        playlistsList.addView(heading);

        for (String name : mediaDb.listPlaylists()) {
            TextView tv = new TextView(this);
            tv.setText(name);
            tv.setTextColor(text);
            tv.setTextSize(14);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setPadding(dp(16), dp(14), dp(16), dp(14));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(surface);
            bg.setStroke(1, border);
            bg.setCornerRadius(dp(12));
            tv.setBackground(bg);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.bottomMargin = dp(8);
            playlistsList.addView(tv, lp);
        }
    }

    private void applyTheme() {
        int bg = 0xFF000000 | nativePaletteBg(themeMode);
        int surface = 0xFF000000 | nativePaletteSurface(themeMode);
        int border = 0xFF000000 | nativePaletteBorder(themeMode);
        int accent = 0xFF000000 | nativePaletteAccent(themeMode);
        int text = 0xFF000000 | nativePaletteText(themeMode);
        int secondary = 0xFF000000 | nativePaletteTextSecondary(themeMode);

        root.setBackgroundColor(bg);
        navDivider.setBackgroundColor(border);
        navBar.setBackgroundColor(surface);
        mediaTitleView.setTextColor(text);
        volLabel.setTextColor(secondary);
        timeCurrentView.setTextColor(secondary);
        timeTotalView.setTextColor(secondary);

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(surface);
        cardBg.setStroke(1, border);
        cardBg.setCornerRadius(dp(14));
        controlCard.setBackground(cardBg);

        ColorStateList accentList = ColorStateList.valueOf(accent);
        seekBar.setProgressTintList(accentList);
        seekBar.setThumbTintList(accentList);
        volBar.setProgressTintList(accentList);
        volBar.setThumbTintList(accentList);

        GradientDrawable primaryBg = new GradientDrawable();
        primaryBg.setShape(GradientDrawable.OVAL);
        primaryBg.setColor(accent);
        playPauseBtn.setBackground(primaryBg);
        fsBtn.setImageDrawable(LucideIcons.create(LucideIcons.MAXIMIZE, secondary, dp(18)));
        if (speedBtn != null) {
            speedBtn.setTextColor(accent);
            GradientDrawable spBg = new GradientDrawable();
            spBg.setColor(bg);
            spBg.setStroke(1, border);
            spBg.setCornerRadius(dp(10));
            speedBtn.setBackground(spBg);
        }

        if (themeLabel != null) {
            themeLabel.setText((themeMode == 0 ? "Light" : (themeMode == 1 ? "Dark" : "OLED")) + " (blooding_core)");
        }
        applyNavColors();
    }

    private void applyNavColors() {
        int accent = 0xFF000000 | nativePaletteAccent(themeMode);
        int muted = 0xFF000000 | nativePaletteTextSecondary(themeMode);
        int[] icons = {LucideIcons.PLAY, LucideIcons.FILM, LucideIcons.LIST, LucideIcons.SETTINGS};
        for (int i = 0; i < 4; i++) {
            int c = (i == activeTab) ? accent : muted;
            navButtons[i].setImageDrawable(LucideIcons.create(icons[i], c, dp(20)));
            navLabels[i].setTextColor(c);
        }
    }

    private void updatePlayPauseIcon() {
        playPauseBtn.setImageDrawable(LucideIcons.create(
                paused ? LucideIcons.PLAY : LucideIcons.PAUSE, Color.WHITE, dp(22)));
    }

    private final Runnable hideGestureToast = () -> {
        if (gestureOverlay != null) gestureOverlay.setVisibility(View.GONE);
    };

    private void showGestureToast(String msg) {
        if (gestureOverlay == null) return;
        gestureOverlay.setText(msg);
        gestureOverlay.setVisibility(View.VISIBLE);
        handler.removeCallbacks(hideGestureToast);
        handler.postDelayed(hideGestureToast, 900);
    }

    private File resolveSafeMediaFile(String rawPath) {
        if (rawPath == null || rawPath.isEmpty() || rawPath.indexOf('\0') >= 0 || rawPath.contains("..")) {
            return null;
        }
        try {
            File target = new File(rawPath).getCanonicalFile();
            String canonical = target.getPath();
            String appDataDir = new File(getApplicationInfo().dataDir).getCanonicalPath();
            if (canonical.equals(appDataDir) || canonical.startsWith(appDataDir + File.separator)) {
                return null;
            }
            String extRoot = Environment.getExternalStorageDirectory().getCanonicalPath() + File.separator;
            if (canonical.startsWith(extRoot)
                    || canonical.startsWith("/sdcard/")
                    || canonical.startsWith("/storage/emulated/0/")) {
                return target;
            }
        } catch (Exception ignored) { }
        return null;
    }

    private boolean isSafeContentUri(Uri uri) {
        if (uri == null || !"content".equals(uri.getScheme())) {
            return false;
        }
        String authority = uri.getAuthority();
        String pkg = getPackageName();
        if (authority != null && (authority.equals(pkg) || authority.startsWith(pkg + "."))) {
            return false;
        }
        String path = uri.getPath();
        return path == null || !path.contains("..");
    }

    private void tryAutoLoadSidecarSubtitle(Uri mediaUri) {
        if (!"file".equals(mediaUri.getScheme()) || mediaUri.getPath() == null) return;
        File mediaFile = resolveSafeMediaFile(mediaUri.getPath());
        if (mediaFile == null) return;
        String path = mediaFile.getPath();
        int dot = path.lastIndexOf('.');
        String base = dot > 0 ? path.substring(0, dot) : path;
        for (String ext : new String[]{".srt", ".vtt"}) {
            File candidate = resolveSafeMediaFile(base + ext);
            if (candidate != null && candidate.exists() && candidate.isFile()) {
                loadSubtitleFile(Uri.fromFile(candidate));
                return;
            }
        }
    }

    private void updateSubtitleOverlay(long posMs) {
        if (!subtitlesEnabled || cues.isEmpty()) {
            subtitleOverlay.setVisibility(View.GONE);
            return;
        }
        for (SubtitleCue cue : cues) {
            if (posMs >= cue.startMs && posMs <= cue.endMs) {
                subtitleOverlay.setText(cue.text);
                subtitleOverlay.setVisibility(View.VISIBLE);
                return;
            }
        }
        subtitleOverlay.setVisibility(View.GONE);
    }

    private void handleViewIntent(Intent intent) {
        if (intent == null) return;
        String subPath = intent.getStringExtra("subtitle");
        File safeSub = resolveSafeMediaFile(subPath);
        if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
            Uri uri = intent.getData();
            if (activeSurface != null) {
                playUri(uri);
                if (safeSub != null) loadSubtitleFile(Uri.fromFile(safeSub));
            } else {
                pendingUri = uri;
                if (safeSub != null) loadSubtitleFile(Uri.fromFile(safeSub));
            }
        } else if (safeSub != null) {
            loadSubtitleFile(Uri.fromFile(safeSub));
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleViewIntent(intent);
    }

    private void openMediaPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"audio/*", "video/*"});
        startActivityForResult(intent, REQ_OPEN_MEDIA);
    }

    private void openSubtitlePicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        startActivityForResult(intent, REQ_OPEN_SUB);
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        if (req == REQ_OPEN_MEDIA) {
            cues.clear();
            subtitleOverlay.setVisibility(View.GONE);
            Uri uri = data.getData();
            if (activeSurface != null && activeSurface.isValid()) {
                playUri(uri);
            } else {
                // Returning from SAF picker: wait until SurfaceHolder.surfaceCreated fires
                // so video never starts with a NULL Surface (black screen with audio).
                pendingUri = uri;
            }
        }
        if (req == REQ_OPEN_SUB) loadSubtitleFile(data.getData());
    }

    private void playUri(Uri uri) {
        try {
            if (currentUri != null) mediaDb.saveResume(currentUri, nativeMediaPositionMs());
            nativeMediaStop();
            lastVideoW = 0;
            lastVideoH = 0;
            if (activePfd != null) {
                try { activePfd.close(); } catch (Exception ignored) { }
            }
            if ("file".equals(uri.getScheme())) {
                File safeFile = resolveSafeMediaFile(uri.getPath());
                if (safeFile == null) {
                    mediaTitleView.setText("Blocked unsafe file path");
                    return;
                }
                activePfd = ParcelFileDescriptor.open(safeFile, ParcelFileDescriptor.MODE_READ_ONLY);
            } else if (isSafeContentUri(uri)) {
                activePfd = getContentResolver().openFileDescriptor(uri, "r");
            } else {
                mediaTitleView.setText("Unsupported or unsafe URI");
                return;
            }
            if (activePfd == null) {
                mediaTitleView.setText("Failed to open file");
                return;
            }
            long size = activePfd.getStatSize();
            String name = queryDisplayName(uri);
            boolean ok = nativeMediaStartFd(activePfd.getFd(), size > 0 ? size : Long.MAX_VALUE, activeSurface);
            paused = false;
            updatePlayPauseIcon();
            currentUri = uri.toString();
            mediaTitleView.setText(ok ? name : ("Error: " + name));
            if (ok) {
                getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                mediaDb.upsert(currentUri, name, 2, 0, Math.max(0L, size));
                if (cues.isEmpty()) {
                    tryAutoLoadSidecarSubtitle(uri);
                }
            } else {
                getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            }
        } catch (Exception e) {
            mediaTitleView.setText("Error: " + e.getMessage());
            Log.e(TAG, "playUri failed", e);
        }
    }

    private void loadSubtitleFile(Uri uri) {
        cues.clear();
        try {
            InputStream in;
            if ("file".equals(uri.getScheme())) {
                File safeSub = resolveSafeMediaFile(uri.getPath());
                if (safeSub == null) return;
                in = new FileInputStream(safeSub);
            } else if (isSafeContentUri(uri)) {
                in = getContentResolver().openInputStream(uri);
            } else {
                return;
            }
            if (in == null) return;
            BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            String line;
            long start = -1, end = -1;
            StringBuilder text = new StringBuilder();
            while ((line = br.readLine()) != null) {
                String t = line.trim();
                if (t.contains("-->")) {
                    String[] parts = t.split("-->");
                    if (parts.length >= 2) {
                        start = parseCueTimeMs(parts[0].trim());
                        end = parseCueTimeMs(parts[1].trim().split("\\s+")[0]);
                        text.setLength(0);
                    }
                } else if (t.isEmpty()) {
                    if (start >= 0 && end >= start && text.length() > 0) {
                        cues.add(new SubtitleCue(start, end, text.toString().trim()));
                    }
                    start = -1; end = -1; text.setLength(0);
                } else if (start >= 0) {
                    if (text.length() > 0) text.append('\n');
                    text.append(t);
                }
            }
            if (start >= 0 && end >= start && text.length() > 0) {
                cues.add(new SubtitleCue(start, end, text.toString().trim()));
            }
            br.close();
            Log.i(TAG, "Loaded " + cues.size() + " subtitle cues from " + uri);
        } catch (Exception e) {
            Log.e(TAG, "Failed to load subtitles", e);
        }
    }

    private static long parseCueTimeMs(String s) {
        String norm = s.replace(',', '.');
        String[] hms = norm.split(":");
        long h = 0, m = 0;
        String secPart;
        if (hms.length == 3) {
            h = Long.parseLong(hms[0]);
            m = Long.parseLong(hms[1]);
            secPart = hms[2];
        } else if (hms.length == 2) {
            m = Long.parseLong(hms[0]);
            secPart = hms[1];
        } else {
            return -1;
        }
        String[] sm = secPart.split("\\.");
        long sec = Long.parseLong(sm[0]);
        long ms = sm.length > 1 ? Long.parseLong((sm[1] + "000").substring(0, 3)) : 0;
        return ((h * 3600L + m * 60L + sec) * 1000L) + ms;
    }

    @Override
    public void onBackPressed() {
        if (fullscreen) {
            toggleFullscreen();
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(uiTick);
        if (currentUri != null) mediaDb.saveResume(currentUri, nativeMediaPositionMs());
        nativeMediaStop();
        if (activePfd != null) {
            try { activePfd.close(); } catch (Exception ignored) { }
            activePfd = null;
        }
        super.onDestroy();
    }

    private String queryDisplayName(Uri uri) {
        if ("file".equals(uri.getScheme())) return new File(uri.getPath()).getName();
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) return c.getString(idx);
            }
        } catch (Exception ignored) { }
        return uri.toString();
    }

    private static String formatMs(long ms) {
        if (ms < 0) ms = 0;
        long totalSec = ms / 1000L;
        return String.format(Locale.US, "%02d:%02d", totalSec / 60L, totalSec % 60L);
    }
}
