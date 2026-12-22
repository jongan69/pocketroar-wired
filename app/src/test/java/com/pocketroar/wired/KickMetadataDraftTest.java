package com.pocketroar.wired;

import org.junit.Test;
import static org.junit.Assert.*;

public final class KickMetadataDraftTest {
    @Test public void titleCategoryAndTagsUseExactDocumentedNames() {
        var draft = KickMetadataDraft.parse("On location", "123", "IRL, Camera", false);
        var preview = draft.patchPreview();
        assertEquals("PATCH", preview.method());
        assertEquals("https://api.kick.com/public/v1/channels", preview.endpoint().toASCIIString());
        assertEquals("{\"stream_title\":\"On location\",\"category_id\":123,\"custom_tags\":[\"IRL\",\"Camera\"]}",
            preview.json());
    }

    @Test public void omittedFieldsStayOmittedAndClearingTagsIsExplicit() {
        assertEquals("{\"stream_title\":\"New title\"}",
            KickMetadataDraft.parse("  New title  ", " ", "", false).patchPreview().json());
        assertEquals("{\"custom_tags\":[]}", KickMetadataDraft.parse("", "", "", true).patchPreview().json());
        var empty = KickMetadataDraft.parse("", "", "", false);
        assertTrue(empty.isEmpty());
        assertThrows(KickMetadataDraft.Invalid.class, empty::patchPreview);
    }

    @Test public void titleTagQuotesAndBackslashDoNotInjectJson() {
        var draft = KickMetadataDraft.parse("Title \"quoted\" \\ 🎥", "", "x\":true", false);
        assertEquals("{\"stream_title\":\"Title \\\"quoted\\\" \\\\ 🎥\",\"custom_tags\":[\"x\\\":true\"]}",
            draft.patchPreview().json());
    }

    @Test public void invalidCategoryAndTagSetsRemainLocalErrors() {
        for (String category : new String[]{"0", "-1", "+1", "１２３", "123.4", "9999999999999999999"}) {
            var error = assertThrows(KickMetadataDraft.Invalid.class, () -> KickMetadataDraft.parse("", category, "", false));
            assertEquals(KickMetadataDraft.Field.CATEGORY, error.field);
        }
        for (String tags : new String[]{"IRL,irl", "IRL,", "IRL,,Wired", "1,2,3,4,5,6,7,8,9,10,11",
                "line\nbreak", "a".repeat(65)}) {
            var error = assertThrows(KickMetadataDraft.Invalid.class, () -> KickMetadataDraft.parse("", "", tags, false));
            assertEquals(KickMetadataDraft.Field.TAGS, error.field);
        }
        assertThrows(KickMetadataDraft.Invalid.class, () -> KickMetadataDraft.parse("", "", "IRL", true));
        assertFalse(KickMetadataDraft.parse("", "", "1,2,3,4,5,6,7,8,9,10", false).isEmpty());
    }

    @Test public void persistedCanonicalFieldsRoundtripAndRejectUnsafeText() {
        var draft = KickMetadataDraft.parse("A title", "00044", " first, second ", false);
        var stored = KickMetadataDraft.parse(draft.titleInput(), draft.categoryInput(), draft.tagsInput(), draft.clearTags());
        assertEquals(draft.patchPreview(), stored.patchPreview());
        assertThrows(KickMetadataDraft.Invalid.class, () -> KickMetadataDraft.parse("a\tb", "", "", false));
        assertThrows(KickMetadataDraft.Invalid.class, () -> KickMetadataDraft.parse("bad"+(char)0xd800, "", "", false));
        assertThrows(KickMetadataDraft.Invalid.class, () -> KickMetadataDraft.parse("a".repeat(201), "", "", false));
    }
}
