package com.pocketroar.wired;

/** Fail-closed admission for one explicitly requested camera preview. No retry or publish authority. */
final class UsbPreviewLifecycle {
    record Attachment(String name, int deviceId, int vendorId, int productId) {}
    enum Stage { SCANNING, SELECTED, DEVICE_OPEN, WAITING_FRAME, READY, CLOSED }
    enum Decision { IGNORE, ADVANCE, ABORT }

    private Stage stage = Stage.SCANNING;
    private Attachment selected;

    synchronized Stage stage() { return stage; }

    synchronized boolean select(Attachment event, Attachment soleCurrent) {
        if (stage != Stage.SCANNING || event == null || !event.equals(soleCurrent)) return false;
        selected = event;
        stage = Stage.SELECTED;
        return true;
    }

    private Decision advance(Stage before, Stage after, Attachment event, Attachment soleCurrent, boolean permission) {
        if (stage != before || selected == null || !selected.equals(event)) return Decision.IGNORE;
        if (!selected.equals(soleCurrent) || !permission) {
            stage = Stage.CLOSED;
            return Decision.ABORT;
        }
        stage = after;
        return Decision.ADVANCE;
    }

    synchronized Decision deviceOpen(Attachment event, Attachment soleCurrent, boolean permission) {
        return advance(Stage.SELECTED, Stage.DEVICE_OPEN, event, soleCurrent, permission);
    }

    synchronized Decision cameraOpen(Attachment event, Attachment soleCurrent, boolean permission) {
        return advance(Stage.DEVICE_OPEN, Stage.WAITING_FRAME, event, soleCurrent, permission);
    }

    synchronized Decision firstFrame(Attachment event, Attachment soleCurrent, boolean permission) {
        return advance(Stage.WAITING_FRAME, Stage.READY, event, soleCurrent, permission);
    }

    synchronized boolean stillReady(Attachment soleCurrent, boolean permission) {
        return stage == Stage.READY && permission && selected != null && selected.equals(soleCurrent);
    }

    synchronized boolean fail(Attachment event) {
        if (stage == Stage.CLOSED || selected == null || !selected.equals(event)) return false;
        stage = Stage.CLOSED;
        return true;
    }

    synchronized boolean close() {
        if (stage == Stage.CLOSED) return false;
        stage = Stage.CLOSED;
        return true;
    }
}
