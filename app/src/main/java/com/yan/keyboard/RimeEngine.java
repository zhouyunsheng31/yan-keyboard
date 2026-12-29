package com.yan.keyboard;

import android.content.Context;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Optional offline sentence decoder backed by librime 1.19.0 + octagram and the
 * bundled White Frost word list. Native code lives in libyanrime.so (arm64-v8a);
 * any missing asset or load failure returns null so callers fall back to the
 * pure-Java WubiEngine.
 */
final class RimeEngine {
    private static final String TAG = "YanRime";
    private static final String ASSET_ROOT = "rime";
    private static final String ASSETS_VERSION = "yan-rime-v1";
    private static boolean libraryTried;
    private static boolean libraryLoaded;

    private long session;

    private RimeEngine(long session) {
        this.session = session;
    }

    private static synchronized boolean loadLibrary() {
        if (!libraryTried) {
            libraryTried = true;
            try {
                System.loadLibrary("yanrime");
                libraryLoaded = true;
            } catch (Throwable t) {
                Log.w(TAG, "libyanrime unavailable: " + t.getClass().getSimpleName());
                libraryLoaded = false;
            }
        }
        return libraryLoaded;
    }

    static boolean isNativeAvailable() {
        return loadLibrary();
    }

    /**
     * Copies bundled assets on first use and opens a Rime session. Must be called
     * from a background thread; returns null on any failure.
     */
    static RimeEngine open(Context context) {
        if (!loadLibrary()) return null;
        try {
            File root = new File(context.getFilesDir(), "rime");
            copyAssetsIfNeeded(context, root);
            File build = new File(root, "build");
            if (!new File(build, "yan_t9.schema.yaml").isFile()
                    || !new File(build, "yan_t9.table.bin").isFile()
                    || !new File(build, "yan_t9.prism.bin").isFile()
                    || !new File(build, "yan_t9.reverse.bin").isFile()) {
                Log.w(TAG, "bundled Rime files missing");
                return null;
            }
            long s = nativeOpen(root.getAbsolutePath(), root.getAbsolutePath(), build.getAbsolutePath());
            if (s == 0) {
                Log.w(TAG, "Rime session could not be opened");
                return null;
            }
            Log.i(TAG, "Rime engine ready");
            return new RimeEngine(s);
        } catch (Throwable t) {
            Log.w(TAG, "Rime init failed: " + t.getClass().getSimpleName());
            return null;
        }
    }

    /** Returns up to limit whole-sentence candidates of charCount Han characters. */
    synchronized List<String> candidates(String digits, int charCount, int limit) {
        if (session == 0 || digits == null || digits.isEmpty() || charCount <= 0) {
            return Collections.emptyList();
        }
        try {
            String[] raw = nativeCandidates(session, digits, charCount, limit);
            if (raw == null || raw.length == 0) return Collections.emptyList();
            List<String> out = new ArrayList<>(raw.length);
            for (String text : raw) {
                if (text != null && text.length() == charCount && PersonalMemory.isHanText(text)
                        && !out.contains(text)) {
                    out.add(text);
                }
            }
            return out;
        } catch (Throwable t) {
            Log.w(TAG, "Rime decode failed: " + t.getClass().getSimpleName());
            return Collections.emptyList();
        }
    }

    synchronized void close() {
        long s = session;
        session = 0;
        if (s != 0) {
            try {
                nativeClose(s);
            } catch (Throwable ignored) {
            }
        }
    }

    private static void copyAssetsIfNeeded(Context context, File root) throws IOException {
        if (root.isDirectory()) {
            File marker = new File(root, "assets.version");
            if (marker.isFile() && ASSETS_VERSION.equals(readSmall(marker))) return;
        }
        if (root.exists() && !deleteRecursively(root)) {
            throw new IOException("cannot clear old rime dir");
        }
        if (!root.mkdirs()) throw new IOException("cannot create rime dir");
        copyAssetDir(context, ASSET_ROOT, root);
        FileOutputStream out = new FileOutputStream(new File(root, "assets.version"));
        try {
            out.write(ASSETS_VERSION.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        } finally {
            out.close();
        }
    }

    private static String readSmall(File file) {
        try (InputStream in = new java.io.FileInputStream(file)) {
            byte[] buf = new byte[32];
            int n = in.read(buf);
            if (n <= 0) return "";
            return new String(buf, 0, n, java.nio.charset.StandardCharsets.UTF_8);
        } catch (IOException e) {
            return "";
        }
    }

    private static void copyAssetDir(Context context, String path, File target) throws IOException {
        String[] children = context.getAssets().list(path);
        if (children == null || children.length == 0) {
            copyAssetFile(context, path, target);
            return;
        }
        if (!target.isDirectory() && !target.mkdirs()) throw new IOException("mkdir failed: " + target);
        for (String child : children) {
            String childPath = path + "/" + child;
            File childTarget = new File(target, child);
            String[] grand = context.getAssets().list(childPath);
            if (grand != null && grand.length > 0) {
                copyAssetDir(context, childPath, childTarget);
            } else {
                copyAssetFile(context, childPath, childTarget);
            }
        }
    }

    private static void copyAssetFile(Context context, String path, File target) throws IOException {
        File parent = target.getParentFile();
        if (parent != null && !parent.isDirectory() && !parent.mkdirs()) {
            throw new IOException("mkdir failed: " + parent);
        }
        try (InputStream in = context.getAssets().open(path);
             OutputStream out = new FileOutputStream(target)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = in.read(buf)) != -1) out.write(buf, 0, n);
        }
    }

    private static boolean deleteRecursively(File file) {
        if (file.isDirectory()) {
            File[] children = file.listFiles();
            if (children != null) {
                for (File child : children) {
                    if (!deleteRecursively(child)) return false;
                }
            }
        }
        return file.delete();
    }

    private static native long nativeOpen(String sharedDir, String userDir, String prebuiltDir);

    private static native String[] nativeCandidates(long session, String digits, int charCount, int limit);

    private static native void nativeClose(long session);
}
