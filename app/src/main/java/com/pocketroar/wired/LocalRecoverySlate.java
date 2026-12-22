package com.pocketroar.wired;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.net.Uri;
import android.util.AtomicFile;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;

/** Private, normalized copy only: no original URI, metadata, directory permission or network access. */
final class LocalRecoverySlate {
    private final Context app;
    private final AtomicFile file;

    LocalRecoverySlate(Context context) {
        app = context.getApplicationContext();
        file = new AtomicFile(new File(app.getNoBackupFilesDir(), "private-recovery-slate.jpg"));
    }

    Bitmap importGraphic(Uri uri) throws IOException {
        if (uri == null || !"content".equals(uri.getScheme())) throw new IOException("Use the system image picker");
        final byte[] bytes;
        try (InputStream input = app.getContentResolver().openInputStream(uri)) {
            bytes = SlateImageBounds.readBounded(input, SlateImageBounds.MAX_ENCODED);
        }
        Bitmap source = decode(bytes);
        Bitmap normalized = Bitmap.createBitmap(StreamPolicy.WIDTH, StreamPolicy.HEIGHT, Bitmap.Config.ARGB_8888);
        try {
            float scale = Math.min((float) normalized.getWidth() / source.getWidth(),
                (float) normalized.getHeight() / source.getHeight());
            float left = (normalized.getWidth() - source.getWidth() * scale) / 2;
            float top = (normalized.getHeight() - source.getHeight() * scale) / 2;
            Canvas canvas = new Canvas(normalized);
            canvas.drawColor(Color.rgb(18,24,29));
            canvas.drawBitmap(source, null, new RectF(left, top,
                left + source.getWidth() * scale, top + source.getHeight() * scale),
                new Paint(Paint.FILTER_BITMAP_FLAG));
        } finally {
            source.recycle();
        }
        FileOutputStream out = file.startWrite();
        try {
            if (!normalized.compress(Bitmap.CompressFormat.JPEG, 90, out))
                throw new IOException("Could not save slate");
            file.finishWrite(out);
        } catch (IOException | RuntimeException e) {
            file.failWrite(out);
            throw e;
        }
        return normalized;
    }

    Bitmap load() {
        try (InputStream input = file.openRead()) {
            Bitmap bitmap = decode(SlateImageBounds.readBounded(input, SlateImageBounds.MAX_ENCODED));
            if (bitmap.getWidth() == StreamPolicy.WIDTH && bitmap.getHeight() == StreamPolicy.HEIGHT) return bitmap;
            bitmap.recycle();
        } catch (IOException | RuntimeException ignored) {
            // A missing or corrupt option is the default built-in slate, not a recovery failure.
        }
        return null;
    }

    void clear() throws IOException {
        file.delete();
        if (file.getBaseFile().exists()) throw new IOException("Unable to clear local slate");
    }

    private static Bitmap decode(byte[] bytes) throws IOException {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, bounds);
        if (!SlateImageBounds.dimensions(bounds.outWidth, bounds.outHeight)
            || !SlateImageBounds.allowedFormat(bytes, bounds.outMimeType)) throw new IOException("Invalid static image");
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inPreferredConfig = Bitmap.Config.ARGB_8888;
        Bitmap source = BitmapFactory.decodeByteArray(bytes, 0, bytes.length, opts);
        if (source == null) throw new IOException("Image could not be decoded");
        if (!SlateImageBounds.dimensions(source.getWidth(), source.getHeight())) {
            source.recycle();
            throw new IOException("Decoded image exceeds pixel bounds");
        }
        return source;
    }
}
