package com.pocketroar.wired;

import java.util.HashSet;
import java.util.Set;

/** Availability is conservative evidence of a particular Camera2 ID relinquishing
 * its exclusive claim, not an inference from SDK isRunning=false or a timeout.
 * Only a post-close available event after an observed unavailable event passes. */
final class PhoneCameraReleaseWitness {
    private final Set<String> unavailable=new HashSet<>();
    private String expected;
    private boolean closing,complete;
    void unavailable(String cameraId) { if(!complete && cameraId!=null)unavailable.add(cameraId); }
    void closeRequested(String cameraId) { if(!closing){closing=true;expected=cameraId;} }
    boolean available(String cameraId) {
        if(!closing){unavailable.remove(cameraId);return false;}
        if(complete || expected==null || !expected.equals(cameraId) || !unavailable.contains(cameraId))return false;
        complete=true;
        return true;
    }
}
