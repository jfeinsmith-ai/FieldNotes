package com.jeff.fieldnotes;

import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.BufferedOutputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

final class Wave {
    static final int SAMPLE_RATE = 16000;
    static final int HEADER_BYTES = 44;
    static final long MAX_DATA_BYTES = 0xffff_ffffL - HEADER_BYTES - 1;

    private Wave() {}

    static void finish(File file) throws IOException {
        try (RandomAccessFile audio = new RandomAccessFile(file, "rw")) {
            long size = Math.max(0, audio.length() - HEADER_BYTES) & ~1L;
            if (size > MAX_DATA_BYTES) throw new IOException("Recording exceeds the WAV size limit.");
            audio.setLength(HEADER_BYTES + size);
            audio.seek(0);
            audio.write(header(size));
        }
    }

    static void copyFieldnotesRecording(InputStream input, File destination) throws IOException {
        byte[] sourceHeader = input.readNBytes(HEADER_BYTES);
        if (sourceHeader.length != HEADER_BYTES) throw invalidFieldnotesWave();
        long size = Integer.toUnsignedLong(ByteBuffer.wrap(sourceHeader)
            .order(ByteOrder.LITTLE_ENDIAN).getInt(40));
        if (size < 2 || size > MAX_DATA_BYTES || size % 2 != 0 || !Arrays.equals(sourceHeader, header(size))) {
            throw invalidFieldnotesWave();
        }
        try (OutputStream output = new BufferedOutputStream(new FileOutputStream(destination))) {
            output.write(sourceHeader);
            byte[] buffer = new byte[65536];
            long remaining = size;
            while (remaining > 0) {
                int count = input.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                if (count < 0) throw new IOException("The WAV file is incomplete.");
                output.write(buffer, 0, count);
                remaining -= count;
            }
            if (input.read() != -1) throw invalidFieldnotesWave();
        }
    }

    private static IOException invalidFieldnotesWave() {
        return new NotFieldnotesWave();
    }

    /** The file is not a 16 kHz mono 16-bit WAV in Fieldnotes' exact layout, so it must be decoded instead. */
    static final class NotFieldnotesWave extends IOException {
        NotFieldnotesWave() {
            super("Choose a WAV file exported by Fieldnotes.");
        }
    }

    static long seconds(File file) {
        return Math.max(0, file.length() - HEADER_BYTES) / (2 * SAMPLE_RATE);
    }

    static byte[] header(long size) {
        ByteBuffer header = ByteBuffer.allocate(HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN);
        header.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt((int) (36 + size));
        header.put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16);
        header.putShort((short) 1).putShort((short) 1).putInt(SAMPLE_RATE).putInt(SAMPLE_RATE * 2);
        header.putShort((short) 2).putShort((short) 16);
        header.put("data".getBytes(StandardCharsets.US_ASCII)).putInt((int) size);
        return header.array();
    }
}
