package com.oldpix.open.beta;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.AdapterView;
import android.widget.Button;
import android.widget.ArrayAdapter;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;

import com.squareup.okhttp.Callback;
import com.squareup.okhttp.Request;
import com.squareup.okhttp.Response;

import java.io.IOException;
import java.net.ConnectException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.SocketTimeoutException;
import java.util.List;
import java.util.Map;

public class SettingsActivity extends Activity {

    private SettingsManager mSettings;
    private PixivClient mClient;
    private DirectConnectHelper mDirect;
    private Handler mMainHandler;

    private EditText mApiBase;
    private EditText mImgProxy;
    private EditText mDohUrl;
    private EditText mRefreshToken;
    private EditText mIpConfigUrl;
    private CheckBox mDirectMode;
    private Spinner mDownloadQuality;
    private Spinner mViewQuality;
    private Spinner mMaxImageLoad;
    private Spinner mRating;
    private Spinner mCacheMode;
    private TextView mCacheModeSummary;
    private EditText mDownloadDir;
    private TextView mLoginStatus;
    private CheckBox mAutoLogin;
    private Button mBtnClearCache;

    private CheckBox mProxyEnabled;
    private EditText mProxyHost;
    private EditText mProxyPort;
    private Button mBtnToggleProxyAuth;
    private View mProxyAuthContainer;
    private EditText mProxyUsername;
    private EditText mProxyPassword;
    private Button mBtnTestProxy;
    private Button mBtnSaveProxy;

    private final String[] DOWNLOAD_QUALITY_LABELS = {"低", "中", "原画"};
    private final String[] VIEW_QUALITY_LABELS = {"低", "高"};
    private final String[] MAX_IMAGE_LOAD_LABELS = {"5", "10", "15", "20", "30"};
    private final int[] MAX_IMAGE_LOAD_VALUES = {5, 10, 15, 20, 30};
    private final String[] RATING_LABELS = {"无限制级", "混合", "纯限制级"};
    private final String[] CACHE_MODE_LABELS = {"不缓存", "缓存", "强力缓存"};
    private final String[] CACHE_MODE_SUMMARIES = {
            "所有内容从网络实时加载，不保留任何缓存",
            "图片启用磁盘缓存，接口数据短期缓存（约 5 分钟）",
            "浏览过的作品自动保存到本地，断网可继续查看"
    };
    private boolean mUpdatingRating;
    private int mLastDownloadQuality = -1;
    private int mLastViewQuality = -1;
    private int mLastMaxImageLoad = -1;
    private int mLastCacheMode = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_settings);

        mSettings = new SettingsManager(this);
        mClient = new PixivClient(this);
        mDirect = new DirectConnectHelper(this);
        mMainHandler = new Handler(Looper.getMainLooper());

        mApiBase = (EditText) findViewById(R.id.api_base);
        mImgProxy = (EditText) findViewById(R.id.img_proxy);
        mDohUrl = (EditText) findViewById(R.id.doh_url);
        mRefreshToken = (EditText) findViewById(R.id.refresh_token);
        mIpConfigUrl = (EditText) findViewById(R.id.ip_config_url);
        mDirectMode = (CheckBox) findViewById(R.id.direct_mode);
        mDownloadQuality = (Spinner) findViewById(R.id.spinner_download_quality);
        mViewQuality = (Spinner) findViewById(R.id.spinner_view_quality);
        mMaxImageLoad = (Spinner) findViewById(R.id.spinner_max_image_load);
        mRating = (Spinner) findViewById(R.id.spinner_rating);
        mCacheMode = (Spinner) findViewById(R.id.spinner_cache_mode);
        mCacheModeSummary = (TextView) findViewById(R.id.cache_mode_summary);
        mDownloadDir = (EditText) findViewById(R.id.download_dir);
        mLoginStatus = (TextView) findViewById(R.id.login_status);
        mAutoLogin = (CheckBox) findViewById(R.id.cb_auto_login);
        mBtnClearCache = (Button) findViewById(R.id.btn_clear_cache);

        mProxyEnabled = (CheckBox) findViewById(R.id.cb_proxy_enabled);
        mProxyHost = (EditText) findViewById(R.id.proxy_host);
        mProxyPort = (EditText) findViewById(R.id.proxy_port);
        mBtnToggleProxyAuth = (Button) findViewById(R.id.btn_toggle_proxy_auth);
        mProxyAuthContainer = findViewById(R.id.proxy_auth_container);
        mProxyUsername = (EditText) findViewById(R.id.proxy_username);
        mProxyPassword = (EditText) findViewById(R.id.proxy_password);
        mBtnTestProxy = (Button) findViewById(R.id.btn_test_proxy);
        mBtnSaveProxy = (Button) findViewById(R.id.btn_save_proxy);

        setupAutoLoginListener();
        setupProxyListeners();
        setupRatingSpinner();
        setupCacheSpinner();

        ArrayAdapter<String> downloadAdapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, DOWNLOAD_QUALITY_LABELS);
        downloadAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        mDownloadQuality.setAdapter(downloadAdapter);

        ArrayAdapter<String> viewAdapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, VIEW_QUALITY_LABELS);
        viewAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        mViewQuality.setAdapter(viewAdapter);

        ArrayAdapter<String> maxLoadAdapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, MAX_IMAGE_LOAD_LABELS);
        maxLoadAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        mMaxImageLoad.setAdapter(maxLoadAdapter);

        setupQualityListeners();

        mBtnClearCache.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                confirmClearCache();
            }
        });

        findViewById(R.id.btn_back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });

        findViewById(R.id.btn_save_token).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveTokenAndLogin();
            }
        });

        findViewById(R.id.btn_logout).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                mSettings.clearAuth();
                loadSettings();
                UiUtils.toast(SettingsActivity.this, "已退出登录");
            }
        });

        findViewById(R.id.btn_save_network).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveNetwork();
            }
        });

        findViewById(R.id.btn_save_download_dir).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveDownloadDir();
            }
        });

        findViewById(R.id.btn_test_dns).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showDnsTestDialog();
            }
        });

        findViewById(R.id.btn_view_ip_pool).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showIpPoolDialog();
            }
        });

        findViewById(R.id.btn_update_ip_pool).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                updateIpPool();
            }
        });

        findViewById(R.id.btn_reset_ip_pool).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                DirectConnectHelper.resetFallback();
                UiUtils.toast(SettingsActivity.this, "已恢复默认 IP 池");
            }
        });

        loadSettings();
    }

    private void loadSettings() {
        mApiBase.setText(mSettings.getApiBase());
        mImgProxy.setText(mSettings.getImgProxy());
        mDohUrl.setText(DirectConnectHelper.getDohUrl());
        mRefreshToken.setText(mSettings.getRefreshToken());
        mDirectMode.setChecked(mSettings.isDirectMode());
        mDownloadDir.setText(mSettings.getDownloadDir());

        mAutoLogin.setOnCheckedChangeListener(null);
        mAutoLogin.setChecked(mSettings.isAutoLogin());
        setupAutoLoginListener();

        mDownloadQuality.setOnItemSelectedListener(null);
        mViewQuality.setOnItemSelectedListener(null);
        mMaxImageLoad.setOnItemSelectedListener(null);

        int dq = mSettings.getDownloadQuality();
        if (dq < 0 || dq >= DOWNLOAD_QUALITY_LABELS.length) dq = SettingsManager.QUALITY_LOW;
        mLastDownloadQuality = dq;
        mDownloadQuality.setSelection(dq);

        int vq = mSettings.getViewQuality();
        if (vq < 0 || vq >= VIEW_QUALITY_LABELS.length) vq = SettingsManager.QUALITY_LOW;
        mLastViewQuality = vq;
        mViewQuality.setSelection(vq);

        int maxLoad = mSettings.getMaxImageLoad();
        int maxLoadPos = 0;
        for (int i = 0; i < MAX_IMAGE_LOAD_VALUES.length; i++) {
            if (MAX_IMAGE_LOAD_VALUES[i] == maxLoad) {
                maxLoadPos = i;
                break;
            }
        }
        mLastMaxImageLoad = maxLoadPos;
        mMaxImageLoad.setSelection(maxLoadPos);

        mRating.setOnItemSelectedListener(null);
        int rating = mSettings.getRating();
        if (rating < 0 || rating >= RATING_LABELS.length) rating = SettingsManager.RATING_UNRESTRICTED;
        mUpdatingRating = true;
        mRating.setSelection(rating);
        mUpdatingRating = false;
        setupRatingSpinner();

        mCacheMode.setOnItemSelectedListener(null);
        int cacheMode = mSettings.getCacheMode();
        if (cacheMode < 0 || cacheMode >= CACHE_MODE_LABELS.length) cacheMode = SettingsManager.CACHE_MODE_NONE;
        mLastCacheMode = cacheMode;
        mCacheMode.setSelection(cacheMode);
        updateCacheModeSummary(cacheMode);
        setupCacheSpinner();

        setupQualityListeners();

        if (mSettings.isLoggedIn()) {
            mLoginStatus.setText("当前已登录 (UID: " + mSettings.getUserId() + ")");
        } else {
            mLoginStatus.setText("当前未登录");
        }

        mProxyEnabled.setOnCheckedChangeListener(null);
        mProxyEnabled.setChecked(mSettings.isProxyEnabled());
        mProxyHost.setText(mSettings.getProxyHost());
        mProxyPort.setText(mSettings.getProxyPort() > 0 ? String.valueOf(mSettings.getProxyPort()) : "");
        mProxyUsername.setText(mSettings.getProxyUsername());
        mProxyPassword.setText(mSettings.getProxyPassword());
        mProxyAuthContainer.setVisibility(View.GONE);
        mBtnToggleProxyAuth.setText(R.string.btn_show_proxy_auth);
        setupProxyListeners();
        updateProxyUiState();
    }

    private void setupQualityListeners() {
        mDownloadQuality.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position == mLastDownloadQuality) return;
                mLastDownloadQuality = position;
                mSettings.setDownloadQuality(position);
                UiUtils.toast(SettingsActivity.this, "下载质量已设为" + DOWNLOAD_QUALITY_LABELS[position]);
            }
            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        mViewQuality.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position == mLastViewQuality) return;
                mLastViewQuality = position;
                mSettings.setViewQuality(position);
                UiUtils.toast(SettingsActivity.this, "查看质量已设为" + VIEW_QUALITY_LABELS[position]);
            }
            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });

        mMaxImageLoad.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position == mLastMaxImageLoad) return;
                mLastMaxImageLoad = position;
                int value = MAX_IMAGE_LOAD_VALUES[position];
                mSettings.setMaxImageLoad(value);
                UiUtils.toast(SettingsActivity.this, "单次最多加载 " + value + " 张");
            }
            @Override
            public void onNothingSelected(AdapterView<?> parent) {}
        });
    }

    private void setupAutoLoginListener() {
        mAutoLogin.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                mSettings.setAutoLogin(isChecked);
                UiUtils.toast(SettingsActivity.this, isChecked ? "已开启自动登录" : "已关闭自动登录");
            }
        });
    }

    private void setupProxyListeners() {
        mProxyEnabled.setOnCheckedChangeListener(new android.widget.CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(android.widget.CompoundButton buttonView, boolean isChecked) {
                updateProxyUiState();
            }
        });

        mBtnToggleProxyAuth.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean show = mProxyAuthContainer.getVisibility() != View.VISIBLE;
                mProxyAuthContainer.setVisibility(show ? View.VISIBLE : View.GONE);
                mBtnToggleProxyAuth.setText(show ? R.string.btn_hide_proxy_auth : R.string.btn_show_proxy_auth);
            }
        });

        mBtnTestProxy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                testProxyConnection();
            }
        });

        mBtnSaveProxy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveProxySettings();
            }
        });
    }

    private void setupRatingSpinner() {
        if (mRating.getAdapter() == null) {
            ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, RATING_LABELS);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            mRating.setAdapter(adapter);
        }

        mRating.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (mUpdatingRating) return;
                int saved = mSettings.getRating();
                if (position == saved) return;

                int rating = position; // 0=safe, 1=mixed, 2=restricted
                if (rating == SettingsManager.RATING_MIXED || rating == SettingsManager.RATING_RESTRICTED) {
                    showRatingConfirmDialog(rating, position);
                } else {
                    mSettings.setRating(rating);
                }
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
    }

    private void setupCacheSpinner() {
        if (mCacheMode.getAdapter() == null) {
            ArrayAdapter<String> adapter = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, CACHE_MODE_LABELS);
            adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
            mCacheMode.setAdapter(adapter);
        }

        mCacheMode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                if (position == mLastCacheMode) return;
                mLastCacheMode = position;
                mSettings.setCacheMode(position);
                updateCacheModeSummary(position);
                OkHttpProvider.rebuild(SettingsActivity.this);
                ImageLoader.rebuild(SettingsActivity.this);
                PixivClient.clearNetworkCache();
                UiUtils.toast(SettingsActivity.this, "缓存模式已设为" + CACHE_MODE_LABELS[position]);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });
    }

    private void updateCacheModeSummary(int mode) {
        if (mode < 0 || mode >= CACHE_MODE_SUMMARIES.length) mode = SettingsManager.CACHE_MODE_NONE;
        mCacheModeSummary.setText(CACHE_MODE_SUMMARIES[mode]);
    }

    private void confirmClearCache() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.clear_cache_title)
                .setMessage(R.string.clear_cache_message)
                .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        doClearCache();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void doClearCache() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    com.squareup.okhttp.Cache cache = OkHttpProvider.get(SettingsActivity.this).getCache();
                    if (cache != null) cache.evictAll();
                } catch (Exception e) {
                    // ignore
                }
                PixivClient.clearNetworkCache();
                new HardCacheManager(SettingsActivity.this).clearAll();
                mMainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        UiUtils.toast(SettingsActivity.this, getString(R.string.clear_cache_done));
                    }
                });
            }
        }).start();
    }

    private void showRatingConfirmDialog(final int rating, final int position) {
        new AlertDialog.Builder(this)
                .setTitle(R.string.rating_dialog_title)
                .setMessage(R.string.rating_dialog_message)
                .setCancelable(false)
                .setPositiveButton("同意", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        mSettings.setRating(rating);
                    }
                })
                .setNegativeButton("取消", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        // 取消则回到无限制级
                        mUpdatingRating = true;
                        mRating.setSelection(SettingsManager.RATING_UNRESTRICTED);
                        mUpdatingRating = false;
                        mSettings.setRating(SettingsManager.RATING_UNRESTRICTED);
                    }
                })
                .show();
    }

    private void updateProxyUiState() {
        boolean enabled = mProxyEnabled.isChecked();
        mProxyHost.setEnabled(enabled);
        mProxyPort.setEnabled(enabled);
        mProxyUsername.setEnabled(enabled);
        mProxyPassword.setEnabled(enabled);
        mBtnToggleProxyAuth.setEnabled(enabled);
        mBtnTestProxy.setEnabled(enabled);
        // 保存按钮必须始终可点，否则取消勾选后无法保存“关闭代理”
        mBtnSaveProxy.setEnabled(true);
        if (!enabled) {
            // 关闭代理时顺手收起认证区，避免视觉混乱
            mProxyAuthContainer.setVisibility(View.GONE);
            mBtnToggleProxyAuth.setText(R.string.btn_show_proxy_auth);
        }
        // 走兼容封装，Android 2.3 没有 View.setAlpha，直接调用会闪退
        float alpha = enabled ? 1.0f : 0.4f;
        UiUtils.setViewAlpha(mProxyHost, alpha);
        UiUtils.setViewAlpha(mProxyPort, alpha);
        UiUtils.setViewAlpha(mProxyUsername, alpha);
        UiUtils.setViewAlpha(mProxyPassword, alpha);
    }

    private void saveNetwork() {
        mSettings.setApiBase(mApiBase.getText().toString().trim());
        mSettings.setImgProxy(mImgProxy.getText().toString().trim());
        mSettings.setDirectMode(mDirectMode.isChecked());
        DirectConnectHelper.setDohUrl(mDohUrl.getText().toString().trim());
        UiUtils.toast(this, "网络设置已保存");
    }

    private void saveDownloadDir() {
        String dir = mDownloadDir.getText().toString().trim();
        if (dir.length() == 0) dir = SettingsManager.DEFAULT_DOWNLOAD_DIR;
        mSettings.setDownloadDir(dir);
        mDownloadDir.setText(dir);
        UiUtils.toast(this, "下载目录已保存: " + dir);
    }

    private void testProxyConnection() {
        final String host = mProxyHost.getText().toString().trim();
        final int port = parseProxyPort();
        if (host.length() == 0) {
            UiUtils.alertError(this, "测试代理", "请先填写代理主机地址");
            return;
        }
        if (port <= 0 || port > 65535) {
            UiUtils.alertError(this, "测试代理", "端口无效，请输入 1-65535 之间的数字");
            return;
        }

        UiUtils.toast(this, "正在测试代理连接…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                Socket socket = null;
                try {
                    socket = new Socket();
                    socket.connect(new InetSocketAddress(host, port), 5000);
                    postProxyTestResult("代理连通正常", null);
                } catch (ConnectException e) {
                    postProxyTestResult("连接被拒绝：检查 IP、端口，确认代理允许局域网访问 (监听 0.0.0.0)", e);
                } catch (SocketTimeoutException e) {
                    postProxyTestResult("连接超时：网络不通，不在同一局域网", e);
                } catch (final Exception e) {
                    postProxyTestResult("连接失败：" + e.getMessage(), e);
                } finally {
                    if (socket != null) {
                        try { socket.close(); } catch (Exception ignored) {}
                    }
                }
            }
        }).start();
    }

    private void postProxyTestResult(final String message, final Exception detail) {
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                AlertDialog.Builder b = new AlertDialog.Builder(SettingsActivity.this)
                        .setTitle("代理测试结果")
                        .setMessage(message)
                        .setPositiveButton("确定", null);
                if (detail != null) {
                    b.setNeutralButton("详情", new DialogInterface.OnClickListener() {
                        @Override
                        public void onClick(DialogInterface dialog, int which) {
                            UiUtils.alertError(SettingsActivity.this, "测试代理", detail);
                        }
                    });
                }
                b.show();
            }
        });
    }

    private int parseProxyPort() {
        String s = mProxyPort.getText().toString().trim();
        if (s.length() == 0) return 0;
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void saveProxySettings() {
        boolean enabled = mProxyEnabled.isChecked();
        String host = mProxyHost.getText().toString().trim();
        int port = parseProxyPort();
        String username = mProxyUsername.getText().toString().trim();
        String password = mProxyPassword.getText().toString(); // 密码不 trim，允许空格

        if (enabled) {
            if (host.length() == 0) {
                UiUtils.alertError(this, "保存代理设置", "启用代理时必须填写代理主机");
                return;
            }
            if (port <= 0 || port > 65535) {
                UiUtils.alertError(this, "保存代理设置", "端口无效，请输入 1-65535 之间的数字");
                return;
            }
        }

        mSettings.setProxyEnabled(enabled);
        mSettings.setProxyHost(host);
        mSettings.setProxyPort(enabled ? port : 0);
        mSettings.setProxyUsername(username);
        mSettings.setProxyPassword(password);

        OkHttpProvider.rebuild(this);
        ImageLoader.rebuild(this);

        UiUtils.toast(this, "代理设置已保存并生效");
    }

    private void saveTokenAndLogin() {
        String token = mRefreshToken.getText().toString().trim();
        if (token.length() == 0) {
            UiUtils.alertError(this, "保存 Token", "请输入 refresh_token");
            return;
        }
        mSettings.setRefreshToken(token);
        UiUtils.toast(this, "Token 已保存，开始登录…");
        mClient.login(token, new PixivClient.ResultCallback<Void>() {
            @Override
            public void onSuccess(Void result) {
                if (isFinishing()) return;
                loadSettings();
                UiUtils.toast(SettingsActivity.this, "登录成功");
            }
            @Override
            public void onError(Exception e) {
                if (isFinishing()) return;
                UiUtils.alertError(SettingsActivity.this, "Token 登录", e);
            }
        });
    }

    private void showIpPoolDialog() {
        Map<String, List<String>> pool = DirectConnectHelper.getFallbackIps();
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, List<String>> entry : pool.entrySet()) {
            sb.append(entry.getKey()).append("\n");
            for (String ip : entry.getValue()) {
                sb.append("  ").append(ip).append("\n");
            }
            sb.append("\n");
        }
        if (sb.length() == 0) sb.append("IP 池为空");
        new AlertDialog.Builder(this)
                .setTitle("当前 IP 池")
                .setMessage(sb.toString())
                .setPositiveButton("确定", null)
                .show();
    }

    private void showDnsTestDialog() {
        final EditText input = new EditText(this);
        input.setHint(R.string.hint_test_host);
        input.setText("app-api.pixiv.net");
        new AlertDialog.Builder(this)
                .setTitle("测试 DoH 解析")
                .setView(input)
                .setPositiveButton("解析", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        String host = input.getText().toString().trim();
                        if (host.length() == 0) return;
                        doDnsTest(host);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void doDnsTest(final String host) {
        UiUtils.toast(this, "正在解析 " + host + "…");
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    final List<String> doh = mDirect.resolveByDoH(host);
                    final List<String> fallback = DirectConnectHelper.getFallbackIps().get(host);
                    mMainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            StringBuilder sb = new StringBuilder();
                            sb.append("域名: ").append(host).append("\n\n");
                            sb.append("DoH 结果:\n");
                            if (doh == null || doh.isEmpty()) {
                                sb.append("  无\n");
                            } else {
                                for (String ip : doh) sb.append("  ").append(ip).append("\n");
                            }
                            sb.append("\n兜底 IP:\n");
                            if (fallback == null || fallback.isEmpty()) {
                                sb.append("  无\n");
                            } else {
                                for (String ip : fallback) sb.append("  ").append(ip).append("\n");
                            }
                            new AlertDialog.Builder(SettingsActivity.this)
                                    .setTitle("解析结果")
                                    .setMessage(sb.toString())
                                    .setPositiveButton("确定", null)
                                    .show();
                        }
                    });
                } catch (final Exception e) {
                    mMainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            UiUtils.alertError(SettingsActivity.this, "DoH 解析", e);
                        }
                    });
                }
            }
        }).start();
    }

    private void updateIpPool() {
        String url = mIpConfigUrl.getText().toString().trim();
        if (url.length() == 0) {
            UiUtils.alertError(this, "更新 IP 池", "请输入配置 URL");
            return;
        }
        UiUtils.toast(this, "正在更新 IP 池…");
        mDirect.updateFallbackFromRemote(url, new Callback() {
            @Override
            public void onFailure(Request request, final IOException e) {
                mMainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        UiUtils.alertError(SettingsActivity.this, "更新 IP 池", e);
                    }
                });
            }
            @Override
            public void onResponse(Response response) throws IOException {
                mMainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        UiUtils.toast(SettingsActivity.this, "IP 池更新成功");
                        showIpPoolDialog();
                    }
                });
            }
        });
    }
}
