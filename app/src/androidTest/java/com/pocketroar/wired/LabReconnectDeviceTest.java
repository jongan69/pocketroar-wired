package com.pocketroar.wired;

import android.app.Instrumentation;
import android.content.Intent;
import android.os.Bundle;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;
import androidx.test.platform.app.InstrumentationRegistry;
import com.pedro.encoder.input.sources.audio.MicrophoneSource;
import com.pedro.encoder.input.sources.video.VideoSource;
import com.pedro.library.rtmp.RtmpStream;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import org.junit.Test;
import static org.junit.Assert.*;
import static org.junit.Assume.assumeTrue;

/** Actual Activity launch and a controlled socket outage, with no real camera or audible source. */
public final class LabReconnectDeviceTest {
    @Test public void shortPrivateOutageResumesWithSameEngineAndMutedSource() throws Exception {
        run(Ending.RECOVER);
    }

    @Test public void stopDuringPrivateBackoffNeverOpensAnotherSocket() throws Exception {
        run(Ending.STOP);
    }

    @Test public void revocationDuringPrivateBackoffNeverOpensAnotherSocket() throws Exception {
        run(Ending.REVOKE);
    }

    private enum Ending { RECOVER, STOP, REVOKE }

    private void run(Ending ending) throws Exception {
        Instrumentation inst = InstrumentationRegistry.getInstrumentation();
        Bundle args = InstrumentationRegistry.getArguments();
        assumeTrue(BuildConfig.DEBUG && BuildConfig.WIRED_DEBUG_MODE
            && "true".equals(args.getString("reconnect_lab")));
        String receiver = args.getString("reconnect_receiver", "");
        String key = args.getString("reconnect_key", "");
        StreamPolicy.endpoint(StreamPolicy.Mode.LAB, receiver, key, true);
        URI uri = URI.create(receiver);
        assertEquals("Use a disposable plain RTMP private receiver", "rtmp", uri.getScheme());

        try (LocalRelay relay = new LocalRelay(uri)) {
            MainActivity a = (MainActivity) inst.startActivitySync(new Intent(inst.getTargetContext(), MainActivity.class)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            try {
                inst.waitForIdleSync();
                inst.runOnMainSync(() -> {
                    for (View view : views(a)) if (view instanceof Spinner s && "Kick".equals(s.getItemAtPosition(0)))
                        s.setSelection(2);
                    checkbox(a, "Synthetic video").setChecked(true);
                });
                inst.waitForIdleSync();
                inst.runOnMainSync(() -> {
                    CheckBox optIn = checkbox(a, "Reconnect after uplink loss");
                    assertTrue(optIn.isShown());
                    assertFalse(optIn.isChecked());
                    optIn.setChecked(true);
                    var fields = views(a).stream().filter(EditText.class::isInstance).map(EditText.class::cast).collect(java.util.stream.Collectors.toList());
                    fields.get(0).setText("rtmp://127.0.0.1:" + relay.port() + uri.getRawPath());
                    fields.get(1).setText(key);
                    button(a, "Connect & start private test").performClick();
                });
                await("first receiver video", () -> onMain(inst, () -> sending(a)), 18_000);
                RtmpStream[] engine = new RtmpStream[1];
                VideoSource[] source = new VideoSource[1];
                SessionDiagnostics[] diagnostics = new SessionDiagnostics[1];
                long[] videoBefore = new long[1];
                inst.runOnMainSync(() -> {
                    engine[0] = (RtmpStream) field(a, "engine");
                    source[0] = engine[0].getVideoSource();
                    diagnostics[0] = (SessionDiagnostics) field(a, "sessionDiagnostics");
                    videoBefore[0] = videoPackets(diagnostics[0]);
                    assertTrue(videoBefore[0] > 0);
                    assertTrue(source[0] instanceof PatternSource);
                    assertTrue(((MicrophoneSource) engine[0].getAudioSource()).isMuted());
                });
                assertEquals(1, relay.accepted.get());

                relay.drop(); // RST both ends of only this private fixture connection.
                await("Activity entered cancellable backoff",
                    () -> onMain(inst, () -> field(a, "state").toString().equals("RECONNECTING")), 6_000);
                if (ending != Ending.RECOVER) {
                    inst.runOnMainSync(() -> {
                        if (ending == Ending.STOP) button(a, "Stop").performClick();
                        else checkbox(a, "Reconnect after uplink loss").setChecked(false);
                        assertNull(field(a, "engine"));
                        assertSame(diagnostics[0], field(a, "sessionDiagnostics"));
                        assertTrue(diagnostics[0].describe(SystemClock.elapsedRealtime()).startsWith("Last attempt"));
                    });
                    SystemClock.sleep(4_500);
                    assertEquals("No socket after cancellation", 1, relay.accepted.get());
                    assertTrue(onMain(inst, () -> field(a, "state").toString().equals("STOPPED")));
                    return;
                }

                await("fresh video on second private socket",
                    () -> relay.accepted.get() == 2 && onMain(inst, () -> sending(a)), 16_000);
                inst.runOnMainSync(() -> {
                    assertSame(engine[0], field(a, "engine"));
                    assertSame(source[0], engine[0].getVideoSource());
                    assertSame(diagnostics[0], field(a, "sessionDiagnostics"));
                    assertTrue("One summary preserves old and resumed video packets", videoPackets(diagnostics[0]) > videoBefore[0]);
                    assertTrue(((MicrophoneSource) engine[0].getAudioSource()).isMuted());
                    button(a, "Stop").performClick();
                    assertNull(field(a, "engine"));
                });
                SystemClock.sleep(1_300);
                assertEquals(2, relay.accepted.get());
            } finally {
                inst.runOnMainSync(a::finish);
            }
        }
    }

    private static long videoPackets(SessionDiagnostics diagnostics) {
        var match = java.util.regex.Pattern.compile("Video packets: ([0-9]+) sent").matcher(
            diagnostics.describe(SystemClock.elapsedRealtime()));
        assertTrue("Diagnostic summary has a sampled video count", match.find());
        return Long.parseLong(match.group(1));
    }

    private static boolean sending(MainActivity a) {
        return field(a, "state").toString().equals("PUBLISHING") && (Boolean) field(a, "everSent");
    }

    private static boolean onMain(Instrumentation inst, BooleanSupplier probe) {
        boolean[] result = {false};
        inst.runOnMainSync(() -> result[0] = probe.getAsBoolean());
        return result[0];
    }

    private static void await(String description, BooleanSupplier ready, long maxMs) {
        long deadline = SystemClock.elapsedRealtime() + maxMs;
        while (SystemClock.elapsedRealtime() < deadline) {
            if (ready.getAsBoolean()) return;
            SystemClock.sleep(25);
        }
        fail("Timed out: " + description);
    }

    private static Object field(MainActivity a, String name) {
        try {
            Field field = MainActivity.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(a);
        } catch (ReflectiveOperationException e) { throw new AssertionError(e); }
    }

    private static ArrayList<View> views(MainActivity a) {
        ArrayList<View> list = new ArrayList<>();
        collect(a.getWindow().getDecorView(), list);
        return list;
    }

    private static void collect(View v, ArrayList<View> out) {
        out.add(v);
        if (v instanceof ViewGroup group) for (int i = 0; i < group.getChildCount(); i++) collect(group.getChildAt(i), out);
    }

    private static CheckBox checkbox(MainActivity a, String start) {
        return views(a).stream().filter(CheckBox.class::isInstance).map(CheckBox.class::cast)
            .filter(v -> v.getText().toString().startsWith(start)).findFirst().orElseThrow();
    }

    private static Button button(MainActivity a, String label) {
        return views(a).stream().filter(Button.class::isInstance).map(Button.class::cast)
            .filter(v -> label.contentEquals(v.getText())).findFirst().orElseThrow();
    }

    /** Opt-in fixture only. Listens on loopback and forwards only to the already validated private receiver. */
    private static final class LocalRelay implements AutoCloseable {
        private final ServerSocket listener;
        private final InetSocketAddress target;
        private final ExecutorService threads = Executors.newCachedThreadPool();
        private final AtomicReference<Link> active = new AtomicReference<>();
        final AtomicInteger accepted = new AtomicInteger();

        LocalRelay(URI uri) throws IOException {
            if (!StreamPolicy.privateHost(uri.getHost())) throw new IllegalArgumentException("Private test receiver only");
            target = new InetSocketAddress(uri.getHost(), uri.getPort() < 0 ? 1935 : uri.getPort());
            listener = new ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"));
            threads.execute(() -> {
                while (!listener.isClosed()) {
                    try {
                        Socket local = listener.accept();
                        accepted.incrementAndGet();
                        threads.execute(() -> forward(local));
                    } catch (IOException ignored) { break; }
                }
            });
        }

        int port() { return listener.getLocalPort(); }

        void drop() {
            Link link = active.getAndSet(null);
            assertNotNull("A private relay session is active", link);
            link.close();
        }

        void forward(Socket local) {
            Link link = new Link(local, new Socket());
            try {
                link.remote.connect(target, 2_000);
                local.setTcpNoDelay(true);
                link.remote.setTcpNoDelay(true);
                if (!register(link)) { link.close(); return; }
                threads.execute(() -> pipe(link, link.remote, local));
                pipe(link, local, link.remote);
            } catch (IOException ignored) { link.close(); }
        }

        private synchronized boolean register(Link link) {
            if (listener.isClosed()) return false;
            active.set(link);
            return true;
        }

        void pipe(Link link, Socket from, Socket to) {
            try {
                byte[] buffer = new byte[8_192];
                var source = from.getInputStream();
                var sink = to.getOutputStream();
                for (int n; (n = source.read(buffer)) != -1;) sink.write(buffer, 0, n);
            } catch (IOException ignored) {
                // Socket resets are deliberately injected by the fixture.
            } finally {
                active.compareAndSet(link, null);
                link.close();
            }
        }

        @Override public synchronized void close() {
            try { listener.close(); } catch (IOException ignored) {}
            Link link = active.getAndSet(null);
            if (link != null) link.close();
            threads.shutdownNow();
        }

        record Link(Socket local, Socket remote) {
            void close() { reset(local); reset(remote); }
            private static void reset(Socket s) {
                try { s.setSoLinger(true, 0); } catch (IOException ignored) {}
                try { s.close(); } catch (IOException ignored) {}
            }
        }
    }
}
