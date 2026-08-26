package com.oldpix.open.beta;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.util.List;

/**
 * 离线缓存页：展示所有强力缓存过的作品。
 *
 * 行为区分：
 *   - 设备有网络：点击作品进入正常详情页，可继续请求服务器更新内容、收藏等。
 *   - 设备无网络：
 *       * 单图作品直接进入全屏大图；
 *       * 多图作品进入精简详情页，只保留图片分页和上一页/下一页，不显示信息/评论。
 */
public class OfflineActivity extends Activity {

    private ListView mList;
    private TextView mEmpty;
    private WaterfallAdapter mAdapter;
    private HardCacheManager mHardCache;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_offline);

        mList = (ListView) findViewById(R.id.list);
        mEmpty = (TextView) findViewById(R.id.empty);
        Button btnBack = (Button) findViewById(R.id.btn_back);

        mHardCache = new HardCacheManager(this);
        mAdapter = new WaterfallAdapter(this);
        mList.setAdapter(mAdapter);
        mList.setEmptyView(mEmpty);

        mAdapter.setOnItemClickListener(new WaterfallAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(Illust illust) {
                openIllust(illust);
            }
        });

        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        loadData();
    }

    private void loadData() {
        List<Illust> list = mHardCache.getAllIllusts();
        mAdapter.setData(list);
        if (list == null || list.isEmpty()) {
            mEmpty.setText(R.string.empty_offline);
        }
    }

    private void openIllust(Illust illust) {
        if (illust == null) return;

        boolean online = DirectConnectHelper.isNetworkAvailable(this);
        if (online) {
            // 有网：走正常详情页，允许刷新服务器数据
            Intent intent = new Intent(this, DetailActivity.class);
            intent.putExtra("illust_id", illust.id);
            startActivity(intent);
            return;
        }

        // 无网：兜底，只要缩略图在本地就一定能看
        File iconFile = mHardCache.getIconFile(illust.id);
        if (!iconFile.exists()) {
            Toast.makeText(this, "本地缓存已丢失，无法离线查看", Toast.LENGTH_SHORT).show();
            return;
        }

        if (illust.pageCount <= 1) {
            // 单图直接进大图；优先用全图缓存，没有就用缩略图兜底
            File imageFile = mHardCache.getImageFile(illust.id, 0);
            String localPath = imageFile.exists() ? imageFile.getAbsolutePath() : iconFile.getAbsolutePath();

            Intent intent = new Intent(this, FullImageActivity.class);
            intent.putExtra("illust_id", illust.id);
            intent.putExtra("local_path", localPath);
            intent.putExtra("index", 0);
            intent.putExtra("global_start", 0);
            intent.putExtra("total_count", 1);
            intent.putExtra("page_size", 1);
            intent.putExtra("title", illust.title);
            startActivity(intent);
        } else {
            // 多图进精简详情页
            Intent intent = new Intent(this, DetailActivity.class);
            intent.putExtra("illust_id", illust.id);
            intent.putExtra("offline_mode", true);
            startActivity(intent);
        }
    }
}
