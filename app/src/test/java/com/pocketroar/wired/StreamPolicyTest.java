package com.pocketroar.wired;
import org.junit.Test;
import static org.junit.Assert.*;

public class StreamPolicyTest {
 @Test public void consistentPreset() {
   assertEquals(1280, StreamPolicy.WIDTH);
   assertEquals(720, StreamPolicy.HEIGHT);
   assertEquals(30, StreamPolicy.FPS);
   assertEquals(2, StreamPolicy.KEYFRAME_SECONDS);
   assertEquals(3_500_000, StreamPolicy.bitrate(1));
 }
 @Test public void verifiedKickHostAndSeparateKey() {
   assertEquals("rtmps://abc.global-contribute.live-video.net:443/app/demo_key",
       e(StreamPolicy.Mode.KICK, "rtmps://abc.global-contribute.live-video.net:443/app/", "demo_key", false));
 }
 @Test public void kickDashboardBareHostAndOptionalPathNormalize() {
   String key = "demo_key";
   String expected = "rtmps://abc.global-contribute.live-video.net:443/app/demo_key";
   for (String ending : new String[]{"", "/", "/app", "/app/", ":443", ":443/app"})
     assertEquals(expected, e(StreamPolicy.Mode.KICK, "rtmps://abc.global-contribute.live-video.net" + ending, key, false));
   bad(StreamPolicy.Mode.KICK, "rtmps://abc.global-contribute.live-video.net/app/demo_key", "demo_key", false);
   bad(StreamPolicy.Mode.KICK, "rtmps://abc.global-contribute.live-video.net:1935/app", "demo_key", false);
 }
 @Test public void kickReportsSpecificInputIssueWithoutCredential() {
   try { e(StreamPolicy.Mode.KICK, "rtmps://abc.global-contribute.live-video.net", "", false); fail("missing key"); }
   catch (IllegalArgumentException err) { assertEquals("Enter the private stream key in the Stream key field.", err.getMessage()); }
 }
 @Test public void kickRejectsPlainTextAndLookalike() {
   bad(StreamPolicy.Mode.KICK, "rtmp://abc.global-contribute.live-video.net/app", "secret", false);
   bad(StreamPolicy.Mode.KICK, "rtmps://abc.global-contribute.live-video.net.example.org/app", "secret", false);
 }
 @Test public void experimentalTikTokRequiresSecureOfficialDestinationAndDebugBuild() {
   assertEquals("rtmps://ingest.tiktok.com/live/demo_key", e(StreamPolicy.Mode.TIKTOK,
       "rtmps://ingest.tiktok.com/live", "demo_key", true));
   bad(StreamPolicy.Mode.TIKTOK, "rtmps://ingest.tiktok.com/live", "demo_key", false);
   bad(StreamPolicy.Mode.TIKTOK, "rtmp://ingest.tiktok.com/live", "demo_key", true);
   bad(StreamPolicy.Mode.TIKTOK, "rtmps://ingest.tiktok.com.example.org/live", "demo_key", true);
 }
 @Test public void youtubePrimarySecureUrlAndSeparateKeyOnly() {
   assertEquals("rtmps://a.rtmps.youtube.com:443/live2/demo_key", e(StreamPolicy.Mode.YOUTUBE,
       "rtmps://a.rtmps.youtube.com/live2/", "demo_key", false));
   for(String badUrl:new String[]{"rtmp://a.rtmp.youtube.com/live2","rtmps://a.rtmps.youtube.com:1935/live2","rtmps://a.rtmps.youtube.com.evil.example/live2","rtmps://a.rtmps.youtube.com/live2/private_marker","rtmps://b.rtmps.youtube.com/live2?backup=1","rtmps://a.rtmps.youtube.com/live2?key=private_marker","rtmps://ingest.global-contribute.live-video.net/app"})
     bad(StreamPolicy.Mode.YOUTUBE,badUrl,"private_marker",false);
 }
 @Test public void twitchOfficialSecureTemplatesAndExplicitMode() {
   assertEquals("rtmps://ingest.global-contribute.live-video.net:443/app/demo_key",e(StreamPolicy.Mode.TWITCH,
       "rtmps://ingest.global-contribute.live-video.net/app","demo_key",false));
   assertEquals("rtmps://use20.contribute.live-video.net:443/app/demo_key",e(StreamPolicy.Mode.TWITCH,
       "rtmps://use20.contribute.live-video.net/app/","demo_key",false));
   for(String badUrl:new String[]{"rtmp://use20.contribute.live-video.net/app","rtmps://use20.contribute.live-video.net:1935/app","rtmps://use20.contribute.live-video.net.evil.example/app","rtmps://use20.contribute.live-video.net/app/private_marker","rtmps://a.rtmps.youtube.com/live2","rtmps://user@use20.contribute.live-video.net/app"})
     bad(StreamPolicy.Mode.TWITCH,badUrl,"private_marker",false);
 }
 @Test public void privateLabOnlyInDebug() {
   assertEquals("rtmp://192.168.0.12:1935/live/test", e(StreamPolicy.Mode.LAB, "rtmp://192.168.0.12:1935/live", "test", true));
   bad(StreamPolicy.Mode.LAB, "rtmp://192.168.0.12:1935/live", "lab_key_marker_9ad", false);
   bad(StreamPolicy.Mode.LAB, "rtmp://example.org/live", "lab_key_marker_9ad", true);
   assertEquals("rtmp://127.0.0.1:1935/live/test", e(StreamPolicy.Mode.LAB, "rtmp://127.0.0.1:1935/live", "test", true));
 }
 @Test public void customSecureAndSecretNeverLeaks() {
   assertEquals("rtmps://example.org/live/demo", e(StreamPolicy.Mode.CUSTOM, "rtmps://example.org/live", "demo", false));
   bad(StreamPolicy.Mode.CUSTOM, "rtmps://example.org/live?x=y", "secret", true);
   bad(StreamPolicy.Mode.CUSTOM, "rtmps://example.org/live", "secret/unsafe", true);
 }
 @Test public void rejectsMalformedPrivateAddressesAndPorts() {
   assertFalse(StreamPolicy.privateHost("192.168.0.999"));
   assertFalse(StreamPolicy.privateHost("172.32.0.1"));
   bad(StreamPolicy.Mode.LAB, "rtmp://127.0.0.1:65536/live", "lab_key_marker_9ad", true);
 }
 static String e(StreamPolicy.Mode m, String u, String k, boolean d) { return StreamPolicy.endpoint(m,u,k,d); }
 static void bad(StreamPolicy.Mode m, String u, String k, boolean d) {
   try { e(m,u,k,d); fail("expected rejection"); }
   catch (IllegalArgumentException err) { assertFalse(err.getMessage().contains(k)); }
 }
}
