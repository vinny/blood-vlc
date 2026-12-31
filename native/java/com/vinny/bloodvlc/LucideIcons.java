package com.vinny.bloodvlc;

import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;

/**
 * Crisp DPI-independent vector icons matching the embedded blood_iconify Lucide subset.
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

    private LucideIcons() { }

    public static Drawable create(int kind, int color, int sizePx) {
        return new IconDrawable(kind, color, sizePx);
    }

    private static final class IconDrawable extends Drawable {
        private final int kind;
        private final int sizePx;
        private final Paint stroke = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);

        IconDrawable(int kind, int color, int sizePx) {
            this.kind = kind;
            this.sizePx = sizePx;
            stroke.setStyle(Paint.Style.STROKE);
            stroke.setStrokeWidth(2.1f);
            stroke.setStrokeCap(Paint.Cap.ROUND);
            stroke.setStrokeJoin(Paint.Join.ROUND);
            stroke.setColor(color);
            fill.setStyle(Paint.Style.FILL);
            fill.setColor(color);
        }

        @Override public int getIntrinsicWidth() { return sizePx; }
        @Override public int getIntrinsicHeight() { return sizePx; }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            float s = Math.min(b.width(), b.height()) / 24f;
            canvas.save();
            canvas.translate(b.left + (b.width() - 24f * s) / 2f, b.top + (b.height() - 24f * s) / 2f);
            canvas.scale(s, s);
            switch (kind) {
                case PLAY: {
                    Path p = new Path();
                    p.moveTo(7f, 4.5f); p.lineTo(19f, 12f); p.lineTo(7f, 19.5f); p.close();
                    canvas.drawPath(p, fill);
                    break;
                }
                case PAUSE:
                    canvas.drawRoundRect(new RectF(6f, 4.5f, 10f, 19.5f), 1.2f, 1.2f, fill);
                    canvas.drawRoundRect(new RectF(14f, 4.5f, 18f, 19.5f), 1.2f, 1.2f, fill);
                    break;
                case STOP:
                    canvas.drawRoundRect(new RectF(5.5f, 5.5f, 18.5f, 18.5f), 2f, 2f, fill);
                    break;
                case FOLDER: {
                    Path p = new Path();
                    p.moveTo(3f, 7f); p.lineTo(3f, 18.5f);
                    p.lineTo(21f, 18.5f); p.lineTo(21f, 8.5f);
                    p.lineTo(12f, 8.5f); p.lineTo(10f, 6f); p.lineTo(4f, 6f); p.close();
                    canvas.drawPath(p, stroke);
                    break;
                }
                case SUBTITLE:
                    canvas.drawRoundRect(new RectF(3f, 5f, 21f, 19f), 2.5f, 2.5f, stroke);
                    canvas.drawLine(7f, 11f, 11f, 11f, stroke);
                    canvas.drawLine(13.5f, 11f, 17f, 11f, stroke);
                    canvas.drawLine(7f, 15f, 15f, 15f, stroke);
                    break;
                case VOLUME: {
                    Path p = new Path();
                    p.moveTo(4f, 9.5f); p.lineTo(8f, 9.5f); p.lineTo(13f, 5.5f);
                    p.lineTo(13f, 18.5f); p.lineTo(8f, 14.5f); p.lineTo(4f, 14.5f); p.close();
                    canvas.drawPath(p, stroke);
                    canvas.drawArc(new RectF(14f, 9f, 18f, 15f), -60f, 120f, false, stroke);
                    canvas.drawArc(new RectF(14f, 6f, 21f, 18f), -60f, 120f, false, stroke);
                    break;
                }
                case REWIND: {
                    Path p = new Path();
                    p.moveTo(11f, 6f); p.lineTo(5f, 12f); p.lineTo(11f, 18f);
                    p.moveTo(19f, 6f); p.lineTo(13f, 12f); p.lineTo(19f, 18f);
                    canvas.drawPath(p, stroke);
                    break;
                }
                case FORWARD: {
                    Path p = new Path();
                    p.moveTo(13f, 6f); p.lineTo(19f, 12f); p.lineTo(13f, 18f);
                    p.moveTo(5f, 6f); p.lineTo(11f, 12f); p.lineTo(5f, 18f);
                    canvas.drawPath(p, stroke);
                    break;
                }
                case FILM:
                    canvas.drawRoundRect(new RectF(3f, 4f, 21f, 20f), 2.5f, 2.5f, stroke);
                    canvas.drawLine(7f, 4f, 7f, 20f, stroke);
                    canvas.drawLine(17f, 4f, 17f, 20f, stroke);
                    canvas.drawLine(3f, 12f, 21f, 12f, stroke);
                    break;
                case LIST:
                    canvas.drawLine(4f, 7f, 20f, 7f, stroke);
                    canvas.drawLine(4f, 12f, 20f, 12f, stroke);
                    canvas.drawLine(4f, 17f, 16f, 17f, stroke);
                    break;
                case SETTINGS:
                    canvas.drawCircle(12f, 12f, 3.2f, stroke);
                    canvas.drawCircle(12f, 12f, 7.5f, stroke);
                    break;
                case MAXIMIZE: {
                    Path p = new Path();
                    p.moveTo(4f, 9f); p.lineTo(4f, 4f); p.lineTo(9f, 4f);
                    p.moveTo(15f, 4f); p.lineTo(20f, 4f); p.lineTo(20f, 9f);
                    p.moveTo(20f, 15f); p.lineTo(20f, 20f); p.lineTo(15f, 20f);
                    p.moveTo(9f, 20f); p.lineTo(4f, 20f); p.lineTo(4f, 15f);
                    canvas.drawPath(p, stroke);
                    break;
                }
            }
            canvas.restore();
        }

        @Override public void setAlpha(int alpha) { stroke.setAlpha(alpha); fill.setAlpha(alpha); }
        @Override public void setColorFilter(ColorFilter cf) { stroke.setColorFilter(cf); fill.setColorFilter(cf); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
