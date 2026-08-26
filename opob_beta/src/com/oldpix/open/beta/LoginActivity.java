package com.oldpix.open.beta;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.content.Intent;
import android.graphics.Bitmap;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.webkit.SslErrorHandler;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ProgressBar;
import android.widget.TextView;

public class LoginActivity extends Activity {

    private SettingsManager mSettings;
    private PixivClient mClient;

    private Button mBtnWebLogin;
    private Button mBtnTokenLogin;
    private Button mBtnSettings;
    private EditText mRefreshToken;
    private TextView mStatus;
    private ProgressBar mProgress;
    private WebView mWebView;

    private String mCodeVerifier;
    private boolean mAutoLoginAttempted;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        mSettings = new SettingsManager(this);

        // 首次启动必须先同意免责声明
        if (!mSettings.isDisclaimerAccepted()) {
            showDisclaimerDialog();
        } else {
            init();
        }
    }

    private void showDisclaimerDialog() {
        new AlertDialog.Builder(this)
                .setTitle(R.string.disclaimer_title)
                .setMessage(R.string.disclaimer_text)
                .setCancelable(false)
                .setPositiveButton(R.string.disclaimer_confirm, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        mSettings.setDisclaimerAccepted(true);
                        init();
                    }
                })
                .setNegativeButton(R.string.disclaimer_deny, new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        finish();
                    }
                })
                .show();
    }

    private void init() {
        setContentView(R.layout.activity_login);

        mClient = new PixivClient(this);

        mBtnWebLogin = (Button) findViewById(R.id.btn_web_login);
        mBtnTokenLogin = (Button) findViewById(R.id.btn_token_login);
        mBtnSettings = (Button) findViewById(R.id.btn_settings);
        Button btnOffline = (Button) findViewById(R.id.btn_offline);
        mRefreshToken = (EditText) findViewById(R.id.refresh_token);
        mStatus = (TextView) findViewById(R.id.status);
        mProgress = (ProgressBar) findViewById(R.id.progress);
        mWebView = (WebView) findViewById(R.id.webview);

        setupWebView();

        mBtnWebLogin.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startWebLogin();
            }
        });

        mBtnTokenLogin.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                doTokenLogin();
            }
        });

        mBtnSettings.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(LoginActivity.this, SettingsActivity.class));
            }
        });

        btnOffline.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(LoginActivity.this, OfflineActivity.class));
            }
        });

        showStatus("未登录");

        // 优先尝试自动登录；如果启动自动登录，后续由回调决定进入主界面还是留在登录页
        if (tryAutoLogin()) return;

        // 没有启动自动登录，若已有 access_token 则直接进主界面
        if (mSettings.isLoggedIn()) {
            enterMain();
        }
    }

    private boolean tryAutoLogin() {
        if (mAutoLoginAttempted) return false;
        if (!mSettings.isAutoLogin()) return false;
        String token = mSettings.getRefreshToken();
        if (token == null || token.length() == 0) return false;
        mAutoLoginAttempted = true;
        showStatus("正在自动登录…");
        mProgress.setVisibility(View.VISIBLE);
        doTokenLogin(token, true);
        return true;
    }

    private void setupWebView() {
        mWebView.getSettings().setJavaScriptEnabled(true);
        mWebView.getSettings().setBuiltInZoomControls(true);
        mWebView.setWebChromeClient(new WebChromeClient());
        mWebView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, Bitmap favicon) {
                mProgress.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                mProgress.setVisibility(View.GONE);
            }

            @Override
            public void onReceivedError(WebView view, int errorCode, String description, String failingUrl) {
                mProgress.setVisibility(View.GONE);
                showStatus("页面加载失败 [" + errorCode + "]: " + description);
                UiUtils.alertError(LoginActivity.this, "OAuth 页面", "[" + errorCode + "] " + description);
            }

            @Override
            public void onReceivedSslError(WebView view, SslErrorHandler handler, android.net.http.SslError error) {
                // 老安卓证书兼容性：继续加载
                handler.proceed();
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url != null && url.startsWith(PixivClient.REDIRECT_URI)) {
                    handleRedirect(url);
                    return true;
                }
                // 兼容旧版回调 scheme
                if (url != null && url.startsWith("pixiv://account/login")) {
                    handleRedirect(url);
                    return true;
                }
                return false;
            }
        });
    }

    private void startWebLogin() {
        mCodeVerifier = PixivClient.generateCodeVerifier();
        String challenge = PixivClient.generateCodeChallenge(mCodeVerifier);
        if (challenge.length() == 0) {
            UiUtils.alertError(this, "生成登录参数", "PKCE challenge 生成失败");
            return;
        }
        String url = PixivClient.getOAuthLoginUrl(challenge);
        showStatus("正在打开 OAuth 页面…");
        mWebView.setVisibility(View.VISIBLE);
        mWebView.loadUrl(url);
    }

    private void handleRedirect(String url) {
        mWebView.setVisibility(View.GONE);
        mProgress.setVisibility(View.GONE);
        android.util.Log.d("PixivLite.Login", "handleRedirect: " + url);
        Uri uri = Uri.parse(url);
        String code = uri.getQueryParameter("code");
        String error = uri.getQueryParameter("error");
        android.util.Log.d("PixivLite.Login", "code=" + (code != null ? code.substring(0, Math.min(16, code.length())) + "..." : "null"));
        if (error != null && error.length() > 0) {
            String desc = uri.getQueryParameter("error_description");
            if (desc == null || desc.length() == 0) desc = error;
            UiUtils.alertError(this, "OAuth 授权", desc);
            return;
        }
        if (code == null || code.length() == 0) {
            UiUtils.alertError(this, "OAuth 授权", "未获取到授权码，请重试");
            return;
        }
        if (mCodeVerifier == null || mCodeVerifier.length() == 0) {
            UiUtils.alertError(this, "OAuth 授权", "code_verifier 丢失，请重试");
            return;
        }
        exchangeCode(code);
    }

    private void exchangeCode(final String code) {
        showStatus("正在换取 Token，请稍候…");
        mProgress.setVisibility(View.VISIBLE);
        mClient.exchangeCode(code, mCodeVerifier, new PixivClient.ResultCallback<Void>() {
            @Override
            public void onSuccess(Void result) {
                mProgress.setVisibility(View.GONE);
                UiUtils.toast(LoginActivity.this, "登录成功");
                enterMain();
            }
            @Override
            public void onError(Exception e) {
                mProgress.setVisibility(View.GONE);
                String msg = e != null && e.getMessage() != null ? e.getMessage() : "未知错误";
                showStatus("换取 Token 失败: " + msg);
                UiUtils.alertError(LoginActivity.this, "换取 Token", e);
            }
        });
    }

    private void doTokenLogin() {
        doTokenLogin(mRefreshToken.getText().toString().trim(), false);
    }

    private void doTokenLogin(String token, final boolean auto) {
        if (token == null || token.length() == 0) {
            UiUtils.alertError(this, "Token 登录", "请输入 refresh_token");
            return;
        }
        if (!auto) {
            mSettings.setRefreshToken(token);
        }
        mProgress.setVisibility(View.VISIBLE);
        showStatus(auto ? "正在自动登录…" : "正在登录…");
        mClient.login(token, new PixivClient.ResultCallback<Void>() {
            @Override
            public void onSuccess(Void result) {
                mProgress.setVisibility(View.GONE);
                if (isFinishing()) return;
                UiUtils.toast(LoginActivity.this, "登录成功");
                enterMain();
            }
            @Override
            public void onError(Exception e) {
                mProgress.setVisibility(View.GONE);
                if (isFinishing()) return;
                // 自动登录失败但还保留有旧 access_token 时，静默兜底进入主界面
                if (auto && mSettings.isLoggedIn()) {
                    enterMain();
                    return;
                }
                UiUtils.alertError(LoginActivity.this, "Token 登录", e);
                showStatus(auto ? "自动登录失败" : "登录失败");
            }
        });
    }

    private void enterMain() {
        Intent intent = new Intent(this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(intent);
        finish();
    }

    private void showStatus(String text) {
        mStatus.setText(text);
    }

    @Override
    public void onBackPressed() {
        if (mWebView.getVisibility() == View.VISIBLE) {
            mWebView.setVisibility(View.GONE);
            showStatus("已取消 WebView 登录");
            return;
        }
        super.onBackPressed();
    }
}
