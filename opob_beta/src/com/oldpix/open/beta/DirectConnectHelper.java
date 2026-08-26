package com.oldpix.open.beta;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.util.Log;

import com.squareup.okhttp.Callback;
import com.squareup.okhttp.Request;
import com.squareup.okhttp.Response;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 直连辅助类。
 *
 * Pixiv 在部分地区被 DNS 污染 / IP 封锁，老手机挂代理困难。
 * 这里提供：
 * 1. DNS-over-HTTPS（Cloudflare）解析域名
 * 2. 内置可用 IP 表兜底
 * 3. 图片代理 URL 重写
 *
 * 注意：DoH 与内置 IP 均可能失效，用户可在设置里自行替换。
 */
public class DirectConnectHelper {

    private static final String TAG = "PixivLite.Direct";

    // DoH 解析服务，尽量使用 1.1.1.1（部分地区 DoH 也受限，可换）
    private static String DOH_URL = "https://1.1.1.1/dns-query";

    // 内置兜底 IP（会随网络环境变化，仅作示例与应急）
    private static final Map<String, List<String>> DEFAULT_FALLBACK = new HashMap<String, List<String>>();
    private static final Map<String, List<String>> FALLBACK_IPS = Collections.synchronizedMap(new HashMap<String, List<String>>());

    static {
        DEFAULT_FALLBACK.put("app-api.pixiv.net", Arrays.asList("210.140.131.219", "210.140.131.223"));
        DEFAULT_FALLBACK.put("oauth.secure.pixiv.net", Arrays.asList("210.140.131.219", "210.140.131.223"));
        DEFAULT_FALLBACK.put("i.pximg.net", Arrays.asList("210.140.131.145", "210.140.131.146"));
        DEFAULT_FALLBACK.put("www.pixiv.net", Arrays.asList("210.140.131.219", "210.140.131.220"));
        resetFallback();
    }

    private final Context mContext;
    private final Map<String, List<String>> mResolved = Collections.synchronizedMap(new HashMap<String, List<String>>());

    public DirectConnectHelper(Context ctx) {
        mContext = ctx.getApplicationContext();
    }

    public static void setDohUrl(String url) {
        if (url != null && url.length() > 0) {
            DOH_URL = url;
        }
    }

    public static String getDohUrl() {
        return DOH_URL;
    }

    public static void resetFallback() {
        FALLBACK_IPS.clear();
        FALLBACK_IPS.putAll(DEFAULT_FALLBACK);
    }

    /**
     * 判断当前设备是否有可用网络（Wi-Fi / 移动数据）。
     * 注意：有网不代表一定能连上 pixiv 服务器，仅作快速判断。
     */
    public static boolean isNetworkAvailable(Context ctx) {
        try {
            ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            NetworkInfo info = cm.getActiveNetworkInfo();
            return info != null && info.isConnected();
        } catch (Exception e) {
            return false;
        }
    }

    public static Map<String, List<String>> getFallbackIps() {
        return new HashMap<String, List<String>>(FALLBACK_IPS);
    }

    public static void setFallbackIps(String host, List<String> ips) {
        if (host == null || host.length() == 0 || ips == null || ips.isEmpty()) return;
        FALLBACK_IPS.put(host, new ArrayList<String>(ips));
    }

    /**
     * 将图片 URL 按用户配置重写（例如使用 PixivCat/Pixiv.re 等反向代理）。
     */
    public static String rewriteImageUrl(String url, String proxyPrefix) {
        if (url == null || url.length() == 0) return url;
        if (proxyPrefix == null || proxyPrefix.length() == 0) return url;
        String path = url;
        if (path.startsWith("http://") || path.startsWith("https://")) {
            int idx = path.indexOf('/', 8);
            if (idx > 0) {
                path = path.substring(idx);
            }
        }
        String base = proxyPrefix;
        if (base.endsWith("/")) base = base.substring(0, base.length() - 1);
        return base + path;
    }

    /**
     * 尝试解析域名返回可用 IP。
     */
    public List<String> resolve(String host) {
        synchronized (mResolved) {
            if (mResolved.containsKey(host)) {
                return mResolved.get(host);
            }
            // 先返回兜底 IP，避免在主线程同步 DoH 导致 NetworkOnMainThreadException/ANR；
            // 同时在后台异步解析 DoH 并更新缓存。
            List<String> result = new ArrayList<String>();
            if (FALLBACK_IPS.containsKey(host)) {
                result.addAll(FALLBACK_IPS.get(host));
            }
            mResolved.put(host, result);
            final String h = host;
            new Thread(new Runnable() {
                @Override
                public void run() {
                    doAsyncResolve(h);
                }
            }).start();
            return result;
        }
    }

    private void doAsyncResolve(String host) {
        try {
            List<String> doh = resolveByDoH(host);
            if (doh != null && !doh.isEmpty()) {
                List<String> updated = new ArrayList<String>(doh);
                if (FALLBACK_IPS.containsKey(host)) {
                    for (String ip : FALLBACK_IPS.get(host)) {
                        if (!updated.contains(ip)) {
                            updated.add(ip);
                        }
                    }
                }
                synchronized (mResolved) {
                    mResolved.put(host, updated);
                }
            }
        } catch (Throwable t) {
            Log.w(TAG, "DoH failed for " + host + ": " + t.getMessage());
        }
    }

    /**
     * 获取一个可用 IP，失败返回 null。
     */
    public String pickIp(String host) {
        List<String> ips = resolve(host);
        if (ips == null || ips.isEmpty()) return null;
        return ips.get(0);
    }

    /**
     * 通过 DoH JSON API 解析 A 记录。
     */
    public List<String> resolveByDoH(String host) throws IOException {
        List<String> out = new ArrayList<String>();
        String url = DOH_URL + "?name=" + host + "&type=A";
        Request req = new Request.Builder()
                .url(url)
                .header("Accept", "application/dns-json")
                .build();
        Response resp = OkHttpProvider.get(mContext).newCall(req).execute();
        if (!resp.isSuccessful()) {
            resp.body().close();
            return out;
        }
        String body = resp.body().string();
        try {
            JSONObject json = new JSONObject(body);
            JSONArray answers = json.optJSONArray("Answer");
            if (answers != null) {
                for (int i = 0; i < answers.length(); i++) {
                    JSONObject ans = answers.getJSONObject(i);
                    String data = ans.optString("data", "");
                    if (data.length() > 0 && data.indexOf('.') > 0) {
                        out.add(data);
                    }
                }
            }
        } catch (Exception e) {
            Log.w(TAG, "DoH parse error: " + e.getMessage());
        }
        return out;
    }

    /**
     * 异步更新内置 IP 表（可从设置里的远端配置地址拉取）。
     */
    public void updateFallbackFromRemote(final String configUrl, final Callback cb) {
        if (configUrl == null || configUrl.length() == 0) {
            if (cb != null) cb.onFailure(null, new IOException("配置地址为空"));
            return;
        }
        Request req = new Request.Builder().url(configUrl).build();
        OkHttpProvider.get(mContext).newCall(req).enqueue(new Callback() {
            @Override
            public void onFailure(Request request, IOException e) {
                if (cb != null) cb.onFailure(request, e);
            }
            @Override
            public void onResponse(Response response) throws IOException {
                if (!response.isSuccessful()) {
                    if (cb != null) cb.onFailure(response.request(), new IOException("HTTP " + response.code()));
                    return;
                }
                try {
                    String body = response.body().string();
                    JSONObject json = new JSONObject(body);
                    JSONArray hosts = json.names();
                    if (hosts != null) {
                        for (int i = 0; i < hosts.length(); i++) {
                            String host = hosts.getString(i);
                            JSONArray arr = json.optJSONArray(host);
                            if (arr != null) {
                                List<String> list = new ArrayList<String>();
                                for (int j = 0; j < arr.length(); j++) {
                                    list.add(arr.getString(j));
                                }
                                FALLBACK_IPS.put(host, list);
                            }
                        }
                    }
                    if (cb != null) cb.onResponse(response);
                } catch (Exception e) {
                    if (cb != null) cb.onFailure(response.request(), new IOException(e));
                }
            }
        });
    }

}
