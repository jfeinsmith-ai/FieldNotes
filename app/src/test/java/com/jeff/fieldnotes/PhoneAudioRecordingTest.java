package com.jeff.fieldnotes;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

/** Phone audio recording: which sources each mode uses, and how phone audio is mixed with the microphone. */
public class PhoneAudioRecordingTest {
    @Test
    public void sourcesUseTheRightInputs() {
        assertTrue(RecordingSource.MICROPHONE.microphone());
        assertFalse(RecordingSource.MICROPHONE.phoneAudio());
        assertTrue(RecordingSource.PHONE_AUDIO.phoneAudio());
        assertFalse(RecordingSource.PHONE_AUDIO.microphone());
        assertTrue(RecordingSource.PHONE_AUDIO_AND_MIC.phoneAudio());
        assertTrue(RecordingSource.PHONE_AUDIO_AND_MIC.microphone());
        assertSame(RecordingSource.PHONE_AUDIO_AND_MIC, RecordingSource.forPhoneAudio(true));
        assertSame(RecordingSource.PHONE_AUDIO, RecordingSource.forPhoneAudio(false));
    }

    @Test
    public void unknownSourceFallsBackToMicrophone() {
        assertSame(RecordingSource.MICROPHONE, RecordingSource.parse(null));
        assertSame(RecordingSource.MICROPHONE, RecordingSource.parse("SPEAKER"));
        assertSame(RecordingSource.PHONE_AUDIO, RecordingSource.parse("PHONE_AUDIO"));
    }

    @Test
    public void mixingAddsSamplesAndClipsInsteadOfWrapping() {
        assertEquals(300, AudioMixer.add(100, 200));
        assertEquals(Short.MAX_VALUE, AudioMixer.add(30000, 30000));
        assertEquals(Short.MIN_VALUE, AudioMixer.add(-30000, -30000));
    }

    @Test
    public void missingPhoneAudioIsSilenceSoTheMicrophoneKeepsItsPace() {
        AudioMixer mixer = new AudioMixer(100);
        mixer.offerPhoneAudio(new short[]{10, 20}, 2);
        short[] out = new short[4];
        mixer.mix(new short[]{1, 2, 3, 4}, 4, out);
        assertArrayEquals(new short[]{11, 22, 3, 4}, out);
        assertEquals(0, mixer.queued());
    }

    @Test
    public void phoneAudioThatRunsAheadWaitsForTheNextChunk() {
        AudioMixer mixer = new AudioMixer(100);
        mixer.offerPhoneAudio(new short[]{1, 2, 3, 4}, 4);
        short[] out = new short[2];
        mixer.mix(new short[]{0, 0}, 2, out);
        assertArrayEquals(new short[]{1, 2}, out);
        mixer.mix(new short[]{0, 0}, 2, out);
        assertArrayEquals(new short[]{3, 4}, out);
    }

    @Test
    public void aFullQueueDropsTheOldestPhoneAudio() {
        AudioMixer mixer = new AudioMixer(3);
        mixer.offerPhoneAudio(new short[]{1, 2}, 2);
        mixer.offerPhoneAudio(new short[]{3, 4}, 2);
        assertEquals(3, mixer.queued());
        short[] out = new short[3];
        mixer.mix(new short[3], 3, out);
        assertArrayEquals(new short[]{2, 3, 4}, out);

        mixer.offerPhoneAudio(new short[]{5, 6, 7, 8, 9}, 5);
        mixer.mix(new short[3], 3, out);
        assertArrayEquals(new short[]{7, 8, 9}, out);
    }

    @Test
    public void samplesAreWrittenLittleEndian() {
        byte[] bytes = new byte[4];
        AudioMixer.toLittleEndian(new short[]{0x1234, -2}, 2, bytes);
        assertArrayEquals(new byte[]{0x34, 0x12, (byte) 0xfe, (byte) 0xff}, bytes);
    }

    @Test
    public void blockedCallAudioCountsAsSilence() {
        assertFalse(AudioMixer.audible(new short[]{0, 0, 3, -5}, 4));
        assertTrue(AudioMixer.audible(new short[]{0, 400}, 2));
        assertFalse(AudioMixer.audible(new short[]{0, 400}, 1));
    }
}
