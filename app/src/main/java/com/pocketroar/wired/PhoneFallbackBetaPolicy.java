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
        // The new named YouTube/Twitch profiles are not provider-qualified yet.
        // Adding a profile must not silently extend the separately held owner beta.
        return mode==StreamPolicy.Mode.LAB || (ownerPublicBeta &&
            (mode==StreamPolicy.Mode.KICK || mode==StreamPolicy.Mode.CUSTOM || mode==StreamPolicy.Mode.TIKTOK));
    }
    static boolean canPromote(boolean engineering,boolean ownerPublicBeta,boolean requested,
            boolean expresslyConfirmed,StreamPolicy.Mode mode,int api) {
        return engineering && requested && expresslyConfirmed && allowedDestination(ownerPublicBeta,mode) && api>=30;
    }
    private PhoneFallbackBetaPolicy(){}
}
