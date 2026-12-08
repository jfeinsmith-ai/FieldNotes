package com.jeff.fieldnotes;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Every summary a recording has, one Markdown file each in its {@code summaries} folder. A file is named
 * {@code <created millis>--<template>.md}, so the template that wrote it and its order survive without a database.
 * Before 2.3.3 build 26 a recording held one {@code summary.md}; {@link #list} moves that file into the folder
 * the first time the recording is opened, labeled by the template its content shows.
 */
final class SummaryFiles {
    static final String LEGACY = "summary.md";
    static final String UNKNOWN_TEMPLATE = "Summary";
    private static final String FOLDER = "summaries";
    private static final String SELECTED = "selected-summary.txt";
    private static final Pattern NAME = Pattern.compile("^(\\d{1,19})--(.+)\\.md$");

    private SummaryFiles() {}

    /** One saved summary. {@code label} tells apart two summaries made from the same template. */
    static final class Entry {
        final File file;
        final long created;
        final String template;
        final String label;

        Entry(File file, long created, String template, String label) {
            this.file = file;
            this.created = created;
            this.template = template;
            this.label = label;
        }
    }

    static File folder(File recording) {
        return new File(recording, FOLDER);
    }

    /** Summaries oldest first, after moving a pre-build-26 summary into the folder. */
    static List<Entry> list(File recording) throws IOException {
        migrate(recording);
        File[] files = folder(recording).listFiles(File::isFile);
        List<Entry> entries = new ArrayList<>();
        if (files == null) return entries;
        for (File file : files) {
            Matcher name = NAME.matcher(file.getName());
            if (!name.matches()) continue;
            if (file.length() == 0) continue;
            entries.add(new Entry(file, Long.parseLong(name.group(1)), name.group(2), name.group(2)));
        }
        entries.sort(Comparator.<Entry>comparingLong(entry -> entry.created).thenComparing(entry -> entry.file.getName()));
        Map<String, Integer> totals = new HashMap<>();
        for (Entry entry : entries) totals.merge(entry.template, 1, Integer::sum);
        Map<String, Integer> seen = new HashMap<>();
        List<Entry> labeled = new ArrayList<>();
        for (Entry entry : entries) {
            int number = seen.merge(entry.template, 1, Integer::sum);
            String label = totals.get(entry.template) > 1 ? entry.template + " " + number : entry.template;
            labeled.add(new Entry(entry.file, entry.created, entry.template, label));
        }
        return labeled;
    }

    static boolean any(File recording) throws IOException {
        return !list(recording).isEmpty();
    }

    /** The template name a prompt file gives its summaries: its filename without {@code .md}. */
    static String template(String promptFilename) {
        String name = promptFilename.replaceFirst("(?i)\\.md$", "").strip();
        return name.isEmpty() ? UNKNOWN_TEMPLATE : name;
    }

    /** A file for a new summary, not yet written. Its time is bumped if another summary holds the same name. */
    static File newFile(File recording, String promptFilename, long now) throws IOException {
        File folder = NoteStore.makeDirectory(folder(recording));
        String template = template(promptFilename);
        File file;
        long time = now;
        do {
            file = new File(folder, time + "--" + template + ".md");
            time++;
        } while (file.exists());
        return file;
    }

    /** The file a regenerated summary is saved to: it keeps the old one's place, under the new template's name. */
    static File replacement(Entry old, String promptFilename) {
        return new File(old.file.getParentFile(), old.created + "--" + template(promptFilename) + ".md");
    }

    /** The prompt filename that wrote a summary, for preselecting it when the summary is regenerated. */
    static String promptFilename(Entry entry) {
        return entry.template + ".md";
    }

    /** The summary to show: the one last viewed or saved, else the newest. Null when there are none. */
    static Entry selected(File recording, List<Entry> entries) {
        if (entries.isEmpty()) return null;
        String name = readSmall(new File(recording, SELECTED));
        for (Entry entry : entries) if (entry.file.getName().equals(name)) return entry;
        return entries.get(entries.size() - 1);
    }

    static void select(File recording, File summary) {
        try {
            Files.write(new File(recording, SELECTED).toPath(), summary.getName().getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            // Only the remembered tab is lost; the newest summary shows instead.
        }
    }

    /** The summary whose title names the recording: the first one made, so a later mind map doesn't rename it. */
    static Entry titleSource(List<Entry> entries) {
        return entries.isEmpty() ? null : entries.get(0);
    }

    static void delete(Entry entry) throws IOException {
        if (!entry.file.delete() && entry.file.exists()) throw new IOException("Could not delete the summary.");
    }

    /**
     * Moves {@code summary.md} (or, after an interrupted save, its {@code .bak}) into the folder. The move is a
     * rename on the same disk, so the old summary is never copied, rewritten or lost halfway.
     */
    static void migrate(File recording) throws IOException {
        File legacy = new File(recording, LEGACY);
        File backup = new File(recording, LEGACY + ".bak");
        File source = legacy.isFile() ? legacy : backup.isFile() ? backup : null;
        if (source == null) return;
        String content = new String(Files.readAllBytes(source.toPath()), StandardCharsets.UTF_8);
        if (content.isBlank()) {
            source.delete();
            if (source == legacy) backup.delete();
            return;
        }
        File target = newFile(recording, legacyTemplate(content) + ".md", Math.max(0, source.lastModified()));
        try {
            Files.move(source.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException unsupported) {
            Files.move(source.toPath(), target.toPath());
        }
        if (source == legacy) backup.delete();
        new File(recording, LEGACY + ".new").delete();
    }

    /** Which built-in template most likely wrote an old single summary, judged from what it contains. */
    static String legacyTemplate(String content) {
        if (TaskMarkdown.isSavedChecklist(content)) return SummaryFiles.template(NoteStore.TODO_PROMPT);
        if (VisitNotesMarkdown.isVisitSummary(content)) return SummaryFiles.template(NoteStore.VISIT_PROMPT);
        Matcher frontmatter = Markdown.FRONTMATTER.matcher(content.stripLeading());
        if (frontmatter.find() && frontmatter.group(1).contains("meeting-notes")) {
            return SummaryFiles.template(NoteStore.MEETING_PROMPT);
        }
        return UNKNOWN_TEMPLATE;
    }

    private static String readSmall(File file) {
        try {
            return file.isFile() ? new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8).strip() : "";
        } catch (IOException e) {
            return "";
        }
    }
}
