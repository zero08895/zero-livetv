package com.zero.livetv;

import android.content.Context;
import android.content.SharedPreferences;
import org.json.JSONArray;
import org.json.JSONObject;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

public class Store {
    public static final String UA_BROWSER =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/144.0.0.0 Safari/537.36";

    public static class Item {
        public String name, group, url, logo, userAgent, referrer, srcId, tvgId;
        public boolean vod;
        public Item(String n, String g, String u, String l, boolean v) {
            name = n; group = (g == null || g.isEmpty()) ? "其他" : g; url = u; logo = l; vod = v;
            userAgent = ""; referrer = ""; srcId = ""; tvgId = "";
        }
    }
    public static class Source {
        public String id, kind, type, name, url, server, user, pass, content;
        // kind: live|vod ; type: m3u|xtream|file
        public JSONObject toJson() throws Exception {
            JSONObject o = new JSONObject();
            o.put("id", id); o.put("kind", kind); o.put("type", type); o.put("name", name);
            o.put("url", url == null ? "" : url); o.put("server", server == null ? "" : server);
            o.put("user", user == null ? "" : user); o.put("pass", pass == null ? "" : pass);
            o.put("content", content == null ? "" : content);
            return o;
        }
        public static Source fromJson(JSONObject o) {
            Source s = new Source();
            s.id = o.optString("id"); s.kind = o.optString("kind"); s.type = o.optString("type");
            s.name = o.optString("name"); s.url = o.optString("url"); s.server = o.optString("server");
            s.user = o.optString("user"); s.pass = o.optString("pass"); s.content = o.optString("content");
            return s;
        }
        public String describe() {
            String k = "vod".equals(kind) ? "点播源" : "直播源";
            String t = "xtream".equals(type) ? "Xtream" : ("file".equals(type) ? "本地文件" : "M3U");
            String addr = "xtream".equals(type) ? server : ("file".equals(type) ? name : url);
            String nm = (name == null || name.isEmpty() || "Xtream".equals(name)) ? "" : " · " + name;
            return k + " · " + t + nm + "\n" + addr + "\n（点一下重新导入，长按删除）";
        }
    }

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences("livetv", Context.MODE_PRIVATE);
    }

    public static List<Source> sources(Context c) {
        List<Source> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("sources", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(Source.fromJson(a.getJSONObject(i)));
        } catch (Exception ignored) {}
        return out;
    }
    public static boolean saveSources(Context c, List<Source> list) {
        try {
            JSONArray a = new JSONArray();
            for (Source s : list) a.put(s.toJson());
            return prefs(c).edit().putString("sources", a.toString()).commit();
        } catch (Exception e) { return false; }
    }
    public static HashSet<String> favorites(Context c) {
        return new HashSet<>(prefs(c).getStringSet("favs", new HashSet<String>()));
    }
    public static void saveFavorites(Context c, HashSet<String> favs) {
        prefs(c).edit().putStringSet("favs", favs).apply();
    }

    /** Clean a user-pasted URL: trim, strip quotes/brackets/spaces, add scheme if missing. */
    public static String normalizeUrl(String raw) {
        if (raw == null) return "";
        String u = raw.trim();
        // strip wrapping quotes / angle brackets from copied text
        while (u.length() > 1 && ((u.startsWith("\"") && u.endsWith("\""))
                || (u.startsWith("'") && u.endsWith("'"))
                || (u.startsWith("<") && u.endsWith(">")))) {
            u = u.substring(1, u.length() - 1).trim();
        }
        u = u.replaceAll("\\s+", "");
        if (u.startsWith("//")) u = "https:" + u;
        if (!u.matches("(?i)^[a-z][a-z0-9+.-]*://.*")) {
            // no scheme: assume https (most playlists), fetch() will fall back to http on failure
            u = "https://" + u;
        }
        return u;
    }

    private static final Pattern GROUP = Pattern.compile("group-title=\"([^\"]*)\"");
    private static final Pattern TVGID = Pattern.compile("tvg-id=\"([^\"]*)\"");
    private static final Pattern LOGO = Pattern.compile("tvg-logo=\"([^\"]*)\"");
    private static final Pattern UA = Pattern.compile("http-user-agent=\"([^\"]*)\"");
    private static final Pattern REF = Pattern.compile("http-referrer=\"([^\"]*)\"");
    private static final Pattern SCHEME = Pattern.compile("(?i)^[a-z][a-z0-9+.-]*://\\S+$");

    private static String extinfName(String line) {
        boolean inQuote = false;
        for (int i = 0; i < line.length(); i++) {
            char ch = line.charAt(i);
            if (ch == '"') inQuote = !inQuote;
            else if (ch == ',' && !inQuote) return line.substring(i + 1).trim();
        }
        return "未命名";
    }

    /** Parse standard M3U and the common Chinese txt format (分组,#genre# / 名称,地址). */
    public static List<Item> parseM3u(String text, boolean vod, String defaultGroup) {
        List<Item> out = new ArrayList<>();
        if (text == null) return out;
        if (text.startsWith("\uFEFF")) text = text.substring(1);
        String name = null, group = defaultGroup, logo = "", ua = "", ref = "", tvg = "";
        String txtGroup = defaultGroup;
        for (String raw : text.split("\n")) {
            String line = raw.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("#EXTINF")) {
                name = extinfName(line);
                Matcher m = GROUP.matcher(line);
                group = m.find() && !m.group(1).isEmpty() ? m.group(1) : defaultGroup;
                Matcher tm = TVGID.matcher(line);
                tvg = tm.find() ? tm.group(1) : "";
                Matcher lm = LOGO.matcher(line);
                logo = lm.find() ? lm.group(1) : "";
                Matcher um = UA.matcher(line);
                ua = um.find() ? um.group(1) : "";
                Matcher rm = REF.matcher(line);
                ref = rm.find() ? rm.group(1) : "";
            } else if (line.startsWith("#EXTVLCOPT:")) {
                String opt = line.substring("#EXTVLCOPT:".length()).trim();
                if (opt.startsWith("http-user-agent=")) ua = opt.substring("http-user-agent=".length()).trim();
                else if (opt.startsWith("http-referrer=")) ref = opt.substring("http-referrer=".length()).trim();
                else if (opt.startsWith("http-referer=")) ref = opt.substring("http-referer=".length()).trim();
            } else if (line.startsWith("#")) {
                continue;
            } else if (SCHEME.matcher(line).matches()) {
                Item it = new Item(name == null ? line : name,
                        name == null ? txtGroup : group, line, logo, vod);
                it.userAgent = ua; it.referrer = ref; it.tvgId = tvg;
                out.add(it);
                name = null; group = defaultGroup; logo = ""; ua = ""; ref = ""; tvg = "";
            } else {
                // txt format: 名称,地址  or  分组名,#genre#
                int comma = line.indexOf(',');
                if (comma > 0) {
                    String left = line.substring(0, comma).trim();
                    String right = line.substring(comma + 1).trim();
                    if (right.equalsIgnoreCase("#genre#")) {
                        txtGroup = left.isEmpty() ? defaultGroup : left;
                    } else if (SCHEME.matcher(right).matches()) {
                        out.add(new Item(left, txtGroup, right, "", vod));
                    }
                }
            }
        }
        return out;
    }

    public static List<Item> builtin(Context c) {
        try {
            InputStream in = c.getAssets().open("channels.m3u");
            return parseM3u(readAll(in), false, "其他");
        } catch (Exception e) { return new ArrayList<>(); }
    }

    public static String decodeBytes(byte[] bytes) {
        try {
            CharsetDecoder d = Charset.forName("UTF-8").newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            return d.decode(ByteBuffer.wrap(bytes)).toString();
        } catch (Exception e) {
            try { return new String(bytes, "GB18030"); }
            catch (Exception e2) { return new String(bytes); }
        }
    }

    public static String readAll(InputStream in) throws Exception {
        return decodeBytes(readBytes(in, 20 * 1024 * 1024));
    }

    public static byte[] readBytes(InputStream in, int maxBytes) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n, total = 0;
        while ((n = in.read(buf)) != -1) {
            total += n;
            if (total > maxBytes) throw new IOException("内容太大（超过 " + (maxBytes / 1048576) + "MB）");
            bos.write(buf, 0, n);
        }
        in.close();
        return bos.toByteArray();
    }

    /** Fetch URL text: browser UA, gzip, manual redirects incl. http<->https, HTTP status errors. */
    public static boolean isLocal(String url) {
        String u = url == null ? "" : url.toLowerCase();
        return u.contains("://127.0.0.1") || u.contains("://localhost") || u.contains("://[::1]");
    }

    public static String fetch(String urlStr) throws Exception {
        String url = normalizeUrl(urlStr);
        if (isLocal(url)) {
            // local service (e.g. another app serving 127.0.0.1:8768): fail fast,
            // retry once, explain clearly instead of hanging
            Exception last = null;
            for (int attempt = 0; attempt < 2; attempt++) {
                try { return fetchOnce(url); }
                catch (Exception e) {
                    last = e;
                    try { Thread.sleep(600); } catch (Exception ignored) {}
                }
            }
            throw new IOException("连不上本机服务（" + url + "）。这是手机本机地址，需要提供这个源的 App 正在运行并开启服务；"
                    + "请先打开那个 App、确认它没被系统杀后台，再回来重新导入。"
                    + (last == null ? "" : "（" + last.getMessage() + "）"));
        }
        try {
            return fetchOnce(url);
        } catch (Exception e) {
            // user typed bare host -> we guessed https; retry http before giving up
            if (url.startsWith("https://") && !urlStr.trim().toLowerCase().startsWith("https://")) {
                return fetchOnce("http://" + url.substring("https://".length()));
            }
            throw e;
        }
    }

    private static String fetchOnce(String url) throws Exception {
        String current = url;
        for (int hop = 0; hop <= 8; hop++) {
            HttpURLConnection conn = (HttpURLConnection) new URL(current).openConnection();
            boolean local = isLocal(current);
            conn.setConnectTimeout(local ? 3000 : 15000);
            conn.setReadTimeout(local ? 8000 : 30000);
            conn.setInstanceFollowRedirects(false); // manual: HttpURLConnection won't cross http<->https
            conn.setRequestProperty("User-Agent", UA_BROWSER);
            conn.setRequestProperty("Accept", "*/*");
            conn.setRequestProperty("Accept-Encoding", "gzip");
            int code;
            try {
                code = conn.getResponseCode();
            } catch (UnknownHostException e) {
                throw new IOException("找不到这个网址（域名解析失败），检查链接有没有抄错");
            }
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = conn.getHeaderField("Location");
                conn.disconnect();
                if (loc == null || loc.isEmpty()) throw new IOException("服务器重定向但没给新地址（HTTP " + code + "）");
                current = new URL(new URL(current), loc).toString();
                continue;
            }
            if (code == -1) {
                conn.disconnect();
                throw new IOException("服务器没有响应，检查网络或链接是否正确");
            }
            if (code < 200 || code >= 300) {
                conn.disconnect();
                String hint = code == 403 ? "（可能有地区限制或需要 VPN）"
                        : code == 404 ? "（链接不存在或已失效）" : "";
                throw new IOException("服务器返回 HTTP " + code + hint);
            }
            InputStream in = conn.getInputStream();
            String enc = conn.getContentEncoding();
            if (enc != null && enc.toLowerCase().contains("gzip")) in = new GZIPInputStream(in);
            try {
                return decodeBytes(readBytes(in, 20 * 1024 * 1024));
            } finally {
                conn.disconnect();
            }
        }
        throw new IOException("重定向次数太多，链接可能有问题");
    }

    private static String trimSlash(String s) {
        if (s == null) return "";
        s = normalizeUrl(s);
        // user may paste full api path; keep only scheme://host[:port]
        try {
            URL u = new URL(s);
            String base = u.getProtocol() + "://" + u.getHost()
                    + (u.getPort() > 0 ? ":" + u.getPort() : "");
            String path = u.getPath() == null ? "" : u.getPath();
            if (path.endsWith("/player_api.php") || path.endsWith("/get.php")) {
                path = path.substring(0, path.lastIndexOf('/'));
            }
            while (path.endsWith("/")) path = path.substring(0, path.length() - 1);
            return base + path;
        } catch (Exception e) {
            while (s.endsWith("/")) s = s.substring(0, s.length() - 1);
            return s;
        }
    }

    private static List<Item> parseChecked(String text, boolean vod, String defaultGroup, String srcId) throws Exception {
        String t = text == null ? "" : text.trim();
        if (t.startsWith("{") || t.startsWith("[")) {
            return parseJson(t, vod, defaultGroup, srcId);
        }
        if (t.toLowerCase().startsWith("<!doctype") || t.toLowerCase().startsWith("<html")) {
            throw new IOException("这个链接打开是网页，不是播放列表。检查是不是抄成了网页地址");
        }
        List<Item> items = parseM3u(text, vod, defaultGroup);
        if (items.isEmpty()) {
            throw new IOException("链接能打开，但里面没解析到频道。确认它是 .m3u/.m3u8/.txt 播放列表");
        }
        for (Item it : items) it.srcId = srcId == null ? "" : srcId;
        return items;
    }

    /** Fetch one user source into items. Throws with a user-readable reason on failure. */
    public static List<Item> fetchSource(Source s) throws Exception {
        boolean vod = "vod".equals(s.kind);
        if ("file".equals(s.type)) {
            return parseChecked(s.content, vod, vod ? "点播" : "我的频道", s.id);
        }
        if ("m3u".equals(s.type)) {
            return parseChecked(fetch(s.url), vod, vod ? "点播" : "我的频道", s.id);
        }
        // Xtream
        String base = trimSlash(s.server);
        String u = URLEncoder.encode(s.user == null ? "" : s.user.trim(), "UTF-8");
        String p = URLEncoder.encode(s.pass == null ? "" : s.pass.trim(), "UTF-8");
        if (!vod) {
            String url = base + "/get.php?username=" + u + "&password=" + p + "&type=m3u_plus&output=ts";
            return parseChecked(fetch(url), false, "我的频道", s.id);
        } else {
            String api = base + "/player_api.php?username=" + u + "&password=" + p + "&action=get_vod_streams";
            String body = fetch(api).trim();
            if (!body.startsWith("[")) {
                throw new IOException("Xtream 点播接口没返回片单，检查服务器/用户名/密码");
            }
            JSONArray arr = new JSONArray(body);
            List<Item> out = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.getJSONObject(i);
                String ext = o.optString("container_extension", "mp4");
                String url = base + "/movie/" + s.user.trim() + "/" + s.pass.trim() + "/"
                        + o.optString("stream_id") + "." + ext;
                Item it = new Item(o.optString("name", "未命名"), "点播", url,
                        o.optString("stream_icon", ""), true);
                it.srcId = s.id == null ? "" : s.id;
                out.add(it);
            }
            if (out.isEmpty()) throw new IOException("Xtream 账号下没有点播内容");
            return out;
        }
    }


    /**
     * JSON playlists + TVBox-style configs, parsed generically and safely:
     * - generic arrays/objects of {name,url,group,logo}
     * - lives[] entries (name+url): url is an M3U playlist, fetched and merged as live channels
     * - sites[] entries with an http(s) api: added as VOD entries
     * Any spider/jar fields are ignored entirely; executable code is never downloaded or run.
     */
    public static List<Item> parseJson(String text, boolean vod, String defaultGroup, String srcId) throws Exception {
        List<Item> out = new ArrayList<>();
        Object root;
        try {
            root = text.trim().startsWith("[") ? new JSONArray(text) : new JSONObject(text);
        } catch (Exception e) {
            throw new IOException("JSON 解析失败，检查链接内容是不是完整的 JSON");
        }
        if (root instanceof JSONArray) {
            addJsonArray((JSONArray) root, vod, defaultGroup, srcId, out);
        } else {
            JSONObject o = (JSONObject) root;
            // TVBox lives[]: each entry points to an M3U playlist
            JSONArray lives = o.optJSONArray("lives");
            if (lives != null) {
                for (int i = 0; i < lives.length(); i++) {
                    JSONObject l = lives.optJSONObject(i);
                    if (l == null) continue;
                    String url = firstNonEmpty(l, "url", "api", "playUrl");
                    String name = firstNonEmpty(l, "name", "title");
                    if (url.isEmpty()) continue;
                    if (url.toLowerCase().contains(".m3u") || url.toLowerCase().contains(".txt")
                            || url.toLowerCase().contains("type=m3u")) {
                        try {
                            List<Item> chans = parseChecked(fetch(url), false,
                                    name.isEmpty() ? "我的频道" : name, srcId);
                            out.addAll(chans);
                        } catch (Exception ignored) {
                            // one dead playlist inside config shouldn't kill the rest
                        }
                    } else {
                        Item it = new Item(name.isEmpty() ? "直播" : name, "我的频道", url, "", false);
                        it.srcId = srcId == null ? "" : srcId;
                        out.add(it);
                    }
                }
            }
            // TVBox sites[]: only entries with a real http(s) API become VOD entries.
            // csp_* spider APIs and jar references are ignored (never downloaded/run).
            JSONArray sites = o.optJSONArray("sites");
            if (sites != null) {
                for (int i = 0; i < sites.length(); i++) {
                    JSONObject site = sites.optJSONObject(i);
                    if (site == null) continue;
                    String api = site.optString("api", "").trim();
                    if (!api.toLowerCase().startsWith("http")) continue;
                    String name = firstNonEmpty(site, "name", "title", "key");
                    Item it = new Item(name.isEmpty() ? "点播站" : name, "点播", api, "", true);
                    it.srcId = srcId == null ? "" : srcId;
                    out.add(it);
                }
            }
            for (String key : new String[]{"channels", "items", "data", "list", "playlist", "result"}) {
                JSONArray arr = o.optJSONArray(key);
                if (arr != null) addJsonArray(arr, vod, defaultGroup, srcId, out);
            }
            // single object that is itself one channel
            if (out.isEmpty()) {
                String url = firstNonEmpty(o, "url", "playUrl", "play_url", "stream");
                if (!url.isEmpty()) {
                    Item it = new Item(firstNonEmpty(o, "name", "title"), defaultGroup, url,
                            firstNonEmpty(o, "logo", "pic", "icon"), vod);
                    it.srcId = srcId == null ? "" : srcId;
                    out.add(it);
                }
            }
        }
        if (out.isEmpty()) {
            throw new IOException("JSON 里没找到能导入的频道（需要 lives/sites 或 name+url 列表；"
                    + "纯 spider/jar 配置没有可直接播放的地址，已忽略其中的程序代码）");
        }
        return out;
    }

    private static String firstNonEmpty(JSONObject o, String... keys) {
        for (String k : keys) {
            String v = o.optString(k, "").trim();
            if (!v.isEmpty()) return v;
        }
        return "";
    }

    private static void addJsonArray(JSONArray arr, boolean vod, String defaultGroup,
                                     String srcId, List<Item> out) {
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String url = firstNonEmpty(o, "url", "playUrl", "play_url", "stream", "api");
            if (url.isEmpty() || !url.toLowerCase().startsWith("http")) continue;
            String name = firstNonEmpty(o, "name", "title", "channel");
            String group = firstNonEmpty(o, "group", "category", "group-title", "type");
            Item it = new Item(name.isEmpty() ? url : name,
                    group.isEmpty() ? defaultGroup : group, url,
                    firstNonEmpty(o, "logo", "pic", "icon", "tvg-logo"), vod);
            it.srcId = srcId == null ? "" : srcId;
            out.add(it);
        }
    }

    /** Cache fetched imported items so the merged list shows instantly. */
    public static void cacheItems(Context c, List<Item> items) {
        try {
            JSONArray a = new JSONArray();
            for (Item it : items) {
                JSONObject o = new JSONObject();
                o.put("name", it.name); o.put("group", it.group); o.put("url", it.url);
                o.put("logo", it.logo); o.put("vod", it.vod); o.put("ua", it.userAgent);
                o.put("ref", it.referrer); o.put("src", it.srcId == null ? "" : it.srcId);
                a.put(o);
            }
            prefs(c).edit().putString("cached_items", a.toString()).commit();
        } catch (Exception ignored) {}
    }
    public static List<Item> cachedItems(Context c) {
        List<Item> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs(c).getString("cached_items", "[]"));
            for (int i = 0; i < a.length(); i++) {
                JSONObject o = a.getJSONObject(i);
                Item it = new Item(o.optString("name"), o.optString("group"), o.optString("url"),
                        o.optString("logo"), o.optBoolean("vod"));
                it.userAgent = o.optString("ua"); it.referrer = o.optString("ref");
                it.srcId = o.optString("src");
                out.add(it);
            }
        } catch (Exception ignored) {}
        return out;
    }

    /** Replace cached items of one source with freshly fetched ones, keep other sources. */
    public static void cacheReplaceSource(Context c, String srcId, List<Item> fresh) {
        List<Item> kept = new ArrayList<>();
        for (Item it : cachedItems(c)) if (!srcId.equals(it.srcId)) kept.add(it);
        kept.addAll(fresh);
        cacheItems(c, kept);
    }
    public static void cacheRemoveSource(Context c, String srcId) {
        List<Item> kept = new ArrayList<>();
        for (Item it : cachedItems(c)) if (!srcId.equals(it.srcId)) kept.add(it);
        cacheItems(c, kept);
    }

    public static java.util.List<String> history(Context c) {
        java.util.List<String> out = new ArrayList<>();
        String h = prefs(c).getString("history", "");
        if (!h.isEmpty()) for (String u : h.split("\n")) if (!u.isEmpty()) out.add(u);
        return out;
    }
    public static void pushHistory(Context c, String url) {
        java.util.List<String> h = history(c);
        h.remove(url); h.add(0, url);
        while (h.size() > 50) h.remove(h.size() - 1);
        StringBuilder sb = new StringBuilder();
        for (String u : h) sb.append(u).append("\n");
        prefs(c).edit().putString("history", sb.toString()).apply();
    }

    /** Unified merged list: built-in + imported, deduped by stream URL. */
    public static List<Item> merged(Context c) {
        List<Item> out = new ArrayList<>();
        HashSet<String> seen = new HashSet<>();
        for (Item it : builtin(c)) if (seen.add(it.url)) out.add(it);
        for (Item it : cachedItems(c)) if (seen.add(it.url)) out.add(it);
        return out;
    }
}
