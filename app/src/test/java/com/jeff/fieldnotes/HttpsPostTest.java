package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/** The one HTTPS POST setup that ElevenLabs and OpenAI share. */
public class HttpsPostTest {
    private static final class FakeConnection extends HttpURLConnection {
        final CountDownLatch disconnected = new CountDownLatch(1);

        FakeConnection() throws IOException {
            super(new URL("https://example.invalid/"));
            setInstanceFollowRedirects(true);
        }

        @Override public void disconnect() {
            disconnected.countDown();
        }

        @Override public boolean usingProxy() {
            return false;
        }

        @Override public void connect() {}

        long fixedLength() {
            return fixedContentLengthLong;
        }
    }

    @Test
    public void everyRequestGetsTheSameSafeSettings() throws IOException {
        FakeConnection http = new FakeConnection();
        new HttpsPost(http, 60_000, 1234);
        assertFalse(http.getInstanceFollowRedirects());
        assertEquals("POST", http.getRequestMethod());
        assertTrue(http.getDoOutput());
        assertEquals(HttpsPost.CONNECT_TIMEOUT_MS, http.getConnectTimeout());
        assertEquals(60_000, http.getReadTimeout());
        assertEquals(1234, http.fixedLength());
    }

    @Test
    public void cancelDropsTheConnectionAndStopsTheCaller() throws Exception {
        FakeConnection http = new FakeConnection();
        HttpsPost post = new HttpsPost(http, 1000, 0);
        post.checkCancelled();
        post.cancel();
        assertTrue(http.disconnected.await(5, TimeUnit.SECONDS));
        assertTrue(post.cancelled());
        try {
            post.checkCancelled();
            fail();
        } catch (CancellationException expected) {
            // Stopped.
        }
    }

    @Test
    public void cancelWhenWatchesAFlag() throws Exception {
        FakeConnection http = new FakeConnection();
        HttpsPost post = new HttpsPost(http, 1000, 0);
        boolean[] stop = {false};
        Thread watcher = post.cancelWhen(() -> stop[0]);
        assertFalse(http.disconnected.await(100, TimeUnit.MILLISECONDS));
        stop[0] = true;
        assertTrue(http.disconnected.await(5, TimeUnit.SECONDS));
        watcher.join(5000);
    }

    @Test
    public void readAllStopsAtTheLimit() throws IOException {
        byte[] reply = "hello".getBytes(StandardCharsets.UTF_8);
        assertEquals("hello", HttpsPost.readAll(new ByteArrayInputStream(reply), 10));
        try {
            HttpsPost.readAll(new ByteArrayInputStream(new byte[40_000]), 20_000);
            fail();
        } catch (IOException expected) {
            assertEquals("Reply too large", expected.getMessage());
        }
    }

    @Test
    public void oneErrorTableForEveryProvider() {
        assertEquals("OpenAI did not accept the API key. Replace it in Settings.", HttpsPost.errorMessage("OpenAI", 401));
        assertEquals("ElevenLabs did not accept the API key. Replace it in Settings.",
            ElevenLabsTranscription.rejection(401, "").getMessage());
        assertEquals("ElevenLabs is unavailable right now. Try again later. Check usage before retrying.",
            ElevenLabsTranscription.rejection(503, "").getMessage());
        assertEquals("ElevenLabs could not process this recording or its keywords.",
            ElevenLabsTranscription.rejection(422, "").getMessage());
        assertFalse(ElevenLabsTranscription.rejection(404, "").getMessage().contains("model name"));
        assertTrue(ElevenLabsTranscription.rejection(402, "") instanceof ElevenLabsTranscription.UsageLimit);
    }
}
