package com.pocketroar.wired;

import android.Manifest;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.hardware.usb.UsbManager;
import android.os.Binder;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import java.util.function.Consumer;

/** One explicitly started broadcast. Activity only binds a monitor and controls.
 * No persisted publish request, sticky restart, background permission prompt, or exported API.
 */
public final class StreamForegroundService extends Service {
    private static final String CHANNEL="wired_stream", ARM="com.pocketroar.wired.ARM", STOP="com.pocketroar.wired.STOP";
    private static final int NOTIFICATION=4107;
    private final Handler ui=new Handler(Looper.getMainLooper());
    private final LocalBinder binder=new LocalBinder();
    private StreamSession session;
    private Consumer<StreamSession.View> listener;
    private boolean foreground, fallbackTypeRequested, notifiedPhone;
    private PowerManager.WakeLock streamWakeLock;
    private StreamSession.State notifiedState;
    private DeviceStatusReader deviceReader;
    private final Runnable devicePoll=new Runnable(){public void run(){if(!foreground)return;session.device(deviceReader.read());ui.postDelayed(this,5000);}};
    final class LocalBinder extends Binder { StreamForegroundService service(){return StreamForegroundService.this;} }
    @Override public void onCreate(){
        super.onCreate();deviceReader=new DeviceStatusReader(this);
        session=new StreamSession(getApplicationContext(),new StreamSession.Owner(){
            public void changed(StreamSession.View view){
                if(foreground && view.state()!=StreamSession.State.STOPPED && (notifiedState!=view.state() || notifiedPhone!=session.phoneFallbackPresented())){
                    notifiedState=view.state(); notifiedPhone=session.phoneFallbackPresented();
                    getSystemService(NotificationManager.class).notify(NOTIFICATION,notification(view.state()));
                }
                if(listener!=null)listener.accept(view);
            }
            public void ended(){finishForeground();}
        });
        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(CHANNEL,"Live broadcast",NotificationManager.IMPORTANCE_LOW));
    }
    @Override public IBinder onBind(Intent ignored){return binder;}
    StreamSession session(){return session;}
    void attachListener(Consumer<StreamSession.View> next){listener=next;next.accept(session.view());}
    void detachListener(Consumer<StreamSession.View> old){if(listener==old){listener=null;session.visible(false);}}
    private boolean hasUsbGrant(){return UsbCameraSource.hasPermission(this,UsbCameraSource.soleCamera(this));}
    /** Called only by the bound visible Activity after explicit user confirmation.
     * Android enforces background/while-in-use eligibility. No Intent carries credentials.
     */
    void launchVisible(int generation,String endpoint,StreamPolicy.Mode mode,boolean normalAdaptive,boolean labAdaptive,boolean phoneFallbackConfirmed){
        if(foreground || !session.canLaunch(generation))return;
        if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=PackageManager.PERMISSION_GRANTED){session.reset("Enable the persistent broadcast notification before starting.");return;}
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=PackageManager.PERMISSION_GRANTED || checkSelfPermission(Manifest.permission.CAMERA)!=PackageManager.PERMISSION_GRANTED){session.reset("Camera and microphone permissions are required before starting.");return;}
        int types=0;
        fallbackTypeRequested=PhoneFallbackBetaPolicy.canPromote(BuildConfig.DEBUG && BuildConfig.WIRED_DEBUG_MODE,
            BuildConfig.WIRED_OWNER_PHONE_FALLBACK,session.phoneFallbackRequested(),phoneFallbackConfirmed,mode,Build.VERSION.SDK_INT);
        if(session.phoneFallbackRequested() && !fallbackTypeRequested){
            session.reset("Phone fallback was not authorized for this destination. Connect again without it.");return;
        }
        if(fallbackTypeRequested && !session.visibleForLaunch()){session.reset("Return to Studio to authorize phone-camera fallback.");return;}
        if(Build.VERSION.SDK_INT>=29){
            if(Build.VERSION.SDK_INT>=30) types|=ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE;
            if(!session.synthetic()){
                if(session.activeSource()==StreamSourceChoice.USB){
                    if(!hasUsbGrant()){session.reset("USB camera permission changed; connect again.");return;}
                    types|=ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE;
                    if(fallbackTypeRequested) types|=ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
                } else if(Build.VERSION.SDK_INT>=30) types|=ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA;
            }
        }
        try{
            // Already bound; promote synchronously while user-visible, before sending any packet.
            startForegroundService(new Intent(this,StreamForegroundService.class).setAction(ARM));
            Notification n=notification(StreamSession.State.CONNECTING);
            if(Build.VERSION.SDK_INT>=29 && types!=0)startForeground(NOTIFICATION,n,types);else startForeground(NOTIFICATION,n);
            foreground=true;notifiedState=StreamSession.State.CONNECTING;notifiedPhone=false;
            if(fallbackTypeRequested && !session.armPhoneFallbackAfterVisibleForeground(
                (getForegroundServiceType()&ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA)!=0)){session.reset("Phone-camera foreground consent not armed. Connect again.");return;}
            // Keep only the CPU awake while capturing/publishing; no screen-on or
            // battery-exemption request. OS process death releases the lock.
            streamWakeLock=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"PocketRoar:ActiveBroadcast");
            streamWakeLock.setReferenceCounted(false);streamWakeLock.acquire();
            ui.post(devicePoll);
            session.launch(generation,endpoint,mode,normalAdaptive,labAdaptive);
            if(!session.activeBroadcast())finishForeground();
        } catch(RuntimeException denied){session.reset("Android could not start the visible broadcast service. Connect and start again while the app is visible.");finishForeground();}
    }
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        String action=intent==null?null:intent.getAction();
        if(STOP.equals(action)){session.reset("Stopped from notification. No automatic restart.");finishForeground();}
        else if(!ARM.equals(action)||!foreground)stopSelfResult(startId);
        return START_NOT_STICKY;
    }
    private Notification notification(StreamSession.State state){
        Intent open=new Intent(this,MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent resume=PendingIntent.getActivity(this,0,open,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        PendingIntent stop=PendingIntent.getService(this,1,new Intent(this,StreamForegroundService.class).setAction(STOP),PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Builder(this,CHANNEL).setSmallIcon(R.drawable.ic_wired).setContentTitle("PocketRoar Wired")
            .setContentText(session.phoneFallbackPresented()?"Rear phone camera fallback active • tap to open Studio":
                fallbackTypeRequested?"Broadcast • experimental rear camera fallback enabled":
                state==StreamSession.State.PUBLISHING?"Broadcast active • tap to open Studio":"Connecting broadcast…")
            .setCategory(Notification.CATEGORY_SERVICE).setOngoing(true).setOnlyAlertOnce(true).setContentIntent(resume)
            .addAction(new Notification.Action.Builder(null,"Stop broadcast",stop).build()).build();
    }
    private void finishForeground(){
        ui.removeCallbacks(devicePoll);
        if(streamWakeLock!=null){if(streamWakeLock.isHeld())streamWakeLock.release();streamWakeLock=null;}
        if(foreground){foreground=false;notifiedState=null;stopForeground(STOP_FOREGROUND_REMOVE);}
        fallbackTypeRequested=notifiedPhone=false;
        stopSelf();
    }
    @Override public void onDestroy(){listener=null;if(session!=null)session.reset("Broadcast service stopped. No automatic restart.");finishForeground();super.onDestroy();}
}
