package com.hemanager.viewer;

import android.app.Activity;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.*;
import android.view.*;
import android.widget.*;

import com.hemanager.motion.Library;
import com.hemanager.motion.MotionActivity;

import org.json.*;

import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class LibraryActivity extends Activity {
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private Library library;
    private JSONArray catalog;
    private String address, requested;
    private static final String OPEN = "com.hemanager.viewer.OPEN";
    private int ink, dim, accent, bg, surface;
    private EditText filter;
    private GridView gallery;

    // Android can destroy the library Activity while a large rig is still in the foreground.
    // Keep only the client and parsed rows in memory. A saved instance stores no credentials.
    private static Session session;

    private static final class Session {
        final Library client;
        final JSONArray rows;

        Session(Library client, JSONArray rows) {
            this.client = client;
            this.rows = rows;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("pendingSkin", requested);
        if (filter != null) out.putString("query", filter.getText().toString());
        if (gallery != null) out.putInt("firstVisible", gallery.getFirstVisiblePosition());
    }

    @Override
    public void onCreate(Bundle saved) {
        boolean night =
                (getResources().getConfiguration().uiMode
                                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                        == android.content.res.Configuration.UI_MODE_NIGHT_YES;
        if (!night) setTheme(android.R.style.Theme_Material_Light_NoActionBar);
        super.onCreate(saved);
        ink = night ? 0xffe5ebf6 : 0xff132338;
        dim = night ? 0xffa3b5ca : 0xff4f6278;
        accent = night ? 0xff7be6cc : 0xff006b59;
        bg = night ? 0xff0c121a : 0xfff1f5f9;
        surface = night ? 0xff192431 : 0xffffffff;
        if (!night)
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
        address = getPreferences(MODE_PRIVATE).getString("server", "");
        if (saved != null) requested = saved.getString("pendingSkin");
        else if (OPEN.equals(getIntent().getAction())) {
            String id = getIntent().getStringExtra("skin");
            if (id != null && id.matches("[A-Za-z0-9_-]{1,180}")) requested = id;
        }
        if (session != null) {
            library = session.client;
            catalog = session.rows;
            showLibrary();
            if (saved != null) {
                filter.setText(saved.getString("query", ""));
                gallery.setSelection(saved.getInt("firstVisible", 0));
            }
        } else login();
    }

    private int dp(int n) {
        return Math.round(n * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable panel(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(14));
        return d;
    }

    private LinearLayout column() {
        LinearLayout v = new LinearLayout(this);
        v.setOrientation(LinearLayout.VERTICAL);
        return v;
    }

    private TextView label(String title, int size, int color) {
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(size);
        t.setTextColor(color);
        t.setPadding(dp(4), dp(7), dp(4), dp(7));
        return t;
    }

    private EditText field(String hint, int type) {
        EditText e = new EditText(this);
        e.setSingleLine();
        e.setHint(hint);
        e.setInputType(type);
        e.setMinHeight(dp(52));
        e.setTextSize(16);
        e.setTextColor(ink);
        e.setHintTextColor(dim);
        e.setBackground(panel(surface));
        e.setPadding(dp(16), dp(14), dp(16), dp(14));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = dp(12);
        e.setLayoutParams(lp);
        return e;
    }

    private FrameLayout root() {
        FrameLayout base = new FrameLayout(this);
        base.setBackgroundColor(bg);
        base.setOnApplyWindowInsetsListener(
                (v, insets) -> {
                    v.setPadding(
                            insets.getSystemWindowInsetLeft(),
                            insets.getSystemWindowInsetTop(),
                            insets.getSystemWindowInsetRight(),
                            insets.getSystemWindowInsetBottom());
                    return insets;
                });
        setContentView(base);
        return base;
    }

    private void login() {
        FrameLayout page = root();
        ScrollView scroll = new ScrollView(this);
        LinearLayout body = column();
        body.setPadding(dp(20), dp(24), dp(20), dp(24));
        scroll.addView(body);
        page.addView(
                scroll,
                new FrameLayout.LayoutParams(
                        Math.min(dp(478), getResources().getDisplayMetrics().widthPixels),
                        -2,
                        Gravity.CENTER));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_viewer);
        body.addView(logo, dp(52), dp(52));
        body.addView(label("HE   /   VIEWER", 14, accent));
        TextView title = label("连接媒体库", 30, ink);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        body.addView(title);
        body.addView(label("使用 HE Manager 账号登录，凭据仅在当前会话中使用。", 14, dim));
        EditText server =
                field(
                        "HE 服务地址（含 http:// 或 https://）",
                        InputType.TYPE_CLASS_TEXT
                                | InputType.TYPE_TEXT_VARIATION_URI
                                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        server.setText(address);
        server.setId(R.id.server_address);
        server.setSaveEnabled(true);
        EditText user = field("用户名", InputType.TYPE_CLASS_TEXT);
        EditText password =
                field("密码", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        user.setId(R.id.account);
        password.setSaveEnabled(false);
        password.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        body.addView(server);
        body.addView(user);
        body.addView(password);
        TextView connect = label("连接并浏览装束", 16, bg);
        connect.setGravity(Gravity.CENTER);
        connect.setBackground(
                new android.graphics.drawable.RippleDrawable(
                        android.content.res.ColorStateList.valueOf(0x38000000),
                        panel(accent),
                        null));
        connect.setTypeface(Typeface.DEFAULT_BOLD);
        password.setOnEditorActionListener(
                (v, action, event) -> {
                    if (action != android.view.inputmethod.EditorInfo.IME_ACTION_DONE
                            || !connect.isEnabled()) return false;
                    connect.performClick();
                    return true;
                });
        body.addView(connect, new LinearLayout.LayoutParams(-1, dp(52)));
        TextView info = label("请填写管理端的 API 地址。HTTP 仅限可信局域网。", 13, dim);
        body.addView(info);
        connect.setOnClickListener(
                v -> {
                    String url = server.getText().toString().trim();
                    String name = user.getText().toString().trim();
                    String secret = password.getText().toString();
                    if (url.isEmpty()) {
                        info.setText(R.string.address_missing);
                        return;
                    }
                    if (name.isEmpty() || secret.isEmpty()) {
                        info.setText("请填写账号和密码");
                        return;
                    }
                    connect.setEnabled(false);
                    info.setText("正在读取装束目录…");
                    io.execute(
                            () -> {
                                try {
                                    Library client = new Library(this, url, name);
                                    client.login(name, secret);
                                    JSONArray rows = client.catalog();
                                    runOnUiThread(
                                            () -> {
                                                if (isDestroyed() || isFinishing()) return;
                                                session = new Session(client, rows);
                                                library = client;
                                                catalog = rows;
                                                address = url;
                                                password.setText("");
                                                getPreferences(MODE_PRIVATE)
                                                        .edit()
                                                        .putString("server", address)
                                                        .apply();
                                                showLibrary();
                                            });
                                } catch (Exception e) {
                                    runOnUiThread(
                                            () -> {
                                                connect.setEnabled(true);
                                                info.setText("无法连接，请检查服务地址、账号和网络");
                                            });
                                }
                            });
                });
    }

    private void showLibrary() {
        LinearLayout page = column();
        page.setPadding(dp(18), dp(12), dp(18), 0);
        root().addView(page);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.addView(label("HE   /   VIEWER", 15, accent), new LinearLayout.LayoutParams(0, -2, 1));
        TextView exit = label("退出登录", 15, dim);
        exit.setGravity(Gravity.CENTER);
        bar.addView(exit, dp(96), dp(48));
        exit.setOnClickListener(
                v -> {
                    disconnect();
                    login();
                });
        page.addView(bar);
        TextView title = label("交错战线", 25, ink);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        page.addView(title);
        EditText search = field("搜索已安装的动态装束", InputType.TYPE_CLASS_TEXT);
        filter = search;
        page.addView(search);
        GridView grid = new GridView(this);
        gallery = grid;
        grid.setNumColumns(GridView.AUTO_FIT);
        grid.setColumnWidth(dp(210));
        grid.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        grid.setHorizontalSpacing(dp(12));
        grid.setVerticalSpacing(dp(12));
        page.addView(grid, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView empty = label("", 16, dim);
        empty.setGravity(Gravity.CENTER);
        page.addView(empty, new LinearLayout.LayoutParams(-1, 0, 1));
        grid.setEmptyView(empty);
        ArrayList<JSONObject> displayed = new ArrayList<>();
        BaseAdapter adapter =
                new BaseAdapter() {
                    public int getCount() {
                        return displayed.size();
                    }

                    public JSONObject getItem(int position) {
                        return displayed.get(position);
                    }

                    public long getItemId(int p) {
                        return p;
                    }

                    public View getView(int p, View reusable, ViewGroup parent) {
                        LinearLayout card = (LinearLayout) reusable;
                        if (card == null) {
                            card = column();
                            card.setBackground(panel(surface));
                            card.setPadding(dp(12), dp(8), dp(12), dp(8));
                            card.addView(label("", 13, accent));
                            card.addView(label("", 18, ink));
                            card.addView(label("", 13, dim));
                            for (int i = 0; i < 3; i++) {
                                TextView text = (TextView) card.getChildAt(i);
                                text.setSingleLine();
                                text.setEllipsize(TextUtils.TruncateAt.END);
                            }
                        }
                        JSONObject row = getItem(p);
                        ((TextView) card.getChildAt(0)).setText(row.optString("character"));
                        ((TextView) card.getChildAt(1)).setText(row.optString("name"));
                        ((TextView) card.getChildAt(2))
                                .setText(
                                        getString(
                                                row.optBoolean("voiceReady")
                                                        ? R.string.action_count_voice
                                                        : R.string.action_count,
                                                row.optInt("actions")));
                        return card;
                    }
                };
        grid.setAdapter(adapter);
        grid.setOnItemClickListener(
                (a, v, pos, id) ->
                        MotionActivity.open(this, library, displayed.get(pos).optString("id")));
        TextWatcher watcher =
                new TextWatcher() {
                    public void beforeTextChanged(
                            CharSequence s, int start, int count, int after) {}

                    public void onTextChanged(CharSequence s, int start, int before, int count) {}

                    public void afterTextChanged(Editable s) {
                        displayed.clear();
                        String query = s.toString().trim().toLowerCase(Locale.ROOT);
                        for (int i = 0; i < catalog.length(); i++) {
                            JSONObject row = catalog.optJSONObject(i);
                            if (row == null
                                    || !row.optBoolean("installed")
                                    || row.optBoolean("still")) continue;
                            String text =
                                    row.optString("character")
                                            + " "
                                            + row.optString("name")
                                            + " "
                                            + row.optString("id");
                            if (text.toLowerCase(Locale.ROOT).contains(query)) displayed.add(row);
                        }
                        title.setText(getString(R.string.catalog_count, displayed.size()));
                        empty.setText(
                                query.isEmpty() ? R.string.empty_catalog : R.string.empty_search);
                        adapter.notifyDataSetChanged();
                    }
                };
        search.addTextChangedListener(watcher);
        watcher.afterTextChanged(search.getText());
        if (requested != null) {
            String id = requested;
            requested = null;
            for (JSONObject row : displayed)
                if (id.equals(row.optString("id"))) {
                    MotionActivity.open(this, library, id);
                    return;
                }
            Toast.makeText(this, "在当前媒体库中找不到这套动态装束", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (library != null && (session == null || library != session.client)) {
            disconnect();
            login();
        }
    }

    private void disconnect() {
        if (library != null) {
            if (session != null && library == session.client) session = null;
            library.cancel();
            MotionActivity.disconnect(library);
        }
        library = null;
        catalog = null;
        filter = null;
        gallery = null;
    }

    @Override
    protected void onDestroy() {
        if (isFinishing() && !isChangingConfigurations()) disconnect();
        io.shutdownNow();
        super.onDestroy();
    }
}
