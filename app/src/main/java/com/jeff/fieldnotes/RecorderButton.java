package com.jeff.fieldnotes;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * A round recorder control drawn with the usual symbols: a red button with a white microphone to record, two
 * bars to pause, a triangle to continue, and a square to stop. Each has a spoken label for TalkBack.
 */
@android.annotation.SuppressLint("ViewConstructor")
final class RecorderButton extends View {
    enum Kind {
        RECORD("Start recording"), PAUSE("Pause recording"), RESUME("Continue recording"), STOP("Stop recording");

        final String description;

        Kind(String description) {
            this.description = description;
        }
    }

    static final int RECORD_RED = 0xffe5332a;
    private static final int RING = 0xffffffff;
    private static final int FACE = 0x33ffffff;
    private static final int SYMBOL = 0xffffffff;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private Kind kind;

    RecorderButton(Context context, Kind kind, Runnable click) {
        super(context);
        setClickable(true);
        setFocusable(true);
        setOnClickListener(view -> click.run());
        setKind(kind);
    }

    Kind kind() {
        return kind;
    }

    void setKind(Kind next) {
        if (next == kind) return;
        kind = next;
        setContentDescription(next.description);
        invalidate();
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(android.widget.Button.class.getName());
    }

    @Override public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        setAlpha(enabled ? 1f : 0.45f);
    }

    @Override public void setPressed(boolean pressed) {
        super.setPressed(pressed);
        setScaleX(pressed ? 0.94f : 1f);
        setScaleY(pressed ? 0.94f : 1f);
    }

    /** A white microphone: capsule head, U-shaped holder, stem and base, about 2h tall. */
    private void drawMicrophone(Canvas canvas, float cx, float cy, float h) {
        paint.setColor(SYMBOL);
        paint.setStyle(Paint.Style.FILL);
        float headHalfWidth = h * 0.30f;
        float headTop = cy - h * 0.95f;
        float headBottom = cy + h * 0.15f;
        rect.set(cx - headHalfWidth, headTop, cx + headHalfWidth, headBottom);
        canvas.drawRoundRect(rect, headHalfWidth, headHalfWidth, paint);

        float stroke = Math.max(2f, h * 0.12f);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(stroke);
        paint.setStrokeCap(Paint.Cap.ROUND);
        float holderHalfWidth = h * 0.52f;
        float holderCentre = cy - h * 0.05f;
        rect.set(cx - holderHalfWidth, holderCentre - holderHalfWidth, cx + holderHalfWidth,
            holderCentre + holderHalfWidth);
        canvas.drawArc(rect, 0, 180, false, paint);
        float holderBottom = holderCentre + holderHalfWidth;
        float base = cy + h * 0.85f;
        canvas.drawLine(cx, holderBottom, cx, base, paint);
        canvas.drawLine(cx - h * 0.30f, base, cx + h * 0.30f, base, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeCap(Paint.Cap.BUTT);
    }

    @Override protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float radius = Math.min(getWidth(), getHeight()) / 2f;
        float ring = Math.max(2f, radius * 0.08f);

        // Outer white ring, like a camera or voice-recorder shutter.
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(ring);
        paint.setColor(RING);
        canvas.drawCircle(cx, cy, radius - ring / 2f, paint);

        paint.setStyle(Paint.Style.FILL);
        if (kind == Kind.RECORD) {
            paint.setColor(RECORD_RED);
            canvas.drawCircle(cx, cy, radius * 0.78f, paint);
            drawMicrophone(canvas, cx, cy, radius * 0.46f);
            return;
        }
        paint.setColor(FACE);
        canvas.drawCircle(cx, cy, radius - ring * 1.5f, paint);
        paint.setColor(kind == Kind.STOP ? RECORD_RED : SYMBOL);
        float s = radius * 0.34f;
        switch (kind) {
            case PAUSE: {
                float bar = s * 0.62f;
                float gap = s * 0.42f;
                rect.set(cx - gap - bar, cy - s, cx - gap, cy + s);
                canvas.drawRoundRect(rect, bar * 0.2f, bar * 0.2f, paint);
                rect.set(cx + gap, cy - s, cx + gap + bar, cy + s);
                canvas.drawRoundRect(rect, bar * 0.2f, bar * 0.2f, paint);
                break;
            }
            case RESUME: {
                // Optically centred: a triangle's visual centre sits left of its bounding box centre.
                float shift = s * 0.18f;
                path.reset();
                path.moveTo(cx - s * 0.8f + shift, cy - s);
                path.lineTo(cx + s + shift, cy);
                path.lineTo(cx - s * 0.8f + shift, cy + s);
                path.close();
                canvas.drawPath(path, paint);
                break;
            }
            case STOP: {
                float half = s * 0.85f;
                rect.set(cx - half, cy - half, cx + half, cy + half);
                canvas.drawRoundRect(rect, half * 0.18f, half * 0.18f, paint);
                break;
            }
            default:
                break;
        }
    }
}
