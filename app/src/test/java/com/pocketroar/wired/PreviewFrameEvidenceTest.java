package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;

public final class PreviewFrameEvidenceTest {
    @Test public void visibleAdvancingFramesCanProvePreviewWithoutNativeRawCallback() {
        PreviewFrameEvidence evidence = new PreviewFrameEvidence(0);
        assertFalse(evidence.observe(100));
        assertFalse(evidence.observe(100));
        assertTrue(evidence.observe(200));
        assertFalse(evidence.observe(300)); // one-shot
    }

    @Test public void stillImageAndPreExistingFrameCannotProvePreview() {
        PreviewFrameEvidence evidence = new PreviewFrameEvidence(100);
        for (int i=0; i<100; ++i) assertFalse(evidence.observe(100));
        assertFalse(evidence.observe(0));
        assertFalse(evidence.observe(-1));
        assertFalse(evidence.observe(200));
        for (int i=0; i<100; ++i) assertFalse(evidence.observe(200));
    }

    @Test public void invalidOrBackwardTimestampResetsPair() {
        PreviewFrameEvidence evidence = new PreviewFrameEvidence(100);
        assertFalse(evidence.observe(400));
        assertFalse(evidence.observe(0));
        assertFalse(evidence.observe(500));
        assertFalse(evidence.observe(300));
        assertFalse(evidence.observe(100));
        assertFalse(evidence.observe(200));
        assertTrue(evidence.observe(300));
    }

    @Test public void freshProducerMayRestartItsTimestampBase() {
        PreviewFrameEvidence evidence = new PreviewFrameEvidence(9000);
        assertFalse(evidence.observe(100));
        assertTrue(evidence.observe(200));
    }

    @Test public void previewEvidenceCannotReviveDetachedCameraOrAdmitTwice() {
        UsbPreviewLifecycle.Attachment sony = new UsbPreviewLifecycle.Attachment("sony", 1, 0x054c, 2);
        UsbPreviewLifecycle gate = new UsbPreviewLifecycle();
        assertTrue(gate.select(sony, sony));
        assertEquals(UsbPreviewLifecycle.Decision.ADVANCE, gate.deviceOpen(sony, sony, true));
        assertEquals(UsbPreviewLifecycle.Decision.ADVANCE, gate.cameraOpen(sony, sony, true));
        PreviewFrameEvidence evidence = new PreviewFrameEvidence(0);
        assertFalse(evidence.observe(100));
        assertTrue(gate.fail(sony));
        assertTrue(evidence.observe(200));
        assertEquals(UsbPreviewLifecycle.Decision.IGNORE, gate.firstFrame(sony, sony, true));
        assertEquals(UsbPreviewLifecycle.Stage.CLOSED, gate.stage());
        UsbPreviewLifecycle replacement = new UsbPreviewLifecycle();
        assertTrue(replacement.select(sony, sony));
        assertEquals(UsbPreviewLifecycle.Decision.ADVANCE, replacement.deviceOpen(sony, sony, true));
        assertEquals(UsbPreviewLifecycle.Decision.ADVANCE, replacement.cameraOpen(sony, sony, true));
        assertEquals(UsbPreviewLifecycle.Decision.ADVANCE, replacement.firstFrame(sony, sony, true));
        assertEquals(UsbPreviewLifecycle.Decision.IGNORE, replacement.firstFrame(sony, sony, true));
    }
}
