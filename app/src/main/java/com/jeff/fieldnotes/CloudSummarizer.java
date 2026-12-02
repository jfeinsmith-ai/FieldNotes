package com.jeff.fieldnotes;

import com.anthropic.client.AnthropicClient;
import com.anthropic.client.okhttp.AnthropicOkHttpClient;
import com.anthropic.core.http.StreamResponse;
import com.anthropic.errors.AnthropicIoException;
import com.anthropic.errors.AnthropicServiceException;
import com.anthropic.errors.PermissionDeniedException;
import com.anthropic.errors.UnauthorizedException;
import com.anthropic.helpers.MessageAccumulator;
import com.anthropic.models.messages.ContentBlock;
import com.anthropic.models.messages.Message;
import com.anthropic.models.messages.MessageCreateParams;
import com.anthropic.models.messages.OutputConfig;
import com.anthropic.models.messages.RawMessageStreamEvent;
import com.anthropic.models.messages.StopReason;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Iterator;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Writes a summary with a cloud model and the user's own API key. The whole transcript goes in one request, with the
 * same instructions the on-device model gets, so every prompt (built-in or custom) keeps its post-processing.
 */
final class CloudSummarizer {
    static final long MAX_OUTPUT_TOKENS = 32_000;
    private static final String OPENAI_ENDPOINT = "https://api.openai.com/v1/responses";

    private CloudSummarizer() {}

    static String generate(SummaryEngine engine, String key, String model, String prompt, String transcript,
                           String metadata, SummaryKind kind, Consumer<String> status, BooleanSupplier cancelled)
            throws IOException {
        String system = PromptSummarizer.systemPrompt(prompt, metadata, kind);
        String source = PromptSummarizer.sourceMessage(PromptSummarizer.sourceType(kind) + ":\n" + transcript.strip());
        status.accept("Sending the transcript to " + engine.title + "…");
        String text = engine == SummaryEngine.ANTHROPIC
            ? anthropic(key, model, system, source, status, cancelled)
            : openAi(key, model, system, source, cancelled);
        if (cancelled.getAsBoolean()) throw new CancellationException();
        if (text.isBlank()) throw new PromptSummarizer.GenerationFailure(engine.title + " returned an empty summary.");
        return text.strip();
    }

    static MessageCreateParams anthropicRequest(String model, String system, String source) {
        // Opus 5.5 always thinks; high effort spends more of it on checking the note against the transcript.
        return MessageCreateParams.builder()
            .model(model)
            .maxTokens(MAX_OUTPUT_TOKENS)
            .system(system)
            .outputConfig(OutputConfig.builder().effort(OutputConfig.Effort.HIGH).build())
            .addUserMessage(source)
            .build();
    }

    private static String anthropic(String key, String model, String system, String source,
                                    Consumer<String> status, BooleanSupplier cancelled) throws IOException {
        AnthropicClient client = AnthropicOkHttpClient.builder().apiKey(key)
            .timeout(Duration.ofMinutes(15)).maxRetries(2).build();
        try {
            MessageAccumulator accumulator = MessageAccumulator.create();
            boolean writing = false;
            try (StreamResponse<RawMessageStreamEvent> stream =
                     client.messages().createStreaming(anthropicRequest(model, system, source))) {
                Iterator<RawMessageStreamEvent> events = stream.stream().iterator();
                while (events.hasNext()) {
                    if (cancelled.getAsBoolean()) throw new CancellationException();
                    RawMessageStreamEvent event = events.next();
                    accumulator.accumulate(event);
                    if (!writing && event.isContentBlockDelta() && event.asContentBlockDelta().delta().isText()) {
                        writing = true;
                        status.accept("Writing the summary with Claude…");
                    }
                }
            }
            Message message = accumulator.message();
            StopReason reason = message.stopReason().orElse(null);
            if (StopReason.REFUSAL.equals(reason)) {
                throw new PromptSummarizer.GenerationFailure("Claude declined to summarize this transcript.");
            }
            if (StopReason.MAX_TOKENS.equals(reason)) {
                throw new PromptSummarizer.GenerationFailure("Claude ran out of room before finishing the summary.");
            }
            StringBuilder text = new StringBuilder();
            for (ContentBlock block : message.content()) block.text().ifPresent(part -> text.append(part.text()));
            return text.toString();
        } catch (UnauthorizedException | PermissionDeniedException error) {
            throw new ElevenLabsTranscription.Rejected("Anthropic did not accept the API key. Replace it in Settings.");
        } catch (AnthropicServiceException error) {
            throw new ElevenLabsTranscription.Rejected(serviceMessage("Anthropic", error.statusCode()));
        } catch (AnthropicIoException error) {
            if (cancelled.getAsBoolean()) throw new CancellationException();
            throw new ElevenLabsTranscription.Rejected("Could not reach Anthropic. Check the connection and try again.");
        } finally {
            client.close();
        }
    }

    static String serviceMessage(String provider, int status) {
        if (status == 401 || status == 403) return provider + " did not accept the API key. Replace it in Settings.";
        if (status == 404) return provider + " does not offer that model to this key. Check the model name in Settings.";
        if (status == 400) return provider + " rejected the request. Check the model name in Settings.";
        if (status == 413) return "This transcript is too long for " + provider + ".";
        if (status == 429) return provider + " is rate limiting this key or the account is out of credit. Try again later.";
        if (status >= 500) return provider + " is unavailable right now. Try again later.";
        return provider + " returned an error (" + status + ").";
    }

    static String openAiRequest(String model, String system, String source) {
        try {
            // store=false: OpenAI does not keep the response for later retrieval.
            return new JSONObject().put("model", model).put("instructions", system).put("input", source)
                .put("max_output_tokens", MAX_OUTPUT_TOKENS).put("store", false).toString();
        } catch (JSONException error) {
            throw new IllegalArgumentException(error);
        }
    }

    /** The text of a Responses API reply, or a failure that says why there is none. */
    static String openAiText(String body) {
        try {
            JSONObject response = new JSONObject(body);
            if ("incomplete".equals(response.optString("status"))) {
                JSONObject details = response.optJSONObject("incomplete_details");
                String reason = details == null ? "" : details.optString("reason");
                throw new PromptSummarizer.GenerationFailure(reason.equals("max_output_tokens")
                    ? "OpenAI ran out of room before finishing the summary."
                    : "OpenAI stopped before finishing the summary.");
            }
            StringBuilder text = new StringBuilder();
            boolean refused = false;
            JSONArray output = response.optJSONArray("output");
            for (int index = 0; output != null && index < output.length(); index++) {
                JSONObject item = output.getJSONObject(index);
                if (!"message".equals(item.optString("type"))) continue;
                JSONArray content = item.optJSONArray("content");
                for (int part = 0; content != null && part < content.length(); part++) {
                    JSONObject block = content.getJSONObject(part);
                    if ("output_text".equals(block.optString("type"))) text.append(block.optString("text"));
                    if ("refusal".equals(block.optString("type"))) refused = true;
                }
            }
            if (refused && text.toString().isBlank()) {
                throw new PromptSummarizer.GenerationFailure("OpenAI declined to summarize this transcript.");
            }
            return text.toString();
        } catch (JSONException error) {
            throw new PromptSummarizer.GenerationFailure("OpenAI returned a reply Fieldnotes could not read.");
        }
    }

    private static String openAi(String key, String model, String system, String source, BooleanSupplier cancelled)
            throws IOException {
        HttpURLConnection http = (HttpURLConnection) new URL(OPENAI_ENDPOINT).openConnection();
        Thread watcher = new Thread(() -> {
            try {
                while (!cancelled.getAsBoolean()) Thread.sleep(500);
                http.disconnect();
            } catch (InterruptedException finished) {
                // The request ended first.
            }
        }, "openai-cancel");
        watcher.start();
        try {
            http.setInstanceFollowRedirects(false);
            http.setConnectTimeout(20_000);
            http.setReadTimeout(15 * 60_000);
            http.setRequestMethod("POST");
            http.setDoOutput(true);
            http.setRequestProperty("Authorization", "Bearer " + key);
            http.setRequestProperty("Content-Type", "application/json");
            byte[] request = openAiRequest(model, system, source).getBytes(StandardCharsets.UTF_8);
            http.setFixedLengthStreamingMode(request.length);
            try (OutputStream out = http.getOutputStream()) {
                out.write(request);
            }
            int status = http.getResponseCode();
            if (status != 200) {
                if (http.getErrorStream() != null) http.getErrorStream().close();
                throw new ElevenLabsTranscription.Rejected(serviceMessage("OpenAI", status));
            }
            try (InputStream in = http.getInputStream()) {
                return openAiText(readAll(in));
            }
        } catch (ElevenLabsTranscription.Rejected error) {
            throw error;
        } catch (IOException error) {
            if (cancelled.getAsBoolean()) throw new CancellationException();
            throw new ElevenLabsTranscription.Rejected("Could not reach OpenAI. Check the connection and try again.");
        } finally {
            watcher.interrupt();
            http.disconnect();
        }
    }

    private static String readAll(InputStream in) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[16_384];
        for (int read; (read = in.read(buffer)) > 0; ) {
            bytes.write(buffer, 0, read);
            if (bytes.size() > 4_000_000) throw new IOException("Reply too large");
        }
        return bytes.toString(StandardCharsets.UTF_8.name());
    }
}
