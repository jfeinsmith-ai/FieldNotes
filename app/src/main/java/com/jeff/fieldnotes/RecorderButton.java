package com.jeff.fieldnotes;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * The recorder's round controls, drawn with the usual symbols: a red button with a white microphone to start,
 * a white button with two black bars to pause, a red dot in a white ring to continue, and a black square to stop.
 * Each has a spoken label for TalkBack.
 */
@android.annotation.SuppressLint("ViewConstructor")
final class RecorderButton extends View {
    enum Kind {
        RECORD("Start recording"), PAUSE("Pause recording"), RESUME("Continue recording"), STOP("Stop and save");

        final String description;

        Kind(String description) {
            this.description = description;
        }
    }

    static final int RECORD_RED = 0xffe0362c;
    private static final int WHITE = 0xffffffff;
    private static final int BLACK = 0xff111111;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();
    private Kind kind;

    RecorderButton(Context context, Kind kind, Runnable click) {
        super(context);
        setClickable(true);
        setFocusable(true);
        setOnClickListener(view -> click.run());
        setOutlineProvider(new ViewOutlineProvider() {
            @Override public void getOutline(View view, Outline outline) {
                if (RecorderButton.this.kind == Kind.STOP) {
                    outline.setEmpty();
                    return;
                }
                int size = Math.min(view.getWidth(), view.getHeight());
                int left = (view.getWidth() - size) / 2;
                int top = (view.getHeight() - size) / 2;
                outline.setOval(left, top, left + size, top + size);
            }
        });
        setKind(kind);
    }

    Kind kind() {
        return kind;
    }

    void setKind(Kind next) {
        if (next == kind) return;
        kind = next;
        setContentDescription(next.description);
        float density = getResources().getDisplayMetrics().density;
        setElevation(next == Kind.STOP ? 0 : 6 * density);
        invalidateOutline();
        invalidate();
    }

    @Override public void onInitializeAccessibilityNodeInfo(AccessibilityNodeInfo info) {
        super.onInitializeAccessibilityNodeInfo(info);
        info.setClassName(android.widget.Button.class.getName());
    }

    @Override public void setEnabled(boolean enabled) {
        super.setEnabled(enabled);
        setAlpha(enabled ? 1f : 0.4f);
    }

    @Override public void setPressed(boolean pressed) {
        super.setPressed(pressed);
        setScaleX(pressed ? 0.93f : 1f);
        setScaleY(pressed ? 0.93f : 1f);
    }

    @Override protected void onDraw(Canvas canvas) {
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float radius = Math.min(getWidth(), getHeight()) / 2f;
        paint.setStyle(Paint.Style.FILL);
        switch (kind) {
            case RECORD:
                paint.setColor(RECORD_RED);
                canvas.drawCircle(cx, cy, radius, paint);
                drawMicrophone(canvas, cx, cy, radius * 0.36f);
                break;
            case PAUSE: {
                paint.setColor(WHITE);
                canvas.drawCircle(cx, cy, radius, paint);
                paint.setColor(BLACK);
                float half = radius * 0.22f;
                float bar = radius * 0.12f;
                float gap = radius * 0.07f;
                rect.set(cx - gap - bar, cy - half, cx - gap, cy + half);
                canvas.drawRoundRect(rect, bar * 0.3f, bar * 0.3f, paint);
                rect.set(cx + gap, cy - half, cx + gap + bar, cy + half);
                canvas.drawRoundRect(rect, bar * 0.3f, bar * 0.3f, paint);
                break;
            }
            case RESUME:
                paint.setColor(WHITE);
                canvas.drawCircle(cx, cy, radius, paint);
                paint.setColor(RECORD_RED);
                canvas.drawCircle(cx, cy, radius * 0.78f, paint);
                break;
            case STOP: {
                paint.setColor(BLACK);
                float half = radius * 0.27f;
                rect.set(cx - half, cy - half, cx + half, cy + half);
                canvas.drawRoundRect(rect, half * 0.2f, half * 0.2f, paint);
                break;
            }
            default:
                break;
        }
    }

    /** A white microphone: capsule head, U-shaped holder, stem and base, about 2h tall. */
    private void drawMicrophone(Canvas canvas, float cx, float cy, float h) {
        paint.setColor(WHITE);
        paint.setStyle(Paint.Style.FILL);
        float headHalfWidth = h * 0.30f;
        rect.set(cx - headHalfWidth, cy - h * 0.95f, cx + headHalfWidth, cy + h * 0.15f);
        canvas.drawRoundRect(rect, headHalfWidth, headHalfWidth, paint);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(Math.max(2f, h * 0.12f));
        paint.setStrokeCap(Paint.Cap.ROUND);
        float holderHalfWidth = h * 0.52f;
        float holderCentre = cy - h * 0.05f;
        rect.set(cx - holderHalfWidth, holderCentre - holderHalfWidth, cx + holderHalfWidth,
            holderCentre + holderHalfWidth);
        path.reset();
        path.addArc(rect, 0, 180);
        canvas.drawPath(path, paint);
        float base = cy + h * 0.85f;
        canvas.drawLine(cx, holderCentre + holderHalfWidth, cx, base, paint);
        canvas.drawLine(cx - h * 0.30f, base, cx + h * 0.30f, base, paint);
        paint.setStyle(Paint.Style.FILL);
        paint.setStrokeCap(Paint.Cap.BUTT);
    }
}
