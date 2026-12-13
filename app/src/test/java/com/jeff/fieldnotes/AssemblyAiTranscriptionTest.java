package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.json.JSONObject;
import org.junit.Test;

import java.io.IOException;
import java.util.List;

public class AssemblyAiTranscriptionTest {
    private static final String TWO_SPEAKERS = "{\"id\":\"abc\",\"status\":\"completed\","
        + "\"speech_model_used\":\"assemblyai-stt-3-7\",\"text\":\"Hello there. Hi, doctor.\",\"words\":["
        + "{\"text\":\"Hello\",\"start\":100,\"end\":400,\"confidence\":0.98,\"speaker\":\"A\"},"
        + "{\"text\":\"there.\",\"start\":420,\"end\":800,\"confidence\":0.97,\"speaker\":\"A\"},"
        + "{\"text\":\"Hi,\",\"start\":1000,\"end\":1200,\"confidence\":0.95,\"speaker\":\"B\"},"
        + "{\"text\":\"doctor.\",\"start\":1210,\"end\":1600,\"confidence\":0.95,\"speaker\":\"B\"}]}";

    @Test
    public void requestUsesTheCurrentModelsWithLanguageDetection() throws Exception {
        JSONObject body = new JSONObject(AssemblyAiTranscription.submitBody(
            "https://cdn.assemblyai.com/upload/x", true, List.of("Feinsmith", "Fieldnotes")));
        assertEquals("https://cdn.assemblyai.com/upload/x", body.getString("audio_url"));
        assertEquals("assemblyai-stt-3-7", body.getJSONArray("speech_models").getString(0));
        assertEquals("universal-2", body.getJSONArray("speech_models").getString(1));
        assertTrue(body.getBoolean("language_detection"));
        assertTrue(body.getBoolean("speaker_labels"));
        assertEquals(2, body.getJSONArray("keyterms_prompt").length());
        assertFalse(body.has("speech_model"));
    }

    @Test
    public void keytermsAreLeftOutWhenThereAreNone() throws Exception {
        JSONObject body = new JSONObject(AssemblyAiTranscription.submitBody("https://x", false, List.of()));
        assertFalse(body.has("keyterms_prompt"));
        assertFalse(body.getBoolean("speaker_labels"));
    }

    @Test
    public void wordsBecomeTurnsBySpeakerInMilliseconds() throws IOException {
        Transcript transcript = AssemblyAiTranscription.readTranscript(TWO_SPEAKERS, true);
        assertEquals("AssemblyAI · STT-3.7", transcript.model);
        assertEquals(2, transcript.turns.size());
        assertEquals("Hello there.", transcript.turns.get(0).text);
        assertEquals(1, transcript.turns.get(0).speaker);
        assertEquals(100, transcript.turns.get(0).startMs);
        assertEquals(800, transcript.turns.get(0).endMs);
        assertEquals("Hi, doctor.", transcript.turns.get(1).text);
        assertEquals(2, transcript.turns.get(1).speaker);
        assertEquals("", transcript.attribution);
    }

    @Test
    public void withoutSpeakersWordsJoinUntilAPause() throws IOException {
        String json = "{\"text\":\"One two three\",\"speech_model_used\":\"universal-2\",\"words\":["
            + "{\"text\":\"One\",\"start\":0,\"end\":200,\"speaker\":null},"
            + "{\"text\":\"two\",\"start\":250,\"end\":400,\"speaker\":null},"
            + "{\"text\":\"three\",\"start\":3000,\"end\":3300,\"speaker\":null}]}";
        Transcript transcript = AssemblyAiTranscription.readTranscript(json, false);
        assertEquals("AssemblyAI · Universal-2", transcript.model);
        assertEquals(2, transcript.turns.size());
        assertEquals("One two", transcript.turns.get(0).text);
        assertEquals(0, transcript.turns.get(0).speaker);
        assertEquals("three", transcript.turns.get(1).text);
    }

    @Test
    public void missingSpeakerLabelsAreFlagged() throws IOException {
        String json = "{\"text\":\"Hello\",\"words\":[{\"text\":\"Hello\",\"start\":0,\"end\":300,\"speaker\":null}]}";
        Transcript transcript = AssemblyAiTranscription.readTranscript(json, true);
        assertTrue(transcript.attribution.contains("no speaker labels"));
        assertTrue(transcript.turns.get(0).uncertain);
    }

    @Test
    public void textIsUsedWhenThereAreNoWords() throws IOException {
        Transcript transcript = AssemblyAiTranscription.readTranscript("{\"text\":\" Just text. \",\"words\":[]}", false);
        assertEquals(1, transcript.turns.size());
        assertEquals("Just text.", transcript.turns.get(0).text);
        assertTrue(AssemblyAiTranscription.readTranscript("{\"text\":null,\"words\":null}", false).turns.isEmpty());
    }

    @Test(expected = IOException.class)
    public void malformedRepliesFail() throws IOException {
        AssemblyAiTranscription.readTranscript("not json", false);
    }

    @Test
    public void balanceAndRateLimitsTriggerTheFallback() {
        assertEquals("insufficient balance, HTTP 401", ((CloudTranscriber.UsageLimit) AssemblyAiTranscription
            .rejection(401, AssemblyAiTranscription.errorText("{\"error\":\"Insufficient account balance\"}"))).reason);
        assertTrue(AssemblyAiTranscription.rejection(429, "") instanceof CloudTranscriber.UsageLimit);
        assertTrue(AssemblyAiTranscription.rejection(402, "") instanceof CloudTranscriber.UsageLimit);
        assertTrue(AssemblyAiTranscription.jobFailure("Your account balance is too low")
            instanceof CloudTranscriber.UsageLimit);
    }

    @Test
    public void otherErrorsShowTheirOwnMessage() {
        UserError badKey = AssemblyAiTranscription.rejection(401,
            AssemblyAiTranscription.errorText("{\"error\":\"Authentication error, API token missing/invalid\"}"));
        assertFalse(badKey instanceof CloudTranscriber.UsageLimit);
        assertEquals("AssemblyAI did not accept the API key. Replace it in Settings.", badKey.getMessage());
        assertTrue(AssemblyAiTranscription.rejection(503, "").getMessage().contains("unavailable"));
        UserError failed = AssemblyAiTranscription.jobFailure("Transcoding failed. File does not appear to contain audio.");
        assertFalse(failed instanceof CloudTranscriber.UsageLimit);
        assertFalse(failed.getMessage().contains("Transcoding"));
        assertEquals("", AssemblyAiTranscription.errorText("not json"));
        assertEquals("", AssemblyAiTranscription.errorText(null));
    }

    @Test
    public void retryAfterIsBounded() {
        assertEquals(2_000, AssemblyAiTranscription.retryAfter("2"));
        assertEquals(30_000, AssemblyAiTranscription.retryAfter("600"));
        assertEquals(1_000, AssemblyAiTranscription.retryAfter("0"));
        assertEquals(5_000, AssemblyAiTranscription.retryAfter(null));
    }

    @Test
    public void keytermsAllowSixWords() throws IOException {
        assertEquals(List.of("one two three four five six"),
            AssemblyAiTranscription.parseKeyterms("one two three four five six"));
        try {
            AssemblyAiTranscription.parseKeyterms("one two three four five six seven");
            throw new AssertionError("Seven words should fail");
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("six words"));
        }
    }
}
