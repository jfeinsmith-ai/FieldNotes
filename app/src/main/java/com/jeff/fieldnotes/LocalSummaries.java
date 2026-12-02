package com.jeff.fieldnotes;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.IOException;
import java.time.LocalDate;
import java.util.concurrent.CancellationException;

final class LocalSummaries {
    static volatile Job current;
    static volatile Job finished;
    private static Job pending;

    /** One summary: its inputs, its on-screen status, and the work that writes it. */
    static final class Job extends BackgroundTask {
        final File recording;
        final SummaryEngine engine;
        private final Transcript transcript;
        private final String prompt;
        private final String sourceFilename;
        private final SummaryKind kind;
        private boolean saved;
        private volatile boolean saving;

        Job(File recording, Transcript transcript, String prompt, String sourceFilename, SummaryKind kind,
            SummaryEngine engine) {
            this.recording = recording;
            this.transcript = transcript;
            this.prompt = prompt;
            this.sourceFilename = sourceFilename;
            this.kind = kind;
            this.engine = engine;
            begin("Preparing summary…");
        }

        synchronized void cancel() {
            if (!saved) cancel("Stopping after the current pass…");
        }

        synchronized boolean saved() {
            return saved;
        }

        private synchronized void save(String document) throws IOException {
            checkCancelled();
            NoteStore.write(NoteStore.summary(recording), document);
            saved = true;
        }

        /** Writes and saves the summary on the calling thread, then marks the job finished. */
        void run(Context app) {
            boolean meetingNotes = kind == SummaryKind.MEETING_NOTES;
            boolean todoMemo = kind == SummaryKind.TODO_MEMO;
            boolean visitNotes = kind == SummaryKind.VISIT_NOTES;
            try {
                LocalDate date = LocalDate.now();
                String sourceStem = sourceFilename.replaceFirst("(?i)\\.(md|txt)$", "");
                String metadata = "Creation date: " + date + (sourceStem.isBlank() ? ""
                    : "\nSource transcript filename stem: " + sourceStem);
                LocalDate recordingDate = null;
                LocalDate entryDate = date;
                if (kind != SummaryKind.CUSTOM) {
                    NoteStore.EntryTime entryTime = NoteStore.entryTime(recording);
                    entryDate = entryTime.date();
                    if (entryTime.originalDateKnown()) recordingDate = entryTime.date();
                }
                if (todoMemo) {
                    metadata = recordingDate == null ? "The original local recording date is unknown."
                        : "Original local recording date: " + recordingDate;
                }
                if (visitNotes) metadata = visitMetadata(recordingDate, entryDate, transcript);
                String text = engine.cloud()
                    ? CloudSummarizer.generate(engine, engine.key.read(app), engine.model(app), prompt,
                        transcript.asText(false), metadata, kind, this::update, this::cancelled)
                    : PromptSummarizer.generate(LocalSummaryModel.file(app), app.getCacheDir(),
                        prompt, transcript.asText(false), metadata, kind, this::update, this::cancelled);
                update(todoMemo ? "Formatting the checklist…" : "Formatting the summary…");
                String document;
                String success = "Summary saved.";
                if (todoMemo) {
                    try {
                        document = TaskMarkdown.savedChecklist(TaskMarkdown.fromModel(text, recordingDate));
                    } catch (TaskMarkdown.UnrecognizedChecklist error) {
                        String draft = TaskMarkdown.modelBody(text);
                        if (draft.isBlank() || !NoteStore.read(NoteStore.summary(recording)).isBlank()) throw error;
                        document = TaskMarkdown.savedChecklist(draft);
                        success = "Checklist text saved for review. Use Edit to format the tasks.";
                    }
                } else if (visitNotes) {
                    // The small on-device model fills every section; clear the ones the visit never reached.
                    if (!engine.cloud()) text = VisitChecks.withoutUnsupported(text, transcript.asText(false));
                    document = VisitNotesMarkdown.normalize(text, recordingDate, entryDate);
                } else {
                    document = SummaryMarkdown.normalize(text, date, meetingNotes);
                }
                if (meetingNotes) {
                    document = TranscriptCommitments.replaceActionItems(document, transcript, recordingDate);
                    if (!sourceStem.isBlank()) document = SummaryMarkdown.withSourceLink(document, sourceStem);
                }
                update("Saving the summary…");
                saving = true;
                save(document);
                finish(success);
            } catch (CancellationException stopped) {
                finish("Summary generation cancelled.");
            } catch (TaskMarkdown.UnrecognizedChecklist | PromptSummarizer.GenerationFailure error) {
                finish(error.getMessage());
            } catch (UserError error) {
                finish(error.getMessage());
            } catch (IOException error) {
                finish(saving ? "Could not save the summary to this recording."
                    : "Could not read the recording details for the summary.");
                Log.w("Fieldnotes", "Summary file access failed: " + error.getClass().getSimpleName());
            } catch (RuntimeException | LinkageError | OutOfMemoryError error) {
                String stage = message();
                finish((engine.cloud() ? "Summary" : "Local summary") + " failed during “" + stage.replace("…", "")
                    + "” (" + error.getClass().getSimpleName() + ").");
                Log.w("Fieldnotes", message());
            } finally {
                if (running()) finish(message());
                synchronized (LocalSummaries.class) {
                    finished = this;
                    current = null;
                }
            }
        }
    }

    private LocalSummaries() {}

    static String visitMetadata(LocalDate recordingDate, LocalDate entryDate, Transcript transcript) {
        String metadata = "TRANSCRIPT_DATE: " + (recordingDate != null ? recordingDate
            : entryDate + " (date the recording was added; the visit date is unknown)");
        if (!transcript.names.isEmpty()) {
            metadata += "\nKNOWN_PARTICIPANTS (names set in Fieldnotes): " + String.join(", ", transcript.names.values());
        }
        return metadata;
    }

    /**
     * Starts a summary in {@link SummaryService} so it survives the app going to the background. If Android refuses
     * the service, the summary runs on a plain thread instead.
     */
    static synchronized boolean start(Context context, File recording, Transcript transcript, String prompt,
                                      String sourceFilename, SummaryKind kind, SummaryEngine engine) {
        if (current != null) return false;
        Context app = context.getApplicationContext();
        Job job = new Job(recording, transcript, prompt, sourceFilename, kind, engine);
        current = job;
        pending = job;
        try {
            app.startForegroundService(new android.content.Intent(app, SummaryService.class));
        } catch (RuntimeException refused) {
            pending = null;
            new Thread(() -> job.run(app), "local-summary").start();
        }
        return true;
    }

    static synchronized Job takePending() {
        Job job = pending;
        pending = null;
        return job;
    }
}
