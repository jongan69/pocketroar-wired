package com.pocketroar.wired;

/** Validation and consent rules for a future slate editor; no I/O or microphone side effects. */
final class RecoverySlatePolicy {
    private static final long MAX_PIXEL_BYTES = 8L * 1024 * 1024;
    private static final int RGBA_BYTES = 4;

    enum Graphic { BUILT_IN, USER_TEXTURE }
    enum MicrophoneAction { KEEP_CURRENT_STATE, MUTE }

    private RecoverySlatePolicy() {}

    /** Input is the decoded single-frame texture candidate, not user file metadata. */
    static Graphic graphic(boolean decoded, boolean animated, int width, int height, int maxTextureSize) {
        // Compare pixels rather than multiplying by four so arbitrary positive dimensions cannot overflow.
        if (!decoded || animated || width <= 0 || height <= 0 || width > maxTextureSize || height > maxTextureSize
            || (long) width * height > MAX_PIXEL_BYTES / RGBA_BYTES) return Graphic.BUILT_IN;
        return Graphic.USER_TEXTURE;
    }

    /** An opt-in never unmutes a previously muted microphone or overrides an unknown USB route. */
    static MicrophoneAction microphone(boolean keepPhoneMicOn, boolean usingVerifiedPhoneMic, boolean alreadyMuted) {
        return alreadyMuted || (keepPhoneMicOn && usingVerifiedPhoneMic)
            ? MicrophoneAction.KEEP_CURRENT_STATE : MicrophoneAction.MUTE;
    }
}
