package com.vinny.bloodvlc;

import android.app.Activity;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Minimal Android shell for blood-vlc backed by the Blood 0.0.28 arm64-v8a cdylib.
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

    private int themeMode = 1; // 0=Light, 1=Dark, 2=OLED
    private LinearLayout root;
    private LinearLayout card;
    private TextView titleView;
    private TextView statusView;
    private TextView metaView;
    private TextView creditView;
    private Button openBtn;
    private Button themeBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(48, 96, 48, 64);

        titleView = new TextView(this);
        titleView.setText("blood-vlc");
        titleView.setTextSize(30);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        root.addView(titleView);

        TextView subtitle = new TextView(this);
        subtitle.setText("Pure-Blood multimedia core · Android ARM64");
        subtitle.setTextSize(14);
        subtitle.setTextColor(0xFF9E9EA8);
        subtitle.setPadding(0, 8, 0, 40);
        root.addView(subtitle);

        card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(36, 36, 36, 36);

        statusView = new TextView(this);
        statusView.setText("Ready · Volume " + nativeDefaultVolume() + "%");
        statusView.setTextSize(18);
        statusView.setTypeface(Typeface.DEFAULT_BOLD);
        card.addView(statusView);

        metaView = new TextView(this);
        String probeInfo = "Core check — FLAC=" + kindLabel(nativeProbeKind(1))
                + " · MP4=" + kindLabel(nativeProbeKind(3))
                + " · MKV=" + kindLabel(nativeProbeKind(4));
        metaView.setText(probeInfo);
        metaView.setTextSize(13);
        metaView.setTextColor(0xFF9E9EA8);
        metaView.setPadding(0, 14, 0, 28);
        card.addView(metaView);

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.START);

        openBtn = new Button(this);
        openBtn.setText("Open Media");
        openBtn.setAllCaps(false);
        openBtn.setOnClickListener(v -> openMediaPicker());
        actions.addView(openBtn);

        themeBtn = new Button(this);
        themeBtn.setText("Theme");
        themeBtn.setAllCaps(false);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        tp.setMarginStart(24);
        themeBtn.setLayoutParams(tp);
        themeBtn.setOnClickListener(v -> {
            themeMode = (themeMode + 1) % 3;
            applyTheme();
        });
        actions.addView(themeBtn);

        card.addView(actions);
        root.addView(card);

        creditView = new TextView(this);
        creditView.setText("Inspired by VLC media player (videolan.org/vlc)");
        creditView.setTextSize(12);
        creditView.setTextColor(0xFF8A8A94);
        creditView.setPadding(0, 48, 0, 0);
        root.addView(creditView);

        applyTheme();
        setContentView(root);
    }

    private void applyTheme() {
        int bg = 0xFF000000 | nativePaletteBg(themeMode);
        int surface = 0xFF000000 | nativePaletteSurface(themeMode);
        int accent = 0xFF000000 | nativePaletteAccent(themeMode);
        int text = 0xFF000000 | nativePaletteText(themeMode);

        root.setBackgroundColor(bg);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setColor(surface);
        cardBg.setCornerRadius(24f);
        card.setBackground(cardBg);

        titleView.setTextColor(accent);
        statusView.setTextColor(text);
        openBtn.setBackgroundColor(accent);
        openBtn.setTextColor(Color.WHITE);
        themeBtn.setText(themeMode == 0 ? "Theme: Light" : (themeMode == 1 ? "Theme: Dark" : "Theme: OLED"));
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
                String name = queryDisplayName(uri);
                statusView.setText("Selected: " + name);
            }
        }
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    return c.getString(idx);
                }
            }
        } catch (Exception ignored) {
        }
        return uri.toString();
    }

    private static String kindLabel(int code) {
        if (code == 1) return "Audio";
        if (code == 2) return "Video";
        return "Unknown";
    }
}
