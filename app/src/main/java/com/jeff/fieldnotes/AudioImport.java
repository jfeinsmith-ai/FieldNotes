package com.jeff.fieldnotes;

import android.content.Context;
import android.media.AudioFormat;
import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.media.MediaMetadataRetriever;
import android.net.Uri;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.FloatBuffer;
import java.nio.ShortBuffer;
import java.time.Instant;

/**
 * Imports WAV, MP3 and M4A (AAC) audio. A Fieldnotes WAV is copied as is; anything else is decoded with Android's
 * MediaCodec and converted to 16 kHz mono 16-bit WAV, the format every transcription engine here reads.
 */
final class AudioImport {
    private static final long TIMEOUT_US = 10_000;

    private AudioImport() {}

    static void convert(Context context, Uri uri, File destination) throws IOException {
        try (InputStream input = context.getContentResolver().openInputStream(uri)) {
            if (input == null) throw new IOException("Could not open this audio file.");
            Wave.copyFieldnotesRecording(input, destination);
            return;
        } catch (Wave.NotFieldnotesWave notFieldnotes) {
            // Any other WAV, MP3 or M4A is decoded below.
        }
        decode(context, uri, destination);
    }

    /** The original recording time from the file's metadata, or null when it has none. */
    static Instant recordedAt(Context context, Uri uri) {
        try (MediaMetadataRetriever metadata = new MediaMetadataRetriever()) {
            metadata.setDataSource(context, uri);
            return AudioDates.parse(metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DATE), Instant.now());
        } catch (IOException | RuntimeException error) {
            return null;
        }
    }

    private static void decode(Context context, Uri uri, File destination) throws IOException {
        MediaExtractor extractor = new MediaExtractor();
        MediaCodec codec = null;
        try {
            try {
                extractor.setDataSource(context, uri, null);
            } catch (IOException | RuntimeException error) {
                throw new IOException("Fieldnotes can import WAV, MP3 and M4A audio. This file could not be read.");
            }
            MediaFormat format = null;
            for (int i = 0; i < extractor.getTrackCount(); i++) {
                MediaFormat candidate = extractor.getTrackFormat(i);
                String mime = candidate.getString(MediaFormat.KEY_MIME);
                if (mime != null && mime.startsWith("audio/")) {
                    extractor.selectTrack(i);
                    format = candidate;
                    break;
                }
            }
            if (format == null) throw new IOException("This file has no audio track Fieldnotes can read.");
            try {
                codec = MediaCodec.createDecoderByType(format.getString(MediaFormat.KEY_MIME));
                codec.configure(format, null, null, 0);
                codec.start();
            } catch (IOException | RuntimeException error) {
                throw new IOException("This phone cannot decode this audio format. Try WAV, MP3 or M4A.");
            }
            try (OutputStream output = new BufferedOutputStream(new FileOutputStream(destination), 65536)) {
                output.write(Wave.header(0));
                if (run(extractor, codec, output) < 2) throw new IOException("This file has no audio to import.");
            }
            Wave.finish(destination);
        } finally {
            if (codec != null) {
                try {
                    codec.stop();
                } catch (RuntimeException ignored) {
                    // Already stopped or never started.
                }
                codec.release();
            }
            extractor.release();
        }
    }

    private static long run(MediaExtractor extractor, MediaCodec codec, OutputStream output) throws IOException {
        MediaCodec.BufferInfo info = new MediaCodec.BufferInfo();
        PcmResampler resampler = null;
        int encoding = AudioFormat.ENCODING_PCM_16BIT;
        short[] shorts = new short[0];
        float[] floats = new float[0];
        boolean inputDone = false;
        long written = 0;
        while (true) {
            if (!inputDone) {
                int index = codec.dequeueInputBuffer(TIMEOUT_US);
                if (index >= 0) {
                    ByteBuffer buffer = codec.getInputBuffer(index);
                    int size = buffer == null ? -1 : extractor.readSampleData(buffer, 0);
                    if (size < 0) {
                        codec.queueInputBuffer(index, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        inputDone = true;
                    } else {
                        codec.queueInputBuffer(index, 0, size, Math.max(0, extractor.getSampleTime()), 0);
                        extractor.advance();
                    }
                }
            }
            int index = codec.dequeueOutputBuffer(info, TIMEOUT_US);
            if (index == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                if (resampler != null) {
                    resampler.finish();
                    written += resampler.dataBytes();
                }
                MediaFormat format = codec.getOutputFormat();
                resampler = resampler(format, output);
                encoding = encoding(format);
            } else if (index >= 0) {
                ByteBuffer buffer = codec.getOutputBuffer(index);
                if (buffer != null && info.size > 0) {
                    if (resampler == null) {
                        MediaFormat format = codec.getOutputFormat();
                        resampler = resampler(format, output);
                        encoding = encoding(format);
                    }
                    buffer.position(info.offset).limit(info.offset + info.size);
                    buffer = buffer.slice().order(ByteOrder.nativeOrder());
                    if (encoding == AudioFormat.ENCODING_PCM_FLOAT) {
                        FloatBuffer samples = buffer.asFloatBuffer();
                        int count = samples.remaining();
                        if (floats.length < count) floats = new float[count];
                        samples.get(floats, 0, count);
                        resampler.write(floats, count);
                    } else if (encoding == AudioFormat.ENCODING_PCM_16BIT) {
                        ShortBuffer samples = buffer.asShortBuffer();
                        int count = samples.remaining();
                        if (shorts.length < count) shorts = new short[count];
                        samples.get(shorts, 0, count);
                        resampler.write(shorts, count);
                    } else {
                        throw new IOException("This phone decoded the audio in an unsupported format.");
                    }
                }
                codec.releaseOutputBuffer(index, false);
                if ((info.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break;
            }
        }
        if (resampler == null) return written;
        resampler.finish();
        return written + resampler.dataBytes();
    }

    private static PcmResampler resampler(MediaFormat format, OutputStream output) throws IOException {
        return new PcmResampler(format.getInteger(MediaFormat.KEY_SAMPLE_RATE),
            format.getInteger(MediaFormat.KEY_CHANNEL_COUNT), output);
    }

    private static int encoding(MediaFormat format) {
        return format.containsKey(MediaFormat.KEY_PCM_ENCODING)
            ? format.getInteger(MediaFormat.KEY_PCM_ENCODING) : AudioFormat.ENCODING_PCM_16BIT;
    }
}
