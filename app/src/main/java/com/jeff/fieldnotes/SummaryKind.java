package com.jeff.fieldnotes;

/** Which built-in post-processing a summary prompt gets. Custom prompts get the generic handling. */
enum SummaryKind {
    CUSTOM, MEETING_NOTES, TODO_MEMO, VISIT_NOTES;

    static SummaryKind forPrompt(String filename) {
        if (NoteStore.MEETING_PROMPT.equals(filename)) return MEETING_NOTES;
        if (NoteStore.TODO_PROMPT.equals(filename)) return TODO_MEMO;
        if (NoteStore.VISIT_PROMPT.equals(filename)) return VISIT_NOTES;
        return CUSTOM;
    }

    /** Short description shown under the prompt name in the picker, or empty. */
    String pickerHint() {
        switch (this) {
            case TODO_MEMO:
                return "Create a checklist for Obsidian Tasks.";
            case VISIT_NOTES:
                return "Summarize a medical appointment with dated follow-up tasks.";
            default:
                return "";
        }
    }
}
