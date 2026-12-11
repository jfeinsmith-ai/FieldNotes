package com.jeff.fieldnotes;

import android.content.Context;
import android.content.Intent;
import android.util.Log;

import com.k2fsa.sherpa.onnx.OfflineSpeakerDiarizationSegment;
import org.json.JSONArray;
import org.json.JSONObject;
import org.vosk.Model;
import org.vosk.Recognizer;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CancellationException;

final class Transcription {
    static volatile File current;
    static volatile File completed;
    static volatile String message = "";
    private static volatile boolean cancel;
    private static CloudJob cloud;
    static volatile boolean cloudPreviewReady;

    private Transcription() {}

    static synchronized boolean start(Context context, File recording, SpeechModels choice, boolean preview,
                                      boolean separateSpeakers) {
        if (current != null || LocalSummaries.current != null) return false;
        cancel = false;
        completed = null;
        cloudPreviewReady = false;
        message = separateSpeakers ? "Preparing speaker detection…" : "Preparing " + choice.title + "…";
        current = recording;
        clearNotice(recording);
        Context app = context.getApplicationContext();
        new Thread(() -> run(app, recording, choice, preview, separateSpeakers), "transcription").start();
        return true;
    }

    static synchronized boolean startCloud(Context context, TranscriptionEngine engine, File recording,
                                           boolean separateSpeakers, List<String> terms) {
        if (current != null || LocalSummaries.current != null) return false;
        cancel = false;
        completed = null;
        cloudPreviewReady = false;
        message = "Preparing " + engine.provider + " upload…";
        current = recording;
        clearNotice(recording);
        cloud = new CloudJob(engine, recording, separateSpeakers, terms);
        try {
            context.startForegroundService(new Intent(context, CloudTranscriptionService.class));
            return true;
        } catch (RuntimeException error) {
            finishCloud(cloud, "Android could not start the " + engine.provider + " upload.");
            return false;
        }
    }

    static synchronized CloudJob takeCloudJob() {
        if (cloud == null || cloud.started) return null;
        cloud.started = true;
        return cloud;
    }

    static synchronized void stopCloud(CloudJob job) {
        if (cloud == job) cancel();
    }

    static synchronized void finishCloud(CloudJob job, String status) {
        if (cloud != job) return;
        message = cancel ? job.engine.provider + " request stopped on this phone. Check usage before retrying."
            : status;
        completed = job.recording;
        cloud = null;
        current = null;
    }

    static final class CloudJob {
        final TranscriptionEngine engine;
        final File recording;
        private final boolean separateSpeakers;
        private final List<String> terms;
        private final CloudTranscriber request;
        private boolean started;

        CloudJob(TranscriptionEngine engine, File recording, boolean separateSpeakers, List<String> terms) {
            this.engine = engine;
            this.request = engine.newRequest();
            this.recording = recording;
            this.separateSpeakers = separateSpeakers;
            this.terms = List.copyOf(terms);
        }

        void run(Context context, java.util.function.Consumer<String> progress) {
            String provider = engine.provider;
            String status = provider + " could not finish. Check your connection and usage before retrying.";
            String limit = null;
            try {
                checkCancelled();
                String key = engine.vault().read(context);
                Transcript transcript = request.transcribe(NoteStore.audio(recording), key, separateSpeakers, terms, update -> {
                    if (!cancelled()) {
                        message = update;
                        progress.accept(update);
                    }
                });
                synchronized (Transcription.class) {
                    checkCancelled();
                    if (transcript.turns.isEmpty()) status = provider + " found no speech.";
                    else {
                        transcript.savePreview(recording);
                        cloudPreviewReady = true;
                        status = provider + " transcript ready to review.";
                    }
                    finishCloud(this, status);
                }
            } catch (CloudTranscriber.UsageLimit error) {
                limit = error.reason;
            } catch (UserError error) {
                status = error.getMessage();
            } catch (IOException | RuntimeException | OutOfMemoryError error) {
                // Never log response bodies, transcripts, keyterms or request headers.
            } finally {
                if (limit == null || !fallBackToDevice(context, limit, progress)) finishCloud(this, status);
            }
        }

        /** Hands the job to on-device transcription after a cloud usage limit, with a visible notice. */
        private boolean fallBackToDevice(Context context, String reason, java.util.function.Consumer<String> progress) {
            SpeechModels model = SpeechModels.selected(context);
            String notice = engine.limitNoticeFor(reason, model.title);
            synchronized (Transcription.class) {
                if (cloud != this || cancel) return false;
                cloud = null;
                message = engine.provider + " hit a usage limit. Transcribing on this phone instead…";
            }
            progress.accept(message);
            saveNotice(recording, notice);
            Transcription.run(context, recording, model, Transcript.exists(recording), separateSpeakers,
                engine.provider);
            return true;
        }

        void cancelRequest() {
            request.cancel();
        }
    }

    static synchronized void cancel() {
        if (current != null) {
            cancel = true;
            message = "Stopping transcription…";
            if (cloud != null) cloud.cancelRequest();
        }
    }

    static boolean cancelled() {
        return cancel;
    }

    static void checkCancelled() {
        if (cancel) throw new CancellationException();
    }

    /** Keeps a notice with the recording so the note page shows how this transcript was made. */
    static void saveNotice(File recording, String notice) {
        try {
            NoteStore.write(NoteStore.transcriptionNotice(recording), notice);
        } catch (IOException error) {
            Log.w("Fieldnotes", "Could not save the transcription notice", error);
        }
    }

    static void clearNotice(File recording) {
        File notice = NoteStore.transcriptionNotice(recording);
        if (notice.exists() && !notice.delete()) Log.w("Fieldnotes", "Could not clear the transcription notice");
    }

    private static void run(Context context, File recording, SpeechModels choice, boolean preview,
                                      boolean separateSpeakers) {
        run(context, recording, choice, preview, separateSpeakers, null);
    }

    /** {@code fallback} names the cloud service this on-device run replaces after a usage limit, or is null. */
    private static void run(Context context, File recording, SpeechModels choice, boolean preview,
                                      boolean separateSpeakers, String fallback) {
        boolean produced = false;
        try {
            File audio = NoteStore.audio(recording);
            long total = audio.length() - Wave.HEADER_BYTES;
            if (total <= 0) throw new IOException("The recording has no audio.");
            OfflineSpeakerDiarizationSegment[] segments = new OfflineSpeakerDiarizationSegment[0];
            String attribution = "";
            if (separateSpeakers) {
                try {
                    segments = Diarization.analyze(context, audio);
                    if (segments.length == 0) attribution = "No speaker intervals found. Assign speakers in the transcript.";
                } catch (IOException | RuntimeException | LinkageError | OutOfMemoryError error) {
                    if (error instanceof CancellationException) throw (CancellationException) error;
                    Log.w("Fieldnotes", "Speaker detection failed", error);
                    attribution = "Speaker detection could not finish. Assign speakers in the transcript.";
                }
            }
            checkCancelled();
            message = "Preparing " + choice.title + "…";
            File modelPath = choice.prepare(context);
            checkCancelled();
            Transcript transcript = new Transcript(choice.title, attribution, separateSpeakers);
            WordAlignment alignment = new WordAlignment(transcript, segments);
            try (Model model = new Model(modelPath.getAbsolutePath());
                 Recognizer recognizer = new Recognizer(model, Wave.SAMPLE_RATE);
                 BufferedInputStream input = new BufferedInputStream(new FileInputStream(audio))) {
                recognizer.setWords(true);
                if (input.skip(Wave.HEADER_BYTES) != Wave.HEADER_BYTES) throw new IOException("Could not open saved audio.");
                byte[] frames = new byte[8000];
                long processed = 0;
                int count;
                while ((count = input.read(frames)) != -1) {
                    checkCancelled();
                    if (recognizer.acceptWaveForm(frames, count)) alignment.append(recognizer.getResult());
                    processed += count;
                    message = "Transcribing on device · " + Math.min(99, processed * 100 / total) + "%";
                }
                alignment.append(recognizer.getFinalResult());
            }
            synchronized (Transcription.class) {
                checkCancelled();
                if (transcript.turns.isEmpty()) {
                    message = "No speech detected.";
                } else if (preview) {
                    transcript.savePreview(recording);
                    produced = true;
                    cloudPreviewReady = fallback != null;
                    message = "New transcript ready to review.";
                } else {
                    transcript.save(recording);
                    produced = true;
                    message = "Transcript ready.";
                }
                if (fallback != null) message = "Transcribed on this phone: " + fallback + " hit a usage limit. " + message;
            }
        } catch (CancellationException e) {
            message = "Transcription cancelled.";
        } catch (Exception | LinkageError | OutOfMemoryError e) {
            Log.e("Fieldnotes", "Offline transcription failed", e);
            message = "Could not finish with " + choice.title + ". Your saved recording is available.";
        } finally {
            // A notice says how a transcript was made; with no new transcript it would describe nothing.
            if (!produced) clearNotice(recording);
            completed = recording;
            current = null;
        }
    }

    static final class WordAlignment {
        private final Transcript transcript;
        private final OfflineSpeakerDiarizationSegment[] segments;
        private final List<OfflineSpeakerDiarizationSegment> active = new ArrayList<>();
        private final Map<Integer, Integer> speakers = new HashMap<>();
        private int nextSegment;

        WordAlignment(Transcript transcript, OfflineSpeakerDiarizationSegment[] segments) {
            this.transcript = transcript;
            this.segments = segments;
        }

        void append(String json) throws Exception {
            JSONObject result = new JSONObject(json);
            JSONArray words = result.optJSONArray("result");
            if (words == null || words.length() == 0) {
                String text = result.optString("text").strip();
                if (!text.isEmpty()) addTurn(-1, -1, 0, text, false, true);
                return;
            }
            StringBuilder speech = new StringBuilder();
            long start = -1;
            long end = -1;
            int speaker = 0;
            boolean overlap = false;
            boolean uncertain = false;
            for (int i = 0; i < words.length(); i++) {
                JSONObject word = words.getJSONObject(i);
                String value = word.getString("word").strip();
                if (value.isEmpty()) continue;
                double from = word.getDouble("start");
                double to = word.getDouble("end");
                while (nextSegment < segments.length && segments[nextSegment].getStart() < to) {
                    active.add(segments[nextSegment++]);
                }
                active.removeIf(interval -> interval.getEnd() <= from);
                double best = 0;
                int assigned = 0;
                OfflineSpeakerDiarizationSegment match = null;
                for (OfflineSpeakerDiarizationSegment segment : active) {
                    double covered = Math.min(to, segment.getEnd()) - Math.max(from, segment.getStart());
                    if (covered > best) {
                        best = covered;
                        match = segment;
                    }
                }
                boolean wordOverlap = false;
                boolean disputed = best < (to - from) * 0.55 || match == null;
                if (match != null) {
                    assigned = speakers.computeIfAbsent(match.getSpeaker(), unused -> speakers.size() + 1);
                    for (OfflineSpeakerDiarizationSegment other : active) {
                        if (match.getSpeaker() == other.getSpeaker()) continue;
                        double simultaneous = Math.min(to, Math.min(match.getEnd(), other.getEnd()))
                            - Math.max(from, Math.max(match.getStart(), other.getStart()));
                        wordOverlap |= simultaneous > 0.025;
                        double covered = Math.min(to, other.getEnd()) - Math.max(from, other.getStart());
                        disputed |= covered >= best * 0.75;
                    }
                }
                long wordStart = Math.round(from * 1000);
                long wordEnd = Math.round(to * 1000);
                if (speech.length() > 0 && (assigned != speaker || Transcript.breaksTurn(start, end, wordStart))) {
                    addTurn(start, end, speaker, speech.toString(), overlap, uncertain);
                    speech.setLength(0);
                }
                if (speech.length() == 0) {
                    start = wordStart;
                    speaker = assigned;
                    overlap = false;
                    uncertain = false;
                } else {
                    speech.append(' ');
                }
                speech.append(value);
                end = wordEnd;
                overlap |= wordOverlap;
                uncertain |= disputed;
            }
            if (speech.length() > 0) addTurn(start, end, speaker, speech.toString(), overlap, uncertain);
        }

        private void addTurn(long start, long end, int speaker, String text, boolean overlap, boolean uncertain) {
            transcript.turns.add(new Transcript.Turn(start, end, speaker, Markdown.sentence(text), overlap, uncertain));
        }
    }
}
