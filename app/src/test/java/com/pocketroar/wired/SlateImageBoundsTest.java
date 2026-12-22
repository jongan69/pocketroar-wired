package com.pocketroar.wired;

import org.junit.Test;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import static org.junit.Assert.*;

public final class SlateImageBoundsTest {
    @Test public void countsActualBytesAndRefusesOverflow() throws IOException {
        byte[] source = {1, 2, 3, 4};
        assertArrayEquals(source, SlateImageBounds.readBounded(new ByteArrayInputStream(source), 4));
        assertArrayEquals(source, SlateImageBounds.readBounded(new ByteArrayInputStream(source), 5));
        assertThrows(IOException.class, () -> SlateImageBounds.readBounded(new ByteArrayInputStream(source), 3));
    }

    @Test public void boundsRejectZeroOrOversizedInputBeforeDecode() {
        assertTrue(SlateImageBounds.dimensions(1920,1080));
        assertFalse(SlateImageBounds.dimensions(0,720));
        assertFalse(SlateImageBounds.dimensions(2048,2048));
        assertFalse(SlateImageBounds.dimensions(2049,1));
        assertFalse(SlateImageBounds.dimensions(Integer.MAX_VALUE, Integer.MAX_VALUE));
    }

    @Test public void signatureAndDecodedTypeMustAgree() {
        byte[] jpg = {(byte)0xff, (byte)0xd8, (byte)0xff};
        assertTrue(SlateImageBounds.allowedFormat(jpg, "image/jpeg"));
        assertFalse(SlateImageBounds.allowedFormat(jpg, "image/png"));
        assertFalse(SlateImageBounds.allowedFormat(jpg, "image/gif"));
        assertFalse(SlateImageBounds.allowedFormat(new byte[]{1,2,3}, "image/jpeg"));
    }

    @Test public void rejectsAnimationOrUntrustedChunkLengths() {
        byte[] end = {0,0,0,0,'I','E','N','D',0,0,0,0};
        // Format scanner only; raster validity is independently checked by BitmapFactory.
        assertTrue(SlateImageBounds.allowedFormat(png(end), "image/png"));
        assertFalse(SlateImageBounds.allowedFormat(png(new byte[]{0,0,0,0,'a','c','T','L',0,0,0,0}, end), "image/png"));
        assertFalse(SlateImageBounds.allowedFormat(png(new byte[]{-1,-1,-1,-1,'I','D','A','T',0,0,0,0}, end), "image/png"));
        assertFalse(SlateImageBounds.allowedFormat(png(end, new byte[]{2}), "image/png"));
        assertFalse(SlateImageBounds.allowedFormat(png(new byte[]{0,0,0,3,'I','E','N','D',0,0,0,0}), "image/png"));
    }

    private static byte[] png(byte[]... chunks) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        bytes.writeBytes(new byte[]{(byte)137,'P','N','G',13,10,26,10});
        for (byte[] chunk : chunks) bytes.writeBytes(chunk);
        return bytes.toByteArray();
    }
}
