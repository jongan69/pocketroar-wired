package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;

public class KickChatLoadRecoveryTest {
    @Test public void transientRetriesAreBoundedAcrossAPageLoad() {
        var recovery = new KickChatLoadRecovery();
        assertEquals(3000, recovery.nextDelay(KickChatLoadRecovery.Failure.TRANSIENT));
        assertEquals(10000, recovery.nextDelay(KickChatLoadRecovery.Failure.TRANSIENT));
        assertEquals(0, recovery.nextDelay(KickChatLoadRecovery.Failure.TRANSIENT));
        assertEquals(0, recovery.nextDelay(KickChatLoadRecovery.Failure.TRANSIENT));
        recovery.reset(); // Explicit new channel, visibility or user reload.
        assertEquals(3000, recovery.nextDelay(KickChatLoadRecovery.Failure.TRANSIENT));
    }

    @Test public void authRateLimitAndPermanentErrorsNeverRetry() {
        var recovery = new KickChatLoadRecovery();
        for (int status : new int[]{401,403,429}) {
            assertEquals(KickChatLoadRecovery.Failure.BLOCKED, KickChatLoadRecovery.http(status));
            assertEquals(0, recovery.nextDelay(KickChatLoadRecovery.http(status)));
        }
        for (int status : new int[]{400,404}) {
            assertEquals(KickChatLoadRecovery.Failure.UNAVAILABLE, KickChatLoadRecovery.http(status));
            assertEquals(0, recovery.nextDelay(KickChatLoadRecovery.http(status)));
        }
        assertEquals(3000, recovery.nextDelay(KickChatLoadRecovery.http(503)));
        assertEquals(10000, recovery.nextDelay(KickChatLoadRecovery.http(408)));
        assertEquals(0, recovery.nextDelay(KickChatLoadRecovery.http(500)));
    }
}
