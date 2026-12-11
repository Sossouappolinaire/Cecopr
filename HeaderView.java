package com.decompiler.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.widget.LinearLayout;

/** En-tête dégradé décoré (cercles, points, symbole de code). */
public class HeaderView extends LinearLayout {

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path clip = new Path();
    private final float radius;
    private final float d;

    public HeaderView(Context c, float radiusPx) {
        super(c);
        radius = radiusPx;
        d = c.getResources().getDisplayMetrics().density;
        setOrientation(VERTICAL);
        setWillNotDraw(false);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF1E3A8A, 0xFF0E7490, 0xFF0EA5A4});
        g.setCornerRadii(new float[]{0, 0, 0, 0, radiusPx, radiusPx, radiusPx, radiusPx});
        setBackground(g);
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        clip.reset();
        clip.addRoundRect(new RectF(0, 0, w, h),
                new float[]{0, 0, 0, 0, radius, radius, radius, radius}, Path.Direction.CW);
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth(), h = getHeight();
        c.save();
        c.clipPath(clip);

        p.setStyle(Paint.Style.FILL);
        p.setColor(0x22FFFFFF);
        c.drawCircle(w * 0.92f, h * 0.15f, h * 0.62f, p);
        p.setColor(0x16FFFFFF);
        c.drawCircle(w * 0.70f, h * 1.05f, h * 0.48f, p);
        p.setColor(0x12FFFFFF);
        c.drawCircle(w * 0.02f, h * 0.95f, h * 0.5f, p);

        // symbole de code en filigrane
        p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
        p.setTextAlign(Paint.Align.RIGHT);
        p.setTextSize(h * 0.75f);
        p.setColor(0x20FFFFFF);
        c.save();
        c.rotate(-8, w, h);
        c.drawText("</>", w + 10 * d, h * 0.82f, p);
        c.restore();

        // petits points décoratifs
        p.setColor(0x44FFFFFF);
        for (int r = 0; r < 4; r++) {
            for (int col = 0; col < 6; col++) {
                c.drawCircle(w - 26 * d - col * 12 * d, 14 * d + r * 12 * d, 1.6f * d, p);
            }
        }
        c.restore();
    }
}
