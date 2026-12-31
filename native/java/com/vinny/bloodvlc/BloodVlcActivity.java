package com.vinny.bloodvlc;

import android.app.Activity;
import android.content.Intent;
import android.content.res.ColorStateList;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.view.View;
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
 * blood-vlc Android UI powered by blooding_core tokens, Lucide vector icons,
 * AAudio/AMediaCodec playback, synchronized SRT/VTT subtitles, and SQLite library.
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
    private static native int nativeDefaultVolume();
    private static native int nativeProbeKind(int code);

    private static native boolean nativeMediaStartFd(int fd, long size, Surface surface);
    private static native void nativeMediaStop();
    private static native void nativeMediaSetPaused(boolean paused);
    private static native void nativeMediaSeekMs(long ms);
    private static native long nativeMediaPositionMs();
    private static native long nativeMediaDurationMs();
    private static native long nativeMediaFramesRendered();
    private static native long nativeMediaFramesDropped();
    private static native boolean nativeMediaIsPlaying();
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
    private int themeMode = 1; // 0=Light, 1=Dark, 2=OLED
    private int activeTab = 0; // 0=Player, 1=Library, 2=Playlists, 3=Settings
    private boolean paused = false;
    private boolean seeking = false;
    private boolean subtitlesEnabled = true;
    private Surface activeSurface = null;
    private ParcelFileDescriptor activePfd = null;
    private Uri pendingUri = null;
    private String currentUri = null;
    private final List<SubtitleCue> cues = new ArrayList<>();

    private LinearLayout root;
    private FrameLayout contentHost;
    private LinearLayout playerPage;
    private ScrollView libraryPage;
    private ScrollView playlistsPage;
    private ScrollView settingsPage;
    private LinearLayout libraryList;
    private LinearLayout playlistsList;
    private LinearLayout navBar;

    private SurfaceView surfaceView;
    private TextView subtitleOverlay;
    private TextView titleView;
    private TextView mediaTitleView;
    private TextView timeCurrentView;
    private TextView timeTotalView;
    private TextView volLabel;
    private TextView statsView;
    private TextView themeLabel;
    private TextView subToggleLabel;
    private SeekBar seekBar;
    private SeekBar volBar;
    private ImageButton playPauseBtn;
    private ImageButton[] navButtons = new ImageButton[4];
    private TextView[] navLabels = new TextView[4];
    private LinearLayout controlCard;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable uiTick = new Runnable() {
        @Override
        public void run() {
            long pos = nativeMediaPositionMs();
            long dur = nativeMediaDurationMs();
            long rendered = nativeMediaFramesRendered();
            long dropped = nativeMediaFramesDropped();
            timeCurrentView.setText(formatMs(pos));
            timeTotalView.setText(formatMs(dur));
            statsView.setText("Rendered: " + rendered + " · Dropped: " + dropped
                    + " · Cues loaded: " + cues.size());
            if (dur > 0 && !seeking) {
                seekBar.setProgress((int) Math.min(1000L, (pos * 1000L) / dur));
            }
            updateSubtitleOverlay(pos);
            handler.postDelayed(this, 180);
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

        // Top app bar
        LinearLayout topBar = new LinearLayout(this);
        topBar.setOrientation(LinearLayout.HORIZONTAL);
        topBar.setGravity(Gravity.CENTER_VERTICAL);
        topBar.setPadding(dp(20), dp(42), dp(20), dp(12));

        titleView = new TextView(this);
        titleView.setText("blood-vlc");
        titleView.setTextSize(22);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        topBar.addView(titleView, tp);
        root.addView(topBar);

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
        playerPage.setPadding(dp(16), dp(4), dp(16), dp(12));

        FrameLayout viewport = new FrameLayout(this);
        viewport.setBackgroundColor(Color.BLACK);
        surfaceView = new SurfaceView(this);
        viewport.addView(surfaceView, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        surfaceView.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override public void surfaceCreated(SurfaceHolder h) {
                activeSurface = h.getSurface();
                if (pendingUri != null) {
                    Uri u = pendingUri;
                    pendingUri = null;
                    playUri(u);
                }
            }
            @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int ht) { activeSurface = h.getSurface(); }
            @Override public void surfaceDestroyed(SurfaceHolder h) { activeSurface = null; }
        });

        subtitleOverlay = new TextView(this);
        subtitleOverlay.setTextColor(Color.WHITE);
        subtitleOverlay.setTextSize(15);
        subtitleOverlay.setGravity(Gravity.CENTER);
        subtitleOverlay.setPadding(dp(12), dp(6), dp(12), dp(6));
        GradientDrawable subBg = new GradientDrawable();
        subBg.setColor(0xB8000000);
        subBg.setCornerRadius(dp(8));
        subtitleOverlay.setBackground(subBg);
        subtitleOverlay.setVisibility(View.GONE);
        FrameLayout.LayoutParams subLp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        subLp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        subLp.bottomMargin = dp(14);
        subLp.leftMargin = dp(16);
        subLp.rightMargin = dp(16);
        viewport.addView(subtitleOverlay, subLp);

        playerPage.addView(viewport, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        controlCard = new LinearLayout(this);
        controlCard.setOrientation(LinearLayout.VERTICAL);
        controlCard.setPadding(dp(18), dp(16), dp(18), dp(16));
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        cardLp.topMargin = dp(14);

        mediaTitleView = new TextView(this);
        mediaTitleView.setText("No media selected");
        mediaTitleView.setTextSize(15);
        mediaTitleView.setTypeface(Typeface.DEFAULT_BOLD);
        mediaTitleView.setSingleLine(true);
        controlCard.addView(mediaTitleView);

        seekBar = new SeekBar(this);
        seekBar.setMax(1000);
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        sblp.topMargin = dp(10);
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
        timeCurrentView.setTextSize(12);
        timeTotalView = new TextView(this);
        timeTotalView.setText("00:00");
        timeTotalView.setTextSize(12);
        timeTotalView.setGravity(Gravity.END);
        times.addView(timeCurrentView, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        times.addView(timeTotalView, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        controlCard.addView(times);

        // Centered transport controls
        LinearLayout transport = new LinearLayout(this);
        transport.setOrientation(LinearLayout.HORIZONTAL);
        transport.setGravity(Gravity.CENTER);
        transport.setPadding(0, dp(12), 0, dp(10));

        ImageButton openBtn = makeRoundIconBtn(LucideIcons.FOLDER, 44, false, v -> openMediaPicker());
        ImageButton rewBtn = makeRoundIconBtn(LucideIcons.REWIND, 44, false, v -> {
            long p = Math.max(0L, nativeMediaPositionMs() - 10_000L);
            nativeMediaSeekMs(p);
        });
        playPauseBtn = makeRoundIconBtn(LucideIcons.PAUSE, 58, true, v -> {
            paused = !paused;
            nativeMediaSetPaused(paused);
            updatePlayPauseIcon();
        });
        ImageButton fwdBtn = makeRoundIconBtn(LucideIcons.FORWARD, 44, false, v -> {
            long dur = nativeMediaDurationMs();
            long target = nativeMediaPositionMs() + 10_000L;
            if (dur > 0 && target > dur) target = dur;
            nativeMediaSeekMs(target);
        });
        ImageButton subBtn = makeRoundIconBtn(LucideIcons.SUBTITLE, 44, false, v -> openSubtitlePicker());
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
        ImageButton stopMini = makeRoundIconBtn(LucideIcons.STOP, 36, false, v -> {
            if (currentUri != null) mediaDb.saveResume(currentUri, nativeMediaPositionMs());
            nativeMediaStop();
            paused = false;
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
        volLabel.setTextSize(12);
        volLabel.setMinimumWidth(dp(44));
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

    private void buildLibraryPage() {
        libraryPage = new ScrollView(this);
        libraryList = new LinearLayout(this);
        libraryList.setOrientation(LinearLayout.VERTICAL);
        libraryList.setPadding(dp(16), dp(8), dp(16), dp(16));
        libraryPage.addView(libraryList);
        contentHost.addView(libraryPage);
    }

    private void buildPlaylistsPage() {
        playlistsPage = new ScrollView(this);
        playlistsList = new LinearLayout(this);
        playlistsList.setOrientation(LinearLayout.VERTICAL);
        playlistsList.setPadding(dp(16), dp(8), dp(16), dp(16));
        playlistsPage.addView(playlistsList);
        contentHost.addView(playlistsPage);
    }

    private void buildSettingsPage() {
        settingsPage = new ScrollView(this);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(16), dp(8), dp(16), dp(24));

        themeLabel = makeSettingsRow(body, "Theme", "Dark (blooding_core)", v -> {
            themeMode = (themeMode + 1) % 3;
            applyTheme();
            refreshLibraryUi();
            refreshPlaylistsUi();
        });

        subToggleLabel = makeSettingsRow(body, "Subtitles", "Enabled (SRT / WebVTT)", v -> {
            subtitlesEnabled = !subtitlesEnabled;
            subToggleLabel.setText(subtitlesEnabled ? "Enabled (SRT / WebVTT)" : "Disabled");
            if (!subtitlesEnabled) subtitleOverlay.setVisibility(View.GONE);
        });

        makeSettingsRow(body, "Load subtitle file", "Pick .srt or .vtt", v -> openSubtitlePicker());

        statsView = makeSettingsRow(body, "Playback stats", "Rendered: 0 · Dropped: 0 · Cues: 0", null);

        makeSettingsRow(body, "About blood-vlc",
                "Inspired by VLC media player (videolan.org/vlc). Independent Blood 0.0.28 project.", null);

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
        bg.setCornerRadius(dp(14));
        row.setBackground(bg);

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(15);
        t.setTypeface(Typeface.DEFAULT_BOLD);
        t.setTextColor(0xFF000000 | nativePaletteText(themeMode));
        row.addView(t);

        TextView s = new TextView(this);
        s.setText(sub);
        s.setTextSize(12);
        s.setTextColor(0xFF9E9EA8);
        s.setPadding(0, dp(3), 0, 0);
        row.addView(s);

        if (click != null) row.setOnClickListener(click);
        parent.addView(row, lp);
        return s;
    }

    private void buildNavBar() {
        navBar = new LinearLayout(this);
        navBar.setOrientation(LinearLayout.HORIZONTAL);
        navBar.setPadding(dp(8), dp(8), dp(8), dp(18));
        String[] labels = {"Player", "Library", "Playlists", "Settings"};
        int[] icons = {LucideIcons.PLAY, LucideIcons.FILM, LucideIcons.LIST, LucideIcons.SETTINGS};
        for (int i = 0; i < 4; i++) {
            final int tabIdx = i;
            LinearLayout item = new LinearLayout(this);
            item.setOrientation(LinearLayout.VERTICAL);
            item.setGravity(Gravity.CENTER);
            ImageButton ib = new ImageButton(this);
            ib.setBackgroundColor(Color.TRANSPARENT);
            ib.setImageDrawable(LucideIcons.create(icons[i], Color.GRAY, dp(22)));
            ib.setPadding(dp(6), dp(6), dp(6), dp(2));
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
        lp.leftMargin = dp(6);
        lp.rightMargin = dp(6);
        b.setLayoutParams(lp);
        b.setTag(primary ? "primary" : "secondary");
        b.setImageDrawable(LucideIcons.create(iconKind, primary ? Color.WHITE : 0xFFE5E5EA, dp(primary ? 24 : 20)));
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
        int text = 0xFF000000 | nativePaletteText(themeMode);
        List<MediaDb.Entry> entries = mediaDb.listAll();
        if (entries.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("No media indexed yet. Open a file from Player to save it here.");
            empty.setTextColor(0xFF9E9EA8);
            empty.setTextSize(13);
            empty.setPadding(dp(8), dp(24), dp(8), dp(8));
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
            s.setTextColor(0xFF9E9EA8);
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
        int text = 0xFF000000 | nativePaletteText(themeMode);
        for (String name : mediaDb.listPlaylists()) {
            TextView tv = new TextView(this);
            tv.setText(name);
            tv.setTextColor(text);
            tv.setTextSize(15);
            tv.setTypeface(Typeface.DEFAULT_BOLD);
            tv.setPadding(dp(16), dp(16), dp(16), dp(16));
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(surface);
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
        int accent = 0xFF000000 | nativePaletteAccent(themeMode);
        int text = 0xFF000000 | nativePaletteText(themeMode);

        root.setBackgroundColor(bg);
        navBar.setBackgroundColor(surface);
        titleView.setTextColor(accent);
        mediaTitleView.setTextColor(text);
        volLabel.setTextColor(text);
        timeCurrentView.setTextColor(0xFF9E9EA8);
        timeTotalView.setTextColor(0xFF9E9EA8);

        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(surface);
        cardBg.setCornerRadius(dp(18));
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

        if (themeLabel != null) {
            themeLabel.setText((themeMode == 0 ? "Light" : (themeMode == 1 ? "Dark" : "OLED")) + " (blooding_core)");
        }
        applyNavColors();
    }

    private void applyNavColors() {
        int accent = 0xFF000000 | nativePaletteAccent(themeMode);
        int muted = 0xFF8E8E98;
        int[] icons = {LucideIcons.PLAY, LucideIcons.FILM, LucideIcons.LIST, LucideIcons.SETTINGS};
        for (int i = 0; i < 4; i++) {
            int c = (i == activeTab) ? accent : muted;
            navButtons[i].setImageDrawable(LucideIcons.create(icons[i], c, dp(22)));
            navLabels[i].setTextColor(c);
        }
    }

    private void updatePlayPauseIcon() {
        playPauseBtn.setImageDrawable(LucideIcons.create(
                paused ? LucideIcons.PLAY : LucideIcons.PAUSE, Color.WHITE, dp(24)));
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
        if (subPath != null && !subPath.isEmpty()) {
            loadSubtitleFile(Uri.fromFile(new File(subPath)));
        }
        if (Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
            Uri uri = intent.getData();
            if (activeSurface != null) playUri(uri);
            else pendingUri = uri;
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
        if (req == REQ_OPEN_MEDIA) playUri(data.getData());
        if (req == REQ_OPEN_SUB) loadSubtitleFile(data.getData());
    }

    private void playUri(Uri uri) {
        try {
            if (currentUri != null) mediaDb.saveResume(currentUri, nativeMediaPositionMs());
            nativeMediaStop();
            if (activePfd != null) {
                try { activePfd.close(); } catch (Exception ignored) { }
            }
            if ("file".equals(uri.getScheme())) {
                activePfd = ParcelFileDescriptor.open(new File(uri.getPath()), ParcelFileDescriptor.MODE_READ_ONLY);
            } else {
                activePfd = getContentResolver().openFileDescriptor(uri, "r");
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
                mediaDb.upsert(currentUri, name, 2, 0, Math.max(0L, size));
            }
        } catch (Exception e) {
            mediaTitleView.setText("Error: " + e.getMessage());
            Log.e(TAG, "playUri failed", e);
        }
    }

    private void loadSubtitleFile(Uri uri) {
        cues.clear();
        try {
            InputStream in = "file".equals(uri.getScheme())
                    ? new FileInputStream(new File(uri.getPath()))
                    : getContentResolver().openInputStream(uri);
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
        // Supports SRT (00:00:01,500) and WebVTT (00:00:01.500 or 00:01.500)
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
