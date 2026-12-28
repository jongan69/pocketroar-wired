package com.pocketroar.wired;

/** Settings navigation may hide the idle preview, never a session-owned one. */
final class StudioHomePolicy {
    private StudioHomePolicy() {}
    static boolean canOpenSettings(boolean sessionActive, boolean permissionPending) {
        return !sessionActive && !permissionPending;
    }
    static boolean settingsVisible(boolean requested, boolean sessionActive) {
        return requested && !sessionActive;
    }
}
