package com.pocketroar.wired;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.graphics.drawable.RippleDrawable;
import android.graphics.drawable.StateListDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.Spinner;
import android.widget.TextView;

import static com.pocketroar.wired.StudioColors.*;

final class StudioUi {
    enum Action { PRIMARY, SECONDARY, STOP }
    private static final int[] INACTIVE = {-android.R.attr.state_enabled};
    private static final int[] FOCUSED = {android.R.attr.state_focused};
    private static final int[] DEFAULT = {};
    private final Context context;

    StudioUi(Context context) { this.context = context; }

    int dp(float n) {
        return Math.round(n * context.getResources().getDisplayMetrics().density);
    }

    TextView text(String label, int sp, int color) {
        TextView view = new TextView(context);
        view.setText(label);
        view.setTextSize(sp);
        view.setTextColor(color);
        view.setIncludeFontPadding(false);
        return view;
    }

    void heading(TextView view) {
        view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        if (Build.VERSION.SDK_INT >= 28) view.setAccessibilityHeading(true);
    }

    GradientDrawable shape(int fill, int radius, int border) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(radius));
        if (border != 0) d.setStroke(dp(1), border);
        return d;
    }

    void pill(TextView badge, String label, int ink, int fill) {
        if (label.contentEquals(badge.getText())) return;
        badge.setText(label);
        badge.setTextColor(ink);
        badge.setBackground(shape(fill, 16, 0));
        badge.setPadding(dp(10), dp(6), dp(10), dp(6));
    }

    private StateListDrawable control(int fill, int outline) {
        StateListDrawable states = new StateListDrawable();
        states.addState(INACTIVE, shape(PANEL, 10, STROKE));
        states.addState(FOCUSED, shape(fill, 10, MINT));
        states.addState(DEFAULT, shape(fill, 10, outline));
        return states;
    }

    Button button(String label, Action action) {
        int ground = switch (action) {
            case PRIMARY -> MINT;
            case STOP -> STOP_SHADE;
            case SECONDARY -> CONTROL;
        };
        int ink = switch (action) {
            case PRIMARY -> MINT_INK;
            case STOP -> STOP_TEXT;
            case SECONDARY -> TEXT;
        };
        Button button = new Button(context);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(13);
        button.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        button.setLetterSpacing(0);
        button.setTextColor(new ColorStateList(new int[][]{INACTIVE, DEFAULT}, new int[]{DISABLED, ink}));
        button.setStateListAnimator(null);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(action == Action.PRIMARY ? 0x220c261e : 0x22ffffff),
            control(ground, action == Action.PRIMARY ? MINT : STROKE), shape(0xffffffff, 10, 0)));
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(dp(48));
        button.setMinimumHeight(dp(48));
        button.setMaxLines(2);
        button.setPadding(dp(8), dp(6), dp(8), dp(6));
        return button;
    }

    void field(TextView view) {
        view.setMinHeight(dp(48));
        view.setPadding(dp(11), dp(7), dp(11), dp(7));
        view.setTextColor(new ColorStateList(new int[][]{INACTIVE, DEFAULT}, new int[]{DISABLED, TEXT}));
        view.setHintTextColor(SECONDARY);
        view.setBackground(control(CONTROL, STROKE));
    }

    Spinner spinner(String[] choices) {
        Spinner spinner = new Spinner(context, Spinner.MODE_DROPDOWN);
        spinner.setMinimumHeight(dp(48));
        LayerDrawable field = new LayerDrawable(new android.graphics.drawable.Drawable[]{
            control(CONTROL, STROKE), context.getDrawable(R.drawable.ic_studio_chevron)
        });
        field.setLayerSize(1, dp(18), dp(18));
        field.setLayerGravity(1, Gravity.END | Gravity.CENTER_VERTICAL);
        field.setLayerInsetEnd(1, dp(12));
        spinner.setBackground(field);
        spinner.setPaddingRelative(dp(11), 0, dp(37), 0);
        spinner.setPopupBackgroundDrawable(shape(PANEL, 10, STROKE));
        spinner.setDropDownVerticalOffset(dp(4));
        spinner.setDropDownWidth(ViewGroup.LayoutParams.MATCH_PARENT);
        setChoices(spinner, choices);
        return spinner;
    }

    void setChoices(Spinner spinner, String[] choices) {
        spinner.setAdapter(new ArrayAdapter<String>(context, android.R.layout.simple_spinner_item, choices) {
            @Override public View getView(int position, View convertView, ViewGroup parent) {
                return option(position, convertView, false);
            }

            @Override public View getDropDownView(int position, View convertView, ViewGroup parent) {
                return option(position, convertView, true);
            }

            private TextView option(int position, View previous, boolean menu) {
                TextView result = previous instanceof TextView old ? old : text("", 14, TEXT);
                result.setText(getItem(position));
                result.setTextColor(new ColorStateList(new int[][]{INACTIVE, DEFAULT}, new int[]{DISABLED, TEXT}));
                result.setMinHeight(dp(48));
                result.setGravity(Gravity.CENTER_VERTICAL);
                result.setSingleLine(!menu);
                result.setEllipsize(menu ? null : TextUtils.TruncateAt.END);
                result.setPadding(menu ? dp(12) : 0, dp(5), menu ? dp(12) : 0, dp(5));
                return result;
            }
        });
    }

    FrameLayout monitor(SurfaceView preview) { return monitor(preview, () -> StreamPolicy.Output.LANDSCAPE); }

    FrameLayout monitor(SurfaceView preview, java.util.function.Supplier<StreamPolicy.Output> output) {
        FrameLayout frame = new FrameLayout(context) {
            @Override protected void onMeasure(int widthSpec, int heightSpec) {
                super.onMeasure(widthSpec, heightSpec);
                PreviewFit.Size fit = PreviewFit.inside(getMeasuredWidth() - getPaddingLeft() - getPaddingRight(),
                    getMeasuredHeight() - getPaddingTop() - getPaddingBottom(), output.get());
                preview.measure(MeasureSpec.makeMeasureSpec(fit.width(), MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(fit.height(), MeasureSpec.EXACTLY));
            }
        };
        frame.setBackground(shape(SCREEN, 10, STROKE));
        frame.setPadding(dp(1), dp(1), dp(1), dp(1));
        frame.addView(preview, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT, Gravity.CENTER));
        return frame;
    }
}
