package com.oldpix.open.beta;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;

import java.io.File;
import java.util.List;

public class DownloadsActivity extends Activity implements DownloadManager.Listener {

    private ListView mList;
    private TextView mEmpty;
    private DownloadAdapter mAdapter;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_downloads);

        mList = (ListView) findViewById(R.id.list);
        mEmpty = (TextView) findViewById(R.id.empty);
        mAdapter = new DownloadAdapter();
        mList.setAdapter(mAdapter);

        mList.setOnItemClickListener(new AdapterView.OnItemClickListener() {
            @Override
            public void onItemClick(AdapterView<?> parent, View view, int position, long id) {
                DownloadManager.Item item = DownloadManager.get().getItems().get(position);
                if (item.done && item.file != null && item.file.exists()) {
                    openLocalImage(item.file);
                } else if (!item.done) {
                    DownloadManager.get().retry(item);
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

        loadHistory();
        DownloadManager.get().addListener(this);
        updateEmpty();
    }

    private void loadHistory() {
        List<DownloadManager.Item> items = DownloadManager.get().getItems();
        // 移除已完成项，避免重复加载历史
        for (int i = items.size() - 1; i >= 0; i--) {
            if (items.get(i).done) {
                items.remove(i);
            }
        }
        List<DownloadManager.Item> history = DownloadManager.get().loadHistory();
        if (history != null && !history.isEmpty()) {
            items.addAll(history);
        }
    }

    private void openLocalImage(File file) {
        Intent intent = new Intent(this, FullImageActivity.class);
        intent.putExtra("local_path", file.getAbsolutePath());
        intent.putExtra("title", file.getName());
        startActivity(intent);
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        DownloadManager.get().removeListener(this);
    }

    @Override
    public void onUpdate() {
        mAdapter.notifyDataSetChanged();
        updateEmpty();
    }

    private void updateEmpty() {
        if (mAdapter.getCount() == 0) {
            mEmpty.setVisibility(View.VISIBLE);
            mEmpty.setText(UiUtils.randomEmptyMessage());
        } else {
            mEmpty.setVisibility(View.GONE);
        }
    }
}
