package com.jeff.fieldnotes;

import java.text.BreakIterator;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class TranscriptCommitments {
    private static final Pattern COMMITMENT = Pattern.compile(
        "(?i)^(I|we)(?:\\h+will|['’]ll|\\h+commit to)\\h+((?!not\\b|never\\b)\\S.*)$");
    private static final Pattern NAME_PERIOD = Pattern.compile(
        "(?<![\\p{L}.])(?:(?i:Mr|Mrs|Ms|Mx|Dr|Prof|Rev|Hon|St)|\\p{Lu})\\.(?=\\h+\\p{Lu})");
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
                String item = "- [ ] **" + owner + ":** " + task + TaskMarkdown.dueDateSuffix(task, recordingDate, "");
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
        if (!period.find()) return speech;
        // Keep offsets aligned so the extracted task retains its original punctuation.
        StringBuilder text = new StringBuilder(speech);
        do {
            text.setCharAt(period.end() - 1, '\u2060');
        } while (period.find());
        return text.toString();
    }

    static String forExport(String markdown) {
        return SOURCE.matcher(markdown).replaceAll("");
    }
}
