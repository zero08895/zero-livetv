package com.zero.livetv;

import android.app.Activity;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import android.view.SurfaceView;
import android.view.ViewGroup;

import androidx.media3.common.C;
import androidx.media3.common.MediaItem;
import androidx.media3.common.PlaybackException;
import androidx.media3.common.Player;
import androidx.media3.datasource.DefaultHttpDataSource;
import androidx.media3.exoplayer.ExoPlayer;
import androidx.media3.exoplayer.hls.HlsMediaSource;
import androidx.media3.exoplayer.source.MediaSource;
import androidx.media3.exoplayer.source.ProgressiveMediaSource;
import androidx.media3.common.VideoSize;

import java.util.HashMap;
import java.util.Map;

public class PlayerActivity extends Activity {
    private static final String DEFAULT_UA =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/144.0.0.0 Safari/537.36";
    private ExoPlayer player;
    private SurfaceView surface;
    private LinearLayout loading;
    private TextView status;
    private String streamUrl;
    private DefaultHttpDataSource.Factory httpFactory;
    private boolean triedHls, retried;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        String name = getIntent().getStringExtra("name");
        String url = getIntent().getStringExtra("url");
        String ua = getIntent().getStringExtra("ua");
        String ref = getIntent().getStringExtra("ref");

        // Show UI (with loading indicator) immediately, before any network work.
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        surface = new SurfaceView(this);
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(-1, -1);
        slp.gravity = Gravity.CENTER;
        surface.setLayoutParams(slp);
        root.addView(surface);
        root.setOnClickListener(v -> {
            if (player == null) return;
            if (player.isPlaying()) { player.pause(); status.setText("已暂停，点屏幕继续"); loading.setVisibility(View.VISIBLE); }
            else { player.play(); loading.setVisibility(View.GONE); }
        });

        loading = new LinearLayout(this);
        loading.setOrientation(LinearLayout.VERTICAL);
        loading.setGravity(Gravity.CENTER);
        ProgressBar pb = new ProgressBar(this);
        status = new TextView(this);
        status.setText("正在加载 " + (name == null ? "" : name) + " …");
        status.setTextColor(Color.WHITE);
        status.setTextSize(16);
        status.setGravity(Gravity.CENTER);
        status.setPadding(24, 24, 24, 24);
        loading.addView(pb);
        loading.addView(status);
        FrameLayout.LayoutParams llp = new FrameLayout.LayoutParams(-2, -2);
        llp.gravity = Gravity.CENTER;
        loading.setLayoutParams(llp);
        root.addView(loading);

        TextView label = new TextView(this);
        label.setText(name == null ? "" : name);
        label.setTextColor(Color.WHITE);
        label.setTextSize(16);
        label.setPadding(24, 16, 24, 16);
        root.addView(label);
        setContentView(root);
        hideSystemUi();

        if (url == null || url.isEmpty()) {
            showError("这个频道没有播放地址");
            return;
        }
        try {
            startPlayback(url, ua, ref);
        } catch (Exception e) {
            showError("播放器启动失败：" + e.getMessage());
        }
    }

    private void startPlayback(String url, String ua, String ref) {
        streamUrl = url;
        DefaultHttpDataSource.Factory http = new DefaultHttpDataSource.Factory()
            .setUserAgent(ua != null && !ua.isEmpty() ? ua : DEFAULT_UA)
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15000)
            .setReadTimeoutMs(30000);
        Map<String, String> headers = new HashMap<>();
        if (ref != null && !ref.isEmpty()) headers.put("Referer", ref);
        if (!headers.isEmpty()) http.setDefaultRequestProperties(headers);
        httpFactory = http;

        player = new ExoPlayer.Builder(this).build();
        player.setVideoSurfaceView(surface);
        player.setVideoScalingMode(C.VIDEO_SCALING_MODE_SCALE_TO_FIT);
        player.addListener(new Player.Listener() {
            @Override public void onVideoSizeChanged(VideoSize vs) {
                if (vs.width <= 0 || vs.height <= 0) return;
                int sw = getResources().getDisplayMetrics().widthPixels;
                int sh = getResources().getDisplayMetrics().heightPixels;
                float scale = Math.min((float) sw / vs.width, (float) sh / vs.height);
                ViewGroup.LayoutParams lp = surface.getLayoutParams();
                lp.width = (int) (vs.width * scale);
                lp.height = (int) (vs.height * scale);
                surface.setLayoutParams(lp);
            }
            @Override public void onPlaybackStateChanged(int state) {
                if (state == Player.STATE_READY) {
                    loading.setVisibility(View.GONE);
                } else if (state == Player.STATE_BUFFERING) {
                    loading.setVisibility(View.VISIBLE);
                    status.setText("正在缓冲…");
                } else if (state == Player.STATE_ENDED) {
                    loading.setVisibility(View.GONE);
                }
            }
            @Override public void onPlayerError(PlaybackException error) {
                if (!retried) {
                    // Retry once with the other source type (HLS <-> progressive),
                    // for extensionless live URLs / mislabelled VOD.
                    retried = true;
                    status.setText("正在重试…");
                    loading.setVisibility(View.VISIBLE);
                    player.setMediaSource(makeSource(!triedHls));
                    player.prepare();
                    player.setPlayWhenReady(true);
                    return;
                }
                String msg = error.getMessage();
                showError("这个频道暂时播不了，换一个试试"
                    + (msg == null ? "" : "（" + msg + "）"));
            }
        });

        String lower = url.toLowerCase();
        boolean vodFile = lower.contains(".mp4") || lower.contains(".mkv")
            || lower.contains(".avi") || lower.contains(".mov") || lower.contains("/movie/");
        player.setMediaSource(makeSource(!vodFile));
        player.prepare();
        player.setPlayWhenReady(true);
    }

    private MediaSource makeSource(boolean hls) {
        triedHls = hls;
        MediaItem item = MediaItem.fromUri(Uri.parse(streamUrl));
        return hls ? new HlsMediaSource.Factory(httpFactory).createMediaSource(item)
                   : new ProgressiveMediaSource.Factory(httpFactory).createMediaSource(item);
    }

    private void showError(String msg) {
        if (loading != null) loading.setVisibility(View.GONE);
        if (status != null) {
            status.setText(msg);
            if (loading != null) loading.setVisibility(View.VISIBLE);
        }
        Toast.makeText(this, msg, Toast.LENGTH_LONG).show();
    }

    private void hideSystemUi() {
        getWindow().getDecorView().setSystemUiVisibility(
            View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
            | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
    }

    @Override protected void onPause() {
        super.onPause();
        if (player != null) player.pause();
    }
    @Override protected void onResume() {
        super.onResume();
        hideSystemUi();
        if (player != null) player.play();
    }
    @Override protected void onDestroy() {
        if (player != null) { player.release(); player = null; }
        super.onDestroy();
    }
}
