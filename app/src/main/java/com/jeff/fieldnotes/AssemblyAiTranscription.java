package com.jeff.fieldnotes;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CancellationException;
import java.util.function.Consumer;

/**
 * AssemblyAI pre-recorded transcription: upload the WAV to /v2/upload, submit a job to /v2/transcript, poll it until it
 * completes, then delete the transcript from AssemblyAI so the text does not stay on their servers. Uses the
 * AssemblyAI-STT-3.7 model with Universal-2 as the fallback for languages it does not cover.
 */
final class AssemblyAiTranscription implements CloudTranscriber {
    static final String PROVIDER = "AssemblyAI";
    static final String BASE = "https://api.assemblyai.com";
    static final List<String> SPEECH_MODELS = List.of("assemblyai-stt-3-7", "universal-2");
    /** AssemblyAI-STT-3.7 takes up to 1,000 keyterms of up to six words each. */
    static final int KEYTERM_WORDS = 6;
    private static final long UPLOAD_LIMIT = 2_200_000_000L;
    private static final long POLL_MS = 3_000;
    private static final int REPLY_LIMIT = 64 * 1024 * 1024;
    private volatile HttpURLConnection active;
    private volatile HttpsPost upload;
    private volatile boolean cancelled;

    static List<String> parseKeyterms(String input) throws IOException {
        return ElevenLabsTranscription.parseKeyterms(input, KEYTERM_WORDS);
    }

    @Override public synchronized void cancel() {
        cancelled = true;
        HttpsPost post = upload;
        if (post != null) post.cancel();
        HttpURLConnection http = active;
        if (http != null) new Thread(http::disconnect, "https-cancel").start();
    }

    private void checkCancelled() {
        if (cancelled) throw new CancellationException();
    }

    @Override public Transcript transcribe(File audio, String key, boolean speakers, List<String> terms,
                                           Consumer<String> status) throws IOException {
        long size = audio.length();
        if (size - Wave.HEADER_BYTES < Wave.SAMPLE_RATE / 5) {
            throw new UserError("AssemblyAI needs at least 0.1 seconds of audio.");
        }
        if (size >= UPLOAD_LIMIT) throw new UserError("The recording exceeds the AssemblyAI upload limit.");
        String uploadUrl = upload(audio, size, key, status);
        checkCancelled();
        status.accept("Starting AssemblyAI transcription…");
        Reply submitted = post(BASE + "/v2/transcript", key, submitBody(uploadUrl, speakers, terms));
        if (submitted.code != 200) throw rejection(submitted.code, errorText(submitted.body));
        String id = field(submitted.body, "id");
        if (id.isEmpty() || !id.matches("[A-Za-z0-9_-]{1,128}")) throw new IOException("No transcript id");
        try {
            status.accept("Transcribing on AssemblyAI…");
            while (true) {
                checkCancelled();
                Reply poll = request("GET", BASE + "/v2/transcript/" + id, key, null);
                if (poll.code == 429) {
                    pause(retryAfter(poll.retryAfter));
                    continue;
                }
                if (poll.code != 200) throw rejection(poll.code, errorText(poll.body));
                String state = field(poll.body, "status");
                if ("completed".equals(state)) return readTranscript(poll.body, speakers);
                if ("error".equals(state)) throw jobFailure(field(poll.body, "error"));
                pause(POLL_MS);
            }
        } finally {
            delete(id, key);
        }
    }

    private String upload(File audio, long size, String key, Consumer<String> status) throws IOException {
        HttpsPost post = HttpsPost.open(BASE + "/v2/upload", 30 * 60_000, size);
        synchronized (this) {
            checkCancelled();
            upload = post;
        }
        HttpURLConnection http = post.connection();
        try {
            http.setRequestProperty("authorization", key);
            http.setRequestProperty("Content-Type", "application/octet-stream");
            http.setRequestProperty("Accept", "application/json");
            try (OutputStream output = http.getOutputStream(); FileInputStream input = new FileInputStream(audio)) {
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
                        status.accept("Uploading to AssemblyAI · " + percent + "%");
                    }
                }
            }
            checkCancelled();
            int code = http.getResponseCode();
            if (code != 200) throw rejection(code, errorText(post.errorBody(8192)));
            String body;
            try (InputStream in = http.getInputStream()) {
                body = HttpsPost.readAll(in, 64 * 1024);
            }
            String url = field(body, "upload_url");
            if (!url.startsWith("https://")) throw new IOException("No upload URL");
            return url;
        } finally {
            upload = null;
            http.disconnect();
        }
    }

    /** The JSON for POST /v2/transcript. Keyterms are left out when there are none, since they are billed extra. */
    static String submitBody(String audioUrl, boolean speakers, List<String> terms) {
        try {
            JSONObject body = new JSONObject();
            body.put("audio_url", audioUrl);
            body.put("speech_models", new JSONArray(SPEECH_MODELS));
            body.put("language_detection", true);
            body.put("punctuate", true);
            body.put("format_text", true);
            body.put("speaker_labels", speakers);
            if (!terms.isEmpty()) body.put("keyterms_prompt", new JSONArray(terms));
            return body.toString();
        } catch (JSONException error) {
            throw new IllegalArgumentException(error);
        }
    }

    private Reply post(String url, String key, String json) throws IOException {
        return request("POST", url, key, json.getBytes(StandardCharsets.UTF_8));
    }

    /** One small request with the shared settings: no redirects, so the key never follows one; bodies never logged. */
    private Reply request(String method, String url, String key, byte[] body) throws IOException {
        HttpURLConnection http = (HttpURLConnection) new URL(url).openConnection();
        synchronized (this) {
            checkCancelled();
            active = http;
        }
        try {
            http.setInstanceFollowRedirects(false);
            http.setConnectTimeout(HttpsPost.CONNECT_TIMEOUT_MS);
            http.setReadTimeout(120_000);
            http.setRequestMethod(method);
            http.setRequestProperty("authorization", key);
            http.setRequestProperty("Accept", "application/json");
            if (body != null) {
                http.setDoOutput(true);
                http.setRequestProperty("Content-Type", "application/json");
                http.setFixedLengthStreamingMode(body.length);
                try (OutputStream output = http.getOutputStream()) {
                    output.write(body);
                }
            }
            int code = http.getResponseCode();
            String text;
            try (InputStream in = code < 400 ? http.getInputStream() : http.getErrorStream()) {
                text = in == null ? "" : code < 400 ? HttpsPost.readAll(in, REPLY_LIMIT)
                    : new String(in.readNBytes(8192), StandardCharsets.UTF_8);
            }
            return new Reply(code, text, http.getHeaderField("Retry-After"));
        } catch (IOException error) {
            checkCancelled();
            throw error;
        } finally {
            active = null;
            http.disconnect();
        }
    }

    /** Removes the finished transcript from AssemblyAI. Best effort: a failure here never loses the local copy. */
    private void delete(String id, String key) {
        boolean wasCancelled = cancelled;
        cancelled = false;
        try {
            request("DELETE", BASE + "/v2/transcript/" + id, key, null);
        } catch (IOException | RuntimeException ignored) {
            // The transcript stays in the AssemblyAI account; the user can delete it there.
        } finally {
            cancelled = cancelled || wasCancelled;
        }
    }

    private void pause(long millis) {
        long until = System.currentTimeMillis() + millis;
        try {
            while (System.currentTimeMillis() < until) {
                checkCancelled();
                Thread.sleep(Math.min(250, Math.max(1, until - System.currentTimeMillis())));
            }
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new CancellationException();
        }
    }

    static long retryAfter(String header) {
        try {
            long seconds = Long.parseLong(header == null ? "" : header.trim());
            return Math.max(1, Math.min(30, seconds)) * 1000;
        } catch (NumberFormatException unknown) {
            return 5_000;
        }
    }

    private static final class Reply {
        final int code;
        final String body;
        final String retryAfter;

        Reply(int code, String body, String retryAfter) {
            this.code = code;
            this.body = body;
            this.retryAfter = retryAfter;
        }
    }

    private static String field(String json, String name) {
        try {
            return new JSONObject(json).optString(name, "");
        } catch (JSONException | RuntimeException error) {
            return "";
        }
    }

    /** The "error" text of an AssemblyAI error body, lower case. It only classifies the error; it is never shown. */
    static String errorText(String body) {
        if (body == null) return "";
        return field(body, "error").toLowerCase(Locale.ROOT);
    }

    /** True for balance, credit, quota and rate limits; false for a bad key, bad audio or a server error. */
    static boolean isUsageLimit(int http, String error) {
        if (http == 402 || http == 429) return true;
        return error.contains("balance") || error.contains("credit") || error.contains("quota")
            || error.contains("limit") || error.contains("payment");
    }

    static UserError rejection(int http, String error) {
        if (isUsageLimit(http, error)) {
            return new UsageLimit(PROVIDER, http == 429 ? "rate limit, HTTP 429"
                : error.contains("balance") || error.contains("credit") || http == 402
                ? "insufficient balance, HTTP " + http : "HTTP " + http);
        }
        switch (http) {
            case 401: return new UserError("AssemblyAI did not accept the API key. Replace it in Settings.");
            case 400: return new UserError("AssemblyAI could not process this recording or its keywords.");
            case 413: return new UserError("AssemblyAI rejected the recording size.");
            default:
                String message = HttpsPost.errorMessage(PROVIDER, http);
                return new UserError(http >= 500 ? message + " Check usage before retrying." : message);
        }
    }

    /** A job that AssemblyAI accepted but could not finish. */
    static UserError jobFailure(String error) {
        String lower = error.toLowerCase(Locale.ROOT);
        if (isUsageLimit(0, lower)) {
            return new UsageLimit(PROVIDER, lower.contains("balance") || lower.contains("credit")
                ? "insufficient balance" : "usage limit");
        }
        return new UserError("AssemblyAI could not transcribe this recording. Check that it has speech and try again.");
    }

    static String modelTitle(String used) {
        if (used == null || used.isBlank() || "assemblyai-stt-3-7".equals(used)) return "AssemblyAI · STT-3.7";
        if ("universal-2".equals(used)) return "AssemblyAI · Universal-2";
        return "AssemblyAI · " + used;
    }

    /** Builds a transcript from a completed /v2/transcript reply. Word times are in milliseconds. */
    static Transcript readTranscript(String json, boolean separateSpeakers) throws IOException {
        JSONObject reply;
        try {
            reply = new JSONObject(json);
        } catch (JSONException error) {
            throw new IOException("Could not read the AssemblyAI transcript.");
        }
        Map<String, Integer> speakers = new HashMap<>();
        List<Transcript.Turn> turns = new ArrayList<>();
        StringBuilder content = new StringBuilder();
        long start = -1;
        long end = -1;
        int speaker = 0;
        JSONArray words = reply.optJSONArray("words");
        for (int i = 0; words != null && i < words.length(); i++) {
            JSONObject word = words.optJSONObject(i);
            if (word == null) continue;
            String text = word.optString("text", "").strip();
            if (text.isEmpty()) continue;
            long wordStart = word.optLong("start", -1);
            long wordEnd = word.optLong("end", -1);
            String label = word.isNull("speaker") ? "" : word.optString("speaker", "").strip();
            int assigned = !separateSpeakers || label.isEmpty() ? 0
                : speakers.computeIfAbsent(label, unused -> speakers.size() + 1);
            if (content.length() > 0 && (assigned != speaker || Transcript.breaksTurn(start, end, wordStart))) {
                turns.add(new Transcript.Turn(start, end, speaker, content.toString(), false,
                    separateSpeakers && speaker == 0));
                content.setLength(0);
                start = end = -1;
            }
            if (content.length() == 0) speaker = assigned;
            else content.append(' ');
            content.append(text);
            if (start < 0) start = wordStart;
            end = Math.max(end, Math.max(wordEnd, wordStart));
        }
        if (content.length() > 0) {
            turns.add(new Transcript.Turn(start, end, speaker, content.toString(), false,
                separateSpeakers && speaker == 0));
        }
        String fallback = reply.optString("text", "");
        if (turns.isEmpty() && !fallback.isBlank() && !"null".equals(fallback)) {
            turns.add(new Transcript.Turn(-1, -1, 0, fallback.strip(), false, separateSpeakers));
        }
        String attribution = separateSpeakers && speakers.isEmpty() && !turns.isEmpty()
            ? "AssemblyAI returned no speaker labels. Assign speakers in the transcript." : "";
        Transcript result = new Transcript(modelTitle(reply.optString("speech_model_used", "")), attribution,
            separateSpeakers);
        result.turns.addAll(turns);
        return result;
    }
}
