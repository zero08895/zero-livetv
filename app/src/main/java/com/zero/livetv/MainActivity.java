package com.zero.livetv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.SurfaceView;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.BaseAdapter;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.GridView;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/** v2.0: bottom-nav 点播 / 直播 / 记录 / 设置， light warm theme (CatTV-style structure). */
public class MainActivity extends Activity {
    private boolean dark;
    private List<Store.Item> all = new ArrayList<>();
    private List<Store.Item> live = new ArrayList<>();
    private List<Store.Item> vod = new ArrayList<>();
    private HashSet<String> favs = new HashSet<>();
    private ExoPlayer player;
    private Store.Item current;
    private String liveCat = "央视", vodCat = "全部", query = "";
    private int page = 1; // 0 vod 1 live 2 record 3 settings

    private LinearLayout[] pages = new LinearLayout[4];
    private TextView[] navBtns = new TextView[4];
    private GridView vodGrid; private BaseAdapter vodAdapter;
    private List<Store.Item> vodShown = new ArrayList<>();
    private LinearLayout vodChips, liveChips, vodEmpty;
    private ListView liveList; private BaseAdapter liveAdapter;
    private List<Store.Item> liveShown = new ArrayList<>();
    private TextView nowTitle, nowSub, statusText;
    private LinearLayout recordBox;

    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        dark = Ui.dark(this);
        favs = Store.favorites(this);
        reloadData();

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.pageBg(dark));

        FrameLayout body = new FrameLayout(this);
        pages[0] = buildVodPage();
        pages[1] = buildLivePage();
        pages[2] = buildRecordPage();
        pages[3] = buildSettingsPage();
        for (LinearLayout p : pages) body.addView(p, new FrameLayout.LayoutParams(-1, -1));
        root.addView(body, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(buildNav());
        setContentView(root);
        showPage(1);

        Epg.loadAsync(this, () -> runOnUiThread(() -> {
            if (liveAdapter != null) liveAdapter.notifyDataSetChanged();
            updateNowInfo();
        }));
        refreshSourcesAsync();
        // autoplay last watched or first CCTV
        Store.Item first = pickInitial();
        if (first != null) playLive(first);
    }

    private void reloadData() {
        all = Store.merged(this);
        live.clear(); vod.clear();
        for (Store.Item it : all) (it.vod ? vod : live).add(it);
    }

    private Store.Item pickInitial() {
        List<String> h = Store.history(this);
        for (String u : h) for (Store.Item it : live) if (it.url.equals(u)) return it;
        for (Store.Item it : live) if ("央视".equals(it.group)) return it;
        return live.isEmpty() ? null : live.get(0);
    }

    private void refreshSourcesAsync() {
        new Thread(() -> {
            boolean changed = false;
            for (Store.Source s : Store.sources(this)) {
                try {
                    List<Store.Item> items = Store.fetchSource(s);
                    Store.cacheReplaceSource(this, s.id, items);
                    changed = true;
                } catch (Exception ignored) {}
            }
            if (changed) runOnUiThread(() -> {
                reloadData(); buildChips(); refreshVod(); refreshLive(); buildRecord();
            });
        }).start();
    }

    // ---------- common widgets ----------
    private TextView tv(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }
    private LinearLayout header(String title, String sub) {
        LinearLayout h = new LinearLayout(this);
        h.setOrientation(LinearLayout.VERTICAL);
        h.setBackground(Ui.headerBg());
        h.setPadding(dp(18), dp(20), dp(18), dp(16));
        h.addView(tv(title, 26, Color.WHITE, true));
        TextView s = tv(sub, 13, Color.parseColor("#ffe9e0"), false);
        s.setPadding(0, dp(3), 0, 0); h.addView(s);
        return h;
    }
    private TextView chip(String label, boolean sel) {
        TextView c = tv((sel ? "✓ " : "") + label, 14, sel ? Color.WHITE : Ui.text(dark), sel);
        c.setPadding(dp(14), dp(7), dp(14), dp(7));
        c.setBackground(Ui.pill(sel ? Ui.accent() : Ui.chipBg(dark)));
        c.setElevation(3f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.setMargins(dp(4), dp(6), dp(4), dp(6));
        c.setLayoutParams(lp);
        return c;
    }
    private HorizontalScrollView chipScroll(LinearLayout row) {
        HorizontalScrollView sv = new HorizontalScrollView(this);
        sv.setHorizontalScrollBarEnabled(false);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(8), 0, dp(8), 0);
        sv.addView(row);
        return sv;
    }

    // ---------- bottom nav ----------
    private LinearLayout buildNav() {
        LinearLayout nav = new LinearLayout(this);
        nav.setOrientation(LinearLayout.HORIZONTAL);
        nav.setBackgroundColor(Ui.card(dark));
        nav.setElevation(dp(8));
        nav.setPadding(0, dp(4), 0, dp(4));
        String[] labels = {"🎬\n点播", "📺\n直播", "🕘\n记录", "⚙️\n设置"};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            TextView b = tv(labels[i], 13, Ui.sub(dark), false);
            b.setGravity(Gravity.CENTER);
            b.setPadding(0, dp(6), 0, dp(6));
            b.setOnClickListener(v -> showPage(idx));
            navBtns[i] = b;
            nav.addView(b, new LinearLayout.LayoutParams(0, -2, 1));
        }
        return nav;
    }
    private void showPage(int idx) {
        page = idx;
        for (int i = 0; i < 4; i++) {
            pages[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
            navBtns[i].setTextColor(i == idx ? Ui.accent() : Ui.sub(dark));
            navBtns[i].setTypeface(i == idx ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        }
        if (idx == 2) buildRecord();
        if (idx == 0) refreshVod();
    }

    // ---------- VOD page ----------
    private LinearLayout buildVodPage() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.addView(header("点播", "电影 · 电视剧 · 综艺 · 动漫"));
        EditText search = new EditText(this);
        search.setHint("🔍 搜索影片 / 频道");
        search.setTextSize(15); search.setTextColor(Ui.text(dark));
        search.setHintTextColor(Ui.sub(dark));
        search.setBackground(Ui.pill(Ui.card(dark)));
        search.setPadding(dp(16), dp(10), dp(16), dp(10));
        search.setSingleLine(true);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.setMargins(dp(14), dp(10), dp(14), dp(2));
        search.setLayoutParams(slp); search.setElevation(4f);
        search.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {}
            public void onTextChanged(CharSequence s, int a, int b, int c) {
                query = s.toString().trim(); refreshVod();
            }
            public void afterTextChanged(Editable s) {}
        });
        p.addView(search);
        vodChips = new LinearLayout(this);
        p.addView(chipScroll(vodChips));

        vodEmpty = new LinearLayout(this);
        vodEmpty.setOrientation(LinearLayout.VERTICAL);
        vodEmpty.setGravity(Gravity.CENTER);
        vodEmpty.setPadding(dp(30), dp(40), dp(30), dp(30));
        TextView e1 = tv("🎬", 44, Ui.text(dark), false); e1.setGravity(Gravity.CENTER);
        TextView e2 = tv("还没有点播内容", 18, Ui.text(dark), true); e2.setGravity(Gravity.CENTER);
        TextView e3 = tv("添加你自己的点播源（M3U / JSON / Xtream），\n影片会以海报墙形式显示在这里", 14, Ui.sub(dark), false);
        e3.setGravity(Gravity.CENTER); e3.setPadding(0, dp(8), 0, dp(16));
        TextView btn = tv("＋ 添加点播源", 16, Color.WHITE, true);
        btn.setGravity(Gravity.CENTER);
        btn.setPadding(dp(22), dp(12), dp(22), dp(12));
        btn.setBackground(Ui.pill(Ui.accent()));
        btn.setOnClickListener(v -> openSources("vod"));
        vodEmpty.addView(e1); vodEmpty.addView(e2); vodEmpty.addView(e3); vodEmpty.addView(btn);
        p.addView(vodEmpty);

        vodGrid = new GridView(this);
        vodGrid.setNumColumns(3);
        vodGrid.setPadding(dp(10), dp(4), dp(10), dp(10));
        vodGrid.setHorizontalSpacing(dp(10)); vodGrid.setVerticalSpacing(dp(12));
        vodAdapter = new BaseAdapter() {
            public int getCount() { return vodShown.size(); }
            public Object getItem(int i) { return vodShown.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View cv, ViewGroup parent) { return posterCard(vodShown.get(i)); }
        };
        vodGrid.setAdapter(vodAdapter);
        vodGrid.setOnItemClickListener((a, v, pos, id) -> openDetail(vodShown.get(pos)));
        p.addView(vodGrid, new LinearLayout.LayoutParams(-1, 0, 1));
        buildChips(); refreshVod();
        return p;
    }

    private View posterCard(Store.Item it) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        Ui.cardStyle(card, dark, dp(14));
        card.setPadding(dp(6), dp(6), dp(6), dp(8));
        FrameLayout poster = new FrameLayout(this);
        poster.setBackground(Ui.posterPlaceholder(it.name));
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        TextView initial = tv(it.name.isEmpty() ? "影" : it.name.substring(0, 1), 30, Color.WHITE, true);
        initial.setGravity(Gravity.CENTER);
        poster.addView(initial, new FrameLayout.LayoutParams(-1, -1));
        if (it.logo != null && !it.logo.isEmpty()) LogoLoader.load(this, iv, it.logo);
        card.addView(poster, new LinearLayout.LayoutParams(-1, dp(140)));
        TextView name = tv(it.name, 14, Ui.text(dark), true);
        name.setMaxLines(2); name.setPadding(dp(2), dp(6), dp(2), 0);
        card.addView(name);
        card.addView(tv(it.group, 12, Ui.sub(dark), false));
        return card;
    }

    private void refreshVod() {
        vodShown.clear();
        for (Store.Item it : vod) {
            if (!"全部".equals(vodCat) && !vodCat.equals(it.group)) continue;
            if (!query.isEmpty() && !it.name.contains(query)) continue;
            vodShown.add(it);
        }
        if (vodAdapter != null) vodAdapter.notifyDataSetChanged();
        if (vodEmpty != null) vodEmpty.setVisibility(vod.isEmpty() ? View.VISIBLE : View.GONE);
        if (vodGrid != null) vodGrid.setVisibility(vod.isEmpty() ? View.GONE : View.VISIBLE);
    }

    // ---------- Live page ----------
    private LinearLayout buildLivePage() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        FrameLayout playerBox = new FrameLayout(this);
        playerBox.setBackgroundColor(Color.BLACK);
        SurfaceView surface = new SurfaceView(this);
        playerBox.addView(surface, new FrameLayout.LayoutParams(-1, -1));
        statusText = tv("正在加载…", 14, Color.WHITE, false);
        statusText.setGravity(Gravity.CENTER);
        playerBox.addView(statusText, new FrameLayout.LayoutParams(-1, -1));
        TextView fs = tv("⛶ 全屏", 13, Color.WHITE, true);
        fs.setBackground(Ui.pill(Color.parseColor("#66000000")));
        fs.setPadding(dp(10), dp(4), dp(10), dp(4));
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM | Gravity.END);
        flp.setMargins(0, 0, dp(10), dp(10));
        playerBox.addView(fs, flp);
        playerBox.setOnClickListener(v -> openFullscreen());
        int w = getResources().getDisplayMetrics().widthPixels;
        p.addView(playerBox, new LinearLayout.LayoutParams(-1, w * 9 / 16));

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.HORIZONTAL);
        info.setGravity(Gravity.CENTER_VERTICAL);
        Ui.cardStyle(info, dark, dp(16));
        info.setPadding(dp(14), dp(10), dp(14), dp(10));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
        ilp.setMargins(dp(12), dp(10), dp(12), dp(4));
        info.setLayoutParams(ilp);
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        nowTitle = tv("直播电视", 19, Ui.text(dark), true);
        nowSub = tv("", 13, Ui.sub(dark), false);
        texts.addView(nowTitle); texts.addView(nowSub);
        info.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        TextView fav = tv("♡", 26, Ui.accent2(), false);
        fav.setPadding(dp(10), 0, dp(4), 0);
        fav.setOnClickListener(v -> {
            if (current == null) return;
            if (favs.contains(current.url)) favs.remove(current.url); else favs.add(current.url);
            Store.saveFavorites(this, favs);
            fav.setText(favs.contains(current.url) ? "♥" : "♡");
        });
        fav.setTag("favBtn");
        info.addView(fav);
        p.addView(info);
        this.favBtn = fav;

        liveChips = new LinearLayout(this);
        p.addView(chipScroll(liveChips));
        liveList = new ListView(this);
        liveList.setDivider(null); liveList.setPadding(dp(12), dp(2), dp(12), dp(10));
        liveAdapter = new BaseAdapter() {
            public int getCount() { return liveShown.size(); }
            public Object getItem(int i) { return liveShown.get(i); }
            public long getItemId(int i) { return i; }
            public View getView(int i, View cv, ViewGroup parent) { return channelRow(liveShown.get(i)); }
        };
        liveList.setAdapter(liveAdapter);
        liveList.setOnItemClickListener((a, v, pos, id) -> playLive(liveShown.get(pos)));
        p.addView(liveList, new LinearLayout.LayoutParams(-1, 0, 1));

        player = new ExoPlayer.Builder(this).build();
        player.setVideoSurfaceView(surface);
        player.addListener(new Player.Listener() {
            public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_READY) statusText.setVisibility(View.GONE);
                else if (state == Player.STATE_BUFFERING) {
                    statusText.setText("正在加载…"); statusText.setVisibility(View.VISIBLE);
                }
            }
            public void onPlayerError(PlaybackException e) {
                statusText.setText("这个频道播不了，换一个试试");
                statusText.setVisibility(View.VISIBLE);
            }
        });
        buildChips(); refreshLive();
        return p;
    }
    private TextView favBtn;

    private View channelRow(Store.Item it) {
        boolean playing = current != null && current.url.equals(it.url);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(Ui.rounded(playing ? Color.parseColor(dark ? "#4a2d52" : "#ffe3d3")
                : Ui.card(dark), dp(14)));
        row.setElevation(4f);
        row.setPadding(dp(12), dp(9), dp(12), dp(9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(4), 0, dp(4));
        row.setLayoutParams(lp);
        FrameLayout logoBox = new FrameLayout(this);
        logoBox.setBackground(Ui.posterPlaceholder(it.name));
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        logoBox.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        if (it.logo != null && !it.logo.isEmpty()) LogoLoader.load(this, iv, it.logo);
        row.addView(logoBox, new LinearLayout.LayoutParams(dp(54), dp(40)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(12), 0, 0, 0);
        texts.addView(tv(it.name, 16, Ui.text(dark), true));
        Epg.Prog prog = Epg.current(it.name);
        String sub = prog != null ? prog.title : it.group;
        texts.addView(tv(sub, 13, Ui.sub(dark), false));
        if (prog != null && prog.stop > prog.start) {
            ProgressBar bar = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
            long now = System.currentTimeMillis();
            bar.setMax(100);
            bar.setProgress((int) Math.max(0, Math.min(100,
                    (now - prog.start) * 100 / (prog.stop - prog.start))));
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, dp(4));
            blp.setMargins(0, dp(5), dp(8), 0);
            bar.setLayoutParams(blp);
            texts.addView(bar);
        }
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        if (playing) row.addView(tv("▂▄▆", 15, Ui.accent(), true));
        return row;
    }

    private void refreshLive() {
        liveShown.clear();
        for (Store.Item it : live) {
            if ("收藏".equals(liveCat)) { if (favs.contains(it.url)) liveShown.add(it); }
            else if ("全部".equals(liveCat) || liveCat.equals(it.group)) liveShown.add(it);
        }
        if (liveAdapter != null) liveAdapter.notifyDataSetChanged();
    }

    private void buildChips() {
        if (liveChips != null) {
            liveChips.removeAllViews();
            LinkedHashSet<String> cats = new LinkedHashSet<>();
            cats.add("全部");
            for (String c : new String[]{"央视","卫视","体育","电影","新闻","少儿","地方台","台湾","港澳"})
                cats.add(c);
            for (Store.Item it : live) cats.add(it.group);
            cats.add("收藏");
            for (String c : cats) {
                TextView chip = chip(c, c.equals(liveCat));
                chip.setOnClickListener(v -> { liveCat = c; buildChips(); refreshLive(); });
                liveChips.addView(chip);
            }
        }
        if (vodChips != null) {
            vodChips.removeAllViews();
            LinkedHashSet<String> cats = new LinkedHashSet<>();
            cats.add("全部");
            for (String c : new String[]{"电影","电视剧","综艺","动漫"}) cats.add(c);
            for (Store.Item it : vod) cats.add(it.group);
            for (String c : cats) {
                TextView chip = chip(c, c.equals(vodCat));
                chip.setOnClickListener(v -> { vodCat = c; buildChips(); refreshVod(); });
                vodChips.addView(chip);
            }
        }
    }

    private void playLive(Store.Item it) {
        current = it;
        Store.pushHistory(this, it.url);
        updateNowInfo();
        if (favBtn != null) favBtn.setText(favs.contains(it.url) ? "♥" : "♡");
        if (liveAdapter != null) liveAdapter.notifyDataSetChanged();
        if (player == null) return;
        statusText.setText("正在加载 " + it.name + "…");
        statusText.setVisibility(View.VISIBLE);
        DefaultHttpDataSource.Factory f = new DefaultHttpDataSource.Factory()
                .setUserAgent(it.userAgent != null && !it.userAgent.isEmpty() ? it.userAgent : Store.UA_BROWSER)
                .setAllowCrossProtocolRedirects(true)
                .setConnectTimeoutMs(15000).setReadTimeoutMs(30000);
        if (it.referrer != null && !it.referrer.isEmpty()) {
            java.util.Map<String, String> h = new java.util.HashMap<>();
            h.put("Referer", it.referrer);
            f.setDefaultRequestProperties(h);
        }
        MediaItem mi = MediaItem.fromUri(it.url);
        MediaSource src = it.url.toLowerCase().contains(".m3u8")
                ? new HlsMediaSource.Factory(f).createMediaSource(mi)
                : new ProgressiveMediaSource.Factory(f).createMediaSource(mi);
        player.setMediaSource(src);
        player.prepare();
        player.setPlayWhenReady(true);
    }

    private void updateNowInfo() {
        if (current == null || nowTitle == null) return;
        Epg.Prog prog = Epg.current(current.name);
        nowTitle.setText(current.name);
        if (prog != null) {
            SimpleDateFormat fmt = new SimpleDateFormat("HH:mm", Locale.CHINA);
            long remain = Math.max(0, (prog.stop - System.currentTimeMillis()) / 60000);
            nowSub.setText(prog.title + "  " + fmt.format(new Date(prog.start))
                    + "–" + fmt.format(new Date(prog.stop)) + "  还剩 " + remain + " 分钟");
        } else {
            nowSub.setText(current.group);
        }
    }

    private void openFullscreen() {
        if (current == null) return;
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("name", current.name); i.putExtra("url", current.url);
        i.putExtra("ua", current.userAgent == null ? "" : current.userAgent);
        i.putExtra("ref", current.referrer == null ? "" : current.referrer);
        if (player != null) player.setPlayWhenReady(false);
        startActivity(i);
    }
    private void openDetail(Store.Item it) {
        Intent i = new Intent(this, DetailActivity.class);
        i.putExtra("name", it.name); i.putExtra("url", it.url);
        i.putExtra("logo", it.logo == null ? "" : it.logo);
        i.putExtra("group", it.group);
        i.putExtra("ua", it.userAgent == null ? "" : it.userAgent);
        i.putExtra("ref", it.referrer == null ? "" : it.referrer);
        startActivity(i);
    }
    private void openSources(String auto) {
        Intent i = new Intent(this, SourcesActivity.class);
        if (auto != null) i.putExtra("auto", auto);
        startActivity(i);
    }

    // ---------- Record page ----------
    private LinearLayout buildRecordPage() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.addView(header("记录", "观看历史与收藏"));
        ScrollView sv = new ScrollView(this);
        recordBox = new LinearLayout(this);
        recordBox.setOrientation(LinearLayout.VERTICAL);
        recordBox.setPadding(dp(14), dp(12), dp(14), dp(16));
        sv.addView(recordBox);
        p.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        return p;
    }
    private void buildRecord() {
        if (recordBox == null) return;
        recordBox.removeAllViews();
        recordBox.addView(tv("🕘 观看历史", 18, Ui.text(dark), true));
        List<Store.Item> hist = new ArrayList<>();
        for (String u : Store.history(this))
            for (Store.Item it : all) if (it.url.equals(u)) { hist.add(it); break; }
        if (hist.isEmpty()) recordBox.addView(tv("还没有观看记录", 14, Ui.sub(dark), false));
        for (Store.Item it : hist) recordBox.addView(recordRow(it));
        TextView favTitle = tv("♥ 我的收藏", 18, Ui.text(dark), true);
        favTitle.setPadding(0, dp(18), 0, 0);
        recordBox.addView(favTitle);
        List<Store.Item> favItems = new ArrayList<>();
        for (Store.Item it : all) if (favs.contains(it.url)) favItems.add(it);
        if (favItems.isEmpty()) recordBox.addView(tv("还没有收藏，点频道旁的爱心收藏", 14, Ui.sub(dark), false));
        for (Store.Item it : favItems) recordBox.addView(recordRow(it));
    }
    private View recordRow(Store.Item it) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        Ui.cardStyle(row, dark, dp(14));
        row.setPadding(dp(12), dp(9), dp(12), dp(9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(4), 0, dp(4));
        row.setLayoutParams(lp);
        FrameLayout logoBox = new FrameLayout(this);
        logoBox.setBackground(Ui.posterPlaceholder(it.name));
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        logoBox.addView(iv, new FrameLayout.LayoutParams(-1, -1));
        if (it.logo != null && !it.logo.isEmpty()) LogoLoader.load(this, iv, it.logo);
        row.addView(logoBox, new LinearLayout.LayoutParams(it.vod ? dp(44) : dp(54), dp(52)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(12), 0, 0, 0);
        texts.addView(tv(it.name, 16, Ui.text(dark), true));
        texts.addView(tv((it.vod ? "点播 · " : "直播 · ") + it.group, 13, Ui.sub(dark), false));
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(tv("▶", 18, Ui.accent(), true));
        row.setOnClickListener(v -> {
            if (it.vod) openDetail(it);
            else { showPage(1); playLive(it); }
        });
        return row;
    }

    // ---------- Settings page ----------
    private LinearLayout buildSettingsPage() {
        LinearLayout p = new LinearLayout(this);
        p.setOrientation(LinearLayout.VERTICAL);
        p.addView(header("设置", "源管理与外观"));
        ScrollView sv = new ScrollView(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(14), dp(14), dp(14), dp(16));
        box.addView(settingRow("📺", "添加直播源", "M3U / txt / JSON / Xtream / 本地文件",
                v -> openSources("live")));
        box.addView(settingRow("🎬", "添加点播源", "M3U / txt / JSON / Xtream / 本地文件",
                v -> openSources("vod")));
        box.addView(settingRow("🗂️", "我的源管理", "查看、重新导入或删除已添加的源",
                v -> openSources(null)));
        box.addView(settingRow(dark ? "☀️" : "🌙", dark ? "切换浅色主题" : "切换深色主题",
                "当前：" + (dark ? "深色" : "浅色暖色"), v -> {
                    Ui.setDark(this, !dark); recreate();
                }));
        box.addView(settingRow("ℹ️", "关于直播电视", "v2.0 · 内置 106 个公开频道 · 点播/直播/记录/设置",
                v -> Toast.makeText(this, "直播电视 v2.0", Toast.LENGTH_SHORT).show()));
        sv.addView(box);
        p.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1));
        return p;
    }
    private View settingRow(String icon, String title, String sub, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        Ui.cardStyle(row, dark, dp(16));
        row.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, dp(5), 0, dp(5));
        row.setLayoutParams(lp);
        row.addView(tv(icon, 22, Ui.text(dark), false));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(14), 0, 0, 0);
        texts.addView(tv(title, 17, Ui.text(dark), true));
        texts.addView(tv(sub, 13, Ui.sub(dark), false));
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(tv("›", 22, Ui.sub(dark), false));
        row.setOnClickListener(click);
        return row;
    }

    @Override protected void onResume() {
        super.onResume();
        favs = Store.favorites(this);
        reloadData(); buildChips(); refreshVod(); refreshLive();
        if (player != null && page == 1) player.setPlayWhenReady(true);
    }
    @Override protected void onPause() {
        super.onPause();
        if (player != null) player.setPlayWhenReady(false);
    }
    @Override protected void onDestroy() {
        if (player != null) { player.release(); player = null; }
        super.onDestroy();
    }
}
