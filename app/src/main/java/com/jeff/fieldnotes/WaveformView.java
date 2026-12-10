package com.jeff.fieldnotes;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;

/**
 * A scrolling red waveform: the newest sound sits at the centre line and older sound moves left. While paused,
 * a red line marks where the recording will continue.
 */
@android.annotation.SuppressLint("ViewConstructor")
final class WaveformView extends View {
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float spacing;
    private float[] levels = new float[0];
    private boolean paused;

    WaveformView(Context context) {
        super(context);
        float density = context.getResources().getDisplayMetrics().density;
        spacing = 4 * density;
        bar.setColor(RecorderButton.RECORD_RED);
        bar.setStrokeWidth(2 * density);
        bar.setStrokeCap(Paint.Cap.ROUND);
        dot.setColor(0xffc9a3a0);
        dot.setStrokeWidth(1.2f * density);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** Redraws from the shared level history. */
    void update(LevelHistory history, boolean pausedNow) {
        int wanted = Math.max(1, (int) (getWidth() / 2f / spacing) + 1);
        if (levels.length != wanted) levels = new float[wanted];
        int count = history.recent(levels);
        if (count < levels.length) {
            // Shift so the newest level is always at the end.
            System.arraycopy(levels, 0, levels, levels.length - count, count);
            java.util.Arrays.fill(levels, 0, levels.length - count, 0f);
        }
        paused = pausedNow;
        invalidate();
    }

    @Override protected void onDraw(Canvas canvas) {
        float centreX = getWidth() / 2f;
        float centreY = getHeight() / 2f;
        float maxHalf = getHeight() * 0.45f;
        // A dotted baseline across the whole width, like a tape that hasn't been recorded yet.
        for (float x = spacing / 2f; x < getWidth(); x += spacing * 1.5f) canvas.drawPoint(x, centreY, dot);
        for (int i = 0; i < levels.length; i++) {
            float x = centreX - (levels.length - 1 - i) * spacing;
            if (x < 0) continue;
            float half = Math.max(bar.getStrokeWidth() / 2f, levels[i] * maxHalf);
            if (levels[i] > 0.02f) canvas.drawLine(x, centreY - half, x, centreY + half, bar);
        }
        if (paused) {
            bar.setStrokeWidth(bar.getStrokeWidth() * 0.75f);
            canvas.drawLine(centreX, centreY - maxHalf, centreX, centreY + maxHalf, bar);
            bar.setStrokeWidth(bar.getStrokeWidth() / 0.75f);
        }
    }
}
