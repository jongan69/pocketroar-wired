package com.pocketroar.wired;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.util.Linkify;
import android.view.View;
import android.view.ViewGroup;
import android.widget.*;
import androidx.activity.ComponentActivity;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.IntentSenderRequest;
import androidx.activity.result.contract.ActivityResultContracts;
import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.ClearTokenRequest;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.common.api.Scope;
import java.util.Collections;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import static com.pocketroar.wired.StudioColors.*;

/** Screen-only reader. No reference to the stream service, preview, destination vault or encoder. */
final class YouTubeChatDock extends LinearLayout {
    static final boolean SUPPORTED = true;
    private static final String SCOPE = "https://www.googleapis.com/auth/youtube.readonly";
    private static final String SAVED = "youtubeChatVideo";
    private static final String CONNECTIONS = "https://myaccount.google.com/connections";
    private final ComponentActivity activity;
    private final StudioUi studio;
    private final SharedPreferences prefs;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final ActivityResultLauncher<IntentSenderRequest> consent;
    private final YouTubeChatState state = new YouTubeChatState();
    private final Button action, external;
    private final TextView status;
    private final ListView list;
    private final ArrayAdapter<String> lines;
    private ExecutorService worker;
    private YouTubeChatApi api;
    private String token;
    private int request;
    private boolean visible, waiting, resume, revoking;

    YouTubeChatDock(ComponentActivity activity, StudioUi studio) {
        super(activity);
        this.activity = activity;
        this.studio = studio;
        prefs = activity.getSharedPreferences("wired-ui", 0);
        request = state.reset(prefs.getString(SAVED,""));
        consent = activity.registerForActivityResult(new ActivityResultContracts.StartIntentSenderForResult(), result -> {
            if (!waiting) return;
            waiting = false;
            if (result.getResultCode() != Activity.RESULT_OK || result.getData() == null) {
                fail("canceled");
                return;
            }
            try { granted(Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(result.getData())); }
            catch (ApiException | RuntimeException e) { fail("auth"); }
        });
        setOrientation(VERTICAL);
        setBackground(studio.shape(PANEL,14,STROKE));
        setPadding(studio.dp(8),studio.dp(4),studio.dp(8),studio.dp(4));
        LinearLayout bar = new LinearLayout(activity);
        Button video = studio.button("Video", StudioUi.Action.SECONDARY);
        video.setContentDescription("Choose YouTube live video or manage chat access");
        video.setOnClickListener(v -> settings());
        action = studio.button("Connect", StudioUi.Action.SECONDARY);
        action.setOnClickListener(v -> {
            if (resume) { stop(); idle("Chat paused."); }
            else settings();
        });
        external = studio.button("YouTube ↗", StudioUi.Action.SECONDARY);
        external.setContentDescription("Open this video in YouTube");
        external.setOnClickListener(v -> open("https://www.youtube.com/watch?v=" + state.video));
        for (Button button : new Button[]{video, action, external})
            bar.addView(button,new LayoutParams(0,-2,button == video ? 0.75f : 1f));
        addView(bar);
        status = studio.text("",13,SECONDARY);
        addView(status);
        list = new ListView(activity);
        list.setSaveEnabled(false);
        list.setDivider(null);
        list.setStackFromBottom(true);
        list.setTranscriptMode(AbsListView.TRANSCRIPT_MODE_NORMAL);
        lines = new ArrayAdapter<>(activity,android.R.layout.simple_list_item_1) {
            @Override public View getView(int position, View recycled, ViewGroup parent) {
                TextView line = recycled instanceof TextView t ? t : studio.text("",16,TEXT);
                line.setPadding(0,studio.dp(4),0,studio.dp(4));
                line.setText(getItem(position));
                return line;
            }
        };
        list.setAdapter(lines);
        addView(list,new LayoutParams(-1,0,1));
        idle(state.video.isEmpty() ? "Choose a live video to read YouTube chat." : "Ready to connect.");
        visible = true;
        enabled(false);
    }

    private void open(String url) {
        try { activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); }
        catch (RuntimeException e) { status.setText("No app can open this link."); }
    }

    private void settings() {
        if (!visible || waiting || revoking) return;
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(VERTICAL);
        form.setPadding(studio.dp(20),0,studio.dp(20),0);
        EditText input = new EditText(activity);
        input.setHint("Video ID or YouTube live URL");
        input.setSingleLine(true);
        input.setSaveEnabled(false);
        input.setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        input.setInputType(android.text.InputType.TYPE_CLASS_TEXT | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        input.setText(state.video);
        form.addView(input);
        CheckBox remember = new CheckBox(activity);
        remember.setText("Remember this video ID on this device");
        remember.setChecked(prefs.contains(SAVED));
        form.addView(remember);
        TextView privacy = new TextView(activity);
        privacy.setText("Use the watch link, never a stream key. Google grants read-only YouTube account access. "
            + "PocketRoar uses YouTube API Services to send the video ID to Google and show live chat. "
            + "Messages, author details and access tokens stay in memory while connected. No posting or sharing with other services. "
            + "Clear forgets the video and stops chat. Manage Google access at " + CONNECTIONS
            + "\nBy connecting you agree to this use and YouTube’s terms https://www.youtube.com/t/terms"
            + "\nGoogle privacy https://policies.google.com/privacy\nQuestions · jongprofile@gmail.com");
        Linkify.addLinks(privacy,Linkify.WEB_URLS | Linkify.EMAIL_ADDRESSES);
        form.addView(privacy);
        Button revoke = new Button(activity);
        revoke.setText(token == null ? "Manage Google access" : "Revoke Google access");
        form.addView(revoke);
        ScrollView scroll = new ScrollView(activity);
        scroll.addView(form);
        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle("YouTube live chat")
            .setView(scroll).setPositiveButton("Connect",null).setNegativeButton("Cancel",null)
            .setNeutralButton("Clear",(d,w) -> forget()).create();
        dialog.getWindow().addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE);
        revoke.setOnClickListener(v -> {
            dialog.dismiss();
            if (token == null) { open(CONNECTIONS); return; }
            new AlertDialog.Builder(activity).setMessage("Revoke all Google access granted to this app and forget the video?")
                .setNegativeButton("Cancel",null).setPositiveButton("Revoke",(d,w) -> revoke()).show();
        });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String id = YouTubeChatState.videoId(input.getText().toString());
            if (id.isEmpty()) { input.setError("Use an 11-character video ID or a YouTube watch or live link."); return; }
            dialog.dismiss();
            if (!visible) return;
            stop();
            SharedPreferences.Editor editor = prefs.edit().remove(SAVED);
            String saved = YouTubeChatState.savedId(id,remember.isChecked());
            if (!saved.isEmpty()) editor.putString(SAVED,saved);
            editor.apply();
            request = state.reset(id);
            authorize(true);
        });
    }

    private void forget() {
        stop();
        request = state.reset("");
        prefs.edit().remove(SAVED).apply();
        idle("Choose a live video to read YouTube chat.");
    }

    private void revoke() {
        String old = token;
        forget();
        if (old == null) { open(CONNECTIONS); return; }
        revoking = true;
        idle("Revoking Google access…");
        clear(old, () -> {});
        new Thread(() -> {
            boolean success = false;
            try { new YouTubeChatApi(old).revoke(); success = true; }
            catch (YouTubeChatApi.Failure ignored) {}
            String message = success ? "Google access revoked." : "Could not confirm revocation. Check Google connections under Video.";
            activity.runOnUiThread(() -> { revoking = false; idle(message); });
        },"YouTubeChat-revoke").start();
    }

    void enabled(boolean value) {
        if (visible == value) return;
        visible = value;
        for (int i=0;i<getChildCount();i++) getChildAt(i).setVisibility(value ? VISIBLE : GONE);
        if (!visible) {
            boolean restore = resume;
            stop();
            resume = restore;
        } else if (token != null) read();
        else if (resume && !waiting) authorize(false);
    }

    private void idle(String message) {
        status.setText(message);
        action.setText("Connect");
        action.setEnabled(!revoking);
        external.setEnabled(!state.video.isEmpty());
    }

    private void stop() {
        request = state.reset(state.video);
        ui.removeCallbacksAndMessages(null);
        if (api != null) api.cancel();
        if (worker != null) worker.shutdownNow();
        api = null;
        worker = null;
        token = null;
        resume = false;
        lines.clear();
    }

    private void fail(String reason) {
        stop();
        idle(YouTubeChatState.explanation(reason));
    }

    private void authorize(boolean interactive) {
        int generation = request;
        status.setText("Checking Google access…");
        action.setText("Cancel");
        action.setEnabled(true);
        external.setEnabled(true);
        resume = true;
        try {
            var options = AuthorizationRequest.builder()
                .setRequestedScopes(Collections.singletonList(new Scope(SCOPE)))
                .setOptOutIncludingGrantedScopes(true).build();
            Identity.getAuthorizationClient(activity).authorize(options).addOnCompleteListener(task -> {
                if (!visible || !state.accepts(generation)) return;
                if (!task.isSuccessful()) { fail(task.isCanceled() ? "canceled" : "auth"); return; }
                try {
                    AuthorizationResult result = task.getResult();
                    if (!result.hasResolution()) granted(result);
                    else if (interactive && result.getPendingIntent() != null &&
                            activity.getLifecycle().getCurrentState().isAtLeast(androidx.lifecycle.Lifecycle.State.RESUMED)) {
                        consent.launch(new IntentSenderRequest.Builder(result.getPendingIntent()).build());
                        waiting = true;
                    } else fail("auth");
                } catch (RuntimeException e) { fail("auth"); }
            });
        } catch (RuntimeException e) { fail("auth"); }
    }

    private void granted(AuthorizationResult result) {
        if (!result.getGrantedScopes().contains(SCOPE) || result.getAccessToken() == null
                || result.getAccessToken().isEmpty()) { fail("auth"); return; }
        token = result.getAccessToken();
        resume = true;
        if (visible) read();
    }

    private void clear(String old, Runnable after) {
        try {
            Identity.getAuthorizationClient(activity).clearToken(ClearTokenRequest.builder().setToken(old).build())
                .addOnCompleteListener(t -> after.run());
        } catch (RuntimeException e) { after.run(); }
    }

    private void read() {
        status.setText("Finding live chat · " + state.video);
        action.setText("Pause");
        api = new YouTubeChatApi(token);
        worker = Executors.newSingleThreadExecutor(r -> new Thread(r,"YouTubeChat-reader"));
        schedule(state.remaining(SystemClock.elapsedRealtime()));
    }

    private void schedule(long delay) {
        int generation = request;
        YouTubeChatApi reader = api;
        ui.postDelayed(() -> {
            if (!visible || !state.accepts(generation) || reader != api) return;
            String video = state.video, chat = state.chat, cursor = state.cursor;
            worker.execute(() -> {
                try {
                    String id = chat.isEmpty() ? reader.resolve(video) : chat;
                    var page = reader.poll(id,cursor);
                    ui.post(() -> {
                        if (!visible || !state.accepts(generation) || reader != api) return;
                        state.chat = id;
                        long wait = state.page(generation,page,SystemClock.elapsedRealtime());
                        status.setText("YouTube live chat · " + video);
                        render();
                        schedule(wait);
                    });
                } catch (YouTubeChatApi.Failure e) {
                    ui.post(() -> {
                        if (visible && state.accepts(generation) && reader == api) failedRead(e.reason);
                    });
                }
            });
        }, delay);
    }

    private void render() {
        lines.setNotifyOnChange(false);
        lines.clear();
        for (var event : state.rows.values()) lines.add(event.name() + "  " + event.text());
        lines.notifyDataSetChanged();
    }

    private void failedRead(String reason) {
        if (reason.equals("auth") && state.refreshOnce()) {
            api.cancel();
            worker.shutdownNow();
            int generation = request;
            String expired = token;
            api = null;
            token = null;
            clear(expired, () -> { if (visible && state.accepts(generation)) authorize(false); });
            return;
        }
        long wait = state.retry(reason,SystemClock.elapsedRealtime());
        if (wait == 0) { fail(reason); return; }
        status.setText("Chat interrupted · reconnecting…");
        render();
        schedule(wait);
    }
}
