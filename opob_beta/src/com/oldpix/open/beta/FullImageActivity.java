package com.oldpix.open.beta;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.View;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.ArrayList;

/**
 * 全屏查看大图，支持左右翻页。
 */
public class FullImageActivity extends Activity {

    private static final int REQUEST_LOAD_PAGE = 1;

    private ImageView mImage;
    private TextView mTitle;
    private View mHitLeft;
    private View mHitRight;
    private long mIllustId;
    private String mLocalPath;
    private String mWorkTitle;
    private ArrayList<String> mUrls;
    private int mLocalIndex = 0;
    private int mGlobalStart = 0;
    private int mTotalCount = 0;
    private int mPageSize = 5;
    private boolean mIsLocal = false;
    private SettingsManager mSettings;
    private PixivClient mClient;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_full_image);

        mImage = (ImageView) findViewById(R.id.image);
        mTitle = (TextView) findViewById(R.id.title);
        mHitLeft = findViewById(R.id.hit_left);
        mHitRight = findViewById(R.id.hit_right);
        Button btnBack = (Button) findViewById(R.id.btn_back);
        Button btnDownload = (Button) findViewById(R.id.btn_download);

        mSettings = new SettingsManager(this);
        mClient = new PixivClient(this);
        mIllustId = getIntent().getLongExtra("illust_id", 0);
        mLocalPath = getIntent().getStringExtra("local_path");
        mIsLocal = (mLocalPath != null && mLocalPath.length() > 0);
        mWorkTitle = getIntent().getStringExtra("title");
        mUrls = getIntent().getStringArrayListExtra("urls");
        mLocalIndex = getIntent().getIntExtra("index", 0);
        mGlobalStart = getIntent().getIntExtra("global_start", 0);
        mTotalCount = getIntent().getIntExtra("total_count", 0);
        mPageSize = getIntent().getIntExtra("page_size", 5);

        if (mUrls == null) mUrls = new ArrayList<String>();
        if (mTotalCount <= 0) mTotalCount = mUrls.size();
        if (mLocalIndex < 0) mLocalIndex = 0;
        if (mLocalIndex >= mUrls.size()) mLocalIndex = 0;

        DisplayMetrics dm = getResources().getDisplayMetrics();
        int hitWidth = dm.widthPixels / 5;
        mHitLeft.getLayoutParams().width = hitWidth;
        mHitRight.getLayoutParams().width = hitWidth;
        mHitLeft.requestLayout();
        mHitRight.requestLayout();

        loadImage();

        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        btnDownload.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                download();
            }
        });

        mHitLeft.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                goPrev();
            }
        });

        mHitRight.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                goNext();
            }
        });

        mImage.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
    }

    private void loadImage() {
        if (mIsLocal && mLocalPath != null && mLocalPath.length() > 0) {
            loadLocal(mLocalPath);
            updateTitle();
            return;
        }

        // 强力缓存模式下优先读本地大图
        int globalIndex = mGlobalStart + mLocalIndex;
        if (mSettings.getCacheMode() == SettingsManager.CACHE_MODE_HARD && mIllustId > 0) {
            HardCacheManager hcm = new HardCacheManager(this);
            File img = hcm.getImageFile(mIllustId, globalIndex);
            if (img.exists()) {
                loadLocal(img.getAbsolutePath());
                updateTitle();
                return;
            }
        }

        if (mUrls != null && mLocalIndex >= 0 && mLocalIndex < mUrls.size()) {
            String url = mUrls.get(mLocalIndex);
            if (mSettings.getViewQuality() >= 1) {
                ImageLoader.loadFull(url, mImage);
            } else {
                ImageLoader.loadFit(url, mImage);
            }
        }
        updateTitle();
    }

    private void loadLocal(String path) {
        File f = new File(path);
        if (f.exists()) {
            Bitmap bmp = BitmapFactory.decodeFile(path);
            if (bmp != null) {
                mImage.setImageBitmap(bmp);
            } else {
                mImage.setImageURI(Uri.fromFile(f));
            }
        }
    }

    private void updateTitle() {
        if (mTitle == null) return;
        if (mTotalCount > 1) {
            int globalIndex = mGlobalStart + mLocalIndex;
            mTitle.setText((mWorkTitle != null ? mWorkTitle + " " : "") + (globalIndex + 1) + "/" + mTotalCount);
        } else {
            mTitle.setText(mWorkTitle);
        }
    }

    private void goPrev() {
        if (mIsLocal) {
            Toast.makeText(this, "本地图片无法翻页", Toast.LENGTH_SHORT).show();
            return;
        }
        if (mUrls == null || mUrls.isEmpty()) {
            Toast.makeText(this, "没图了", Toast.LENGTH_SHORT).show();
            return;
        }
        if (mLocalIndex > 0) {
            mLocalIndex--;
            loadImage();
        } else {
            int target = mGlobalStart + mLocalIndex - 1;
            if (target >= 0) {
                confirmLoadPage(target, "上一页图片未加载，是否加载？");
            } else {
                Toast.makeText(this, "已经是第一张了", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void goNext() {
        if (mIsLocal) {
            Toast.makeText(this, "本地图片无法翻页", Toast.LENGTH_SHORT).show();
            return;
        }
        if (mUrls == null || mUrls.isEmpty()) {
            Toast.makeText(this, "没图了", Toast.LENGTH_SHORT).show();
            return;
        }
        if (mLocalIndex < mUrls.size() - 1) {
            mLocalIndex++;
            loadImage();
        } else {
            int target = mGlobalStart + mLocalIndex + 1;
            if (target < mTotalCount) {
                confirmLoadPage(target, "下一页图片未加载，是否加载？");
            } else {
                Toast.makeText(this, "已经是最后一张了", Toast.LENGTH_SHORT).show();
            }
        }
    }

    private void confirmLoadPage(final int targetIndex, String msg) {
        new AlertDialog.Builder(this)
                .setMessage(msg)
                .setPositiveButton("加载", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        Intent data = new Intent();
                        data.putExtra("target_index", targetIndex);
                        setResult(RESULT_OK, data);
                        finish();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void download() {
        if (!MainActivity.checkStoragePermission(this)) {
            Toast.makeText(this, "需要存储权限才能下载", Toast.LENGTH_SHORT).show();
            return;
        }
        if (mIsLocal) {
            Toast.makeText(this, "本地图片无需下载", Toast.LENGTH_SHORT).show();
            return;
        }
        final int globalIndex = mGlobalStart + mLocalIndex;
        if (mIllustId > 0 && globalIndex >= 0) {
            mClient.detail(mIllustId, new PixivClient.ResultCallback<Illust>() {
                @Override
                public void onSuccess(Illust result) {
                    if (isFinishing()) return;
                    String url = result.getPageUrl(globalIndex, mSettings.getDownloadQuality());
                    if (url != null && url.length() > 0) {
                        DownloadManager.get().download(mIllustId, url, globalIndex);
                        Toast.makeText(FullImageActivity.this, "已加入下载", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(FullImageActivity.this, "无法获取下载地址", Toast.LENGTH_SHORT).show();
                    }
                }
                @Override
                public void onError(Exception e) {
                    if (isFinishing()) return;
                    String fallback = mUrls != null && mLocalIndex >= 0 && mLocalIndex < mUrls.size() ? mUrls.get(mLocalIndex) : null;
                    if (fallback != null && fallback.length() > 0) {
                        DownloadManager.get().download(mIllustId, fallback, globalIndex);
                        Toast.makeText(FullImageActivity.this, "已加入下载", Toast.LENGTH_SHORT).show();
                    } else {
                        Toast.makeText(FullImageActivity.this, "无可用图片地址", Toast.LENGTH_SHORT).show();
                    }
                }
            });
        } else if (mUrls != null && mUrls.size() > 0) {
            String url = mUrls.get(mLocalIndex);
            DownloadManager.get().download(mIllustId, url, globalIndex);
            Toast.makeText(this, "已加入下载", Toast.LENGTH_SHORT).show();
        } else {
            Toast.makeText(this, "无可用图片地址", Toast.LENGTH_SHORT).show();
        }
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
