package com.pocketroar.wired;

/** One camera-open request. All calls are confined to its native callback looper.
 * Retirement only permits next input after no request was submitted, a synchronous
 * submission rejection, or the exact delivered native object reports closure. */
final class ExactCameraCloseFence<T> {
    private int state; // 0 unsubmitted, 1 submitted, 2 delivered, 3 closed
    private T device;
    void submitted() {
        if(state!=0)throw new IllegalStateException("Camera open already submitted");
        state=1;
    }
    boolean delivered(T actual) {
        if(actual==null)return false;
        if(state==1){device=actual;state=2;return true;}
        return state==2 && device==actual;
    }
    boolean rejected() { if(state!=1)return false;state=3;return true; }
    boolean closed(T actual) {
        if(state!=2 || actual==null || actual!=device)return false;
        state=3;device=null;return true;
    }
    boolean safeWithoutCallback(){return state==0 || state==3;}
}
