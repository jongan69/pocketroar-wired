package com.pocketroar.wired;

import com.pedro.common.ConnectChecker;
import com.pedro.rtmp.rtmp.RtmpClient;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * Characterizes the locked, currently shipped RootEncoder dependency on a
 * disposable device. Deliberately refuses publish, never starts media,
 * uses loopback only, and never exports or prints raw logcat/sentinels.
 * Baseline positive leakage evidence is NOT a security qualification pass.
 */
final class RootEncoderLoggingDeviceProbe {
    private static final int TIMEOUT_MS = 8000;

    static void characterize() throws Exception { run(false); }

    // Use this exact same receiver/diagnostic probe against a candidate build.
    static void requireNoLeaks() throws Exception { run(true); }

    private static void run(boolean strict) throws Exception {
        String stream = "wired-fixture-" + UUID.randomUUID();
        String description = "wired-reject-" + UUID.randomUUID();
        String customAuth = "wired-auth-fixture-" + UUID.randomUUID();
        CountDownLatch rejected = new CountDownLatch(1);
        CountDownLatch accepted = new CountDownLatch(1);
        RtmpClient client = new RtmpClient(new ConnectChecker() {
            @Override public void onConnectionStarted(String ignored) {}
            @Override public void onConnectionSuccess() { accepted.countDown(); }
            @Override public void onConnectionFailed(String ignored) { rejected.countDown(); }
            @Override public void onDisconnect() {}
            @Override public void onAuthError() { rejected.countDown(); }
            @Override public void onAuthSuccess() {}
        });
        client.setLogs(false);
        client.setReTries(0);
        client.setCustomAmfObject(java.util.Collections.<String, Object>singletonMap("test_auth_fixture", customAuth));
        try (ServerSocket listener = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
            listener.setSoTimeout(TIMEOUT_MS);
            FutureTask<Void> receiver = new FutureTask<>(() -> {
                try (Socket socket = listener.accept()) {
                    socket.setSoTimeout(TIMEOUT_MS);
                    DataInputStream in = new DataInputStream(socket.getInputStream());
                    DataOutputStream out = new DataOutputStream(socket.getOutputStream());
                    assertEquals("RTMP version", 3, in.readUnsignedByte());
                    byte[] c1 = new byte[1536];
                    in.readFully(c1);
                    out.writeByte(3);
                    out.write(new byte[1536]);
                    out.write(c1);
                    out.flush();
                    in.readFully(new byte[1536]); // C2
                    RtmpReader reader = new RtmpReader(in);
                    byte[] connect = reader.nextCommand();
                    assertCommand(connect, "connect");
                    assertTrue("connect carries disposable injected authentication fixture", contains(connect, customAuth));
                    reply(out, response("_result", 1, null, false));
                    byte[] release = reader.nextCommand();
                    assertCommand(release, "releaseStream");
                    assertTrue("releaseStream carries disposable stream name", contains(release, stream));
                    byte[] fc = reader.nextCommand();
                    assertCommand(fc, "FCPublish");
                    assertTrue("FCPublish carries disposable stream name", contains(fc, stream));
                    assertCommand(reader.nextCommand(), "createStream");
                    reply(out, response("_error", 2, description, false));
                    reply(out, response("_result", 4, null, true));
                    byte[] publish = reader.nextCommand();
                    assertCommand(publish, "publish");
                    assertTrue("publish carries disposable stream name", contains(publish, stream));
                    // Never accept publish or send a NetStream.Publish.Start.
                    reply(out, response("_error", 5, description, false));
                    assertTrue("Receiver refusal callback delivered", rejected.await(TIMEOUT_MS, TimeUnit.MILLISECONDS));
                }
                return null;
            });
            Thread thread = new Thread(receiver, "wired-disposable-rtmp-rejection");
            thread.setDaemon(true);
            thread.start();
            client.connect("rtmp://127.0.0.1:" + listener.getLocalPort() + "/live/" + stream);
            receiver.get(TIMEOUT_MS * 3L, TimeUnit.MILLISECONDS);
            assertEquals("Publish never accepted; no media sent", 1L, accepted.getCount());
            int[] counts = readOwnLogs(stream, description, customAuth);
            // Known-vulnerable locked 2.8.2 baseline. The strict replacement
            // gate must instead require each of these counts to be zero.
            if (strict) {
                assertEquals("No outgoing disposable stream in local command logs", 0, counts[0]);
                assertEquals("No incoming disposable description in local command logs", 0, counts[1]);
                assertEquals("No raw server description in RTMP client logs", 0, counts[2]);
                assertEquals("No injected connect authentication fixture in any local log", 0, counts[3]);
                assertEquals("No disposable stream/error sentinel in any local log", 0, counts[4]);
            } else {
                assertTrue("Expected direct log of disposable stream in releaseStream/FCPublish/publish", counts[0] >= 3);
                assertTrue("Expected incoming raw server error description in local command log", counts[1] >= 1);
                assertTrue("Expected server error description in RTMP client log", counts[2] >= 1);
                assertTrue("Expected injected connect authentication fixture in local log", counts[3] >= 1);
            }
            // Emit only counts, no raw log or fixture value.
            android.util.Log.i("WiredPrivacyProbe", (strict ? "candidate strict logging: outgoing=" : "baseline local leak: outgoing=") + counts[0]
                + ", inbound=" + counts[1] + ", error=" + counts[2] + ", connect=" + counts[3] + ", accepted=0");
        } finally {
            client.disconnect();
        }
    }

    private static int[] readOwnLogs(String stream, String description, String customAuth) throws Exception {
        Process proc = new ProcessBuilder("/system/bin/logcat", "-d", "--pid=" + android.os.Process.myPid(),
            "-v", "brief").redirectErrorStream(true).start();
        int[] counts = new int[5];
        try (java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            int lines = 0;
            while ((line = reader.readLine()) != null) {
                assertTrue("Bound the process-local diagnostic read", ++lines < 20_000);
                if (line.contains("CommandsManager") && line.contains(stream) && line.contains("send Command(")) counts[0]++;
                if (line.contains("CommandsManager") && line.contains(description) && line.contains("read Command(")) counts[1]++;
                if (line.contains("RtmpClient") && line.contains(description) && line.contains("failed:")) counts[2]++;
                if (line.contains(customAuth)) counts[3]++;
                if (line.contains(stream) || line.contains(description)) counts[4]++;
            }
            assertTrue("Filtered diagnostic subprocess exits", proc.waitFor(3, TimeUnit.SECONDS));
            assertEquals("Diagnostic subprocess successful", 0, proc.exitValue());
        } finally {
            proc.destroy();
        }
        return counts;
    }

    private static boolean contains(byte[] body, String value) {
        return new String(body, StandardCharsets.ISO_8859_1).contains(value);
    }

    private static void assertCommand(byte[] body, String command) {
        byte[] name = command.getBytes(StandardCharsets.UTF_8);
        assertTrue("Expected AMF0 command", body.length >= 3 + name.length && body[0] == 2
            && (body[1] & 0xff) * 256 + (body[2] & 0xff) == name.length);
        boolean match = true;
        for (int i = 0; i < name.length; i++) match &= body[i + 3] == name[i];
        assertTrue("Expected command " + command, match);
    }

    private static byte[] response(String command, int id, String description, boolean streamId) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        DataOutputStream out = new DataOutputStream(bytes);
        out.writeByte(2); out.writeUTF(command); // AMF0 short ASCII string
        out.writeByte(0); out.writeDouble(id);
        out.writeByte(5); // null
        if (streamId) {
            out.writeByte(0); out.writeDouble(1);
        } else if (description != null) {
            out.writeByte(3); // AMF0 object
            out.writeUTF("description"); out.writeByte(2); out.writeUTF(description);
            out.writeShort(0); out.writeByte(9);
        }
        return bytes.toByteArray();
    }

    private static void reply(DataOutputStream out, byte[] body) throws Exception {
        assertTrue("Fixture uses one incoming RTMP chunk", body.length < 128);
        out.writeByte(3); // fmt=0, csid=3
        write24(out, 0);
        write24(out, body.length);
        out.writeByte(20); // AMF0 command
        out.writeInt(0); // stream id 0
        out.write(body);
        out.flush();
    }

    private static void write24(DataOutputStream out, int n) throws Exception {
        out.writeByte(n >>> 16); out.writeByte(n >>> 8); out.writeByte(n);
    }

    private static final class RtmpReader {
        private final DataInputStream in;
        private int chunk = 128;
        RtmpReader(DataInputStream in) { this.in = in; }
        byte[] nextCommand() throws Exception {
            for (int i = 0; i < 8; i++) {
                int header = in.readUnsignedByte();
                int csid = header & 63;
                assertTrue("Fixture expected complete RTMP message header", (header >>> 6) == 0 && csid >= 2);
                int ts = read24();
                int length = read24();
                int type = in.readUnsignedByte();
                in.readInt(); // stream ID not used
                if (ts == 0xffffff) in.readInt();
                assertTrue("Bounded fixture body", length > 0 && length <= 65536);
                byte[] body = new byte[length];
                int offset = 0;
                while (offset < length) {
                    int n = Math.min(chunk, length - offset);
                    in.readFully(body, offset, n);
                    offset += n;
                    if (offset < length) {
                        assertEquals("Continuation header", 0xc0 | csid, in.readUnsignedByte());
                        if (ts == 0xffffff) in.readInt();
                    }
                }
                if (type == 1) {
                    assertEquals("Set Chunk Size", 4, body.length);
                    chunk = java.nio.ByteBuffer.wrap(body).getInt();
                    assertTrue("Bounded chunk size", chunk > 0 && chunk <= 65536);
                } else if (type == 20) return body;
            }
            throw new AssertionError("No AMF0 command in bounded message sequence");
        }
        private int read24() throws Exception {
            return (in.readUnsignedByte() << 16) | (in.readUnsignedByte() << 8) | in.readUnsignedByte();
        }
    }
}
