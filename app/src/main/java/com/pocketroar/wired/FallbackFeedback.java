package com.pocketroar.wired;

/** Foreground-only semantic source edges. No replay from service attach, metrics,
 * background activity or arbitrary provider text. */
final class FallbackFeedback {
    enum Event { NONE, RECONNECTING, PHONE_PRESENTED, USB_RESTORED }
    record Snapshot(int generation,boolean publishing,boolean holding,boolean phone) {}
    private Snapshot previous;
    void reset(){previous=null;}
    Event update(Snapshot next,boolean visible){
        Snapshot old=previous;previous=next;
        if(!visible || old==null || old.generation()!=next.generation() || !old.publishing() || !next.publishing())return Event.NONE;
        if(next.phone() && !old.phone())return Event.PHONE_PRESENTED;
        if(next.holding() && (!old.holding() || old.phone() && !next.phone()))return Event.RECONNECTING;
        if(old.holding() && !next.holding() && !next.phone())return Event.USB_RESTORED;
        return Event.NONE;
    }
}
