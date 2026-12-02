package com.jeff.fieldnotes;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;

/**
 * One HTTPS POST to a cloud service (ElevenLabs, OpenAI) with the settings every call here shares: no redirects, so a
 * key header never follows one; a 20 second connect timeout; a fixed-length body; and cancellation that drops the
 * connection from another thread. Response and error bodies are never logged.
 */
final class HttpsPost {
    static final int CONNECT_TIMEOUT_MS = 20_000;
    private final HttpURLConnection http;
    private volatile boolean cancelled;

    HttpsPost(HttpURLConnection http, int readTimeoutMs, long bodyLength) throws IOException {
        this.http = http;
        http.setInstanceFollowRedirects(false);
        http.setConnectTimeout(CONNECT_TIMEOUT_MS);
        http.setReadTimeout(readTimeoutMs);
        http.setRequestMethod("POST");
        http.setDoOutput(true);
        http.setFixedLengthStreamingMode(bodyLength);
    }

    static HttpsPost open(String url, int readTimeoutMs, long bodyLength) throws IOException {
        return new HttpsPost((HttpURLConnection) new URL(url).openConnection(), readTimeoutMs, bodyLength);
    }

    HttpURLConnection connection() {
        return http;
    }

    /** Stops the request: any blocked read or write fails, and {@link #checkCancelled} throws. */
    void cancel() {
        if (cancelled) return;
        cancelled = true;
        // disconnect() can block on a slow socket, so it never runs on the caller's (often the UI) thread.
        new Thread(http::disconnect, "https-cancel").start();
    }

    boolean cancelled() {
        return cancelled;
    }

    void checkCancelled() {
        if (cancelled) throw new CancellationException();
    }

    /**
     * Cancels this request once {@code stop} turns true, for callers that only have a flag to check. Returns the
     * watcher thread; interrupt it when the request ends.
     */
    Thread cancelWhen(BooleanSupplier stop) {
        Thread watcher = new Thread(() -> {
            try {
                while (!stop.getAsBoolean()) Thread.sleep(500);
                cancel();
            } catch (InterruptedException finished) {
                // The request ended first.
            }
        }, "https-cancel-watch");
        watcher.start();
        return watcher;
    }

    /** Up to {@code limit} bytes of the error body as text, or empty. Callers keep only short status codes from it. */
    String errorBody(int limit) {
        try (InputStream error = http.getErrorStream()) {
            if (error == null) return "";
            return new String(error.readNBytes(limit), StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException ignored) {
            return "";
        }
    }

    /** The whole response body, failing past {@code limit} bytes. */
    static String readAll(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        byte[] buffer = new byte[16_384];
        for (int read; (read = in.read(buffer)) > 0; ) {
            bytes.write(buffer, 0, read);
            if (bytes.size() > limit) throw new IOException("Reply too large");
        }
        return bytes.toString(StandardCharsets.UTF_8.name());
    }

    /** The message shown for an HTTP error from a cloud service, the same wording for every provider. */
    static String errorMessage(String provider, int status) {
        if (status == 401 || status == 403) return provider + " did not accept the API key. Replace it in Settings.";
        if (status == 404) return provider + " does not offer that model to this key. Check the model name in Settings.";
        if (status == 400) return provider + " rejected the request. Check the model name in Settings.";
        if (status == 413) return "This transcript is too long for " + provider + ".";
        if (status == 429) return provider + " is rate limiting this key or the account is out of credit. Try again later.";
        if (status >= 500) return provider + " is unavailable right now. Try again later.";
        return provider + " returned an error (" + status + ").";
    }
}
