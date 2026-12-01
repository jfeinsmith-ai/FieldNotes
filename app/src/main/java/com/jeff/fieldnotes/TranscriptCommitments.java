package com.jeff.fieldnotes;

import java.text.BreakIterator;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TranscriptCommitments {
    private static final Pattern COMMITMENT = Pattern.compile(
        "(?i)^(I|we)(?:\\h+will|['’]ll|\\h+commit to)\\h+((?!not\\b|never\\b)\\S.*)$");
    // A period after a title, an initial or a dotted abbreviation such as "U.S." that is followed by a
    // capitalized word. Titles always continue the sentence. Initials and abbreviations end it when the
    // next word usually starts a sentence, as in "plan B. We will".
    private static final Pattern NAME_PERIOD = Pattern.compile(
        "(?<![\\p{L}.])(?:(?<title>(?i:Mr|Mrs|Ms|Mx|Dr|Prof|Rev|Hon|St))|(?:\\p{Lu}\\.)*\\p{Lu})\\."
            + "(?=\\h+(?<next>\\p{Lu}[\\p{L}'’]*))");
    private static final Set<String> SENTENCE_STARTERS = Set.of("i", "we", "you", "he", "she", "they", "it",
        "then", "the", "this", "that", "these", "those", "there", "so", "but", "and", "also", "now", "next",
        "after", "let", "lets", "maybe", "please", "thanks", "ok", "okay", "yes", "no", "our", "my", "what",
        "when", "how", "why", "can", "could", "will", "would", "should", "if");
    private static final Pattern GENERATED_ACTIONS = Pattern.compile(
        "(?m)^## Action Items\\h*\\R[\\s\\S]*?(?=^## |\\z)");
    static final Pattern SOURCE = Pattern.compile(" ?<!-- fieldnotes-source:([a-f0-9-]+/\\d+) -->");

    private TranscriptCommitments() {}

    static String replaceActionItems(String document, Transcript transcript, LocalDate recordingDate) {
        Map<String, String> tasks = new LinkedHashMap<>();
        BreakIterator sentences = BreakIterator.getSentenceInstance(Locale.US);
        for (int index = 0; index < transcript.turns.size(); index++) {
            Transcript.Turn turn = transcript.turns.get(index);
            String speech = turn.text;
            sentences.setText(textForSentenceBoundaries(speech));
            for (int start = sentences.first(), end = sentences.next();
                 end != BreakIterator.DONE; start = end, end = sentences.next()) {
                Matcher commitment = COMMITMENT.matcher(speech.substring(start, end).strip());
                if (!commitment.matches()) continue;
                String owner = commitment.group(1).equalsIgnoreCase("I") && !turn.uncertain
                    ? transcript.speaker(turn.speaker) : "Unassigned";
                String task = commitment.group(2).strip();
                if (task.endsWith("?")) continue;
                task = task.substring(0, 1).toUpperCase(Locale.ROOT) + task.substring(1);
                if (!task.matches("(?s).*[.!?]$")) task += ".";
                String item = "- [ ] **" + owner + ":** " + task
                    + TaskDates.resolve(TaskDates.strip(task), recordingDate, null).suffix(recordingDate);
                String source = turn.startMs < 0 ? "" : " <!-- fieldnotes-source:" + transcript.sourceKey(index) + " -->";
                tasks.putIfAbsent(item, item + source);
            }
        }
        String section = "## Action Items\n\n" + (tasks.isEmpty()
            ? "No explicit action items were established." : String.join("\n", tasks.values())) + "\n\n";
        Matcher previous = GENERATED_ACTIONS.matcher(document);
        if (previous.find()) return previous.replaceFirst(Matcher.quoteReplacement(section)).stripTrailing() + "\n";
        return document.stripTrailing() + "\n\n" + section.stripTrailing() + "\n";
    }

    private static String textForSentenceBoundaries(String speech) {
        Matcher period = NAME_PERIOD.matcher(speech);
        // Keep offsets aligned so the extracted task retains its original punctuation.
        StringBuilder text = new StringBuilder(speech);
        while (period.find()) {
            String next = period.group("next").split("['’]", 2)[0].toLowerCase(Locale.ROOT);
            if (period.group("title") != null || !SENTENCE_STARTERS.contains(next)) {
                text.setCharAt(period.end() - 1, '\u2060');
            }
        }
        return text.toString();
    }

    static String forExport(String markdown) {
        return SOURCE.matcher(markdown).replaceAll("");
    }
}
