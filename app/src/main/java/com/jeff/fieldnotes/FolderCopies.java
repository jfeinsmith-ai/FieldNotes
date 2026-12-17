package com.jeff.fieldnotes;

import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;

/**
 * Whether a recording's audio has been saved to the export folder, for the badge on the recordings list.
 * Each <b>Save audio to folder</b> leaves a small note in the recording's folder naming the export folder
 * and the file it wrote. Once that note exists the recording stays "Saved to folder" for good: Fieldnotes
 * never looks in the folder again for it, so a file that something else moves out of the folder (an inbox
 * folder that another app empties, say) doesn't turn the badge back. Saves made before the note existed are
 * found once, by a file whose name starts with the recording's time stamp ({@link AudioExportName}), and
 * then get the note too.
 */
final class FolderCopies {
    static final String MARKER = "saved-to-folder.txt";

    private FolderCopies() {}

    static File marker(File recording) {
        return new File(recording, MARKER);
    }

    /** Records that {@code fileName} was written to the folder {@code folder}. */
    static void remember(File recording, String folder, String fileName) throws IOException {
        NoteStore.write(marker(recording), folder + "\n" + fileName);
    }

    /**
     * @param marker the note's text, or "" when the recording was never saved with the note
     * @return true once the recording has been saved to a folder, whatever has happened to the file since
     */
    static boolean isSaved(String marker) {
        return marker != null && !marker.isBlank();
    }

    /**
     * For a recording with no note: the file in the export folder that an older Save audio to folder wrote
     * for it, or null when there is none.
     *
     * @param exportName the name Save audio to folder would give the recording now
     * @param inFolder the names of the files in the export folder
     */
    static String olderSave(String exportName, Set<String> inFolder) {
        String stamp = stamp(exportName);
        if (stamp == null || inFolder == null) return null;
        for (String name : inFolder) {
            String lower = name.toLowerCase(Locale.ROOT);
            if (!lower.endsWith(".wav")) continue;
            String base = lower.substring(0, lower.length() - 4);
            if (base.equals(stamp) || base.startsWith(stamp + " ")) return name;
        }
        return null;
    }

    /** "fieldnotes-audio 2026-12-05 09-15-00" from a dated export name, or null for an undated one. */
    static String stamp(String exportName) {
        if (exportName == null) return null;
        String lower = exportName.toLowerCase(Locale.ROOT);
        String prefix = "fieldnotes-audio ";
        int length = prefix.length() + "yyyy-mm-dd hh-mm-ss".length();
        if (!lower.startsWith(prefix) || lower.length() < length) return null;
        String stamp = lower.substring(0, length);
        return stamp.substring(prefix.length()).matches("\\d{4}-\\d{2}-\\d{2} \\d{2}-\\d{2}-\\d{2}") ? stamp : null;
    }
}
