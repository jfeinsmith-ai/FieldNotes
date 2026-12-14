package com.jeff.fieldnotes;

import java.io.File;
import java.io.IOException;
import java.util.Locale;
import java.util.Set;

/**
 * Whether a recording's audio is in the export folder, for the badge on the recordings list.
 * Each <b>Save audio to folder</b> leaves a small note in the recording's folder naming the
 * export folder and the file it wrote. When Fieldnotes can list the export folder, a recording
 * counts as saved if that file is still there, or, for saves made before the note existed, if
 * the folder holds a file whose name starts with the recording's time stamp
 * ({@link AudioExportName}), with or without a name or a " (2)" after it.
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
     * @param folder the export folder now chosen, or null when none is
     * @param exportName the name Save audio to folder would give the recording now
     * @param inFolder the names of the files in the export folder, or null when they can't be listed
     */
    static boolean isSaved(String marker, String folder, String exportName, Set<String> inFolder) {
        if (folder == null) return false;
        String[] lines = marker == null ? new String[0] : marker.split("\n", 2);
        boolean markedHere = lines.length == 2 && lines[0].trim().equals(folder);
        if (inFolder == null) return markedHere;
        if (markedHere && containsIgnoringCase(inFolder, lines[1].trim())) return true;
        String stamp = stamp(exportName);
        if (stamp == null) return false;
        for (String name : inFolder) {
            String lower = name.toLowerCase(Locale.ROOT);
            if (!lower.endsWith(".wav")) continue;
            String base = lower.substring(0, lower.length() - 4);
            if (base.equals(stamp) || base.startsWith(stamp + " ")) return true;
        }
        return false;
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

    private static boolean containsIgnoringCase(Set<String> names, String wanted) {
        for (String name : names) if (name.equalsIgnoreCase(wanted)) return true;
        return false;
    }
}
