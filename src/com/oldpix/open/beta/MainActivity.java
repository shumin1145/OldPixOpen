package com.oldpix.open.beta;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.widget.AbsListView;
import android.widget.Button;
import android.widget.ListView;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public class MainActivity extends Activity {

    private static final int PAGE_SIZE = 30;
    public static final int REQUEST_STORAGE = 1001;

    // 随机主页的已看过 id 上限，攒太多会让新图越来越难抽到，到顶就整体重置
    private static final int SEEN_LIMIT = 1200;
    // 随机主页会跳到冷门页码，偶尔空一页正常，连续这么多次没新图才算到底
    private static final int EMPTY_STREAK_LIMIT = 4;
    // 随机主页凑一屏时的自动补抓上限，防止冷门时段无限空转
    private static final int MAX_AUTO_FETCH = 6;

    private ListView mList;
    private TextView mEmpty;
    private WaterfallAdapter mAdapter;
    private PixivClient mClient;
    private SettingsManager mSettings;

    private String mMode = "recommended";
    private int mOffset = 0;
    private boolean mLoading = false;
    private boolean mHasMore = true;

    // 随机主页专用：记录本次运行已经展示过的作品，保证刷新不撞图
    private final Set<Long> mSeenIds = new LinkedHashSet<Long>();
    private int mEmptyStreak = 0;

    // 请求代际号。刷新时自增，回调里对不上号的就是上一轮的在途请求，直接丢弃。
    // 随机主页一次刷新可能连发好几个请求，没有这个号的话新旧结果会互相覆盖。
    private int mGeneration = 0;
    // 本轮已经自动补抓的次数，受 MAX_AUTO_FETCH 约束；用户主动刷新或下拉时清零
    private int mAutoFetch = 0;
    // 本轮是否已经用过兜底源，避免兜底自己也陷入循环
    private boolean mFallbackUsed = false;

    // Pixiv API v1 ranking 有效 mode：day/week/month/week_rookie/week_original
    private final String[] MODES = {"day", "week", "month", "week_rookie", "week_original"};
    private final int[] TAB_IDS = {R.id.tab_daily, R.id.tab_weekly, R.id.tab_monthly, R.id.tab_rookie, R.id.tab_original, R.id.tab_offline};
    private final int[] NAV_IDS = {R.id.nav_home, R.id.nav_downloads, R.id.nav_settings};
    private static final String MODE_OFFLINE = "offline";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        mSettings = new SettingsManager(this);
        mClient = new PixivClient(this);

        mList = (ListView) findViewById(R.id.list);
        mEmpty = (TextView) findViewById(R.id.empty);
        mAdapter = new WaterfallAdapter(this);
        mList.setAdapter(mAdapter);
        mAdapter.setOnItemClickListener(new WaterfallAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(Illust illust) {
                Intent intent = new Intent(MainActivity.this, DetailActivity.class);
                intent.putExtra("illust_id", illust.id);
                startActivity(intent);
            }
        });

        mList.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int scrollState) {}
            @Override
            public void onScroll(AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {
                if (totalItemCount > 0 && firstVisibleItem + visibleItemCount >= totalItemCount - 3) {
                    loadMore();
                }
            }
        });

        setupTopBar();
        setupRankingTabs();
        setupBottomNav();

        // 提前申请存储权限，避免下载时卡授权
        MainActivity.checkStoragePermission(this);

        refresh();
    }

    private void setupTopBar() {
        Button btnRefresh = (Button) findViewById(R.id.btn_refresh);
        Button btnSearch = (Button) findViewById(R.id.btn_search);

        btnRefresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refresh();
            }
        });

        btnSearch.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, SearchActivity.class));
            }
        });
    }

    private void setupRankingTabs() {
        for (int i = 0; i < TAB_IDS.length; i++) {
            final int index = i;
            Button btn = (Button) findViewById(TAB_IDS[i]);
            if (btn == null) continue;
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (index == MODES.length) {
                        // 离线
                        startActivity(new Intent(MainActivity.this, OfflineActivity.class));
                    } else {
                        setMode(MODES[index]);
                    }
                }
            });
        }
    }

    private void setMode(String mode) {
        mMode = mode;
        mOffset = 0;
        mHasMore = true;
        updateTabColors();
        refresh();
    }

    private void updateTabColors() {
        for (int i = 0; i < TAB_IDS.length; i++) {
            Button btn = (Button) findViewById(TAB_IDS[i]);
            if (btn == null) continue;
            boolean selected = false;
            if (i < MODES.length) {
                selected = !"recommended".equals(mMode) && MODES[i].equals(mMode);
            }
            btn.setTextColor(getResources().getColor(selected ? R.color.tab_selected : R.color.tab_normal));
        }
    }

    private void setupBottomNav() {
        RadioGroup group = (RadioGroup) findViewById(R.id.nav_group);
        group.setOnCheckedChangeListener(new RadioGroup.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(RadioGroup group, int checkedId) {
                if (checkedId == R.id.nav_bookmarks) {
                    startActivity(new Intent(MainActivity.this, BookmarksActivity.class));
                    resetNav();
                } else if (checkedId == R.id.nav_downloads) {
                    startActivity(new Intent(MainActivity.this, DownloadsActivity.class));
                    resetNav();
                } else if (checkedId == R.id.nav_settings) {
                    startActivity(new Intent(MainActivity.this, SettingsActivity.class));
                    resetNav();
                }
            }
        });

        RadioButton navHome = (RadioButton) findViewById(R.id.nav_home);
        navHome.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 主页按钮：切回推荐并刷新
                setMode("recommended");
            }
        });
    }

    private void resetNav() {
        RadioButton home = (RadioButton) findViewById(R.id.nav_home);
        if (home != null) home.setChecked(true);
    }

    private void refresh() {
        // 先作废上一轮所有在途请求，再强制解锁。
        // 随机主页凑一屏会连发多个请求，mLoading 可能连续十几秒为 true，
        // 不在这里解锁的话，用户等不及再点刷新会被 loadMore() 首行直接 return 掉，
        // 页面就永远停在「加载中」，只能杀进程重进 —— 这正是随机主页比普通模式脆弱的根因。
        mGeneration++;
        mLoading = false;
        mOffset = 0;
        mHasMore = true;
        mEmptyStreak = 0;
        mAutoFetch = 0;
        mFallbackUsed = false;
        // 刷新时清空已看集合，保证用户能看到新一批作品；loadMore 内部的去重仍然生效
        mSeenIds.clear();
        mAdapter.setData(null);
        mEmpty.setVisibility(View.VISIBLE);
        mEmpty.setText(R.string.loading);
        loadMore();
    }

    /**
     * 当前是否处于随机主页模式。
     *
     * 只有「主页 + 纯限制级」才需要随机翻页、去重和打乱：
     * 排行榜有名次含义，打乱会破坏顺序；非限制级走的是官方推荐流，本身就带随机性。
     */
    private boolean isRandomFeed() {
        return "recommended".equals(mMode)
                && mSettings.getRating() == SettingsManager.RATING_RESTRICTED;
    }

    /**
     * 剔除本次运行已经出现过的作品，并把新作品记入已看过集合。
     */
    private List<Illust> dropSeen(List<Illust> source) {
        List<Illust> out = new ArrayList<Illust>(source.size());
        for (Illust illust : source) {
            if (illust == null) continue;
            if (mSeenIds.contains(illust.id)) continue;
            mSeenIds.add(illust.id);
            out.add(illust);
        }
        return out;
    }

    private void loadMore() {
        loadMore(false);
    }

    /**
     * @param auto true 表示这是随机主页为了凑满一屏自动发起的补抓，受 MAX_AUTO_FETCH 限制；
     *             false 表示用户主动刷新或下拉触底，会重置补抓计数。
     */
    private void loadMore(boolean auto) {
        if (mLoading || !mHasMore) return;
        if (auto) {
            if (mAutoFetch >= MAX_AUTO_FETCH) return;
            mAutoFetch++;
        } else {
            mAutoFetch = 0;
        }
        mLoading = true;
        final int gen = mGeneration;
        final boolean randomFeed = isRandomFeed();
        PixivClient.ResultCallback<List<Illust>> cb = new PixivClient.ResultCallback<List<Illust>>() {
            @Override
            public void onSuccess(List<Illust> result) {
                // 代际对不上说明用户已经又刷新过了，这是上一轮的迟到结果，丢弃以免覆盖新数据
                if (isFinishing() || gen != mGeneration) return;
                mLoading = false;
                List<Illust> filtered = ContentFilter.filter(result, mSettings.getRating());
                if (randomFeed) {
                    // 去掉刷过的，再打乱，避免同一页榜单每次都按固定名次排下来
                    filtered = dropSeen(filtered);
                    Collections.shuffle(filtered);
                }
                // 随机主页不按 offset 顺序翻页，用实际作品数判断是首屏还是追加更可靠
                if (mAdapter.getIllustCount() == 0) {
                    mAdapter.setData(filtered);
                } else {
                    mAdapter.addData(filtered);
                }
                if (randomFeed) {
                    // 随机跳页可能落在空页或整页都刷过。已经有内容时不封顶，
                    // 让用户能一直往下抽；只有连着多次空且一张都没拿到才判定到底。
                    if (filtered.isEmpty()) {
                        mEmptyStreak++;
                    } else {
                        mEmptyStreak = 0;
                    }
                    if (mEmptyStreak >= EMPTY_STREAK_LIMIT && mAdapter.getIllustCount() == 0) {
                        mHasMore = false;
                    }
                } else if (result == null || result.isEmpty()) {
                    // 以原始返回结果判断是否还有下一页，避免被过滤掉的整页误触结束
                    mHasMore = false;
                }
                mOffset += PAGE_SIZE;
                updateEmpty();
                if (!randomFeed) return;
                if (mHasMore && mAdapter.getIllustCount() < PAGE_SIZE && mAutoFetch < MAX_AUTO_FETCH) {
                    // 首屏被去重削得太少，换个源再抓一次
                    loadMore(true);
                } else if (mAdapter.getIllustCount() == 0) {
                    // 补抓次数用完仍然颗粒无收，退回兜底源，绝不留白屏
                    loadFallback(gen);
                }
            }
            @Override
            public void onError(Exception e) {
                if (isFinishing() || gen != mGeneration) return;
                mLoading = false;
                // 随机主页一屏要连发好几个请求，单次网络抖动不该直接白屏 + 弹错，
                // 还有补抓额度就换个源重试，额度用完再报错
                if (randomFeed && mAutoFetch < MAX_AUTO_FETCH) {
                    updateEmpty();
                    loadMore(true);
                    return;
                }
                updateEmpty();
                if (randomFeed && mAdapter.getIllustCount() == 0) {
                    loadFallback(gen);
                    return;
                }
                Toast.makeText(MainActivity.this, getString(R.string.error_network) + ": " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        };
        if ("recommended".equals(mMode)) {
            mClient.recommended(mOffset, cb);
        } else {
            mClient.ranking(mMode, mOffset, cb);
        }
    }

    /**
     * 随机主页兜底源。
     *
     * 多次随机换源都没抓到内容时（冷门时段、去重吃太狠、网络连续抖动），
     * 退回最稳的「R-18 标签第一页」。这里刻意不做已看过去重 —— 宁可给重复的图，
     * 也不能让主人刷新完对着白屏。
     */
    private void loadFallback(final int gen) {
        if (mFallbackUsed || mLoading) return;
        mFallbackUsed = true;
        mLoading = true;
        mEmpty.setText(R.string.loading);
        mClient.search("R-18", 0, new PixivClient.ResultCallback<List<Illust>>() {
            @Override
            public void onSuccess(List<Illust> result) {
                if (isFinishing() || gen != mGeneration) return;
                mLoading = false;
                List<Illust> filtered = ContentFilter.filter(result, mSettings.getRating());
                for (Illust illust : filtered) {
                    if (illust != null) mSeenIds.add(illust.id);
                }
                mAdapter.setData(filtered);
                mEmptyStreak = 0;
                mHasMore = true;
                updateEmpty();
            }
            @Override
            public void onError(Exception e) {
                if (isFinishing() || gen != mGeneration) return;
                mLoading = false;
                updateEmpty();
                Toast.makeText(MainActivity.this, getString(R.string.error_network) + ": " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void updateEmpty() {
        if (mAdapter.getIllustCount() == 0) {
            mEmpty.setVisibility(View.VISIBLE);
            mEmpty.setText(mLoading ? getString(R.string.loading) : UiUtils.randomEmptyMessage());
        } else {
            mEmpty.setVisibility(View.GONE);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        resetNav();
    }

    // 不能加 @Override：这个回调是 API 23 才有的，Android 2.3 的 Activity 里没有它。
    // 6.0 以上系统仍会按签名匹配调用到这里，低版本则永远不会触发。
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == REQUEST_STORAGE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "存储权限已获取", Toast.LENGTH_SHORT).show();
            }
        }
    }

    // Android 6.0 起才有运行时权限，M 之前一律视为已授权。
    // checkSelfPermission / requestPermissions 都是 API 23 的方法，
    // 在 Android 2.3 上直接引用会让这段字节码无法校验，所以统一走反射。
    private static final int SDK_MARSHMALLOW = 23;

    public static boolean checkStoragePermission(Activity activity) {
        if (Build.VERSION.SDK_INT < SDK_MARSHMALLOW) return true;
        try {
            Method check = Activity.class.getMethod("checkSelfPermission", String.class);
            Object granted = check.invoke(activity, android.Manifest.permission.WRITE_EXTERNAL_STORAGE);
            if (granted instanceof Integer
                    && ((Integer) granted).intValue() == PackageManager.PERMISSION_GRANTED) {
                return true;
            }
            Method request = Activity.class.getMethod("requestPermissions", String[].class, int.class);
            request.invoke(activity, new Object[]{
                    new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE},
                    Integer.valueOf(REQUEST_STORAGE)});
            return false;
        } catch (Throwable t) {
            // 反射不到说明系统没有运行时权限机制，按已授权处理
            return true;
        }
    }
}
