package com.pocketroar.wired;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.SystemClock;
import com.pedro.common.AudioCodec;
import com.pedro.common.ConnectChecker;
import com.pedro.common.VideoCodec;
import com.pedro.encoder.input.sources.audio.SilenceAudioSource;
import com.pedro.library.srt.SrtStream;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/** One bounded SRT lab attempt; never reconnects, falls back, or touches physical inputs. */
final class SrtLabSession {
    enum Result {
        CONNECTING("Connecting to the private SRT listener…"),
        PUBLISHING("Sending synthetic video and silent audio."),
        STOPPED("Stopped. No automatic restart."),
        LIMIT("Stopped after 60 seconds. No automatic restart."),
        WIFI_REQUIRED("Stopped: connect to a trusted Wi-Fi network without a VPN."),
        WIFI_CHANGED("Stopped: the active Wi-Fi network changed."),
        HANDSHAKE_FAILED("Stopped: the SRT listener did not accept the connection."),
        TRANSPORT_FAILED("Stopped: the SRT connection ended."),
        NO_AUDIO("Stopped: the sender did not write the synthetic audio."),
        NO_VIDEO("Stopped: the sender did not write the synthetic video."),
        MEDIA_ERROR("Stopped: the synthetic media pipeline could not start or shut down.");
        final String label;
        Result(String label) { this.label = label; }
    }

    private final Context context;
    private final Executor executor;
    private final AtomicBoolean stop = new AtomicBoolean();
    private final AtomicBoolean started = new AtomicBoolean();
    private final String endpoint;
    private final boolean loopback;

    SrtLabSession(Context context, Executor executor, String host) {
        this.context = context.getApplicationContext();
        this.executor = executor;
        endpoint = SrtLabEndpoint.callerUrl(host);
        loopback = host.startsWith("127.");
    }

    void start(Consumer<Result> listener) {
        if (!started.compareAndSet(false, true)) throw new IllegalStateException("Session was already started");
        executor.execute(() -> {
            Result result = run(listener);
            listener.accept(result);
        });
    }

    void stop() { stop.set(true); }

    private Result run(Consumer<Result> listener) {
        if (stop.get()) return Result.STOPPED;
        listener.accept(Result.CONNECTING);
        var manager = context.getSystemService(ConnectivityManager.class);
        Network initial = loopback ? null : trustedWifi(manager);
        if (!loopback && initial == null) return Result.WIFI_REQUIRED;
        SrtStream stream = null;
        Result result;
        try {
            var connected = new AtomicBoolean();
            var failure = new AtomicReference<Result>();
            var source = new GatedSrtPatternSource(() -> {});
            stream = new SrtStream(context, new ConnectChecker() {
                private void failed() {
                    failure.compareAndSet(null, connected.get() ? Result.TRANSPORT_FAILED : Result.HANDSHAKE_FAILED);
                }
                @Override public void onConnectionStarted(String ignored) {}
                @Override public void onConnectionSuccess() { connected.set(true); }
                @Override public void onConnectionFailed(String ignored) { failed(); }
                @Override public void onDisconnect() { failed(); }
                @Override public void onAuthError() { failed(); }
                @Override public void onAuthSuccess() {}
                @Override public void onNewBitrate(long ignored) {}
            }, source, new SilenceAudioSource());
            stream.setVideoCodec(VideoCodec.H264);
            stream.setAudioCodec(AudioCodec.AAC);
            if (!stream.prepareVideo(1280, 720, 2_000_000, 30, 2, 0)
                    || !stream.prepareAudio(48_000, true, 96_000)) {
                result = Result.MEDIA_ERROR;
            } else {
                result = interrupted(manager, initial, failure);
                if (result == null) {
                    stream.startStream(endpoint);
                    final SrtStream live = stream;
                    result = await(connected::get, 12_000, Result.HANDSHAKE_FAILED, manager, initial, failure);
                    if (result == null) {
                        result = await(() -> live.getStreamClient().getSentAudioFrames() > 0,
                                3_000, Result.NO_AUDIO, manager, initial, failure);
                    }
                    if (result == null) {
                        if (live.getStreamClient().getSentVideoFrames() != 0) {
                            result = Result.MEDIA_ERROR;
                        } else {
                            stream.requestKeyframe();
                            source.admitFrames();
                            result = await(() -> live.getStreamClient().getSentVideoFrames() > 0,
                                    5_000, Result.NO_VIDEO, manager, initial, failure);
                        }
                    }
                    if (result == null) {
                        listener.accept(Result.PUBLISHING);
                        result = await(() -> false, 60_000, Result.LIMIT, manager, initial, failure);
                    }
                }
            }
        } catch (RuntimeException ignored) {
            result = Result.MEDIA_ERROR;
        }
        if (stream != null) {
            try { stream.release(); }
            catch (RuntimeException ignored) { result = Result.MEDIA_ERROR; }
        }
        return result;
    }

    private Result await(java.util.function.BooleanSupplier condition, long timeout, Result timeoutResult,
                         ConnectivityManager manager, Network initial, AtomicReference<Result> failure) {
        long deadline = SystemClock.uptimeMillis() + timeout;
        while (true) {
            Result reason = interrupted(manager, initial, failure);
            if (reason != null) return reason;
            if (condition.getAsBoolean()) return null;
            if (SystemClock.uptimeMillis() >= deadline) return timeoutResult;
            SystemClock.sleep(35);
        }
    }

    private Result interrupted(ConnectivityManager manager, Network initial, AtomicReference<Result> failure) {
        if (stop.get()) return Result.STOPPED;
        if (!loopback && !initial.equals(trustedWifi(manager))) return Result.WIFI_CHANGED;
        return failure.get();
    }

    private static Network trustedWifi(ConnectivityManager manager) {
        if (manager == null) return null;
        Network network = manager.getActiveNetwork();
        NetworkCapabilities capabilities = network == null ? null : manager.getNetworkCapabilities(network);
        return capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                && capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) ? network : null;
    }
}
