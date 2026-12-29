package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;
import static com.pocketroar.wired.KickChatLoadRecovery.Failure.*;

public class KickChatRendererRecoveryTest {
    @Test public void systemReclaimAndNetworkFailuresShareOneRetryBudget() {
        KickChatLoadRecovery recovery = new KickChatLoadRecovery();
        assertEquals(TRANSIENT, KickChatLoadRecovery.rendererGone(false, null));
        assertEquals(3000, recovery.nextDelay(KickChatLoadRecovery.rendererGone(false, null)));
        assertEquals(10000, recovery.nextDelay(KickChatLoadRecovery.http(503)));
        assertEquals(0, recovery.nextDelay(KickChatLoadRecovery.rendererGone(false, null)));
        recovery.reset();
        assertEquals(3000, recovery.nextDelay(KickChatLoadRecovery.rendererGone(false, null)));
    }

    @Test public void crashDoesNotReloadTheSamePageOrConsumeRetryBudget() {
        KickChatLoadRecovery recovery = new KickChatLoadRecovery();
        assertEquals(UNAVAILABLE, KickChatLoadRecovery.rendererGone(true, null));
        assertEquals(UNAVAILABLE, KickChatLoadRecovery.rendererGone(true, TRANSIENT));
        assertEquals(0, recovery.nextDelay(KickChatLoadRecovery.rendererGone(true, null)));
        assertEquals(3000, recovery.nextDelay(KickChatLoadRecovery.rendererGone(false, null)));
    }

    @Test public void aPendingTerminalFailureCannotBeMadeRetryableByRendererExit() {
        KickChatLoadRecovery recovery = new KickChatLoadRecovery();
        for (boolean crashed : new boolean[]{false, true}) {
            assertEquals(BLOCKED, KickChatLoadRecovery.rendererGone(crashed, BLOCKED));
            assertEquals(UNAVAILABLE, KickChatLoadRecovery.rendererGone(crashed, UNAVAILABLE));
            assertEquals(0, recovery.nextDelay(KickChatLoadRecovery.rendererGone(crashed, BLOCKED)));
            assertEquals(0, recovery.nextDelay(KickChatLoadRecovery.rendererGone(crashed, UNAVAILABLE)));
        }
        for (int status : new int[]{401,403,429}) {
            assertEquals(BLOCKED, KickChatLoadRecovery.rendererGone(false, KickChatLoadRecovery.http(status)));
            assertEquals(0, recovery.nextDelay(KickChatLoadRecovery.rendererGone(false, KickChatLoadRecovery.http(status))));
        }
        assertEquals(TRANSIENT, KickChatLoadRecovery.rendererGone(false, TRANSIENT));
    }
}
