package com.zero.livetv;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.ProgressDialog;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.provider.OpenableColumns;
import android.text.InputType;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public class SourcesActivity extends Activity {
    private List<Store.Source> srcs = new ArrayList<>();
    private ArrayAdapter<String> adapter;
    private String pendingKind = "live"; // live|vod for file picker

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (b != null) pendingKind = b.getString("pendingKind", "live");
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.pageBg(Ui.dark(this)));
        root.setPadding(dp(16), dp(14), dp(16), dp(16));

        TextView title = new TextView(this);
        title.setText("设置 / 添加源");
        title.setTextColor(Ui.text(Ui.dark(this))); title.setTextSize(24);
        root.addView(title);
        TextView hint = new TextView(this);
        hint.setText("内置 106 个公开频道。添加你自己的直播源/点播源后，频道会和内置频道合并到同一个列表和分类里。链接可以不带 https://，支持 .m3u/.m3u8/.txt/.json。");
        hint.setTextColor(Ui.sub(Ui.dark(this))); hint.setTextSize(14);
        hint.setPadding(0, dp(6), 0, dp(12));
        root.addView(hint);

        Button addLive = new Button(this);
        addLive.setText("＋ 添加直播源");
        addLive.setTextSize(17);
        addLive.setMinHeight(dp(52));
        addLive.setOnClickListener(v -> chooseType("live"));
        root.addView(addLive);
        Button addVod = new Button(this);
        addVod.setText("＋ 添加点播源");
        addVod.setTextSize(17);
        addVod.setMinHeight(dp(52));
        addVod.setOnClickListener(v -> chooseType("vod"));
        root.addView(addVod);

        TextView mine = new TextView(this);
        mine.setText("我的源");
        mine.setTextColor(Ui.text(Ui.dark(this))); mine.setTextSize(18);
        mine.setPadding(0, dp(16), 0, dp(6));
        root.addView(mine);

        ListView list = new ListView(this);
        adapter = new ArrayAdapter<String>(this, android.R.layout.simple_list_item_1, new ArrayList<String>()) {
            @Override public View getView(int p, View cv, ViewGroup parent) {
                TextView tv = (TextView) super.getView(p, cv, parent);
                tv.setTextColor(Ui.text(Ui.dark(SourcesActivity.this))); tv.setTextSize(15); tv.setBackground(Ui.rounded(Ui.card(Ui.dark(SourcesActivity.this)), 28f));
                tv.setPadding(dp(8), dp(10), dp(8), dp(10));
                return tv;
            }
        };
        list.setAdapter(adapter);
        list.setOnItemClickListener((parent, view, pos, id) -> {
            if (pos < 0 || pos >= srcs.size()) return;
            importSource(srcs.get(pos), false);
        });
        list.setOnItemLongClickListener((parent, view, pos, id) -> {
            if (pos < 0 || pos >= srcs.size()) return true;
            Store.Source s = srcs.get(pos);
            new AlertDialog.Builder(this).setTitle("删除这个源？")
                .setMessage(s.describe())
                .setPositiveButton("删除", (d, w) -> {
                    srcs.remove(pos);
                    Store.saveSources(this, srcs);
                    Store.cacheRemoveSource(this, s.id);
                    refresh();
                    toast("已删除");
                })
                .setNegativeButton("取消", null).show();
            return true;
        });
        root.addView(list, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        refresh();
        String auto = getIntent() == null ? null : getIntent().getStringExtra("auto");
        if ("live".equals(auto) || "vod".equals(auto)) chooseType(auto);
    }

    @Override protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("pendingKind", pendingKind);
    }

    private void refresh() {
        srcs = Store.sources(this);
        adapter.clear();
        if (srcs.isEmpty()) adapter.add("还没有添加源（内置频道照常能看）\n点上面的按钮添加直播源或点播源");
        for (Store.Source s : srcs) adapter.add(s.describe());
        adapter.notifyDataSetChanged();
    }

    private void chooseType(String kind) {
        pendingKind = kind;
        String[] opts = {"M3U / M3U8 / TXT / JSON 链接", "Xtream 账号（服务器+用户名+密码）", "本地 M3U/TXT/JSON 文件"};
        new AlertDialog.Builder(this)
            .setTitle("vod".equals(kind) ? "添加点播源" : "添加直播源")
            .setItems(opts, (d, which) -> {
                if (which == 0) m3uForm(kind);
                else if (which == 1) xtreamForm(kind);
                else pickFile();
            }).show();
    }

    private EditText field(String hint, boolean password, boolean uri) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setSingleLine(true);
        if (password) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        else if (uri) e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        return e;
    }
    private ScrollView form(EditText... fields) {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(20), dp(8), dp(20), 0);
        for (EditText f : fields) l.addView(f);
        ScrollView sv = new ScrollView(this);
        sv.addView(l);
        return sv;
    }

    private void m3uForm(String kind) {
        EditText name = field("名称（可选）", false, false);
        EditText url = field("播放列表链接，如 example.com/list.m3u 或 config.json", false, true);
        AlertDialog dlg = new AlertDialog.Builder(this)
            .setTitle("vod".equals(kind) ? "添加点播源（M3U/JSON）" : "添加直播源（M3U/JSON）")
            .setView(form(name, url))
            .setPositiveButton("添加", null)
            .setNegativeButton("取消", null).create();
        dlg.show();
        // override so validation errors keep the dialog (and the pasted text) alive
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String u = Store.normalizeUrl(url.getText().toString());
            if (u.length() < 8 || !u.contains(".")) {
                toast("链接看起来不对，粘贴完整的播放列表链接");
                return;
            }
            Store.Source s = new Store.Source();
            s.id = UUID.randomUUID().toString(); s.kind = kind; s.type = "m3u";
            s.name = name.getText().toString().trim(); s.url = u;
            dlg.dismiss();
            importSource(s, true);
        });
    }

    private void xtreamForm(String kind) {
        EditText server = field("服务器地址，如 example.com:8080", false, true);
        EditText user = field("用户名", false, false);
        EditText pass = field("密码", true, false);
        AlertDialog dlg = new AlertDialog.Builder(this)
            .setTitle("vod".equals(kind) ? "添加点播源（Xtream）" : "添加直播源（Xtream）")
            .setView(form(server, user, pass))
            .setPositiveButton("添加", null)
            .setNegativeButton("取消", null).create();
        dlg.show();
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String srv = server.getText().toString().trim();
            String usr = user.getText().toString().trim();
            if (srv.isEmpty() || usr.isEmpty()) { toast("服务器和用户名不能为空"); return; }
            Store.Source s = new Store.Source();
            s.id = UUID.randomUUID().toString(); s.kind = kind; s.type = "xtream";
            s.name = "Xtream"; s.server = Store.normalizeUrl(srv);
            s.user = usr; s.pass = pass.getText().toString().trim();
            dlg.dismiss();
            importSource(s, true);
        });
    }

    private void pickFile() {
        try {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.setType("*/*");
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivityForResult(i, 42);
        } catch (Exception e) {
            try {
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.setType("*/*");
                i.addCategory(Intent.CATEGORY_OPENABLE);
                startActivityForResult(Intent.createChooser(i, "选择播放列表文件"), 42);
            } catch (Exception e2) {
                toast("打不开文件选择器：" + e2.getMessage());
            }
        }
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != 42) return;
        if (res != RESULT_OK || data == null || data.getData() == null) {
            toast("没有选择文件");
            return;
        }
        Uri uri = data.getData();
        String displayName = queryDisplayName(uri);
        ProgressDialog pd = ProgressDialog.show(this, null, "正在读取文件…", true, false);
        new Thread(() -> {
            try {
                InputStream in = getContentResolver().openInputStream(uri);
                if (in == null) throw new Exception("文件打不开，换个文件试试");
                String content = Store.decodeBytes(Store.readBytes(in, 10 * 1024 * 1024));
                Store.Source s = new Store.Source();
                s.id = UUID.randomUUID().toString(); s.kind = pendingKind; s.type = "file";
                s.name = displayName.isEmpty() ? "本地文件" : displayName;
                s.content = content;
                runOnUiThread(() -> { pd.dismiss(); importSource(s, true); });
            } catch (Exception e) {
                runOnUiThread(() -> { pd.dismiss(); showError("读文件失败", friendly(e)); });
            }
        }).start();
    }

    private String queryDisplayName(Uri uri) {
        try (Cursor c = getContentResolver().query(uri, null, null, null, null)) {
            if (c != null && c.moveToFirst()) {
                int idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME);
                if (idx >= 0) {
                    String n = c.getString(idx);
                    if (n != null) return n;
                }
            }
        } catch (Exception ignored) {}
        return "";
    }

    /**
     * Fetch + save one source. isNew=true: on failure offer "仍然保存" so a
     * temporarily unreachable source is not lost; background refresh retries it.
     */
    private void importSource(Store.Source s, boolean isNew) {
        ProgressDialog pd = ProgressDialog.show(this, null, "正在导入，请稍候…", true, false);
        new Thread(() -> {
            try {
                List<Store.Item> items = Store.fetchSource(s);
                List<Store.Source> list = Store.sources(this);
                boolean exists = false;
                for (Store.Source x : list) if (x.id.equals(s.id)) exists = true;
                if (!exists) list.add(s);
                boolean saved = Store.saveSources(this, list);
                Store.cacheReplaceSource(this, s.id, items);
                runOnUiThread(() -> {
                    pd.dismiss();
                    refresh();
                    int liveN = 0, vodN = 0;
                    for (Store.Item it : items) { if (it.vod) vodN++; else liveN++; }
                    toast("导入成功：直播 " + liveN + " 个、点播 " + vodN + " 个，已合并到频道列表"
                            + (saved ? "" : "（保存源时出错，下次打开可能要重新添加）"));
                });
            } catch (Exception e) {
                runOnUiThread(() -> {
                    pd.dismiss();
                    refresh();
                    if (isNew) {
                        new AlertDialog.Builder(this)
                            .setTitle("导入失败")
                            .setMessage(friendly(e) + "\n\n可以检查链接后重试，或者先把这个源保存下来，网络好了它会自动导入。")
                            .setPositiveButton("仍然保存", (d, w) -> {
                                List<Store.Source> list = Store.sources(this);
                                list.add(s);
                                Store.saveSources(this, list);
                                refresh();
                                toast("已保存，回到首页会自动重试导入");
                            })
                            .setNegativeButton("不保存", null).show();
                    } else {
                        showError("重新导入失败", friendly(e));
                    }
                });
            }
        }).start();
    }

    private void showError(String title, String msg) {
        new AlertDialog.Builder(this).setTitle(title).setMessage(msg)
                .setPositiveButton("知道了", null).show();
    }

    private String friendly(Exception e) {
        String m = e.getMessage();
        if (m == null || m.isEmpty()) m = e.getClass().getSimpleName();
        return m;
    }

    private void toast(String m) { Toast.makeText(this, m, Toast.LENGTH_LONG).show(); }
    private int dp(int v) { return (int) (v * getResources().getDisplayMetrics().density); }
}
