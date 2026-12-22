package com.pocketroar.wired;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioDeviceInfo;
import android.media.AudioFormat;
import android.media.AudioManager;
import android.media.AudioRecord;
import android.media.AudioRouting;
import android.media.MediaRecorder;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.SystemClock;
import com.pedro.encoder.Frame;
import com.pedro.encoder.input.audio.GetMicrophoneData;
import com.pedro.encoder.input.sources.audio.AudioSource;
import java.util.Arrays;
import java.util.List;

/**
 * Instrumentation-only adapter for an explicitly authorized private receiver test.
 * No app or instrumentation entry point opens the microphone in this commit.
 * This initial audio source must stay attached for the whole single-encoder stream.
 */
final class VerifiedPhoneMicLabSource extends AudioSource {
    private static final int TICK_MS = 10;
    private final Object lock = new Object();
    private final Context app;
    private final PhoneMicRouteGate gate = new PhoneMicRouteGate();
    private final Handler routeCallbacks = new Handler(Looper.getMainLooper());
    private Session session;

    VerifiedPhoneMicLabSource(Context context, String privateEndpoint) {
        // Do not accept arbitrary URLs/credentials. This guard is in addition to test-only packaging.
        if (!BuildConfig.DEBUG || !BuildConfig.WIRED_DEBUG_MODE
            || !"rtmp://127.0.0.1:19355/live/wired-bridge-test".equals(privateEndpoint)) {
            throw new IllegalArgumentException("Audio route fixture requires the fixed private receiver");
        }
        app = context.getApplicationContext();
    }

    @Override protected boolean create(int rate, boolean stereo, boolean aec, boolean ns) {
        return rate == 48_000 && !aec && !ns && app.checkSelfPermission(Manifest.permission.RECORD_AUDIO)
            == PackageManager.PERMISSION_GRANTED;
    }

    @Override public void start(GetMicrophoneData data) {
        synchronized (lock) {
            if (session != null) return;
            gate.start(); // Start muted. Route discovery is not authorization.
            Session next = new Session(data, getSampleRate(), isStereo());
            session = next;
            next.worker.post(next::open);
        }
    }

    /** Called only from a dedicated, explicit user action while the private test is publishing. */
    boolean explicitlyEnableVerifiedPhoneMic() {
        synchronized (lock) {
            if (session == null) return false;
            int routed = builtInRoute(session.record);
            return routed == session.stableRoute && session.drainedBytes >= session.routeBufferBytes
                && gate.explicitlyEnable(routed);
        }
    }

    void cameraLost(boolean keepPhoneMicOnSlate) {
        synchronized (lock) {
            if (session != null) {
                if (!keepPhoneMicOnSlate) session.clearRouteEvidence();
                gate.cameraLost(keepPhoneMicOnSlate, builtInRoute(session.record));
            }
        }
    }

    void mute() {
        synchronized (lock) {
            gate.mute();
            if (session != null) session.clearRouteEvidence();
        }
    }

    @Override public boolean isRunning() {
        synchronized (lock) { return session != null; }
    }

    @Override public void stop() {
        synchronized (lock) {
            Session old = session;
            session = null;
            gate.stop();
            if (old != null) {
                old.worker.removeCallbacksAndMessages(null);
                old.worker.post(old::close);
            }
        }
    }

    @Override public void release() { stop(); }

    private static int builtInRoute(AudioRecord record) {
        if (record == null) return -1;
        try {
            if (record.getRecordingState() != AudioRecord.RECORDSTATE_RECORDING) return -1;
            AudioDeviceInfo routed;
            if (Build.VERSION.SDK_INT >= 36) {
                List<AudioDeviceInfo> devices = record.getRoutedDevices();
                if (devices.size() != 1) return -1;
                routed = devices.get(0);
            } else {
                routed = record.getRoutedDevice();
            }
            return routed != null && routed.isSource() && routed.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC
                ? routed.getId() : -1;
        } catch (RuntimeException ignored) {
            return -1;
        }
    }

    private final class Session implements Runnable {
        final HandlerThread thread = new HandlerThread("private-phone-route-lab");
        final Handler worker;
        final GetMicrophoneData sink;
        final int rate, mask;
        final byte[] scratch, silence;
        final AudioRouting.OnRoutingChangedListener routingListener = ignored -> {
            synchronized (lock) {
                if (session == this) {
                    gate.routeChanged();
                    clearRouteEvidence();
                }
            }
        };
        AudioRecord record;
        int stableRoute = -1;
        long routeRevision, drainedBytes, routeBufferBytes = Long.MAX_VALUE;
        long nextTick;

        void clearRouteEvidence() {
            routeRevision++;
            stableRoute = -1;
            drainedBytes = 0;
        }

        void observeRead(int before, int after, int read, long revision) {
            if (before < 0 || before != after || read < 0 || routeRevision != revision) {
                clearRouteEvidence();
                return;
            }
            if (stableRoute != after) {
                stableRoute = after;
                drainedBytes = 0;
            }
            // Require discarded/read samples equal to the actual Android input buffer
            // before an explicit action may arm a newly observed route.
            drainedBytes = Math.min(routeBufferBytes, drainedBytes + read);
        }

        Session(GetMicrophoneData sink, int rate, boolean stereo) {
            this.sink = sink;
            this.rate = rate;
            mask = stereo ? AudioFormat.CHANNEL_IN_STEREO : AudioFormat.CHANNEL_IN_MONO;
            scratch = new byte[rate / (1000 / TICK_MS) * (stereo ? 4 : 2)];
            silence = new byte[scratch.length];
            thread.start();
            worker = new Handler(thread.getLooper());
        }

        void open() {
            AudioRecord candidate = null;
            try {
                int minimum = AudioRecord.getMinBufferSize(rate, mask, AudioFormat.ENCODING_PCM_16BIT);
                if (minimum <= 0) throw new IllegalArgumentException("Unsupported capture mode");
                int size = Math.max(minimum, scratch.length * 4);
                candidate = new AudioRecord.Builder().setAudioSource(MediaRecorder.AudioSource.MIC)
                    .setAudioFormat(new AudioFormat.Builder().setSampleRate(rate).setChannelMask(mask)
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
                    .setBufferSizeInBytes(size).build();
                AudioManager audio = app.getSystemService(AudioManager.class);
                if (audio != null) {
                    for (AudioDeviceInfo device : audio.getDevices(AudioManager.GET_DEVICES_INPUTS)) {
                        if (device.getType() == AudioDeviceInfo.TYPE_BUILTIN_MIC && device.isSource()) {
                            candidate.setPreferredDevice(device); // A hint only. Never use this as route proof.
                            break;
                        }
                    }
                }
                synchronized (lock) {
                    if (session != this) return;
                    candidate.addOnRoutingChangedListener(routingListener, routeCallbacks);
                    candidate.startRecording();
                    routeBufferBytes = (long) Math.max(1, candidate.getBufferSizeInFrames())
                        * (mask == AudioFormat.CHANNEL_IN_STEREO ? 4 : 2);
                    record = candidate;
                    candidate = null;
                }
            } catch (RuntimeException ignored) {
                // Keep a valid AAC timeline of zeros if no approved recorder can be opened.
            } finally {
                if (candidate != null) dispose(candidate);
            }
            nextTick = SystemClock.uptimeMillis();
            worker.post(this);
        }

        @Override public void run() {
            long permit, revision;
            int before;
            synchronized (lock) {
                if (session != this) return;
                before = builtInRoute(record);
                revision = routeRevision;
                permit = gate.beforeRead(before);
            }
            int read = 0;
            if (record != null) {
                try { read = record.read(scratch, 0, scratch.length, AudioRecord.READ_NON_BLOCKING); }
                catch (RuntimeException ignored) { read = AudioRecord.ERROR_INVALID_OPERATION; }
            }
            synchronized (lock) {
                if (session != this) return;
                int after = builtInRoute(record);
                observeRead(before, after, read, revision);
                byte[] audio = silence;
                if (read < 0) {
                    gate.mute();
                } else if (read == scratch.length && gate.afterRead(permit, after)) {
                    // AudioEncoder queues Frame objects asynchronously; do not reuse the mutable capture array.
                    audio = Arrays.copyOf(scratch, scratch.length);
                } else {
                    // Even a short read must check for a route change and keep the cap on real audio sticky.
                    gate.afterRead(permit, after);
                }
                sink.inputPCMData(new Frame(audio, 0, audio.length, SystemClock.elapsedRealtimeNanos() / 1000));
                Arrays.fill(scratch, (byte) 0);
                long now = SystemClock.uptimeMillis();
                nextTick = Math.max(nextTick + TICK_MS, now + 1);
                worker.postAtTime(this, nextTick);
            }
        }

        void close() {
            if (record != null) dispose(record);
            record = null;
            Arrays.fill(scratch, (byte) 0);
            thread.quitSafely();
        }

        private void dispose(AudioRecord candidate) {
            try { candidate.removeOnRoutingChangedListener(routingListener); } catch (RuntimeException ignored) {}
            try { candidate.stop(); } catch (RuntimeException ignored) {}
            try { candidate.release(); } catch (RuntimeException ignored) {}
        }
    }
}
