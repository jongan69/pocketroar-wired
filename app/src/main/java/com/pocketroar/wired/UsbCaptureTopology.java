package com.pocketroar.wired;

import java.util.List;

/** Pure attachment/USB AudioStreaming capture topology. Never infers a camera's microphone by vendor alone. */
final class UsbCaptureTopology {
    record Device(CameraRecovery.Identity identity, boolean video, boolean audioCapture) {}
    record Presented(CameraRecovery.Identity identity, boolean hasCaptureInterface, boolean uniqueCaptureAttachment) {}

    static Presented presented(List<Device> devices, CameraRecovery.Identity current) {
        if (current == null) return null;
        List<Device> cameras = devices.stream().filter(Device::video).collect(java.util.stream.Collectors.toList());
        if (cameras.size() != 1 || !current.equals(cameras.get(0).identity())) return null;
        Device camera = cameras.get(0);
        long captureCount = devices.stream().filter(Device::audioCapture).count();
        return new Presented(current, camera.audioCapture(), camera.audioCapture() && captureCount == 1);
    }
}
