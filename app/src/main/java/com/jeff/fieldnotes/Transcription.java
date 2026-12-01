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
        Context app = context.getApplicationContext();
        new Thread(() -> run(app, recording, choice, preview, separateSpeakers), "transcription").start();
        return true;
    }

    static synchronized boolean startCloud(Context context, File recording, boolean separateSpeakers, List<String> terms) {
        if (current != null || LocalSummaries.current != null) return false;
        cancel = false;
        completed = null;
        cloudPreviewReady = false;
        message = "Preparing ElevenLabs upload…";
        current = recording;
        cloud = new CloudJob(recording, separateSpeakers, terms);
        try {
            context.startForegroundService(new Intent(context, CloudTranscriptionService.class));
            return true;
        } catch (RuntimeException error) {
            finishCloud(cloud, "Android could not start the ElevenLabs upload.");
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
        message = cancel ? "ElevenLabs request stopped on this phone. Check usage before retrying." : status;
        completed = job.recording;
        cloud = null;
        current = null;
    }

    static final class CloudJob {
        final File recording;
        private final boolean separateSpeakers;
        private final List<String> terms;
        private final ElevenLabsTranscription request = new ElevenLabsTranscription();
        private boolean started;

        CloudJob(File recording, boolean separateSpeakers, List<String> terms) {
            this.recording = recording;
            this.separateSpeakers = separateSpeakers;
            this.terms = List.copyOf(terms);
        }

        void run(Context context, java.util.function.Consumer<String> progress) {
            String status = "ElevenLabs could not finish. Check your connection and usage before retrying.";
            try {
                checkCancelled();
                String key = ElevenLabsKey.read(context);
                Transcript transcript = request.transcribe(NoteStore.audio(recording), key, separateSpeakers, terms, update -> {
                    if (!cancelled()) {
                        message = update;
                        progress.accept(update);
                    }
                });
                synchronized (Transcription.class) {
                    checkCancelled();
                    if (transcript.turns.isEmpty()) status = "ElevenLabs found no speech.";
                    else {
                        transcript.savePreview(recording);
                        cloudPreviewReady = true;
                        status = "ElevenLabs transcript ready to review.";
                    }
                    finishCloud(this, status);
                }
            } catch (ElevenLabsTranscription.Rejected error) {
                status = error.getMessage();
            } catch (IOException | RuntimeException | OutOfMemoryError error) {
                // Never log response bodies, transcripts, keyterms or request headers.
            } finally {
                finishCloud(this, status);
            }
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

    private static void run(Context context, File recording, SpeechModels choice, boolean preview,
                                      boolean separateSpeakers) {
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
                    message = "New transcript ready to review.";
                } else {
                    transcript.save(recording);
                    message = "Transcript ready.";
                }
            }
        } catch (CancellationException e) {
            message = "Transcription cancelled.";
        } catch (Exception | LinkageError | OutOfMemoryError e) {
            Log.e("Fieldnotes", "Offline transcription failed", e);
            message = "Could not finish with " + choice.title + ". Your saved recording is available.";
        } finally {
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
                if (speech.length() > 0 && (assigned != speaker || wordStart - end > 1100 || wordStart - start > 14000)) {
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
            String capitalized = text.substring(0, 1).toUpperCase(Locale.US) + text.substring(1);
            if (!capitalized.matches("(?s).*[.!?]$")) capitalized += ".";
            transcript.turns.add(new Transcript.Turn(start, end, speaker, capitalized, overlap, uncertain));
        }
    }
}
