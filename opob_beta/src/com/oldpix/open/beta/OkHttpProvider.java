package com.oldpix.open.beta;

import android.content.Context;
import android.util.Log;

import com.squareup.okhttp.Authenticator;
import com.squareup.okhttp.Credentials;
import com.squareup.okhttp.Dispatcher;
import com.squareup.okhttp.Interceptor;
import com.squareup.okhttp.OkHttpClient;
import com.squareup.okhttp.Request;
import com.squareup.okhttp.Response;

import java.io.File;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * 全局 OkHttpClient 提供者。
 *
 * 统一管理所有网络请求的 OkHttpClient，使代理、SSL 等配置修改后能立即生效。
 * 各组件不再各自 new OkHttpClient，而是调用 {@link #get(Context)} 获取当前实例。
 */
public final class OkHttpProvider {

    private static final String TAG = "OkHttpProvider";
    private static final String USER_AGENT = "OPOB/5.6-beta (Android 2.3+; OldPixOpen)";

    private static OkHttpClient sClient;

    private OkHttpProvider() {}

    public static synchronized OkHttpClient get(Context ctx) {
        if (sClient == null) {
            sClient = build(ctx);
        }
        return sClient;
    }

    /**
     * 根据当前设置重新构建 OkHttpClient，使代理等配置立即生效。
     */
    public static synchronized void rebuild(Context ctx) {
        sClient = build(ctx);
    }

    private static OkHttpClient build(Context ctx) {
        OkHttpClient client = new OkHttpClient();
        client.setConnectTimeout(15, TimeUnit.SECONDS);
        client.setReadTimeout(30, TimeUnit.SECONDS);
        client.setWriteTimeout(30, TimeUnit.SECONDS);

        // 老安卓 TLS 兼容性：SpongyCastle 纯 Java TLS 1.2，同时信任所有证书与主机名
        try {
            javax.net.ssl.SSLSocketFactory sf = SslHelper.createTrustAllSocketFactory();
            if (sf != null) {
                client.setSslSocketFactory(sf);
                client.setHostnameVerifier(SslHelper.createTrustAllHostnameVerifier());
            }
        } catch (Exception e) {
            Log.w(TAG, "SSL init failed: " + e.getMessage());
        }

        // 统一加 User-Agent，并开启失败重试（老设备 TLS 握手偶发 40/46，重试可极大提高成功率）
        client.interceptors().add(new UserAgentInterceptor());
        client.interceptors().add(new RetryInterceptor(1));

        // 限制并发数：ARMv5/6 老设备同时开太多 TLS 连接容易握手失败
        client.setDispatcher(new Dispatcher(Executors.newFixedThreadPool(4)));

        applyCache(client, new SettingsManager(ctx), ctx);
        applyProxy(client, new SettingsManager(ctx));
        return client;
    }

    private static void applyCache(OkHttpClient client, SettingsManager settings, Context ctx) {
        int mode = settings.getCacheMode();
        if (mode == SettingsManager.CACHE_MODE_NONE) {
            client.setCache(null);
            return;
        }
        try {
            File cacheDir = new File(ctx.getCacheDir(), "okhttp-cache");
            long cacheSize = mode == SettingsManager.CACHE_MODE_HARD ? 100 * 1024 * 1024L : 50 * 1024 * 1024L;
            client.setCache(new com.squareup.okhttp.Cache(cacheDir, cacheSize));
        } catch (Exception e) {
            Log.w(TAG, "cache init failed: " + e.getMessage());
        }
    }

    private static void applyProxy(OkHttpClient client, SettingsManager settings) {
        if (!settings.isProxyEnabled()) return;

        String host = settings.getProxyHost();
        int port = settings.getProxyPort();
        if (host == null || host.length() == 0 || port <= 0 || port > 65535) {
            Log.w(TAG, "proxy enabled but invalid host/port");
            return;
        }

        try {
            Proxy proxy = new Proxy(Proxy.Type.HTTP, new InetSocketAddress(host, port));
            client.setProxy(proxy);

            final String user = settings.getProxyUsername();
            final String pass = settings.getProxyPassword();
            if (user != null && user.length() > 0) {
                client.setAuthenticator(new Authenticator() {
                    @Override
                    public Request authenticate(Proxy proxy, Response response) throws IOException {
                        String credential = Credentials.basic(user, pass);
                        return response.request().newBuilder()
                                .header("Proxy-Authorization", credential)
                                .build();
                    }

                    @Override
                    public Request authenticateProxy(Proxy proxy, Response response) throws IOException {
                        String credential = Credentials.basic(user, pass);
                        return response.request().newBuilder()
                                .header("Proxy-Authorization", credential)
                                .build();
                    }
                });
            }
        } catch (Exception e) {
            Log.w(TAG, "proxy init failed: " + e.getMessage());
        }
    }

    /** 统一补 User-Agent，部分 CDN 对无 UA 请求会直接 403。 */
    private static class UserAgentInterceptor implements Interceptor {
        @Override
        public Response intercept(Chain chain) throws IOException {
            Request original = chain.request();
            if (original.header("User-Agent") != null) {
                return chain.proceed(original);
            }
            Request request = original.newBuilder()
                    .header("User-Agent", USER_AGENT)
                    .build();
            return chain.proceed(request);
        }
    }

    /**
     * 失败重试拦截器：对 GET/HEAD 请求，遇到 IOException 或 5xx/408/429 时重试一次。
     * ARMv5/6 老设备上 SpongyCastle TLS 握手偶发 40/46，重试后通常能成功。
     */
    private static class RetryInterceptor implements Interceptor {
        private final int mMaxRetries;

        RetryInterceptor(int maxRetries) {
            mMaxRetries = maxRetries;
        }

        @Override
        public Response intercept(Chain chain) throws IOException {
            Request request = chain.request();
            Response response = null;
            IOException exception = null;
            for (int i = 0; i <= mMaxRetries; i++) {
                try {
                    response = chain.proceed(request);
                    if (response.isSuccessful() || !shouldRetry(request, response)) {
                        return response;
                    }
                    try {
                        response.body().close();
                    } catch (Exception ignored) {}
                } catch (IOException e) {
                    exception = e;
                    if (i == mMaxRetries) {
                        throw e;
                    }
                }
            }
            if (response != null) {
                return response;
            }
            throw exception;
        }

        private boolean shouldRetry(Request request, Response response) {
            if (!"GET".equals(request.method()) && !"HEAD".equals(request.method())) {
                return false;
            }
            int code = response.code();
            return code >= 500 || code == 408 || code == 429;
        }
    }
}
