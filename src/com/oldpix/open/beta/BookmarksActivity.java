package com.oldpix.open.beta;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.AbsListView;
import android.widget.Button;
import android.widget.GridView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

public class BookmarksActivity extends Activity {

    private GridView mGrid;
    private TextView mEmpty;
    private IllustAdapter mAdapter;
    private PixivClient mClient;
    private SettingsManager mSettings;

    private Long mNextMaxBookmarkId = null;
    private boolean mLoading = false;
    private boolean mHasMore = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_bookmarks);

        mSettings = new SettingsManager(this);
        mClient = new PixivClient(this);

        mGrid = (GridView) findViewById(R.id.grid);
        mEmpty = (TextView) findViewById(R.id.empty);
        mAdapter = new IllustAdapter();
        mGrid.setAdapter(mAdapter);

        mAdapter.setOnItemClickListener(new IllustAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(Illust illust) {
                Intent intent = new Intent(BookmarksActivity.this, DetailActivity.class);
                intent.putExtra("illust_id", illust.id);
                startActivity(intent);
            }
        });

        mGrid.setOnScrollListener(new AbsListView.OnScrollListener() {
            @Override
            public void onScrollStateChanged(AbsListView view, int scrollState) {}
            @Override
            public void onScroll(AbsListView view, int firstVisibleItem, int visibleItemCount, int totalItemCount) {
                if (totalItemCount > 0 && firstVisibleItem + visibleItemCount >= totalItemCount - 3) {
                    loadMore();
                }
            }
        });

        Button btnBack = (Button) findViewById(R.id.btn_back);
        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        refresh();
    }

    private void refresh() {
        mNextMaxBookmarkId = null;
        mHasMore = true;
        mAdapter.setData(null);
        mEmpty.setVisibility(View.VISIBLE);
        mEmpty.setText(R.string.loading);

        long userId = mSettings.getUserId();
        if (userId <= 0) {
            mEmpty.setText("未获取到用户 ID，请重新登录");
            return;
        }
        loadMore();
    }

    private void loadMore() {
        if (mLoading || !mHasMore) return;
        long userId = mSettings.getUserId();
        if (userId <= 0) return;

        mLoading = true;
        mClient.bookmarks(userId, mNextMaxBookmarkId, new PixivClient.PagedCallback<List<Illust>>() {
            @Override
            public void onSuccess(List<Illust> result, Long nextId) {
                if (isFinishing()) return;
                mLoading = false;
                List<Illust> filtered = ContentFilter.filter(result, mSettings.getRating());
                if (mNextMaxBookmarkId == null) {
                    mAdapter.setData(filtered);
                } else {
                    mAdapter.addData(filtered);
                }
                // 以原始返回结果判断是否还有下一页，避免被过滤掉的整页误触结束
                if (result == null || result.isEmpty()) {
                    mHasMore = false;
                } else {
                    mNextMaxBookmarkId = nextId;
                    mHasMore = (nextId != null);
                }
                updateEmpty();
            }
            @Override
            public void onError(Exception e) {
                if (isFinishing()) return;
                mLoading = false;
                updateEmpty();
                Toast.makeText(BookmarksActivity.this, getString(R.string.error_network) + ": " + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        });
    }

    private void updateEmpty() {
        if (mAdapter.getCount() == 0) {
            mEmpty.setVisibility(View.VISIBLE);
            mEmpty.setText(mLoading ? getString(R.string.loading) : UiUtils.randomEmptyMessage());
        } else {
            mEmpty.setVisibility(View.GONE);
        }
    }
}
