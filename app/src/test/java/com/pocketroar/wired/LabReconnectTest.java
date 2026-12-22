package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;
import static com.pocketroar.wired.LabReconnect.Failure.*;
import static com.pocketroar.wired.LabReconnect.Phase.*;

public class LabReconnectTest {
    private static final String ENDPOINT = "rtmp://127.0.0.1:19355/live/disposable";
    private static final String RESET = "Error send packet, Connection reset by peer";

    private static LabReconnect policy() {
        return LabReconnect.create(true, StreamPolicy.Mode.LAB, true, true, ENDPOINT);
    }

    private static LabReconnect live() {
        LabReconnect lease = policy();
        assertTrue(lease.transportStarted(ENDPOINT, 10));
        assertTrue(lease.accepted(20));
        assertTrue(lease.mediaSent(30));
        return lease;
    }

    @Test public void optInOnlyArmsForExactPrivateRtMpSyntheticSession() {
        assertNotNull(policy());
        assertNull(LabReconnect.create(false, StreamPolicy.Mode.LAB, true, true, ENDPOINT));
        assertNull(LabReconnect.create(true, StreamPolicy.Mode.LAB, false, true, ENDPOINT));
        assertNull(LabReconnect.create(true, StreamPolicy.Mode.LAB, true, false, ENDPOINT));
        for (var m : new StreamPolicy.Mode[]{StreamPolicy.Mode.KICK, StreamPolicy.Mode.CUSTOM, StreamPolicy.Mode.TIKTOK})
            assertNull(LabReconnect.create(true, m, true, true, ENDPOINT));
        for (var endpoint : new String[]{"rtmps://127.0.0.1/live/key", "rtmp://1.1.1.1/live/key",
            ENDPOINT + "?override=true", ENDPOINT.replace("127.0.0.1", "user@127.0.0.1"), "rtmp://127.0.0.1/live/"})
            assertNull(LabReconnect.create(true, StreamPolicy.Mode.LAB, true, true, endpoint));
    }

    @Test public void noRetryUntilAnAcceptedPublisherHasActuallySentVideo() {
        var lease = policy();
        assertEquals(STOP, lease.failed(RESET, 40));
        assertEquals(CLOSED, lease.phase());
        lease = policy();
        assertTrue(lease.accepted(25));
        assertEquals(STOP, lease.failed(RESET, 40));
    }

    @Test public void shortLossUsesOneLeaseAndNeedsNewStartAckAndNewMedia() {
        var lease = live();
        assertEquals(WAIT, lease.failed(RESET, 100));
        var plan = lease.plan();
        assertEquals(1_100, plan.dueMs());
        assertEquals(IGNORE, lease.failed("No response from server", 120));
        assertSame(plan, lease.plan());
        assertFalse(lease.accepted(140)); // An out-of-order acknowledgement cannot reopen the sender.
        assertFalse(lease.begin(plan, 1099));
        assertFalse(lease.begin(new LabReconnect.Plan(plan.attempt(), plan.dueMs(), plan.outageId()), 1100));
        assertTrue(lease.begin(plan, 1_100));
        assertFalse(lease.begin(plan, 1_101));
        assertFalse(lease.transportStarted(ENDPOINT + "other", 1_101));
        assertTrue(lease.transportStarted(ENDPOINT, 1_102));
        assertTrue(lease.accepted(1_200));
        assertTrue(lease.recovering());
        assertEquals(MEDIA_WAIT, lease.phase());
        assertTrue(lease.mediaSent(1_300));
        assertFalse(lease.recovering());
        assertEquals(LIVE, lease.phase());
    }

    @Test public void exponentialDelayAndLifetimeAttemptBudgetSurviveSuccessfulRecovery() {
        var lease = live();
        long now = 1_000;
        for (int i = 0; i < LabReconnect.MAX_ATTEMPTS; i++) {
            assertEquals(WAIT, lease.failed(RESET, now));
            var plan = lease.plan();
            assertEquals(1_000L << i, plan.dueMs() - now);
            now = plan.dueMs();
            assertTrue(lease.begin(plan, now));
            assertTrue(lease.transportStarted(ENDPOINT, ++now));
            assertTrue(lease.accepted(++now));
            assertTrue(lease.mediaSent(++now));
        }
        assertEquals(STOP, lease.failed(RESET, ++now));
    }

    @Test public void failedRecoveryKeepsOriginalDeadlineAndStopInvalidatesPendingWork() {
        var lease = live();
        assertEquals(WAIT, lease.failed(RESET, 100));
        long deadline = lease.expiresMs();
        assertTrue(lease.begin(lease.plan(), 1_100));
        assertTrue(lease.transportStarted(ENDPOINT, 1_101));
        assertEquals(WAIT, lease.failed(RESET, 1_120));
        assertEquals(deadline, lease.expiresMs());
        var plan = lease.plan();
        assertFalse(lease.begin(plan, deadline));
        lease.close();
        assertFalse(lease.begin(plan, plan.dueMs()));
        assertFalse(lease.transportStarted(ENDPOINT, plan.dueMs()));
        assertFalse(lease.accepted(plan.dueMs()));
        assertEquals(IGNORE, lease.failed(RESET, plan.dueMs()));
    }

    @Test public void terminalAndAmbiguousFailuresNeverSpendRetryBudget() {
        for (var reason : new String[]{"Endpoint malformed, should be: rtmp://ip:port/appname/streamname",
            "Handshake failed", "NetStream.Publish.BadName", "Error configure stream, SSLHandshakeException",
            "Error send packet, authentication refused", "Error configure stream, certificate pin rejected",
            "Error configure stream, Invalid socket, Connection failed", "Network error", null}) {
            var lease = live();
            assertFalse(reason, LabReconnect.isTransportFailure(reason));
            assertEquals(reason, STOP, lease.failed(reason, 100));
            assertNull(lease.plan());
        }
        assertTrue(LabReconnect.isTransportFailure(RESET));
        assertTrue(LabReconnect.isTransportFailure(
            "Error configure stream, failed to connect to /127.0.0.1:19355: ECONNREFUSED (Connection refused)"));
        assertTrue(LabReconnect.isTransportFailure("Error configure stream, EOFException"));
    }
}
