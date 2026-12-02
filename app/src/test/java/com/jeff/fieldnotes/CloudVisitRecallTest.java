package com.jeff.fieldnotes;

import static org.junit.Assume.assumeTrue;

import org.junit.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDate;

/**
 * Live check, skipped unless ANTHROPIC_API_KEY or OPENAI_API_KEY is set: runs the simulated ER visit through the
 * cloud path with the seeded Doctor Visit Notes prompt and prints its recall. Writes each note to build/ for review.
 */
public class CloudVisitRecallTest {
    @Test
    public void anthropic() throws Exception {
        run(SummaryEngine.ANTHROPIC, "ANTHROPIC_API_KEY", "FIELDNOTES_ANTHROPIC_MODEL");
    }

    @Test
    public void openAi() throws Exception {
        run(SummaryEngine.OPENAI, "OPENAI_API_KEY", "FIELDNOTES_OPENAI_MODEL");
    }

    private static void run(SummaryEngine engine, String keyVariable, String modelVariable) throws Exception {
        String key = System.getenv(keyVariable);
        assumeTrue(keyVariable + " is not set", key != null && !key.isBlank());
        String model = System.getenv(modelVariable);
        if (model == null || model.isBlank()) model = engine.defaultModel;
        String transcript = read("src/test/resources/visit/er-low-back-pain-transcript.txt");
        String prompt = read("src/main/assets/doctor-visit-notes-prompt.md");
        LocalDate date = LocalDate.of(2026, 12, 1);
        String text = CloudSummarizer.generate(engine, key, model, prompt, transcript, "TRANSCRIPT_DATE: " + date,
            SummaryKind.VISIT_NOTES, status -> {}, () -> false);
        String note = VisitNotesMarkdown.normalize(text, date, date);
        Files.write(Paths.get("build/cloud-visit-" + engine.name().toLowerCase() + ".md"),
            note.getBytes(StandardCharsets.UTF_8));
        VisitRecall recall = VisitRecall.load("er-low-back-pain-facts.tsv");
        System.out.printf("%s %s: recall %.0f%% (%d of %d), missing %s, contradictions %s%n", engine.title, model,
            recall.recall(note) * 100, recall.facts.size() - recall.missing(note).size(), recall.facts.size(),
            recall.missing(note), recall.contradicted(note));
    }

    private static String read(String path) throws Exception {
        return new String(Files.readAllBytes(Paths.get(path)), StandardCharsets.UTF_8);
    }
}
