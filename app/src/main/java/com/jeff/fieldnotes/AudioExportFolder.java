package com.jeff.fieldnotes;

import android.content.ContentResolver;
import android.content.Context;
import android.content.Intent;
import android.content.UriPermission;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/**
 * The folder that <b>Save to folder</b> writes audio to with one tap. The user picks it once
 * (in Settings, or the first time they tap the button); Fieldnotes keeps a persisted
 * read/write grant on it, so no picker opens after that. Files get the same names as
 * <b>Export audio</b> ({@link AudioExportName}). A file already in the folder is never
 * overwritten: the new one gets " (2)", " (3)" and so on before ".wav".
 */
final class AudioExportFolder {
    private static final String KEY = "audio_export_folder";
    private static final int ACCESS = Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION;

    private AudioExportFolder() {}

    /** The picker that chooses the folder. */
    static Intent picker() {
        return new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE)
            .addFlags(ACCESS | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
    }

    /** The chosen folder, or null when none is chosen or Android no longer grants access to it. */
    static Uri folder(Context context) {
        String saved = AppSettings.prefs(context).getString(KEY, null);
        if (saved == null) return null;
        Uri tree = Uri.parse(saved);
        for (UriPermission grant : context.getContentResolver().getPersistedUriPermissions()) {
            if (grant.getUri().equals(tree) && grant.isWritePermission()) return tree;
        }
        return null;
    }

    /** Whether a folder was chosen but its access was lost (folder deleted, storage removed, app data restored). */
    static boolean lost(Context context) {
        return AppSettings.prefs(context).getString(KEY, null) != null && folder(context) == null;
    }

    /** Keeps access to {@code tree} across restarts and makes it the export folder. */
    static void choose(Context context, Uri tree) {
        ContentResolver resolver = context.getContentResolver();
        resolver.takePersistableUriPermission(tree, ACCESS);
        String old = AppSettings.prefs(context).getString(KEY, null);
        AppSettings.prefs(context).edit().putString(KEY, tree.toString()).apply();
        if (old != null && !old.equals(tree.toString())) release(resolver, Uri.parse(old));
    }

    static void clear(Context context) {
        String old = AppSettings.prefs(context).getString(KEY, null);
        AppSettings.prefs(context).edit().remove(KEY).apply();
        if (old != null) release(context.getContentResolver(), Uri.parse(old));
    }

    private static void release(ContentResolver resolver, Uri tree) {
        try {
            resolver.releasePersistableUriPermission(tree, ACCESS);
        } catch (SecurityException alreadyGone) {
            // Nothing to release.
        }
    }

    /** A short name for the folder, e.g. "Music/Fieldnotes" or "SD card: Recordings". */
    static String label(Context context) {
        String saved = AppSettings.prefs(context).getString(KEY, null);
        if (saved == null) return "";
        try {
            return label(DocumentsContract.getTreeDocumentId(Uri.parse(saved)));
        } catch (RuntimeException e) {
            return "the chosen folder";
        }
    }

    /**
     * Turns a tree's document id into something readable. External storage ids look like
     * {@code primary:Music/Fieldnotes}, or {@code 1A2B-3C4D:Recordings} on an SD card.
     */
    static String label(String documentId) {
        if (documentId == null || documentId.isBlank()) return "the chosen folder";
        int colon = documentId.indexOf(':');
        if (colon < 0) return documentId;
        String volume = documentId.substring(0, colon);
        String path = documentId.substring(colon + 1).replaceAll("/+$", "");
        boolean internal = volume.equals("primary") || volume.equals("home");
        if (volume.equals("home")) path = path.isEmpty() ? "Documents" : "Documents/" + path;
        if (internal) return path.isEmpty() ? "Internal storage" : path;
        return path.isEmpty() ? "SD card" : "SD card: " + path;
    }

    /** {@code name}, or the first of "name (2).wav", "name (3).wav"… not in {@code taken} (case ignored). */
    static String uniqueName(String name, Set<String> taken) {
        Set<String> lower = new HashSet<>();
        for (String t : taken) lower.add(t.toLowerCase(Locale.ROOT));
        if (!lower.contains(name.toLowerCase(Locale.ROOT))) return name;
        int dot = name.lastIndexOf('.');
        String base = dot > 0 ? name.substring(0, dot) : name;
        String ext = dot > 0 ? name.substring(dot) : "";
        for (int n = 2; ; n++) {
            String candidate = base + " (" + n + ")" + ext;
            if (!lower.contains(candidate.toLowerCase(Locale.ROOT))) return candidate;
        }
    }

    /**
     * Copies {@code audio} into the folder as {@code name} (or a numbered variant).
     * Runs off the main thread. Returns the name the file got.
     */
    static String save(Context context, Uri tree, File audio, String name) throws IOException {
        ContentResolver resolver = context.getContentResolver();
        String root = DocumentsContract.getTreeDocumentId(tree);
        Uri parent = DocumentsContract.buildDocumentUriUsingTree(tree, root);
        String fileName = uniqueName(name, children(resolver, tree, root));
        Uri created;
        try {
            created = DocumentsContract.createDocument(resolver, parent, wavType(), fileName);
        } catch (RuntimeException e) {
            throw new IOException("Fieldnotes can no longer write to the export folder. Choose it again in Settings.", e);
        }
        if (created == null) throw new IOException("Could not create the file in the export folder.");
        boolean done = false;
        try (OutputStream output = resolver.openOutputStream(created, "wt")) {
            if (output == null) throw new IOException("Could not write to the export folder.");
            Files.copy(audio.toPath(), output);
            done = true;
        } finally {
            if (!done) {
                try {
                    DocumentsContract.deleteDocument(resolver, created);
                } catch (IOException | RuntimeException cleanup) {
                    android.util.Log.w("Fieldnotes", "Could not remove a partial export", cleanup);
                }
            }
        }
        return displayName(resolver, created, fileName);
    }

    /**
     * The MIME type Android itself maps ".wav" to. Storage providers append an extension when
     * the type and the name's extension disagree, which would give "name.wav.wav".
     */
    private static String wavType() {
        String type = MimeTypeMap.getSingleton().getMimeTypeFromExtension("wav");
        return type == null ? "audio/x-wav" : type;
    }

    /**
     * The names of the files in the export folder, or null when it can't be listed (no grant,
     * folder gone). Runs off the main thread.
     */
    static Set<String> names(Context context, Uri tree) {
        Set<String> names = new HashSet<>();
        try {
            String root = DocumentsContract.getTreeDocumentId(tree);
            Uri list = DocumentsContract.buildChildDocumentsUriUsingTree(tree, root);
            try (Cursor rows = context.getContentResolver().query(list,
                new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
                if (rows == null) return null;
                while (rows.moveToNext()) {
                    String child = rows.getString(0);
                    if (child != null) names.add(child);
                }
            }
        } catch (RuntimeException e) {
            android.util.Log.w("Fieldnotes", "Could not list the export folder", e);
            return null;
        }
        return names;
    }

    private static Set<String> children(ContentResolver resolver, Uri tree, String root) {
        Set<String> names = new HashSet<>();
        Uri list = DocumentsContract.buildChildDocumentsUriUsingTree(tree, root);
        try (Cursor rows = resolver.query(list,
            new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            while (rows != null && rows.moveToNext()) {
                String child = rows.getString(0);
                if (child != null) names.add(child);
            }
        } catch (RuntimeException e) {
            android.util.Log.w("Fieldnotes", "Could not list the export folder", e);
        }
        return names;
    }

    private static String displayName(ContentResolver resolver, Uri document, String fallback) {
        try (Cursor row = resolver.query(document,
            new String[]{DocumentsContract.Document.COLUMN_DISPLAY_NAME}, null, null, null)) {
            if (row != null && row.moveToFirst() && row.getString(0) != null) return row.getString(0);
        } catch (RuntimeException e) {
            // Fall back to the name asked for.
        }
        return fallback;
    }
}
