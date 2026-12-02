package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class VisitChecksTest {
    private static final String NOTE = "# Visit Summary | 2026-12-01\n\n## At a Glance\n"
        + "Back pain for two days. The doctor diagnosed a lumbar strain.\n\n"
        + "## What Happened\n\n### History\nPain started lifting a box.\n\n### Exam Findings\nTender lower back.\n\n"
        + "## Key Findings and Decisions\nLumbar strain.\n\n### Reasoning\nMechanical pain.\n\n"
        + "## Action Items\n### Patient\n- [ ] Take ibuprofen #owner/patient\n\n"
        + "## Open Questions and Items to Verify\n- Ask about work.\n";

    @Test
    public void questionsAndPatientSpeechAreNotAnAssessment() {
        assertFalse(VisitChecks.coversAssessment("[00:01] Doctor: Have you been diagnosed with diabetes?\n"
            + "[00:05] Patient: No. My last doctor wanted an x-ray and gave me 200 mg of ibuprofen."));
    }

    @Test
    public void providerResultsAndPlansAreAnAssessment() {
        assertTrue(VisitChecks.coversAssessment("[04:00] Doctor: Okay. Your x-ray shows no fracture."));
        assertTrue(VisitChecks.coversAssessment("Doctor: I'm going to order some blood work."));
        assertTrue(VisitChecks.coversAssessment("Doctor: Come back in two weeks."));
    }

    @Test
    public void aCoveredVisitIsUnchanged() {
        assertEquals(NOTE, VisitChecks.withoutUnsupported(NOTE, "Doctor: The plan is rest and ice."));
    }

    @Test
    public void unsupportedSectionsAreClearedWhenTheVisitEndsEarly() {
        String checked = VisitChecks.withoutUnsupported(NOTE, "Doctor: Where does it hurt?\nPatient: My back.");
        assertTrue(checked, checked.contains("Back pain for two days."));
        assertFalse(checked, checked.contains("lumbar strain"));
        assertFalse(checked, checked.contains("Lumbar strain"));
        assertFalse(checked, checked.contains("Mechanical pain"));
        assertFalse(checked, checked.contains("Tender"));
        assertFalse(checked, checked.contains("ibuprofen"));
        assertTrue(checked, checked.contains("Pain started lifting a box."));
        assertTrue(checked, checked.contains("### Exam Findings\n\n" + VisitChecks.NOT_COVERED));
        assertTrue(checked, checked.contains("## Key Findings and Decisions\n\n" + VisitChecks.NOT_COVERED));
        assertTrue(checked, checked.contains("- Ask about work."));
    }
}
