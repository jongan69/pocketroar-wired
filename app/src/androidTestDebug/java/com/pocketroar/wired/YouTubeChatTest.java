package com.pocketroar.wired;

import java.util.List;
import org.junit.Test;
import static org.junit.Assert.*;

/** Synthetic API responses only. Safe on a device with no account, grant or live video. */
public final class YouTubeChatTest {
    private static final String ID = "Demo_vid-01";
    private static final String ACTIVE = "{\"items\":[{\"id\":\"Demo_vid-01\","
        + "\"liveStreamingDetails\":{\"activeLiveChatId\":\"active\"}}]}";
    private static final String PAGE = "{\"nextPageToken\":\"cursor\",\"pollingIntervalMillis\":2000,\"items\":[";
    private static final String MESSAGE = "{\"id\":\"m\",\"authorDetails\":{\"displayName\":\"Reader\"},"
        + "\"snippet\":{\"type\":\"textMessageEvent\",\"authorChannelId\":\"author\","
        + "\"hasDisplayContent\":true,\"displayMessage\":\"<b>Hi</b>\\nthere\"}}";
    private final YouTubeChatState state = new YouTubeChatState();

    @Test public void actualVideoOnly() {
        for (String prefix : new String[]{"","https://youtube.com/live/","https://www.youtube.com/watch?v=",
                "https://m.youtube.com/watch?v=","https://youtu.be/"})
            assertEquals(ID,YouTubeChatState.videoId(prefix+ID));
        assertEquals(ID,YouTubeChatState.videoId("https://youtu.be/"+ID+"?si=ignored"));
        assertEquals(ID,YouTubeChatState.videoId("https://www.youtube.com/watch?v="+ID+"&t=4"));
        for (String bad : new String[]{null,"",ID+"x","https://youtube.com/@channel/live","https://evil.example/"+ID,
                "https://youtube.com.evil.example/live/"+ID,"https://user@youtube.com/live/"+ID,
                "rtmps://example.invalid/live/"+ID,"https://youtube.com/live/"+ID+"/more",ID+"?si=test"})
            assertEquals("",YouTubeChatState.videoId(bad));
    }

    @Test public void persistenceIsExplicitAndLimitedToTheVideoId() {
        assertEquals("",YouTubeChatState.savedId(ID,false));
        assertEquals(ID,YouTubeChatState.savedId(ID,true));
        assertEquals("",YouTubeChatState.savedId("https://youtu.be/"+ID,true));
        state.reset("bad");
        assertEquals("",state.video);
    }

    @Test public void onlyAnAccessibleActiveChatCanStart() throws Exception {
        assertEquals("active",YouTubeChatApi.parseVideo(ID,ACTIVE));
        assertVideoFails("unavailable","{\"items\":[]}");
        assertVideoFails("unavailable",ACTIVE.replace(ID,"Demo_vid-02"));
        assertVideoFails("inactive",ACTIVE.replace("\"activeLiveChatId\":\"active\"",""));
        assertVideoFails("disabled",ACTIVE.replace("activeLiveChatId","actualStartTime"));
        assertVideoFails("disabled",ACTIVE.replace("\"id\":","\"status\":{\"madeForKids\":true},\"id\":"));
        assertVideoFails("ended",ACTIVE.replace("activeLiveChatId","actualEndTime"));
        assertVideoFails("invalid","not-json");
    }

    private static void assertVideoFails(String reason,String body) {
        assertEquals(reason,assertThrows(YouTubeChatApi.Failure.class,() -> YouTubeChatApi.parseVideo(ID,body)).reason);
    }

    @Test public void noConnectionOnInvalidInputOrCancellation() {
        var reader = new YouTubeChatApi("");
        assertEquals("invalid",assertThrows(YouTubeChatApi.Failure.class,() -> reader.resolve("bad")).reason);
        assertEquals("auth",assertThrows(YouTubeChatApi.Failure.class,() -> reader.resolve(ID)).reason);
        reader.cancel();
        assertEquals("canceled",assertThrows(YouTubeChatApi.Failure.class,() -> reader.resolve(ID)).reason);
        assertEquals("canceled",assertThrows(YouTubeChatApi.Failure.class,() -> reader.poll("chat","")).reason);
    }

    @Test public void plainTextDeduplicationAndTombstones() throws Exception {
        int g = state.reset(ID);
        var page = YouTubeChatApi.parsePage(PAGE+MESSAGE+","+MESSAGE+"]}");
        state.page(g,page,100);
        assertEquals(1,state.rows.size());
        assertEquals("<b>Hi</b> there",state.rows.get("m").text());
        assertEquals("Reader",state.rows.get("m").name());
        state.page(g,YouTubeChatApi.parsePage(PAGE+"{\"id\":\"m\",\"snippet\":{\"type\":\"tombstone\"}}]}"),200);
        assertTrue(state.rows.isEmpty());
    }

    @Test public void banRemovesTargetNotModerator() throws Exception {
        int g = state.reset(ID);
        String ban = "{\"id\":\"ban\",\"snippet\":{\"type\":\"userBannedEvent\",\"authorChannelId\":\"moderator\","
            + "\"userBannedDetails\":{\"bannedUserDetails\":{\"channelId\":\"author\"}}}}";
        String other = MESSAGE.replace("\"m\"","\"other\"").replace("\"author\"","\"moderator\"");
        state.page(g,YouTubeChatApi.parsePage(PAGE+MESSAGE+","+other+","+ban+"]}"),100);
        assertEquals(1,state.rows.size());
        assertTrue(state.rows.containsKey("other"));
    }

    @Test public void emptyPageCanAdvanceWithoutInventingMessages() throws Exception {
        int g = state.reset(ID);
        assertTrue(state.rows.isEmpty());
        assertEquals("",state.cursor);
        assertEquals(10000,state.page(g,YouTubeChatApi.parsePage(PAGE+"]}"),100));
        assertEquals("cursor",state.cursor);
        assertTrue(state.rows.isEmpty());
    }

    @Test public void respectProviderMinimumEvenAcrossHideAndResume() {
        int g = state.reset(ID);
        assertEquals(27000,state.page(g,new YouTubeChatApi.Page(List.of(),"cursor",27000),100));
        state.reset(ID);
        assertEquals(26000,state.remaining(1100));
        assertEquals(0,state.remaining(27100));
    }

    @Test public void cancelOrChangeDropsLateResultAndCursor() throws Exception {
        var page = YouTubeChatApi.parsePage(PAGE+MESSAGE+"]}");
        int g = state.reset(ID);
        state.page(g,page,100);
        int fresh = state.reset("Demo_vid-02");
        assertFalse(state.accepts(g));
        assertTrue(state.accepts(fresh));
        assertEquals(0,state.page(g,page,200));
        assertTrue(state.rows.isEmpty());
        assertEquals("",state.cursor);
        assertEquals("",state.chat);
        assertFalse(state.accepts(state.reset("")));
    }

    @Test public void retryOnlyTransientAndRecoverOncePerCursor() {
        int g = state.reset(ID);
        assertEquals(3000,state.retry("retry",0));
        assertEquals(10000,state.retry("retry",3000));
        assertEquals(0,state.retry("retry",13000));
        assertTrue(state.refreshOnce());
        assertFalse(state.refreshOnce());
        state.page(g,new YouTubeChatApi.Page(List.of(),"cursor",2000),14000);
        assertEquals(3000,state.retry("retry",25000));
        assertTrue(state.refreshOnce());
        assertEquals(10000,state.retry("page",25000));
        assertEquals("",state.cursor);
        assertEquals(0,state.retry("page",35000));
    }

    @Test public void errorsDoNotLeakBodiesOrLoop() {
        assertEquals("auth",YouTubeChatApi.error(401,"").reason);
        assertEquals("retry",YouTubeChatApi.error(503,"").reason);
        assertEquals("rate",YouTubeChatApi.error(429,"").reason);
        assertEquals("unavailable",YouTubeChatApi.error(404,"").reason);
        assertEquals("forbidden",YouTubeChatApi.error(403,"").reason);
        for (String pair : new String[]{"liveChatDisabled disabled","liveChatEnded ended","quotaExceeded quota",
                "rateLimitExceeded rate","pageTokenInvalid page"}) {
            String[] parts = pair.split(" ");
            String reason = YouTubeChatApi.error(403,"{\"error\":{\"errors\":[{\"reason\":\""+parts[0]+"\"}]}}").reason;
            assertEquals(parts[1],reason);
            assertEquals(0,state.retry(reason,0));
            assertFalse(YouTubeChatState.explanation(reason).contains(parts[0]));
        }
    }

    @Test public void offlineAndMalformedResponsesStop() {
        assertEquals("ended",assertThrows(YouTubeChatApi.Failure.class,
            () -> YouTubeChatApi.parsePage("{\"offlineAt\":\"now\"}")).reason);
        for (String body : new String[]{"{}",PAGE.replace("2000","-1")+"]}",PAGE.replace("cursor","")+"]}"})
            assertEquals("invalid",assertThrows(YouTubeChatApi.Failure.class,() -> YouTubeChatApi.parsePage(body)).reason);
    }

    @Test public void longSessionsHaveBoundedHistory() {
        int g = state.reset(ID);
        for (int i=0;i<200;i++) state.page(g,new YouTubeChatApi.Page(
            List.of(new YouTubeChatApi.Event("row"+i,"a","name","text","","")),"cursor",12000),i*12000L);
        assertEquals(80,state.rows.size());
        assertFalse(state.rows.containsKey("row119"));
        assertTrue(state.rows.containsKey("row199"));
    }
}
