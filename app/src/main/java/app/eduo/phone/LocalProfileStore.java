package app.eduo.phone;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.res.AssetFileDescriptor;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;
import android.net.Uri;
import android.os.CancellationSignal;
import android.util.AtomicFile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;

/** Optional device-local identity. This store never authenticates or uploads a profile. */
public final class LocalProfileStore {
    private static final Object FILE_LOCK = new Object();
    private static long avatarRevision;
    private static final String PREFS = "app.eduo.phone.local_profile";
    private static final String DISPLAY_NAME = "display_name";
    private static final int MAX_NAME_POINTS = 40;
    private static final int MAX_INPUT_BYTES = 6 * 1024 * 1024;
    private static final int MAX_AVATAR_BYTES = 1024 * 1024;
    private static final int MAX_IMAGE_EDGE = 12000;
    private static final long MAX_IMAGE_PIXELS = 100_000_000L;
    private static final int DECODE_EDGE = 512;
    private static final int AVATAR_EDGE = 256;

    private final Context context;
    private final SharedPreferences preferences;
    private final AtomicFile avatarFile;
    private ImportJob activeImport;
    private boolean closed;

    private static final class ImportJob {
        final long revision;
        final CancellationSignal signal = new CancellationSignal();
        volatile boolean cancelled;
        volatile InputStream stream;
        ImportJob(long revision) { this.revision = revision; }
    }

    public LocalProfileStore(Context context) {
        if (context == null) throw new IllegalArgumentException("A context is required.");
        Context application = context.getApplicationContext();
        this.context = application == null ? context : application;
        preferences = this.context.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        avatarFile = new AtomicFile(new File(this.context.getFilesDir(), "eduo-avatar.png"));
    }

    public String displayName() {
        try {
            return normalizeName(preferences.getString(DISPLAY_NAME, "Guest"));
        } catch (ClassCastException e) {
            return "Guest";
        }
    }

    /** Stores a single-line local name; no account is created. */
    public void saveDisplayName(String name) throws IOException {
        try {
            if (!preferences.edit().putString(DISPLAY_NAME, normalizeName(name)).commit()) {
                throw new IOException("The display name could not be saved.");
            }
        } catch (RuntimeException e) {
            throw new IOException("The display name could not be saved.", e);
        }
    }

    /** Returns a caller-owned bounded bitmap, or null if no readable avatar exists. */
    public Bitmap avatar() {
        try {
            byte[] bytes;
            synchronized (FILE_LOCK) {
                bytes = readAvatarBytes();
            }
            BitmapFactory.Options bounds = bounds(bytes);
            if (bounds.outWidth < 1 || bounds.outHeight < 1
                    || bounds.outWidth > AVATAR_EDGE || bounds.outHeight > AVATAR_EDGE) return null;
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inScaled = false;
            return BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        } catch (IOException | RuntimeException | OutOfMemoryError e) {
            return null;
        }
    }

    /** Presence includes an unreadable old file so the user can still remove it. */
    public boolean hasAvatar() {
        synchronized (FILE_LOCK) {
            File base = avatarFile.getBaseFile();
            return base.isFile() || new File(base.getPath() + ".bak").isFile();
        }
    }

    /** Call off the UI thread. Only a small re-encoded image is retained, never the source URI. */
    public void importAvatar(Uri uri) throws IOException {
        if (uri == null || !"content".equalsIgnoreCase(uri.getScheme())) {
            throw new IOException("Choose an image using the Android picker.");
        }
        final ImportJob job;
        synchronized (FILE_LOCK) {
            if (closed) throw new IOException("Photo import was cancelled.");
            if (activeImport != null) throw new IOException("A photo import is already running.");
            job = new ImportJob(++avatarRevision);
            activeImport = job;
        }
        Bitmap decoded = null;
        Bitmap oriented = null;
        Bitmap thumbnail = null;
        try {
            byte[] source;
            try (AssetFileDescriptor asset = context.getContentResolver().openAssetFileDescriptor(uri, "r", job.signal)) {
                if (asset == null) throw new IOException("The selected image could not be opened.");
                try (InputStream input = asset.createInputStream()) {
                    job.stream = input;
                    ensureActive(job);
                    source = readBounded(input, MAX_INPUT_BYTES);
                } finally { job.stream = null; }
            }
            ensureActive(job);
            BitmapFactory.Options dimensions = bounds(source);
            int width = dimensions.outWidth, height = dimensions.outHeight;
            if (width < 1 || height < 1) throw new IOException("Choose a readable image.");
            if (width > MAX_IMAGE_EDGE || height > MAX_IMAGE_EDGE
                    || (long) width * height > MAX_IMAGE_PIXELS) {
                throw new IOException("Choose a smaller image.");
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inScaled = false;
            options.inPreferredConfig = Bitmap.Config.ARGB_8888;
            options.inSampleSize = 1;
            while ((width + options.inSampleSize - 1) / options.inSampleSize > DECODE_EDGE
                    || (height + options.inSampleSize - 1) / options.inSampleSize > DECODE_EDGE) {
                options.inSampleSize *= 2;
            }
            decoded = BitmapFactory.decodeByteArray(source, 0, source.length, options);
            if (decoded == null || decoded.getWidth() > DECODE_EDGE || decoded.getHeight() > DECODE_EDGE) {
                throw new IOException("The selected image could not be decoded.");
            }
            oriented = orientBitmap(decoded, source);
            float scale = Math.min(1f, AVATAR_EDGE / (float) Math.max(oriented.getWidth(), oriented.getHeight()));
            int targetWidth = Math.max(1, Math.round(oriented.getWidth() * scale));
            int targetHeight = Math.max(1, Math.round(oriented.getHeight() * scale));
            thumbnail = Bitmap.createScaledBitmap(oriented, targetWidth, targetHeight, true);
            ByteArrayOutputStream encoded = new ByteArrayOutputStream();
            if (!thumbnail.compress(Bitmap.CompressFormat.PNG, 100, encoded)) {
                throw new IOException("The selected image could not be saved.");
            }
            byte[] result = encoded.toByteArray();
            if (result.length == 0 || result.length > MAX_AVATAR_BYTES) {
                throw new IOException("The selected image could not be saved.");
            }
            synchronized (FILE_LOCK) {
                ensureActive(job);
                writeAvatar(result);
            }
        } catch (SecurityException e) {
            throw new IOException("Access to the selected image was not granted. Choose it again.", e);
        } catch (RuntimeException | OutOfMemoryError e) {
            throw new IOException("The selected image could not be processed. Choose a smaller image.", e);
        } finally {
            if (thumbnail != null && thumbnail != oriented && thumbnail != decoded) thumbnail.recycle();
            if (oriented != null && oriented != decoded) oriented.recycle();
            if (decoded != null) decoded.recycle();
            synchronized (FILE_LOCK) { if (activeImport == job) activeImport = null; }
        }
    }

    /** Permanently closes imports for this screen without waiting for a document provider. */
    public void cancelPendingImports() {
        final ImportJob job;
        synchronized (FILE_LOCK) {
            closed = true;
            job = activeImport;
            if (job != null) job.cancelled = true;
        }
        if (job == null) return;
        Thread cleanup = new Thread(() -> {
            try { job.signal.cancel(); } catch (RuntimeException ignored) { }
            InputStream input = job.stream;
            if (input != null) try { input.close(); } catch (IOException | RuntimeException ignored) { }
        }, "EdUo photo cleanup");
        cleanup.setDaemon(true);
        cleanup.start();
    }

    private void ensureActive(ImportJob job) throws IOException {
        synchronized (FILE_LOCK) {
            if (closed || job.cancelled || Thread.currentThread().isInterrupted()
                    || job.revision != avatarRevision) {
                throw new IOException("Photo import was cancelled.");
            }
        }
    }

    public void removeAvatar() throws IOException {
        synchronized (FILE_LOCK) {
            avatarRevision++;
            try {
                avatarFile.delete();
                File base = avatarFile.getBaseFile();
                if (base.exists() || new File(base.getPath() + ".bak").exists()
                        || new File(base.getPath() + ".new").exists()) {
                    throw new IOException("The profile photo could not be removed.");
                }
            } catch (SecurityException e) {
                throw new IOException("The profile photo could not be removed.", e);
            }
        }
    }

    private void writeAvatar(byte[] bytes) throws IOException {
        FileOutputStream output = null;
        try {
            output = avatarFile.startWrite();
            output.write(bytes);
            avatarFile.finishWrite(output);
            output = null;
        } catch (IOException | RuntimeException e) {
            if (output != null) avatarFile.failWrite(output);
            throw new IOException("The profile photo could not be saved.", e);
        }
        if (!Arrays.equals(bytes, readAvatarBytes())) {
            throw new IOException("The profile photo could not be saved completely.");
        }
    }

    private byte[] readAvatarBytes() throws IOException {
        try (FileInputStream input = avatarFile.openRead()) {
            return readBounded(input, MAX_AVATAR_BYTES);
        }
    }

    private static BitmapFactory.Options bounds(byte[] bytes) {
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        options.inScaled = false;
        BitmapFactory.decodeByteArray(bytes, 0, bytes.length, options);
        return options;
    }

    private static Bitmap orientBitmap(Bitmap bitmap, byte[] source) {
        int orientation;
        try {
            ExifInterface exif = new ExifInterface(new ByteArrayInputStream(source));
            orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
        } catch (IOException | RuntimeException e) {
            return bitmap;
        }
        Matrix transform = new Matrix();
        switch (orientation) {
            case ExifInterface.ORIENTATION_FLIP_HORIZONTAL: transform.setScale(-1f, 1f); break;
            case ExifInterface.ORIENTATION_ROTATE_180: transform.setRotate(180f); break;
            case ExifInterface.ORIENTATION_FLIP_VERTICAL: transform.setScale(1f, -1f); break;
            case ExifInterface.ORIENTATION_TRANSPOSE:
                transform.setRotate(90f); transform.postScale(-1f, 1f); break;
            case ExifInterface.ORIENTATION_ROTATE_90: transform.setRotate(90f); break;
            case ExifInterface.ORIENTATION_TRANSVERSE:
                transform.setRotate(-90f); transform.postScale(-1f, 1f); break;
            case ExifInterface.ORIENTATION_ROTATE_270: transform.setRotate(-90f); break;
            default: return bitmap;
        }
        return Bitmap.createBitmap(bitmap, 0, 0, bitmap.getWidth(), bitmap.getHeight(), transform, true);
    }

    private static byte[] readBounded(InputStream input, int limit) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int total = 0;
        while (true) {
            int count = input.read(buffer, 0, Math.min(buffer.length, limit - total + 1));
            if (count < 0) return output.toByteArray();
            if (count == 0) {
                int single = input.read();
                if (single < 0) return output.toByteArray();
                buffer[0] = (byte) single;
                count = 1;
            }
            total += count;
            if (total > limit) throw new IOException("Choose an image smaller than 6 MiB.");
            output.write(buffer, 0, count);
        }
    }

    private static String normalizeName(String value) {
        if (value == null || value.isEmpty()) return "Guest";
        StringBuilder result = new StringBuilder();
        int points = 0;
        boolean space = false;
        for (int index = 0; index < value.length() && points < MAX_NAME_POINTS;) {
            int point = value.codePointAt(index);
            index += Character.charCount(point);
            int type = Character.getType(point);
            if (Character.isWhitespace(point) || Character.isSpaceChar(point) || type == Character.CONTROL) {
                space = result.length() > 0;
                continue;
            }
            if (type == Character.FORMAT || type == Character.SURROGATE) continue;
            if (space) {
                if (points + 1 >= MAX_NAME_POINTS) break;
                result.append(' ');
                points++;
                space = false;
            }
            result.appendCodePoint(point);
            points++;
        }
        return result.length() == 0 ? "Guest" : result.toString();
    }
}
