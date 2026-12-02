package com.jeff.fieldnotes;

import android.util.JsonReader;
import android.util.JsonToken;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;

final class ElevenLabsTranscription {
    static final String TITLE = "ElevenLabs · Scribe v3";
    private static final String ENDPOINT = "https://api.elevenlabs.io/v1/speech-to-text";
    private volatile HttpURLConnection connection;
    private volatile boolean cancelled;

    static List<String> parseKeyterms(String input) throws IOException {
        Set<String> terms = new LinkedHashSet<>();
        for (String line : input.split("\\R")) {
            String term = Normalizer.normalize(line, Normalizer.Form.NFKC)
                .replaceAll("[\\s\\p{Z}]+", " ").trim();
            if (term.isEmpty()) continue;
            if (term.codePointCount(0, term.length()) > 50 || term.split(" ").length > 5
                || term.chars().anyMatch(c -> c < 32 || "<>{}[]\\".indexOf(c) >= 0)) {
                throw new IOException("Use up to 50 characters and five words per keyterm. Remove brackets and backslashes.");
            }
            terms.add(term);
            if (terms.size() > 1000) throw new IOException("Enter up to 1,000 keyterms.");
        }
        return new ArrayList<>(terms);
    }

    synchronized void cancel() {
        if (cancelled) return;
        cancelled = true;
        HttpURLConnection active = connection;
        if (active != null) new Thread(active::disconnect, "elevenlabs-disconnect").start();
    }

    private void checkCancelled() {
        if (cancelled) throw new CancellationException();
    }

    Transcript transcribe(File audio, String key, boolean speakers, List<String> terms, Consumer<String> status)
            throws IOException {
        long size = audio.length();
        if (size - Wave.HEADER_BYTES < Wave.SAMPLE_RATE / 5) {
            throw new Rejected("ElevenLabs needs at least 0.1 seconds of audio.");
        }
        if (size >= 5_000_000_000L) throw new Rejected("The recording exceeds the ElevenLabs upload limit.");
        return request((HttpURLConnection) new URL(ENDPOINT).openConnection(), audio, size, key, speakers, terms, status);
    }

    Transcript request(HttpURLConnection http, File audio, long size, String key, boolean speakers, List<String> terms,
                       Consumer<String> status) throws IOException {
        String boundary = "Fieldnotes-" + UUID.randomUUID();
        byte[] prefix = multipartPrefix(boundary, speakers, terms);
        byte[] suffix = bytes("\r\n--" + boundary + "--\r\n");
        connection = http;
        try {
            checkCancelled();
            http.setInstanceFollowRedirects(false);
            http.setConnectTimeout(20_000);
            http.setReadTimeout(30 * 60_000);
            http.setRequestMethod("POST");
            http.setDoOutput(true);
            http.setRequestProperty("xi-api-key", key);
            http.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            http.setRequestProperty("Accept", "application/json");
            http.setFixedLengthStreamingMode(prefix.length + size + suffix.length);
            try (OutputStream output = http.getOutputStream(); FileInputStream input = new FileInputStream(audio)) {
                output.write(prefix);
                byte[] buffer = new byte[64 * 1024];
                long sent = 0;
                int percent = -1;
                int count;
                while ((count = input.read(buffer)) != -1) {
                    checkCancelled();
                    output.write(buffer, 0, count);
                    sent += count;
                    int progress = (int) Math.min(99, sent * 100 / size);
                    if (progress != percent) {
                        percent = progress;
                        status.accept("Uploading to ElevenLabs · " + percent + "%");
                    }
                }
                output.write(suffix);
            }
            checkCancelled();
            status.accept("Transcribing on ElevenLabs…");
            int response = http.getResponseCode();
            if (response != 200) throw rejection(response, errorStatus(http));
            try (JsonReader json = new JsonReader(new InputStreamReader(http.getInputStream(), StandardCharsets.UTF_8))) {
                return readTranscript(json, speakers);
            }
        } finally {
            connection = null;
            http.disconnect();
        }
    }

    private static byte[] multipartPrefix(String boundary, boolean speakers, List<String> terms) {
        ByteArrayOutputStream parts = new ByteArrayOutputStream();
        field(parts, boundary, "model_id", "scribe_v3");
        field(parts, boundary, "timestamps_granularity", "word");
        field(parts, boundary, "diarize", Boolean.toString(speakers));
        field(parts, boundary, "tag_audio_events", "false");
        for (String term : terms) field(parts, boundary, "keyterms", term);
        parts.writeBytes(bytes("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\";"
            + " filename=\"recording.wav\"\r\nContent-Type: audio/wav\r\n\r\n"));
        return parts.toByteArray();
    }

    private static void field(ByteArrayOutputStream parts, String boundary, String name, String value) {
        parts.writeBytes(bytes("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + name
            + "\"\r\n\r\n" + value + "\r\n"));
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    static class Rejected extends IOException {
        Rejected(String message) {
            super(message);
        }
    }

    /**
     * A usage, quota or rate limit on the ElevenLabs account. Fieldnotes falls back to on-device transcription
     * and tells the user why.
     */
    static final class UsageLimit extends Rejected {
        final String reason;

        UsageLimit(String reason) {
            super("ElevenLabs hit a usage limit (" + reason + ").");
            this.reason = reason;
        }
    }

    private static final java.util.regex.Pattern ERROR_STATUS =
        java.util.regex.Pattern.compile("\"status\"\\s*:\\s*\"([A-Za-z0-9_.-]{1,64})\"");

    /** The machine-readable status in an ElevenLabs error body ({"detail":{"status":"quota_exceeded",...}}). */
    static String errorStatus(String body) {
        if (body == null) return "";
        java.util.regex.Matcher status = ERROR_STATUS.matcher(body);
        return status.find() ? status.group(1).toLowerCase(java.util.Locale.ROOT) : "";
    }

    private static String errorStatus(HttpURLConnection http) {
        try (java.io.InputStream error = http.getErrorStream()) {
            if (error == null) return "";
            // Only the short status code is kept; the body is never logged or shown.
            return errorStatus(new String(error.readNBytes(8192), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException ignored) {
            return "";
        }
    }

    /** True for credit, quota, token and rate limits; false for a bad key, bad audio or a server error. */
    static boolean isUsageLimit(int http, String status) {
        if (http == 402 || http == 429) return true;
        return status.contains("quota") || status.contains("credit") || status.contains("limit")
            || status.contains("concurrent") || status.contains("payment_required");
    }

    static Rejected rejection(int http, String status) {
        if (isUsageLimit(http, status)) {
            return new UsageLimit(status.isEmpty() ? "HTTP " + http : status.replace('_', ' ') + ", HTTP " + http);
        }
        return new Rejected(errorMessage(http));
    }

    private static String errorMessage(int status) {
        switch (status) {
            case 401: return "ElevenLabs rejected the API key. Check Settings.";
            case 402: return "Check your ElevenLabs plan and available credits.";
            case 403: return "Check that your ElevenLabs key has Speech to Text access and available credits.";
            case 413: return "ElevenLabs rejected the recording size.";
            case 422:
            case 400: return "ElevenLabs could not process this recording or its keywords.";
            case 429: return "ElevenLabs is busy or your account reached its limit. Try again later.";
            default: return "ElevenLabs returned HTTP " + status + ". Check usage before retrying.";
        }
    }

    Transcript readTranscript(JsonReader json, boolean separateSpeakers) throws IOException {
        String fallback = "";
        TurnBuilder turns = new TurnBuilder(separateSpeakers);
        json.beginObject();
        while (json.hasNext()) {
            switch (json.nextName()) {
                case "text": fallback = readString(json); break;
                case "words":
                    if (json.peek() != JsonToken.BEGIN_ARRAY) {
                        json.skipValue();
                        break;
                    }
                    json.beginArray();
                    while (json.hasNext()) {
                        checkCancelled();
                        turns.append(TimedWord.read(json));
                    }
                    json.endArray();
                    break;
                default: json.skipValue();
            }
        }
        json.endObject();
        if (json.peek() != JsonToken.END_DOCUMENT) throw new IOException("Could not read the ElevenLabs transcript.");
        return turns.finish(fallback);
    }

    private static String readString(JsonReader json) throws IOException {
        if (json.peek() == JsonToken.STRING) return json.nextString();
        json.skipValue();
        return "";
    }

    private static long readTime(JsonReader json) throws IOException {
        if (json.peek() == JsonToken.NUMBER) {
            double seconds = json.nextDouble();
            return seconds >= 0 && Double.isFinite(seconds) ? Math.round(seconds * 1000) : -1;
        }
        json.skipValue();
        return -1;
    }

    private static final class TimedWord {
        String type = "";
        String value = "";
        String speaker = "";
        long start = -1;
        long end = -1;

        static TimedWord read(JsonReader json) throws IOException {
            TimedWord word = new TimedWord();
            json.beginObject();
            while (json.hasNext()) {
                switch (json.nextName()) {
                    case "type": word.type = readString(json); break;
                    case "text": word.value = readString(json); break;
                    case "speaker_id": word.speaker = readString(json); break;
                    case "start": word.start = readTime(json); break;
                    case "end": word.end = readTime(json); break;
                    default: json.skipValue();
                }
            }
            json.endObject();
            return word;
        }
    }

    private static final class TurnBuilder {
        private final boolean separateSpeakers;
        private final Map<String, Integer> speakers = new HashMap<>();
        private final List<Transcript.Turn> turns = new ArrayList<>();
        private final StringBuilder content = new StringBuilder();
        private long start = -1;
        private long end = -1;
        private int speaker;
        private boolean space;

        TurnBuilder(boolean separateSpeakers) {
            this.separateSpeakers = separateSpeakers;
        }

        void append(TimedWord word) {
            if ("spacing".equals(word.type)) {
                space = true;
                return;
            }
            if (!"word".equals(word.type) || word.value.isBlank()) return;
            int assigned = !separateSpeakers || word.speaker.isBlank() ? 0
                : speakers.computeIfAbsent(word.speaker, key -> speakers.size() + 1);
            if (content.length() > 0 && (assigned != speaker
                || (start >= 0 && word.start - start > 14_000)
                || (end >= 0 && word.start - end > 1_100))) {
                flush();
            }
            if (content.length() == 0) speaker = assigned;
            else if (space || needsSpace(content, word.value)) content.append(' ');
            content.append(word.value.strip());
            space = false;
            if (start < 0) start = word.start;
            end = Math.max(end, Math.max(word.end, word.start));
        }

        private static boolean needsSpace(StringBuilder before, String after) {
            int left = Character.codePointBefore(before, before.length());
            int right = after.stripLeading().codePointAt(0);
            return Character.isLetterOrDigit(left) && Character.isLetterOrDigit(right)
                && Character.UnicodeScript.of(left) != Character.UnicodeScript.HAN
                && Character.UnicodeScript.of(right) != Character.UnicodeScript.HAN;
        }

        private void flush() {
            if (content.length() > 0) {
                turns.add(new Transcript.Turn(start, end, speaker, content.toString(), false, separateSpeakers && speaker == 0));
            }
            content.setLength(0);
            start = end = -1;
            space = false;
        }

        Transcript finish(String fallback) {
            flush();
            if (turns.isEmpty() && !fallback.isBlank()) {
                turns.add(new Transcript.Turn(-1, -1, 0, fallback.strip(), false, separateSpeakers));
            }
            String attribution = separateSpeakers && speakers.isEmpty() && !turns.isEmpty()
                ? "ElevenLabs returned no speaker labels. Assign speakers in the transcript." : "";
            Transcript result = new Transcript(TITLE, attribution, separateSpeakers);
            result.turns.addAll(turns);
            return result;
        }
    }
}
