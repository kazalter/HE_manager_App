package com.hemanager.mobile;

import android.view.Window;
import androidx.activity.ComponentActivity;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.view.Gravity;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

import com.davemorrissey.labs.subscaleview.ImageSource;
import com.davemorrissey.labs.subscaleview.SubsamplingScaleImageView;

import com.hemanager.mobile.data.media.PhotoPlaylist;

import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;
import androidx.viewpager2.widget.ViewPager2;
import android.view.ViewGroup;

public class MangaActivity extends ComponentActivity {
    private static final int COLOR_BG = Color.BLACK;
    private static final int MODE_PAGE = 0;
    private static final int MODE_SCROLL = 1;
    private static final String READER_PAGE = "reader_page";
    private String readingModePreference() {
        return "image".equals(mediaType) ? "photo_viewer_mode" : PREF_READING_MODE;
    }
    private static final String PREF_READING_MODE = "viewer_reading_mode";

    private String serverUrl;
    private String token;
    private int id;
    private String mediaType;
    private PhotoPlaylist photoPlaylist;
    private int page = 0;
    private int totalPages = 1;
    private int loadGeneration = 0;
    private int lastSavedServerProgress = -1;
    private int readingMode = MODE_PAGE;
    private boolean restartFromBeginning = false;
    private boolean progressReady = false;
    private boolean restoringScroll = false;
    private static final int PREFETCH_MAX_IN_FLIGHT = 3;
    private static final float SCROLL_HIGH_QUALITY_ZOOM = 2.15f;
    private static final int SCROLL_MAX_DECODE_WIDTH = 3200;
    /**
     * 连续滚动模式下"常规质量"的解码宽度倍率。
     *
     * 原来是 2.0——每页都按屏宽两倍解码，1080p 手机上一张长条漫画页就是
     * 2160×3000 的 RGB_565 位图（约 13MB），再叠加前后 8 页预取，几乎必然
     * 把 LruCache 打穿并反复重解码。实际显示宽度只有屏宽，1.25 倍已经足够
     * 覆盖轻微缩放；真正放大到 {@link #SCROLL_HIGH_QUALITY_ZOOM} 以上时，
     * {@link #refreshVisibleContinuousPagesForZoom} 会把可见页按 3 倍重解一次。
     */
    private static final float SCROLL_BASE_DECODE_MULTIPLIER = 1.25f;
    /** 本地图片缓存目录的容量上限，超出后按最后访问时间淘汰。 */
    private static final long IMAGE_DISK_CACHE_BUDGET_BYTES = 512L * 1024L * 1024L;
    /** 进度上报防抖窗口：连续翻页时只在停下来之后发一次 PATCH。 */
    private static final long PROGRESS_SAVE_DEBOUNCE_MS = 900L;
    /** 页高缓存单独放一个 prefs 文件，不再污染 he_manager 主配置。 */
    private static final String PREFS_PAGE_SIZES = "he_manager_page_sizes";

    private final Set<Integer> prefetchInFlight = new HashSet<>();
    private final Map<Integer, Object> pageDownloadLocks = new ConcurrentHashMap<>();
    private final Map<Integer, Integer> bitmapDecodeWidths = new ConcurrentHashMap<>();
    private LruCache<Integer, Bitmap> bitmapCache;

    /**
     * 图片下载 / 解码线程池。
     *
     * 之前翻页模式用的是 {@code AsyncTask.execute()}，即 **全局串行** 执行器：
     * 所有页面的下载排成一条队，还和进度上报、总页数请求共用同一条队列。
     * 一页卡在 30 秒读超时，后面每一页和每一次进度保存都得等它。
     * 换成独立线程池后各页并行，且与网络上报互不阻塞。
     */
    private final ExecutorService ioExecutor = Executors.newFixedThreadPool(3, runnable -> {
        Thread thread = new Thread(runnable, "manga-io");
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        return thread;
    });
    /** 进度上报单独一条线，保证不会被图片下载堵住。 */
    private final ExecutorService netExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "manga-net");
        thread.setPriority(Thread.NORM_PRIORITY - 1);
        return thread;
    });
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Runnable progressSaveTask = () -> postProgressToServer(currentProgress());

    private FrameLayout root;
    private ViewPager2 pager;
    private WebtoonZoomLayout zoomLayout;
    private RecyclerView continuousRecycler;
    private ContinuousAdapter continuousAdapter;
    private ReaderControls controls;
    private boolean readerReady;
    private int scrollRequest;
    private int lastPrefetchCenter = RecyclerView.NO_POSITION;

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) enterFullscreen();
    }

    private void enterFullscreen() {
        Window window = getWindow();
        WindowInsetsControllerCompat bars = WindowCompat.getInsetsController(window, window.getDecorView());
        bars.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        bars.hide(WindowInsetsCompat.Type.systemBars());
    }

    @Override
    protected void onCreate(Bundle bundle) {
        super.onCreate(bundle);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        getWindow().setStatusBarColor(COLOR_BG);
        getWindow().setNavigationBarColor(COLOR_BG);

        int cacheSize = (int) Math.max(8L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 4);
        bitmapCache = new LruCache<Integer, Bitmap>(cacheSize) {
            @Override
            protected int sizeOf(Integer key, Bitmap value) {
                return value == null ? 0 : value.getByteCount();
            }

            @Override
            protected void entryRemoved(boolean evicted, Integer key, Bitmap oldValue, Bitmap newValue) {
                if (key != null && newValue == null) bitmapDecodeWidths.remove(key);
            }
        };

        serverUrl = ApiClient.trimSlash(getIntent().getStringExtra("server_url"));
        token = getIntent().getStringExtra("token");
        id = getIntent().getIntExtra("id", 0);
        mediaType = getIntent().getStringExtra("media_type");
        if ("manga".equals(mediaType) && id > 0) {
            viewing = new ViewingTracker(new ApiClient(serverUrl, token), id, true);
        }
        setTitle(getIntent().getStringExtra("title"));
        readingMode = getSharedPreferences("he_manager", MODE_PRIVATE).getInt(readingModePreference(), MODE_PAGE);
        page = Math.max(0, getIntent().getIntExtra("progress", 0));
        lastSavedServerProgress = page;

        restartFromBeginning = getIntent().getBooleanExtra("restart", false);
        if (restartFromBeginning) {
            page = 0;
            lastSavedServerProgress = -1;
            getSharedPreferences("he_manager", MODE_PRIVATE)
                .edit()
                .remove("progress_" + id)
                .apply();
        }

        pager = new ViewPager2(this);
        pager.setBackgroundColor(COLOR_BG);
        pager.setOffscreenPageLimit(1);
        pager.registerOnPageChangeCallback(new ViewPager2.OnPageChangeCallback() {
            @Override
            public void onPageSelected(int position) {
                if (!readerReady || readingMode != MODE_PAGE) return;
                if (page != position) {
                    page = position;
                    saveProgressToServer(false);
                    syncControls();
                    pager.post(() -> {
                        if (readerReady && readingMode == MODE_PAGE && page == position) prefetchPagesAround(position);
                    });
                }
            }
        });

        continuousRecycler = new RecyclerView(this);
        continuousRecycler.setBackgroundColor(COLOR_BG);
        LinearLayoutManager continuousLayout = new LinearLayoutManager(this);
        continuousLayout.setInitialPrefetchItemCount(4);
        continuousRecycler.setLayoutManager(continuousLayout);
        continuousRecycler.setOverScrollMode(View.OVER_SCROLL_NEVER);
        continuousRecycler.setItemAnimator(null);
        continuousRecycler.setItemViewCacheSize(2);
        continuousRecycler.addOnScrollListener(new RecyclerView.OnScrollListener() {
            @Override
            public void onScrolled(@NonNull RecyclerView rv, int dx, int dy) {
                if (readingMode != MODE_SCROLL || !readerReady) return;
                if (Math.abs(dy) > 2 && rv.getScrollState() == RecyclerView.SCROLL_STATE_DRAGGING) controls.hide();
                updatePageFromScroll();
                LinearLayoutManager lm = (LinearLayoutManager) rv.getLayoutManager();
                if (lm != null) {
                    int last = lm.findLastVisibleItemPosition();
                    if (last != RecyclerView.NO_POSITION) {
                        prefetchPagesAround(last);
                    }
                }
            }
        });

        zoomLayout = new WebtoonZoomLayout(this);
        zoomLayout.setBackgroundColor(COLOR_BG);
        zoomLayout.setRecyclerView(continuousRecycler);
        zoomLayout.setOnSingleTapListener(() -> {
            updatePageFromScroll();
            showControls();
        });
        zoomLayout.setOnZoomSettledListener(scale -> {
            updatePageFromScroll();
            syncControls();
            if (readingMode == MODE_SCROLL && scale >= SCROLL_HIGH_QUALITY_ZOOM) {
                refreshVisibleContinuousPagesForZoom();
            }
        });
        zoomLayout.addView(continuousRecycler, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        zoomLayout.setVisibility(View.GONE);

        root = new FrameLayout(this);
        root.setBackgroundColor(COLOR_BG);
        root.addView(pager, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        root.addView(zoomLayout, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));

        String readerTitle = getTitle() == null ? "" : getTitle().toString();
        ReaderChapterSource chapters = "manga".equals(mediaType)
                ? new ReaderChapterSource(new ApiClient(serverUrl, token), id, readerTitle) : null;
        controls = new ReaderControls(readerTitle, chapters, new ReaderControls.Actions() {
            @Override public void back() { finish(); }
            @Override public void chapter(int book, String title, int index) {
                if (book == id) {
                    jumpToPage(index);
                    return;
                }
                startActivity(new android.content.Intent(MangaActivity.this, MangaActivity.class)
                        .putExtra("server_url", serverUrl).putExtra("token", token)
                        .putExtra("media_type", "manga").putExtra("id", book)
                        .putExtra("title", title).putExtra("progress", index)
                        .putExtra("chapter_jump", true));
                finish();
            }
            @Override public void mode(boolean continuous) { setReadingMode(continuous ? MODE_SCROLL : MODE_PAGE); }
            @Override public void jump(int index) { jumpToPage(index); }
            @Override public void resetZoom() { zoomLayout.resetZoom(true); }
        });
        root.addView(controls.create(this), new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        setContentView(root);
        enterFullscreen();
        trimImageDiskCache();
        loadPageCount(bundle);
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        super.onSaveInstanceState(state);
        if (readerReady) {
            updatePageFromScroll();
            state.putInt(READER_PAGE, page);
        }
    }

    private void loadPageCount(Bundle state) {
        if (!"manga".equals(mediaType)) {
            photoPlaylist = PhotoPlaylist.fromIntent(getIntent(), id, serverUrl, token);
            totalPages = photoPlaylist.getTotal();
            page = photoPlaylist.startIndex(id);
            if (state != null && state.containsKey(READER_PAGE)) {
                page = Math.max(0, Math.min(totalPages - 1, state.getInt(READER_PAGE)));
            }
            renderReadingMode();
            return;
        }
        final boolean restoring = state != null && state.containsKey(READER_PAGE);
        final int fallbackPage = restoring ? state.getInt(READER_PAGE) : page;
        final boolean explicitStart = restartFromBeginning || getIntent().getBooleanExtra("chapter_jump", false);
        TextView status = new TextView(this);
        status.setGravity(Gravity.CENTER);
        status.setTextColor(0xFFDFDCF6);
        status.setText("正在打开漫画…");
        root.addView(status);
        ioExecutor.execute(() -> {
            ApiClient client = new ApiClient(serverUrl, token);
            int pages = 0;
            int start = fallbackPage;
            try {
                pages = client.getJsonObject("/mobile/manga/" + id + "/pages").optInt("total_pages", 0);
                if (pages > 0 && !explicitStart && !restoring) {
                    start = client.getJsonObject("/mobile/media/" + id).optInt("progress", fallbackPage);
                }
            } catch (Exception ignored) {
                // A failed progress lookup should not prevent reading downloaded pages.
            }
            int count = pages;
            int initial = start;
            mainHandler.post(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (count <= 0) {
                    // Don't overwrite the saved position with page zero after a network failure.
                    status.setText("无法获取漫画页数，点按重试");
                    status.setOnClickListener(v -> {
                        root.removeView(status);
                        loadPageCount(state);
                    });
                    return;
                }
                root.removeView(status);
                totalPages = count;
                page = Math.max(0, Math.min(count - 1, initial));
                progressReady = true;
                lastSavedServerProgress = explicitStart && !restoring ? -1 : page;
                renderReadingMode();
                if (explicitStart && !restoring) saveProgressToServer(true);
            });
        });
    }

    private File cachedImageFile(int pageIndex) throws Exception {
        String path;
        String key;
        if ("manga".equals(mediaType)) {
            path = "/mobile/manga/" + id + "/page/" + pageIndex;
            key = "media_" + id + "_page_" + pageIndex + ".img";
        } else {
            int targetId = photoPlaylist.idAt(pageIndex);
            path = "/mobile/stream/" + targetId;
            key = "media_" + targetId + "_image.img";
        }
        String url = serverUrl + path + "?" + ApiClient.tokenQuery(token);
        File dir = new File(getCacheDir(), "viewer-images");
        if (!dir.exists() && !dir.mkdirs() && !dir.isDirectory()) {
            throw new RuntimeException("Cannot create image cache");
        }
        File file = new File(dir, key);
        if (file.exists() && file.length() > 0) return file;

        Object lock = pageDownloadLocks.computeIfAbsent(pageIndex, k -> new Object());
        synchronized (lock) {
            if (file.exists() && file.length() > 0) return file;

            File temp = new File(dir, key + "." + System.nanoTime() + ".tmp");
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            conn.setConnectTimeout(8000);
            conn.setReadTimeout(30000);
            conn.setRequestProperty("Accept", "image/*,*/*");
            try {
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    throw new RuntimeException("HTTP " + code);
                }
                try (InputStream in = conn.getInputStream();
                     FileOutputStream out = new FileOutputStream(temp)) {
                    byte[] buffer = new byte[32 * 1024];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        out.write(buffer, 0, read);
                    }
                }
            } catch (Exception e) {
                if (temp.exists()) temp.delete();
                throw e;
            } finally {
                conn.disconnect();
            }

            if (file.exists() && file.length() > 0) {
                temp.delete();
                return file;
            }
            if (!temp.renameTo(file)) {
                if (file.exists() && file.length() > 0) {
                    temp.delete();
                    return file;
                }
                temp.delete();
                throw new RuntimeException("Cannot save image cache");
            }
            return file;
        }
    }

    private void renderReadingMode() {
        boolean firstOpen = !readerReady;
        readerReady = false;
        lastPrefetchCenter = RecyclerView.NO_POSITION;
        int target = page;
        if (readingMode == MODE_SCROLL) {
            pager.setVisibility(View.GONE);
            pager.setAdapter(null);
            zoomLayout.setVisibility(View.VISIBLE);
            loadGeneration++;
            zoomLayout.resetZoom(false);
            continuousAdapter = new ContinuousAdapter();
            continuousRecycler.setAdapter(continuousAdapter);
            scrollToPage(target);
        } else {
            loadGeneration++;
            scrollRequest++;
            restoringScroll = false;
            zoomLayout.stopMotion();
            continuousRecycler.setAdapter(null);
            continuousAdapter = null;
            zoomLayout.setVisibility(View.GONE);
            pager.setVisibility(View.VISIBLE);
            pager.setAdapter(new MangaPagerAdapter());
            pager.setCurrentItem(target, false);
        }
        readerReady = true;
        syncControls();
        if (firstOpen && "manga".equals(mediaType)) controls.show();
    }

    private void setReadingMode(int mode) {
        if (readingMode == mode) {
            return;
        }
        if (mode == MODE_PAGE) {
            updatePageFromScroll();
        }
        readingMode = mode;
        getSharedPreferences("he_manager", MODE_PRIVATE)
                .edit()
                .putInt(readingModePreference(), readingMode)
                .apply();
        renderReadingMode();
    }

    private void scrollToPage(int target) {
        LinearLayoutManager lm = (LinearLayoutManager) continuousRecycler.getLayoutManager();
        if (lm == null) return;
        zoomLayout.stopMotion();
        restoringScroll = true;
        int request = ++scrollRequest;
        lm.scrollToPositionWithOffset(target, 0);
        continuousRecycler.getViewTreeObserver().addOnPreDrawListener(new android.view.ViewTreeObserver.OnPreDrawListener() {
            @Override public boolean onPreDraw() {
                continuousRecycler.getViewTreeObserver().removeOnPreDrawListener(this);
                if (request == scrollRequest) restoringScroll = false;
                return true;
            }
        });
    }

    private void updatePageFromScroll() {
        if (!readerReady || readingMode != MODE_SCROLL || restoringScroll) return;
        // RecyclerView coordinates are unscaled. A short neighbouring strip can
        // have a closer centre than the tall page covering the centre of the screen.
        float middle = continuousRecycler.getHeight() / (2f * zoomLayout.getCurrentScale());
        View child = continuousRecycler.findChildViewUnder(continuousRecycler.getWidth() / 2f, middle);
        if (child == null) return;
        int position = continuousRecycler.getChildAdapterPosition(child);
        if (position == RecyclerView.NO_POSITION) return;
        if (!continuousRecycler.canScrollVertically(1) && continuousRecycler.canScrollVertically(-1)) {
            position = totalPages - 1;
        }
        if (position != page) {
            page = position;
            saveProgressToServer(false);
            syncControls();
        }
    }

    private void refreshVisibleContinuousPagesForZoom() {
        if (continuousRecycler == null || continuousAdapter == null || readingMode != MODE_SCROLL) return;
        LinearLayoutManager lm = (LinearLayoutManager) continuousRecycler.getLayoutManager();
        if (lm == null) return;
        int first = lm.findFirstVisibleItemPosition();
        int last = lm.findLastVisibleItemPosition();
        if (first == RecyclerView.NO_POSITION || last == RecyclerView.NO_POSITION) return;
        int desiredWidth = targetScrollDecodeWidth(readerViewportWidth(), zoomLayout.getCurrentScale());
        for (int i = first; i <= last; i++) {
            Integer cachedWidth = bitmapDecodeWidths.get(i);
            if (cachedWidth == null || cachedWidth < desiredWidth * 0.90f) {
                continuousAdapter.notifyItemChanged(i, "zoom-quality");
            }
        }
    }

    private void syncControls() {
        if (readerReady) controls.update(page, totalPages, readingMode == MODE_SCROLL, zoomLayout.getCurrentScale());
    }

    private void showControls() {
        if (!readerReady) return;
        syncControls();
        controls.toggle();
    }

    private void jumpToPage(int index) {
        if (!readerReady) return;
        int target = Math.max(0, Math.min(index, totalPages - 1));
        if (readingMode == MODE_PAGE) {
            pager.setCurrentItem(target, false);
        } else {
            page = target;
            scrollToPage(target);
            syncControls();
            saveProgressToServer(false);
        }
    }

    private int dp(int value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private ViewingTracker viewing;
    private final Runnable sampleReading = new Runnable() {
        @Override public void run() {
            if (viewing == null) return;
            viewing.page(visibleLoadedPage(), totalPages);
            mainHandler.postDelayed(this, 500);
        }
    };

    private int visibleLoadedPage() {
        if (!readerReady || restoringScroll || !hasWindowFocus()) return -1;
        if (readingMode == MODE_SCROLL) {
            RecyclerView.ViewHolder holder = continuousRecycler.findViewHolderForAdapterPosition(page);
            if (holder instanceof ContinuousAdapter.PageHolder) {
                ImageView image = ((ContinuousAdapter.PageHolder) holder).imageView;
                if (image.isShown() && image.getDrawable() != null && image.getGlobalVisibleRect(new android.graphics.Rect())) return page;
            }
        } else if (pager.getScrollState() == ViewPager2.SCROLL_STATE_IDLE && pager.getChildAt(0) instanceof RecyclerView) {
            RecyclerView.ViewHolder holder = ((RecyclerView) pager.getChildAt(0)).findViewHolderForAdapterPosition(page);
            if (holder instanceof MangaPagerAdapter.ViewHolder) {
                SubsamplingScaleImageView image = ((MangaPagerAdapter.ViewHolder) holder).imageView;
                if (image.isShown() && image.isReady() && image.getGlobalVisibleRect(new android.graphics.Rect())) return page;
            }
        }
        return -1;
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (viewing != null) viewing.interact();
        return super.dispatchTouchEvent(event);
    }

    @Override protected void onResume() {
        super.onResume();
        if (viewing != null) mainHandler.post(sampleReading);
    }

    @Override
    protected void onPause() {
        mainHandler.removeCallbacks(sampleReading);
        if (viewing != null) viewing.interrupt();
        super.onPause();
        updatePageFromScroll();
        // 防抖中的那一次要立刻落盘，别等窗口过期。
        mainHandler.removeCallbacks(progressSaveTask);
        saveProgressToServer(true);
    }

    @Override
    protected void onDestroy() {
        readerReady = false;
        progressReady = false;
        loadGeneration++;
        mainHandler.removeCallbacksAndMessages(null);
        synchronized (prefetchInFlight) {
            prefetchInFlight.clear();
        }
        ioExecutor.shutdownNow();
        netExecutor.shutdown();
        if (bitmapCache != null) bitmapCache.evictAll();
        super.onDestroy();
    }

    /**
     * 裁剪本地图片缓存。
     *
     * {@code viewer-images} 之前只写不删：看过的每一页都永久留在设备上，一个
     * 大漫画库能轻松堆到几个 GB。启动时在后台按最后修改时间淘汰到
     * {@link #IMAGE_DISK_CACHE_BUDGET_BYTES} 以内。
     */
    private void trimImageDiskCache() {
        ioExecutor.execute(() -> {
            try {
                File dir = new File(getCacheDir(), "viewer-images");
                File[] files = dir.listFiles();
                if (files == null || files.length == 0) return;
                long total = 0L;
                List<File> candidates = new ArrayList<>(Arrays.asList(files));
                for (File file : candidates) total += file.length();
                if (total <= IMAGE_DISK_CACHE_BUDGET_BYTES) return;
                Comparator<File> oldestFirst = (a, b) -> Long.compare(a.lastModified(), b.lastModified());
                candidates.sort(oldestFirst);
                for (File file : candidates) {
                    if (total <= IMAGE_DISK_CACHE_BUDGET_BYTES) break;
                    long size = file.length();
                    if (file.delete()) total -= size;
                }
            } catch (Exception ignored) {
            }
        });
    }

    private int currentProgress() {
        return Math.max(0, Math.min(page, Math.max(0, totalPages - 1)));
    }

    /**
     * 上报阅读进度。
     *
     * 非强制调用走 {@link #PROGRESS_SAVE_DEBOUNCE_MS} 防抖：连续模式下
     * {@code onScrolled} 每次跨页都会调一次，快速翻过两百页的漫画原本会打出
     * 两百个串行 PATCH 请求（还排在图片下载同一条队列里）。现在只在停下来
     * 之后发一次；onPause / onDestroy 用 force=true 立即落盘，不丢进度。
     */
    private void saveProgressToServer(boolean force) {
        if (!progressReady) return;
        final int progress = currentProgress();
        if (!force && progress == lastSavedServerProgress) return;
        mainHandler.removeCallbacks(progressSaveTask);
        if (force) {
            postProgressToServer(progress);
        } else {
            mainHandler.postDelayed(progressSaveTask, PROGRESS_SAVE_DEBOUNCE_MS);
        }
    }

    private void postProgressToServer(final int progress) {
        if (!progressReady) return;
        lastSavedServerProgress = progress;
        netExecutor.execute(() -> {
            try {
                JSONObject body = new JSONObject().put("progress", progress);
                new ApiClient(serverUrl, token).patchJson("/media/" + id, body, true);
            } catch (Exception ignored) {
            }
        });
    }

    private android.content.SharedPreferences pageSizePrefs() {
        // 页高缓存以前和 server_url / token 挤在同一个 he_manager 文件里，
        // 每页一个 key、从不清理——看过几千页之后，App 启动时要同步解析一个
        // 几千条目的 XML 才能读到服务器地址。拆到独立文件后互不影响。
        return getSharedPreferences(PREFS_PAGE_SIZES, MODE_PRIVATE);
    }

    private String pageHeightKey(int pageIndex) {
        if ("manga".equals(mediaType)) {
            return "page_height_" + readerViewportWidth() + "_" + id + "_" + pageIndex;
        } else {
            Integer targetId = photoPlaylist.cachedId(pageIndex);
            if (targetId == null) return null;
            return "page_height_image_" + readerViewportWidth() + "_" + targetId;
        }
    }

    private void prefetchPagesAround(int center) {
        if (totalPages <= 1 || isFinishing() || isDestroyed() || center == lastPrefetchCenter) return;
        lastPrefetchCenter = center;
        int from = Math.max(0, center - 1);
        int to = Math.min(totalPages - 1, center + 2);
        for (int p = center + 1; p <= to; p++) prefetchPage(p);
        for (int p = center - 1; p >= from; p--) prefetchPage(p);
    }

    private void prefetchPage(final int pageIndex) {
        if (pageIndex < 0 || pageIndex >= totalPages) return;
        if (bitmapCache != null && bitmapCache.get(pageIndex) != null) return;
        synchronized (prefetchInFlight) {
            if (prefetchInFlight.contains(pageIndex)) return;
            if (prefetchInFlight.size() >= PREFETCH_MAX_IN_FLIGHT) return;
            prefetchInFlight.add(pageIndex);
        }
        // Prefetch the compressed file only. Decode when bound at the current zoom.
        ioExecutor.execute(() -> {
            try {
                cachedImageFile(pageIndex);
            } catch (Exception ignored) {
            } finally {
                synchronized (prefetchInFlight) { prefetchInFlight.remove(pageIndex); }
            }
        });
    }

    /** 阅读区实际宽度（px）。横屏 / 分屏下和屏幕宽度不是一回事。 */
    private int readerViewportWidth() {
        if (continuousRecycler != null && continuousRecycler.getWidth() > 0) {
            return continuousRecycler.getWidth();
        }
        if (pager != null && pager.getWidth() > 0) {
            return pager.getWidth();
        }
        return Math.max(1, getResources().getDisplayMetrics().widthPixels);
    }

    private int targetScrollDecodeWidth(int viewportWidth, float scale) {
        float multiplier = scale >= SCROLL_HIGH_QUALITY_ZOOM
                ? 3.0f
                : SCROLL_BASE_DECODE_MULTIPLIER;
        return Math.max(1, Math.min(SCROLL_MAX_DECODE_WIDTH, Math.round(viewportWidth * multiplier)));
    }

    private Bitmap decodeBitmapForPage(File file, int targetWidth) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
            int sample = 1;
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null;
            // Keep near-native widths sharp, but bound the pixel count and texture
            // height of unusually long strips even when the user zooms to 6x.
            while (bounds.outWidth / sample >= 2 * targetWidth
                    || Math.max(bounds.outHeight, bounds.outWidth) / sample > 8192
                    || (long) (bounds.outHeight / sample) * (bounds.outWidth / sample) > 12_000_000L) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
        } catch (Throwable t) {
            return null;
        }
    }

    private class ContinuousAdapter extends RecyclerView.Adapter<ContinuousAdapter.PageHolder> {
        private final int generation = loadGeneration;

        class PageHolder extends RecyclerView.ViewHolder {
            FrameLayout container;
            ImageView imageView;
            TextView statusText;
            int bindGen = 0;

            PageHolder(FrameLayout v) {
                super(v);
                container = v;
                imageView = new ImageView(MangaActivity.this);
                imageView.setBackgroundColor(COLOR_BG);
                imageView.setScaleType(ImageView.ScaleType.FIT_CENTER);
                imageView.setAdjustViewBounds(true);

                statusText = new TextView(MangaActivity.this);
                statusText.setTextColor(0x99FFFFFF);
                statusText.setTextSize(13f);
                statusText.setGravity(Gravity.CENTER);

                container.addView(imageView, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
                container.addView(statusText, new FrameLayout.LayoutParams(
                        FrameLayout.LayoutParams.MATCH_PARENT,
                        FrameLayout.LayoutParams.MATCH_PARENT));
            }
        }

        @NonNull
        @Override
        public PageHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            FrameLayout frame = new FrameLayout(MangaActivity.this);
            frame.setBackgroundColor(COLOR_BG);
            frame.setLayoutParams(new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(220)));
            return new PageHolder(frame);
        }

        @Override
        public void onBindViewHolder(@NonNull PageHolder holder, int position) {
            holder.statusText.setOnClickListener(null);
            holder.statusText.setClickable(false);
            holder.bindGen++;
            final int thisGen = holder.bindGen;

            final int viewportWidth = readerViewportWidth();
            final int decodeWidth = targetScrollDecodeWidth(viewportWidth, zoomLayout == null ? 1f : zoomLayout.getCurrentScale());
            String heightKey = pageHeightKey(position);
            int cachedHeight = heightKey == null ? 0 : pageSizePrefs().getInt(heightKey, 0);
            int height = cachedHeight > 0 ? cachedHeight : viewportWidth;
            ViewGroup.LayoutParams lp = holder.itemView.getLayoutParams();
            lp.height = height;
            holder.itemView.setLayoutParams(lp);

            Bitmap cached = bitmapCache != null ? bitmapCache.get(position) : null;
            boolean showingCachedBitmap = false;
            if (cached != null && !cached.isRecycled()) {
                holder.statusText.setVisibility(View.GONE);
                holder.imageView.setVisibility(View.VISIBLE);
                holder.imageView.setImageBitmap(cached);
                adjustHeightForBitmap(holder, position, cached);
                showingCachedBitmap = true;
                Integer cachedWidth = bitmapDecodeWidths.get(position);
                if (cachedWidth != null && cachedWidth >= decodeWidth * 0.90f) {
                    return;
                }
            }

            if (!showingCachedBitmap) {
                holder.imageView.setVisibility(View.GONE);
                holder.imageView.setImageBitmap(null);
                holder.statusText.setVisibility(View.VISIBLE);
                holder.statusText.setText((position + 1) + " / " + totalPages);
            }

            final boolean hadCachedBitmap = showingCachedBitmap;
            ioExecutor.execute(() -> {
                Bitmap bm = null;
                try {
                    File file = cachedImageFile(position);
                    if (Thread.currentThread().isInterrupted()) return;
                    bm = decodeBitmapForPage(file, decodeWidth);
                    if (bm == null) file.delete();
                } catch (Exception ignored) {
                }
                final Bitmap result = bm;
                mainHandler.post(() -> {
                    if (holder.bindGen != thisGen) return;
                    if (generation != loadGeneration) return;
                    if (result == null) {
                        if (!hadCachedBitmap) {
                            holder.statusText.setText("加载失败，点按重试");
                            holder.statusText.setOnClickListener(v -> {
                                if (holder.getBindingAdapterPosition() == position) notifyItemChanged(position);
                            });
                        }
                        return;
                    }
                    bitmapDecodeWidths.put(position, decodeWidth);
                    bitmapCache.put(position, result);
                    holder.statusText.setVisibility(View.GONE);
                    holder.imageView.setVisibility(View.VISIBLE);
                    holder.imageView.setImageBitmap(result);
                    adjustHeightForBitmap(holder, position, result);
                });
            });
        }

        @Override public void onViewRecycled(@NonNull PageHolder holder) {
            holder.bindGen++;
            holder.imageView.setImageDrawable(null);
            holder.statusText.setOnClickListener(null);
            super.onViewRecycled(holder);
        }

        private void adjustHeightForBitmap(PageHolder holder, int position, Bitmap bm) {
            int iw = bm.getWidth();
            int ih = bm.getHeight();
            if (iw <= 0 || ih <= 0) return;
            int targetWidth = readerViewportWidth();
            int targetHeight = Math.max(1, Math.round(targetWidth * (ih / (float) iw)));
            ViewGroup.LayoutParams lp = holder.itemView.getLayoutParams();
            if (lp.height != targetHeight) {
                lp.height = targetHeight;
                holder.itemView.setLayoutParams(lp);
                String key = pageHeightKey(position);
                if (key != null) pageSizePrefs().edit().putInt(key, targetHeight).apply();
            }
        }

        @Override
        public int getItemCount() {
            return totalPages;
        }
    }

    private class MangaPagerAdapter extends RecyclerView.Adapter<MangaPagerAdapter.ViewHolder> {
        class ViewHolder extends RecyclerView.ViewHolder {
            FrameLayout container;
            SubsamplingScaleImageView imageView;
            TextView statusText;
            int loadGen = 0;

            ViewHolder(FrameLayout v) {
                super(v);
                container = v;
                imageView = new SubsamplingScaleImageView(MangaActivity.this);
                imageView.setBackgroundColor(COLOR_BG);
                imageView.setMinimumScaleType(SubsamplingScaleImageView.SCALE_TYPE_CENTER_INSIDE);
                if ("image".equals(mediaType)) {
                    imageView.setOrientation(SubsamplingScaleImageView.ORIENTATION_USE_EXIF);
                }
                imageView.setDoubleTapZoomStyle(SubsamplingScaleImageView.ZOOM_FOCUS_CENTER);
                imageView.setDoubleTapZoomScale(2.5f);
                imageView.setDoubleTapZoomDuration(220);
                imageView.setMaxScale(8f);
                imageView.setPanEnabled(true);
                imageView.setZoomEnabled(true);
                imageView.setQuickScaleEnabled(false);
                imageView.setClickable(true);
                // 左右各 28% 是翻页区，中间 44% 呼出控制条——和主流漫画阅读器一致，
                // 单手拿着手机也能翻页，不用每次都划。放大状态下不翻页（此时用户
                // 是在平移画面），交给 SubsamplingScaleImageView 自己处理。
                final GestureDetector tapDetector = new GestureDetector(
                        MangaActivity.this,
                        new GestureDetector.SimpleOnGestureListener() {
                            @Override
                            public boolean onSingleTapConfirmed(MotionEvent event) {
                                handleReaderTap(imageView, event.getX());
                                return false;
                            }
                        });
                imageView.setOnTouchListener((view, event) -> {
                    tapDetector.onTouchEvent(event);
                    // 返回 false：事件继续交给 SSIV，缩放 / 平移 / 双击放大都不受影响。
                    return false;
                });

                statusText = new TextView(MangaActivity.this);
                statusText.setTextColor(Color.WHITE);
                statusText.setGravity(Gravity.CENTER);

                container.addView(imageView, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
                container.addView(statusText, new FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            }
        }

        @NonNull
        @Override
        public ViewHolder onCreateViewHolder(@NonNull ViewGroup parent, int viewType) {
            FrameLayout frameLayout = new FrameLayout(MangaActivity.this);
            frameLayout.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            frameLayout.setBackgroundColor(COLOR_BG);
            return new ViewHolder(frameLayout);
        }

        @Override
        public void onBindViewHolder(@NonNull ViewHolder holder, int position) {
            holder.statusText.setOnClickListener(null);
            holder.statusText.setClickable(false);
            holder.loadGen++;
            final int currentGen = holder.loadGen;
            holder.imageView.setVisibility(View.GONE);
            holder.statusText.setVisibility(View.VISIBLE);
            holder.statusText.setText("\u52a0\u8f7d\u4e2d...");

            // 关键修复：原来这里是 AsyncTask.execute()，走的是**全局串行**执行器。
            // 一页下载卡住，后面所有页面（以及进度上报）全部排队等待，表现为
            // "翻了好几页都停在加载中"。改用本 Activity 自己的线程池并行下载。
            ioExecutor.execute(() -> {
                File file = null;
                try {
                    file = cachedImageFile(position);
                } catch (Exception e) {
                }
                final File result = file;
                final Bitmap backdrop = result != null && "image".equals(mediaType)
                        ? PhotoActivity.backdrop(result) : null;
                mainHandler.post(() -> {
                    if (holder.loadGen != currentGen || isDestroyed() || isFinishing()) return;
                    if (result == null) {
                        holder.statusText.setText("加载失败，点按重试");
                        holder.statusText.setOnClickListener(v -> {
                            if (holder.getBindingAdapterPosition() == position) notifyItemChanged(position);
                        });
                        return;
                    }
                    holder.statusText.setVisibility(View.GONE);
                    holder.imageView.setVisibility(View.VISIBLE);
                    if (backdrop != null) {
                        android.graphics.drawable.BitmapDrawable colors =
                                new android.graphics.drawable.BitmapDrawable(getResources(), backdrop);
                        colors.setFilterBitmap(true);
                        holder.imageView.setBackground(colors);
                    } else {
                        holder.imageView.setBackgroundColor(COLOR_BG);
                    }
                    holder.imageView.setImage(ImageSource.uri(result.getAbsolutePath()));
                });
            });
        }

        @Override
        public void onViewRecycled(@NonNull ViewHolder holder) {
            // SubsamplingScaleImageView 会把整页切成 tile 缓存在内存里。
            // 回收时不释放的话，offscreenPageLimit=2 意味着 5 页的 tile 常驻，
            // 长条漫画很容易把内存吃满。
            holder.loadGen++;
            holder.imageView.recycle();
            holder.imageView.setBackgroundColor(COLOR_BG);
            holder.imageView.setVisibility(View.GONE);
            super.onViewRecycled(holder);
        }

        @Override
        public int getItemCount() {
            return totalPages;
        }
    }

    /**
     * 翻页模式下的点击分区：左 28% 上一页 / 右 28% 下一页 / 中间呼出控制条。
     * 图片已被放大（scale 明显大于 minScale）时一律当作"呼出控制条"，
     * 避免用户在放大浏览细节时误触翻页。
     */
    private void handleReaderTap(SubsamplingScaleImageView imageView, float tapX) {
        if (readingMode != MODE_PAGE || pager == null) {
            showControls();
            return;
        }
        boolean zoomedIn = imageView.getScale() > imageView.getMinScale() * 1.05f;
        int width = imageView.getWidth();
        if (zoomedIn || width <= 0) {
            showControls();
            return;
        }
        if (tapX < width * 0.28f) {
            if (page > 0) {
                pager.setCurrentItem(page - 1, true);
            } else {
                showControls();
            }
        } else if (tapX > width * 0.72f) {
            if (page < totalPages - 1) {
                pager.setCurrentItem(page + 1, true);
            } else {
                showControls();
            }
        } else {
            showControls();
        }
    }
}
