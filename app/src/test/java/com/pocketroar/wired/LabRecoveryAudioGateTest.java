package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;

public class LabRecoveryAudioGateTest {
    @Test public void startsInSilenceAndOnlyExplicitResumeMakesCameraAudioAudible() {
        LabRecoveryAudioGate gate = new LabRecoveryAudioGate();
        byte[] silence = {0, 0, 0};
        byte[] words = {27, 56, 17};
        assertFalse(gate.resume());
        assertArrayEquals(silence, gate.process(words.clone()));

        gate.cameraShown();
        assertTrue(gate.canResume());
        assertArrayEquals(silence, gate.process(words.clone()));
        assertTrue(gate.resume());
        assertFalse(gate.canResume());
        assertArrayEquals(words, gate.process(words.clone()));

        gate.beforeSlate();
        assertFalse(gate.resume());
        assertArrayEquals(silence, gate.process(words.clone()));

        gate.cameraShown();
        assertArrayEquals(silence, gate.process(words.clone()));
        assertTrue(gate.resume());
        assertArrayEquals(words, gate.process(words.clone()));
    }

    @Test public void staleCameraCallbackCannotReopenStoppedGate() {
        LabRecoveryAudioGate gate = new LabRecoveryAudioGate();
        gate.cameraShown();
        assertTrue(gate.resume());
        gate.stop();
        gate.cameraShown();
        assertFalse(gate.canResume());
        assertFalse(gate.resume());
        assertArrayEquals(new byte[]{0}, gate.process(new byte[]{23}));
    }
}
