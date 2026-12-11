package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class TranscriptionEngineTest {
    @Test
    public void elevenLabsIsTheDefaultEngine() {
        assertEquals(TranscriptionEngine.ELEVENLABS, TranscriptionEngine.fromPreference(""));
        assertEquals(TranscriptionEngine.ELEVENLABS, TranscriptionEngine.fromPreference(null));
        assertEquals(TranscriptionEngine.ELEVENLABS, TranscriptionEngine.fromPreference("garbage"));
        assertEquals(TranscriptionEngine.ON_DEVICE, TranscriptionEngine.fromPreference("ON_DEVICE"));
    }

    @Test
    public void withoutAKeyElevenLabsFallsBackToOnDevice() {
        assertEquals(TranscriptionEngine.ON_DEVICE,
            TranscriptionEngine.effective(TranscriptionEngine.ELEVENLABS, false));
        assertEquals(TranscriptionEngine.ELEVENLABS,
            TranscriptionEngine.effective(TranscriptionEngine.ELEVENLABS, true));
        assertEquals(TranscriptionEngine.ON_DEVICE,
            TranscriptionEngine.effective(TranscriptionEngine.ON_DEVICE, true));
    }

    @Test
    public void fallbackNoticesSayWhatHappenedAndWhy() {
        String noKey = TranscriptionEngine.noKeyNotice("Small English");
        assertTrue(noKey.contains("No ElevenLabs API key"));
        assertTrue(noKey.contains("Small English"));
        String limit = TranscriptionEngine.limitNotice("quota exceeded, HTTP 401", "Small English");
        assertTrue(limit.contains("usage limit (quota exceeded, HTTP 401)"));
        assertTrue(limit.contains("on your phone with Small English"));
    }

    @Test
    public void readsTheStatusFromAnElevenLabsErrorBody() {
        assertEquals("quota_exceeded", ElevenLabsTranscription.errorStatus(
            "{\"detail\":{\"status\":\"quota_exceeded\",\"message\":\"This request exceeds your quota of 10000.\"}}"));
        assertEquals("", ElevenLabsTranscription.errorStatus("not json"));
        assertEquals("", ElevenLabsTranscription.errorStatus((String) null));
    }

    @Test
    public void tokenQuotaAndRateLimitsTriggerTheFallback() {
        assertTrue(ElevenLabsTranscription.isUsageLimit(401, "quota_exceeded"));
        assertTrue(ElevenLabsTranscription.isUsageLimit(402, ""));
        assertTrue(ElevenLabsTranscription.isUsageLimit(429, "too_many_concurrent_requests"));
        assertTrue(ElevenLabsTranscription.isUsageLimit(429, ""));
        assertTrue(ElevenLabsTranscription.isUsageLimit(403, "insufficient_credits"));
        assertTrue(ElevenLabsTranscription.rejection(401, "quota_exceeded")
            instanceof ElevenLabsTranscription.UsageLimit);
        assertEquals("quota exceeded, HTTP 401",
            ((ElevenLabsTranscription.UsageLimit) ElevenLabsTranscription.rejection(401, "quota_exceeded")).reason);
        assertEquals("HTTP 429", ((ElevenLabsTranscription.UsageLimit) ElevenLabsTranscription.rejection(429, "")).reason);
    }

    @Test
    public void otherErrorsStillShowTheirOwnMessage() {
        assertFalse(ElevenLabsTranscription.isUsageLimit(401, "invalid_api_key"));
        assertFalse(ElevenLabsTranscription.isUsageLimit(400, ""));
        assertFalse(ElevenLabsTranscription.isUsageLimit(500, ""));
        UserError badKey = ElevenLabsTranscription.rejection(401, "invalid_api_key");
        assertFalse(badKey instanceof ElevenLabsTranscription.UsageLimit);
        assertEquals("ElevenLabs did not accept the API key. Replace it in Settings.", badKey.getMessage());
    }

    @Test
    public void settingsShowsVersionNameAndBuild() {
        assertEquals("Fieldnotes 2.3.1 (build 18)", AppVersion.label("2.3.1", 18));
        assertEquals("Fieldnotes unknown (build 0)", AppVersion.label(null, 0));
    }

    @Test
    public void assemblyAiIsASelectableCloudEngine() {
        assertEquals(TranscriptionEngine.ASSEMBLYAI, TranscriptionEngine.fromPreference("ASSEMBLYAI"));
        assertTrue(TranscriptionEngine.ASSEMBLYAI.cloud());
        assertFalse(TranscriptionEngine.ON_DEVICE.cloud());
        assertEquals(TranscriptionEngine.ON_DEVICE,
            TranscriptionEngine.effective(TranscriptionEngine.ASSEMBLYAI, false));
        assertEquals(TranscriptionEngine.ASSEMBLYAI,
            TranscriptionEngine.effective(TranscriptionEngine.ASSEMBLYAI, true));
        assertTrue(TranscriptionEngine.ASSEMBLYAI.newRequest() instanceof AssemblyAiTranscription);
        assertTrue(TranscriptionEngine.ELEVENLABS.newRequest() instanceof ElevenLabsTranscription);
        assertEquals(6, TranscriptionEngine.ASSEMBLYAI.keytermWords());
        assertEquals(5, TranscriptionEngine.ELEVENLABS.keytermWords());
    }

    @Test
    public void assemblyAiNoticesNameAssemblyAi() {
        assertTrue(TranscriptionEngine.ASSEMBLYAI.noKeyNoticeFor("Small English").startsWith("No AssemblyAI API key"));
        assertTrue(TranscriptionEngine.ASSEMBLYAI.limitNoticeFor("insufficient balance, HTTP 401", "Small English")
            .startsWith("AssemblyAI hit a usage limit (insufficient balance, HTTP 401)"));
    }
}
