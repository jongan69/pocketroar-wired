package com.pocketroar.wired;

import java.util.concurrent.atomic.AtomicInteger;

/** Studio-main-thread authorization handoff; OS permission grants are checked separately. */
final class CapturePermissionGate {
    static final int NONE = -1;
    enum Result { IGNORE, DENIED, PROCEED }

    // Activity runtime callbacks can survive recreation. Never re-use a request code in this process.
    // Keep the codes in the low 16 bits and away from Studio's activity-result request codes.
    private static final AtomicInteger NEXT = new AtomicInteger(1024);
    private static final int LAST = 65_535;
    private boolean foreground;
    private int pending = NONE;

    void entered() { foreground = true; }

    void left() {
        foreground = false;
        cancel();
    }

    boolean foreground() { return foreground; }
    boolean pending() { return pending != NONE; }
    void cancel() { pending = NONE; }

    int begin() {
        if (!foreground || pending()) return NONE;
        int code = NEXT.getAndUpdate(current -> current <= LAST ? current + 1 : current);
        if (code > LAST) return NONE;
        return pending = code;
    }

    Result result(int code, boolean complete, boolean grantedNow) {
        if (!foreground || !pending() || code != pending) return Result.IGNORE;
        cancel();
        return complete && grantedNow ? Result.PROCEED : Result.DENIED;
    }
}
