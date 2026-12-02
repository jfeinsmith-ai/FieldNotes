package com.jeff.fieldnotes;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Fact-recall scoring for visit notes. Jeff's acceptance bar: medical visits stay test-only until a note recalls
 * at least 95% of the visit's facts, with no contradictions.
 */
final class VisitRecall {
    final Map<String, Pattern> facts = new LinkedHashMap<>();
    final Map<String, Pattern> contradictions = new LinkedHashMap<>();

    static VisitRecall load(String name) throws IOException {
        VisitRecall recall = new VisitRecall();
        for (String line : Files.readAllLines(Paths.get("src/test/resources/visit/" + name), StandardCharsets.UTF_8)) {
            if (line.isBlank() || line.startsWith("#")) continue;
            String[] parts = line.split("\t", 2);
            Pattern pattern = Pattern.compile(parts[1], Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
            if (parts[0].startsWith("!")) recall.contradictions.put(parts[0].substring(1), pattern);
            else recall.facts.put(parts[0], pattern);
        }
        return recall;
    }

    List<String> missing(String note) {
        List<String> missing = new ArrayList<>();
        for (Map.Entry<String, Pattern> fact : facts.entrySet()) {
            if (!fact.getValue().matcher(note).find()) missing.add(fact.getKey());
        }
        return missing;
    }

    List<String> contradicted(String note) {
        List<String> found = new ArrayList<>();
        for (Map.Entry<String, Pattern> claim : contradictions.entrySet()) {
            if (claim.getValue().matcher(note).find()) found.add(claim.getKey());
        }
        return found;
    }

    double recall(String note) {
        return 1.0 - (double) missing(note).size() / facts.size();
    }
}
