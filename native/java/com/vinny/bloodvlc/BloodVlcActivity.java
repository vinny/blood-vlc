package com.vinny.bloodvlc;

import android.app.Activity;
import android.content.Intent;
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
import android.view.Gravity;
import android.view.Surface;
import android.view.SurfaceHolder;
import android.view.SurfaceView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.Locale;

/**
 * blood-vlc Android Activity backed by Blood 0.0.28, AAudio, and AMediaCodec.
 */
public class BloodVlcActivity extends Activity {
    private static final int REQ_OPEN_MEDIA = 1001;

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

    private int themeMode = 1; // 0=Light, 1=Dark, 2=OLED
    private boolean paused = false;
    private boolean seeking = false;
    private Surface activeSurface = null;
    private ParcelFileDescriptor activePfd = null;
    private Uri pendingUri = null;

    private LinearLayout root;
    private LinearLayout card;
    private TextView titleView;
    private TextView statusView;
    private TextView statsView;
    private TextView timeView;
    private TextView volLabel;
    private TextView creditView;
    private SurfaceView surfaceView;
    private SeekBar seekBar;
    private SeekBar volBar;
    private Button openBtn;
    private Button playPauseBtn;
    private Button stopBtn;
    private Button themeBtn;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable uiTick = new Runnable() {
        @Override
        public void run() {
            long pos = nativeMediaPositionMs();
            long dur = nativeMediaDurationMs();
            long rendered = nativeMediaFramesRendered();
            long dropped = nativeMediaFramesDropped();
            timeView.setText(formatMs(pos) + " / " + formatMs(dur));
            statsView.setText("Frames: " + rendered + " rendered · " + dropped + " dropped");
            if (dur > 0 && !seeking) {
                seekBar.setProgress((int) Math.min(1000L, (pos * 1000L) / dur));
            }
            handler.postDelayed(this, 250);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(36, 56, 36, 36);

        titleView = new TextView(this);
        titleView.setText("blood-vlc");
        titleView.setTextSize(26);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(titleView);

        TextView subtitle = new TextView(this);
        subtitle.setText("Blood 0.0.28 · AAudio · AMediaCodec · ARM64");
        subtitle.setTextSize(12);
        subtitle.setTextColor(0xFF9E9EA8);
        subtitle.setPadding(0, 4, 0, 20);
        root.addView(subtitle);

        surfaceView = new SurfaceView(this);
        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 520);
        sp.setMargins(0, 0, 0, 24);
        surfaceView.setLayoutParams(sp);
        surfaceView.getHolder().addCallback(new SurfaceHolder.Callback() {
            @Override
            public void surfaceCreated(SurfaceHolder holder) {
                activeSurface = holder.getSurface();
                if (pendingUri != null) {
                    Uri u = pendingUri;
                    pendingUri = null;
                    playUri(u);
                }
            }

            @Override
            public void surfaceChanged(SurfaceHolder holder, int format, int width, int height) {
                activeSurface = holder.getSurface();
            }

            @Override
            public void surfaceDestroyed(SurfaceHolder holder) {
                activeSurface = null;
            }
        });
        root.addView(surfaceView);

        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(28, 28, 28, 28);

        statusView = new TextView(this);
        statusView.setText("Ready · Volume " + nativeDefaultVolume() + "%");
        statusView.setTextSize(16);
        statusView.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(statusView);

        statsView = new TextView(this);
        statsView.setText("Core check — FLAC=" + kindLabel(nativeProbeKind(1))
                + " · MP4=" + kindLabel(nativeProbeKind(3))
                + " · MKV=" + kindLabel(nativeProbeKind(4)));
        statsView.setTextSize(12);
        statsView.setTextColor(0xFF9E9EA8);
        statsView.setPadding(0, 6, 0, 16);
        card.addView(statsView);

        seekBar = new SeekBar(this);
        seekBar.setMax(1000);
        seekBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) { }

            @Override
            public void onStartTrackingTouch(SeekBar bar) { seeking = true; }

            @Override
            public void onStopTrackingTouch(SeekBar bar) {
                seeking = false;
                long dur = nativeMediaDurationMs();
                if (dur > 0) {
                    nativeMediaSeekMs((dur * bar.getProgress()) / 1000L);
                }
            }
        });
        card.addView(seekBar);

        timeView = new TextView(this);
        timeView.setText("00:00 / 00:00");
        timeView.setTextSize(12);
        timeView.setTextColor(0xFF9E9EA8);
        timeView.setPadding(0, 4, 0, 16);
        card.addView(timeView);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.START);

        openBtn = makeButton("Open", v -> openMediaPicker());
        actions.addView(openBtn);

        playPauseBtn = makeButton("Pause", v -> {
            paused = !paused;
            nativeMediaSetPaused(paused);
            playPauseBtn.setText(paused ? "Play" : "Pause");
        });
        actions.addView(playPauseBtn);

        stopBtn = makeButton("Stop", v -> {
            nativeMediaStop();
            paused = false;
            playPauseBtn.setText("Pause");
            statusView.setText("Stopped");
        });
        actions.addView(stopBtn);

        themeBtn = makeButton("Theme", v -> {
            themeMode = (themeMode + 1) % 3;
            applyTheme();
        });
        actions.addView(themeBtn);
        card.addView(actions);

        volLabel = new TextView(this);
        volLabel.setText("Volume: " + nativeDefaultVolume() + "%");
        volLabel.setTextSize(12);
        volLabel.setPadding(0, 20, 0, 4);
        card.addView(volLabel);

        volBar = new SeekBar(this);
        volBar.setMax(200);
        volBar.setProgress(nativeDefaultVolume());
        volBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                nativeSetVolume(progress);
                volLabel.setText("Volume: " + progress + "%");
            }
            @Override public void onStartTrackingTouch(SeekBar bar) { }
            @Override public void onStopTrackingTouch(SeekBar bar) { }
        });
        card.addView(volBar);

        root.addView(card);

        creditView = new TextView(this);
        creditView.setText("Inspired by VLC media player (videolan.org/vlc)");
        creditView.setTextSize(11);
        creditView.setTextColor(0xFF8A8A94);
        creditView.setPadding(0, 24, 0, 0);
        root.addView(creditView);

        applyTheme();
        setContentView(root);
        handler.post(uiTick);
        handleViewIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        handleViewIntent(intent);
    }

    private void handleViewIntent(Intent intent) {
        if (intent != null && Intent.ACTION_VIEW.equals(intent.getAction()) && intent.getData() != null) {
            Uri uri = intent.getData();
            if (activeSurface != null) {
                playUri(uri);
            } else {
                pendingUri = uri;
            }
        }
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacks(uiTick);
        nativeMediaStop();
        if (activePfd != null) {
            try { activePfd.close(); } catch (Exception ignored) { }
            activePfd = null;
        }
        super.onDestroy();
    }

    private Button makeButton(String label, android.view.View.OnClickListener onClick) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMarginEnd(12);
        b.setLayoutParams(lp);
        b.setOnClickListener(onClick);
        return b;
    }

    private void applyTheme() {
        int bg = 0xFF000000 | nativePaletteBg(themeMode);
        int surface = 0xFF000000 | nativePaletteSurface(themeMode);
        int accent = 0xFF000000 | nativePaletteAccent(themeMode);
        int text = 0xFF000000 | nativePaletteText(themeMode);

        root.setBackgroundColor(bg);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(surface);
        cardBg.setCornerRadius(20f);
        card.setBackground(cardBg);

        titleView.setTextColor(accent);
        statusView.setTextColor(text);
        volLabel.setTextColor(text);
        openBtn.setBackgroundColor(accent);
        openBtn.setTextColor(Color.WHITE);
        playPauseBtn.setBackgroundColor(surface);
        playPauseBtn.setTextColor(text);
        stopBtn.setBackgroundColor(surface);
        stopBtn.setTextColor(text);
        themeBtn.setText(themeMode == 0 ? "Light" : (themeMode == 1 ? "Dark" : "OLED"));
        themeBtn.setBackgroundColor(surface);
        themeBtn.setTextColor(text);
    }

    private void openMediaPicker() {
        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"audio/*", "video/*"});
        startActivityForResult(intent, REQ_OPEN_MEDIA);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_OPEN_MEDIA && resultCode == RESULT_OK && data != null) {
            Uri uri = data.getData();
            if (uri != null) {
                playUri(uri);
            }
        }
    }

    private void playUri(Uri uri) {
        try {
            nativeMediaStop();
            if (activePfd != null) {
                try { activePfd.close(); } catch (Exception ignored) { }
            }
            if ("file".equals(uri.getScheme())) {
                activePfd = ParcelFileDescriptor.open(
                        new java.io.File(uri.getPath()), ParcelFileDescriptor.MODE_READ_ONLY);
            } else {
                activePfd = getContentResolver().openFileDescriptor(uri, "r");
            }
            if (activePfd == null) {
                statusView.setText("Failed to open file");
                return;
            }
            long size = activePfd.getStatSize();
            boolean ok = nativeMediaStartFd(activePfd.getFd(), size > 0 ? size : Long.MAX_VALUE, activeSurface);
            paused = false;
            playPauseBtn.setText("Pause");
            statusView.setText((ok ? "Playing: " : "Error: ") + queryDisplayName(uri));
        } catch (Exception e) {
            statusView.setText("Error: " + e.getMessage());
        }
    }

    private String queryDisplayName(Uri uri) {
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
        long min = totalSec / 60L;
        long sec = totalSec % 60L;
        return String.format(Locale.US, "%02d:%02d", min, sec);
    }

    private static String kindLabel(int code) {
        if (code == 1) return "Audio";
        if (code == 2) return "Video";
        return "Unknown";
    }
}
