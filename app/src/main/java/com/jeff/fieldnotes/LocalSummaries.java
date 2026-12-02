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

    static final class Job {
        final File recording;
        volatile String message = "Preparing summary…";
        volatile boolean cancelled;
        boolean saved;
        volatile boolean saving;

        Job(File recording) {
            this.recording = recording;
        }

        synchronized void cancel() {
            if (!saved) {
                cancelled = true;
                message = "Stopping after the current pass…";
            }
        }

        synchronized void save(String document) throws IOException {
            if (cancelled) throw new CancellationException();
            NoteStore.write(NoteStore.summary(recording), document);
            saved = true;
        }

        void update(String progress) {
            if (!cancelled) message = progress;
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

    static synchronized boolean start(Context context, File recording, Transcript transcript, String prompt,
                                      String sourceFilename, SummaryKind kind, SummaryEngine engine) {
        if (current != null) return false;
        Context app = context.getApplicationContext();
        boolean meetingNotes = kind == SummaryKind.MEETING_NOTES;
        boolean todoMemo = kind == SummaryKind.TODO_MEMO;
        boolean visitNotes = kind == SummaryKind.VISIT_NOTES;
        Job job = new Job(recording);
        current = job;
        new Thread(() -> {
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
                        transcript.asText(false), metadata, kind, job::update, () -> job.cancelled)
                    : PromptSummarizer.generate(LocalSummaryModel.file(app), app.getCacheDir(),
                        prompt, transcript.asText(false), metadata, kind, job::update, () -> job.cancelled);
                job.update(todoMemo ? "Formatting the checklist…" : "Formatting the summary…");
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
                job.update("Saving the summary…");
                job.saving = true;
                job.save(document);
                job.message = success;
            } catch (CancellationException stopped) {
                job.message = "Summary generation cancelled.";
            } catch (TaskMarkdown.UnrecognizedChecklist | PromptSummarizer.GenerationFailure error) {
                job.message = error.getMessage();
            } catch (UserError error) {
                job.message = error.getMessage();
            } catch (IOException error) {
                job.message = job.saving
                    ? "Could not save the summary to this recording." : "Could not read the recording details for the summary.";
                Log.w("Fieldnotes", "Summary file access failed: " + error.getClass().getSimpleName());
            } catch (RuntimeException | LinkageError | OutOfMemoryError error) {
                String stage = job.message;
                job.message = (engine.cloud() ? "Summary" : "Local summary") + " failed during “" + stage.replace("…", "") + "” ("
                    + error.getClass().getSimpleName() + ").";
                Log.w("Fieldnotes", job.message);
            } finally {
                finished = job;
                current = null;
            }
        }, "local-summary").start();
        return true;
    }
}
