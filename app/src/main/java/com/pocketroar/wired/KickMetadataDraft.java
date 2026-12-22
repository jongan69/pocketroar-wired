package com.pocketroar.wired;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Local-only draft and credential-free official channel PATCH preview. No transport exists here. */
final class KickMetadataDraft {
    private static final URI CHANNELS = URI.create("https://api.kick.com/public/v1/channels");
    private static final int TITLE_LIMIT = 200;  // PocketRoar draft limit, not a claimed Kick limit.
    private static final int TAG_LIMIT = 64;     // PocketRoar draft limit, not a claimed Kick limit.
    static final int MAX_TAGS = 10;
    enum Field { TITLE, CATEGORY, TAGS }
    static final class Invalid extends IllegalArgumentException {
        final Field field;
        Invalid(Field field, String message) { super(message); this.field = field; }
    }
    record PatchPreview(String method, URI endpoint, String json) {}
    private final String title;
    private final Long categoryId;
    private final List<String> tags; // null = omit; empty = set [] intentionally.

    private KickMetadataDraft(String title, Long categoryId, List<String> tags) {
        this.title = title;
        this.categoryId = categoryId;
        this.tags = tags == null ? null : Collections.unmodifiableList(new ArrayList<>(tags));
    }

    static KickMetadataDraft parse(String titleInput, String categoryInput, String tagsInput, boolean clearTags) {
        String title = text(titleInput, TITLE_LIMIT, Field.TITLE);
        if (categoryInput.length() > 32) throw new Invalid(Field.CATEGORY, "Use a positive numeric category ID.");
        String category = categoryInput.trim();
        Long id = null;
        if (!category.isEmpty()) {
            if (!category.matches("[0-9]{1,19}")) throw new Invalid(Field.CATEGORY, "Use a positive numeric category ID.");
            try { id = Long.valueOf(category); }
            catch (NumberFormatException ignored) { throw new Invalid(Field.CATEGORY, "Category ID is too large."); }
            if (id <= 0) throw new Invalid(Field.CATEGORY, "Use a positive numeric category ID.");
        }
        if (tagsInput.length() > MAX_TAGS * (TAG_LIMIT * 2 + 2))
            throw new Invalid(Field.TAGS, "Use up to ten short tags.");
        if (clearTags && !tagsInput.trim().isEmpty())
            throw new Invalid(Field.TAGS, "Remove typed tags before choosing to clear tags.");
        List<String> tags = null;
        if (clearTags) tags = Collections.emptyList();
        else if (!tagsInput.trim().isEmpty()) {
            String[] parts = tagsInput.split(",", -1);
            if (parts.length > MAX_TAGS) throw new Invalid(Field.TAGS, "Use up to ten tags.");
            Set<String> distinct = new HashSet<>();
            List<String> checked = new ArrayList<>(parts.length);
            for (String part : parts) {
                String tag = text(part, TAG_LIMIT, Field.TAGS);
                if (tag == null) throw new Invalid(Field.TAGS, "Remove empty tags between commas.");
                if (!distinct.add(tag.toLowerCase(Locale.ROOT))) throw new Invalid(Field.TAGS, "Remove duplicate tags.");
                checked.add(tag);
            }
            tags = checked;
        }
        return new KickMetadataDraft(title, id, tags);
    }

    private static String text(String raw, int limit, Field field) {
        if (raw.length() > limit * 2 || raw.codePointCount(0, raw.length()) > limit)
            throw new Invalid(field, "Use up to " + limit + " characters.");
        for (int i = 0; i < raw.length();) {
            int cp = raw.codePointAt(i);
            if (Character.isISOControl(cp) || (cp >= 0xd800 && cp <= 0xdfff))
                throw new Invalid(field, "Use plain single-line text.");
            i += Character.charCount(cp);
        }
        String value = raw.trim();
        return value.isEmpty() ? null : value;
    }

    String titleInput() { return title == null ? "" : title; }
    String categoryInput() { return categoryId == null ? "" : Long.toString(categoryId); }
    String tagsInput() { return tags == null ? "" : String.join(", ", tags); }
    boolean clearTags() { return tags != null && tags.isEmpty(); }
    boolean isEmpty() { return title == null && categoryId == null && tags == null; }

    PatchPreview patchPreview() {
        if (isEmpty()) throw new Invalid(Field.TITLE, "Enter a title, category ID, or tags to preview.");
        List<String> parts = new ArrayList<>();
        if (title != null) parts.add("\"stream_title\":" + quoted(title));
        if (categoryId != null) parts.add("\"category_id\":" + categoryId);
        if (tags != null) {
            List<String> encoded = new ArrayList<>();
            for (String tag : tags) encoded.add(quoted(tag));
            parts.add("\"custom_tags\":[" + String.join(",", encoded) + "]");
        }
        return new PatchPreview("PATCH", CHANNELS, "{" + String.join(",", parts) + "}");
    }

    private static String quoted(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\u2028", "\\u2028").replace("\u2029", "\\u2029") + "\"";
    }
}
