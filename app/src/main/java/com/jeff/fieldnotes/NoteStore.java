package com.jeff.fieldnotes;

import android.content.Context;
import android.util.AtomicFile;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

final class NoteStore {
    static final String MEETING_PROMPT = "Meeting Notes.md";
    static final String TODO_PROMPT = "To-do Voice Memo.md";
    static final String VISIT_PROMPT = "Doctor Visit Notes.md";
    static final String IMPORTED_RECORDING = "Recorded (imported)";
    private final File root;
    private final Context context;

    NoteStore(Context context) {
        this.context = context.getApplicationContext();
        root = context.getFilesDir();
    }

    File newRecording(boolean imported) throws IOException {
        return newRecording(imported, null);
    }

    /** An imported file's original recording time, when its metadata has one, becomes the entry time. */
    File newRecording(boolean imported, Instant recordedAt) throws IOException {
        long time = recordedAt == null ? System.currentTimeMillis() : recordedAt.toEpochMilli();
        File recording = makeDirectory(new File(recordings(), time + "-" + UUID.randomUUID()));
        try {
            write(new File(recording, "entry-time.txt"),
                origin(imported, recordedAt != null) + "\n" + ZoneId.systemDefault().getId());
            return recording;
        } catch (IOException error) {
            recording.delete();
            throw error;
        }
    }

    static String origin(boolean imported, boolean originalDate) {
        if (!imported) return "Recorded";
        return originalDate ? IMPORTED_RECORDING : "Imported";
    }

    private File recordings() throws IOException {
        return makeDirectory(new File(root, "recordings"));
    }

    File[] listRecordings(File active) throws IOException {
        File[] entries = recordings().listFiles(File::isDirectory);
        if (entries == null) throw new IOException("Could not read the recordings folder.");
        Arrays.sort(entries, Comparator.comparing(File::getName).reversed());
        List<File> notes = new ArrayList<>();
        for (File entry : entries) {
            if (entry.equals(active)) continue;
            File audio = audio(entry);
            if (audio.isFile() && audio.length() > Wave.HEADER_BYTES) {
                if (new File(entry, "unfinished").exists()) {
                    Wave.finish(audio);
                    new File(entry, "unfinished").delete();
                }
                notes.add(entry);
            }
        }
        return notes.toArray(new File[0]);
    }

    File prompts() throws IOException {
        File folder = makeDirectory(new File(root, "prompts"));
        seedPrompt(folder, MEETING_PROMPT, "meeting-notes-prompt.md", ".seeded");
        seedPrompt(folder, TODO_PROMPT, "todo-voice-memo-prompt.md", ".todo-seeded");
        seedPrompt(folder, VISIT_PROMPT, "doctor-visit-notes-prompt.md", ".visit-seeded");
        return folder;
    }

    private void seedPrompt(File folder, String name, String asset, String marker) throws IOException {
        File seeded = new File(folder, marker);
        if (seeded.exists()) return;
        File prompt = new File(folder, name);
        if (!prompt.exists()) {
            try (InputStream stream = context.getAssets().open(asset)) {
                write(prompt, new String(stream.readAllBytes(), StandardCharsets.UTF_8));
            }
        }
        write(seeded, "");
    }

    File[] listPrompts() throws IOException {
        File[] entries = prompts().listFiles(file -> file.isFile() && file.getName().endsWith(".md"));
        if (entries == null) throw new IOException("Could not read saved prompts.");
        Arrays.sort(entries, Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        return entries;
    }

    static File speakerNames(File note) {
        return new File(note, "speaker-names.txt");
    }

    static File transcriptFilename(File note) {
        return new File(note, "transcript-filename.txt");
    }

    static String name(File note) {
        String title = note.getName();
        return title.endsWith(".md") ? title.substring(0, title.length() - 3) : title;
    }

    static File displayName(File recording) {
        return new File(recording, "display-name.txt");
    }

    static EntryTime entryTime(File recording) throws IOException {
        long time = Long.parseLong(recording.getName().split("-", 2)[0]);
        String[] metadata = read(new File(recording, "entry-time.txt")).split("\n", 2);
        String origin = metadata.length == 2 ? metadata[0] : "Recording entry";
        ZoneId zone = metadata.length == 2 ? ZoneId.of(metadata[1]) : ZoneId.systemDefault();
        return new EntryTime(Instant.ofEpochMilli(time), zone, origin);
    }

    static final class EntryTime {
        private final Instant instant;
        private final ZoneId zone;
        private final String origin;

        EntryTime(Instant instant, ZoneId zone, String origin) {
            this.instant = instant;
            this.zone = zone;
            this.origin = origin;
        }

        LocalDate date() {
            return instant.atZone(zone).toLocalDate();
        }

        boolean originalDateKnown() {
            return origin.equals("Recorded") || origin.equals(IMPORTED_RECORDING);
        }

        /**
         * Name suggested when exporting the WAV: its local entry time. That is the start time, or
         * the import time for an import whose file had no date, the same time the app shows.
         */
        String audioExportName() {
            return audioExportName(null);
        }

        /** As {@link #audioExportName()}, followed by the recording's name when it has one. */
        String audioExportName(String title) {
            return AudioExportName.of(instant, zone, title);
        }

        String display() {
            return DateTimeFormatter.ofPattern("MMM d, yyyy 'at' h:mm a", Locale.US).withZone(zone).format(instant);
        }

        String header() {
            return origin + " " + display() + " "
                + DateTimeFormatter.ofPattern("z", Locale.US).withZone(zone).format(instant);
        }
    }

    static File audio(File note) {
        return new File(note, "audio.wav");
    }

    static File transcript(File note) {
        return new File(note, "transcript.txt");
    }

    /** A visible note about how the transcript was made, such as an ElevenLabs fallback. */
    static File transcriptionNotice(File note) {
        return new File(note, "transcription-notice.txt");
    }

    static String read(File file) throws IOException {
        AtomicFile atomic = new AtomicFile(file);
        try {
            return new String(atomic.readFully(), StandardCharsets.UTF_8);
        } catch (FileNotFoundException e) {
            if (file.exists()) throw e;
            return "";
        }
    }

    static void write(File file, String text) throws IOException {
        AtomicFile atomic = new AtomicFile(file);
        FileOutputStream stream = atomic.startWrite();
        try {
            stream.write(text.getBytes(StandardCharsets.UTF_8));
            atomic.finishWrite(stream);
        } catch (IOException | RuntimeException e) {
            atomic.failWrite(stream);
            throw e;
        }
    }

    static File makeDirectory(File folder) throws IOException {
        if (!folder.isDirectory() && !folder.mkdirs() && !folder.isDirectory()) {
            throw new IOException("Could not create a local folder.");
        }
        return folder;
    }

    static void deleteRecording(File note) throws IOException {
        File[] files = note.listFiles();
        if (files == null) throw new IOException("Could not open the recording folder.");
        for (File file : files) {
            if (file.isDirectory()) {
                File[] children = file.listFiles();
                if (children == null) throw new IOException("Could not open " + file.getName() + ".");
                for (File child : children) {
                    if (!child.delete()) throw new IOException("Could not remove " + child.getName() + ".");
                }
            }
            if (!file.delete()) throw new IOException("Could not remove " + file.getName() + ".");
        }
        if (!note.delete()) throw new IOException("Could not remove the recording folder.");
    }
}
