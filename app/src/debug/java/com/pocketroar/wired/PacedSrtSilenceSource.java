package com.pocketroar.wired;

import com.pedro.common.TimeUtils;
import com.pedro.encoder.Frame;
import com.pedro.encoder.input.audio.GetMicrophoneData;
import com.pedro.encoder.input.sources.audio.AudioSource;
import java.util.concurrent.locks.LockSupport;

/** Lab-only source; no AudioRecord, permissions, or user audio. */
final class PacedSrtSilenceSource extends AudioSource {
    private final byte[] silence = new byte[SrtSilencePacing.PCM_BYTES];
    private volatile Thread producer;

    @Override public boolean create(int sampleRate, boolean stereo, boolean echo, boolean noise) {
        return sampleRate == SrtSilencePacing.SAMPLE_RATE && stereo && !echo && !noise;
    }

    @Override public synchronized void start(GetMicrophoneData sink) {
        if (producer != null) return;
        var worker = new Thread(() -> pump(sink), "wired-srt-silent-pcm");
        producer = worker;
        worker.start();
    }

    private void pump(GetMicrophoneData sink) {
        Thread self = Thread.currentThread();
        long epoch = TimeUtils.getCurrentTimeNano();
        // RootEncoder starts the source before starting the encoder. The first quantum
        // is offered at its first complete deadline, not synchronously inside start().
        long nextSlot = 1;
        try {
            while (producer == self && !self.isInterrupted()) {
                long elapsed = TimeUtils.getCurrentTimeNano() - epoch;
                long remaining = SrtSilencePacing.deadlineNanos(nextSlot) - elapsed;
                if (remaining > 0) {
                    LockSupport.parkNanos(remaining);
                    continue;
                }
                long due = SrtSilencePacing.dueSlot(elapsed);
                if (producer != self || self.isInterrupted()) return;
                long ptsMicros = (epoch + SrtSilencePacing.deadlineNanos(due)) / 1_000L;
                sink.inputPCMData(new Frame(silence, 0, silence.length, ptsMicros));
                nextSlot = due + 1;
            }
        } finally {
            synchronized (this) {
                if (producer == self) producer = null;
            }
        }
    }

    @Override public synchronized void stop() {
        Thread worker = producer;
        producer = null;
        if (worker != null) worker.interrupt();
    }

    @Override public boolean isRunning() { return producer != null; }
    @Override public void release() { stop(); }
}
