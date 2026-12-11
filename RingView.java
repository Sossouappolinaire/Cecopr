package com.decompiler.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.view.View;
import android.view.animation.LinearInterpolator;

/** Anneau de progression lumineux avec graduations. */
public class RingView extends View {

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint pct = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint sub = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private Shader sweep;
    private float shown = 0f, spin = 0f;
    private boolean indeterminate = true, error = false;
    private String label = "";
    private ValueAnimator spinner, smoother;

    public RingView(Context c) {
        super(c);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
        track.setStyle(Paint.Style.STROKE);
        track.setColor(0xFF1E2A44);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeCap(Paint.Cap.ROUND);
        glow.setStyle(Paint.Style.STROKE);
        glow.setStrokeCap(Paint.Cap.ROUND);
        tick.setStyle(Paint.Style.STROKE);
        tick.setStrokeCap(Paint.Cap.ROUND);
        pct.setColor(0xFFFFFFFF);
        pct.setTypeface(Typeface.DEFAULT_BOLD);
        pct.setTextAlign(Paint.Align.CENTER);
        sub.setColor(0xFF94A3B8);
        sub.setTextAlign(Paint.Align.CENTER);
    }

    public void setIndeterminate(boolean b) {
        indeterminate = b;
        if (b) {
            if (smoother != null) smoother.cancel();
            shown = 0f;
        }
        invalidate();
    }

    public void setProgress(float p) {
        indeterminate = false;
        final float t = Math.max(0f, Math.min(1f, p));
        if (smoother != null) smoother.cancel();
        smoother = ValueAnimator.ofFloat(shown, t);
        smoother.setDuration(350);
        smoother.addUpdateListener(a -> {
            shown = (float) a.getAnimatedValue();
            invalidate();
        });
        smoother.start();
    }

    public void setLabel(String s) {
        label = s == null ? "" : s;
        invalidate();
    }

    public void setError(boolean e) {
        error = e;
        invalidate();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        spinner = ValueAnimator.ofFloat(0f, 360f);
        spinner.setDuration(1100);
        spinner.setRepeatCount(ValueAnimator.INFINITE);
        spinner.setInterpolator(new LinearInterpolator());
        spinner.addUpdateListener(a -> {
            spin = (float) a.getAnimatedValue();
            if (indeterminate) invalidate();
        });
        spinner.start();
    }

    @Override
    protected void onDetachedFromWindow() {
        if (spinner != null) spinner.cancel();
        if (smoother != null) smoother.cancel();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        sweep = new SweepGradient(w / 2f, h / 2f,
                new int[]{0xFF6366F1, 0xFF22D3EE, 0xFF34D399, 0xFF6366F1},
                new float[]{0f, 0.5f, 0.9f, 1f});
        float s = Math.min(w, h);
        glow.setMaskFilter(new BlurMaskFilter(Math.max(2f, s * 0.05f), BlurMaskFilter.Blur.NORMAL));
    }

    @Override
    protected void onDraw(Canvas c) {
        float w = getWidth(), h = getHeight();
        float s = Math.min(w, h);
        float cx = w / 2f, cy = h / 2f;
        float stroke = s * 0.07f;
        float r = s / 2f - stroke * 1.8f;
        box.set(cx - r, cy - r, cx + r, cy + r);

        // graduations
        tick.setStrokeWidth(Math.max(2f, s * 0.012f));
        float t1 = r + stroke * 0.9f, t2 = r + stroke * 1.5f;
        for (int i = 0; i < 60; i++) {
            double a = Math.toRadians(i * 6 - 90);
            boolean lit;
            if (indeterminate) {
                float dd = (((i * 6f - spin) % 360f) + 360f) % 360f;
                lit = dd < 70f;
            } else {
                lit = i < shown * 60f;
            }
            tick.setColor(lit ? (error ? 0xFFF87171 : 0xFF22D3EE) : 0xFF2A3858);
            c.drawLine(cx + (float) Math.cos(a) * t1, cy + (float) Math.sin(a) * t1,
                    cx + (float) Math.cos(a) * t2, cy + (float) Math.sin(a) * t2, tick);
        }

        // piste
        track.setStrokeWidth(stroke);
        c.drawCircle(cx, cy, r, track);

        // arc lumineux
        arc.setStrokeWidth(stroke);
        glow.setStrokeWidth(stroke);
        if (error) {
            arc.setShader(null);
            arc.setColor(0xFFF87171);
            glow.setShader(null);
            glow.setColor(0xFFF87171);
        } else {
            arc.setShader(sweep);
            glow.setShader(sweep);
        }
        glow.setAlpha(150);

        float sw = indeterminate ? 110f : 360f * shown;
        c.save();
        c.rotate(-90, cx, cy);
        if (indeterminate) c.rotate(spin, cx, cy);
        if (sw > 0.5f) {
            c.drawArc(box, 0, sw, false, glow);
            c.drawArc(box, 0, sw, false, arc);
        }
        c.restore();

        // textes
        if (indeterminate) {
            sub.setTextSize(s * 0.085f);
            c.drawText(label, cx, cy + s * 0.03f, sub);
        } else {
            pct.setTextSize(s * 0.22f);
            c.drawText(Math.round(shown * 100f) + "%", cx, cy + s * 0.05f, pct);
            sub.setTextSize(s * 0.075f);
            c.drawText(label, cx, cy + s * 0.17f, sub);
        }
    }
}
