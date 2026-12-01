package com.jeff.fieldnotes;

import android.content.Context;
import android.net.Uri;
import android.text.format.Formatter;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

enum SpeechModels {
    SMALL("Small English", "vosk-model-small-en-us-0.15", "40 MB", "About 300 MB for a typical small Vosk model"),
    ENHANCED("Enhanced English", "vosk-model-en-us-0.22-lgraph", "128 MB", "Varies by device"),
    FULL("Full English", "vosk-model-en-us-0.22", "1.8 GB", "Vosk large models can use up to 16 GB");

    final String title;
    final String directory;
    final String downloadSize;
    final String memory;
    private static final String PREF = "speech_model";
    private static final long MAX_EXTRACTED = 8L << 30;

    SpeechModels(String title, String directory, String downloadSize, String memory) {
        this.title = title;
        this.directory = directory;
        this.downloadSize = downloadSize;
        this.memory = memory;
    }

    String downloadUrl() {
        return "https://alphacephei.com/vosk/models/" + directory + ".zip";
    }

    private File root(Context context) {
        return new File(context.getNoBackupFilesDir(), "speech");
    }

    File path(Context context) {
        return new File(root(context), directory);
    }

    boolean installed(Context context) {
        return this == SMALL || new File(path(context), ".ready").isFile();
    }

    static SpeechModels selected(Context context) {
        String name = context.getSharedPreferences("settings", Context.MODE_PRIVATE).getString(PREF, "");
        for (SpeechModels model : values()) {
            if (model.name().equals(name) && model.installed(context)) return model;
        }
        return SMALL;
    }

    void select(Context context) {
        if (installed(context)) {
            context.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().putString(PREF, name()).apply();
        }
    }

    String storage(Context context) {
        File ready = new File(path(context), ".ready");
        try {
            if (ready.isFile()) {
                String bytes = NoteStore.read(ready);
                if (!bytes.isBlank()) return Formatter.formatFileSize(context, Long.parseLong(bytes));
                // Existing Small installations predate the size marker.
                return Formatter.formatFileSize(context, bytesIn(path(context)));
            }
        } catch (IOException | NumberFormatException ignored) {
            return "Unavailable";
        }
        return "Unpacked on first use";
    }

    private static long bytesIn(File entry) {
        File[] children = entry.listFiles();
        if (children == null) return entry.length();
        long bytes = 0;
        for (File child : children) bytes += bytesIn(child);
        return bytes;
    }

    File prepare(Context context) throws IOException {
        if (new File(path(context), ".ready").isFile()) return path(context);
        if (this != SMALL) throw new IOException("Install " + title + " in Settings first.");
        try (InputStream asset = context.getAssets().open("speech-model.zip")) {
            install(context, asset, ignored -> {}, Transcription::checkCancelled);
        }
        return path(context);
    }

    void importZip(Context context, Uri uri, Consumer<String> status) throws IOException {
        if (this == SMALL || installed(context)) return;
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("Could not open the model ZIP.");
            install(context, input, status, () -> {});
        }
    }

    private void install(Context context, InputStream input, Consumer<String> status, Runnable check)
        throws IOException {
        File root = NoteStore.makeDirectory(root(context));
        clearIncompleteOperations(root);
        File destination = path(context);
        File stage = Files.createTempDirectory(root.toPath(), ".install-").toFile();
        File model = new File(stage, directory);
        long bytes = 0;
        long lastUpdate = 0;
        try {
            try (ZipInputStream zip = new ZipInputStream(new java.io.BufferedInputStream(input))) {
                ZipEntry entry;
                byte[] buffer = new byte[65536];
                while ((entry = zip.getNextEntry()) != null) {
                    check.run();
                    String name = entry.getName();
                    if (!name.startsWith(directory + "/")) throw invalid();
                    File file = new File(stage, name);
                    if (!file.getCanonicalFile().toPath().startsWith(model.getCanonicalFile().toPath())) throw invalid();
                    if (entry.isDirectory()) {
                        NoteStore.makeDirectory(file);
                    } else {
                        NoteStore.makeDirectory(file.getParentFile());
                        try (java.io.OutputStream output = Files.newOutputStream(file.toPath(),
                            java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE)) {
                            int count;
                            while ((count = zip.read(buffer)) != -1) {
                                check.run();
                                bytes += count;
                                if (bytes > MAX_EXTRACTED) throw invalid();
                                output.write(buffer, 0, count);
                                if (bytes - lastUpdate >= 16L * 1024 * 1024) {
                                    lastUpdate = bytes;
                                    status.accept("Installing " + title + " · " + Formatter.formatFileSize(context, bytes));
                                }
                            }
                        }
                    }
                    zip.closeEntry();
                }
            }
            for (String file : new String[]{"am/final.mdl", "conf/model.conf", "conf/mfcc.conf",
                    this == FULL ? "graph/HCLG.fst" : "graph/HCLr.fst"}) {
                if (!new File(model, file).isFile() || new File(model, file).length() == 0) throw invalid();
            }
            if (this != FULL && new File(model, "graph/Gr.fst").length() == 0) throw invalid();
            check.run();
            NoteStore.write(new File(model, ".ready"), Long.toString(bytes));
            // An earlier build may have left a partial Small install after cancellation.
            deleteTree(destination);
            Files.move(model.toPath(), destination.toPath(), java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } finally {
            deleteTree(stage);
        }
    }

    private IOException invalid() {
        return new IOException("Choose the original " + directory + ".zip download.");
    }

    void remove(Context context) throws IOException {
        if (this == SMALL) return;
        if (selected(context) == this) SMALL.select(context);
        File installed = path(context);
        if (!installed.exists()) return;
        clearIncompleteOperations(root(context));
        File trash = Files.createTempDirectory(root(context).toPath(), ".remove-").toFile();
        try {
            Files.move(installed.toPath(), new File(trash, directory).toPath(),
                java.nio.file.StandardCopyOption.ATOMIC_MOVE);
        } finally {
            deleteTree(trash);
        }
    }

    private static void clearIncompleteOperations(File root) throws IOException {
        File[] remnants = root.listFiles(file -> file.getName().startsWith(".install-")
            || file.getName().startsWith(".remove-"));
        if (remnants != null) for (File remnant : remnants) deleteTree(remnant);
    }

    private static void deleteTree(File file) throws IOException {
        File[] children = file.listFiles();
        if (children != null) for (File child : children) deleteTree(child);
        Files.deleteIfExists(file.toPath());
    }
}
