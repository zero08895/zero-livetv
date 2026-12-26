package com.zero.livetv;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/** VOD detail page: poster/backdrop, info, play, episode/source list. */
public class DetailActivity extends Activity {
    private boolean dark;
    private String name, url, logo, group, ua, ref;
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density + 0.5f); }
    private TextView tv(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        dark = Ui.dark(this);
        name = getIntent().getStringExtra("name");
        url = getIntent().getStringExtra("url");
        logo = getIntent().getStringExtra("logo");
        group = getIntent().getStringExtra("group");
        ua = getIntent().getStringExtra("ua");
        ref = getIntent().getStringExtra("ref");
        if (name == null) name = "影片";
        if (group == null) group = "点播";

        ScrollView sv = new ScrollView(this);
        sv.setBackground(Ui.pageBg(dark));
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        // backdrop
        FrameLayout backdrop = new FrameLayout(this);
        backdrop.setBackground(Ui.headerBg());
        ImageView bg = new ImageView(this);
        bg.setScaleType(ImageView.ScaleType.CENTER_CROP);
        bg.setAlpha(0.55f);
        backdrop.addView(bg, new FrameLayout.LayoutParams(-1, -1));
        if (logo != null && !logo.isEmpty()) LogoLoader.load(this, bg, logo);
        TextView back = tv("‹ 返回", 16, Color.WHITE, true);
        back.setPadding(dp(14), dp(14), dp(14), dp(14));
        back.setOnClickListener(v -> finish());
        backdrop.addView(back, new FrameLayout.LayoutParams(-2, -2, Gravity.TOP | Gravity.START));
        int w = getResources().getDisplayMetrics().widthPixels;
        root.addView(backdrop, new LinearLayout.LayoutParams(-1, w * 9 / 16));

        // info card overlapping
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        Ui.cardStyle(card, dark, dp(18));
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.setMargins(dp(14), dp(-36), dp(14), dp(10));
        card.setLayoutParams(clp);
        FrameLayout poster = new FrameLayout(this);
        poster.setBackground(Ui.posterPlaceholder(name));
        ImageView piv = new ImageView(this);
        piv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        poster.addView(piv, new FrameLayout.LayoutParams(-1, -1));
        if (logo != null && !logo.isEmpty()) LogoLoader.load(this, piv, logo);
        card.addView(poster, new LinearLayout.LayoutParams(dp(92), dp(132)));
        LinearLayout texts = new LinearLayout(this);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setPadding(dp(14), 0, 0, 0);
        texts.addView(tv(name, 21, Ui.text(dark), true));
        TextView g = tv(group, 14, Ui.accent(), true);
        g.setPadding(0, dp(6), 0, dp(4));
        texts.addView(g);
        texts.addView(tv("来自你添加的点播源", 13, Ui.sub(dark), false));
        card.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));
        root.addView(card);

        // actions
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setPadding(dp(14), dp(4), dp(14), dp(6));
        TextView play = tv("▶ 播放", 17, Color.WHITE, true);
        play.setGravity(Gravity.CENTER);
        play.setPadding(dp(26), dp(13), dp(26), dp(13));
        play.setBackground(Ui.pill(Ui.accent()));
        play.setElevation(5f);
        play.setOnClickListener(v -> playUrl(name, url, ua, ref));
        actions.addView(play, new LinearLayout.LayoutParams(0, -2, 2));
        HashSet<String> favs = Store.favorites(this);
        TextView fav = tv(favs.contains(url) ? "♥ 已收藏" : "♡ 收藏", 16, Ui.accent2(), true);
        fav.setGravity(Gravity.CENTER);
        fav.setPadding(dp(18), dp(13), dp(18), dp(13));
        fav.setBackground(Ui.pill(Ui.card(dark)));
        fav.setElevation(5f);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(0, -2, 1);
        flp.setMargins(dp(10), 0, 0, 0);
        fav.setLayoutParams(flp);
        fav.setOnClickListener(v -> {
            HashSet<String> f = Store.favorites(this);
            if (f.contains(url)) f.remove(url); else f.add(url);
            Store.saveFavorites(this, f);
            fav.setText(f.contains(url) ? "♥ 已收藏" : "♡ 收藏");
        });
        actions.addView(fav);
        root.addView(actions);

        // episode / source list: same-name variants first, then same group
        TextView epTitle = tv("选集 / 线路", 18, Ui.text(dark), true);
        epTitle.setPadding(dp(16), dp(14), dp(16), dp(6));
        root.addView(epTitle);
        List<Store.Item> eps = new ArrayList<>();
        for (Store.Item it : Store.merged(this)) {
            if (it.vod && it.name.equals(name)) eps.add(it);
        }
        if (eps.size() <= 1) {
            eps.clear();
            for (Store.Item it : Store.merged(this)) {
                if (it.vod && it.group.equals(group)) eps.add(it);
                if (eps.size() >= 60) break;
            }
        }
        if (eps.isEmpty()) {
            TextView none = tv("暂无其他线路", 14, Ui.sub(dark), false);
            none.setPadding(dp(16), 0, dp(16), dp(20));
            root.addView(none);
        }
        int idx = 1;
        for (Store.Item it : eps) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            Ui.cardStyle(row, dark, dp(14));
            row.setPadding(dp(14), dp(11), dp(14), dp(11));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.setMargins(dp(14), dp(4), dp(14), dp(4));
            row.setLayoutParams(rlp);
            TextView num = tv(String.valueOf(idx++), 15, Color.WHITE, true);
            num.setGravity(Gravity.CENTER);
            num.setBackground(Ui.pill(it.url.equals(url) ? Ui.accent2() : Ui.accent()));
            row.addView(num, new LinearLayout.LayoutParams(dp(34), dp(34)));
            TextView label = tv(it.name, 15, Ui.text(dark), it.url.equals(url));
            label.setPadding(dp(12), 0, 0, 0);
            label.setMaxLines(1);
            row.addView(label, new LinearLayout.LayoutParams(0, -2, 1));
            row.addView(tv(it.url.equals(url) ? "当前" : "▶", 14, Ui.accent(), true));
            row.setOnClickListener(v -> playUrl(it.name, it.url, it.userAgent, it.referrer));
            root.addView(row);
        }
        LinearLayout spacer = new LinearLayout(this);
        root.addView(spacer, new LinearLayout.LayoutParams(-1, dp(24)));
        sv.addView(root);
        setContentView(sv);
    }

    private void playUrl(String n, String u, String ua, String ref) {
        Store.pushHistory(this, u);
        Intent i = new Intent(this, PlayerActivity.class);
        i.putExtra("name", n); i.putExtra("url", u);
        i.putExtra("ua", ua == null ? "" : ua);
        i.putExtra("ref", ref == null ? "" : ref);
        startActivity(i);
    }
}
