package com.hemanager.viewer;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.*;
import android.util.LruCache;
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
    private final ExecutorService thumbnails = Executors.newFixedThreadPool(3);
    private Library library;
    private JSONArray catalog;
    private String address, requested, requestedScene;
    private final LruCache<String, Bitmap> covers =
            new LruCache<String, Bitmap>(16 * 1024 * 1024) {
                @Override
                protected int sizeOf(String id, Bitmap image) {
                    return image.getByteCount();
                }
            };
    private final Set<String> absent = new HashSet<>();
    private final Set<String> retried = new HashSet<>();
    private volatile int thumbnailGeneration;
    private boolean galleryPaused;
    private TextView reload;
    private long lastCheck;
    private final Set<String> fetching = new HashSet<>();
    private int group, sort, game, section, automaticColumns, maxColumns;
    private final JSONArray[] other = new JSONArray[3];
    private final boolean[] loading = new boolean[3], failed = new boolean[3];
    private final TextView[] games = new TextView[3];
    private TextView syncStatus;
    private int restorePosition;
    private final Map<String, Long> sizes = new HashMap<>();
    private Runnable refresh;
    private SharedPreferences history;
    private boolean opened;
    private final List<TextView> tabs = new ArrayList<>();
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
        final long checkedAt = android.os.SystemClock.elapsedRealtime();

        Session(Library client, JSONArray rows) {
            this.client = client;
            this.rows = rows;
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        out.putString("pendingSkin", requested);
        out.putString("pendingScene", requestedScene);
        out.putInt("group", group);
        out.putInt("game", game);
        out.putInt("section", section);
        if (filter != null) out.putString("query", filter.getText().toString());
        if (gallery != null) out.putInt("firstVisible", gallery.getFirstVisiblePosition());
    }

    @Override
    public void onCreate(Bundle saved) {
        super.onCreate(saved);
        ink = 0xffeef4fd;
        dim = 0xffa6b9d1;
        accent = 0xff82e6cc;
        bg = 0xff0b111b;
        surface = 0xff182435;
        address = getPreferences(MODE_PRIVATE).getString("server", "");
        if (saved != null) {
            requested = saved.getString("pendingSkin");
            requestedScene = saved.getString("pendingScene");
            group = saved.getInt("group", 0);
            game = saved.getInt("game", 0);
            section = saved.getInt("section", 0);
            restorePosition = saved.getInt("firstVisible", 0);
        } else if (OPEN.equals(getIntent().getAction())) {
            String from = getCallingPackage();
            String allowed =
                    getPackageName().endsWith(".qa")
                            ? "com.hemanager.mobile.motionqa"
                            : "com.hemanager.mobile";
            if (!allowed.equals(from)
                    || getPackageManager().checkSignatures(getPackageName(), from)
                            != PackageManager.SIGNATURE_MATCH
                    || getIntent().getData() != null
                    || getIntent().getClipData() != null) {
                finish();
                return;
            }
            Bundle extras = getIntent().getExtras();
            if (extras == null || !Arrays.asList("skin", "scene").containsAll(extras.keySet())) {
                finish();
                return;
            }
            requested = getIntent().getStringExtra("skin");
            requestedScene = getIntent().getStringExtra("scene");
            if (!Library.valid(requested)
                    || extras.containsKey("scene") && !Library.valid(requestedScene)) {
                finish();
                return;
            }
        }
        Session currentSession = session;
        if (currentSession != null && requested == null) {
            library = currentSession.client;
            catalog = currentSession.rows;
            showLibrary();
            if (saved != null) {
                filter.setText(saved.getString("query", ""));
                gallery.setSelection(saved.getInt("firstVisible", 0));
            }
        } else {
            FrameLayout page = root();
            page.addView(
                    new ProgressBar(this),
                    new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.CENTER));
            io.execute(
                    () -> {
                        try {
                            Library savedClient =
                                    currentSession == null
                                            ? Library.restore(this)
                                            : currentSession.client;
                            if (savedClient == null) {
                                runOnUiThread(this::login);
                                return;
                            }
                            JSONArray rows = savedClient.catalog();
                            runOnUiThread(
                                    () -> {
                                        if (isFinishing() || isDestroyed()) return;
                                        if (session != currentSession) {
                                            finish();
                                            return;
                                        }
                                        session = new Session(savedClient, rows);
                                        catalog = rows;
                                        library = savedClient;
                                        showLibrary();
                                    });
                        } catch (Exception failure) {
                            if (failure instanceof Library.Expired) Library.forget(this);
                            runOnUiThread(
                                    () -> {
                                        if (isDestroyed() || isFinishing()) return;
                                        login();
                                        Toast.makeText(
                                                        this,
                                                        "未能恢复会话，请检查网络或重新登录",
                                                        Toast.LENGTH_SHORT)
                                                .show();
                                    });
                        }
                    });
        }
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
        if (isDestroyed() || isFinishing()) return;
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
        body.addView(label("使用 HE Manager 账号登录。密码不会保存。", 14, dim));
        EditText server =
                field(
                        "HE 服务地址（含 http:// 或 https://）",
                        InputType.TYPE_CLASS_TEXT
                                | InputType.TYPE_TEXT_VARIATION_URI
                                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        server.setText(address.isEmpty() ? "http://192.168.0.101:8011" : address);
        server.setId(R.id.server_address);
        server.setSaveEnabled(true);
        EditText user =
                field("用户名", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        EditText password =
                field("密码", InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        user.setId(R.id.account);
        password.setSaveEnabled(false);
        password.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_DONE);
        body.addView(server);
        body.addView(user);
        body.addView(password);
        CheckBox remember = new CheckBox(this);
        remember.setText("在本机加密保存登录状态");
        remember.setTextColor(dim);
        remember.setMinHeight(dp(48));
        body.addView(remember);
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
                    String url =
                            server.getText()
                                    .toString()
                                    .trim()
                                    .replace('：', ':')
                                    .replace('。', '.')
                                    .replace('、', '/')
                                    .replace('／', '/');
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
                    boolean persist = remember.isChecked();
                    connect.setEnabled(false);
                    info.setText("正在读取装束目录…");
                    io.execute(
                            () -> {
                                try {
                                    Library client = new Library(this, url, name);
                                    client.login(name, secret);
                                    JSONArray rows = client.catalog();
                                    if (isDestroyed() || isFinishing()) {
                                        client.cancel();
                                        return;
                                    }
                                    try {
                                        client.remember(persist);
                                    } catch (Exception error) {
                                        Library.forget(this);
                                        runOnUiThread(
                                                () ->
                                                        Toast.makeText(
                                                                        this,
                                                                        "无法使用系统密钥，本次仅在内存登录",
                                                                        Toast.LENGTH_LONG)
                                                                .show());
                                    }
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

    private final ExecutorService syncIO = Executors.newSingleThreadExecutor();
    private final android.os.Handler syncHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable pollViewer = this::syncViewer;
    private boolean syncing, syncAgain, offline;

    private void syncViewer() {
        syncHandler.removeCallbacks(pollViewer);
        if (library == null || refresh == null || syncIO.isShutdown()) return;
        if (syncing) {
            syncAgain = true;
            return;
        }
        Library client = library;
        syncing = true;
        syncIO.execute(
                () -> {
                    boolean done = false;
                    try {
                        done = client.syncViewer();
                    } catch (Exception ignored) {
                        // Retry with the durable journal on next foreground / refresh.
                    }
                    boolean ok = done;
                    runOnUiThread(
                            () -> {
                                syncing = false;
                                if (isDestroyed() || library == null) return;
                                if (client == library && refresh != null) {
                                    syncStatus.setVisibility(
                                            ok || syncAgain ? View.GONE : View.VISIBLE);
                                    if (ok) refresh.run();
                                    else if (!offline && !syncAgain && !galleryPaused) {
                                        Toast.makeText(
                                                        this,
                                                        "同步暂停，已保存在本机，稍后自动重试",
                                                        Toast.LENGTH_SHORT)
                                                .show();
                                    }
                                    offline = !ok;
                                }
                                if (syncAgain) {
                                    syncAgain = false;
                                    syncViewer();
                                } else if (!galleryPaused)
                                    syncHandler.postDelayed(pollViewer, 20000);
                            });
                });
    }

    private void showLibrary() {
        history = library.history();
        sort = history.getInt("sort", 0);
        LinearLayout page = column();
        int sw = getResources().getConfiguration().screenWidthDp;
        int gutter = sw >= 840 ? 36 : 16;
        page.setPadding(dp(gutter), dp(8), dp(gutter), 0);
        root().addView(page);
        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView brand = label(sw < 395 ? "HE" : "HE Viewer", 18, accent);
        brand.setTypeface(Typeface.DEFAULT_BOLD);
        brand.setLetterSpacing(.08f);
        brand.setSingleLine();
        bar.addView(brand, new LinearLayout.LayoutParams(0, -2, 1));
        lastCheck = session.checkedAt;
        reload = label(getString(R.string.catalog_reload), 14, dim);
        reload.setGravity(Gravity.CENTER);
        reload.setContentDescription(getString(R.string.catalog_reload_description));
        reload.setOnClickListener(v -> reloadCatalog(true));
        bar.addView(reload, dp(62), dp(48));
        TextView order = label("排序", 14, dim);
        order.setGravity(Gravity.CENTER);
        order.setOnClickListener(
                v ->
                        new AlertDialog.Builder(this)
                                .setTitle("装束排序")
                                .setSingleChoiceItems(
                                        new String[] {"目录顺序", "按角色排列", "互动数量", "最近观看"},
                                        sort,
                                        (dialog, n) -> {
                                            dialog.dismiss();
                                            sort = n;
                                            history.edit().putInt("sort", n).apply();
                                            refresh.run();
                                            gallery.setSelection(0);
                                        })
                                .show());
        bar.addView(order, dp(56), dp(48));
        TextView layout = label("列数", 14, dim);
        layout.setGravity(Gravity.CENTER);
        layout.setOnClickListener(v -> chooseColumns());
        bar.addView(layout, dp(54), dp(48));
        TextView more = label("•••", 16, accent);
        more.setGravity(Gravity.CENTER);
        more.setContentDescription("更多选项");
        more.setOnClickListener(
                v ->
                        new AlertDialog.Builder(this)
                                .setItems(
                                        new String[] {"打开网页版", "管理图鉴缓存", "退出登录"},
                                        (dialog, n) -> {
                                            if (n == 0) Games.web(this, library, game);
                                            if (n == 1) manageStorage();
                                            if (n == 2)
                                                new AlertDialog.Builder(this)
                                                        .setMessage("退出当前账号？")
                                                        .setNegativeButton("取消", null)
                                                        .setPositiveButton(
                                                                "退出登录",
                                                                (confirm, ok) -> {
                                                                    Library.forget(this);
                                                                    disconnect();
                                                                    login();
                                                                })
                                                        .show();
                                        })
                                .show());
        bar.addView(more, dp(48), dp(48));
        page.addView(bar);
        LinearLayout nav = new LinearLayout(this);
        nav.setBackground(panel(surface));
        for (int i = 0; i < games.length; i++) {
            final int target = i;
            TextView button = games[i] = label(Games.TITLES[i], sw < 390 ? 13 : 15, ink);
            button.setGravity(Gravity.CENTER);
            button.setOnClickListener(
                    v -> {
                        if (game == target) return;
                        game = target;
                        restorePosition = 0;
                        group = 0;
                        filter.setText("");
                        refresh.run();
                        gallery.setSelection(0);
                        if (game != 0 && other[game] == null) loadOther(game);
                    });
            nav.addView(button, new LinearLayout.LayoutParams(0, dp(46), 1));
        }
        page.addView(nav);
        LinearLayout categories = new LinearLayout(this);
        for (int i = 0; i < Games.SECTIONS.length; i++) {
            int target = i;
            TextView button = label(Games.SECTIONS[i], sw < 390 ? 13 : 15, ink);
            button.setGravity(Gravity.CENTER);
            button.setOnClickListener(
                    v -> {
                        section = target;
                        restorePosition = 0;
                        refresh.run();
                        gallery.setSelection(0);
                    });
            categories.addView(button, new LinearLayout.LayoutParams(0, dp(46), 1));
        }
        page.addView(categories);
        syncStatus = label("同步暂停，改动已保存在本机 · 点此重试", 14, 0xfff2c886);
        syncStatus.setGravity(Gravity.CENTER);
        syncStatus.setVisibility(View.GONE);
        syncStatus.setOnClickListener(v -> syncViewer());
        page.addView(syncStatus, -1, dp(44));
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(sw >= 660 ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, dp(14), 0, 0);
        TextView title = label("交错战线", sw >= 660 ? 28 : 23, ink);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        if (sw >= 660) head.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
        else head.addView(title);
        filter = field("搜索角色、装束或编号", InputType.TYPE_CLASS_TEXT);
        filter.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        head.addView(filter, new LinearLayout.LayoutParams(sw >= 660 ? dp(340) : -1, -2));
        page.addView(head);
        HorizontalScrollView ribbon = new HorizontalScrollView(this);
        ribbon.setHorizontalScrollBarEnabled(false);
        LinearLayout row = new LinearLayout(this);
        tabs.clear();
        String[] labels = {"全部", "收藏", "最近", "有语音", "含互动", "多场景", "ASMR", "静态", "已缓存"};
        for (int i = 0; i < labels.length; i++) {
            int n = i;
            TextView tab = label(labels[i], 14, dim);
            tab.setGravity(Gravity.CENTER);
            tab.setOnClickListener(
                    v -> {
                        group = n;
                        refresh.run();
                        gallery.setSelection(0);
                    });
            row.addView(tab, dp(n > 2 ? 82 : 66), dp(48));
            tabs.add(tab);
        }
        ribbon.addView(row);
        ribbon.setPadding(0, dp(8), 0, dp(12));
        page.addView(ribbon);
        gallery = new GridView(this);
        int columns = Math.max(1, (sw - 2 * gutter + 12) / (sw >= 660 ? 210 : 154));
        maxColumns = getResources().getConfiguration().smallestScreenWidthDp >= 600 ? 6 : 4;
        automaticColumns = Math.min(columns, maxColumns);
        applyColumns();
        gallery.setOnTouchListener(
                new View.OnTouchListener() {
                    float origin;

                    public boolean onTouch(View view, MotionEvent event) {
                        if (event.getActionMasked() == MotionEvent.ACTION_DOWN)
                            origin = view.canScrollVertically(-1) ? Float.NaN : event.getY();
                        if (event.getActionMasked() == MotionEvent.ACTION_UP
                                && event.getY() - origin > dp(90)
                                && !view.canScrollVertically(-1)) reloadCatalog(true);
                        return false;
                    }
                });
        gallery.setStretchMode(GridView.STRETCH_COLUMN_WIDTH);
        gallery.setHorizontalSpacing(dp(12));
        gallery.setVerticalSpacing(dp(14));
        gallery.setClipToPadding(false);
        gallery.setPadding(0, 0, 0, dp(24));
        page.addView(gallery, new LinearLayout.LayoutParams(-1, 0, 1));
        TextView empty = label("", 16, dim);
        empty.setGravity(Gravity.CENTER);
        page.addView(empty, new LinearLayout.LayoutParams(-1, 0, 1));
        gallery.setEmptyView(empty);
        ArrayList<JSONObject> items = new ArrayList<>();
        BaseAdapter adapter =
                new BaseAdapter() {
                    public int getCount() {
                        return items.size();
                    }

                    public JSONObject getItem(int pos) {
                        return items.get(pos);
                    }

                    public long getItemId(int pos) {
                        return pos;
                    }

                    public View getView(int pos, View reusable, ViewGroup parent) {
                        Card c = reusable == null ? new Card() : (Card) reusable;
                        c.bind(getItem(pos));
                        return c;
                    }
                };
        gallery.setAdapter(adapter);
        gallery.setOnItemClickListener(
                (a, view, pos, id) -> {
                    JSONObject item = items.get(pos);
                    String key = item.optString("id");
                    if (game != 0 || item.optBoolean("still")) {
                        opened = true;
                        if (game == 2 && section != 0) CostumeActivity.open(this, library, item);
                        else InteractiveActivity.open(this, library, game, item);
                        return;
                    }
                    boolean resume = group == 2 || history.getBoolean("resume", false);
                    String last = resume ? history.getString("last." + key, null) : null;
                    String target = Library.resolve(catalog, key, last);
                    open(target == null ? key : target, key);
                });
        gallery.setOnItemLongClickListener(
                (a, view, pos, id) -> {
                    JSONObject rowItem = items.get(pos);
                    String key = rowItem.optString("id"), role = rowItem.optString("character");
                    if (game != 0 || rowItem.optBoolean("still")) {
                        group = 0;
                        filter.setText(role);
                        return true;
                    }
                    new AlertDialog.Builder(this)
                            .setTitle(rowItem.optString("name"))
                            .setItems(
                                    new String[] {"查看同一角色的装束", "从此场景打开", "管理这套装束的缓存"},
                                    (dlg, n) -> {
                                        if (n == 0) {
                                            group = 0;
                                            filter.setText(role);
                                            gallery.setSelection(0);
                                        } else if (n == 1) open(key);
                                        else manageOutfit(key, rowItem.optString("name"));
                                    })
                            .show();
                    return true;
                });
        refresh =
                () -> {
                    for (int i = 0; i < games.length; i++) {
                        games[i].setBackground(game == i ? panel(0xff24544f) : null);
                        games[i].setTextColor(game == i ? accent : dim);
                        games[i].setSelected(game == i);
                    }
                    categories.setVisibility(game == 2 ? View.VISIBLE : View.GONE);
                    for (int i = 0; i < categories.getChildCount(); i++) {
                        TextView button = (TextView) categories.getChildAt(i);
                        button.setTextColor(section == i ? accent : dim);
                        button.setBackground(section == i ? panel(0xff1b423f) : null);
                        button.setSelected(section == i);
                    }
                    order.setVisibility(game == 0 ? View.VISIBLE : View.GONE);
                    for (int i = 0; i < tabs.size(); i++) {
                        tabs.get(i).setVisibility(game != 0 && i > 2 ? View.GONE : View.VISIBLE);
                        tabs.get(i).setBackground(i == group ? panel(0xff1b423f) : null);
                        tabs.get(i).setTextColor(i == group ? accent : dim);
                        tabs.get(i).setSelected(i == group);
                    }
                    items.clear();
                    String query = filter.getText().toString().trim().toLowerCase(Locale.ROOT);
                    JSONArray rows = game == 0 ? catalog : other[game];
                    for (int i = 0; rows != null && i < rows.length(); i++) {
                        JSONObject item = rows.optJSONObject(i);
                        if (item == null
                                || game == 0
                                        && (!item.optBoolean("installed")
                                                || !Library.valid(item.optString("id")))) continue;
                        String id = item.optString("id");
                        if (game == 2 && item.optInt("section") != section) continue;
                        if (!Games.matches(item, query)) continue;
                        boolean match =
                                switch (group) {
                                    case 1 -> favorite(id);
                                    case 2 -> seen(item) > 0;
                                    case 3 -> item.optBoolean("voiceReady");
                                    case 4 ->
                                            !item.optBoolean("still") && item.optInt("actions") > 0;
                                    case 5 ->
                                            item.optJSONArray("scenes") != null
                                                    && item.optJSONArray("scenes").length() > 1;
                                    case 6 ->
                                            id.contains("_asmr")
                                                    || id.equals(item.optString("asmrScene"));
                                    case 7 -> item.optBoolean("still");
                                    case 8 -> sizes.containsKey(id);
                                    default -> !item.optBoolean("still");
                                };
                        if (match) items.add(item);
                    }
                    if (group == 2 || game == 0 && sort == 3)
                        Collections.sort(items, (a, b) -> Long.compare(seen(b), seen(a)));
                    else if (game == 0 && sort == 1) {
                        java.text.Collator collator = java.text.Collator.getInstance(Locale.CHINA);
                        Collections.sort(
                                items,
                                (a, b) ->
                                        collator.compare(
                                                a.optString("character"),
                                                b.optString("character")));
                    } else if (game == 0 && sort == 2)
                        Collections.sort(
                                items,
                                (a, b) ->
                                        Integer.compare(b.optInt("actions"), a.optInt("actions")));
                    title.setText(
                            (game == 2 ? Games.SECTIONS[section] : group == 7 ? "静态插画" : "动态装束")
                                    + "  "
                                    + items.size()
                                    + " 项");
                    empty.setText(
                            group == 1
                                    ? "点封面上的星标收藏装束"
                                    : group == 2
                                            ? "观看过的装束会显示在这里"
                                            : getString(
                                                    query.isEmpty() && group == 0
                                                            ? R.string.empty_catalog
                                                            : R.string.empty_search));
                    if (game > 0 && items.isEmpty()) {
                        if (loading[game]) empty.setText("正在读取图鉴…");
                        else if (failed[game]) empty.setText("图鉴读取失败，点此重试");
                        else if (group == 0) empty.setText("没有匹配的场景");
                    }
                    if (!items.isEmpty() || game > 0 && loading[game])
                        empty.setOnClickListener(null);
                    else if (group != 0 || !query.isEmpty()) {
                        empty.append(" · 查看全部");
                        empty.setOnClickListener(
                                v -> {
                                    group = 0;
                                    filter.setText("");
                                });
                    } else empty.setOnClickListener(v -> reloadCatalog(true));
                    adapter.notifyDataSetChanged();
                };
        filter.addTextChangedListener(
                new TextWatcher() {
                    public void beforeTextChanged(
                            CharSequence s, int start, int count, int after) {}

                    public void onTextChanged(CharSequence s, int start, int before, int count) {}

                    public void afterTextChanged(Editable s) {
                        refresh.run();
                        gallery.setSelection(0);
                    }
                });
        refresh.run();
        if (game > 0) loadOther(game);
        syncViewer();
        loadSizes();
        refreshIfStale();
        if (requested != null) {
            String origin = requested;
            String target = Library.resolve(catalog, origin, requestedScene);
            requested = requestedScene = null;
            if (target != null) open(target, origin);
            else Toast.makeText(this, "未在当前媒体库找到对应装束或场景", Toast.LENGTH_LONG).show();
        }
    }

    private void applyColumns() {
        int columns = history.getInt("columns", 0);
        gallery.setNumColumns(columns == 0 ? automaticColumns : Math.min(columns, maxColumns));
    }

    private void chooseColumns() {
        String[] options = new String[maxColumns + 1];
        options[0] = "自动布局";
        for (int i = 1; i <= maxColumns; i++) options[i] = i + " 列";
        new AlertDialog.Builder(this)
                .setTitle("图鉴列数")
                .setSingleChoiceItems(
                        options,
                        Math.min(maxColumns, history.getInt("columns", 0)),
                        (dialog, n) -> {
                            history.edit().putInt("columns", n).apply();
                            int pos = gallery.getFirstVisiblePosition();
                            applyColumns();
                            refresh.run();
                            gallery.setSelection(pos);
                            dialog.dismiss();
                        })
                .show();
    }

    private void loadOther(int target) {
        if (loading[target]) return;
        loading[target] = true;
        lastCheck = android.os.SystemClock.elapsedRealtime();
        refresh.run();
        Library client = library;
        io.execute(
                () -> {
                    JSONArray result = null;
                    try {
                        result = Games.load(client, target);
                        client.refreshCovers();
                    } catch (Exception ignored) {
                        /* missing covers still allow selection */
                    }
                    JSONArray rows = result;
                    runOnUiThread(
                            () -> {
                                if (isDestroyed() || client != library) return;
                                loading[target] = false;
                                failed[target] = rows == null;
                                if (client.expired()) {
                                    endExpiredSession();
                                    return;
                                }
                                if (rows != null) other[target] = rows;
                                if (game != target) return;
                                resetThumbnails();
                                refresh.run();
                                if (restorePosition > 0) {
                                    gallery.setSelection(restorePosition);
                                    restorePosition = 0;
                                }
                            });
                });
    }

    private void refreshIfStale() {
        if (!opened
                && reload != null
                && android.os.SystemClock.elapsedRealtime() - lastCheck >= 300_000)
            reloadCatalog(false);
    }

    private void reloadCatalog(boolean manual) {
        if (library == null || !reload.isEnabled() || io.isShutdown()) return;
        if (manual) syncViewer();
        if (game > 0) {
            loadOther(game);
            return;
        }
        Library client = library;
        lastCheck = android.os.SystemClock.elapsedRealtime();
        reload.setEnabled(false);
        reload.setText(R.string.catalog_loading);
        io.execute(
                () -> {
                    JSONArray rows = null;
                    try {
                        rows = client.catalog();
                    } catch (Exception ignored) {
                        // Preserve the last usable catalog across a temporary network outage.
                    }
                    JSONArray result = rows;
                    runOnUiThread(
                            () -> {
                                if (isDestroyed()
                                        || isFinishing()
                                        || client != library
                                        || session == null
                                        || session.client != client) return;
                                reload.setEnabled(true);
                                reload.setText(R.string.catalog_reload);
                                if (client.expired()) {
                                    if (!galleryPaused) endExpiredSession();
                                    return;
                                }
                                if (result == null) {
                                    if (manual)
                                        Toast.makeText(
                                                        this,
                                                        R.string.catalog_reload_failed,
                                                        Toast.LENGTH_SHORT)
                                                .show();
                                    return;
                                }
                                catalog = result;
                                session = new Session(client, result);
                                resetThumbnails();
                                refresh.run();
                                loadSizes();
                                if (manual && !galleryPaused) {
                                    int count = client.previewCount();
                                    Toast.makeText(
                                                    this,
                                                    count == 0
                                                            ? getString(
                                                                    R.string.catalog_without_covers)
                                                            : getString(
                                                                    R.string.catalog_with_covers,
                                                                    count),
                                                    Toast.LENGTH_SHORT)
                                            .show();
                                }
                            });
                });
    }

    private void endExpiredSession() {
        Library.forget(this);
        disconnect();
        login();
        Toast.makeText(this, "登录已失效，请重新连接媒体库", Toast.LENGTH_LONG).show();
    }

    private void resetThumbnails() {
        thumbnailGeneration++;
        fetching.clear();
        absent.clear();
        retried.clear();
        covers.evictAll();
    }

    private void open(String id) {
        open(id, id);
    }

    private void open(String id, String initial) {
        opened = true;
        MotionActivity.open(this, library, id, initial);
    }

    private void loadSizes() {
        Library client = library;
        JSONArray rows = catalog;
        io.execute(
                () -> {
                    Map<String, Long> found = new HashMap<>();
                    for (int i = 0;
                            i < rows.length() && !Thread.currentThread().isInterrupted();
                            i++) {
                        JSONObject row = rows.optJSONObject(i);
                        if (!Library.dynamic(row)) continue;
                        String key = row.optString("id");
                        long bytes = client.outfitBytes(key);
                        if (bytes > 0) found.put(key, bytes);
                    }
                    runOnUiThread(
                            () -> {
                                if (isDestroyed() || client != library) return;
                                sizes.clear();
                                sizes.putAll(found);
                                refresh.run();
                            });
                });
    }

    private void manageOutfit(String id, String title) {
        Library client = library;
        long bytes = sizes.containsKey(id) ? sizes.get(id) : 0;
        new AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(
                        String.format(
                                Locale.ROOT,
                                "本机缓存 %.1f MiB。仅清除此场景已下载的文件，保留收藏和镜头。打开时仍需联网验证。",
                                bytes / 1048576.0))
                .setNegativeButton("取消", null)
                .setPositiveButton(
                        "清除此场景",
                        (d, n) -> {
                            gallery.setEnabled(false);
                            io.execute(
                                    () -> {
                                        client.clearOutfit(id);
                                        long left = client.outfitBytes(id);
                                        runOnUiThread(
                                                () -> {
                                                    if (isDestroyed() || client != library) return;
                                                    if (left == 0) sizes.remove(id);
                                                    else sizes.put(id, left);
                                                    covers.remove(id);
                                                    absent.remove(id);
                                                    gallery.setEnabled(true);
                                                    refresh.run();
                                                    Toast.makeText(
                                                                    this,
                                                                    left == 0
                                                                            ? "缓存已清理"
                                                                            : "部分文件仍在使用",
                                                                    Toast.LENGTH_SHORT)
                                                            .show();
                                                });
                                    });
                        })
                .show();
    }

    private boolean favorite(String id) {
        return history.getBoolean("star." + id, false);
    }

    private long seen(JSONObject item) {
        return history.getLong("seen." + item.optString("id"), 0);
    }

    private final class Card extends LinearLayout {
        private final TextView star, name, subtitle;
        private final ImageView image;
        private final FrameLayout top;
        private String id;

        Card() {
            super(LibraryActivity.this);
            setOrientation(VERTICAL);
            setBackground(panel(surface));
            setClipToOutline(true);
            top = new FrameLayout(LibraryActivity.this);
            image = new ImageView(LibraryActivity.this);
            image.setScaleType(ImageView.ScaleType.CENTER_CROP);
            top.addView(image, new FrameLayout.LayoutParams(-1, -1));
            star = label("", 24, ink);
            star.setGravity(Gravity.CENTER);
            star.setBackground(panel(0x72101a26));
            star.setFocusable(false);
            top.addView(
                    star, new FrameLayout.LayoutParams(dp(48), dp(48), Gravity.TOP | Gravity.END));
            star.setOnClickListener(
                    v -> {
                        library.setFavorite(id, !favorite(id));
                        syncViewer();
                        refresh.run();
                    });
            addView(
                    top,
                    -1,
                    dp(getResources().getConfiguration().screenWidthDp >= 660 ? 131 : 100));
            name = label("", 16, ink);
            subtitle = label("", 12, dim);
            name.setTypeface(Typeface.DEFAULT_BOLD);
            for (TextView t : new TextView[] {name, subtitle}) {
                t.setSingleLine();
                t.setEllipsize(TextUtils.TruncateAt.END);
                addView(t);
            }
            name.setPadding(dp(12), dp(12), dp(10), 0);
            subtitle.setPadding(dp(12), dp(5), dp(8), dp(12));
        }

        void bind(JSONObject item) {
            id = item.optString("id");
            int width = gallery.getColumnWidth();
            if (width > 0)
                top.getLayoutParams().height =
                        id.startsWith("bd2-costume/") ? width : Math.round(width * 450f / 640);
            boolean small = width < dp(154);
            star.getLayoutParams().width = star.getLayoutParams().height = dp(small ? 38 : 48);
            star.setTextSize(small ? 19 : 24);
            name.setTextSize(small ? 13 : 16);
            String character = item.optString("character", "交错画廊");
            name.setText(item.optString("name"));
            String detail =
                    id.contains("_asmr") || id.equals(item.optString("asmrScene"))
                            ? "ASMR"
                            : getString(
                                    item.optBoolean("voiceReady")
                                            ? R.string.action_count_voice
                                            : R.string.action_count,
                                    item.optInt("actions"));
            subtitle.setText(
                    getString(
                            sizes.containsKey(id)
                                    ? R.string.card_detail_cached
                                    : R.string.card_detail,
                            character,
                            detail));
            if (game == 1) subtitle.setText(character);
            if (game == 2)
                subtitle.setText(
                        section == 0
                                ? character + " · 场景 " + id.replace("bd2/illust_dating", "")
                                : character);
            if (item.optBoolean("still")) subtitle.setText(character + " · 静态插画");
            setContentDescription(name.getText() + " " + subtitle.getText());
            int[] tones = {0xff234456, 0xff42405e, 0xff215055, 0xff593c4c, 0xff263e62};
            image.setBackground(
                    new GradientDrawable(
                            GradientDrawable.Orientation.TL_BR,
                            new int[] {
                                tones[(character.hashCode() & 0x7fffffff) % tones.length],
                                0xff12212e
                            }));
            star.setText(favorite(id) ? "★" : "☆");
            star.setTextColor(favorite(id) ? 0xffffd783 : ink);
            star.setContentDescription((favorite(id) ? "取消收藏 " : "收藏 ") + name.getText());
            image.setImageBitmap(covers.get(id));
            loadCover(id);
        }
    }

    private void loadCover(String id) {
        if (galleryPaused
                || covers.get(id) != null
                || absent.contains(id)
                || fetching.contains(id)
                || thumbnails.isShutdown()) return;
        Library client = library;
        fetching.add(id);
        int generation = thumbnailGeneration;
        thumbnails.execute(
                () -> {
                    if (generation != thumbnailGeneration) return;
                    Bitmap image = null;
                    try {
                        java.io.File path = client.thumbnail(id);
                        if (path.isFile()) image = BitmapFactory.decodeFile(path.getAbsolutePath());
                    } catch (Exception ignored) {
                    }
                    Bitmap result = image;
                    runOnUiThread(
                            () -> {
                                if (generation != thumbnailGeneration
                                        || isDestroyed()
                                        || library != client) return;
                                fetching.remove(id);
                                if (client.expired()) {
                                    if (!galleryPaused && !opened) endExpiredSession();
                                    return;
                                }
                                if (result != null) {
                                    covers.put(id, result);
                                    // A full grid rebind can evict and re-request the first tile
                                    // before the last one finishes on wide tablets.
                                    for (int i = 0; i < gallery.getChildCount(); i++) {
                                        if (gallery.getChildAt(i) instanceof Card tile
                                                && id.equals(tile.id)) {
                                            tile.image.setImageBitmap(result);
                                            break;
                                        }
                                    }
                                } else if (client.hasRemoteCover(id) && retried.add(id)) {
                                    // Retry once, only while this outfit is still on screen.
                                    // An unlisted local cover is not a network failure.
                                    absent.add(id);
                                    gallery.postDelayed(
                                            () -> {
                                                if (generation != thumbnailGeneration
                                                        || client != library
                                                        || isDestroyed()
                                                        || isFinishing()) return;
                                                absent.remove(id);
                                                for (int i = 0; i < gallery.getChildCount(); i++) {
                                                    if (gallery.getChildAt(i) instanceof Card tile
                                                            && id.equals(tile.id)) {
                                                        loadCover(id);
                                                        break;
                                                    }
                                                }
                                            },
                                            1500);
                                } else absent.add(id);
                            });
                });
    }

    private static final int PICK_PREVIEWS = 319;
    private Library importing;

    @Override
    protected void onActivityResult(int request, int result, android.content.Intent data) {
        super.onActivityResult(request, result, data);
        if (request != PICK_PREVIEWS) return;
        Library client = importing;
        importing = null;
        if (result != RESULT_OK
                || client == null
                || library != client
                || data == null
                || data.getData() == null
                || !"content".equals(data.getData().getScheme())) return;
        JSONArray rows = catalog;
        android.net.Uri source = data.getData();
        Toast.makeText(this, "正在校验封面包", Toast.LENGTH_SHORT).show();
        io.execute(
                () -> {
                    int count = 0;
                    try (java.io.InputStream input = getContentResolver().openInputStream(source)) {
                        if (input != null) count = client.importPreviews(input, rows);
                    } catch (Exception ignored) {
                    }
                    int installed = count;
                    runOnUiThread(
                            () -> {
                                if (isDestroyed() || client != library) return;
                                resetThumbnails();
                                refresh.run();
                                Toast.makeText(
                                                this,
                                                installed == 0
                                                        ? "未能导入，请检查封面包和当前媒体库"
                                                        : "已导入 " + installed + " 张封面",
                                                Toast.LENGTH_LONG)
                                        .show();
                            });
                });
    }

    private void manageStorage() {
        Library client = library;
        io.execute(
                () -> {
                    long mb = client.cacheBytes() / 1048576;
                    runOnUiThread(
                            () -> {
                                if (isDestroyed() || library != client) return;
                                new AlertDialog.Builder(this)
                                        .setTitle("本机缓存 · " + mb + " MiB")
                                        .setMessage(
                                                "封面默认从服务器按需获取，也可导入本地"
                                                        + " ZIP。清理仅移除当前账号的骨骼、贴图、封面和语音，保留收藏和观看记录。")
                                        .setNeutralButton(
                                                "导入封面包",
                                                (dialog, which) -> {
                                                    importing = client;
                                                    startActivityForResult(
                                                            new android.content.Intent(
                                                                            android.content.Intent
                                                                                    .ACTION_OPEN_DOCUMENT)
                                                                    .addCategory(
                                                                            android.content.Intent
                                                                                    .CATEGORY_OPENABLE)
                                                                    .setType("application/zip"),
                                                            PICK_PREVIEWS);
                                                })
                                        .setNegativeButton("取消", null)
                                        .setPositiveButton(
                                                "清理缓存",
                                                (dialog, which) -> {
                                                    gallery.setEnabled(false);
                                                    io.execute(
                                                            () -> {
                                                                client.clearCache();
                                                                long remaining =
                                                                        client.cacheBytes();
                                                                runOnUiThread(
                                                                        () -> {
                                                                            if (isDestroyed()
                                                                                    || library
                                                                                            != client)
                                                                                return;
                                                                            gallery.setEnabled(
                                                                                    true);
                                                                            resetThumbnails();
                                                                            sizes.clear();
                                                                            refresh.run();
                                                                            Toast.makeText(
                                                                                            this,
                                                                                            remaining
                                                                                                            == 0
                                                                                                    ? "缓存已清理"
                                                                                                    : "部分文件仍在使用",
                                                                                            Toast
                                                                                                    .LENGTH_SHORT)
                                                                                    .show();
                                                                        });
                                                            });
                                                })
                                        .show();
                            });
                });
    }

    @Override
    protected void onStop() {
        super.onStop();
        syncHandler.removeCallbacks(pollViewer);
        // The gallery is hidden. Keep files on disk, drop bitmap
        // references and discard any late results from the hidden gallery.
        if (gallery != null) {
            galleryPaused = true;
            resetThumbnails();
            for (int i = 0; i < gallery.getChildCount(); i++)
                if (gallery.getChildAt(i) instanceof Card card) card.image.setImageDrawable(null);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        boolean returning = galleryPaused;
        galleryPaused = false;
        if (library != null
                && (session == null || library != session.client || library.expired())) {
            if (session != null && library == session.client && library.expired()) {
                endExpiredSession();
                return;
            }
            disconnect();
            login();
        } else if ((opened || returning) && refresh != null) {
            opened = false;
            syncViewer();
            loadSizes();
            absent.clear();
            refresh.run();
        }
        refreshIfStale();
    }

    private void disconnect() {
        if (library != null) {
            if (session != null && library == session.client) session = null;
            library.cancel();
            MotionActivity.disconnect(library);
        }
        resetThumbnails();
        sizes.clear();
        refresh = null;
        tabs.clear();
        group = game = 0;
        Arrays.fill(other, null);
        Arrays.fill(loading, false);
        Arrays.fill(failed, false);
        opened = false;
        library = null;
        catalog = null;
        filter = null;
        gallery = null;
        reload = null;
    }

    @Override
    protected void onDestroy() {
        covers.evictAll();
        syncHandler.removeCallbacks(pollViewer);
        syncIO.shutdownNow();
        thumbnails.shutdownNow();
        io.shutdownNow();
        super.onDestroy();
    }
}
