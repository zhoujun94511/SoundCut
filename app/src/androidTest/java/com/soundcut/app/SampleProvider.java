package com.soundcut.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.content.res.AssetFileDescriptor;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;

/**
 * Test-only content provider serving bundled media samples.
 * Written in Java because it runs in the test APK process without the Kotlin runtime.
 * Paths: /file/NAME, /pipe/NAME, /denied/NAME, /out/NAME
 */
public class SampleProvider extends ContentProvider {
    public static final String AUTHORITY = "com.soundcut.app.test.samples";

    public static Uri uri(String mode, String name) {
        return Uri.parse("content://" + AUTHORITY + "/" + mode + "/" + name);
    }

    @Override
    public boolean onCreate() {
        File[] old = new File(getContext().getCacheDir(), "samples").listFiles();
        if (old != null) for (File f : old) f.delete();
        return true;
    }

    private File materialize(String name) throws FileNotFoundException {
        File dir = new File(getContext().getCacheDir(), "samples");
        dir.mkdirs();
        File file = new File(dir, name);
        if (file.exists()) return file;
        try (InputStream in = getContext().getAssets().open(name);
             OutputStream out = new FileOutputStream(file)) {
            copy(in, out);
        } catch (IOException e) {
            file.delete();
            throw new FileNotFoundException(name);
        }
        return file;
    }

    private static void copy(InputStream in, OutputStream out) throws IOException {
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
    }

    @Override
    public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        String mode = uri.getPathSegments().get(0);
        String name = uri.getLastPathSegment();
        if ("denied".equals(mode)) throw new SecurityException("denied");
        MatrixCursor c = new MatrixCursor(new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE});
        if ("pipe".equals(mode)) {
            c.addRow(new Object[]{null, null});
        } else {
            try {
                c.addRow(new Object[]{name, materialize(name).length()});
            } catch (FileNotFoundException e) {
                return null;
            }
        }
        return c;
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String openMode) throws FileNotFoundException {
        String mode = uri.getPathSegments().get(0);
        String name = uri.getLastPathSegment();
        switch (mode) {
            case "denied":
                throw new SecurityException("denied");
            case "out": {
                File dir = new File(getContext().getCacheDir(), "out");
                dir.mkdirs();
                return ParcelFileDescriptor.open(new File(dir, name), ParcelFileDescriptor.parseMode(openMode));
            }
            case "pipe": {
                final File file = materialize(name);
                try {
                    final ParcelFileDescriptor[] pipe = ParcelFileDescriptor.createPipe();
                    new Thread(() -> {
                        try (InputStream in = new java.io.FileInputStream(file);
                             OutputStream out = new ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])) {
                            copy(in, out);
                        } catch (IOException ignored) {
                        }
                    }).start();
                    return pipe[0];
                } catch (IOException e) {
                    throw new FileNotFoundException(name);
                }
            }
            default:
                return ParcelFileDescriptor.open(materialize(name), ParcelFileDescriptor.MODE_READ_ONLY);
        }
    }

    @Override
    public AssetFileDescriptor openAssetFile(Uri uri, String mode) throws FileNotFoundException {
        return new AssetFileDescriptor(openFile(uri, mode), 0, AssetFileDescriptor.UNKNOWN_LENGTH);
    }

    @Override
    public String getType(Uri uri) {
        return "video/mp4";
    }

    @Override
    public Uri insert(Uri uri, ContentValues values) {
        return null;
    }

    @Override
    public int delete(Uri uri, String selection, String[] args) {
        return 0;
    }

    @Override
    public int update(Uri uri, ContentValues values, String selection, String[] args) {
        return 0;
    }
}
