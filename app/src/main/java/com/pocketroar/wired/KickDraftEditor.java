package com.pocketroar.wired;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.InputFilter;
import android.text.InputType;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/** Draft editing only. No network, clipboard, account identity, tokens or stream key access. */
final class KickDraftEditor {
    private final Activity activity;
    private final SharedPreferences storage;
    private final Runnable onSave;

    KickDraftEditor(Activity activity, Runnable onSave) {
        this.activity = activity;
        this.onSave = onSave;
        storage = activity.getSharedPreferences("kick-local-draft", Context.MODE_PRIVATE);
    }

    void show() {
        KickMetadataDraft draft = load();
        ScrollView scroll = new ScrollView(activity);
        LinearLayout form = new LinearLayout(activity);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(20), dp(10), dp(20), dp(6));
        scroll.addView(form);
        TextView note = new TextView(activity);
        note.setText(R.string.kick_draft_local_only);
        form.addView(note);
        EditText title = field(form, R.string.kick_draft_title, draft.titleInput(), InputType.TYPE_CLASS_TEXT, 400);
        EditText category = field(form, R.string.kick_draft_category, draft.categoryInput(), InputType.TYPE_CLASS_NUMBER, 19);
        EditText tags = field(form, R.string.kick_draft_tags, draft.tagsInput(), InputType.TYPE_CLASS_TEXT, 1320);
        CheckBox clearTags = new CheckBox(activity);
        clearTags.setText(R.string.kick_draft_clear_tags);
        clearTags.setChecked(draft.clearTags());
        form.addView(clearTags);

        AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(R.string.kick_draft_heading).setView(scroll)
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(R.string.kick_draft_save, null)
            .setNeutralButton(R.string.kick_draft_preview, null)
            .create();
        dialog.setOnShowListener(ignored -> {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                KickMetadataDraft value = validated(title, category, tags, clearTags);
                if (value == null) return;
                SharedPreferences.Editor save = storage.edit().clear();
                if (!value.isEmpty()) {
                    save.putString("title", value.titleInput()).putString("category", value.categoryInput())
                        .putString("tags", value.tagsInput()).putBoolean("clearTags", value.clearTags());
                }
                save.apply();
                dialog.dismiss();
                onSave.run();
            });
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v -> {
                KickMetadataDraft value = validated(title, category, tags, clearTags);
                if (value == null) return;
                if (value.isEmpty()) {
                    title.setError(activity.getString(R.string.kick_draft_preview_empty));
                    title.requestFocus();
                    return;
                }
                KickMetadataDraft.PatchPreview preview = value.patchPreview();
                new AlertDialog.Builder(activity).setTitle(R.string.kick_draft_payload_title)
                    .setMessage(preview.method() + " " + preview.endpoint() + "\n\n" + preview.json())
                    .setPositiveButton(android.R.string.ok, null).show();
            });
        });
        dialog.show();
    }

    private KickMetadataDraft load() {
        try {
            return KickMetadataDraft.parse(storage.getString("title", ""), storage.getString("category", ""),
                storage.getString("tags", ""), storage.getBoolean("clearTags", false));
        } catch (IllegalArgumentException | ClassCastException ignored) {
            return KickMetadataDraft.parse("", "", "", false);
        }
    }

    private KickMetadataDraft validated(EditText title, EditText category, EditText tags, CheckBox clearTags) {
        title.setError(null);
        category.setError(null);
        tags.setError(null);
        try {
            return KickMetadataDraft.parse(title.getText().toString(), category.getText().toString(),
                tags.getText().toString(), clearTags.isChecked());
        } catch (KickMetadataDraft.Invalid invalid) {
            EditText target = switch (invalid.field) {
                case TITLE -> title;
                case CATEGORY -> category;
                case TAGS -> tags;
            };
            target.setError(invalid.getMessage());
            target.requestFocus();
            return null;
        }
    }

    private EditText field(LinearLayout form, int label, String value, int inputType, int maxLength) {
        TextView caption = new TextView(activity);
        caption.setText(label);
        caption.setPadding(0, dp(8), 0, 0);
        form.addView(caption);
        EditText input = new EditText(activity);
        input.setId(android.view.View.generateViewId());
        caption.setLabelFor(input.getId());
        input.setSingleLine(true);
        input.setInputType(inputType);
        input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(maxLength)});
        input.setText(value);
        form.addView(input);
        return input;
    }

    private int dp(int px) { return Math.round(activity.getResources().getDisplayMetrics().density * px); }
}
