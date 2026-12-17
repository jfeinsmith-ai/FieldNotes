package com.jeff.fieldnotes;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.SystemClock;
import android.text.InputType;
import android.view.Gravity;
import android.view.View;
import android.view.WindowInsets;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;

public final class MainActivity extends Activity {
    private static final int PAPER = 0xfff4f6ef;
    private static final int SURFACE = 0xffffffff;
    private static final int INK = 0xff172c24;
    private static final int MUTED = 0xff4d665a;
    private static final int FOREST = 0xff17392e;
    private static final int MINT = 0xffdeebe0;
    private static final int BORDER = 0xffd6e2d8;
    private static final int RED = 0xff9b322c;
    private static final int AMBER = 0xffc98a1c;
    private static final int MIC_PERMISSION = 21;
    private static final int NOTIFICATION_PERMISSION = 22;
    private static final int IMPORT_PROMPT = 31;
    private static final int EXPORT_DOCUMENT = 32;
    private static final int IMPORT_MODEL = 33;
    private static final int IMPORT_SPEECH = 34;
    private static final int IMPORT_WAV = 35;
    private static final int PHONE_AUDIO_CONSENT = 36;
    private static final int EXPORT_FOLDER = 37;
    private static final int TURNS_PER_PAGE = 50;

    private final Handler handler = new Handler(android.os.Looper.getMainLooper());
    private NoteStore store;
    private LinearLayout page;
    private ScrollView scroll;
    /** The summary viewer on the note screen, destroyed when the screen changes. */
    private android.webkit.WebView summaryWeb;
    private int summaryPosition;
    private SpeechModels pendingSpeechModel;
    private TextView speechStatus;
    /** Importing or removing an optional transcription model. */
    private static final BackgroundTask SPEECH_MODEL = new BackgroundTask();
    /** Importing the on-device summary model. */
    private static final BackgroundTask SUMMARY_MODEL = new BackgroundTask();
    private boolean sawSpeechModelBusy;
    private String seenSpeechModelMessage = "";
    private File note;
    private enum Screen { HOME, RECORDING, NOTE, TRANSCRIPT, SETTINGS, PROMPTS, PROMPT }
    private Screen screen;
    private TextView recordTime;
    private TextView recordStatus;
    /** The floating red microphone button on the recordings list. */
    private RecorderButton recordButton;
    /** Pause, or continue while paused, in the centre of the recording screen. */
    private RecorderButton pauseButton;
    private RecorderButton stopButton;
    private WaveformView waveform;
    /** The banner on the recordings list while a recording runs in the background. */
    private View recordingBanner;
    private android.widget.FrameLayout root;
    private int bottomInset;
    private AlertDialog saveDialog;
    /** The source the next recording will use, kept while Android asks for permissions and capture approval. */
    private RecordingSource pendingSource = RecordingSource.MICROPHONE;
    private boolean silenceWarned;
    private boolean micSilenceWarned;
    private TextView jobStatus;
    private TextView summaryStatus;
    private Button summaryButton;
    private Button transcribeButton;
    private TextView modelStatus;
    private LocalSummaries.Job seenSummary = LocalSummaries.finished;
    private String seenModelMessage = "";
    private boolean sawModelImport;

    private File lastRecordingSeen;
    private String lastError;
    private boolean wasRecording;
    private boolean startPending;
    private boolean stopPending;
    private boolean wasTranscribing;
    private MediaPlayer player;
    private Button playButton;
    private File exportSource;
    private boolean exportStaged;
    /** The recording to save once the export folder is picked, or null when the pick came from Settings. */
    private File pendingFolderExport;
    private boolean savingToFolder;
    /** The folder badge on each row of the recordings list; its tag is whether the audio is in the folder. */
    private final java.util.Map<File, TextView> folderBadges = new java.util.HashMap<>();
    private int homeGeneration;

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            refreshStatus();
            handler.postDelayed(this, screen == Screen.RECORDING ? 100 : 250);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        // Recordings, transcripts and visit notes stay out of the Recents thumbnail. Screenshots still work.
        setRecentsScreenshotEnabled(false);
        getWindow().setDecorFitsSystemWindows(false);
        store = new NoteStore(this);
        if (state != null) {
            String path = state.getString("exportSource");
            if (path != null) exportSource = new File(path);
            exportStaged = state.getBoolean("exportStaged");
            String folderExport = state.getString("pendingFolderExport");
            if (folderExport != null) pendingFolderExport = new File(folderExport);
            String model = state.getString("pendingSpeechModel");
            if (model != null) pendingSpeechModel = SpeechModels.valueOf(model);
            String recording = state.getString("note");
            if (recording != null) note = new File(recording);
            summaryPosition = state.getInt("summaryPosition");
            pendingSource = RecordingSource.parse(state.getString("pendingSource"));
            String destination = state.getString("screen");
            if (Screen.RECORDING.name().equals(destination) && RecordingService.running) {
                showRecording();
                return;
            }
            if (Screen.SETTINGS.name().equals(destination)) {
                showSettings();
                return;
            }
            if (note != null && Screen.TRANSCRIPT.name().equals(destination)) {
                showTranscript(note, false, false, "", 0, -1);
                return;
            }
            if (note != null && Screen.NOTE.name().equals(destination)) {
                showNote(note, summaryPosition);
                return;
            }
        }
        if (RecordingService.running) showRecording();
        else showHome();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (exportSource != null) out.putString("exportSource", exportSource.getAbsolutePath());
        out.putBoolean("exportStaged", exportStaged);
        if (pendingFolderExport != null) out.putString("pendingFolderExport", pendingFolderExport.getAbsolutePath());
        if (pendingSpeechModel != null) out.putString("pendingSpeechModel", pendingSpeechModel.name());
        if (note != null) out.putString("note", note.getAbsolutePath());
        out.putString("screen", screen.name());
        out.putString("pendingSource", pendingSource.name());
        out.putInt("summaryPosition", screen == Screen.NOTE ? scroll.getScrollY() : summaryPosition);
    }

    @Override protected void onResume() {
        super.onResume();
        if (screen == Screen.HOME) showHome();
        handler.removeCallbacks(poll);
        handler.post(poll);
    }

    @Override protected void onPause() {
        handler.removeCallbacks(poll);
        stopPlayback();
        super.onPause();
    }

    @Override protected void onDestroy() {
        if (summaryWeb != null) {
            summaryWeb.destroy();
            summaryWeb = null;
        }
        super.onDestroy();
    }

    @Override public void onBackPressed() {
        if (screen == Screen.PROMPT) showPrompts();
        else if (screen == Screen.TRANSCRIPT || screen == Screen.SETTINGS && note != null) showNote(note, summaryPosition);
        else if (screen != Screen.HOME) showHome();
        else super.onBackPressed();
    }

    private void open(Screen destination) {
        stopPlayback();
        if (summaryWeb != null) {
            summaryWeb.destroy();
            summaryWeb = null;
        }
        screen = destination;
        recordTime = null;
        recordStatus = null;
        recordButton = null;
        pauseButton = null;
        stopButton = null;
        waveform = null;
        recordingBanner = null;
        jobStatus = null;
        summaryStatus = null;
        summaryButton = null;
        transcribeButton = null;
        modelStatus = null;
        playButton = null;
        speechStatus = null;
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(PAPER);
        page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(page);
        LinearLayout shell = new LinearLayout(this);
        shell.setOrientation(LinearLayout.VERTICAL);
        shell.setBackgroundColor(PAPER);
        if (destination == Screen.TRANSCRIPT) {
            shell.addView(button("‹  Back to summary", false, () -> showNote(note, summaryPosition)),
                new LinearLayout.LayoutParams(-2, -2));
        }
        shell.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        shell.setOnApplyWindowInsetsListener((view, window) -> {
            android.graphics.Insets safe = window.getInsets(WindowInsets.Type.systemBars() |
                WindowInsets.Type.displayCutout() | WindowInsets.Type.ime());
            int pad = dp(20);
            view.setPadding(pad + safe.left, safe.top + dp(14),
                pad + safe.right, safe.bottom + dp(22));
            bottomInset = safe.bottom;
            placeRecordButton();
            return window;
        });
        root = new android.widget.FrameLayout(this);
        root.addView(shell, new android.widget.FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        shell.requestApplyInsets();
    }


    private void showHome() {
        open(Screen.HOME);
        note = null;
        lastRecordingSeen = RecordingService.lastSaved;

        LinearLayout top = row();
        ImageView mark = new ImageView(this);
        mark.setImageResource(R.drawable.ic_fieldnotes);
        mark.setBackground(shape(FOREST, 12, 0));
        mark.setClipToOutline(true);
        top.addView(mark, new LinearLayout.LayoutParams(dp(38), dp(38)));
        TextView brand = label("Fieldnotes", 26, INK, true);
        brand.setPadding(dp(10), 0, 0, 0);
        top.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        top.addView(button("Prompts", false, this::showPrompts));
        add(page, top, 0);
        add(page, button("Settings", false, this::showSettings), 10);

        // While a recording runs in the background, a banner leads back to it.
        LinearLayout banner = card(FOREST, 0);
        recordTime = label("Recording", 16, SURFACE, true);
        add(banner, recordTime, 0);
        recordStatus = label("Tap to return to the recorder", 13, 0xffd3e7d8, false);
        add(banner, recordStatus, 3);
        banner.setOnClickListener(view -> showRecording());
        recordingBanner = banner;
        add(page, banner, 16);

        LinearLayout recordingsHeader = row();
        recordingsHeader.addView(label("Recordings", 22, INK, true), new LinearLayout.LayoutParams(0, -2, 1));
        recordingsHeader.addView(button("Import audio", false, () -> {
            // M4A files sometimes report video/mp4 even with only an audio track.
            Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                .putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"audio/*", "video/mp4", "application/ogg"})
                .addCategory(Intent.CATEGORY_OPENABLE);
            startActivityForResult(picker, IMPORT_WAV);
        }));
        add(page, recordingsHeader, 29);
        folderBadges.clear();
        homeGeneration++;
        Uri exportUri = AudioExportFolder.folder(this);
        String exportFolder = exportUri == null ? null : exportUri.toString();
        try {
            File[] recordings = store.listRecordings(RecordingService.active);
            if (recordings.length == 0) {
                LinearLayout empty = card(SURFACE, BORDER);
                add(page, empty, 10);
                add(empty, label("No recordings yet", 16, INK, true), 0);
                add(empty, label("Your saved audio, transcripts, and summaries will appear here.", 14, MUTED, false), 6);
            }
            for (File recording : recordings) {
                int summaries = SummaryFiles.list(recording).size();
                String state = summaries > 1 ? summaries + " summaries" : summaries == 1 ? "Summary ready"
                    : Transcript.exists(recording) ? "Transcript ready" : "Audio saved";
                String date = NoteStore.entryTime(recording).display();
                String name = NoteStore.read(NoteStore.displayName(recording));
                String title = name.isBlank() ? date : name;
                LinearLayout item = recordingRow(recording, title,
                    (name.isBlank() ? "" : date + "  ·  ") + duration(Wave.seconds(NoteStore.audio(recording)))
                        + "  ·  " + state,
                    exportFolder);
                add(page, item, 8);
            }
            checkFolderCopies(exportFolder, recordings);
        } catch (IOException e) {
            add(page, label(e.getMessage(), 14, RED, false), 10);
        }
        // Room under the last recording so the floating button never covers it.
        add(page, new View(this), 96);
        recordButton = new RecorderButton(this, RecorderButton.Kind.RECORD, this::pressRecord);
        root.addView(recordButton, new android.widget.FrameLayout.LayoutParams(dp(68), dp(68),
            Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL));
        placeRecordButton();
        updateRecorder();
    }

    /** A row of the recordings list: name and details, the folder badge, and a delete button on the right. */
    private LinearLayout recordingRow(File recording, String title, String subtitle, String exportFolder) {
        LinearLayout item = row();
        item.setBackground(ripple(SURFACE, 16, BORDER));
        item.setPadding(dp(16), dp(14), dp(4), dp(14));
        item.setFocusable(true);
        item.setOnClickListener(view -> showNote(recording));
        LinearLayout text = new LinearLayout(this);
        text.setOrientation(LinearLayout.VERTICAL);
        TextView heading = label(title, 16, INK, true);
        heading.setOnClickListener(view -> showNote(recording));
        allowRename(heading, recording, this::refreshHome);
        add(text, heading, 0);
        add(text, label(subtitle, 13, MUTED, false), 4);
        TextView badge = label("", 12, MUTED, false);
        badge.setCompoundDrawablePadding(dp(5));
        badge.setPadding(dp(7), dp(3), dp(9), dp(3));
        badge.setGravity(Gravity.CENTER_VERTICAL);
        folderBadges.put(recording, badge);
        showFolderBadge(badge, FolderCopies.isSaved(folderMarker(recording)));
        LinearLayout.LayoutParams badgeParams = new LinearLayout.LayoutParams(-2, -2);
        badgeParams.topMargin = dp(7);
        text.addView(badge, badgeParams);
        item.addView(text, new LinearLayout.LayoutParams(0, -2, 1));

        ImageView delete = new ImageView(this);
        delete.setImageResource(R.drawable.ic_delete);
        delete.setScaleType(ImageView.ScaleType.CENTER);
        delete.setContentDescription("Delete " + title);
        delete.setBackground(new RippleDrawable(ColorStateList.valueOf(0x229b322c), null, shape(SURFACE, 24, 0)));
        delete.setFocusable(true);
        delete.setOnClickListener(view -> confirmDelete(recording, title, true));
        item.addView(delete, new LinearLayout.LayoutParams(dp(48), dp(48)));
        return item;
    }

    private void showFolderBadge(TextView badge, boolean saved) {
        badge.setTag(saved);
        badge.setText(saved ? "Saved to folder" : "Not saved to folder");
        badge.setTextColor(saved ? FOREST : 0xff7a8a82);
        badge.setTypeface(saved ? Typeface.create("sans-serif-medium", Typeface.NORMAL) : Typeface.DEFAULT);
        badge.setCompoundDrawablesRelativeWithIntrinsicBounds(
            saved ? R.drawable.ic_folder_saved : R.drawable.ic_folder_unsaved, 0, 0, 0);
        GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(dp(12));
        background.setColor(saved ? MINT : PAPER);
        if (!saved) background.setStroke(dp(1), 0xffb9c6bd, dp(3), dp(2));
        badge.setBackground(background);
        badge.setContentDescription(saved ? "Audio saved to the export folder" : "Audio not saved to the export folder");
    }

    private static String folderMarker(File recording) {
        try {
            return NoteStore.read(FolderCopies.marker(recording));
        } catch (IOException e) {
            return "";
        }
    }

    /**
     * Looks in the export folder, off the main thread, only for recordings that have never been marked as
     * saved: audio saved there before Fieldnotes kept track gets marked once, and its badge turns to saved.
     * A recording already marked as saved is never checked again, so moving its file out of the folder
     * doesn't change its badge.
     */
    private void checkFolderCopies(String exportFolder, File[] recordings) {
        Uri folder = AudioExportFolder.folder(this);
        if (folder == null || exportFolder == null) return;
        java.util.Map<File, String> unmarked = new java.util.HashMap<>();
        for (File recording : recordings) {
            if (FolderCopies.isSaved(folderMarker(recording))) continue;
            String name = audioExportName(recording);
            if (FolderCopies.stamp(name) != null) unmarked.put(recording, name);
        }
        if (unmarked.isEmpty()) return;
        int generation = homeGeneration;
        android.content.Context app = getApplicationContext();
        new Thread(() -> {
            java.util.Set<String> names = AudioExportFolder.names(app, folder);
            if (names == null) return;
            java.util.List<File> found = new java.util.ArrayList<>();
            for (java.util.Map.Entry<File, String> entry : unmarked.entrySet()) {
                String older = FolderCopies.olderSave(entry.getValue(), names);
                if (older == null) continue;
                try {
                    FolderCopies.remember(entry.getKey(), exportFolder, older);
                } catch (IOException e) {
                    android.util.Log.w("Fieldnotes", "Could not note the folder save", e);
                }
                found.add(entry.getKey());
            }
            if (found.isEmpty()) return;
            runOnUiThread(() -> {
                if (isDestroyed() || screen != Screen.HOME || generation != homeGeneration) return;
                for (File recording : found) {
                    TextView badge = folderBadges.get(recording);
                    if (badge != null) showFolderBadge(badge, true);
                }
            });
        }, "folder-copies").start();
    }

    /** Rebuilds the list where the reader was. */
    private void refreshHome() {
        int position = scroll.getScrollY();
        showHome();
        ScrollView view = scroll;
        view.post(() -> view.scrollTo(0, position));
    }

    private void placeRecordButton() {
        if (recordButton == null) return;
        android.widget.FrameLayout.LayoutParams params =
            (android.widget.FrameLayout.LayoutParams) recordButton.getLayoutParams();
        params.bottomMargin = bottomInset + dp(28);
        recordButton.setLayoutParams(params);
    }

    /**
     * The full-screen recorder: a large timer, a live waveform, pause or continue in the centre and stop on the
     * right. Back returns to the list while the recording keeps going.
     */
    private void showRecording() {
        open(Screen.RECORDING);
        TextView back = label("\u2039", 34, INK, false);
        back.setPadding(dp(4), 0, dp(24), dp(4));
        back.setContentDescription("Back to recordings");
        back.setOnClickListener(view -> showHome());
        LinearLayout backRow = row();
        backRow.addView(back);
        add(page, backRow, 0);

        recordTime = label("00:00.0", 62, 0xff111111, false);
        recordTime.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        recordTime.setGravity(Gravity.CENTER);
        recordTime.setFontFeatureSettings("tnum");
        add(page, recordTime, 36);
        recordStatus = label("Recording", 15, INK, false);
        recordStatus.setGravity(Gravity.CENTER);
        add(page, recordStatus, 2);

        waveform = new WaveformView(this);
        LinearLayout.LayoutParams wave = new LinearLayout.LayoutParams(-1, dp(180));
        wave.topMargin = dp(44);
        page.addView(waveform, wave);
        page.addView(new View(this), new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout controls = row();
        controls.setGravity(Gravity.CENTER);
        controls.addView(new View(this), new LinearLayout.LayoutParams(dp(110), dp(72)));
        pauseButton = new RecorderButton(this, RecorderButton.Kind.PAUSE, this::pressPause);
        LinearLayout.LayoutParams centre = new LinearLayout.LayoutParams(dp(68), dp(68));
        centre.setMarginStart(dp(21));
        centre.setMarginEnd(dp(21));
        controls.addView(pauseButton, centre);
        stopButton = new RecorderButton(this, RecorderButton.Kind.STOP, this::pressStop);
        LinearLayout.LayoutParams right = new LinearLayout.LayoutParams(dp(68), dp(68));
        right.setMarginStart(dp(21));
        right.setMarginEnd(dp(21));
        controls.addView(stopButton, right);
        LinearLayout.LayoutParams controlsParams = new LinearLayout.LayoutParams(-1, -2);
        controlsParams.topMargin = dp(16);
        controlsParams.bottomMargin = dp(12);
        page.addView(controls, controlsParams);
        updateRecorder();
    }

    /** Pauses, then asks for a name. Cancel leaves the recording paused; Save finishes it. */
    private void pressStop() {
        if (!RecordingService.running || stopPending || !RecordingService.clock.started()) return;
        if (!RecordingService.paused()) {
            try {
                startService(new Intent(this, RecordingService.class).setAction(RecordingService.PAUSE));
            } catch (RuntimeException ignored) {
                // The dialog still lets the user save.
            }
        }
        File recording = RecordingService.active;
        String suggested = "Recording " + java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
            .format(java.time.LocalDateTime.now());
        try {
            if (recording != null) {
                suggested = "Recording " + java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.US)
                    .format(java.time.Instant.ofEpochMilli(Long.parseLong(recording.getName().split("-", 2)[0]))
                        .atZone(java.time.ZoneId.systemDefault()));
            }
        } catch (RuntimeException ignored) {
            // Keep the current time as the suggestion.
        }
        String defaultName = suggested;
        EditText input = editor(defaultName, "Recording name", 1);
        input.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        input.setSingleLine(true);
        input.setSelectAllOnFocus(true);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20), dp(8), dp(20), 0);
        box.addView(input, new LinearLayout.LayoutParams(-1, -2));
        TextView hint = label("Leave as is to name it by date.", 13, MUTED, false);
        add(box, hint, 8);
        saveDialog = new AlertDialog.Builder(this).setTitle("Save recording").setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", (dialog, which) -> saveRecording(recording, input.getText().toString(), defaultName))
            .create();
        saveDialog.setOnShowListener(dialog -> {
            input.requestFocus();
            input.selectAll();
            saveDialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_VISIBLE);
        });
        saveDialog.setOnDismissListener(dialog -> saveDialog = null);
        saveDialog.show();
        updateRecorder();
    }

    private void saveRecording(File recording, String typed, String defaultName) {
        String name = typed.trim();
        if (recording != null && !name.isEmpty() && !name.equals(defaultName)) {
            try {
                NoteStore.write(NoteStore.displayName(recording), name);
            } catch (IOException e) {
                toast("Could not save the recording name.");
            }
        }
        stopNow();
    }

    /** Ends the recording right away, without asking for a name. */
    private void stopNow() {
        if (!RecordingService.running) return;
        stopPending = true;
        startService(new Intent(this, RecordingService.class).setAction(RecordingService.STOP));
        updateRecorder();
    }

    private void pressPause() {
        if (!RecordingService.running || !RecordingService.clock.started()) return;
        String action = RecordingService.paused() ? RecordingService.RESUME : RecordingService.PAUSE;
        try {
            startService(new Intent(this, RecordingService.class).setAction(action));
        } catch (RuntimeException e) {
            toast("Could not pause the recording.");
        }
        updateRecorder();
    }

    private void pressRecord() {
        if (RecordingService.running || startPending) {
            showRecording();
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            pendingSource = RecordingSource.MICROPHONE;
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC_PERMISSION);
        } else {
            pendingSource = RecordingSource.MICROPHONE;
            requestNotificationOrRecord();
        }
    }

    private void requestNotificationOrRecord() {
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            && !getPreferences(MODE_PRIVATE).getBoolean("asked_notification", false)) {
            getPreferences(MODE_PRIVATE).edit().putBoolean("asked_notification", true).apply();
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, NOTIFICATION_PERMISSION);
        } else {
            startRecording();
        }
    }

    private void startRecording() {
        if (pendingSource.phoneAudio()) {
            requestPhoneAudioApproval();
            return;
        }
        startRecordingService(new Intent(this, RecordingService.class)
            .putExtra(RecordingService.EXTRA_SOURCE, RecordingSource.MICROPHONE.name()));
    }

    private void requestPhoneAudioApproval() {
        android.media.projection.MediaProjectionManager projections =
            getSystemService(android.media.projection.MediaProjectionManager.class);
        try {
            // Android 14+ can offer sharing a single app, which captures no audio; ask for the whole screen.
            Intent consent = android.os.Build.VERSION.SDK_INT >= 34
                ? projections.createScreenCaptureIntent(
                    android.media.projection.MediaProjectionConfig.createConfigForDefaultDisplay())
                : projections.createScreenCaptureIntent();
            startActivityForResult(consent, PHONE_AUDIO_CONSENT);
        } catch (RuntimeException e) {
            toast("Could not ask Android to record phone audio.");
        }
    }

    private void startRecordingService(Intent start) {
        try {
            RecordingService.error = null;
            lastError = null;
            startPending = true;
            silenceWarned = false;
            micSilenceWarned = false;
            startForegroundService(start);
            showRecording();
        } catch (RuntimeException e) {
            startPending = false;
            updateRecorder();
            toast(pendingSource.phoneAudio() ? "Could not start recording phone audio." : "Could not start the microphone.");
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == MIC_PERMISSION && results.length > 0) {
            if (results[0] == PackageManager.PERMISSION_GRANTED) requestNotificationOrRecord();
            else toast(pendingSource.phoneAudio()
                ? "Recording phone audio needs microphone access. Allow it in Android settings."
                : "Allow microphone access in Android settings to record audio.");
        }
        if (request == NOTIFICATION_PERMISSION) startRecording();
    }

    private void updateRecorder() {
        boolean recording = RecordingService.running;
        boolean started = RecordingService.clock.started();
        boolean paused = recording && RecordingService.paused();
        RecordingSource source = recording ? RecordingService.source : pendingSource;
        long elapsed = RecordingService.clock.elapsed(SystemClock.elapsedRealtime());
        String status = stopPending ? "Saving recording…"
            : startPending || recording && !started ? source.starting
            : paused ? "Paused"
            : recording && RecordingService.microphoneSilenced ? source.status + " · microphone muted by Android"
            : recording && RecordingService.phoneAudioSilent ? source.status + " · no phone audio heard"
            : recording ? source.status : "Ready to record";
        if (screen == Screen.HOME && recordingBanner != null) {
            boolean active = recording || startPending;
            recordingBanner.setVisibility(active ? View.VISIBLE : View.GONE);
            recordTime.setText((paused ? "Paused  " : "Recording  ") + duration(elapsed / 1000));
            recordStatus.setText(stopPending ? status : "Tap to return to the recorder");
            recordButton.setEnabled(!stopPending);
        }
        if (screen == Screen.RECORDING && pauseButton != null) {
            recordTime.setText(recorderTime(elapsed));
            recordStatus.setText(status);
            pauseButton.setKind(paused ? RecorderButton.Kind.RESUME : RecorderButton.Kind.PAUSE);
            pauseButton.setEnabled(recording && started && !stopPending);
            stopButton.setEnabled(recording && started && !stopPending);
            waveform.update(RecordingService.levels, paused);
        }
    }

    /** "00:16.4", with minutes dimmed until the first minute passes; hours appear when needed. */
    private CharSequence recorderTime(long millis) {
        long tenths = millis / 100;
        long seconds = tenths / 10;
        String head = seconds >= 3600
            ? String.format(Locale.US, "%d:%02d:", seconds / 3600, seconds / 60 % 60)
            : String.format(Locale.US, "%02d:", seconds / 60);
        String tail = String.format(Locale.US, "%02d.%d", seconds % 60, tenths % 10);
        android.text.SpannableString text = new android.text.SpannableString(head + tail);
        if (seconds < 60) {
            text.setSpan(new android.text.style.ForegroundColorSpan(0xffcfd3cf), 0, head.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return text;
    }

    private void refreshStatus() {
        boolean recording = RecordingService.running;
        if (recording || RecordingService.error != null) startPending = false;
        if (!recording) stopPending = false;
        if (RecordingService.error != null && !RecordingService.error.equals(lastError)) {
            lastError = RecordingService.error;
            toast(lastError);
        }
        if (recording && RecordingService.phoneAudioSilent && !silenceWarned) {
            silenceWarned = true;
            new AlertDialog.Builder(this).setTitle("No phone audio yet")
                .setMessage("Fieldnotes hasn't heard any sound from other apps for 10 seconds. If you're on a call "
                    + "or in a meeting, Android keeps that audio private, so it records as silence"
                    + ". Android also mutes the microphone for other apps during calls, so Fieldnotes can't record them.")
                .setPositiveButton("Keep recording", null)
                .setNegativeButton("Stop recording", (dialog, which) -> {
                    if (RecordingService.running) stopNow();
                }).show();
        }
        if (recording && RecordingService.microphoneSilenced && !micSilenceWarned) {
            micSilenceWarned = true;
            new AlertDialog.Builder(this).setTitle("Microphone muted by Android")
                .setMessage("Android has muted Fieldnotes' microphone, usually because a call or another recording "
                    + "app is using it. During a call, only the calling app can hear the microphone, even on "
                    + "speakerphone. This recording will be silent until the call or other app stops.")
                .setPositiveButton("Keep recording", null)
                .setNegativeButton("Stop recording", (dialog, which) -> {
                    if (RecordingService.running) stopNow();
                }).show();
        }
        if (screen == Screen.RECORDING && !recording && !startPending && !stopPending) {
            if (saveDialog != null) saveDialog.dismiss();
            showHome();
            return;
        }
        if (screen == Screen.HOME && !recording && (wasRecording || lastRecordingSeen != RecordingService.lastSaved)) {
            showHome();
        }
        wasRecording = recording;
        updateRecorder();

        boolean working = Transcription.current != null;
        if (working && jobStatus != null && note != null && note.equals(Transcription.current)) {
            jobStatus.setText(Transcription.message);
        }
        if (!working && wasTranscribing) {
            if (screen == Screen.HOME) showHome();
            if (screen == Screen.SETTINGS) showSettings();
            if (screen == Screen.NOTE) {
                boolean finishedHere = note.equals(Transcription.completed);
                if (finishedHere) toast(Transcription.message);
                if (!finishedHere || !Transcription.cloudPreviewReady || !openPendingPreview(note)) {
                    showNote(note, scroll.getScrollY());
                }
            }
        }
        wasTranscribing = working;

        boolean speechBusy = SPEECH_MODEL.running();
        String speechMessage = SPEECH_MODEL.message();
        if (screen == Screen.SETTINGS && (sawSpeechModelBusy != speechBusy
            || !seenSpeechModelMessage.equals(speechMessage))) {
            boolean changed = sawSpeechModelBusy != speechBusy;
            sawSpeechModelBusy = speechBusy;
            seenSpeechModelMessage = speechMessage;
            if (changed || speechStatus == null || speechStatus.getParent() == null) showSettings();
            else speechStatus.setText(speechMessage);
        }
        if (screen == Screen.NOTE && !jobsBusy()) {
            if (transcribeButton != null) transcribeButton.setEnabled(true);
            if (summaryButton != null) summaryButton.setEnabled(true);
        }

        LocalSummaries.Job summaryJob = LocalSummaries.current;
        LocalSummaries.Job completed = LocalSummaries.finished;
        if (summaryStatus != null && summaryJob != null) {
            summaryStatus.setText(note.equals(summaryJob.recording) ? summaryJob.message()
                : "Another recording is being summarized.");
        }
        if (summaryJob == null && completed != null && seenSummary != completed) {
            seenSummary = completed;
            if (screen == Screen.HOME && completed.saved()) showHome();
            if (screen == Screen.SETTINGS) showSettings();
            if (screen == Screen.NOTE && completed.recording.equals(note)) {
                showNote(note, scroll.getScrollY());
                toast(completed.message());
            } else if (screen == Screen.NOTE) {
                if (summaryButton != null) summaryButton.setEnabled(true);
                if (summaryStatus != null) summaryStatus.setText("Generated on this device.");
                if (transcribeButton != null) transcribeButton.setEnabled(Transcription.current == null);
            }
        }

        boolean installingModel = SUMMARY_MODEL.running();
        String modelMessage = SUMMARY_MODEL.message();
        if (modelStatus != null && (!seenModelMessage.equals(modelMessage) || sawModelImport != installingModel)) {
            sawModelImport = installingModel;
            seenModelMessage = modelMessage;
            if (installingModel) modelStatus.setText(modelMessage);
            else if (screen == Screen.PROMPTS) showPrompts();
        }
    }

    private void showNote(File recording) {
        if (!recording.equals(note)) summaryPosition = 0;
        showNote(recording, 0);
    }

    private void showNote(File recording, int position) {
        open(Screen.NOTE);
        note = recording;
        LinearLayout top = row();
        Button back = button("‹  Recording", false, this::showHome);
        top.addView(back, new LinearLayout.LayoutParams(0, -2, 1));
        back.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        Button more = button("⋮", false, () -> {});
        more.setContentDescription("Recording actions");
        top.addView(more);
        add(page, top, 0);
        try {
            File audio = NoteStore.audio(recording);
            Transcript transcript = Transcript.read(recording);
            List<SummaryFiles.Entry> summaries = SummaryFiles.list(recording);
            SummaryFiles.Entry selected = SummaryFiles.selected(recording, summaries);
            String summary = selected == null ? "" : NoteStore.read(selected.file);
            SummaryFiles.Entry titleEntry = SummaryFiles.titleSource(summaries);
            String titleSummary = titleEntry == null ? "" : NoteStore.read(titleEntry.file);
            boolean transcribing = recording.equals(Transcription.current);
            boolean generating = summaryRunning(recording);
            String name = NoteStore.read(NoteStore.displayName(recording));
            String title = name.isBlank() ? SummaryMarkdown.recordingTitle(titleSummary, "Recording") : name;
            TextView heading = label(title, 29, FOREST, true);
            allowRename(heading, recording, () -> showNote(recording, scroll.getScrollY()));
            add(page, heading, 18);
            add(page, label(NoteStore.entryTime(recording).display(), 15, MUTED, false), 5);
            LinearLayout audioActions = row();
            playButton = button("▷  Play audio", false, () -> play(audio));
            audioActions.addView(playButton);
            spaced(audioActions, label(duration(Wave.seconds(audio)), 15, MUTED, false));
            add(page, audioActions, 10);
            Button saveToFolder = button(savingToFolder ? "Saving…" : "Save audio to folder", false,
                () -> saveAudioToFolder(recording));
            saveToFolder.setEnabled(!savingToFolder);
            saveToFolder.setContentDescription("Save this recording's audio to your export folder");
            add(page, saveToFolder, 6);

            more.setOnClickListener(view -> {
                android.widget.PopupMenu menu = new android.widget.PopupMenu(this, more);
                boolean ready = !transcript.turns.isEmpty();
                if (ready) menu.getMenu().add("Jump to transcript").setOnMenuItemClickListener(item -> {
                    openTranscript(recording, -1);
                    return true;
                });
                if (ready) menu.getMenu().add("New summary").setEnabled(!jobsBusy()).setOnMenuItemClickListener(item -> {
                    choosePrompt(recording, transcript, null);
                    return true;
                });
                if (ready) {
                    menu.getMenu().add("Re-transcribe audio").setEnabled(!jobsBusy())
                        .setOnMenuItemClickListener(item -> {
                            SpeechModels model = java.util.Arrays.stream(SpeechModels.values())
                                .filter(choice -> choice.title.equals(transcript.model) && choice.installed(this))
                                .findFirst().orElseGet(() -> SpeechModels.selected(this));
                            if (!openPendingPreview(recording)) {
                                java.util.List<TranscriptionEngine> engines = engineChoices();
                                String[] labels = engines.stream().map(choice -> choice.cloud() ? choice.title
                                    : "On-device · " + model.title).toArray(String[]::new);
                                new AlertDialog.Builder(this).setTitle("Transcription engine")
                                    .setItems(labels, (dialog, choice) -> {
                                        TranscriptionEngine picked = engines.get(choice);
                                        if (picked.cloud()) showCloudOptions(recording, picked);
                                        else reviewOrStartTranscription(recording, model);
                                    }).setNegativeButton("Cancel", null).show();
                            }
                            return true;
                        });
                    menu.getMenu().add("Try another transcription model").setEnabled(!jobsBusy())
                        .setOnMenuItemClickListener(item -> { chooseSpeechModel(recording, transcript); return true; });
                }
                menu.getMenu().add("Export audio as…").setOnMenuItemClickListener(item -> {
                    export("audio/wav", audioExportName(recording), null, audio);
                    return true;
                });
                menu.getMenu().add("Source filename").setEnabled(!generating).setOnMenuItemClickListener(item -> {
                    editSourceFilename(recording);
                    return true;
                });
                menu.getMenu().add("Delete recording").setEnabled(!transcribing && !generating)
                    .setOnMenuItemClickListener(item -> { confirmDelete(recording, null, false); return true; });
                menu.show();
            });

            LinearLayout summaryHeader = row();
            summaryHeader.addView(label(summaries.size() > 1 ? "Summaries" : "Summary", 23, FOREST, true),
                new LinearLayout.LayoutParams(0, -2, 1));
            if (!summaries.isEmpty() && !transcript.turns.isEmpty()) {
                summaryButton = button("+ New", false, () -> choosePrompt(recording, transcript, null));
                summaryButton.setContentDescription("New summary from another template");
                summaryButton.setEnabled(!jobsBusy());
                spaced(summaryHeader, summaryButton);
            }
            add(page, summaryHeader, 23);
            if (summaries.size() > 1) add(page, summaryTabs(recording, summaries, selected), 8);
            String notice = NoteStore.read(NoteStore.transcriptionNotice(recording)).strip();
            if (!notice.isEmpty()) {
                LinearLayout noticeCard = card(SURFACE, AMBER);
                add(page, noticeCard, 10);
                add(noticeCard, label("Transcription notice", 16, INK, true), 0);
                add(noticeCard, label(notice, 15, INK, false), 4);
                Button dismiss = button("Dismiss", false, () -> {
                    Transcription.clearNotice(recording);
                    showNote(recording, scroll.getScrollY());
                });
                noticeCard.addView(dismiss, new LinearLayout.LayoutParams(-2, -2));
            }

            if (transcribing || generating || summary.isBlank()) {
                LinearLayout status = card(SURFACE, BORDER);
                add(page, status, 10);
                if (transcribing) {
                    jobStatus = label(Transcription.message, 16, INK, true);
                    add(status, jobStatus, 0);
                    add(status, button("Cancel", false, Transcription::cancel), 10);
                } else if (generating) {
                    LocalSummaries.Job job = LocalSummaries.current;
                    summaryStatus = label(job == null ? "Finishing summary…" : job.message(), 16, INK, true);
                    add(status, summaryStatus, 0);
                    if (job != null) add(status, button("Cancel", false, job::cancel), 10);
                } else if (transcript.turns.isEmpty()) {
                    android.widget.Switch separate = separateSpeakersSwitch();
                    add(status, separate, 0);
                    TranscriptionEngine engine = TranscriptionEngine.selected(this);
                    boolean hasKey = engine.cloud() && engine.vault().configured(this);
                    String using = TranscriptionEngine.effective(engine, hasKey).cloud()
                        ? "Uses " + engine.title + "."
                        : engine.cloud()
                        ? "No " + engine.provider + " key saved, so this uses " + SpeechModels.selected(this).title
                            + " on this phone."
                        : "Uses " + SpeechModels.selected(this).title + " on this phone.";
                    add(status, label(using, 14, MUTED, false), 8);
                    transcribeButton = button("Transcribe audio", true,
                        () -> transcribeWithDefault(recording, separate.isChecked()));
                    transcribeButton.setEnabled(!jobsBusy());
                    add(status, transcribeButton, 10);
                    if (engine.cloud()) {
                        add(status, button(engine.provider + " with keywords", false,
                            () -> showCloudOptions(recording, engine)), 8);
                        add(status, button("Transcribe on this phone instead", false, () -> {
                            if (!openPendingPreview(recording)) {
                                startTranscription(recording, SpeechModels.selected(this), false, separate.isChecked());
                            }
                        }), 8);
                    }
                    for (TranscriptionEngine other : TranscriptionEngine.cloudEngines()) {
                        if (other == engine) continue;
                        add(status, button(other.title, false, () -> showCloudOptions(recording, other)), 8);
                    }
                } else {
                    add(status, label("Transcript ready.", 17, INK, true), 0);
                    summaryButton = button("Create summary", true, () -> choosePrompt(recording, transcript, null));
                    summaryButton.setEnabled(!jobsBusy());
                    add(status, summaryButton, 10);
                }
            }

            if (selected != null) {
                add(page, summaryActions(recording, transcript, selected, summary, generating), 10);
                renderSummary(recording, selected.file, summary, transcript, position);
            }
            if (!transcript.turns.isEmpty()) {
                int count = transcript.speakerIds().size();
                String attribution = transcript.separateSpeakers ? (count == 1 ? "1 speaker" : count + " speakers") : "";
                add(page, listItem("Transcript  ⌄", attribution, () -> openTranscript(recording, -1)), 14);
            }
            if (!transcribing && Transcript.hasPreview(recording)) {
                add(page, button("Review new transcript", true, () -> {
                    summaryPosition = scroll.getScrollY();
                    showTranscript(recording, true, false, "", 0, -1);
                }), 12);
            }
            ScrollView view = scroll;
            view.post(() -> view.scrollTo(0, position));
        } catch (IOException e) {
            add(page, label(e.getMessage(), 14, RED, false), 10);
        }
    }

    /** One tab per saved summary, labeled by the template that wrote it. */
    private View summaryTabs(File recording, List<SummaryFiles.Entry> summaries, SummaryFiles.Entry selected) {
        android.widget.HorizontalScrollView strip = new android.widget.HorizontalScrollView(this);
        strip.setHorizontalScrollBarEnabled(false);
        LinearLayout tabs = row();
        for (SummaryFiles.Entry entry : summaries) {
            boolean current = entry.file.equals(selected.file);
            Button tab = button(entry.label, current, () -> {
                SummaryFiles.select(recording, entry.file);
                showNote(recording, scroll.getScrollY());
            });
            tab.setContentDescription((current ? "Showing " : "Show ") + entry.label + " summary");
            if (tabs.getChildCount() == 0) tabs.addView(tab);
            else spaced(tabs, tab);
        }
        strip.addView(tabs);
        if (summaries.indexOf(selected) > 0) {
            int index = summaries.indexOf(selected);
            strip.post(() -> strip.scrollTo(tabs.getChildAt(index).getLeft() - dp(24), 0));
        }
        return strip;
    }

    /** Edit, Share, Export and the less common actions for the summary on screen. */
    private View summaryActions(File recording, Transcript transcript, SummaryFiles.Entry selected, String summary,
                                boolean generating) {
        LinearLayout actions = row();
        Button edit = button("Edit", false, () -> editSummary(recording, selected.file, summary));
        edit.setEnabled(!generating);
        actions.addView(edit);
        spaced(actions, button("Share", false, () -> shareSummary(recording, selected.file)));
        spaced(actions, button("Export .md", true, () -> exportSummary(recording, selected.file)));
        Button more = button("⋮", false, () -> {});
        more.setContentDescription(selected.label + " summary actions");
        more.setOnClickListener(view -> {
            android.widget.PopupMenu menu = new android.widget.PopupMenu(this, more);
            if (!transcript.turns.isEmpty()) {
                menu.getMenu().add("Regenerate " + selected.label).setEnabled(!jobsBusy())
                    .setOnMenuItemClickListener(item -> {
                        new AlertDialog.Builder(this).setTitle("Replace this summary?")
                            .setMessage("A successful regeneration replaces " + selected.label
                                + " and your edits to it. Your other summaries stay as they are.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Continue", (dialog, which) -> choosePrompt(recording, transcript, selected))
                            .show();
                        return true;
                    });
            }
            menu.getMenu().add("Delete " + selected.label).setEnabled(!generating).setOnMenuItemClickListener(item -> {
                new AlertDialog.Builder(this).setTitle("Delete this summary?")
                    .setMessage(selected.label + " is removed from this recording. The transcript and other summaries stay.")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete", (dialog, which) -> {
                        if (summaryRunning(recording)) return;
                        try {
                            SummaryFiles.delete(selected);
                        } catch (IOException error) {
                            toast(error.getMessage());
                        }
                        showNote(recording, scroll.getScrollY());
                    }).show();
                return true;
            });
            menu.show();
        });
        spaced(actions, more);
        return actions;
    }

    private void renderSummary(File recording, File summaryFile, String markdown, Transcript transcript, int position) {
        LinearLayout rendered = card(SURFACE, BORDER);
        add(page, rendered, 10);
        String[] lines = SummaryMarkdown.body(markdown).replaceFirst("^# [^\\r\\n]+\\R", "").split("\\R", -1);
        SummaryHtml.Page body = SummaryHtml.render(lines, !summaryRunning(recording), line -> {
            int source = taskSource(transcript, lines[line]);
            return source < 0 ? null : Transcript.timestamp(transcript.turns.get(source).startMs) + " · View source";
        });
        int[] restore = {position};
        android.webkit.WebView[] holder = new android.webkit.WebView[1];
        android.webkit.WebView web = SummaryViewer.create(this, new SummaryViewer.Listener() {
            @Override
            public void action(SummaryHtml.Action action) {
                if (action.verb.equals("diagram")) {
                    if (action.index < body.diagrams.size()) showDiagram(body.diagrams.get(action.index));
                    return;
                }
                if (action.index >= lines.length) return;
                switch (action.verb) {
                    case "toggle":
                        toggleTask(recording, summaryFile, markdown, lines, action.index, action.on);
                        break;
                    case "share":
                        shareTask(SummaryHtml.taskText(lines[action.index]));
                        break;
                    case "source":
                        int source = taskSource(transcript, lines[action.index]);
                        if (source >= 0) openTranscript(recording, source);
                        break;
                    default:
                }
            }

            @Override
            public void height(int cssPixels, boolean ready) {
                android.webkit.WebView view = holder[0];
                if (view == null || view.getParent() == null) return;
                int height = Math.round(cssPixels * getResources().getDisplayMetrics().density);
                android.view.ViewGroup.LayoutParams params = view.getLayoutParams();
                if (params.height != height) {
                    params.height = height;
                    view.setLayoutParams(params);
                }
                // Keep the reader where they were (after an edit, a tick or Back) while the page grows to full size.
                if (restore[0] > 0) {
                    ScrollView page = scroll;
                    int target = restore[0];
                    page.post(() -> page.scrollTo(0, target));
                }
                if (ready) restore[0] = 0;
            }

            @Override
            public void crashed() {
                summaryWeb = null;
                add(rendered, label(TranscriptCommitments.forExport(String.join("\n", lines)).strip(), 15, INK, false), 0);
            }
        });
        holder[0] = web;
        summaryWeb = web;
        web.setContentDescription("Summary");
        rendered.addView(web, new LinearLayout.LayoutParams(-1, -2));
        SummaryViewer.load(web, body, false);
    }

    /** The transcript turn a task line came from, or -1. */
    private static int taskSource(Transcript transcript, String line) {
        java.util.regex.Matcher reference = TranscriptCommitments.SOURCE.matcher(line);
        if (!reference.find()) return -1;
        int source = transcript.sourceIndex(reference.group(1));
        return source >= 0 && transcript.turns.get(source).startMs >= 0 ? source : -1;
    }

    private void toggleTask(File recording, File summaryFile, String markdown, String[] lines, int index, boolean checked) {
        if (summaryRunning(recording)) {
            showNote(recording, scroll.getScrollY());
            return;
        }
        String saved = lines[index];
        lines[index] = SummaryHtml.setChecked(saved, checked);
        try {
            String previousBody = SummaryMarkdown.body(markdown);
            String prefix = markdown.stripLeading().substring(0, markdown.stripLeading().length() - previousBody.length());
            java.util.regex.Matcher heading = java.util.regex.Pattern.compile("^# [^\\r\\n]+\\R").matcher(previousBody);
            if (heading.find()) prefix += heading.group();
            NoteStore.write(summaryFile, prefix + String.join("\n", lines));
        } catch (IOException error) {
            lines[index] = saved;
            toast("Could not save the action item.");
            showNote(recording, scroll.getScrollY());
        }
    }

    /** One diagram, full screen, with pinch to zoom. */
    private void showDiagram(String source) {
        android.app.Dialog dialog = new android.app.Dialog(this, android.R.style.Theme_DeviceDefault_Light_NoActionBar);
        LinearLayout frame = new LinearLayout(this);
        frame.setOrientation(LinearLayout.VERTICAL);
        frame.setBackgroundColor(SURFACE);
        frame.setFitsSystemWindows(true);
        Button close = button("‹  Back to summary", false, dialog::dismiss);
        close.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        frame.addView(close, new LinearLayout.LayoutParams(-2, -2));
        android.webkit.WebView web = SummaryViewer.create(this, new SummaryViewer.Listener() {
            @Override
            public void action(SummaryHtml.Action action) {}

            @Override
            public void crashed() {
                dialog.dismiss();
                toast("The diagram viewer stopped.");
            }
        });
        web.setContentDescription("Diagram. Pinch or use the zoom buttons.");
        frame.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        dialog.setContentView(frame);
        dialog.setOnDismissListener(ignored -> web.destroy());
        SummaryViewer.load(web, SummaryHtml.diagram(source), true);
        dialog.show();
    }

    private void shareTask(String description) {
        Intent send = new Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, TaskMarkdown.shareText(description));
        try {
            startActivity(Intent.createChooser(send, null));
        } catch (android.content.ActivityNotFoundException error) {
            toast("No app is available to share this task.");
        }
    }

    private void editSummary(File recording, File summaryFile, String summary) {
        try {
            String latest = NoteStore.read(summaryFile);
            String document = latest.isBlank() ? summary : latest;
            boolean checklist = TaskMarkdown.isSavedChecklist(document);
            editTextSheet(checklist ? "Edit checklist" : "Edit summary", "",
                checklist ? SummaryMarkdown.body(document).strip() : document, 9, value -> {
                if (value.isBlank()) throw new IOException("Enter text before saving.");
                NoteStore.write(summaryFile, checklist ? TaskMarkdown.savedChecklist(value) : value);
                showNote(recording, scroll.getScrollY());
            });
        } catch (IOException e) {
            toast("Could not read the summary.");
        }
    }

    private void allowRename(View title, File recording, Runnable refresh) {
        title.setOnLongClickListener(view -> {
            try {
                File name = NoteStore.displayName(recording);
                positionSheet(editTextSheet("Rename recording", "Optional recording name", NoteStore.read(name), 1, value -> {
                    NoteStore.write(name, value);
                    refresh.run();
                }));
            } catch (IOException error) {
                toast("Could not read the recording name.");
            }
            return true;
        });
    }

    private void editSourceFilename(File recording) {
        try {
            editTextSheet("Source filename", "Optional transcript filename",
                NoteStore.read(NoteStore.transcriptFilename(recording)), 1, filename -> {
                    if (filename.length() > 120 || filename.matches("(?s).*[\\\\/\\[\\]|\\p{Cntrl}].*")) {
                        throw new IOException("Enter the filename without its folder path.");
                    }
                    NoteStore.write(NoteStore.transcriptFilename(recording), filename);
                });
        } catch (IOException e) {
            toast("Could not read the source filename.");
        }
    }

    private interface SaveText {
        void save(String value) throws IOException;
    }

    private AlertDialog editTextSheet(String title, String hint, String value, int lines, SaveText save) {
        EditText input = editor(value, hint, lines);
        input.setSingleLine(lines == 1);
        input.setMaxLines(12);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(title).setView(input)
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                save.save(input.getText().toString().strip());
                dialog.dismiss();
            } catch (IOException e) {
                toast(e.getMessage());
            }
        }));
        dialog.show();
        return dialog;
    }

    private static boolean summaryRunning(File recording) {
        LocalSummaries.Job job = LocalSummaries.current;
        return job != null && recording.equals(job.recording);
    }

    private static boolean jobsBusy() {
        return LocalSummaries.current != null || Transcription.current != null || SPEECH_MODEL.running();
    }

    private android.widget.Switch separateSpeakersSwitch() {
        android.widget.Switch toggle = new android.widget.Switch(this);
        toggle.setText("Separate speakers\nIdentify who spoke.");
        toggle.setTextColor(INK);
        toggle.setMinHeight(dp(48));
        return toggle;
    }

    private void startTranscription(File recording, SpeechModels model, boolean preview, boolean separateSpeakers) {
        if (jobsBusy()) return;
        if (Transcription.start(this, recording, model, preview, separateSpeakers)) {
            wasTranscribing = true;
            showNote(recording, scroll.getScrollY());
        }
    }

    /** The engines for "Re-transcribe audio": the one chosen in Settings first, then on-device, then the others. */
    private java.util.List<TranscriptionEngine> engineChoices() {
        TranscriptionEngine chosen = TranscriptionEngine.selected(this);
        java.util.List<TranscriptionEngine> engines = new java.util.ArrayList<>();
        engines.add(chosen);
        if (chosen != TranscriptionEngine.ON_DEVICE) engines.add(TranscriptionEngine.ON_DEVICE);
        for (TranscriptionEngine other : TranscriptionEngine.cloudEngines()) if (other != chosen) engines.add(other);
        return engines;
    }

    /** "Transcribe audio": the cloud engine chosen in Settings, on-device when chosen or when no key is saved. */
    private void transcribeWithDefault(File recording, boolean separateSpeakers) {
        if (jobsBusy() || openPendingPreview(recording)) return;
        TranscriptionEngine engine = TranscriptionEngine.selected(this);
        boolean hasKey = engine.cloud() && engine.vault().configured(this);
        if (TranscriptionEngine.effective(engine, hasKey).cloud()) {
            if (Transcription.startCloud(this, engine, recording, separateSpeakers, java.util.List.of())) {
                wasTranscribing = true;
                showNote(recording, scroll.getScrollY());
            } else {
                toast(Transcription.message);
            }
            return;
        }
        SpeechModels model = SpeechModels.selected(this);
        startTranscription(recording, model, false, separateSpeakers);
        if (engine.cloud() && recording.equals(Transcription.current)) {
            Transcription.saveNotice(recording, engine.noKeyNoticeFor(model.title));
            toast("No " + engine.provider + " key saved. Transcribing on this phone.");
            showNote(recording, scroll.getScrollY());
        }
    }

    private boolean openPendingPreview(File recording) {
        if (Transcript.hasPreview(recording)) {
            summaryPosition = scroll.getScrollY();
            showTranscript(recording, true, false, "", 0, -1);
            return true;
        }
        return false;
    }

    private void reviewOrStartTranscription(File recording, SpeechModels model) {
        if (openPendingPreview(recording)) return;
        LinearLayout options = card(SURFACE, 0);
        android.widget.Switch separate = separateSpeakersSwitch();
        add(options, separate, 0);
        new AlertDialog.Builder(this).setTitle(model.title).setView(options)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Transcribe audio",
                (dialog, which) -> startTranscription(recording, model, true, separate.isChecked())).show();
    }

    private void showCloudOptions(File recording, TranscriptionEngine engine) {
        if (jobsBusy() || openPendingPreview(recording)) return;
        if (!engine.vault().configured(this)) {
            editApiKey(engine.vault(), keyHint(engine), () -> showCloudOptions(recording, engine));
            return;
        }
        LinearLayout options = card(SURFACE, 0);
        String duration = duration(Wave.seconds(NoteStore.audio(recording)));
        add(options, label("Recording length · " + duration, 15, INK, true), 0);
        add(options, label("Fieldnotes sends this recording and any keywords below to " + engine.provider
            + " for batch transcription. Your " + engine.provider + " account is billed for the request."
            + (engine == TranscriptionEngine.ASSEMBLYAI
            ? " Fieldnotes deletes the transcript from AssemblyAI once it is back on this phone." : ""),
            14, MUTED, false), 6);
        android.widget.Switch separate = separateSpeakersSwitch();
        add(options, separate, 8);
        add(options, label("Keywords and phrases", 16, INK, true), 8);
        add(options, label("Optional. Enter one per line. Keyword prompting costs extra.", 14, MUTED, false), 4);
        EditText keywords = editor("", "Names, products, or technical terms", 3);
        keywords.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        keywords.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        keywords.setSaveEnabled(false);
        keywords.setMaxLines(6);
        add(options, keywords, 6);
        ScrollView container = new ScrollView(this);
        container.addView(options);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(engine.title).setView(container)
            .setNegativeButton("Cancel", null).setPositiveButton("Upload and transcribe", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (jobsBusy()) return;
            try {
                java.util.List<String> terms = ElevenLabsTranscription.parseKeyterms(keywords.getText().toString(),
                    engine.keytermWords());
                if (Transcription.startCloud(this, engine, recording, separate.isChecked(), terms)) {
                    dialog.dismiss();
                    wasTranscribing = true;
                    showNote(recording, scroll.getScrollY());
                } else toast(Transcription.message);
            } catch (IOException error) {
                toast(error.getMessage());
            }
        }));
        dialog.show();
    }

    private static final String ELEVENLABS_KEY_HINT =
        "Create a key with Speech to Text access in your ElevenLabs dashboard.";
    private static final String ASSEMBLYAI_KEY_HINT =
        "Copy the API key from the API Keys page of your AssemblyAI dashboard.";

    private static String keyHint(TranscriptionEngine engine) {
        return engine == TranscriptionEngine.ASSEMBLYAI ? ASSEMBLYAI_KEY_HINT : ELEVENLABS_KEY_HINT;
    }

    /** The one key entry dialog for every service: hidden text, no autofill, no screenshots, saved encrypted. */
    private void editApiKey(KeyVault vault, String hint, Runnable onSaved) {
        LinearLayout form = card(SURFACE, 0);
        add(form, label(hint, 14, MUTED, false), 0);
        EditText key = editor("", "API key", 1);
        key.setSingleLine(true);
        key.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        key.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO);
        key.setSaveEnabled(false);
        add(form, key, 10);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(vault.service + " API key").setView(form)
            .setNegativeButton("Cancel", null).setPositiveButton("Save key", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            try {
                vault.save(this, key.getText().toString().strip());
                key.getText().clear();
                dialog.dismiss();
                onSaved.run();
            } catch (IOException | RuntimeException error) {
                toast(error instanceof IOException ? error.getMessage() : "Could not save the " + vault.service + " key.");
            }
        }));
        dialog.show();
        dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
    }

    private void chooseSpeechModel(File recording, Transcript transcript) {
        if (openPendingPreview(recording)) return;
        SpeechModels[] choices = java.util.Arrays.stream(SpeechModels.values()).filter(model ->
            model.installed(this) && !model.title.equals(transcript.model)).toArray(SpeechModels[]::new);
        if (choices.length == 0) {
            new AlertDialog.Builder(this).setTitle("Choose another installed model")
                .setMessage("Install Enhanced English or Full English in Settings to try it on this recording.")
                .setNegativeButton("Cancel", null).setPositiveButton("Open Settings", (d, w) -> {
                    summaryPosition = scroll.getScrollY();
                    showSettings();
                }).show();
            return;
        }
        String[] labels = java.util.Arrays.stream(choices).map(model -> model.title).toArray(String[]::new);
        new AlertDialog.Builder(this).setTitle("Try another transcription model").setItems(labels,
            (dialog, index) -> reviewOrStartTranscription(recording, choices[index])).show();
    }

    /** Picks a template for a new summary, or for regenerating {@code replacing} when it isn't null. */
    private void choosePrompt(File recording, Transcript transcript, SummaryFiles.Entry replacing) {
        if (jobsBusy()) {
            toast("Wait for the current job to finish.");
            return;
        }
        SummaryEngine engine = SummaryEngine.selected(this);
        if (engine.cloud() && !engine.key.configured(this)) {
            editApiKey(engine.key, engine.keyHint, () -> choosePrompt(recording, transcript, replacing));
            return;
        }
        if (!engine.cloud() && !LocalSummaryModel.isInstalled(this)) {
            new AlertDialog.Builder(this).setTitle("Set up local summaries")
                .setMessage("Download the 1.6 GB model, then import it under Prompts.")
                .setNegativeButton("Cancel", null).setPositiveButton("Open Prompts", (dialog, which) -> showPrompts()).show();
            return;
        }
        try {
            File[] prompts = store.listPrompts();
            if (prompts.length == 0) {
                toast("Create or import a prompt first.");
                showPrompts();
                return;
            }
            LinearLayout form = card(SURFACE, 0);
            add(form, label(replacing == null ? "Choose a prompt" : "Regenerate " + replacing.label, 23, FOREST, true), 0);
            add(form, label("Summary by " + engine.label(this) + ". Change it in Settings.", 14, MUTED, false), 4);
            android.widget.RadioGroup choices = new android.widget.RadioGroup(this);
            choices.setOrientation(LinearLayout.VERTICAL);
            for (int index = 0; index < prompts.length; index++) {
                android.widget.RadioButton choice = new android.widget.RadioButton(this);
                choice.setId(index + 1);
                String name = NoteStore.name(prompts[index]);
                String hint = SummaryKind.forPrompt(prompts[index].getName()).pickerHint();
                choice.setText(hint.isEmpty() ? name : name + "\n" + hint);
                choice.setTextColor(INK);
                choice.setTextSize(15);
                choice.setButtonTintList(ColorStateList.valueOf(FOREST));
                choice.setMinimumHeight(dp(48));
                choices.addView(choice);
            }
            int preselect = -1;
            for (int index = 0; replacing != null && index < prompts.length; index++) {
                if (prompts[index].getName().equals(SummaryFiles.promptFilename(replacing))) preselect = index;
            }
            add(form, choices, 10);
            android.app.Dialog picker = bottomSheet(form);
            LinearLayout actions = row();
            addSheetAction(actions, button("Cancel", false, picker::dismiss));
            Button create = button(replacing == null ? "Create summary" : "Regenerate", true, () -> {
                int index = choices.indexOfChild(choices.findViewById(choices.getCheckedRadioButtonId()));
                if (index >= 0) {
                    picker.dismiss();
                    startSummary(recording, transcript, prompts[index], replacing);
                }
            });
            create.setEnabled(false);
            if (preselect >= 0) {
                choices.check(preselect + 1);
                create.setEnabled(true);
            }
            choices.setOnCheckedChangeListener((group, checked) -> create.setEnabled(checked > 0));
            addSheetAction(actions, create);
            add(form, actions, 10);
            picker.show();
            positionSheet(picker);
        } catch (IOException error) {
            toast("Could not open prompts.");
        }
    }

    private void startSummary(File recording, Transcript transcript, File prompt, SummaryFiles.Entry replacing) {
        if (jobsBusy()) return;
        try {
            String instructions = NoteStore.read(prompt);
            if (instructions.isBlank()) {
                toast("This prompt is empty.");
                return;
            }
            String source = NoteStore.read(NoteStore.transcriptFilename(recording));
            SummaryKind kind = SummaryKind.forPrompt(prompt.getName());
            File target = replacing == null
                ? SummaryFiles.newFile(recording, prompt.getName(), System.currentTimeMillis())
                : SummaryFiles.replacement(replacing, prompt.getName());
            if (LocalSummaries.start(this, recording, transcript, instructions, source, kind,
                SummaryEngine.selected(this), target, replacing == null ? null : replacing.file)) {
                showNote(recording, scroll.getScrollY());
            }
        } catch (IOException error) {
            toast("Could not start the summary.");
        }
    }

    private void openTranscript(File recording, int source) {
        summaryPosition = scroll.getScrollY();
        showTranscript(recording, false, false, "", Math.max(0, source / TURNS_PER_PAGE), source);
    }

    private void showTranscript(File recording, boolean preview, boolean editing, String query, int index, int selected) {
        open(Screen.TRANSCRIPT);
        note = recording;
        try {
            Transcript transcript = preview ? Transcript.readPreview(recording) : Transcript.read(recording);
            NoteStore.EntryTime entryTime = NoteStore.entryTime(recording);
            LinearLayout heading = row();
            heading.addView(label(preview ? "New transcript" : "Transcript", 29, FOREST, true),
                new LinearLayout.LayoutParams(0, -2, 1));
            spaced(heading, button("Search", false, () -> editTextSheet("Search transcript", "Words or speaker name", query, 1,
                value -> showTranscript(recording, preview, editing, value, 0, -1))));
            add(page, heading, 16);
            if (!transcript.model.isBlank()) add(page, label(transcript.model, 14, MUTED, false), 4);
            if (!transcript.attribution.isBlank()) add(page, label(transcript.attribution, 14, MUTED, false), 4);

            if (preview) {
                boolean hasSaved = Transcript.exists(recording);
                add(page, label(hasSaved ? "Review this version before replacing the saved transcript."
                    : "Review this version before saving the transcript.", 14, MUTED, false), 8);
                LinearLayout choices = row();
                if (hasSaved) choices.addView(button("View saved", false, () -> showTranscript(recording, false, false, "", 0, -1)));
                if (hasSaved) spaced(choices, button("Use new transcript", true, () -> acceptPreview(recording)));
                else choices.addView(button("Save transcript", true, () -> savePreview(recording)));
                add(page, choices, 10);
                add(page, button("Discard new transcript", false, () -> discardPreview(recording)), 8);
            } else {
                if (Transcript.hasPreview(recording)) {
                    add(page, button("Review new transcript", true,
                        () -> showTranscript(recording, true, false, "", 0, -1)), 10);
                }
                if (transcript.separateSpeakers) {
                    Button names = button("Name speakers", false,
                        () -> nameSpeakers(recording, transcript, editing, query, index, selected));
                    names.setEnabled(!summaryRunning(recording) && !transcript.speakerIds().isEmpty());
                    add(page, names, 10);
                }
                LinearLayout tools = row();
                Button edit = button(editing ? "Done editing" : "Edit transcript", false,
                    () -> showTranscript(recording, false, !editing, query, index, selected));
                edit.setEnabled(!summaryRunning(recording));
                tools.addView(edit);
                spaced(tools, button("Export text", false, () ->
                    export("text/plain", "Fieldnotes-transcript.txt", transcript.exportText(entryTime), null)));
                add(page, tools, 8);
            }

            java.util.List<Integer> matching = new java.util.ArrayList<>();
            String needle = query.toLowerCase(Locale.ROOT);
            for (int turnIndex = 0; turnIndex < transcript.turns.size(); turnIndex++) {
                Transcript.Turn turn = transcript.turns.get(turnIndex);
                String searchText = transcript.separateSpeakers ? transcript.speaker(turn.speaker) + " " + turn.text : turn.text;
                if (searchText.toLowerCase(Locale.ROOT).contains(needle)) {
                    matching.add(turnIndex);
                }
            }
            if (!query.isBlank()) {
                add(page, button("Clear search · " + matching.size() + " results", false,
                    () -> showTranscript(recording, preview, editing, "", 0, -1)), 8);
            }
            int lastPage = Math.max(0, (matching.size() - 1) / TURNS_PER_PAGE);
            int currentPage = Math.min(index, lastPage);
            if (matching.isEmpty()) add(page, label("No matching turns.", 15, MUTED, false), 12);
            if (lastPage > 0) transcriptPages(recording, preview, editing, query, currentPage, lastPage);

            add(page, label(entryTime.header(), 14, MUTED, true), 12);
            Runnable reopen = () -> showTranscript(recording, preview, editing, query, currentPage, selected);
            View highlighted = null;
            for (int ordinal = currentPage * TURNS_PER_PAGE;
                 ordinal < Math.min(matching.size(), (currentPage + 1) * TURNS_PER_PAGE); ordinal++) {
                int turnIndex = matching.get(ordinal);
                Transcript.Turn turn = transcript.turns.get(turnIndex);
                boolean active = turnIndex == selected;
                LinearLayout block = card(active ? MINT : SURFACE, BORDER);
                String time = turn.startMs >= 0 ? Transcript.timestamp(turn.startMs) : "";
                String turnHeading = time;
                if (transcript.separateSpeakers) {
                    turnHeading = (time.isEmpty() ? "" : time + "   ") + transcript.speaker(turn.speaker);
                }
                if (!turnHeading.isEmpty()) add(block, label(turnHeading, 16, FOREST, true), 0);
                add(block, label(turn.text, 16, INK, false), turnHeading.isEmpty() ? 0 : 5);
                if (transcript.separateSpeakers && (turn.overlap || turn.uncertain)) {
                    add(block, label(turn.overlap ? "Overlapping speech" : "Speaker uncertain", 13, MUTED, false), 5);
                }
                add(page, block, 8);
                if (!active && !editing) {
                    block.setFocusable(true);
                    block.setOnClickListener(view -> selectTurn(recording, preview, query, currentPage, turnIndex));
                }
                if (active || editing) {
                    if (active) highlighted = block;
                    LinearLayout actions = row();
                    if (turn.startMs >= 0) actions.addView(button("Play from " + time, false,
                        () -> playAt(NoteStore.audio(recording), turn.startMs, 0)));
                    if (!preview && transcript.separateSpeakers && !summaryRunning(recording)) {
                        Button change = button("Change speaker", false, () -> changeSpeaker(recording, transcript, turn, reopen));
                        if (actions.getChildCount() == 0) actions.addView(change);
                        else spaced(actions, change);
                    }
                    if (actions.getChildCount() != 0) add(block, actions, 7);
                    if (editing) {
                        add(block, button("Edit text", false, () -> editTextSheet("Edit turn", "Speech", turn.text, 3, value -> {
                            if (value.isBlank()) throw new IOException("Enter text before saving.");
                            String previous = turn.text;
                            turn.text = value;
                            try {
                                transcript.save(recording);
                            } catch (IOException error) {
                                turn.text = previous;
                                throw error;
                            }
                            int position = scroll.getScrollY();
                            reopen.run();
                            ScrollView view = scroll;
                            view.post(() -> view.scrollTo(0, position));
                        })), 6);
                    }
                }
            }
            if (lastPage > 0 && matching.size() > 1) transcriptPages(recording, preview, editing, query, currentPage, lastPage);
            if (highlighted != null) {
                View target = highlighted;
                ScrollView view = scroll;
                view.post(() -> view.scrollTo(0, target.getTop()));
            }
        } catch (IOException e) {
            add(page, label(e.getMessage(), 14, RED, false), 10);
        }
    }

    private void selectTurn(File recording, boolean preview, String query, int page, int turnIndex) {
        showTranscript(recording, preview, false, query, page, turnIndex);
    }

    private void transcriptPages(File recording, boolean preview, boolean editing, String query, int current, int last) {
        LinearLayout navigation = row();
        Button previous = button("Previous", false, () -> showTranscript(recording, preview, editing, query, current - 1, -1));
        previous.setEnabled(current > 0);
        navigation.addView(previous);
        TextView counter = label((current + 1) + " / " + (last + 1), 14, MUTED, false);
        counter.setGravity(Gravity.CENTER);
        navigation.addView(counter, new LinearLayout.LayoutParams(0, -2, 1));
        Button next = button("Next", false, () -> showTranscript(recording, preview, editing, query, current + 1, -1));
        next.setEnabled(current < last);
        navigation.addView(next);
        add(page, navigation, 10);
    }

    private void acceptPreview(File recording) {
        if (jobsBusy()) return;
        new AlertDialog.Builder(this).setTitle("Replace the saved transcript?")
            .setMessage("This replaces the old transcript text, names, and speaker corrections. Your saved summaries stay as written.")
            .setNegativeButton("Cancel", null).setPositiveButton("Replace", (dialog, which) -> savePreview(recording)).show();
    }

    private void savePreview(File recording) {
        if (jobsBusy()) return;
        try {
            Transcript.acceptPreview(recording);
            showTranscript(recording, false, false, "", 0, -1);
        } catch (IOException e) {
            toast("Could not save the transcript.");
        }
    }

    private void discardPreview(File recording) {
        new AlertDialog.Builder(this).setTitle("Discard the new transcript?")
            .setNegativeButton("Cancel", null).setPositiveButton("Discard", (dialog, which) -> {
                try {
                    Transcript.discardPreview(recording);
                    if (Transcript.exists(recording)) showTranscript(recording, false, false, "", 0, -1);
                    else showNote(recording, summaryPosition);
                } catch (IOException e) {
                    toast("Could not discard the new transcript.");
                }
            }).show();
    }

    private void nameSpeakers(File recording, Transcript transcript, boolean editing, String query, int index, int selected) {
        LinearLayout form = card(SURFACE, 0);
        add(form, label("Name speakers", 24, FOREST, true), 0);
        add(form, label("Names apply throughout this recording.", 14, MUTED, false), 5);
        java.util.Map<Integer, EditText> fields = new java.util.LinkedHashMap<>();
        for (int id : transcript.speakerIds()) {
            LinearLayout title = row();
            title.addView(label("Speaker " + id, 16, FOREST, true), new LinearLayout.LayoutParams(0, -2, 1));
            Transcript.Turn sample = bestSample(transcript, id);
            if (sample != null) spaced(title, button("Play sample", false, () -> playAt(NoteStore.audio(recording),
                sample.startMs, Math.min(6000, sample.endMs - sample.startMs))));
            add(form, title, 8);
            EditText field = editor(transcript.names.getOrDefault(id, ""), "Optional name", 1);
            field.setSingleLine(true);
            field.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(60)});
            fields.put(id, field);
            add(form, field, 3);
        }
        android.app.Dialog dialog = bottomSheet(form);
        LinearLayout actions = row();
        actions.addView(button("Cancel", false, dialog::dismiss), new LinearLayout.LayoutParams(0, -2, 1));
        Button save = button("Save names", true, () -> {
            try {
                for (java.util.Map.Entry<Integer, EditText> field : fields.entrySet()) {
                    String name = field.getValue().getText().toString().strip();
                    if (name.matches("(?s).*[\\p{Cntrl}:].*")) throw new IOException("Enter a name without line breaks or colons.");
                }
                java.util.Map<Integer, String> previous = new java.util.TreeMap<>(transcript.names);
                for (java.util.Map.Entry<Integer, EditText> field : fields.entrySet()) {
                    transcript.nameSpeaker(field.getKey(), field.getValue().getText().toString().strip());
                }
                try {
                    transcript.save(recording);
                } catch (IOException error) {
                    transcript.names.clear();
                    transcript.names.putAll(previous);
                    throw error;
                }
                dialog.dismiss();
                showTranscript(recording, false, editing, query, index, selected);
            } catch (IOException e) {
                toast(e.getMessage());
            }
        });
        addSheetAction(actions, save);
        add(form, actions, 16);
        dialog.setOnDismissListener(ignored -> stopPlayback());
        dialog.show();
        positionSheet(dialog);
    }

    private static Transcript.Turn bestSample(Transcript transcript, int speaker) {
        Transcript.Turn best = null;
        long score = Long.MIN_VALUE;
        for (Transcript.Turn turn : transcript.turns) {
            if (turn.speaker != speaker || turn.startMs < 0 || turn.endMs <= turn.startMs) continue;
            long candidate = Math.min(6000, turn.endMs - turn.startMs) - (turn.overlap || turn.uncertain ? 6000 : 0);
            if (candidate > score) {
                score = candidate;
                best = turn;
            }
        }
        return best;
    }

    private void changeSpeaker(File recording, Transcript transcript, Transcript.Turn turn, Runnable reopen) {
        LinearLayout form = card(SURFACE, 0);
        add(form, label("Change speaker", 24, FOREST, true), 0);
        String context = turn.startMs >= 0 ? "This turn only · " + Transcript.timestamp(turn.startMs) : "This turn only";
        add(form, label(context, 14, MUTED, false), 5);
        android.widget.RadioGroup options = new android.widget.RadioGroup(this);
        java.util.List<Integer> speakers = new java.util.ArrayList<>(transcript.speakerIds());
        speakers.add(0, 0);
        int newSpeaker = transcript.nextSpeaker();
        speakers.add(newSpeaker);
        for (int id : speakers) {
            android.widget.RadioButton choice = new android.widget.RadioButton(this);
            choice.setId(View.generateViewId());
            choice.setTag(id);
            choice.setText(id == newSpeaker ? "New speaker" : transcript.speaker(id));
            choice.setTextColor(INK);
            choice.setButtonTintList(ColorStateList.valueOf(FOREST));
            choice.setMinHeight(dp(48));
            options.addView(choice);
            if (id == turn.speaker) options.check(choice.getId());
        }
        add(form, options, 8);
        android.app.Dialog dialog = bottomSheet(form);
        LinearLayout actions = row();
        actions.addView(button("Cancel", false, dialog::dismiss), new LinearLayout.LayoutParams(0, -2, 1));
        addSheetAction(actions, button("Save", true, () -> {
            int previous = turn.speaker;
            boolean uncertain = turn.uncertain;
            try {
                turn.speaker = (int) options.findViewById(options.getCheckedRadioButtonId()).getTag();
                turn.uncertain = turn.speaker == 0;
                transcript.save(recording);
                dialog.dismiss();
                reopen.run();
            } catch (IOException e) {
                turn.speaker = previous;
                turn.uncertain = uncertain;
                toast("Could not save the speaker.");
            }
        }));
        add(form, actions, 12);
        dialog.show();
        positionSheet(dialog);
    }

    private android.app.Dialog bottomSheet(LinearLayout form) {
        android.app.Dialog dialog = new android.app.Dialog(this);
        dialog.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        ScrollView content = new ScrollView(this);
        content.setBackground(shape(SURFACE, 18, 0));
        content.addView(form);
        dialog.setContentView(content);
        dialog.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
        dialog.getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
            | android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        return dialog;
    }

    private void positionSheet(android.app.Dialog dialog) {
        dialog.getWindow().setGravity(Gravity.BOTTOM);
        dialog.getWindow().setLayout(-1, -2);
    }

    private void addSheetAction(LinearLayout row, Button button) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.setMarginStart(dp(8));
        row.addView(button, params);
    }

    private void showSettings() {
        open(Screen.SETTINGS);
        backLink("Settings", () -> {
            if (note != null) showNote(note, summaryPosition);
            else showHome();
        });
        add(page, label("Transcription engine", 29, FOREST, true), 20);
        add(page, label("Used by Transcribe audio. If a cloud engine hits a usage limit, Fieldnotes switches to "
            + "on-device transcription and tells you.", 16, MUTED, false), 6);
        TranscriptionEngine engine = TranscriptionEngine.selected(this);
        for (TranscriptionEngine choice : TranscriptionEngine.values()) {
            boolean keySaved = choice.cloud() && choice.vault().configured(this);
            LinearLayout engineCard = card(SURFACE, BORDER);
            add(page, engineCard, 12);
            settingsRadio(engineCard, choice == TranscriptionEngine.ELEVENLABS ? choice.title + " (default)"
                : choice.title, choice == engine, () -> {
                choice.select(this);
                showSettings();
            });
            String detail = choice == TranscriptionEngine.ON_DEVICE
                ? "Private and offline, using the model below."
                : keySaved ? "Sends recordings to " + choice.provider + " with your API key."
                : "No API key saved yet. Until you add one below, Fieldnotes transcribes on this phone.";
            add(engineCard, label(detail, 14, choice.cloud() && !keySaved && choice == engine ? RED : MUTED,
                false), 4);
        }

        add(page, label("On-device model", 24, FOREST, true), 22);
        add(page, label("Choose the model for on-device transcripts.", 15, MUTED, false), 5);
        speechStatus = label(SPEECH_MODEL.message(), 14, MUTED, false);
        if (!SPEECH_MODEL.message().isBlank()) add(page, speechStatus, 10);

        SpeechModels selected = SpeechModels.selected(this);
        for (SpeechModels model : SpeechModels.values()) {
            boolean installed = model.installed(this);
            LinearLayout modelCard = card(SURFACE, BORDER);
            add(page, modelCard, 12);
            settingsRadio(modelCard, model.title, model == selected, () -> {
                model.select(this);
                showSettings();
            }).setEnabled(installed && !SPEECH_MODEL.running());

            String download = model.downloadSize + (model == SpeechModels.SMALL ? " · Built in" : " download");
            add(modelCard, label(download, 15, MUTED, false), 2);
            if (installed) add(modelCard, label("Installed storage · " + model.storage(this), 14, MUTED, false), 5);
            else add(modelCard, label("Not installed", 14, MUTED, false), 5);
            add(modelCard, label("Runtime memory · " + model.memory, 13, MUTED, false), 5);

            if (model == SpeechModels.SMALL) continue;
            if (installed) {
                Button remove = button("Remove model", false, () -> confirmRemoveSpeechModel(model));
                remove.setEnabled(!jobsBusy());
                add(modelCard, remove, 9);
            } else {
                LinearLayout actions = row();
                actions.addView(button("Download", true, () -> openDownload(model.downloadUrl())));
                Button importZip = button("Import ZIP", false, () -> {
                    pendingSpeechModel = model;
                    startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                        .addCategory(Intent.CATEGORY_OPENABLE), IMPORT_SPEECH);
                });
                importZip.setEnabled(!jobsBusy());
                spaced(actions, importZip);
                add(modelCard, actions, 9);
            }
        }
        add(page, label("ElevenLabs Cloud", 24, FOREST, true), 22);
        add(page, label("The default transcription engine. Uses your own ElevenLabs API key.", 15, MUTED, false), 5);
        addKeyButtons(page, KeyVault.ELEVENLABS, ELEVENLABS_KEY_HINT, null, () -> {});
        add(page, label("AssemblyAI Cloud", 24, FOREST, true), 22);
        add(page, label("Universal speech-to-text (AssemblyAI-STT-3.7). Uses your own AssemblyAI API key. "
            + "Fieldnotes deletes each transcript from AssemblyAI after downloading it.", 15, MUTED, false), 5);
        addKeyButtons(page, KeyVault.ASSEMBLYAI, ASSEMBLYAI_KEY_HINT, null, () -> {});
        showSummarySettings();
        showExportFolderSettings();
        add(page, label("About", 24, FOREST, true), 22);
        add(page, label(AppVersion.label(this), 15, MUTED, false), 5);
    }

    private void showSummarySettings() {
        add(page, label("Summaries", 24, FOREST, true), 22);
        add(page, label("Choose who writes summaries for every prompt, including your own. A cloud model sends the "
            + "transcript, the prompt and the recording date to that company, and your account there is billed. "
            + "If a cloud summary fails, switch back to On-device here.", 15, MUTED, false), 5);
        SummaryEngine selected = SummaryEngine.selected(this);
        for (SummaryEngine engine : SummaryEngine.values()) {
            LinearLayout engineCard = card(SURFACE, BORDER);
            add(page, engineCard, 12);
            settingsRadio(engineCard, engine.cloud() ? engine.title : "On-device Qwen", engine == selected, () -> {
                if (engine.cloud() && !engine.key.configured(this)) {
                    editApiKey(engine.key, engine.keyHint, () -> {
                        engine.select(this);
                        showSettings();
                    });
                    showSettings();
                    return;
                }
                engine.select(this);
                showSettings();
            }).setEnabled(LocalSummaries.current == null);
            if (!engine.cloud()) {
                add(engineCard, label(LocalSummaryModel.isInstalled(this) ? "Private, runs on this phone."
                    : "Private, runs on this phone. Set up the model under Prompts.", 14, MUTED, false), 4);
                continue;
            }
            boolean hasKey = engine.key.configured(this);
            add(engineCard, label("Model · " + engine.model(this), 14, MUTED, false), 4);
            add(engineCard, label(hasKey ? "API key saved, encrypted on this phone." : "No API key saved.",
                14, MUTED, false), 4);
            addKeyButtons(engineCard, engine.key, engine.keyHint,
                button("Change model", false, () -> editSummaryModel(engine)), () -> {
                    if (SummaryEngine.selected(this) == engine) SummaryEngine.ON_DEVICE.select(this);
                });
        }
    }

    /** One settings choice: a bold radio button at the top of {@code card}. */
    private android.widget.RadioButton settingsRadio(LinearLayout card, String title, boolean checked, Runnable choose) {
        android.widget.RadioButton radio = new android.widget.RadioButton(this);
        radio.setText(title);
        radio.setTextColor(INK);
        radio.setTextSize(18);
        radio.setTypeface(Typeface.DEFAULT_BOLD);
        radio.setButtonTintList(ColorStateList.valueOf(FOREST));
        radio.setChecked(checked);
        radio.setOnClickListener(view -> choose.run());
        add(card, radio, 0);
        return radio;
    }

    /**
     * The key actions for any service: Add or Replace next to {@code extra} (may be null), then Remove when a key is
     * saved. {@code afterRemove} runs before Settings reopens.
     */
    private void addKeyButtons(LinearLayout parent, KeyVault vault, String hint, Button extra, Runnable afterRemove) {
        boolean hasKey = vault.configured(this);
        LinearLayout actions = row();
        actions.addView(button(hasKey ? "Replace API key" : "Add API key", false,
            () -> editApiKey(vault, hint, this::showSettings)));
        if (extra != null) spaced(actions, extra);
        add(parent, actions, 8);
        if (!hasKey) return;
        add(parent, button("Remove API key", false, () -> new AlertDialog.Builder(this)
            .setTitle("Remove the saved " + vault.service + " key?")
            .setNegativeButton("Cancel", null).setPositiveButton("Remove", (dialog, which) -> {
                vault.remove(this);
                afterRemove.run();
                showSettings();
            }).show()), 8);
    }

    private void editSummaryModel(SummaryEngine engine) {
        LinearLayout form = card(SURFACE, 0);
        add(form, label("Enter a model name from " + engine.key.service + ". The default is " + engine.defaultModel
            + ".", 14, MUTED, false), 0);
        EditText model = editor(engine.model(this), "Model", 1);
        model.setSingleLine(true);
        add(form, model, 10);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle(engine.title + " model").setView(form)
            .setNegativeButton("Cancel", null).setNeutralButton("Use default", (d, w) -> {
                engine.setModel(this, engine.defaultModel);
                showSettings();
            }).setPositiveButton("Save", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String value = model.getText().toString().strip();
            if (!SummaryEngine.validModel(value)) {
                toast("Enter a model name without spaces.");
                return;
            }
            engine.setModel(this, value);
            dialog.dismiss();
            showSettings();
        }));
        dialog.show();
    }

    private void openDownload(String url) {
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
        } catch (android.content.ActivityNotFoundException e) {
            toast("No browser is available to download the model.");
        }
    }

    private void importSpeechModel(SpeechModels model, Uri uri) {
        if (jobsBusy() || model.installed(this)) return;
        android.content.Context app = getApplicationContext();
        if (!SPEECH_MODEL.begin("Checking " + model.title + " ZIP…")) return;
        if (screen == Screen.SETTINGS) showSettings();
        new Thread(() -> {
            String result = "Could not import the transcription model.";
            try {
                model.importZip(app, uri, SPEECH_MODEL::update);
                result = model.title + " ready. You can delete the original ZIP from Downloads.";
            } catch (IOException | RuntimeException e) {
                if (e.getMessage() != null) result = e.getMessage();
            } finally {
                SPEECH_MODEL.finish(result);
            }
        }, "speech-model-import").start();
    }

    private void confirmRemoveSpeechModel(SpeechModels model) {
        new AlertDialog.Builder(this).setTitle("Remove " + model.title + "?")
            .setMessage("Fieldnotes will remove its installed copy. If this model is selected, Small English becomes active.")
            .setNegativeButton("Cancel", null).setPositiveButton("Remove", (dialog, which) -> {
                if (jobsBusy()) return;
                android.content.Context app = getApplicationContext();
                if (!SPEECH_MODEL.begin("Removing " + model.title + "…")) return;
                showSettings();
                new Thread(() -> {
                    String result = "Could not remove the model.";
                    try {
                        model.remove(app);
                        result = model.title + " removed.";
                    } catch (IOException | RuntimeException e) {
                        // The generic message above is shown.
                    } finally {
                        SPEECH_MODEL.finish(result);
                    }
                }, "speech-model-remove").start();
            }).show();
    }

    private void showPrompts() {
        open(Screen.PROMPTS);
        backLink("Recordings", this::showHome);
        add(page, label("Prompts", 32, INK, true), 8);
        boolean installed = LocalSummaryModel.isInstalled(this);
        modelStatus = label(installed ? "On-device Qwen summary model ready."
            : SUMMARY_MODEL.message().isBlank() ? "Download and import the 1.6 GB summary model once."
            : SUMMARY_MODEL.message(),
            15, MUTED, false);
        add(page, modelStatus, 8);
        if (!installed && !SUMMARY_MODEL.running()) {
            LinearLayout setup = row();
            setup.addView(button("Download model", false, () -> {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(LocalSummaryModel.DOWNLOAD_URL)));
                } catch (android.content.ActivityNotFoundException error) {
                    toast("Open the model link from the Fieldnotes release instructions.");
                }
            }));
            spaced(setup, button("Import model", true, () -> startActivityForResult(
                new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE), IMPORT_MODEL)));
            add(page, setup, 8);
        }
        LinearLayout actions = row();
        actions.addView(button("New prompt", true, () -> showPrompt(null, "", "")));
        spaced(actions, button("Import .md", false, () -> startActivityForResult(
            new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*").addCategory(Intent.CATEGORY_OPENABLE), IMPORT_PROMPT)));
        add(page, actions, 18);

        try {
            for (File file : store.listPrompts()) {
                String body = NoteStore.read(file);
                add(page, listItem(NoteStore.name(file), "Edit summary instructions",
                    () -> showPrompt(file, NoteStore.name(file), body)), 9);
            }
        } catch (IOException error) {
            toast("Could not read prompts.");
        }
    }

    private void showPrompt(File file, String title, String body) {
        open(Screen.PROMPT);
        backLink("Prompts", this::showPrompts);
        add(page, label(file == null ? "New prompt" : "Edit prompt", 30, INK, true), 8);
        EditText name = editor(title, "Prompt name", 1);
        name.setSingleLine(true);
        if (file == null) add(page, name, 13);
        else add(page, label(title, 17, INK, true), 12);
        add(page, label("Describe what to capture, how detailed it should be, and how to format the Markdown.", 14, MUTED, false), 12);
        EditText content = editor(body, "Summary instructions", 10);
        content.setTypeface(Typeface.MONOSPACE);
        add(page, content, 10);
        add(page, button("Save prompt", true, () -> {
            String value = content.getText().toString();
            String firstLine = name.getText().toString().trim();
            if (firstLine.isBlank() || !firstLine.matches("[\\p{L}\\p{N}][\\p{L}\\p{N} ._()&'-]{0,69}")) {
                toast("Enter a name using letters, numbers, or simple punctuation.");
                return;
            }
            if (value.isBlank()) {
                toast("Enter summary instructions.");
                return;
            }
            if (value.getBytes(StandardCharsets.UTF_8).length > PromptSummarizer.MAX_PROMPT_BYTES) {
                toast("Keep prompts under 6 KB so there is room for the transcript.");
                return;
            }
            try {
                File destination = file != null ? file : new File(store.prompts(), firstLine + ".md");
                if (file == null && destination.exists()) {
                    toast("A prompt already uses that name.");
                    return;
                }
                NoteStore.write(destination, value);
                showPrompts();
            } catch (IOException e) {
                toast("Could not save this prompt.");
            }
        }), 14);
        if (file != null) {
            Button remove = button("Delete prompt", false, () -> new AlertDialog.Builder(this)
                .setTitle("Delete this prompt?").setMessage(title).setNegativeButton("Cancel", null)
                .setPositiveButton("Delete", (d, w) -> {
                    if (file.delete()) showPrompts();
                    else toast("Could not delete this prompt.");
                }).show());
            remove.setTextColor(RED);
            add(page, remove, 9);
        }
    }

    /**
     * Asks before deleting. From the list the dialog names the recording and says whether its audio was saved to the
     * export folder: audio that never was gets a warning.
     */
    private void confirmDelete(File recording, String title, boolean fromList) {
        if (recording.equals(Transcription.current) || summaryRunning(recording)) {
            toast("Wait for the transcript or summary to finish, then delete.");
            return;
        }
        String message = "This removes its audio, transcript, and summaries from Fieldnotes. It can't be undone.";
        TextView badge = folderBadges.get(recording);
        if (fromList && badge != null && NoteStore.audio(recording).isFile()) {
            String where = AudioExportFolder.folder(this) == null ? null : AudioExportFolder.label(this);
            if (Boolean.TRUE.equals(badge.getTag())) message += "\n\nIts audio was already saved to your folder.";
            else message += where == null ? "\n\n\u26a0 This audio hasn't been saved to a folder."
                : "\n\n\u26a0 This audio hasn't been saved to your folder (" + where + ") yet.";
        }
        new AlertDialog.Builder(this).setTitle(title == null ? "Delete this recording?" : "Delete \u201c" + title + "\u201d?")
            .setMessage(message)
            .setNegativeButton("Cancel", null).setPositiveButton("Delete", (dialog, which) -> {
                if (recording.equals(Transcription.current) || summaryRunning(recording)) {
                    toast("Wait for the transcript or summary to finish, then delete.");
                    return;
                }
                stopPlayback();
                try {
                    NoteStore.deleteRecording(recording);
                    if (fromList) refreshHome();
                    else showHome();
                } catch (IOException e) {
                    toast(e.getMessage());
                }
            }).show();
    }

    private void play(File audio) {
        if (player != null) stopPlayback();
        else playAt(audio, 0, 0);
    }

    private void playAt(File audio, long startMs, long limitMs) {
        stopPlayback();
        try {
            player = new MediaPlayer();
            player.setDataSource(audio.getAbsolutePath());
            player.setOnPreparedListener(ready -> {
                if (ready != player) return;
                if (startMs > 0) {
                    ready.setOnSeekCompleteListener(seeked -> startPlayback(seeked, limitMs));
                    ready.seekTo(startMs, MediaPlayer.SEEK_CLOSEST);
                } else {
                    startPlayback(ready, limitMs);
                }
            });
            player.setOnCompletionListener(done -> stopPlayback());
            player.setOnErrorListener((failed, what, extra) -> {
                stopPlayback();
                toast("Could not play this audio.");
                return true;
            });
            player.prepareAsync();
        } catch (IOException | RuntimeException e) {
            stopPlayback();
            toast("Could not play this audio.");
        }
    }

    private void startPlayback(MediaPlayer ready, long limitMs) {
        if (ready != player) return;
        ready.start();
        if (playButton != null) playButton.setText("Stop audio");
        if (limitMs > 0) handler.postDelayed(() -> {
            if (ready == player) stopPlayback();
        }, limitMs);
    }

    private void stopPlayback() {
        if (player != null) {
            player.release();
            player = null;
        }
        if (playButton != null) playButton.setText("▷  Play audio");
    }

    private void showExportFolderSettings() {
        add(page, label("Audio export folder", 24, FOREST, true), 22);
        add(page, label("Save audio to folder, on each recording, saves its WAV here with one tap. "
            + "Names match Export audio as…", 15, MUTED, false), 5);
        LinearLayout folderCard = card(SURFACE, BORDER);
        add(page, folderCard, 12);
        boolean chosen = AudioExportFolder.folder(this) != null;
        boolean lost = AudioExportFolder.lost(this);
        String status = chosen ? AudioExportFolder.label(this)
            : lost ? "Fieldnotes lost access to " + AudioExportFolder.label(this) + ". Choose it again."
            : "No folder chosen yet.";
        add(folderCard, label(status, 15, lost ? RED : chosen ? INK : MUTED, chosen), 0);
        LinearLayout actions = row();
        actions.addView(button(chosen || lost ? "Change folder" : "Choose folder", true, () -> chooseExportFolder(null)));
        if (chosen || lost) spaced(actions, button("Clear", false, () -> {
            AudioExportFolder.clear(this);
            showSettings();
        }));
        add(folderCard, actions, 9);
    }

    /** Opens the folder picker; after a pick, saves {@code recording} there when it isn't null. */
    private void chooseExportFolder(File recording) {
        pendingFolderExport = recording;
        try {
            startActivityForResult(AudioExportFolder.picker(), EXPORT_FOLDER);
        } catch (RuntimeException e) {
            pendingFolderExport = null;
            toast("Could not open the folder picker.");
        }
    }

    private void saveAudioToFolder(File recording) {
        Uri folder = AudioExportFolder.folder(this);
        if (folder == null) {
            boolean lost = AudioExportFolder.lost(this);
            new AlertDialog.Builder(this).setTitle(lost ? "Choose the export folder again" : "Choose an export folder")
                .setMessage(lost
                    ? "Fieldnotes can no longer write to " + AudioExportFolder.label(this) + ". Pick it again, or pick another folder."
                    : "Pick the folder once. After that, Save audio to folder saves there with one tap. "
                        + "You can change it in Settings.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Choose folder", (d, w) -> chooseExportFolder(recording)).show();
            return;
        }
        if (savingToFolder) return;
        File audio = NoteStore.audio(recording);
        if (!audio.isFile()) {
            toast("This recording has no audio to save.");
            return;
        }
        String name = audioExportName(recording);
        String where = AudioExportFolder.label(this);
        android.content.Context app = getApplicationContext();
        savingToFolder = true;
        if (screen == Screen.NOTE && recording.equals(note)) showNote(recording, scroll.getScrollY());
        new Thread(() -> {
            String message;
            try {
                String saved = AudioExportFolder.save(app, folder, audio, name);
                message = "Saved to " + where + " as " + saved;
                try {
                    FolderCopies.remember(recording, folder.toString(), saved);
                } catch (IOException noted) {
                    android.util.Log.w("Fieldnotes", "Could not note the folder save", noted);
                }
            } catch (IOException | RuntimeException e) {
                message = e.getMessage() == null ? "Could not save the audio to the export folder." : e.getMessage();
            }
            String result = message;
            runOnUiThread(() -> {
                savingToFolder = false;
                if (isDestroyed()) return;
                toast(result);
                if (screen == Screen.NOTE && recording.equals(note)) showNote(recording, scroll.getScrollY());
            });
        }, "folder-export").start();
    }

    private void exportSummary(File recording, File summaryFile) {
        try {
            String summary = NoteStore.read(summaryFile);
            if (TaskMarkdown.isSavedChecklist(summary)) {
                export("text/markdown", "Fieldnotes-tasks.md", exportedSummary(recording, summary), null);
            } else {
                export("text/markdown", SummaryMarkdown.exportName(summary), exportedSummary(recording, summary), null);
            }
        } catch (IOException e) {
            toast("Could not read the summary.");
        }
    }

    /** The same Markdown that Export .md saves, as text for another app. */
    private void shareSummary(File recording, File summaryFile) {
        try {
            String summary = NoteStore.read(summaryFile);
            String subject = SummaryMarkdown.exportName(summary).replaceFirst("\\.md$", "");
            Intent send = new Intent(Intent.ACTION_SEND).setType("text/plain")
                .putExtra(Intent.EXTRA_SUBJECT, subject)
                .putExtra(Intent.EXTRA_TEXT, exportedSummary(recording, summary));
            startActivity(Intent.createChooser(send, null));
        } catch (IOException e) {
            toast("Could not read the summary.");
        } catch (android.content.ActivityNotFoundException error) {
            toast("No app is available to share this summary.");
        }
    }

    private static String exportedSummary(File recording, String summary) throws IOException {
        if (!TaskMarkdown.isSavedChecklist(summary)) return TranscriptCommitments.forExport(summary);
        String name = NoteStore.read(NoteStore.displayName(recording));
        return TaskMarkdown.forExport(summary, NoteStore.entryTime(recording).date(), name);
    }

    private static String audioExportName(File recording) {
        try {
            return NoteStore.entryTime(recording)
                .audioExportName(NoteStore.read(NoteStore.displayName(recording)));
        } catch (IOException | RuntimeException e) {
            return AudioExportName.UNDATED;
        }
    }

    private void export(String type, String name, String text, File audio) {
        File staged = null;
        try {
            if (audio == null) {
                staged = File.createTempFile("fieldnotes-export-", ".tmp", getCacheDir());
                Files.write(staged.toPath(), text.getBytes(StandardCharsets.UTF_8));
            }
            exportSource = audio == null ? staged : audio;
            exportStaged = audio == null;
            Intent picker = new Intent(Intent.ACTION_CREATE_DOCUMENT).setType(type)
                .addCategory(Intent.CATEGORY_OPENABLE).putExtra(Intent.EXTRA_TITLE, name);
            startActivityForResult(picker, EXPORT_DOCUMENT);
        } catch (IOException | RuntimeException e) {
            if (staged != null) staged.delete();
            exportSource = null;
            exportStaged = false;
            toast("Could not open the file picker.");
        }
    }

    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        Uri uri = result == RESULT_OK && data != null ? data.getData() : null;
        if (request == IMPORT_PROMPT && uri != null) importPrompt(uri);
        if (request == IMPORT_WAV && uri != null) importWave(uri);
        if (request == PHONE_AUDIO_CONSENT) {
            if (result == RESULT_OK && data != null) {
                startRecordingService(new Intent(this, RecordingService.class)
                    .putExtra(RecordingService.EXTRA_SOURCE, pendingSource.name())
                    .putExtra(RecordingService.EXTRA_PROJECTION_RESULT, result)
                    .putExtra(RecordingService.EXTRA_PROJECTION_DATA, data));
            } else {
                toast("Phone audio recording canceled.");
            }
        }
        if (request == IMPORT_MODEL && uri != null) importSummaryModel(uri);
        if (request == IMPORT_SPEECH) {
            if (uri != null && pendingSpeechModel != null) importSpeechModel(pendingSpeechModel, uri);
            pendingSpeechModel = null;
        }
        if (request == EXPORT_FOLDER) {
            File recording = pendingFolderExport;
            pendingFolderExport = null;
            if (uri != null) {
                try {
                    AudioExportFolder.choose(this, uri);
                } catch (RuntimeException e) {
                    toast("Fieldnotes could not keep access to that folder. Try another one.");
                    return;
                }
                if (recording != null) saveAudioToFolder(recording);
                else if (screen == Screen.SETTINGS) showSettings();
            }
        }
        if (request == EXPORT_DOCUMENT) {
            if (uri != null) writeExport(uri, exportSource, exportStaged);
            else if (exportStaged && exportSource != null) exportSource.delete();
            exportSource = null;
            exportStaged = false;
        }
    }

    private void importWave(Uri uri) {
        android.content.Context app = getApplicationContext();
        File cache = app.getCacheDir();
        NoteStore notes = store;
        toast("Importing audio…");
        new Thread(() -> {
            File staged = null;
            File recording = null;
            try {
                staged = File.createTempFile("fieldnotes-import-", ".wav", cache);
                AudioImport.convert(app, uri, staged);
                recording = notes.newRecording(true, AudioImport.recordedAt(app, uri));
                Files.move(staged.toPath(), NoteStore.audio(recording).toPath(),
                    java.nio.file.StandardCopyOption.ATOMIC_MOVE);
                File saved = recording;
                runOnUiThread(() -> {
                    if (!isFinishing() && !isDestroyed() && screen == Screen.HOME) showNote(saved);
                    else if (!isDestroyed()) toast("Audio imported.");
                });
            } catch (IOException | RuntimeException error) {
                if (recording != null && !NoteStore.audio(recording).exists()) {
                    try {
                        NoteStore.deleteRecording(recording);
                    } catch (IOException cleanupError) {
                        android.util.Log.w("Fieldnotes", "Could not clean up the failed import", cleanupError);
                    }
                }
                String reason = error.getMessage();
                runOnUiThread(() -> {
                    if (!isDestroyed()) toast(reason == null ? "Could not import this audio file." : reason);
                });
            } finally {
                if (staged != null) staged.delete();
            }
        }, "recording-import").start();
    }

    private void importSummaryModel(Uri uri) {
        if (LocalSummaryModel.isInstalled(this)) return;
        android.content.Context app = getApplicationContext();
        if (!SUMMARY_MODEL.begin("Importing and checking the model…")) return;
        showPrompts();
        new Thread(() -> {
            String result = "Could not import the summary model.";
            try {
                LocalSummaryModel.install(app, uri, percent -> SUMMARY_MODEL.update("Importing model… " + percent + "%"));
                result = "On-device summary model ready.";
            } catch (IOException | RuntimeException error) {
                if (error.getMessage() != null) result = error.getMessage();
            } finally {
                SUMMARY_MODEL.finish(result);
            }
        }, "local-model-import").start();
    }

    private void importPrompt(Uri uri) {
        try (InputStream input = getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException();
            byte[] data = input.readNBytes(PromptSummarizer.MAX_PROMPT_BYTES + 1);
            if (data.length > PromptSummarizer.MAX_PROMPT_BYTES) {
                toast("Choose a UTF-8 Markdown prompt no larger than 6 KB.");
                return;
            }
            String content = StandardCharsets.UTF_8.newDecoder().decode(java.nio.ByteBuffer.wrap(data)).toString();
            showPrompt(null, "", content.replaceFirst("^\\uFEFF", ""));
        } catch (IOException | RuntimeException e) {
            toast("Could not open the prompt as UTF-8 Markdown.");
        }
    }

    private void writeExport(Uri uri, File source, boolean staged) {
        if (source == null) {
            toast("Open the recording and start the export again.");
            return;
        }
        new Thread(() -> {
            try (OutputStream output = getContentResolver().openOutputStream(uri, "wt")) {
                if (output == null) throw new IOException();
                Files.copy(source.toPath(), output);
            } catch (IOException | RuntimeException e) {
                runOnUiThread(() -> toast("Could not save the export."));
                return;
            } finally {
                if (staged) source.delete();
            }
            runOnUiThread(() -> toast("Export saved."));
        }, "document-export").start();
    }

    private void backLink(String text, Runnable click) {
        Button back = button("‹  " + text, false, click);
        page.addView(back, new LinearLayout.LayoutParams(-2, -2));
    }

    private LinearLayout card(int color, int stroke) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(shape(color, 19, stroke));
        card.setPadding(dp(16), dp(16), dp(16), dp(16));
        return card;
    }

    private LinearLayout listItem(String title, String subtitle, Runnable click) {
        LinearLayout item = card(SURFACE, BORDER);
        item.setBackground(ripple(SURFACE, 16, BORDER));
        item.setFocusable(true);
        item.setOnClickListener(v -> click.run());
        add(item, label(title, 16, INK, true), 0);
        if (!subtitle.isBlank()) add(item, label(subtitle, 13, MUTED, false), 4);
        return item;
    }

    private LinearLayout row() {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        return row;
    }

    private void add(LinearLayout parent, View view, int top) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.topMargin = dp(top);
        parent.addView(view, params);
    }

    private void spaced(LinearLayout row, View view) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.setMarginStart(dp(8));
        row.addView(view, params);
    }

    private TextView label(String value, int size, int color, boolean strong) {
        TextView label = new TextView(this);
        label.setText(value);
        label.setTextColor(color);
        label.setTextSize(size);
        if (strong) label.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        label.setLineSpacing(dp(2), 1);
        return label;
    }

    private Button button(String title, boolean primary, Runnable click) {
        Button button = new Button(this);
        button.setAllCaps(false);
        button.setText(title);
        button.setTextColor(primary ? SURFACE : INK);
        button.setTextSize(14);
        button.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        button.setMinimumWidth(0);
        button.setMinWidth(0);
        button.setMinimumHeight(dp(48));
        button.setPadding(dp(13), dp(8), dp(13), dp(8));
        button.setStateListAnimator(null);
        button.setBackground(ripple(primary ? FOREST : MINT, 11, 0));
        button.setOnClickListener(view -> click.run());
        return button;
    }

    private EditText editor(String value, String hint, int minLines) {
        EditText field = new EditText(this);
        field.setTextColor(INK);
        field.setHintTextColor(MUTED);
        field.setTextSize(15);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
            | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setGravity(Gravity.TOP | Gravity.START);
        field.setMinLines(minLines);
        field.setText(value);
        field.setHint(hint);
        field.setPadding(dp(11), dp(11), dp(11), dp(11));
        field.setBackground(shape(SURFACE, 10, BORDER));
        return field;
    }

    private GradientDrawable shape(int color, int radius, int stroke) {
        GradientDrawable shape = new GradientDrawable();
        shape.setColor(color);
        shape.setCornerRadius(dp(radius));
        if (stroke != 0) shape.setStroke(dp(1), stroke);
        return shape;
    }

    private RippleDrawable ripple(int color, int radius, int stroke) {
        return new RippleDrawable(ColorStateList.valueOf(0x2289ac97), shape(color, radius, stroke), null);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private static String duration(long seconds) {
        if (seconds < 3600) return String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60);
        return String.format(Locale.US, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
    }

    private void toast(String text) {
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }
}
