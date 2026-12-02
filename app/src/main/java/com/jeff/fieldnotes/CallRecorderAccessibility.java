package com.jeff.fieldnotes;

import android.accessibilityservice.AccessibilityService;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Experimental call recording. Android mutes the microphone for ordinary apps during a call, but lets an
 * accessibility service use it while the service's own window is on screen. This service reads nothing from other
 * apps; it only shows a small floating Record button over everything, and that button drives the normal
 * microphone recording. With the call on speakerphone, both sides reach the microphone.
 */
public final class CallRecorderAccessibility extends AccessibilityService {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private WindowManager windows;
    private TextView button;
    private WindowManager.LayoutParams layout;
    private boolean stopping;

    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            update();
            handler.postDelayed(this, 500);
        }
    };

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        windows = getSystemService(WindowManager.class);
        button = new TextView(this);
        button.setTextColor(0xffffffff);
        button.setTextSize(15);
        int pad = dp(12);
        button.setPadding(pad, dp(8), pad, dp(8));
        layout = new WindowManager.LayoutParams(WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT);
        layout.gravity = Gravity.TOP | Gravity.END;
        layout.x = dp(8);
        layout.y = dp(160);
        button.setOnClickListener(view -> toggle());
        button.setOnTouchListener(new Drag());
        windows.addView(button, layout);
        handler.post(refresh);
    }

    private void toggle() {
        if (RecordingService.running) {
            stopping = true;
            startService(new Intent(this, RecordingService.class).setAction(RecordingService.STOP));
        } else {
            try {
                RecordingService.error = null;
                startForegroundService(new Intent(this, RecordingService.class)
                    .putExtra(RecordingService.EXTRA_SOURCE, RecordingSource.MICROPHONE.name()));
            } catch (RuntimeException e) {
                Toast.makeText(this, "Fieldnotes could not start recording.", Toast.LENGTH_LONG).show();
            }
        }
        update();
    }

    private void update() {
        if (button == null) return;
        boolean recording = RecordingService.running;
        if (!recording) stopping = false;
        long start = RecordingService.startedAt;
        String text;
        int color;
        if (stopping) {
            text = "Saving…";
            color = 0xff4d665a;
        } else if (recording) {
            long seconds = start == 0 ? 0 : (SystemClock.elapsedRealtime() - start) / 1000;
            text = (RecordingService.microphoneSilenced ? "■ Muted " : "■ Stop ")
                + String.format(java.util.Locale.US, "%d:%02d", seconds / 60, seconds % 60);
            color = RecordingService.microphoneSilenced ? 0xffc98a1c : 0xff9b322c;
        } else {
            text = "● Rec";
            color = 0xff17392e;
        }
        button.setText(text);
        GradientDrawable background = new GradientDrawable();
        background.setColor(color);
        background.setCornerRadius(dp(20));
        button.setBackground(background);
    }

    /** Tap toggles recording; drag moves the button out of the way. */
    private final class Drag implements android.view.View.OnTouchListener {
        private float downX, downY;
        private int startX, startY;
        private boolean moved;

        @Override public boolean onTouch(android.view.View view, MotionEvent event) {
            switch (event.getActionMasked()) {
                case MotionEvent.ACTION_DOWN:
                    downX = event.getRawX();
                    downY = event.getRawY();
                    startX = layout.x;
                    startY = layout.y;
                    moved = false;
                    return true;
                case MotionEvent.ACTION_MOVE:
                    float dx = event.getRawX() - downX, dy = event.getRawY() - downY;
                    if (Math.abs(dx) > dp(6) || Math.abs(dy) > dp(6)) moved = true;
                    if (moved) {
                        layout.x = startX - Math.round(dx);
                        layout.y = startY + Math.round(dy);
                        windows.updateViewLayout(button, layout);
                    }
                    return true;
                case MotionEvent.ACTION_UP:
                    if (!moved) view.performClick();
                    return true;
                default:
                    return false;
            }
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent event) {}

    @Override public void onInterrupt() {}

    @Override public void onDestroy() {
        handler.removeCallbacks(refresh);
        if (button != null && windows != null) {
            try {
                windows.removeView(button);
            } catch (RuntimeException ignored) {}
        }
        button = null;
        super.onDestroy();
    }
}
