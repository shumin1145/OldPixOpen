package com.oldpix.open.beta;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.AbsListView;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;

import java.util.ArrayList;
import java.util.List;

public class SearchActivity extends Activity {

    private static final int PAGE_SIZE = 30;
    private static final int MAX_HISTORY = 5;
    private static final String PREFS_NAME = "PixivLiteSearch";
    private static final String KEY_HISTORY = "history";

    private EditText mKeyword;
    private ListView mList;
    private TextView mEmpty;
    private LinearLayout mHistoryList;
    private WaterfallAdapter mAdapter;
    private PixivClient mClient;
    private SettingsManager mSettings;

    private String mCurrentWord = "";
    private int mOffset = 0;
    private boolean mLoading = false;
    private boolean mHasMore = true;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_search);

        mClient = new PixivClient(this);
        mSettings = new SettingsManager(this);
        mKeyword = (EditText) findViewById(R.id.keyword);
        mList = (ListView) findViewById(R.id.list);
        mEmpty = (TextView) findViewById(R.id.empty);
        mHistoryList = (LinearLayout) findViewById(R.id.history_list);
        mAdapter = new WaterfallAdapter(this);
        mList.setAdapter(mAdapter);

        mAdapter.setOnItemClickListener(new WaterfallAdapter.OnItemClickListener() {
            @Override
            public void onItemClick(Illust illust) {
                Intent intent = new Intent(SearchActivity.this, DetailActivity.class);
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

        Button btnBack = (Button) findViewById(R.id.btn_back);
        Button btnGo = (Button) findViewById(R.id.btn_go);

        btnBack.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        btnGo.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doSearch();
            }
        });

        String keyword = getIntent().getStringExtra("keyword");
        if (keyword != null && keyword.length() > 0) {
            doSearch(keyword);
        }

        loadHistory();
    }

    private void doSearch() {
        String word = mKeyword.getText().toString().trim();
        if (word.length() == 0) {
            Toast.makeText(this, R.string.search_hint, Toast.LENGTH_SHORT).show();
            return;
        }
        doSearch(word);
    }

    private void doSearch(String word) {
        mCurrentWord = word;
        mKeyword.setText(word);
        mKeyword.setSelection(word.length());
        mOffset = 0;
        mHasMore = true;
        mAdapter.setData(null);
        mEmpty.setVisibility(View.VISIBLE);
        mEmpty.setText(R.string.loading);
        saveHistory(word);
        loadMore();
    }

    private void loadMore() {
        if (mLoading || !mHasMore || mCurrentWord.length() == 0) return;
        mLoading = true;
        mClient.search(mCurrentWord, mOffset, new PixivClient.ResultCallback<List<Illust>>() {
            @Override
            public void onSuccess(List<Illust> result) {
                if (isFinishing()) return;
                mLoading = false;
                List<Illust> filtered = ContentFilter.filter(result, mSettings.getRating());
                if (mOffset == 0) {
                    mAdapter.setData(filtered);
                } else {
                    mAdapter.addData(filtered);
                }
                // 以原始返回结果判断是否还有下一页，避免被过滤掉的整页误触结束
                if (result == null || result.isEmpty()) {
                    mHasMore = false;
                }
                mOffset += PAGE_SIZE;
                updateEmpty();
            }
            @Override
            public void onError(Exception e) {
                if (isFinishing()) return;
                mLoading = false;
                updateEmpty();
                Toast.makeText(SearchActivity.this, getString(R.string.error_network) + ": " + e.getMessage(), Toast.LENGTH_LONG).show();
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

    private void loadHistory() {
        mHistoryList.removeAllViews();
        List<String> history = readHistory();
        if (history.isEmpty()) {
            mHistoryList.setVisibility(View.GONE);
            return;
        }
        mHistoryList.setVisibility(View.VISIBLE);
        for (final String word : history) {
            Button btn = new Button(this);
            btn.setText(word);
            btn.setTextSize(12);
            btn.setTextColor(getResources().getColor(R.color.primary));
            btn.setBackgroundResource(R.drawable.bg_edit);
            btn.setPadding(12, 4, 12, 4);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, 8, 0);
            btn.setLayoutParams(lp);
            btn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    doSearch(word);
                }
            });
            mHistoryList.addView(btn);
        }
    }

    private void saveHistory(String word) {
        List<String> list = readHistory();
        list.remove(word);
        list.add(0, word);
        while (list.size() > MAX_HISTORY) {
            list.remove(list.size() - 1);
        }
        JSONArray arr = new JSONArray();
        for (String s : list) {
            arr.put(s);
        }
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        prefs.edit().putString(KEY_HISTORY, arr.toString()).commit();
        loadHistory();
    }

    private List<String> readHistory() {
        List<String> list = new ArrayList<String>();
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        String json = prefs.getString(KEY_HISTORY, "[]");
        try {
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i);
                if (s != null && s.length() > 0) {
                    list.add(s);
                }
            }
        } catch (JSONException e) {
            // ignore
        }
        return list;
    }
}
