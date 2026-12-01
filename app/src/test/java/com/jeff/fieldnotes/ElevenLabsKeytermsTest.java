package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.util.Collections;
import java.util.List;

/** ElevenLabs keyword parsing (spec 2.2.0 batch transcription and 2.2.2 parser crash fix). */
public class ElevenLabsKeytermsTest {
    private static List<String> parse(String input) throws IOException {
        return ElevenLabsTranscription.parseKeyterms(input);
    }

    @Test
    public void blankInputProducesAnEmptyList() throws IOException {
        assertEquals(Collections.emptyList(), parse(""));
        assertEquals(Collections.emptyList(), parse("   \n\t\n  \n"));
    }

    @Test
    public void onePhrasePerLineWithWhitespaceNormalized() throws IOException {
        assertEquals(List.of("Fieldnotes", "Jean Luc Picard", "Obsidian Tasks"),
            parse("  Fieldnotes \r\nJean Luc  Picard\n\n\tObsidian \t Tasks "));
    }

    @Test
    public void unicodeSeparatorsAndNarrowSpacesBecomeOneSpace() throws IOException {
        assertEquals(List.of("New York"), parse("New York"));
        assertEquals(List.of("New York"), parse("New　York"));
    }

    @Test
    public void accentedNamesArePreservedAndComposed() throws IOException {
        assertEquals(List.of("José Núñez", "Zoë", "Ångström"), parse("José Núñez\nZoë\nÅngström"));
    }

    @Test
    public void compatibilityFormsAreNormalized() throws IOException {
        assertEquals(List.of("ABC 123"), parse("ＡＢＣ　１２３"));
    }

    @Test
    public void duplicatesAreRemovedInFirstSeenOrder() throws IOException {
        assertEquals(List.of("Fieldnotes", "Vosk"), parse("Fieldnotes\nVosk\n  Fieldnotes \nFieldnotes"));
    }

    @Test
    public void limitsAreInclusive() throws IOException {
        String fifty = "a".repeat(50);
        assertEquals(List.of(fifty), parse(fifty));
        assertEquals(List.of("one two three four five"), parse("one two three four five"));
        StringBuilder thousand = new StringBuilder();
        for (int i = 0; i < 1000; i++) thousand.append("term").append(i).append('\n');
        assertEquals(1000, parse(thousand.toString()).size());
    }

    @Test
    public void lengthIsCountedInCodePoints() throws IOException {
        String emoji = "😀".repeat(50);
        assertEquals(List.of(emoji), parse(emoji));
    }

    @Test
    public void invalidTermsAreRejected() {
        String[] invalid = {
            "a".repeat(51),
            "one two three four five six",
            "<tag>", "{braces}", "[brackets]", "back\\slash",
            "be\u0007ll", "tab\u0000null",
        };
        for (String term : invalid) {
            IOException error = assertThrows(term, IOException.class, () -> parse(term));
            assertTrue(error.getMessage().contains("keyterm"));
        }
    }

    @Test
    public void moreThanAThousandDistinctTermsAreRejected() {
        StringBuilder input = new StringBuilder();
        for (int i = 0; i <= 1000; i++) input.append("term").append(i).append('\n');
        IOException error = assertThrows(IOException.class, () -> parse(input.toString()));
        assertEquals("Enter up to 1,000 keyterms.", error.getMessage());
    }

    @Test
    public void duplicatesDoNotCountTowardTheLimit() throws IOException {
        StringBuilder input = new StringBuilder();
        for (int i = 0; i < 1500; i++) input.append("term").append(i % 1000).append('\n');
        assertEquals(1000, parse(input.toString()).size());
    }
}
