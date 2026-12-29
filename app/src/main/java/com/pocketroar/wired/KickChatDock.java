package com.pocketroar.wired;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
import android.net.http.SslError;
import android.view.Gravity;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.ByteArrayInputStream;

import static com.pocketroar.wired.StudioColors.*;

/** Signed-out provider dock. This is a separate screen-only view, not an encoder overlay. */
final class KickChatDock extends LinearLayout {
    private final StudioUi studio;
    private final TextView channelLabel, status;
    private final FrameLayout content;
    private final Button reload;
    private WebView web, failedView;
    private final KickChatLoadRecovery recovery = new KickChatLoadRecovery();
    private KickChatLoadRecovery.Failure pendingFailure;
    private Runnable retryTask, timeoutTask;
    private String channel = "";
    private boolean enabled, loading;

    KickChatDock(Context context, StudioUi studio, Runnable editChannel) {
        super(context);
        this.studio = studio;
        setOrientation(VERTICAL);
        setBackground(studio.shape(PANEL, 14, STROKE));
        setPadding(studio.dp(10), studio.dp(7), studio.dp(10), studio.dp(7));
        LinearLayout bar = new LinearLayout(context);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        channelLabel = studio.text("Kick chat", 15, TEXT);
        studio.heading(channelLabel);
        channelLabel.setSingleLine(true);
        channelLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        bar.addView(channelLabel, new LayoutParams(0, -2, 1));
        Button change = studio.button("Channel", StudioUi.Action.SECONDARY);
        change.setContentDescription("Set the public Kick chat channel");
        change.setOnClickListener(v -> editChannel.run());
        bar.addView(change, new LayoutParams(-2, -2));
        reload = studio.button("Reload", StudioUi.Action.SECONDARY);
        reload.setContentDescription("Reload the read-only Kick chat");
        reload.setOnClickListener(v -> restart());
        LayoutParams reloadSlot = new LayoutParams(-2,-2);
        reloadSlot.setMarginStart(studio.dp(4));
        bar.addView(reload,reloadSlot);
        addView(bar);
        status = studio.text("Choose a public channel to read chat.", 11, SECONDARY);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        LayoutParams messageSlot = new LayoutParams(-1, -2);
        messageSlot.bottomMargin = studio.dp(6);
        addView(status,messageSlot);
        content = new FrameLayout(context);
        content.setBackground(studio.shape(SCREEN,9,0));
        addView(content,new LayoutParams(-1,0,1));
        showPlaceholder("Read messages here", "Chat is visible only on your phone, never in the stream.");
        reload.setEnabled(false);
    }

    String channel() { return channel; }

    void channel(String value) {
        String normalized = KickChatPolicy.channel(value);
        if (normalized.equals(channel)) return;
        channel = normalized;
        channelLabel.setText("Kick · @" + channel);
        if (enabled) restart();
    }

    void clearChannel() {
        channel = "";
        channelLabel.setText("Kick chat");
        if (enabled) restart();
    }

    void enabled(boolean active) {
        if (active == enabled) return;
        enabled = active;
        if (active) restart();
        else {
            dispose();
            showPlaceholder("Chat hidden", "Show chat to read your channel.");
            status.setText("Chat is paused.");
            reload.setEnabled(false);
        }
    }

    private void showPlaceholder(String title, String detail) {
        content.removeAllViews();
        LinearLayout empty = new LinearLayout(getContext());
        empty.setOrientation(VERTICAL);
        empty.setGravity(Gravity.CENTER);
        empty.setPadding(studio.dp(12),studio.dp(8),studio.dp(12),studio.dp(8));
        TextView heading = studio.text(title, 15, TEXT); studio.heading(heading); heading.setGravity(Gravity.CENTER);
        TextView description = studio.text(detail, 12, SECONDARY); description.setGravity(Gravity.CENTER);
        empty.addView(heading);
        LayoutParams spacing = new LayoutParams(-1,-2); spacing.topMargin=studio.dp(6);
        empty.addView(description,spacing);
        content.addView(empty,new FrameLayout.LayoutParams(-1,-1));
    }

    private void restart() {
        recovery.reset();
        open();
    }

    @SuppressLint({"SetJavaScriptEnabled", "ClickableViewAccessibility"})
    private void open() {
        dispose();
        reload.setEnabled(enabled && !channel.isEmpty());
        if (!enabled) return;
        if (channel.isEmpty()) {
            status.setText("Choose your public channel.");
            showPlaceholder("Ready for chat", "Use Channel to enter the public Kick username.");
            return;
        }
        final String selected = channel;
        try {
            WebView.setWebContentsDebuggingEnabled(false);
            WebView next = new WebView(getContext());
            web = next;
            next.setBackgroundColor(SCREEN);
            // No other screen in this app uses a WebView. The official OBS-style public
            // dock is signed out, with no retained first-party or third-party cookies.
            CookieManager.getInstance().setAcceptCookie(false);
            CookieManager.getInstance().setAcceptThirdPartyCookies(next,false);
            WebSettings settings = next.getSettings();
            settings.setJavaScriptEnabled(true);  // Provider-rendered real-time dock.
            settings.setDomStorageEnabled(false);
            settings.setAllowFileAccess(false);
            settings.setAllowContentAccess(false);
            settings.setJavaScriptCanOpenWindowsAutomatically(false);
            settings.setSupportMultipleWindows(false);
            settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
            settings.setMediaPlaybackRequiresUserGesture(true);
            settings.setSaveFormData(false);
            settings.setCacheMode(WebSettings.LOAD_NO_CACHE);
            settings.setSafeBrowsingEnabled(true);
            next.setFocusable(false);
            next.setFocusableInTouchMode(false);
            next.setLongClickable(false);
            // Provider's documented dock is noninteractive, read-only, signed out.
            // Prevent taps from opening a login, composer or third-party link.
            next.setOnTouchListener((v,event) -> true);
            next.setDownloadListener((url,agent,disposition,mime,length) -> {});
            next.setWebChromeClient(new WebChromeClient() {
                @Override public void onPermissionRequest(PermissionRequest request) { request.deny(); }
                @Override public boolean onJsAlert(WebView view,String url,String message,android.webkit.JsResult result) {
                    result.cancel(); return true;
                }
                @Override public boolean onJsConfirm(WebView view,String url,String message,android.webkit.JsResult result) {
                    result.cancel(); return true;
                }
                @Override public boolean onJsPrompt(WebView view,String url,String message,String defaultValue,android.webkit.JsPromptResult result) {
                    result.cancel(); return true;
                }
                @Override public void onGeolocationPermissionsShowPrompt(String origin,
                        android.webkit.GeolocationPermissions.Callback callback) { callback.invoke(origin,false,false); }
                @Override public boolean onShowFileChooser(WebView view,
                        android.webkit.ValueCallback<android.net.Uri[]> callback, FileChooserParams params) {
                    callback.onReceiveValue(null); return true;
                }
            });
            next.setWebViewClient(new WebViewClient() {
                @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    if (!active(view) || !request.isForMainFrame()) return true;
                    if (KickChatPolicy.permitsNavigation(request.getUrl().toString(), selected)) return false;
                    failed(view,KickChatLoadRecovery.Failure.BLOCKED);
                    return true;
                }
                @Override public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                    String url = request.getUrl().toString();
                    if ((request.isForMainFrame() && !KickChatPolicy.permitsNavigation(url,selected)) ||
                        !KickChatPolicy.permitsResource(url,request.getMethod()))
                        return new WebResourceResponse("text/plain","UTF-8",new ByteArrayInputStream(new byte[0]));
                    return null;
                }
                @Override public void onPageStarted(WebView view,String url,Bitmap icon) {
                    if (active(view) && !KickChatPolicy.permitsNavigation(url,selected)) failed(view,KickChatLoadRecovery.Failure.BLOCKED);
                }
                @Override public void onPageFinished(WebView view,String url) {
                    if (active(view) && KickChatPolicy.permitsNavigation(url,selected)) {
                        loading = false;
                        cancelTimeout();
                        status.setText(R.string.chat_dock_loaded_unverified);
                    }
                }
                @Override public void onReceivedError(WebView view,WebResourceRequest request,WebResourceError error) {
                    if (request.isForMainFrame()) {
                        int code = error.getErrorCode();
                        boolean transientFailure = code == ERROR_HOST_LOOKUP || code == ERROR_CONNECT ||
                            code == ERROR_TIMEOUT || code == ERROR_IO;
                        failed(view, transientFailure ? KickChatLoadRecovery.Failure.TRANSIENT :
                            KickChatLoadRecovery.Failure.UNAVAILABLE);
                    }
                }
                @Override public void onReceivedHttpError(WebView view,WebResourceRequest request,WebResourceResponse error) {
                    if (request.isForMainFrame()) failed(view,KickChatLoadRecovery.http(error.getStatusCode()));
                }
                @Override public void onReceivedHttpAuthRequest(WebView view,android.webkit.HttpAuthHandler handler,String host,String realm) {
                    handler.cancel(); failed(view,KickChatLoadRecovery.Failure.BLOCKED);
                }
                @Override public void onReceivedClientCertRequest(WebView view,android.webkit.ClientCertRequest request) {
                    request.cancel(); failed(view,KickChatLoadRecovery.Failure.BLOCKED);
                }
                @Override public void onReceivedSslError(WebView view,SslErrorHandler handler,SslError error) {
                    handler.cancel(); failed(view,KickChatLoadRecovery.Failure.BLOCKED);
                }
                @Override public boolean onRenderProcessGone(WebView view,RenderProcessGoneDetail detail) {
                    // The dead renderer cannot be reused. Remove and destroy this exact
                    // view immediately; a memory-pressure kill may use the existing
                    // bounded retry budget, but a crashing page must not retry itself.
                    if (web == view) {
                        pendingFailure = KickChatLoadRecovery.rendererGone(detail.didCrash(), pendingFailure);
                        failedView = view;
                        finishFailure(view,true);
                    }
                    return true;
                }
            });
            content.removeAllViews();
            content.addView(next,new FrameLayout.LayoutParams(-1,-1));
            loading = true;
            status.setText("Opening public chat…");
            timeoutTask = () -> {
                if (active(next) && loading) failed(next,KickChatLoadRecovery.Failure.TRANSIENT);
            };
            postDelayed(timeoutTask,20_000L);
            next.loadUrl(KickChatPolicy.dock(selected).toString());
        } catch (RuntimeException failure) {
            dispose();
            status.setText("Chat unavailable · use Reload");
            showPlaceholder("Can't open chat", "Your camera and stream are unaffected.");
        }
    }

    private boolean active(WebView view) { return enabled && web == view && failedView != view; }

    private void failed(WebView view, KickChatLoadRecovery.Failure reason) {
        if (!active(view)) return;
        // Fence immediately; onPageFinished may arrive after an error but before
        // this posted disposal. Never mark a failed document as loaded.
        failedView = view;
        pendingFailure = reason;
        cancelTimeout();
        post(() -> finishFailure(view,false));
    }

    private void finishFailure(WebView view, boolean rendererGone) {
        if (!enabled || web != view || failedView != view) return;
        KickChatLoadRecovery.Failure reason = pendingFailure;
        dispose(rendererGone);
        long delay = recovery.nextDelay(reason);
        if (delay > 0) {
            status.setText(getContext().getString(R.string.chat_retry_in, delay / 1000));
            showPlaceholder(getContext().getString(R.string.chat_reconnecting), getContext().getString(R.string.chat_stream_unaffected));
            retryTask = () -> {
                retryTask = null;
                if (enabled && web == null && !channel.isEmpty()) open();
            };
            postDelayed(retryTask, delay);
        } else {
            status.setText(reason == KickChatLoadRecovery.Failure.BLOCKED
                ? R.string.chat_access_restricted : R.string.chat_unavailable);
            showPlaceholder(getContext().getString(R.string.chat_cant_open), getContext().getString(R.string.chat_check_connection));
        }
    }

    private void cancelTimeout() {
        if (timeoutTask != null) removeCallbacks(timeoutTask);
        timeoutTask = null;
    }

    private void dispose() { dispose(false); }

    private void dispose(boolean rendererGone) {
        cancelTimeout();
        if (retryTask != null) removeCallbacks(retryTask);
        retryTask = null;
        WebView old = web;
        web = null;
        failedView = null;
        pendingFailure = null;
        loading = false;
        if (old == null) return;
        content.removeView(old);
        if (!rendererGone) { try { old.stopLoading(); } catch (RuntimeException ignored) {} }
        try { old.destroy(); } catch (RuntimeException ignored) {}
    }
}
