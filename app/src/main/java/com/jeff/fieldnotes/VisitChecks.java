package com.jeff.fieldnotes;

import java.util.regex.Pattern;

/**
 * Checks an on-device visit note against the transcript. The small model fills every template section, so when the
 * recording ends before the provider examines, assesses or plans anything, those sections are replaced with a plain
 * statement instead of invented findings, diagnoses, orders and follow-ups.
 */
final class VisitChecks {
    static final String NOT_COVERED = "Not covered in the recording.";
    private static final Pattern ASSESSMENT = Pattern.compile("(?i)\\b(?:diagnos\\w*|prescri\\w*|"
        + "(?:i'?m|i am|we'?re|we are) (?:going to|gonna) (?:order|start|give|send|refer|prescribe|get you|put you)|"
        + "we'?ll (?:order|start|get|send|do|give)|follow[- ]?up|come back|x-?rays?|mri|ct scan|ultrasound|blood work|"
        + "referr\\w*|recommend\\w*|the plan|\\d+ ?(?:mg|milligrams?)|(?:your|the) (?:exam|results?) (?:shows?|is|was|were)|"
        + "blood pressure is|heart rate is|temperature is|looks? (?:normal|fine|good)|tender\\w*|range of motion)\\b");
    private static final Pattern SENTENCE = Pattern.compile("[^.?!]+[.?!]*");
    private static final Pattern UNSUPPORTED_H2 = Pattern.compile("(?i)##\\h+(?:key findings|tests|instructions|next steps"
        + "|action items)\\b.*");
    private static final Pattern UNSUPPORTED_H3 = Pattern.compile("(?i)###\\h+(?:(?:physical )?exam|test results"
        + "|procedures)\\b.*");
    private static final Pattern INVENTED_SENTENCE = Pattern.compile("(?i)\\b(?:diagnos\\w*|treatment|follow-up"
        + "|prescrib\\w*|recommend\\w*|exam(?:ination)? (?:showed|revealed|found))\\b");

    private VisitChecks() {}

    /** Whether the provider says anything that reads as an exam result, assessment or plan, outside questions. */
    static boolean coversAssessment(String transcript) {
        for (String line : transcript.split("\\R")) {
            String speech = line.replaceFirst("^\\[[0-9:]+\\]\\h*", "");
            if (speech.matches("(?i)patient\\b.*")) continue;
            java.util.regex.Matcher sentences = SENTENCE.matcher(speech);
            while (sentences.find()) {
                String sentence = sentences.group().strip();
                if (!sentence.endsWith("?") && ASSESSMENT.matcher(sentence).find()) return true;
            }
        }
        return false;
    }

    /** The note with unsupported sections cleared when the transcript has no assessment, else unchanged. */
    static String withoutUnsupported(String note, String transcript) {
        if (coversAssessment(transcript)) return note;
        StringBuilder output = new StringBuilder();
        boolean sectionCleared = false;
        boolean clearing = false;
        boolean glance = false;
        for (String line : note.split("\\R", -1)) {
            String trimmed = line.strip();
            if (trimmed.matches("#{1,2}\\h.*")) {
                glance = trimmed.matches("(?i)##\\h+at a glance.*");
                sectionCleared = UNSUPPORTED_H2.matcher(trimmed).matches();
                clearing = sectionCleared;
                output.append(line).append('\n');
                if (sectionCleared && !trimmed.matches("(?i)##\\h+action items.*")) {
                    output.append('\n').append(NOT_COVERED).append('\n');
                }
                continue;
            }
            if (trimmed.startsWith("### ") && !sectionCleared) {
                // A What Happened subsection is judged on its own heading.
                clearing = UNSUPPORTED_H3.matcher(trimmed).matches();
                output.append(line).append('\n');
                if (clearing) output.append('\n').append(NOT_COVERED).append('\n');
                continue;
            }
            if (clearing) continue;
            if (glance && !trimmed.isEmpty()) {
                StringBuilder kept = new StringBuilder();
                java.util.regex.Matcher sentences = SENTENCE.matcher(line);
                while (sentences.find()) {
                    if (!INVENTED_SENTENCE.matcher(sentences.group()).find()) kept.append(sentences.group());
                }
                line = kept.toString().stripTrailing();
                if (line.isBlank()) continue;
            }
            output.append(line).append('\n');
        }
        return output.toString().replaceAll("\n{3,}", "\n\n");
    }
}
