package com.pocketroar.wired;

/** This feature is deliberately private receiver-only until real sensor/receiver
 * qualification. No public destination can arm its CAMERA foreground authority. */
final class PhoneFallbackBetaPolicy {
    static boolean canOffer(boolean engineering, StreamPolicy.Mode mode, StreamSourceChoice source,
            boolean synthetic, boolean recovery, boolean rearAvailable,int api) {
        return engineering && mode==StreamPolicy.Mode.LAB && source==StreamSourceChoice.USB
            && !synthetic && recovery && rearAvailable && api>=30;
    }
    static boolean canPromote(boolean requested, StreamPolicy.Mode mode,int api) {
        return requested && mode==StreamPolicy.Mode.LAB && api>=30;
    }
    private PhoneFallbackBetaPolicy(){}
}
