package com.pocketroar.wired;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Limits untrusted local image input before allocating the decoded bitmap. */
final class SlateImageBounds {
    static final int MAX_ENCODED = 6 * 1024 * 1024;
    static final int MAX_SIDE = 2048;
    private static final long MAX_PIXELS = 1920L * 1080;
    private static final int[] PNG_MAGIC = {137, 80, 78, 71, 13, 10, 26, 10};

    private SlateImageBounds() {}

    static byte[] readBounded(InputStream input, int limit) throws IOException {
        if (input == null || limit <= 0) throw new IOException("Image not readable");
        ByteArrayOutputStream result = new ByteArrayOutputStream(Math.min(limit, 8192));
        byte[] buffer = new byte[8192];
        int remaining = limit;
        while (remaining > 0) {
            int count = input.read(buffer, 0, Math.min(remaining, buffer.length));
            if (count == -1) return result.toByteArray();
            if (count == 0) throw new IOException("Image provider did not advance");
            result.write(buffer, 0, count);
            remaining -= count;
        }
        if (input.read() != -1) throw new IOException("Image exceeds byte limit");
        return result.toByteArray();
    }

    static boolean dimensions(int width, int height) {
        return width > 0 && height > 0 && width <= MAX_SIDE && height <= MAX_SIDE
            && (long) width * height <= MAX_PIXELS;
    }

    static boolean allowedFormat(byte[] data, String decodedMime) {
        if ("image/jpeg".equals(decodedMime))
            return data.length >= 3 && (data[0] & 255) == 255 && (data[1] & 255) == 216 && (data[2] & 255) == 255;
        if (!"image/png".equals(decodedMime) || data.length < PNG_MAGIC.length) return false;
        for (int i = 0; i < PNG_MAGIC.length; i++)
            if ((data[i] & 255) != PNG_MAGIC[i]) return false;
        // Reject any animation chunks and malformed chunk boundaries. BitmapFactory does the
        // actual PNG decoding; this pass neither interprets nor allocates from chunk lengths.
        int pos = PNG_MAGIC.length;
        while (data.length - pos >= 12) {
            long length = ((long) (data[pos] & 255) << 24) | ((data[pos + 1] & 255) << 16)
                | ((data[pos + 2] & 255) << 8) | (data[pos + 3] & 255);
            if (length > data.length - pos - 12) return false;
            int type = ((data[pos + 4] & 255) << 24) | ((data[pos + 5] & 255) << 16)
                | ((data[pos + 6] & 255) << 8) | (data[pos + 7] & 255);
            if (type == 0x6163544c || type == 0x6663544c || type == 0x66644154) return false; // acTL/fcTL/fdAT
            pos += 12 + (int) length;
            if (type == 0x49454e44) return length == 0 && pos == data.length; // IEND
        }
        return false;
    }
}
