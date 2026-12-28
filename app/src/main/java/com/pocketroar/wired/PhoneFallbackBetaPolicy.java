package com.pocketroar.wired;

/** Private receiver remains default engineering test lane. Public destination beta
 * requires a separately compiled owner flag and explicit current-session consent. */
final class PhoneFallbackBetaPolicy {
    static boolean canOffer(boolean engineering, boolean ownerPublicBeta, StreamPolicy.Mode mode, StreamSourceChoice source,
            boolean synthetic, boolean recovery, boolean rearAvailable,int api) {
        return engineering && allowedDestination(ownerPublicBeta,mode) && source==StreamSourceChoice.USB
            && !synthetic && recovery && rearAvailable && api>=30;
    }
    static boolean allowedDestination(boolean ownerPublicBeta,StreamPolicy.Mode mode) {
        return mode!=null && (mode==StreamPolicy.Mode.LAB || ownerPublicBeta);
    }
    static boolean canPromote(boolean engineering,boolean ownerPublicBeta,boolean requested,
            boolean expresslyConfirmed,StreamPolicy.Mode mode,int api) {
        return engineering && requested && expresslyConfirmed && allowedDestination(ownerPublicBeta,mode) && api>=30;
    }
    private PhoneFallbackBetaPolicy(){}
}
