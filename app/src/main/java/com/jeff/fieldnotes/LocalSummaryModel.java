package com.jeff.fieldnotes;

import android.content.Context;
import android.net.Uri;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.function.IntConsumer;

final class LocalSummaryModel {
    static final String DOWNLOAD_URL = "https://huggingface.co/litert-community/Qwen2.5-1.5B-Instruct"
        + "/resolve/60257f9f1d00ca1f24cc5ce3b829b4139be1ca2b/"
        + "Qwen2.5-1.5B-Instruct_multi-prefill-seq_q8_ekv4096.litertlm?download=true";
    private static final long SIZE = 1_597_922_856L;
    private static final String SHA256 = "c4a9b7289365ab80fe599b844b77ad253eb3c53fb0e5d963d699146a6f01255e";

    private LocalSummaryModel() {}

    static File file(Context context) {
        return new File(context.getFilesDir(), "qwen2.5-1.5b-summary.litertlm");
    }

    static boolean isInstalled(Context context) {
        return file(context).length() == SIZE;
    }

    static void install(Context context, Uri uri, IntConsumer progress) throws IOException {
        if (isInstalled(context)) return;
        File target = file(context);
        if (target.getParentFile().getUsableSpace() < SIZE + 32 * 1024 * 1024L) {
            throw new IOException("Free at least 1.7 GB for the model copy inside Fieldnotes.");
        }
        File temporary = new File(target.getParentFile(), target.getName() + ".part");
        try {
            MessageDigest hash = MessageDigest.getInstance("SHA-256");
            long copied = 0;
            try (InputStream in = context.getContentResolver().openInputStream(uri);
                 OutputStream out = Files.newOutputStream(temporary.toPath())) {
                if (in == null) throw new IOException("Android could not open the model file.");
                byte[] buffer = new byte[256 * 1024];
                int count;
                while ((count = in.read(buffer)) != -1) {
                    copied += count;
                    if (copied > SIZE) throw new IOException("Choose the Qwen model from the download link.");
                    hash.update(buffer, 0, count);
                    out.write(buffer, 0, count);
                    progress.accept((int) (copied * 100 / SIZE));
                }
            }
            StringBuilder checksum = new StringBuilder(64);
            for (byte value : hash.digest()) checksum.append(String.format(Locale.ROOT, "%02x", value & 0xff));
            if (copied != SIZE || !SHA256.contentEquals(checksum)) {
                throw new IOException("The download is incomplete or is a different model file.");
            }
            Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE,
                StandardCopyOption.REPLACE_EXISTING);
        } catch (NoSuchAlgorithmException failure) {
            throw new IOException("Android could not verify the model.", failure);
        } finally {
            Files.deleteIfExists(temporary.toPath());
        }
    }
}
