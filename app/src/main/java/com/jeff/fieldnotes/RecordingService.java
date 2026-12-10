package com.jeff.fieldnotes;

import android.Manifest;
import android.app.Activity;
import android.app.Notification;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioPlaybackCaptureConfiguration;
import android.media.AudioRecord;
import android.media.MediaRecorder;
import android.media.projection.MediaProjection;
import android.media.projection.MediaProjectionManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.SystemClock;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;

/**
 * Records to a 16 kHz mono WAV from the microphone, from the phone's own playback (other apps' audio, captured
 * through a MediaProjection the user approves each time), or from both mixed together.
 */
public final class RecordingService extends Service {
    static final String STOP = "com.jeff.fieldnotes.STOP_RECORDING";
    static final String PAUSE = "com.jeff.fieldnotes.PAUSE_RECORDING";
    static final String RESUME = "com.jeff.fieldnotes.RESUME_RECORDING";
    static final String EXTRA_SOURCE = "source";
    static final String EXTRA_PROJECTION_RESULT = "projectionResult";
    static final String EXTRA_PROJECTION_DATA = "projectionData";
    private static final String CHANNEL = "recordings";
    private static final int NOTIFICATION_ID = 10;
    /** 100 ms of 16 kHz mono audio. */
    private static final int CHUNK_SAMPLES = 1600;

    static volatile boolean running;
    /** Recorded time; paused stretches don't count. Not started until the first audio arrives. */
    static final RecordingClock clock = new RecordingClock();
    /** About 25 seconds of loudness for the live waveform. */
    static final LevelHistory levels = new LevelHistory(256);
    static volatile File active;
    static volatile File lastSaved;
    static volatile String error;
    static volatile RecordingSource source = RecordingSource.MICROPHONE;
    /** Set once when phone audio has stayed silent for {@link #SILENCE_WARNING_SAMPLES}; cleared on each start. */
    static volatile boolean phoneAudioSilent;
    /** True while Android silences the microphone, as it does for every other app during a call. */
    static volatile boolean microphoneSilenced;
    /** Ten seconds of 16 kHz audio. */
    private static final long SILENCE_WARNING_SAMPLES = 10L * Wave.SAMPLE_RATE;
    private volatile boolean stopRequested;
    private MediaProjection projection;

    @Override public IBinder onBind(Intent intent) {
        return null;
    }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent == null || STOP.equals(intent.getAction())) {
            requestStop();
            if (!running) stopSelf();
            return START_NOT_STICKY;
        }
        if (PAUSE.equals(intent.getAction()) || RESUME.equals(intent.getAction())) {
            if (running) setPaused(PAUSE.equals(intent.getAction()));
            else stopSelf();
            return START_NOT_STICKY;
        }
        if (running) return START_NOT_STICKY;
        RecordingSource requested = RecordingSource.parse(intent.getStringExtra(EXTRA_SOURCE));
        clock.reset();
        levels.clear();
        error = null;
        phoneAudioSilent = false;
        microphoneSilenced = false;
        stopRequested = false;
        source = requested;
        try {
            int types = 0;
            if (requested.microphone()) types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
            if (requested.phoneAudio()) types |= ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION;
            startForeground(NOTIFICATION_ID, notification(requested), types);
            if (requested.phoneAudio()) projection = projection(intent);
        } catch (RuntimeException e) {
            error = requested.phoneAudio()
                ? "Could not start recording phone audio. Try again and choose Start in Android's prompt."
                : "Could not start microphone recording. Check the microphone permission.";
            stopProjection();
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }
        running = true;
        new Thread(() -> record(requested), "recorder").start();
        return START_NOT_STICKY;
    }

    /** Android's approval is good for one capture session; it must be redeemed after startForeground. */
    private MediaProjection projection(Intent intent) {
        Intent data = intent.getParcelableExtra(EXTRA_PROJECTION_DATA, Intent.class);
        int result = intent.getIntExtra(EXTRA_PROJECTION_RESULT, Activity.RESULT_CANCELED);
        if (data == null || result != Activity.RESULT_OK) throw new IllegalStateException("No capture approval");
        MediaProjection granted = getSystemService(MediaProjectionManager.class).getMediaProjection(result, data);
        if (granted == null) throw new IllegalStateException("Capture approval was refused");
        // Ends the recording, keeping what was captured, when the user stops sharing from the status bar.
        granted.registerCallback(new MediaProjection.Callback() {
            @Override public void onStop() {
                requestStop();
            }
        }, new Handler(getMainLooper()));
        return granted;
    }

    void requestStop() {
        stopRequested = true;
    }

    /**
     * Pauses or continues the recording. The recorder thread notices within 100 ms and releases or reopens the
     * microphone; the clock and notification change right away so the screen never shows time that isn't saved.
     */
    private void setPaused(boolean pause) {
        long now = SystemClock.elapsedRealtime();
        boolean changed = pause ? clock.pause(now) : clock.resume(now);
        if (!changed) return;
        getSystemService(android.app.NotificationManager.class).notify(NOTIFICATION_ID, notification(source));
    }

    static boolean paused() {
        return clock.paused();
    }

    @Override public void onDestroy() {
        requestStop();
        super.onDestroy();
    }

    private void stopProjection() {
        MediaProjection current = projection;
        projection = null;
        if (current != null) current.stop();
    }

    private Notification notification(RecordingSource recording) {
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, RecordingService.class)
            .setAction(STOP), PendingIntent.FLAG_IMMUTABLE);
        boolean paused = clock.paused();
        PendingIntent toggle = PendingIntent.getService(this, 2, new Intent(this, RecordingService.class)
            .setAction(paused ? RESUME : PAUSE), PendingIntent.FLAG_IMMUTABLE);
        long recorded = clock.elapsed(SystemClock.elapsedRealtime());
        Notification.Builder builder = Notifications.ongoing(this, CHANNEL, "Recording",
                paused ? "Recording paused" : recording.notificationTitle,
                paused ? "Tap Continue to keep recording." : "Tap to return to the recorder.")
            .addAction(new Notification.Action.Builder(null, paused ? "Continue" : "Pause", toggle).build())
            .addAction(new Notification.Action.Builder(null, "Stop", stop).build());
        if (paused) {
            builder.setShowWhen(false).setUsesChronometer(false);
        } else {
            // The chronometer counts up from "when", so backdate it by the time already recorded.
            builder.setShowWhen(true).setUsesChronometer(true).setWhen(System.currentTimeMillis() - recorded);
        }
        return builder.build();
    }

    private AudioRecord openMicrophone() throws IOException {
        int buffer = AudioRecord.getMinBufferSize(Wave.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT);
        if (buffer <= 0) throw new IOException("This microphone cannot record at 16 kHz.");
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw new IOException("Could not record audio. Check microphone access.");
        }
        AudioRecord microphone = new AudioRecord(MediaRecorder.AudioSource.MIC, Wave.SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(buffer, 6400));
        if (microphone.getState() != AudioRecord.STATE_INITIALIZED) {
            microphone.release();
            throw new IOException("Could not open the microphone.");
        }
        return microphone;
    }

    /**
     * Other apps' media, game and unlabeled audio. Android never shares call audio, and apps can opt out, so
     * phone and video calls, and apps that block capture, come through as silence.
     */
    private AudioRecord openPhoneAudio(MediaProjection granted) throws IOException {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            throw new IOException("Recording phone audio needs microphone access. Allow it in Android settings.");
        }
        AudioPlaybackCaptureConfiguration capture = new AudioPlaybackCaptureConfiguration.Builder(granted)
            .addMatchingUsage(AudioAttributes.USAGE_MEDIA)
            .addMatchingUsage(AudioAttributes.USAGE_GAME)
            .addMatchingUsage(AudioAttributes.USAGE_UNKNOWN)
            .build();
        int buffer = AudioRecord.getMinBufferSize(Wave.SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT);
        AudioRecord phone;
        try {
            phone = new AudioRecord.Builder()
                .setAudioPlaybackCaptureConfig(capture)
                .setAudioFormat(new AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setSampleRate(Wave.SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_IN_MONO)
                    .build())
                // A second of headroom, since phone audio is drained between microphone reads.
                .setBufferSizeInBytes(Math.max(buffer, 2 * Wave.SAMPLE_RATE))
                .build();
        } catch (UnsupportedOperationException | IllegalArgumentException e) {
            throw new IOException("This phone could not capture audio from other apps.");
        }
        if (phone.getState() != AudioRecord.STATE_INITIALIZED) {
            phone.release();
            throw new IOException("This phone could not capture audio from other apps.");
        }
        return phone;
    }

    private void record(RecordingSource recording) {
        AudioRecord microphone = null;
        AudioRecord phone = null;
        File note = null;
        File file = null;
        try {
            if (recording.microphone()) microphone = openMicrophone();
            if (recording.phoneAudio()) phone = openPhoneAudio(projection);

            note = new NoteStore(this).newRecording(false);
            active = note;
            new File(note, "unfinished").createNewFile();
            file = NoteStore.audio(note);
            try (BufferedOutputStream audio = new BufferedOutputStream(new FileOutputStream(file))) {
                audio.write(Wave.header(0));
                if (microphone != null) microphone.startRecording();
                if (phone != null) phone.startRecording();
                if (microphone != null && microphone.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                    throw new IOException("Android did not start the microphone.");
                }
                if (phone != null && phone.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
                    throw new IOException("Android did not start capturing phone audio.");
                }
                clock.start(SystemClock.elapsedRealtime());
                capture(microphone, phone, audio);
            }
        } catch (IOException | RuntimeException e) {
            error = e instanceof IOException ? e.getMessage()
                : recording.phoneAudio() ? "Could not record phone audio." : "Could not record audio. Check microphone access.";
        } finally {
            if (microphone != null) microphone.release();
            if (phone != null) phone.release();
            if (file != null && file.length() > Wave.HEADER_BYTES) {
                try {
                    Wave.finish(file);
                    new File(note, "unfinished").delete();
                    lastSaved = note;
                } catch (IOException e) {
                    error = "Could not finish the WAV file.";
                }
            } else if (note != null) {
                try {
                    NoteStore.deleteRecording(note);
                } catch (IOException ignored) {}
            }
            new Handler(getMainLooper()).post(() -> {
                microphoneSilenced = false;
                stopProjection();
                active = null;
                running = false;
                clock.reset();
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            });
        }
    }

    /** Reads until stopped. With both sources, the microphone sets the pace and phone audio is mixed in. */
    private void capture(AudioRecord microphone, AudioRecord phone, BufferedOutputStream audio) throws IOException {
        short[] samples = new short[CHUNK_SAMPLES];
        short[] phoneSamples = new short[CHUNK_SAMPLES];
        short[] mixed = new short[CHUNK_SAMPLES];
        byte[] bytes = new byte[2 * CHUNK_SAMPLES];
        AudioMixer mixer = microphone != null && phone != null ? new AudioMixer(Wave.SAMPLE_RATE) : null;
        long written = 0;
        long phoneSamplesSeen = 0;
        long chunks = 0;
        boolean phoneHeard = false;
        while (!stopRequested && written + bytes.length <= Wave.MAX_DATA_BYTES) {
            if (clock.paused()) {
                waitWhilePaused(microphone, phone);
                if (mixer != null) mixer = new AudioMixer(Wave.SAMPLE_RATE);
                continue;
            }
            AudioRecord lead = microphone != null ? microphone : phone;
            int count = lead.read(samples, 0, samples.length);
            if (count < 0) {
                throw new IOException(lead == microphone ? "The microphone stopped responding."
                    : "Android stopped sharing phone audio.");
            }
            short[] out = samples;
            if (mixer != null) {
                int read;
                while ((read = phone.read(phoneSamples, 0, phoneSamples.length, AudioRecord.READ_NON_BLOCKING)) > 0) {
                    mixer.offerPhoneAudio(phoneSamples, read);
                    phoneHeard |= AudioMixer.audible(phoneSamples, read);
                }
                mixer.mix(samples, count, mixed);
                out = mixed;
            }
            if (mixer == null && lead == phone) phoneHeard |= AudioMixer.audible(samples, count);
            if (phone != null && !phoneHeard) {
                // Calls and apps that block capture arrive as pure silence; say so instead of recording nothing.
                phoneSamplesSeen += count;
                if (phoneSamplesSeen >= SILENCE_WARNING_SAMPLES) phoneAudioSilent = true;
            }
            if (microphone != null && ++chunks % 10 == 0) microphoneSilenced = silenced(microphone);
            levels.add(out, count);
            AudioMixer.toLittleEndian(out, count, bytes);
            audio.write(bytes, 0, 2 * count);
            written += 2L * count;
        }
    }

    /**
     * Stops the recorders while paused, so the microphone indicator goes off and nothing is captured, then starts
     * them again. Nothing is written for the paused stretch: the saved file simply skips it.
     */
    private void waitWhilePaused(AudioRecord microphone, AudioRecord phone) throws IOException {
        if (microphone != null) microphone.stop();
        if (phone != null) phone.stop();
        microphoneSilenced = false;
        while (clock.paused() && !stopRequested) {
            try {
                Thread.sleep(50);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
        if (stopRequested) return;
        if (microphone != null) microphone.startRecording();
        if (phone != null) phone.startRecording();
        if (microphone != null && microphone.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
            throw new IOException("Android did not restart the microphone after the pause.");
        }
        if (phone != null && phone.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) {
            throw new IOException("Android did not restart phone audio after the pause.");
        }
    }

    /** Android reports when it feeds a recorder silence because a call or a higher-priority app holds the mic. */
    private static boolean silenced(AudioRecord microphone) {
        android.media.AudioRecordingConfiguration config = microphone.getActiveRecordingConfiguration();
        return config != null && config.isClientSilenced();
    }
}
