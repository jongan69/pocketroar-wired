package com.pocketroar.wired;
import org.junit.Test;
import static org.junit.Assert.*;
import static com.pocketroar.wired.FallbackFeedback.Event.*;
public class FallbackFeedbackTest {
    private static FallbackFeedback.Snapshot s(int g,boolean hold,boolean phone){return new FallbackFeedback.Snapshot(g,true,hold,phone);}
    @Test public void actualEdgesNotMetricsOrReplay() {
        var f=new FallbackFeedback();
        assertEquals(NONE,f.update(s(1,false,false),true));
        assertEquals(RECONNECTING,f.update(s(1,true,false),true));
        for(int i=0;i<100;i++)assertEquals(NONE,f.update(s(1,true,false),true));
        assertEquals(PHONE_PRESENTED,f.update(s(1,true,true),true));
        assertEquals(RECONNECTING,f.update(s(1,true,false),true));
        assertEquals(USB_RESTORED,f.update(s(1,false,false),true));
        f.reset();assertEquals(NONE,f.update(s(1,true,true),true));
    }
    @Test public void backgroundAndNewGenerationDoNotReplay() {
        var f=new FallbackFeedback();f.update(s(1,false,false),true);
        assertEquals(NONE,f.update(s(1,true,true),false));
        assertEquals(NONE,f.update(s(1,true,true),true));
        assertEquals(NONE,f.update(s(2,false,false),true));
        assertEquals(RECONNECTING,f.update(s(2,true,false),true));
    }
}
