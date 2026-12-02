package com.jeff.fieldnotes;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Transcript {
    /** A pause longer than this starts a new turn, for every transcription engine. */
    static final long TURN_PAUSE_MS = 1_100;
    /** A turn that has run this long starts over at the next word, for every transcription engine. */
    static final long TURN_MAX_MS = 14_000;

    /** Whether a word starting at {@code wordStart} begins a new turn after one spanning start..end (-1 = unknown). */
    static boolean breaksTurn(long start, long end, long wordStart) {
        return (start >= 0 && wordStart - start > TURN_MAX_MS) || (end >= 0 && wordStart - end > TURN_PAUSE_MS);
    }

    private static final Pattern LEGACY_LABEL = Pattern.compile("^(Speaker \\d+|You):\\s*", Pattern.CASE_INSENSITIVE);
    final String id;
    final String model;
    final String attribution;
    final boolean separateSpeakers;
    final Map<Integer, String> names = new TreeMap<>();
    final List<Turn> turns = new ArrayList<>();
    private int largestSpeakerId;

    static final class Turn {
        final long startMs;
        long endMs;
        int speaker;
        String text;
        final boolean overlap;
        boolean uncertain;

        Turn(long startMs, long endMs, int speaker, String text, boolean overlap, boolean uncertain) {
            this.startMs = startMs;
            this.endMs = endMs;
            this.speaker = speaker;
            this.text = text;
            this.overlap = overlap;
            this.uncertain = uncertain;
        }
    }

    Transcript(String model, String attribution) {
        this(model, attribution, true);
    }

    Transcript(String model, String attribution, boolean separateSpeakers) {
        this(UUID.randomUUID().toString(), model, attribution, separateSpeakers);
    }

    private Transcript(String id, String model, String attribution, boolean separateSpeakers) {
        this.id = id;
        this.model = model;
        this.attribution = attribution;
        this.separateSpeakers = separateSpeakers;
    }

    static boolean exists(File recording) {
        return file(recording).isFile() || NoteStore.transcript(recording).isFile();
    }

    private static File file(File recording) {
        return new File(recording, "transcript.json");
    }

    String speaker(int id) {
        return id == 0 ? "Unassigned" : names.getOrDefault(id, "Speaker " + id);
    }

    void nameSpeaker(int id, String name) {
        if (name.isBlank()) names.remove(id);
        else names.put(id, name);
    }

    List<Integer> speakerIds() {
        List<Integer> ids = new ArrayList<>();
        int end = nextSpeaker();
        for (int id = 1; id < end; id++) ids.add(id);
        return ids;
    }

    int nextSpeaker() {
        return Math.max(largestSpeakerId, turns.stream().mapToInt(turn -> turn.speaker).max().orElse(0)) + 1;
    }

    String sourceKey(int index) {
        return id + "/" + index;
    }

    int sourceIndex(String key) {
        if (!key.startsWith(id + "/")) return -1;
        try {
            int index = Integer.parseInt(key.substring(id.length() + 1));
            return index >= 0 && index < turns.size() ? index : -1;
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static String timestamp(long ms) {
        long seconds = ms / 1000;
        if (seconds < 3600) return String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60);
        return String.format(Locale.US, "%d:%02d:%02d", seconds / 3600, seconds / 60 % 60, seconds % 60);
    }

    String asText(boolean timestamps) {
        StringBuilder text = new StringBuilder();
        for (Turn turn : turns) {
            if (timestamps && turn.startMs >= 0) text.append('[').append(timestamp(turn.startMs)).append("] ");
            if (separateSpeakers) text.append(speaker(turn.speaker)).append(": ");
            text.append(turn.text.replaceAll("\\R", " ")).append('\n');
        }
        return text.toString();
    }

    String exportText(NoteStore.EntryTime entryTime) {
        return entryTime.header() + "\n\n" + asText(true);
    }

    void save(File recording) throws IOException {
        write(file(recording));
    }

    private static File preview(File recording) {
        return new File(recording, "transcript-preview.json");
    }

    static boolean hasPreview(File recording) {
        return preview(recording).isFile();
    }

    void savePreview(File recording) throws IOException {
        write(preview(recording));
    }

    static Transcript readPreview(File recording) throws IOException {
        return readStructured(preview(recording));
    }

    static void acceptPreview(File recording) throws IOException {
        java.nio.file.Files.move(preview(recording).toPath(), file(recording).toPath(),
            java.nio.file.StandardCopyOption.ATOMIC_MOVE, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    static void discardPreview(File recording) throws IOException {
        java.nio.file.Files.deleteIfExists(preview(recording).toPath());
    }

    private void write(File destination) throws IOException {
        try {
            JSONObject json = new JSONObject();
            json.put("schema", 1).put("id", id).put("model", model).put("attribution", attribution)
                .put("separateSpeakers", separateSpeakers).put("largestSpeakerId", nextSpeaker() - 1);
            JSONObject speakers = new JSONObject();
            for (Map.Entry<Integer, String> name : names.entrySet()) {
                speakers.put(name.getKey().toString(), name.getValue());
            }
            json.put("speakers", speakers);
            JSONArray entries = new JSONArray();
            for (Turn turn : turns) {
                entries.put(new JSONObject().put("start", turn.startMs).put("end", turn.endMs)
                    .put("speaker", turn.speaker).put("text", turn.text)
                    .put("overlap", turn.overlap).put("uncertain", turn.uncertain));
            }
            json.put("turns", entries);
            NoteStore.write(destination, json.toString());
        } catch (JSONException e) {
            throw new IOException("Could not save the transcript.", e);
        }
    }

    static Transcript read(File recording) throws IOException {
        if (!file(recording).isFile()) {
            Transcript migrated = fromLegacy(NoteStore.read(NoteStore.transcript(recording)),
                NoteStore.read(NoteStore.speakerNames(recording)));
            if (!migrated.turns.isEmpty()) migrated.save(recording);
            return migrated;
        }
        return readStructured(file(recording));
    }

    private static Transcript readStructured(File file) throws IOException {
        try {
            JSONObject json = new JSONObject(NoteStore.read(file));
            if (json.getInt("schema") != 1) throw new JSONException("Unsupported transcript schema");
            Transcript transcript = new Transcript(json.getString("id"), json.optString("model"),
                json.optString("attribution"), json.optBoolean("separateSpeakers", true));
            transcript.largestSpeakerId = json.optInt("largestSpeakerId");
            JSONObject speakers = json.getJSONObject("speakers");
            java.util.Iterator<String> keys = speakers.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                transcript.names.put(Integer.parseInt(key), speakers.getString(key));
            }
            JSONArray entries = json.getJSONArray("turns");
            for (int i = 0; i < entries.length(); i++) {
                JSONObject turn = entries.getJSONObject(i);
                transcript.turns.add(new Turn(turn.getLong("start"), turn.getLong("end"), turn.getInt("speaker"),
                    turn.getString("text"), turn.getBoolean("overlap"), turn.getBoolean("uncertain")));
            }
            return transcript;
        } catch (JSONException | NumberFormatException e) {
            throw new IOException("Could not read the saved transcript.", e);
        }
    }

    static Transcript fromLegacy(String source, String mappings) {
        Transcript transcript = new Transcript("", "Imported from an earlier version");
        Map<String, String> mapped = new LinkedHashMap<>();
        for (String line : mappings.split("\\R")) {
            int equals = line.indexOf('=');
            if (equals > 0) {
                String name = line.substring(equals + 1).strip();
                if (!name.isBlank()) mapped.put(line.substring(0, equals).strip().toLowerCase(Locale.ROOT), name);
            }
        }
        Map<String, Integer> ids = new LinkedHashMap<>();
        int current = 0;
        for (String raw : source.split("\\R")) {
            String line = raw.strip();
            if (line.isEmpty()) {
                current = 0;
                continue;
            }
            int colon = line.indexOf(':');
            Matcher legacy = LEGACY_LABEL.matcher(line);
            if (colon > 0) {
                String label = line.substring(0, colon).strip();
                String key = label.toLowerCase(Locale.ROOT);
                if (mapped.containsKey(key) || legacy.find()
                    || label.matches("[\\p{Lu}][\\p{L}'’-]*(?: [\\p{Lu}][\\p{L}'’-]*){0,3}")) {
                    current = ids.computeIfAbsent(key, ignored -> ids.size() + 1);
                    if (!label.equalsIgnoreCase("Speaker " + current) || mapped.containsKey(key)) {
                        transcript.nameSpeaker(current, mapped.getOrDefault(key, label));
                    }
                    line = line.substring(colon + 1).strip();
                }
            }
            if (!line.isEmpty()) transcript.turns.add(new Turn(-1, -1, current, line, false, current == 0));
        }
        return transcript;
    }
}
