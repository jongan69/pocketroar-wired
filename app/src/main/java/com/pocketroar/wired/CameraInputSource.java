package com.pocketroar.wired;

import com.pedro.encoder.input.sources.video.VideoSource;

/** Camera input contract shared by the direct RootEncoder and stable-output paths. */
abstract class CameraInputSource extends VideoSource {
    interface Observer {
        void waiting(String status);
        void ready(String message);
        void lost(String status);
        default void permissionDenied(String status) { lost(status); }
    }
    abstract boolean readyNow();
}
