package com.jeff.fieldnotes;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.time.Instant;

public class AudioImportTest {
    private static final Instant NOW = Instant.parse("2026-12-02T00:00:00Z");

    private static short[] samples(ByteArrayOutputStream output) {
        ByteBuffer bytes = ByteBuffer.wrap(output.toByteArray()).order(ByteOrder.LITTLE_ENDIAN);
        short[] result = new short[bytes.remaining() / 2];
        bytes.asShortBuffer().get(result);
        return result;
    }

    @Test
    public void sixteenKilohertzMonoPassesThroughUnchanged() throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PcmResampler resampler = new PcmResampler(16000, 1, output);
        short[] input = {0, 100, -100, 32767, -32768};
        resampler.write(input, input.length);
        resampler.finish();
        assertEquals(10, resampler.dataBytes());
        org.junit.Assert.assertArrayEquals(input, samples(output));
    }

    @Test
    public void stereoIsAveragedToMono() throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PcmResampler resampler = new PcmResampler(16000, 2, output);
        resampler.write(new short[]{1000, 3000, -200, 200, 32767, 32767}, 6);
        resampler.finish();
        org.junit.Assert.assertArrayEquals(new short[]{2000, 0, 32767}, samples(output));
    }

    @Test
    public void fortyFourKilohertzStereoBecomesSixteenKilohertzWithTheSameDuration() throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PcmResampler resampler = new PcmResampler(44100, 2, output);
        short[] second = new short[44100 * 2];
        java.util.Arrays.fill(second, (short) 1234);
        resampler.write(second, second.length);
        resampler.finish();
        short[] result = samples(output);
        assertEquals(16000, result.length);
        for (short sample : result) assertEquals(1234, sample);
    }

    @Test
    public void floatSamplesAreScaledToSixteenBit() throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PcmResampler resampler = new PcmResampler(48000, 1, output);
        float[] input = new float[48000];
        java.util.Arrays.fill(input, 0.5f);
        resampler.write(input, input.length);
        resampler.finish();
        short[] result = samples(output);
        assertEquals(16000, result.length);
        assertEquals(16384, result[100], 1);
    }

    @Test
    public void lowerRatesAreInterpolatedUp() throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        PcmResampler resampler = new PcmResampler(8000, 1, output);
        resampler.write(new short[]{0, 1000, 2000}, 3);
        resampler.finish();
        org.junit.Assert.assertArrayEquals(new short[]{0, 500, 1000, 1500, 2000, 2000}, samples(output));
    }

    @Test
    public void unsupportedFormatsAreRejected() {
        try {
            new PcmResampler(0, 1, new ByteArrayOutputStream());
            fail();
        } catch (IOException expected) {
            assertTrue(expected.getMessage().contains("sample rate"));
        }
    }

    @Test
    public void anotherAppsWavIsRecognizedForDecodingInsteadOfRejected() throws IOException {
        // A 44.1 kHz WAV is not in Fieldnotes' layout, so the importer decodes it rather than refusing it.
        byte[] header = Wave.header(4);
        ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN).putInt(24, 44100);
        byte[] file = new byte[48];
        System.arraycopy(header, 0, file, 0, 44);
        File destination = Files.createTempFile("import", ".wav").toFile();
        try {
            Wave.copyFieldnotesRecording(new ByteArrayInputStream(file), destination);
            fail();
        } catch (Wave.NotFieldnotesWave expected) {
            // Decoded by AudioImport instead.
        } finally {
            destination.delete();
        }
    }

    @Test
    public void fieldnotesWavStillCopiesDirectly() throws IOException {
        byte[] file = new byte[48];
        System.arraycopy(Wave.header(4), 0, file, 0, 44);
        file[44] = 7;
        File destination = Files.createTempFile("import", ".wav").toFile();
        try {
            Wave.copyFieldnotesRecording(new ByteArrayInputStream(file), destination);
            org.junit.Assert.assertArrayEquals(file, Files.readAllBytes(destination.toPath()));
        } finally {
            destination.delete();
        }
    }

    @Test
    public void mp4CreationTimeIsTheRecordingDate() {
        assertEquals(Instant.parse("2026-11-15T10:30:45Z"), AudioDates.parse("20261115T103045.000Z", NOW));
        assertEquals(Instant.parse("2026-11-15T10:30:45Z"), AudioDates.parse("20261115T103045", NOW));
        assertEquals(Instant.parse("2026-11-15T10:30:45Z"), AudioDates.parse("2026-11-15T10:30:45Z", NOW));
    }

    @Test
    public void missingOrImplausibleMetadataDatesAreIgnored() {
        assertNull(AudioDates.parse(null, NOW));
        assertNull(AudioDates.parse("", NOW));
        assertNull(AudioDates.parse("2026", NOW));
        assertNull(AudioDates.parse("19040101T000000.000Z", NOW));
        assertNull(AudioDates.parse("19700101T000000.000Z", NOW));
        assertNull(AudioDates.parse("20301115T103045.000Z", NOW));
        assertNull(AudioDates.parse("20261345T103045.000Z", NOW));
    }

    @Test
    public void importsWithAnOriginalDateResolveRelativeTaskDates() {
        assertEquals("Recorded", NoteStore.origin(false, false));
        assertEquals("Imported", NoteStore.origin(true, false));
        assertEquals("Recorded (imported)", NoteStore.origin(true, true));
        java.time.ZoneId zone = java.time.ZoneId.of("UTC");
        assertTrue(new NoteStore.EntryTime(NOW, zone, NoteStore.origin(true, true)).originalDateKnown());
        assertTrue(!new NoteStore.EntryTime(NOW, zone, NoteStore.origin(true, false)).originalDateKnown());
    }
}
