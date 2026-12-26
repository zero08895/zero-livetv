package com.zero.livetv;

import android.content.Context;
import android.util.Xml;
import org.json.JSONArray;
import org.json.JSONObject;
import org.xmlpull.v1.XmlPullParser;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * EPG from public XMLTV guide (epg.pw free CN guide), matched to channels by
 * normalized name (CCTV-1 / CCTV1 综合 etc). Cached to disk for 6 hours.
 * Coverage is partial: mainly CCTV + Chinese satellite/local channels.
 */
public class Epg {
    public static class Prog {
        public long start, stop;
        public String title;
        public Prog(long s, long e, String t) { start = s; stop = e; title = t; }
    }

    private static final String EPG_URL = "https://epg.pw/xmltv/epg_CN.xml";
    // normalized channel key -> programmes sorted by start
    public static final Map<String, List<Prog>> DATA = new HashMap<>();
    public static volatile boolean loaded = false;
    public static volatile boolean loading = false;

    private static final Pattern CCTV = Pattern.compile("(?i)CCTV\\s*-?\\s*(\\d+\\+?|4K|8K|\\+)");

    public static String key(String name) {
        if (name == null) return "";
        Matcher m = CCTV.matcher(name);
        if (m.find()) return "CCTV" + m.group(1).toUpperCase(Locale.US);
        String s = name.toUpperCase(Locale.US);
        s = s.replaceAll("\\([^)]*\\)", "").replaceAll("（[^）]*）", "");
        s = s.replaceAll("[\\s\\-_·.\\[\\]]", "");
        s = s.replaceAll("(?i)(HD|FHD|4K|8K|720P|1080P|576I|600P|高清|超高清|标清)$", "");
        return s;
    }

    public static List<Prog> forChannel(String name) {
        List<Prog> l = DATA.get(key(name));
        return l == null ? Collections.<Prog>emptyList() : l;
    }
    public static Prog current(String name) {
        long now = System.currentTimeMillis();
        for (Prog p : forChannel(name)) if (now >= p.start && now < p.stop) return p;
        return null;
    }
    public static Prog next(String name) {
        long now = System.currentTimeMillis();
        for (Prog p : forChannel(name)) if (p.start > now) return p;
        return null;
    }

    public interface Done { void onDone(); }

    public static void loadAsync(final Context ctx, final Done done) {
        if (loaded) { if (done != null) done.onDone(); return; }
        if (loading) return;
        loading = true;
        final Context app = ctx.getApplicationContext();
        new Thread(() -> {
            try {
                File cache = new File(app.getCacheDir(), "epg.json");
                boolean fresh = cache.exists() && System.currentTimeMillis() - cache.lastModified() < 6 * 3600_000L;
                if (fresh && readCache(cache)) {
                    loaded = true;
                } else {
                    fetchAndParse();
                    loaded = true;
                    writeCache(cache);
                }
            } catch (Exception ignored) {
                // EPG is best-effort; UI shows placeholders without it
                try {
                    File cache = new File(app.getCacheDir(), "epg.json");
                    if (cache.exists()) readCache(cache);
                } catch (Exception ignored2) {}
                loaded = true;
            } finally {
                loading = false;
                if (done != null) done.onDone();
            }
        }).start();
    }

    private static boolean readCache(File cache) {
        try {
            String text = Store.readAll(new FileInputStream(cache));
            JSONObject root = new JSONObject(text);
            DATA.clear();
            JSONArray names = root.names();
            if (names == null) return false;
            for (int i = 0; i < names.length(); i++) {
                String k = names.getString(i);
                JSONArray arr = root.getJSONArray(k);
                List<Prog> list = new ArrayList<>();
                for (int j = 0; j < arr.length(); j++) {
                    JSONArray p = arr.getJSONArray(j);
                    list.add(new Prog(p.getLong(0), p.getLong(1), p.getString(2)));
                }
                DATA.put(k, list);
            }
            return !DATA.isEmpty();
        } catch (Exception e) { return false; }
    }

    private static void writeCache(File cache) {
        try {
            JSONObject root = new JSONObject();
            for (Map.Entry<String, List<Prog>> e : DATA.entrySet()) {
                JSONArray arr = new JSONArray();
                for (Prog p : e.getValue()) {
                    JSONArray a = new JSONArray();
                    a.put(p.start); a.put(p.stop); a.put(p.title);
                    arr.put(a);
                }
                root.put(e.getKey(), arr);
            }
            FileOutputStream fos = new FileOutputStream(cache);
            fos.write(root.toString().getBytes("UTF-8"));
            fos.close();
        } catch (Exception ignored) {}
    }

    private static long parseTime(String s) {
        // XMLTV: 20261226000000 +0000
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyyMMddHHmmss Z", Locale.US);
            return f.parse(s.trim()).getTime();
        } catch (Exception e) {
            try {
                SimpleDateFormat f = new SimpleDateFormat("yyyyMMddHHmmss", Locale.US);
                f.setTimeZone(TimeZone.getTimeZone("Asia/Shanghai"));
                return f.parse(s.trim().substring(0, 14)).getTime();
            } catch (Exception e2) { return 0; }
        }
    }

    private static void fetchAndParse() throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(EPG_URL).openConnection();
        conn.setConnectTimeout(15000);
        conn.setReadTimeout(60000);
        conn.setRequestProperty("User-Agent", Store.UA_BROWSER);
        conn.setRequestProperty("Accept-Encoding", "gzip");
        conn.setInstanceFollowRedirects(true);
        InputStream in = conn.getInputStream();
        String enc = conn.getContentEncoding();
        if (enc != null && enc.toLowerCase().contains("gzip")) in = new GZIPInputStream(in);

        long now = System.currentTimeMillis();
        long from = now - 12 * 3600_000L, to = now + 36 * 3600_000L;
        Map<String, String> idToKey = new HashMap<>();
        Map<String, List<Prog>> data = new HashMap<>();

        XmlPullParser x = Xml.newPullParser();
        x.setInput(in, "UTF-8");
        String curChannelId = null, curDisplay = null;
        long curStart = 0, curStop = 0;
        String curProgChannel = null, curTitle = null;
        int ev;
        while ((ev = x.next()) != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                String tag = x.getName();
                if ("channel".equals(tag)) {
                    curChannelId = x.getAttributeValue(null, "id");
                    curDisplay = null;
                } else if ("display-name".equals(tag) && curChannelId != null) {
                    curDisplay = x.nextText();
                } else if ("programme".equals(tag)) {
                    curProgChannel = x.getAttributeValue(null, "channel");
                    curStart = parseTime(x.getAttributeValue(null, "start"));
                    curStop = parseTime(x.getAttributeValue(null, "stop"));
                    curTitle = null;
                } else if ("title".equals(tag) && curProgChannel != null) {
                    curTitle = x.nextText();
                }
            } else if (ev == XmlPullParser.END_TAG) {
                String tag = x.getName();
                if ("channel".equals(tag) && curChannelId != null && curDisplay != null) {
                    idToKey.put(curChannelId, key(curDisplay));
                    curChannelId = null;
                } else if ("programme".equals(tag) && curProgChannel != null) {
                    String k = idToKey.get(curProgChannel);
                    if (k != null && !k.isEmpty() && curTitle != null && !curTitle.isEmpty()
                            && curStop > from && curStart < to) {
                        List<Prog> list = data.get(k);
                        if (list == null) { list = new ArrayList<>(); data.put(k, list); }
                        list.add(new Prog(curStart, curStop, curTitle.trim()));
                    }
                    curProgChannel = null;
                }
            }
        }
        in.close();
        conn.disconnect();
        for (List<Prog> l : data.values()) {
            Collections.sort(l, (a, b) -> Long.compare(a.start, b.start));
        }
        DATA.clear();
        DATA.putAll(data);
    }
}
