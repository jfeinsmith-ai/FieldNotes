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
    private static final int TURNS_PER_PAGE = 50;

    private final Handler handler = new Handler(android.os.Looper.getMainLooper());
    private NoteStore store;
    private LinearLayout page;
    private ScrollView scroll;
    private int summaryPosition;
    private SpeechModels pendingSpeechModel;
    private TextView speechStatus;
    private static volatile boolean speechModelBusy;
    private static volatile String speechModelMessage = "";
    private boolean sawSpeechModelBusy;
    private String seenSpeechModelMessage = "";
    private File note;
    private enum Screen { HOME, NOTE, TRANSCRIPT, SETTINGS, PROMPTS, PROMPT }
    private Screen screen;
    private TextView recordTime;
    private TextView recordStatus;
    private Button recordButton;
    private TextView jobStatus;
    private TextView summaryStatus;
    private Button summaryButton;
    private Button transcribeButton;
    private TextView modelStatus;
    private LocalSummaries.Job seenSummary = LocalSummaries.finished;
    private static volatile boolean installingModel;
    private static volatile String modelMessage = "";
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

    private final Runnable poll = new Runnable() {
        @Override public void run() {
            refreshStatus();
            handler.postDelayed(this, 250);
        }
    };

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setDecorFitsSystemWindows(false);
        store = new NoteStore(this);
        if (state != null) {
            String path = state.getString("exportSource");
            if (path != null) exportSource = new File(path);
            exportStaged = state.getBoolean("exportStaged");
            String model = state.getString("pendingSpeechModel");
            if (model != null) pendingSpeechModel = SpeechModels.valueOf(model);
            String recording = state.getString("note");
            if (recording != null) note = new File(recording);
            summaryPosition = state.getInt("summaryPosition");
            String destination = state.getString("screen");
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
        showHome();
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        if (exportSource != null) out.putString("exportSource", exportSource.getAbsolutePath());
        out.putBoolean("exportStaged", exportStaged);
        if (pendingSpeechModel != null) out.putString("pendingSpeechModel", pendingSpeechModel.name());
        if (note != null) out.putString("note", note.getAbsolutePath());
        out.putString("screen", screen.name());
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

    @Override public void onBackPressed() {
        if (screen == Screen.PROMPT) showPrompts();
        else if (screen == Screen.TRANSCRIPT || screen == Screen.SETTINGS && note != null) showNote(note, summaryPosition);
        else if (screen != Screen.HOME) showHome();
        else super.onBackPressed();
    }

    private void open(Screen destination) {
        stopPlayback();
        screen = destination;
        recordTime = null;
        recordStatus = null;
        recordButton = null;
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
            return window;
        });
        setContentView(shell);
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

        LinearLayout recorder = card(FOREST, 0);
        add(page, recorder, 24);
        add(recorder, label("Audio recorder", 22, SURFACE, true), 0);
        recordTime = label("00:00", 49, SURFACE, false);
        recordTime.setTypeface(Typeface.MONOSPACE);
        add(recorder, recordTime, 6);
        recordStatus = label("Ready to record", 14, 0xffd3e7d8, false);
        add(recorder, recordStatus, 6);
        recordButton = button("Start recording", false, this::pressRecord);
        add(recorder, recordButton, 17);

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
        try {
            File[] recordings = store.listRecordings(RecordingService.active);
            if (recordings.length == 0) {
                LinearLayout empty = card(SURFACE, BORDER);
                add(page, empty, 10);
                add(empty, label("No recordings yet", 16, INK, true), 0);
                add(empty, label("Your saved audio, transcripts, and summaries will appear here.", 14, MUTED, false), 6);
            }
            for (File recording : recordings) {
                String state = NoteStore.summary(recording).isFile() ? "Summary ready"
                    : Transcript.exists(recording) ? "Transcript ready" : "Audio saved";
                String date = NoteStore.entryTime(recording).display();
                String name = NoteStore.read(NoteStore.displayName(recording));
                LinearLayout item = listItem(name.isBlank() ? date : name,
                    (name.isBlank() ? "" : date + "  ·  ") + duration(Wave.seconds(NoteStore.audio(recording)))
                        + "  ·  " + state,
                    () -> showNote(recording));
                item.getChildAt(0).setOnClickListener(view -> showNote(recording));
                allowRename(item.getChildAt(0), recording, () -> {
                    int position = scroll.getScrollY();
                    showHome();
                    ScrollView view = scroll;
                    view.post(() -> view.scrollTo(0, position));
                });
                add(page, item, 8);
            }
        } catch (IOException e) {
            add(page, label(e.getMessage(), 14, RED, false), 10);
        }
        updateRecorder();
    }

    private void pressRecord() {
        if (RecordingService.running) {
            stopPending = true;
            startService(new Intent(this, RecordingService.class).setAction(RecordingService.STOP));
            updateRecorder();
            return;
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, MIC_PERMISSION);
        } else {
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
        try {
            RecordingService.error = null;
            lastError = null;
            startPending = true;
            startForegroundService(new Intent(this, RecordingService.class));
            updateRecorder();
        } catch (RuntimeException e) {
            startPending = false;
            updateRecorder();
            toast("Could not start the microphone.");
        }
    }

    @Override public void onRequestPermissionsResult(int request, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(request, permissions, results);
        if (request == MIC_PERMISSION && results.length > 0) {
            if (results[0] == PackageManager.PERMISSION_GRANTED) requestNotificationOrRecord();
            else toast("Allow microphone access in Android settings to record audio.");
        }
        if (request == NOTIFICATION_PERMISSION) startRecording();
    }

    private void updateRecorder() {
        if (recordButton == null) return;
        boolean recording = RecordingService.running;
        long start = RecordingService.startedAt;
        recordTime.setText(duration(start == 0 ? 0 : (SystemClock.elapsedRealtime() - start) / 1000));
        recordStatus.setText(stopPending ? "Saving recording…"
            : startPending || recording && start == 0 ? "Opening microphone…"
            : recording ? "Recording" : "Ready to record");
        recordButton.setText(recording ? "Stop recording" : "Start recording");
        recordButton.setEnabled(!startPending && !stopPending);
    }

    private void refreshStatus() {
        boolean recording = RecordingService.running;
        if (recording || RecordingService.error != null) startPending = false;
        if (!recording) stopPending = false;
        if (RecordingService.error != null && !RecordingService.error.equals(lastError)) {
            lastError = RecordingService.error;
            toast(lastError);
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

        if (screen == Screen.SETTINGS && (sawSpeechModelBusy != speechModelBusy
            || !seenSpeechModelMessage.equals(speechModelMessage))) {
            boolean changed = sawSpeechModelBusy != speechModelBusy;
            sawSpeechModelBusy = speechModelBusy;
            seenSpeechModelMessage = speechModelMessage;
            if (changed || speechStatus == null || speechStatus.getParent() == null) showSettings();
            else speechStatus.setText(speechModelMessage);
        }
        if (screen == Screen.NOTE && !jobsBusy()) {
            if (transcribeButton != null) transcribeButton.setEnabled(true);
            if (summaryButton != null) summaryButton.setEnabled(true);
        }

        LocalSummaries.Job summaryJob = LocalSummaries.current;
        LocalSummaries.Job completed = LocalSummaries.finished;
        if (summaryStatus != null && summaryJob != null) {
            summaryStatus.setText(note.equals(summaryJob.recording) ? summaryJob.message
                : "Another recording is being summarized.");
        }
        if (summaryJob == null && completed != null && seenSummary != completed) {
            seenSummary = completed;
            if (screen == Screen.HOME && completed.saved) showHome();
            if (screen == Screen.SETTINGS) showSettings();
            if (screen == Screen.NOTE && completed.recording.equals(note)) {
                showNote(note, scroll.getScrollY());
                toast(completed.message);
            } else if (screen == Screen.NOTE) {
                if (summaryButton != null) summaryButton.setEnabled(true);
                if (summaryStatus != null) summaryStatus.setText("Generated on this device.");
                if (transcribeButton != null) transcribeButton.setEnabled(Transcription.current == null);
            }
        }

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
            String summary = NoteStore.read(NoteStore.summary(recording));
            boolean transcribing = recording.equals(Transcription.current);
            boolean generating = summaryRunning(recording);
            String name = NoteStore.read(NoteStore.displayName(recording));
            String title = name.isBlank() ? SummaryMarkdown.recordingTitle(summary, "Recording") : name;
            TextView heading = label(title, 29, FOREST, true);
            allowRename(heading, recording, () -> showNote(recording, scroll.getScrollY()));
            add(page, heading, 18);
            add(page, label(NoteStore.entryTime(recording).display(), 15, MUTED, false), 5);
            LinearLayout audioActions = row();
            playButton = button("▷  Play audio", false, () -> play(audio));
            audioActions.addView(playButton);
            spaced(audioActions, label(duration(Wave.seconds(audio)), 15, MUTED, false));
            add(page, audioActions, 10);

            more.setOnClickListener(view -> {
                android.widget.PopupMenu menu = new android.widget.PopupMenu(this, more);
                boolean ready = !transcript.turns.isEmpty();
                if (ready) menu.getMenu().add("Jump to transcript").setOnMenuItemClickListener(item -> {
                    openTranscript(recording, -1);
                    return true;
                });
                if (ready && !summary.isBlank()) {
                    menu.getMenu().add("Regenerate summary").setEnabled(!jobsBusy()).setOnMenuItemClickListener(item -> {
                        new AlertDialog.Builder(this).setTitle("Replace this summary?")
                            .setMessage("A successful regeneration replaces your saved edits.")
                            .setNegativeButton("Cancel", null)
                            .setPositiveButton("Continue", (dialog, which) -> choosePrompt(recording, transcript)).show();
                        return true;
                    });
                }
                if (ready) {
                    menu.getMenu().add("Re-transcribe audio").setEnabled(!jobsBusy())
                        .setOnMenuItemClickListener(item -> {
                            SpeechModels model = java.util.Arrays.stream(SpeechModels.values())
                                .filter(choice -> choice.title.equals(transcript.model) && choice.installed(this))
                                .findFirst().orElseGet(() -> SpeechModels.selected(this));
                            if (!openPendingPreview(recording)) {
                                boolean cloudFirst = TranscriptionEngine.selected(this) == TranscriptionEngine.ELEVENLABS;
                                String device = "On-device · " + model.title;
                                new AlertDialog.Builder(this).setTitle("Transcription engine")
                                    .setItems(cloudFirst ? new String[]{"ElevenLabs Cloud", device}
                                            : new String[]{device, "ElevenLabs Cloud"},
                                        (dialog, choice) -> {
                                            if ((choice == 0) == cloudFirst) showCloudOptions(recording);
                                            else reviewOrStartTranscription(recording, model);
                                        }).setNegativeButton("Cancel", null).show();
                            }
                            return true;
                        });
                    menu.getMenu().add("Try another transcription model").setEnabled(!jobsBusy())
                        .setOnMenuItemClickListener(item -> { chooseSpeechModel(recording, transcript); return true; });
                }
                menu.getMenu().add("Export audio").setOnMenuItemClickListener(item -> {
                    export("audio/wav", "Fieldnotes-audio.wav", null, audio);
                    return true;
                });
                menu.getMenu().add("Source filename").setEnabled(!generating).setOnMenuItemClickListener(item -> {
                    editSourceFilename(recording);
                    return true;
                });
                menu.getMenu().add("Delete recording").setEnabled(!transcribing && !generating)
                    .setOnMenuItemClickListener(item -> { confirmDelete(recording); return true; });
                menu.show();
            });

            LinearLayout summaryHeader = row();
            summaryHeader.addView(label("Summary", 23, FOREST, true), new LinearLayout.LayoutParams(0, -2, 1));
            if (!summary.isBlank()) {
                Button edit = button("Edit", false, () -> editSummary(recording, summary));
                edit.setEnabled(!generating);
                spaced(summaryHeader, edit);
                spaced(summaryHeader, button("Export .md", true, () -> exportSummary(recording)));
            }
            add(page, summaryHeader, 23);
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
                    summaryStatus = label(job == null ? "Finishing summary…" : job.message, 16, INK, true);
                    add(status, summaryStatus, 0);
                    if (job != null) add(status, button("Cancel", false, job::cancel), 10);
                } else if (transcript.turns.isEmpty()) {
                    android.widget.Switch separate = separateSpeakersSwitch();
                    add(status, separate, 0);
                    TranscriptionEngine engine = TranscriptionEngine.selected(this);
                    boolean hasKey = ElevenLabsKey.configured(this);
                    String using = TranscriptionEngine.effective(engine, hasKey) == TranscriptionEngine.ELEVENLABS
                        ? "Uses ElevenLabs Cloud."
                        : engine == TranscriptionEngine.ELEVENLABS
                        ? "No ElevenLabs key saved, so this uses " + SpeechModels.selected(this).title + " on this phone."
                        : "Uses " + SpeechModels.selected(this).title + " on this phone.";
                    add(status, label(using, 14, MUTED, false), 8);
                    transcribeButton = button("Transcribe audio", true,
                        () -> transcribeWithDefault(recording, separate.isChecked()));
                    transcribeButton.setEnabled(!jobsBusy());
                    add(status, transcribeButton, 10);
                    if (engine == TranscriptionEngine.ELEVENLABS) {
                        add(status, button("ElevenLabs with keywords", false, () -> showCloudOptions(recording)), 8);
                        add(status, button("Transcribe on this phone instead", false, () -> {
                            if (!openPendingPreview(recording)) {
                                startTranscription(recording, SpeechModels.selected(this), false, separate.isChecked());
                            }
                        }), 8);
                    } else {
                        add(status, button("ElevenLabs Cloud", false, () -> showCloudOptions(recording)), 8);
                    }
                } else {
                    add(status, label("Transcript ready.", 17, INK, true), 0);
                    summaryButton = button("Create summary", true, () -> choosePrompt(recording, transcript));
                    summaryButton.setEnabled(!jobsBusy());
                    add(status, summaryButton, 10);
                }
            }

            if (!summary.isBlank()) renderSummary(recording, summary, transcript);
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

    private void renderSummary(File recording, String markdown, Transcript transcript) {
        LinearLayout rendered = card(SURFACE, BORDER);
        add(page, rendered, 10);
        String[] lines = SummaryMarkdown.body(markdown).replaceFirst("^# [^\\r\\n]+\\R", "").split("\\R", -1);
        for (int i = 0; i < lines.length; i++) {
            String raw = lines[i].strip();
            if (raw.isBlank()) continue;
            java.util.regex.Matcher reference = TranscriptCommitments.SOURCE.matcher(raw);
            int source = reference.find() ? transcript.sourceIndex(reference.group(1)) : -1;
            String line = TranscriptCommitments.forExport(raw);
            if (line.matches("^#{1,6}\\s+.+")) {
                int level = line.indexOf(' ');
                add(rendered, label(line.substring(level + 1), level <= 2 ? 20 : 17, FOREST, true),
                    rendered.getChildCount() == 0 ? 0 : 16);
            } else if (line.matches("^[-*+] \\[([ xX])\\] .+")) {
                android.widget.CheckBox task = new android.widget.CheckBox(this);
                task.setTextColor(INK);
                task.setTextSize(15);
                task.setButtonTintList(ColorStateList.valueOf(FOREST));
                task.setText(inlineMarkdown(line.substring(6)));
                task.setChecked(line.charAt(3) != ' ');
                task.setEnabled(!summaryRunning(recording));
                final int lineIndex = i;
                task.setOnClickListener(view -> {
                    String saved = lines[lineIndex];
                    lines[lineIndex] = saved.replaceFirst("\\[[ xX]\\]", task.isChecked() ? "[x]" : "[ ]");
                    try {
                        String previousBody = SummaryMarkdown.body(markdown);
                        String prefix = markdown.stripLeading().substring(0, markdown.stripLeading().length() - previousBody.length());
                        java.util.regex.Matcher heading = java.util.regex.Pattern.compile("^# [^\\r\\n]+\\R").matcher(previousBody);
                        if (heading.find()) prefix += heading.group();
                        NoteStore.write(NoteStore.summary(recording), prefix + String.join("\n", lines));
                    } catch (IOException error) {
                        lines[lineIndex] = saved;
                        task.setChecked(!task.isChecked());
                        toast("Could not save the action item.");
                    }
                });
                // Every checkbox task gets Share, whichever template wrote it.
                LinearLayout taskRow = row();
                taskRow.addView(task, new LinearLayout.LayoutParams(0, -2, 1));
                Button share = button("Share", false, () -> shareTask(task.getText().toString()));
                share.setContentDescription("Share task: " + task.getText());
                spaced(taskRow, share);
                add(rendered, taskRow, 6);
                if (source >= 0 && transcript.turns.get(source).startMs >= 0) {
                    String time = Transcript.timestamp(transcript.turns.get(source).startMs);
                    Button viewSource = button(time + " · View source", false, () -> openTranscript(recording, source));
                    rendered.addView(viewSource, new LinearLayout.LayoutParams(-2, -2));
                }
            } else {
                TextView text = label("", 15, INK, false);
                text.setText(inlineMarkdown(line.replaceFirst("^[-*+] ", "• ")));
                add(rendered, text, 6);
            }
        }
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

    private CharSequence inlineMarkdown(String line) {
        String html = android.text.TextUtils.htmlEncode(line)
            .replaceAll("\\*\\*([^*]+)\\*\\*", "<b>$1</b>")
            .replaceAll("(?<!\\*)\\*([^*]+)\\*(?!\\*)", "<i>$1</i>")
            .replaceAll("`([^`]+)`", "<tt>$1</tt>");
        return android.text.Html.fromHtml(html, android.text.Html.FROM_HTML_MODE_COMPACT);
    }

    private void editSummary(File recording, String summary) {
        try {
            String latest = NoteStore.read(NoteStore.summary(recording));
            String document = latest.isBlank() ? summary : latest;
            boolean checklist = TaskMarkdown.isSavedChecklist(document);
            editTextSheet(checklist ? "Edit checklist" : "Edit summary", "",
                checklist ? SummaryMarkdown.body(document).strip() : document, 9, value -> {
                if (value.isBlank()) throw new IOException("Enter text before saving.");
                NoteStore.write(NoteStore.summary(recording), checklist ? TaskMarkdown.savedChecklist(value) : value);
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
        return LocalSummaries.current != null || Transcription.current != null || speechModelBusy;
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

    /** "Transcribe audio": ElevenLabs by default, on-device when chosen in Settings or when no key is saved. */
    private void transcribeWithDefault(File recording, boolean separateSpeakers) {
        if (jobsBusy() || openPendingPreview(recording)) return;
        TranscriptionEngine engine = TranscriptionEngine.selected(this);
        if (TranscriptionEngine.effective(engine, ElevenLabsKey.configured(this)) == TranscriptionEngine.ELEVENLABS) {
            if (Transcription.startCloud(this, recording, separateSpeakers, java.util.List.of())) {
                wasTranscribing = true;
                showNote(recording, scroll.getScrollY());
            } else {
                toast(Transcription.message);
            }
            return;
        }
        SpeechModels model = SpeechModels.selected(this);
        startTranscription(recording, model, false, separateSpeakers);
        if (engine == TranscriptionEngine.ELEVENLABS && recording.equals(Transcription.current)) {
            Transcription.saveNotice(recording, TranscriptionEngine.noKeyNotice(model.title));
            toast("No ElevenLabs key saved. Transcribing on this phone.");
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

    private void showCloudOptions(File recording) {
        if (jobsBusy() || openPendingPreview(recording)) return;
        if (!ElevenLabsKey.configured(this)) {
            editElevenLabsKey(() -> showCloudOptions(recording));
            return;
        }
        LinearLayout options = card(SURFACE, 0);
        String duration = duration(Wave.seconds(NoteStore.audio(recording)));
        add(options, label("Recording length · " + duration, 15, INK, true), 0);
        add(options, label("Fieldnotes sends this recording and any keywords below to ElevenLabs for batch transcription. Your ElevenLabs account is billed for the request.", 14, MUTED, false), 6);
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
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("ElevenLabs Cloud").setView(container)
            .setNegativeButton("Cancel", null).setPositiveButton("Upload and transcribe", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            if (jobsBusy()) return;
            try {
                java.util.List<String> terms = ElevenLabsTranscription.parseKeyterms(keywords.getText().toString());
                if (Transcription.startCloud(this, recording, separate.isChecked(), terms)) {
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

    private void editElevenLabsKey(Runnable onSaved) {
        editApiKey(ElevenLabsKey.VAULT, "Create a key with Speech to Text access in your ElevenLabs dashboard.", onSaved);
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

    private void choosePrompt(File recording, Transcript transcript) {
        if (jobsBusy()) {
            toast("Wait for the current job to finish.");
            return;
        }
        SummaryEngine engine = SummaryEngine.selected(this);
        if (engine.cloud() && !engine.key.configured(this)) {
            editApiKey(engine.key, engine.keyHint, () -> choosePrompt(recording, transcript));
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
            add(form, label("Choose a prompt", 23, FOREST, true), 0);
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
            add(form, choices, 10);
            android.app.Dialog picker = bottomSheet(form);
            LinearLayout actions = row();
            addSheetAction(actions, button("Cancel", false, picker::dismiss));
            Button create = button("Create summary", true, () -> {
                int index = choices.indexOfChild(choices.findViewById(choices.getCheckedRadioButtonId()));
                if (index >= 0) {
                    picker.dismiss();
                    startSummary(recording, transcript, prompts[index]);
                }
            });
            create.setEnabled(false);
            choices.setOnCheckedChangeListener((group, checked) -> create.setEnabled(checked > 0));
            addSheetAction(actions, create);
            add(form, actions, 10);
            picker.show();
            positionSheet(picker);
        } catch (IOException error) {
            toast("Could not open prompts.");
        }
    }

    private void startSummary(File recording, Transcript transcript, File prompt) {
        if (jobsBusy()) return;
        try {
            String instructions = NoteStore.read(prompt);
            if (instructions.isBlank()) {
                toast("This prompt is empty.");
                return;
            }
            String source = NoteStore.read(NoteStore.transcriptFilename(recording));
            SummaryKind kind = SummaryKind.forPrompt(prompt.getName());
            if (LocalSummaries.start(this, recording, transcript, instructions, source, kind,
                SummaryEngine.selected(this))) {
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
            .setMessage("This replaces the old transcript text, names, and speaker corrections. Your saved summary stays as written.")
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
        add(page, label("Used by Transcribe audio. If ElevenLabs hits a usage limit, Fieldnotes switches to "
            + "on-device transcription and tells you.", 16, MUTED, false), 6);
        TranscriptionEngine engine = TranscriptionEngine.selected(this);
        boolean keySaved = ElevenLabsKey.configured(this);
        for (TranscriptionEngine choice : TranscriptionEngine.values()) {
            LinearLayout engineCard = card(SURFACE, BORDER);
            add(page, engineCard, 12);
            android.widget.RadioButton radio = new android.widget.RadioButton(this);
            radio.setText(choice == TranscriptionEngine.ELEVENLABS ? choice.title + " (default)" : choice.title);
            radio.setTextColor(INK);
            radio.setTextSize(18);
            radio.setTypeface(Typeface.DEFAULT_BOLD);
            radio.setButtonTintList(ColorStateList.valueOf(FOREST));
            radio.setChecked(choice == engine);
            radio.setOnClickListener(view -> {
                choice.select(this);
                showSettings();
            });
            add(engineCard, radio, 0);
            String detail = choice == TranscriptionEngine.ON_DEVICE
                ? "Private and offline, using the model below."
                : keySaved ? "Sends recordings to ElevenLabs with your API key."
                : "No API key saved yet. Until you add one below, Fieldnotes transcribes on this phone.";
            add(engineCard, label(detail, 14, choice == TranscriptionEngine.ELEVENLABS && !keySaved ? RED : MUTED,
                false), 4);
        }

        add(page, label("On-device model", 24, FOREST, true), 22);
        add(page, label("Choose the model for on-device transcripts.", 15, MUTED, false), 5);
        speechStatus = label(speechModelMessage, 14, MUTED, false);
        if (!speechModelMessage.isBlank()) add(page, speechStatus, 10);

        SpeechModels selected = SpeechModels.selected(this);
        for (SpeechModels model : SpeechModels.values()) {
            boolean installed = model.installed(this);
            LinearLayout modelCard = card(SURFACE, BORDER);
            add(page, modelCard, 12);
            android.widget.RadioButton radio = new android.widget.RadioButton(this);
            radio.setText(model.title);
            radio.setTextColor(INK);
            radio.setTextSize(18);
            radio.setTypeface(Typeface.DEFAULT_BOLD);
            radio.setButtonTintList(ColorStateList.valueOf(FOREST));
            radio.setChecked(model == selected);
            radio.setEnabled(installed && !speechModelBusy);
            radio.setOnClickListener(view -> {
                model.select(this);
                showSettings();
            });
            add(modelCard, radio, 0);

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
        boolean hasKey = ElevenLabsKey.configured(this);
        add(page, button(hasKey ? "Replace API key" : "Add API key", false,
            () -> editElevenLabsKey(this::showSettings)), 8);
        if (hasKey) {
            add(page, button("Remove API key", false, () -> new AlertDialog.Builder(this)
                .setTitle("Remove the saved ElevenLabs key?")
                .setNegativeButton("Cancel", null).setPositiveButton("Remove", (dialog, which) -> {
                    ElevenLabsKey.remove(this);
                    showSettings();
                }).show()), 8);
        }
        showSummarySettings();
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
            android.widget.RadioButton radio = new android.widget.RadioButton(this);
            radio.setText(engine.cloud() ? engine.title : "On-device Qwen");
            radio.setTextColor(INK);
            radio.setTextSize(18);
            radio.setTypeface(Typeface.DEFAULT_BOLD);
            radio.setButtonTintList(ColorStateList.valueOf(FOREST));
            radio.setChecked(engine == selected);
            radio.setEnabled(LocalSummaries.current == null);
            radio.setOnClickListener(view -> {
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
            });
            add(engineCard, radio, 0);
            if (!engine.cloud()) {
                add(engineCard, label(LocalSummaryModel.isInstalled(this) ? "Private, runs on this phone."
                    : "Private, runs on this phone. Set up the model under Prompts.", 14, MUTED, false), 4);
                continue;
            }
            boolean hasKey = engine.key.configured(this);
            add(engineCard, label("Model · " + engine.model(this), 14, MUTED, false), 4);
            add(engineCard, label(hasKey ? "API key saved, encrypted on this phone." : "No API key saved.",
                14, MUTED, false), 4);
            LinearLayout actions = row();
            actions.addView(button(hasKey ? "Replace API key" : "Add API key", false,
                () -> editApiKey(engine.key, engine.keyHint, this::showSettings)));
            spaced(actions, button("Change model", false, () -> editSummaryModel(engine)));
            add(engineCard, actions, 9);
            if (hasKey) {
                add(engineCard, button("Remove API key", false, () -> new AlertDialog.Builder(this)
                    .setTitle("Remove the saved " + engine.key.service + " key?")
                    .setNegativeButton("Cancel", null).setPositiveButton("Remove", (dialog, which) -> {
                        engine.key.remove(this);
                        if (SummaryEngine.selected(this) == engine) SummaryEngine.ON_DEVICE.select(this);
                        showSettings();
                    }).show()), 8);
            }
        }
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
        speechModelBusy = true;
        speechModelMessage = "Checking " + model.title + " ZIP…";
        if (screen == Screen.SETTINGS) showSettings();
        new Thread(() -> {
            try {
                model.importZip(app, uri, status -> speechModelMessage = status);
                speechModelMessage = model.title + " ready. You can delete the original ZIP from Downloads.";
            } catch (IOException | RuntimeException e) {
                speechModelMessage = e.getMessage() == null ? "Could not import the transcription model." : e.getMessage();
            } finally {
                speechModelBusy = false;
            }
        }, "speech-model-import").start();
    }

    private void confirmRemoveSpeechModel(SpeechModels model) {
        new AlertDialog.Builder(this).setTitle("Remove " + model.title + "?")
            .setMessage("Fieldnotes will remove its installed copy. If this model is selected, Small English becomes active.")
            .setNegativeButton("Cancel", null).setPositiveButton("Remove", (dialog, which) -> {
                if (jobsBusy()) return;
                android.content.Context app = getApplicationContext();
                speechModelBusy = true;
                speechModelMessage = "Removing " + model.title + "…";
                showSettings();
                new Thread(() -> {
                    try {
                        model.remove(app);
                        speechModelMessage = model.title + " removed.";
                    } catch (IOException | RuntimeException e) {
                        speechModelMessage = "Could not remove the model.";
                    } finally {
                        speechModelBusy = false;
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
            : modelMessage.isBlank() ? "Download and import the 1.6 GB summary model once." : modelMessage,
            15, MUTED, false);
        add(page, modelStatus, 8);
        if (!installed && !installingModel) {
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

    private void confirmDelete(File recording) {
        new AlertDialog.Builder(this).setTitle("Delete this recording?")
            .setMessage("This removes its audio, transcript, and summary from Fieldnotes.")
            .setNegativeButton("Cancel", null).setPositiveButton("Delete", (dialog, which) -> {
                if (recording.equals(Transcription.current) || summaryRunning(recording)) return;
                stopPlayback();
                try {
                    NoteStore.deleteRecording(recording);
                    showHome();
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

    private void exportSummary(File recording) {
        try {
            String summary = NoteStore.read(NoteStore.summary(recording));
            if (TaskMarkdown.isSavedChecklist(summary)) {
                String name = NoteStore.read(NoteStore.displayName(recording));
                String markdown = TaskMarkdown.forExport(summary, NoteStore.entryTime(recording).date(), name);
                export("text/markdown", "Fieldnotes-tasks.md", markdown, null);
            } else {
                export("text/markdown", SummaryMarkdown.exportName(summary), TranscriptCommitments.forExport(summary), null);
            }
        } catch (IOException e) {
            toast("Could not read the summary.");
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
        if (request == IMPORT_MODEL && uri != null) importSummaryModel(uri);
        if (request == IMPORT_SPEECH) {
            if (uri != null && pendingSpeechModel != null) importSpeechModel(pendingSpeechModel, uri);
            pendingSpeechModel = null;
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
        if (installingModel || LocalSummaryModel.isInstalled(this)) return;
        android.content.Context app = getApplicationContext();
        installingModel = true;
        modelMessage = "Importing and checking the model…";
        showPrompts();
        new Thread(() -> {
            try {
                LocalSummaryModel.install(app, uri, percent -> modelMessage = "Importing model… " + percent + "%");
                modelMessage = "On-device summary model ready.";
            } catch (IOException | RuntimeException error) {
                modelMessage = error.getMessage() == null ? "Could not import the summary model." : error.getMessage();
            } finally {
                installingModel = false;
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
