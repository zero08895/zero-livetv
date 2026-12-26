package com.zero.livetv;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Async channel-logo loader: memory LRU + disk cache, fallback handled by caller. */
public class LogoLoader {
    private static final LruCache<String, Bitmap> MEM = new LruCache<String, Bitmap>(8 * 1024 * 1024) {
        @Override protected int sizeOf(String k, Bitmap b) { return b.getByteCount(); }
    };
    private static final ExecutorService POOL = Executors.newFixedThreadPool(4);
    private static final Handler UI = new Handler(Looper.getMainLooper());

    public static void load(Context ctx, final ImageView iv, final String url) {
        iv.setTag(url);
        if (url == null || url.isEmpty()) { iv.setImageBitmap(null); return; }
        Bitmap hit = MEM.get(url);
        if (hit != null) { iv.setImageBitmap(hit); return; }
        iv.setImageBitmap(null);
        final Context app = ctx.getApplicationContext();
        POOL.execute(() -> {
            Bitmap bmp = null;
            try {
                File dir = new File(app.getCacheDir(), "logos");
                if (!dir.exists()) dir.mkdirs();
                File f = new File(dir, md5(url));
                if (f.exists() && f.length() > 0) {
                    bmp = BitmapFactory.decodeFile(f.getAbsolutePath());
                }
                if (bmp == null) {
                    HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                    conn.setConnectTimeout(10000);
                    conn.setReadTimeout(15000);
                    conn.setRequestProperty("User-Agent", Store.UA_BROWSER);
                    conn.setInstanceFollowRedirects(true);
                    if (conn.getResponseCode() >= 200 && conn.getResponseCode() < 300) {
                        InputStream in = conn.getInputStream();
                        byte[] data = Store.readBytes(in, 2 * 1024 * 1024);
                        bmp = BitmapFactory.decodeByteArray(data, 0, data.length);
                        if (bmp != null) {
                            try (FileOutputStream fos = new FileOutputStream(f)) { fos.write(data); }
                            catch (Exception ignored) {}
                        }
                    }
                    conn.disconnect();
                }
            } catch (Exception ignored) {}
            if (bmp != null) {
                if (bmp.getWidth() > 240) {
                    int h = Math.max(1, bmp.getHeight() * 240 / bmp.getWidth());
                    bmp = Bitmap.createScaledBitmap(bmp, 240, h, true);
                }
                MEM.put(url, bmp);
                final Bitmap done = bmp;
                UI.post(() -> { if (url.equals(iv.getTag())) iv.setImageBitmap(done); });
            }
        });
    }

    private static String md5(String s) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b));
            return sb.toString();
        } catch (Exception e) { return String.valueOf(s.hashCode()); }
    }
}
