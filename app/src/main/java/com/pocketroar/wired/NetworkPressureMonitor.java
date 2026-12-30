package com.pocketroar.wired;

/**
 * Per-session, UI-thread-only network pressure evidence. No networking,
 * codec commands, transport restart, or automatic frame dropping.
 * Queue bytes and cumulative sender drops are evidence of local pressure,
 * not verified end-to-end playback. Low VBR throughput alone is not a fault.
 */
final class NetworkPressureMonitor {
    enum Status { UNKNOWN, CLEAR, CONGESTED, AUDIO_DROPS }
    private static final long STATS_MAX_AGE_MS = 3_000;
    private static final long BAD_FOR_MS = 1_500;
    private static final long RECOVER_FOR_MS = 4_000;
    private static final long AUDIO_HOLD_MS = 4_000;
    private static final long REQUEST_COOLDOWN_MS = 5_000;
    private final int minimumVideoBps;

    NetworkPressureMonitor() { this(null); }
    NetworkPressureMonitor(StreamPolicy.Mode mode) {
        minimumVideoBps = StreamPolicy.videoFloor(mode);
    }

    private Status status=Status.UNKNOWN;
    private long previousVideoDrops=-1, previousAudioDrops=-1;
    private long lastPoll=-1, lastFresh=-1, badSince=-1, cleanSince=-1, lastAudioLoss=-1, lastRequest=-1;
    private long queueDelay=-1;
    private boolean unavailable;
    private static boolean elapsed(long now,long since,long amount) {return since>=0&&now>=since&&now-since>=amount;}
    Status status() {return status;}
    long estimatedQueueMs(){return queueDelay;}
    boolean unavailable(){return unavailable;}

    Status observe(long now,long statsAt,long queueBytes,int requestedVideoBps,long videoDrops,long audioDrops) {
        if(now<0||now<lastPoll||requestedVideoBps<=0)return status;
        if(now==lastPoll)return status;
        lastPoll=now;
        boolean videoDropped=videoDrops>=0&&(previousVideoDrops<0?videoDrops>0:videoDrops>previousVideoDrops);
        boolean audioDropped=audioDrops>=0&&(previousAudioDrops<0?audioDrops>0:audioDrops>previousAudioDrops);
        if(videoDrops>=0)previousVideoDrops=videoDrops;
        if(audioDrops>=0)previousAudioDrops=audioDrops;
        // Readiness is based on current queue samples and valid counters.
        // A reset/decrease never fabricates an increase in dropped packets.
        if(audioDropped)lastAudioLoss=now;
        boolean fresh=statsAt>=0&&statsAt>=lastFresh&&statsAt<=now&&now-statsAt<=STATS_MAX_AGE_MS&&queueBytes>=0&&videoDrops>=0&&audioDrops>=0;
        if(!fresh){
            queueDelay=-1;badSince=cleanSince=-1;
            status=lastAudioLoss>=0&&!elapsed(now,lastAudioLoss,AUDIO_HOLD_MS)?Status.AUDIO_DROPS:Status.UNKNOWN;
            return status;
        }
        boolean newQueueSample = statsAt > lastFresh;
        // Two isolated reports do not establish continuous pressure or recovery.
        // After a telemetry pause, rebuild the sustained queue evidence from
        // this sample; freshly observed packet loss still has its own hold.
        if (lastFresh >= 0 && statsAt - lastFresh > STATS_MAX_AGE_MS) {
            badSince=cleanSince=-1;
            status=Status.UNKNOWN;
        }
        lastFresh=statsAt;
        // Never transform one repeated queue snapshot into sustained pressure
        // or recovery. New packet-drop deltas are independent evidence.
        if(!newQueueSample&&!videoDropped&&!audioDropped)return status;
        long wire=(long)requestedVideoBps+StreamPolicy.MIC_BITS;
        queueDelay=Math.min(queueBytes,Long.MAX_VALUE/8000L)*8000L/wire;
        long high=Math.max(48_000L,wire/32); // >= ~250ms requested wire budget
        boolean bad=queueBytes>=high||videoDropped||audioDropped;
        boolean clean=queueBytes<high/4&&!videoDropped&&!audioDropped;
        if(bad){
            cleanSince=-1;if(badSince<0)badSince=statsAt;
        }else if(clean){
            badSince=-1;if(cleanSince<0)cleanSince=statsAt;
        }else{
            badSince=cleanSince=-1;
        }
        if(lastAudioLoss>=0&&!elapsed(now,lastAudioLoss,AUDIO_HOLD_MS)){
            status=Status.AUDIO_DROPS;
        }else if(elapsed(statsAt,badSince,BAD_FOR_MS)){
            status=Status.CONGESTED;
        }else if(elapsed(statsAt,cleanSince,RECOVER_FOR_MS)){
            status=Status.CLEAR;
        }else if(status==Status.UNKNOWN&&clean){
            // First valid low queue observation is not enough to imply clear.
            status=Status.UNKNOWN;
        }else if(status==Status.AUDIO_DROPS){
            // Hold degraded state until sustained recovery evidence.
            status=Status.CONGESTED;
        }
        return status;
    }

    /** The operator may explicitly request one bounded lower target. No
     * automatic adaptation or increase; return 0 when evidence is stale. */
    int lowerTarget(long now,int currentVideoBps) {
        if(unavailable||queueDelay<0||now<0||now<lastPoll||lastFresh<0||now<lastFresh||now-lastFresh>STATS_MAX_AGE_MS||
           (status!=Status.CONGESTED&&status!=Status.AUDIO_DROPS)||
           (lastRequest>=0&&!elapsed(now,lastRequest,REQUEST_COOLDOWN_MS))||currentVideoBps<=minimumVideoBps)return 0;
        long proposed=(currentVideoBps*3L/4L)/100_000L*100_000L;
        return (int)Math.max(minimumVideoBps,Math.min((long)currentVideoBps-1,proposed));
    }
    void requested(long now){if(now>=lastPoll)lastRequest=now;}
    void codecUnavailable(){unavailable=true;}
}
