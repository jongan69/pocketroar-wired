package com.pocketroar.wired;

import android.content.Context;
import android.widget.LinearLayout;

/** Keep Google authorization and chat traffic out of release builds during owner qualification. */
final class YouTubeChatDock extends LinearLayout {
    static final boolean SUPPORTED = false;
    YouTubeChatDock(Context context, StudioUi studio) { super(context); }
    void enabled(boolean value) {}
}
