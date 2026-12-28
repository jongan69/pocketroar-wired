package com.pocketroar.wired;

/** Pure, fail-closed eligibility. Does not open a camera, request permissions,
 * change encoder output or bypass the slate. Live integration must also fence
 * callbacks by the owning session and keep mute state independent. */
final class PhoneFallbackPolicy {
    enum Decision { KEEP_SLATE, PHONE_BACK }
    private PhoneFallbackPolicy() {}

    static Decision afterWiredLoss(boolean explicitlyConsentedForSession,
                                   boolean recoveryArmed,
                                   boolean realWiredSession,
                                   boolean publishing,
                                   boolean authorizedCameraForegroundSession,
                                   boolean cameraPermissionGranted,
                                   boolean backCameraAvailable,
                                   boolean recoveryExpired) {
        return explicitlyConsentedForSession && recoveryArmed && realWiredSession && publishing
            && authorizedCameraForegroundSession && cameraPermissionGranted && backCameraAvailable && !recoveryExpired
            ? Decision.PHONE_BACK : Decision.KEEP_SLATE;
    }
}
