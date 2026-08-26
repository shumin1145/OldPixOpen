package com.oldpix.open.beta;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.text.Html;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

public class DetailActivity extends Activity {

    private PixivClient mClient;
    private SettingsManager mSettings;
    private LinearLayout mImagesContainer;
    private TextView mTitle;
    private TextView mAuthor;
    private FlowLayout mTagsContainer;
    private TextView mStats;
    private TextView mCaption;
    private LinearLayout mCommentsContainer;
    private ProgressBar mProgress;
    private Button mBtnBookmark;

    private long mIllustId;
    private Illust mIllust;
    private List<String> mPageUrls = new ArrayList<String>();
    private List<String> mAllPageUrls = new ArrayList<String>();
    private int mCurrentPage = 0;
    private int mPageSize = 5;
    private boolean mOfflineMode;

    private static final int REQUEST_FULL_IMAGE = 100;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_detail);

        mClient = new PixivClient(this);
        mSettings = new SettingsManager(this);
        mIllustId = getIntent().getLongExtra("illust_id", 0);
        mOfflineMode = getIntent().getBooleanExtra("offline_mode", false);

        mImagesContainer = (LinearLayout) findViewById(R.id.images_container);
        mTitle = (TextView) findViewById(R.id.work_title);
        mAuthor = (TextView) findViewById(R.id.author);
        mTagsContainer = (FlowLayout) findViewById(R.id.tags_container);
        mStats = (TextView) findViewById(R.id.stats);
        mCaption = (TextView) findViewById(R.id.caption);
        mCommentsContainer = (LinearLayout) findViewById(R.id.comments_container);
        mProgress = (ProgressBar) findViewById(R.id.progress);

        Button btnBack = (Button) findViewById(R.id.btn_back);
        mBtnBookmark = (Button) findViewById(R.id.btn_bookmark);
        Button btnDownload = (Button) findViewById(R.id.btn_download);

        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        mBtnBookmark.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doBookmark();
            }
        });

        btnDownload.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                downloadAll();
            }
        });

        loadDetail();
    }

    private void loadDetail() {
        mProgress.setVisibility(View.VISIBLE);

        // 离线精简模式：直接读本地缓存，不请求服务器，也不加载评论
        if (mOfflineMode) {
            HardCacheManager hcm = new HardCacheManager(this);
            Illust cached = hcm.getIllust(mIllustId);
            if (cached != null) {
                mIllust = cached;
                applyOfflineVisibility();
                showDetail();
            } else {
                Toast.makeText(this, "本地缓存不存在，无法离线查看", Toast.LENGTH_SHORT).show();
                finish();
            }
            mProgress.setVisibility(View.GONE);
            return;
        }

        // 强力缓存模式下先显示本地数据，再请求网络刷新
        if (mSettings.getCacheMode() == SettingsManager.CACHE_MODE_HARD) {
            HardCacheManager hcm = new HardCacheManager(this);
            Illust cached = hcm.getIllust(mIllustId);
            if (cached != null) {
                mIllust = cached;
                showDetail();
            }
        }

        mClient.detail(mIllustId, new PixivClient.ResultCallback<Illust>() {
            @Override
            public void onSuccess(Illust result) {
                if (isFinishing()) return;
                mIllust = result;
                if (mSettings.getCacheMode() == SettingsManager.CACHE_MODE_HARD) {
                    saveToHardCache(result);
                }
                showDetail();
                loadComments();
            }
            @Override
            public void onError(Exception e) {
                if (isFinishing()) return;
                mProgress.setVisibility(View.GONE);
                // 强力缓存模式下如果本地有数据，网络失败也能继续看，不加载评论也不弹错误
                if (mSettings.getCacheMode() == SettingsManager.CACHE_MODE_HARD && mIllust != null) {
                    return;
                }
                Toast.makeText(DetailActivity.this, getString(R.string.error_network) + ": " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    /** 离线精简模式：隐藏信息、评论、收藏、下载等不需要的 UI。 */
    private void applyOfflineVisibility() {
        if (mTitle != null) mTitle.setVisibility(View.GONE);
        if (mAuthor != null) mAuthor.setVisibility(View.GONE);
        if (mTagsContainer != null) mTagsContainer.setVisibility(View.GONE);
        if (mStats != null) mStats.setVisibility(View.GONE);
        if (mCaption != null) mCaption.setVisibility(View.GONE);
        if (mCommentsContainer != null) mCommentsContainer.setVisibility(View.GONE);
        if (mBtnBookmark != null) mBtnBookmark.setVisibility(View.GONE);
        Button btnDownload = (Button) findViewById(R.id.btn_download);
        if (btnDownload != null) btnDownload.setVisibility(View.GONE);
    }

    private void saveToHardCache(final Illust illust) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                HardCacheManager hcm = new HardCacheManager(DetailActivity.this);
                hcm.saveIllust(illust);
                for (int i = 0; i < illust.pageCount; i++) {
                    String url = illust.getPageUrl(i, SettingsManager.QUALITY_LOW);
                    if (url != null && url.length() > 0) {
                        hcm.downloadImage(illust.id, url, i);
                    }
                }
            }
        }).start();
    }

    private void showDetail() {
        if (mIllust == null) return;

        mAllPageUrls.clear();
        mPageSize = mSettings.getMaxImageLoad();
        if (mPageSize < 1) mPageSize = 1;

        int viewQuality = mSettings.getViewQuality();
        if (viewQuality >= 1) viewQuality = SettingsManager.QUALITY_ORIGINAL;

        for (int i = 0; i < mIllust.pageCount; i++) {
            String url = mIllust.getPageUrl(i, viewQuality);
            if (url != null && url.length() > 0) mAllPageUrls.add(url);
        }
        if (mAllPageUrls.isEmpty()) {
            String url = mIllust.getPageUrl(0, SettingsManager.QUALITY_LOW);
            if (url != null && url.length() > 0) mAllPageUrls.add(url);
        }

        showPage(0);

        mTitle.setText(mIllust.title);
        mAuthor.setText(mIllust.authorName);

        updateBookmarkButton();

        showTags();

        mStats.setText("浏览 " + mIllust.viewCount + "  点赞 " + mIllust.likeCount + "  收藏 " + mIllust.bookmarkCount + "  " + mIllust.pageCount + "P");

        String caption = mIllust.caption;
        if (caption != null && caption.length() > 0) {
            mCaption.setText(Html.fromHtml(caption));
            mCaption.setVisibility(View.VISIBLE);
        } else {
            mCaption.setVisibility(View.GONE);
        }
    }

    private void showPage(int page) {
        mCurrentPage = page;
        mPageUrls.clear();
        mImagesContainer.removeAllViews();

        int start = page * mPageSize;
        int end = Math.min(start + mPageSize, mAllPageUrls.size());
        if (start >= mAllPageUrls.size()) {
            start = 0;
            end = Math.min(mPageSize, mAllPageUrls.size());
            mCurrentPage = 0;
        }

        for (int i = start; i < end; i++) {
            mPageUrls.add(mAllPageUrls.get(i));
            addImageView(mAllPageUrls.get(i), i);
        }

        addPageControls(start + 1, end, mAllPageUrls.size());
    }

    private void addPageControls(int startDisplay, int end, int total) {
        TextView tv = new TextView(this);
        tv.setText("当前第 " + startDisplay + "-" + end + " 张，共 " + total + " 张");
        tv.setTextColor(getResources().getColor(R.color.text_secondary));
        tv.setTextSize(12);
        tv.setPadding(0, 16, 0, 8);
        mImagesContainer.addView(tv);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setPadding(0, 8, 0, 16);

        boolean hasPrev = mCurrentPage > 0;
        boolean hasNext = (mCurrentPage + 1) * mPageSize < total;

        if (hasPrev) {
            Button btnPrev = new Button(this);
            btnPrev.setText("上一页");
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
            lp.setMargins(0, 0, 4, 0);
            btnPrev.setLayoutParams(lp);
            btnPrev.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showPage(mCurrentPage - 1);
                }
            });
            btns.addView(btnPrev);
        }

        if (hasNext) {
            Button btnNext = new Button(this);
            btnNext.setText("下一页");
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1);
            lp.setMargins(4, 0, 0, 0);
            btnNext.setLayoutParams(lp);
            btnNext.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showPage(mCurrentPage + 1);
                }
            });
            btns.addView(btnNext);
        }

        if (btns.getChildCount() > 0) {
            mImagesContainer.addView(btns);
        }
    }

    private void showTags() {
        mTagsContainer.removeAllViews();
        for (final String tag : mIllust.tags) {
            if (tag == null || tag.length() == 0) continue;
            TextView tv = new TextView(this);
            tv.setText("#" + tag);
            tv.setTextColor(getResources().getColor(R.color.primary));
            tv.setTextSize(12);
            tv.setPadding(0, 0, 16, 0);
            tv.setClickable(true);
            tv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent intent = new Intent(DetailActivity.this, SearchActivity.class);
                    intent.putExtra("keyword", tag);
                    startActivity(intent);
                }
            });
            mTagsContainer.addView(tv);
        }
    }

    private void addImageView(final String url, final int globalIndex) {
        ImageView iv = new ImageView(this);
        iv.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        iv.setAdjustViewBounds(true);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setBackgroundColor(0xFFEEEEEE);
        iv.setPadding(0, 0, 0, 8);
        if (mSettings.getCacheMode() == SettingsManager.CACHE_MODE_HARD && mIllust != null) {
            // 强力缓存：优先读本地文件，没有则走网络
            ImageLoader.loadFull(mIllust.id, globalIndex, url, iv);
        } else if (mSettings.getViewQuality() >= 1) {
            ImageLoader.loadFull(url, iv);
        } else {
            ImageLoader.loadFit(url, iv);
        }
        iv.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openFullImage(globalIndex);
            }
        });
        mImagesContainer.addView(iv);
    }

    private void loadComments() {
        if (mOfflineMode) {
            mProgress.setVisibility(View.GONE);
            return;
        }
        mClient.comments(mIllustId, new PixivClient.ResultCallback<List<Comment>>() {
            @Override
            public void onSuccess(List<Comment> result) {
                if (isFinishing()) return;
                mProgress.setVisibility(View.GONE);
                showComments(result);
            }
            @Override
            public void onError(Exception e) {
                if (isFinishing()) return;
                mProgress.setVisibility(View.GONE);
                showComments(null);
                Toast.makeText(DetailActivity.this, "评论加载失败: " + e.getMessage(), Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void showComments(List<Comment> comments) {
        mCommentsContainer.removeAllViews();
        if (comments == null || comments.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText(R.string.no_comments);
            empty.setTextColor(getResources().getColor(R.color.text_secondary));
            empty.setTextSize(14);
            empty.setPadding(0, 8, 0, 8);
            mCommentsContainer.addView(empty);
            return;
        }
        LayoutInflater inflater = LayoutInflater.from(this);
        for (Comment c : comments) {
            View v = inflater.inflate(R.layout.item_comment, mCommentsContainer, false);
            TextView name = (TextView) v.findViewById(R.id.user_name);
            TextView comment = (TextView) v.findViewById(R.id.comment);
            TextView date = (TextView) v.findViewById(R.id.date);
            name.setText(c.userName);
            comment.setText(c.comment);
            date.setText(c.date);
            mCommentsContainer.addView(v);
        }
    }

    private void doBookmark() {
        if (mIllust == null) {
            Toast.makeText(this, R.string.loading, Toast.LENGTH_SHORT).show();
            return;
        }
        mBtnBookmark.setEnabled(false);
        if (mIllust.isBookmarked) {
            mClient.bookmarkDelete(mIllust.id, new PixivClient.ResultCallback<Void>() {
                @Override
                public void onSuccess(Void result) {
                    if (isFinishing()) return;
                    mIllust.isBookmarked = false;
                    updateBookmarkButton();
                    Toast.makeText(DetailActivity.this, "已取消收藏", Toast.LENGTH_SHORT).show();
                }
                @Override
                public void onError(Exception e) {
                    if (isFinishing()) return;
                    updateBookmarkButton();
                    Toast.makeText(DetailActivity.this, "取消收藏失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            });
        } else {
            mClient.bookmark(mIllust.id, new PixivClient.ResultCallback<Void>() {
                @Override
                public void onSuccess(Void result) {
                    if (isFinishing()) return;
                    mIllust.isBookmarked = true;
                    updateBookmarkButton();
                    Toast.makeText(DetailActivity.this, "收藏成功", Toast.LENGTH_SHORT).show();
                }
                @Override
                public void onError(Exception e) {
                    if (isFinishing()) return;
                    updateBookmarkButton();
                    Toast.makeText(DetailActivity.this, "收藏失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            });
        }
    }

    private void updateBookmarkButton() {
        mBtnBookmark.setEnabled(true);
        if (mIllust != null && mIllust.isBookmarked) {
            mBtnBookmark.setText(R.string.bookmarked);
        } else {
            mBtnBookmark.setText(R.string.bookmark);
        }
    }

    private void openFullImage(int globalIndex) {
        if (mAllPageUrls.isEmpty()) return;
        if (globalIndex < 0 || globalIndex >= mAllPageUrls.size()) return;

        ArrayList<String> currentUrls = new ArrayList<String>();
        int start = mCurrentPage * mPageSize;
        int end = Math.min(start + mPageSize, mAllPageUrls.size());
        for (int i = start; i < end; i++) {
            currentUrls.add(mAllPageUrls.get(i));
        }
        int localIndex = globalIndex - start;
        if (localIndex < 0) localIndex = 0;
        if (localIndex >= currentUrls.size()) localIndex = currentUrls.size() - 1;

        Intent intent = new Intent(this, FullImageActivity.class);
        intent.putStringArrayListExtra("urls", currentUrls);
        intent.putExtra("index", localIndex);
        intent.putExtra("global_start", start);
        intent.putExtra("total_count", mAllPageUrls.size());
        intent.putExtra("page_size", mPageSize);
        intent.putExtra("illust_id", mIllustId);
        intent.putExtra("title", mIllust != null ? mIllust.title : "");
        startActivityForResult(intent, REQUEST_FULL_IMAGE);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQUEST_FULL_IMAGE && resultCode == RESULT_OK && data != null) {
            int targetIndex = data.getIntExtra("target_index", -1);
            if (targetIndex >= 0 && targetIndex < mAllPageUrls.size()) {
                showPageForIndex(targetIndex);
            }
        }
    }

    private void showPageForIndex(int targetIndex) {
        int page = targetIndex / mPageSize;
        showPage(page);
    }

    private void downloadAll() {
        if (mIllust == null) {
            Toast.makeText(this, R.string.loading, Toast.LENGTH_SHORT).show();
            return;
        }
        if (!MainActivity.checkStoragePermission(this)) {
            Toast.makeText(this, "需要存储权限才能下载", Toast.LENGTH_SHORT).show();
            return;
        }
        if (mPageUrls.isEmpty()) {
            Toast.makeText(this, "无可用图片地址", Toast.LENGTH_SHORT).show();
            return;
        }
        int downloadQuality = mSettings.getDownloadQuality();
        int count = 0;
        for (int i = 0; i < mIllust.pageCount; i++) {
            String url = mIllust.getPageUrl(i, downloadQuality);
            if (url != null && url.length() > 0) {
                DownloadManager.get().download(mIllust.id, url, i);
                count++;
            }
        }
        Toast.makeText(this, "已加入下载 " + count + " 张", Toast.LENGTH_SHORT).show();
    }

    // 不能加 @Override：这个回调是 API 23 才有的，Android 2.3 的 Activity 里没有它。
    // 6.0 以上系统仍会按签名匹配调用到这里，低版本则永远不会触发。
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        if (requestCode == MainActivity.REQUEST_STORAGE) {
            if (grantResults.length > 0 && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                Toast.makeText(this, "存储权限已获取", Toast.LENGTH_SHORT).show();
            }
        }
    }
}
