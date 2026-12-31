package com.vinny.bloodvlc;

import android.graphics.Bitmap;
import android.graphics.PorterDuff;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.content.res.Resources;
import java.util.HashMap;
import java.util.Map;

/**
 * Loads Lucide icons rasterized directly in pure Blood via blood_iconify + pkg/svg.
 * Single source of truth: no duplicated vector paths in Java.
 */
public final class LucideIcons {
    public static final int PLAY = 0;
    public static final int PAUSE = 1;
    public static final int STOP = 2;
    public static final int FOLDER = 3;
    public static final int SUBTITLE = 4;
    public static final int VOLUME = 5;
    public static final int REWIND = 6;
    public static final int FORWARD = 7;
    public static final int FILM = 8;
    public static final int LIST = 9;
    public static final int SETTINGS = 10;
    public static final int MAXIMIZE = 11;

    private static final int RASTER_SIZE = 64;
    private static final Map<Integer, Bitmap> CACHE = new HashMap<>();

    private LucideIcons() { }

    public static Drawable create(int kind, int color, int sizePx) {
        Bitmap bmp = CACHE.get(kind);
        if (bmp == null) {
            int[] argb = BloodVlcActivity.nativeRasterIcon(kind, RASTER_SIZE);
            if (argb != null && argb.length == RASTER_SIZE * RASTER_SIZE) {
                bmp = Bitmap.createBitmap(argb, RASTER_SIZE, RASTER_SIZE, Bitmap.Config.ARGB_8888);
                CACHE.put(kind, bmp);
            }
        }
        BitmapDrawable d = new BitmapDrawable(Resources.getSystem(), bmp);
        d.setBounds(0, 0, sizePx, sizePx);
        d.setColorFilter(color, PorterDuff.Mode.SRC_IN);
        d.setFilterBitmap(true);
        return d;
    }
}
