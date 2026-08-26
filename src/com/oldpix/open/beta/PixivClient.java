package com.oldpix.open.beta;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.util.Log;

import com.squareup.okhttp.Callback;
import com.squareup.okhttp.FormEncodingBuilder;
import com.squareup.okhttp.OkHttpClient;
import com.squareup.okhttp.Request;
import com.squareup.okhttp.Response;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;


/**
 * Pixiv API 客户端（okhttp 2.x，兼容 Android 2.3）。
 *
 * 支持：
 * - OAuth WebView 授权码登录（PKCE）
 * - refresh_token 登录
 * - 日/周/月/新人/原创排行
 * - 关键词搜索
 * - 作品详情
 * - 直连模式（DoH + 可用 IP + SSL 兼容）
 */
public class PixivClient {

    private static final String TAG = "PixivLite.Client";

    public static final String CLIENT_ID = "MOBrBDS8blbauoSck0ZfDbtuzpyT";
    // 2024/2025 当前 Pixiv Android App 使用的 client_secret
    public static final String CLIENT_SECRET = "lsACyCD94FhDUtGTXi3QzcFE2uU1hqtDaKeqrdwj";
    // X-Client-Hash 计算用 hash_secret（不是 client_secret）
    public static final String HASH_SECRET = "28c1fdd170a5204386cb1313c7077b34f83e4aaf4aa829ce78c231e05b0bae2c";
    // WebView OAuth 回调地址
    public static final String REDIRECT_URI = "https://app-api.pixiv.net/web/v1/users/auth/pixiv/callback";
    // 当前 client_id/secret 对应 iOS App 头，Android 头会导致 API 400
    public static final String USER_AGENT = "PixivIOSApp/7.13.3 (iOS 14.6; iPhone X)";

    // 随机主页用的翻页上限。
    // R18 日榜实际只有 300 名，周榜约 500 名，offset 越过榜尾接口会返回空 illusts 数组，
    // 之前统一按 450 随机，日榜有三成多的概率直接抽到空页，所以按榜单分别收紧。
    private static final int RANK_DAY_OFFSET_MAX = 240;
    private static final int RANK_WEEK_OFFSET_MAX = 420;
    private static final int SEARCH_OFFSET_MAX = 900;
    private static final java.util.Random RANDOM = new java.util.Random();

    private final Context mContext;
    private final SettingsManager mSettings;
    private final DirectConnectHelper mDirect;
    private final Handler mMainHandler;

    public interface ResultCallback<T> {
        void onSuccess(T result);
        void onError(Exception e);
    }

    public interface PagedCallback<T> {
        void onSuccess(T result, Long nextId);
        void onError(Exception e);
    }

    public PixivClient(Context ctx) {
        mContext = ctx.getApplicationContext();
        mSettings = new SettingsManager(mContext);
        mDirect = new DirectConnectHelper(mContext);
        mMainHandler = new Handler(Looper.getMainLooper());
    }

    private OkHttpClient client() {
        return OkHttpProvider.get(mContext);
    }

    /**
     * 生成 PKCE code_verifier。
     */
    public static String generateCodeVerifier() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return base64UrlEncode(bytes);
    }

    /**
     * 由 code_verifier 生成 code_challenge（S256）。
     */
    public static String generateCodeChallenge(String verifier) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(verifier.getBytes("UTF-8"));
            return base64UrlEncode(digest);
        } catch (Exception e) {
            return "";
        }
    }

    private static String base64UrlEncode(byte[] data) {
        String s = Base64.encodeToString(data, Base64.URL_SAFE | Base64.NO_PADDING | Base64.NO_WRAP);
        return s.replace("\n", "");
    }

    /**
     * 获取 WebView OAuth 登录 URL。
     */
    public static String getOAuthLoginUrl(String codeChallenge) {
        return "https://app-api.pixiv.net/web/v1/login?code_challenge=" + codeChallenge
                + "&code_challenge_method=S256&client=pixiv-android";
    }

    /**
     * URL 与原始 Host 信息。
     *
     * 直连模式下 URL 中的域名会被替换为 IP，但 HTTP Host 头必须保留原始域名，
     * 否则服务器无法识别虚拟主机，SSL/TLS 握手后也会 Read timed out。
     */
    private static class UrlInfo {
        final String url;
        final String host;
        UrlInfo(String url, String host) {
            this.url = url;
            this.host = host;
        }
    }

    /**
     * 构建目标 URL，直连模式下尝试替换为 IP，但保留原始域名给 Host 头使用。
     */
    private UrlInfo makeUrl(String base, String path) {
        String originalHost;
        try {
            originalHost = new java.net.URL(base).getHost();
        } catch (Exception e) {
            originalHost = "";
        }

        if (mSettings.isDirectMode()) {
            try {
                java.net.URL u = new java.net.URL(base);
                String host = u.getHost();
                String ip = mDirect.pickIp(host);
                if (ip != null) {
                    String url = u.getProtocol() + "://" + ip + (u.getPort() == -1 ? "" : ":" + u.getPort()) + (path.startsWith("/") ? path : "/" + path);
                    Log.d(TAG, "makeUrl direct: " + host + " -> " + ip + ", path=" + path);
                    return new UrlInfo(url, host);
                }
            } catch (Exception e) {
                Log.w(TAG, "makeUrl error: " + e.getMessage());
            }
        }
        String b = base;
        if (b.endsWith("/")) b = b.substring(0, b.length() - 1);
        return new UrlInfo(b + (path.startsWith("/") ? path : "/" + path), originalHost);
    }

    /**
     * 添加请求头，直连模式需要显式 Host（使用原始域名，不是 IP）。
     *
     * Pixiv 接口校验：
     * - App-OS / App-OS-Version / App-Version
     * - X-Client-Time / X-Client-Hash（md5(client_time + hash_secret)）
     */
    private Request.Builder baseRequest(UrlInfo info) {
        Request.Builder b = new Request.Builder().url(info.url);
        b.header("User-Agent", USER_AGENT);
        b.header("Accept-Language", "zh-CN,zh;q=0.9,en;q=0.8");
        b.header("Accept", "application/json");
        b.header("App-OS", "ios");
        b.header("App-OS-Version", "14.6");
        b.header("App-Version", "7.13.3");

        String clientTime = getClientTime();
        String clientHash = getClientHash(clientTime);
        b.header("X-Client-Time", clientTime);
        b.header("X-Client-Hash", clientHash);

        String accessToken = mSettings.getAccessToken();
        if (accessToken.length() > 0) {
            b.header("Authorization", "Bearer " + accessToken);
        }

        if (mSettings.isDirectMode() && info.host != null && info.host.length() > 0) {
            b.header("Host", info.host);
            Log.d(TAG, "baseRequest direct, Host=" + info.host + ", url=" + info.url);
        }
        return b;
    }

    private static String getClientTime() {
        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss+00:00", Locale.US);
        sdf.setTimeZone(TimeZone.getTimeZone("UTC"));
        return sdf.format(new Date());
    }

    private static String getClientHash(String clientTime) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest((clientTime + HASH_SECRET).getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) {
                String hex = Integer.toHexString(b & 0xFF);
                if (hex.length() == 1) sb.append('0');
                sb.append(hex);
            }
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }

    /**
     * 使用 authorization_code 换取 access_token（WebView 登录后调用）。
     */
    public void exchangeCode(String code, String codeVerifier, final ResultCallback<Void> cb) {
        UrlInfo info = makeUrl(SettingsManager.DEFAULT_OAUTH_URL, "/auth/token");
        Log.d(TAG, "exchangeCode url=" + info.url + " host=" + info.host);
        FormEncodingBuilder form = new FormEncodingBuilder();
        form.add("client_id", CLIENT_ID);
        form.add("client_secret", CLIENT_SECRET);
        form.add("grant_type", "authorization_code");
        form.add("code", code);
        form.add("redirect_uri", REDIRECT_URI);
        form.add("code_verifier", codeVerifier);
        form.add("include_policy", "true");

        Request req = baseRequest(info)
                .post(form.build())
                .build();

        client().newCall(req).enqueue(new TokenCallback(cb));
    }

    /**
     * 使用 refresh_token 换取 access_token。
     */
    public void login(String refreshToken, final ResultCallback<Void> cb) {
        UrlInfo info = makeUrl(SettingsManager.DEFAULT_OAUTH_URL, "/auth/token");
        Log.d(TAG, "login url=" + info.url + " host=" + info.host);
        FormEncodingBuilder form = new FormEncodingBuilder();
        form.add("client_id", CLIENT_ID);
        form.add("client_secret", CLIENT_SECRET);
        form.add("grant_type", "refresh_token");
        form.add("refresh_token", refreshToken);
        form.add("include_policy", "true");

        Request req = baseRequest(info)
                .post(form.build())
                .build();

        client().newCall(req).enqueue(new TokenCallback(cb));
    }

    private void handleTokenResponse(Response response, ResultCallback<Void> cb) throws IOException {
        if (response.body() == null) {
            postError(cb, new IOException("empty response body"));
            return;
        }
        String body = response.body().string();
        Log.d(TAG, "token response code=" + response.code() + " body=" + body);
        if (!response.isSuccessful()) {
            postError(cb, new IOException("HTTP " + response.code() + "\n" + body));
            return;
        }
        try {
            JSONObject json = new JSONObject(body);
            // 顶层 error 优先处理
            if (json.has("error")) {
                String err = json.optString("error", "");
                String desc = json.optString("error_description", "");
                if (desc.length() > 0) err = desc;
                if (err.length() == 0) err = "OAuth error";
                postError(cb, new IOException(err + "\n" + body));
                return;
            }
            JSONObject resp = json.optJSONObject("response");
            if (resp == null) {
                postError(cb, new IOException("no response object\n" + body));
                return;
            }
            String access = resp.optString("access_token", "");
            String refresh = resp.optString("refresh_token", "");
            JSONObject user = resp.optJSONObject("user");
            long userId = 0;
            if (user != null) userId = user.optLong("id");
            if (access.length() == 0) {
                postError(cb, new IOException("empty access_token\n" + body));
                return;
            }
            mSettings.setAccessToken(access);
            if (refresh.length() > 0) mSettings.setRefreshToken(refresh);
            mSettings.setUserId(userId);
            postSuccess(cb, null);
        } catch (Exception e) {
            postError(cb, e);
        }
    }

    private class TokenCallback implements Callback {
        private final ResultCallback<Void> mCb;
        TokenCallback(ResultCallback<Void> cb) { mCb = cb; }
        @Override
        public void onFailure(Request request, IOException e) {
            Log.w(TAG, "token request failed: " + e.getMessage(), e);
            postError(mCb, e);
        }
        @Override
        public void onResponse(Response response) throws IOException {
            handleTokenResponse(response, mCb);
        }
    }

    public void ranking(String mode, int offset, final ResultCallback<List<Illust>> cb) {
        String path = "/v1/illust/ranking?mode=" + mapRankingMode(mode) + "&offset=" + offset;
        apiGet(mSettings.getApiBase(), path, cb);
    }

    private String mapRankingMode(String mode) {
        if (mSettings.getRating() != SettingsManager.RATING_RESTRICTED) return mode;
        if ("day".equals(mode)) return "day_r18";
        if ("week".equals(mode)) return "week_r18";
        // Pixiv 没有 month/week_rookie/week_original 的 R18 排行，fallback 到日/周 R18 保证有图
        if ("month".equals(mode)) return "day_r18";
        if ("week_rookie".equals(mode)) return "week_r18";
        if ("week_original".equals(mode)) return "week_r18";
        return mode;
    }

    public void bookmarks(long userId, Long maxBookmarkId, final PagedCallback<List<Illust>> cb) {
        String path = "/v1/user/bookmarks/illust?filter=for_ios&restrict=public&user_id=" + userId;
        if (maxBookmarkId != null && maxBookmarkId > 0) {
            path += "&max_bookmark_id=" + maxBookmarkId;
        }
        UrlInfo info = makeUrl(mSettings.getApiBase(), path);
        Request req = baseRequest(info).build();
        client().newCall(req).enqueue(new Callback() {
            @Override
            public void onFailure(Request request, final IOException e) {
                postPagedError(cb, e);
            }
            @Override
            public void onResponse(Response response) throws IOException {
                String body = response.body().string();
                Log.d(TAG, "bookmarks response code=" + response.code() + " body=" + body);
                if (!response.isSuccessful()) {
                    postPagedError(cb, new IOException("HTTP " + response.code() + "\n" + body));
                    return;
                }
                try {
                    JSONObject json = new JSONObject(body);
                    JSONArray arr = json.optJSONArray("illusts");
                    List<Illust> list = new ArrayList<Illust>();
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject obj = arr.optJSONObject(i);
                            if (obj != null) list.add(Illust.fromJson(obj));
                        }
                    }
                    Long nextId = parseNextBookmarkId(json.optString("next_url", ""));
                    postPagedSuccess(cb, list, nextId);
                } catch (Exception e) {
                    postPagedError(cb, e);
                }
            }
        });
    }

    private Long parseNextBookmarkId(String nextUrl) {
        if (nextUrl == null || nextUrl.length() == 0) return null;
        try {
            int idx = nextUrl.indexOf("max_bookmark_id=");
            if (idx < 0) return null;
            String sub = nextUrl.substring(idx + "max_bookmark_id=".length());
            int end = sub.indexOf("&");
            if (end > 0) sub = sub.substring(0, end);
            return Long.parseLong(sub);
        } catch (Exception e) {
            return null;
        }
    }

    public void recommended(int offset, final ResultCallback<List<Illust>> cb) {
        // 纯限制级下推荐接口基本不返回 R18，改为在多个 R18 内容源之间随机取页
        if (mSettings.getRating() == SettingsManager.RATING_RESTRICTED) {
            randomRestrictedFeed(cb);
            return;
        }
        String path = "/v1/illust/recommended?include_ranking_label=true&offset=" + offset + "&filter=for_ios";
        apiGet(mSettings.getApiBase(), path, cb);
    }

    /**
     * 纯限制级随机主页。
     *
     * 原实现固定用「R-18 标签搜索 + 按时间倒序 + offset 0」，每次刷新拿到的都是同一批最新投稿，
     * 且完全没有人气筛选。这里改为在三个内容源之间随机挑选，并随机跳页：
     * - R18 日榜：人气最高，时效性强；
     * - R18 周榜：覆盖面更广；
     * - R-18 标签最新：兜底，保证冷门时段也有量。
     *
     * 三个源合计候选量在一千五百件以上，配合调用方的已看过去重，连续刷新基本不会撞图。
     */
    private void randomRestrictedFeed(final ResultCallback<List<Illust>> cb) {
        int dice = RANDOM.nextInt(100);
        if (dice < 40) {
            apiGet(mSettings.getApiBase(),
                    "/v1/illust/ranking?mode=day_r18&offset=" + randomPage(RANK_DAY_OFFSET_MAX), cb);
        } else if (dice < 70) {
            apiGet(mSettings.getApiBase(),
                    "/v1/illust/ranking?mode=week_r18&offset=" + randomPage(RANK_WEEK_OFFSET_MAX), cb);
        } else {
            search("R-18", randomPage(SEARCH_OFFSET_MAX), cb);
        }
    }

    /**
     * 随机取一个 PAGE_SIZE 整数倍的页码起点，贴合接口每页 30 条的分页粒度。
     */
    private static int randomPage(int max) {
        int pages = max / 30;
        if (pages <= 0) return 0;
        return RANDOM.nextInt(pages + 1) * 30;
    }

    public void search(String word, int offset, final ResultCallback<List<Illust>> cb) {
        String encoded;
        try {
            encoded = java.net.URLEncoder.encode(word, "UTF-8");
        } catch (Exception e) {
            encoded = word;
        }
        String path = "/v1/search/illust?word=" + encoded + "&search_target=partial_match_for_tags&sort=date_desc&offset=" + offset;
        // 纯限制级下去掉 for_ios filter，否则 R18 结果会被过滤
        if (mSettings.getRating() != SettingsManager.RATING_RESTRICTED) {
            path += "&filter=for_ios";
        }
        apiGet(mSettings.getApiBase(), path, cb);
    }

    public void detail(long illustId, final ResultCallback<Illust> cb) {
        String path = "/v1/illust/detail?illust_id=" + illustId;
        UrlInfo info = makeUrl(mSettings.getApiBase(), path);
        Log.d(TAG, "detail url=" + info.url + " host=" + info.host);
        Request req = baseRequest(info).build();
        client().newCall(req).enqueue(new Callback() {
            @Override
            public void onFailure(Request request, final IOException e) {
                postError(cb, e);
            }
            @Override
            public void onResponse(Response response) throws IOException {
                String body = response.body().string();
                Log.d(TAG, "detail response code=" + response.code() + " body=" + body);
                if (!response.isSuccessful()) {
                    postError(cb, new IOException("HTTP " + response.code() + "\n" + body));
                    return;
                }
                try {
                    JSONObject json = new JSONObject(body);
                    JSONObject illustObj = json.optJSONObject("illust");
                    if (illustObj == null) {
                        postError(cb, new IOException("illust not found"));
                        return;
                    }
                    postSuccess(cb, Illust.fromJson(illustObj));
                } catch (Exception e) {
                    postError(cb, e);
                }
            }
        });
    }

    /**
     * 收藏作品。
     */
    public void bookmark(long illustId, final ResultCallback<Void> cb) {
        UrlInfo info = makeUrl(mSettings.getApiBase(), "/v2/illust/bookmark/add");
        FormEncodingBuilder form = new FormEncodingBuilder();
        form.add("illust_id", String.valueOf(illustId));
        form.add("restrict", "public");

        Request req = baseRequest(info)
                .post(form.build())
                .build();
        client().newCall(req).enqueue(new Callback() {
            @Override
            public void onFailure(Request request, IOException e) {
                postError(cb, e);
            }
            @Override
            public void onResponse(Response response) throws IOException {
                String body = response.body().string();
                Log.d(TAG, "bookmark response code=" + response.code() + " body=" + body);
                if (!response.isSuccessful()) {
                    postError(cb, new IOException("HTTP " + response.code() + "\n" + body));
                    return;
                }
                postSuccess(cb, null);
            }
        });
    }

    public void bookmarkDelete(long illustId, final ResultCallback<Void> cb) {
        UrlInfo info = makeUrl(mSettings.getApiBase(), "/v1/illust/bookmark/delete");
        FormEncodingBuilder form = new FormEncodingBuilder();
        form.add("illust_id", String.valueOf(illustId));

        Request req = baseRequest(info)
                .post(form.build())
                .build();
        client().newCall(req).enqueue(new Callback() {
            @Override
            public void onFailure(Request request, IOException e) {
                postError(cb, e);
            }
            @Override
            public void onResponse(Response response) throws IOException {
                String body = response.body().string();
                Log.d(TAG, "bookmarkDelete response code=" + response.code() + " body=" + body);
                if (!response.isSuccessful()) {
                    postError(cb, new IOException("HTTP " + response.code() + "\n" + body));
                    return;
                }
                postSuccess(cb, null);
            }
        });
    }

    /**
     * 获取作品评论。
     */
    public void comments(long illustId, final ResultCallback<List<Comment>> cb) {
        String path = "/v3/illust/comments?filter=for_ios&include_total_comments=true&illust_id=" + illustId;
        UrlInfo info = makeUrl(mSettings.getApiBase(), path);
        Request req = baseRequest(info).build();
        client().newCall(req).enqueue(new Callback() {
            @Override
            public void onFailure(Request request, IOException e) {
                postError(cb, e);
            }
            @Override
            public void onResponse(Response response) throws IOException {
                String body = response.body().string();
                Log.d(TAG, "comments response code=" + response.code() + " body=" + body);
                if (!response.isSuccessful()) {
                    postError(cb, new IOException("HTTP " + response.code() + "\n" + body));
                    return;
                }
                try {
                    JSONObject json = new JSONObject(body);
                    JSONArray arr = json.optJSONArray("comments");
                    postSuccess(cb, Comment.listFromJson(arr));
                } catch (Exception e) {
                    postError(cb, e);
                }
            }
        });
    }

    private void apiGet(String base, String path, final ResultCallback<List<Illust>> cb) {
        final String cacheKey = base + path;
        final int cacheMode = mSettings.getCacheMode();
        if (cacheMode != SettingsManager.CACHE_MODE_NONE) {
            String cached = NetworkCache.get(cacheKey, cacheMode);
            if (cached != null) {
                try {
                    JSONObject json = new JSONObject(cached);
                    JSONArray arr = json.optJSONArray("illusts");
                    List<Illust> list = new ArrayList<Illust>();
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject obj = arr.optJSONObject(i);
                            if (obj != null) list.add(Illust.fromJson(obj));
                        }
                    }
                    postSuccess(cb, list);
                    return;
                } catch (Exception e) {
                    // 缓存解析失败则继续请求网络
                }
            }
        }

        UrlInfo info = makeUrl(base, path);
        Log.d(TAG, "apiGet url=" + info.url + " host=" + info.host);
        Request req = baseRequest(info).build();
        client().newCall(req).enqueue(new Callback() {
            @Override
            public void onFailure(Request request, final IOException e) {
                postError(cb, e);
            }
            @Override
            public void onResponse(Response response) throws IOException {
                String body = response.body().string();
                Log.d(TAG, "apiGet response code=" + response.code() + " body=" + body);
                if (!response.isSuccessful()) {
                    postError(cb, new IOException("HTTP " + response.code() + "\n" + body));
                    return;
                }
                if (cacheMode != SettingsManager.CACHE_MODE_NONE) {
                    NetworkCache.put(cacheKey, body);
                }
                try {
                    JSONObject json = new JSONObject(body);
                    JSONArray arr = json.optJSONArray("illusts");
                    List<Illust> list = new ArrayList<Illust>();
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject obj = arr.optJSONObject(i);
                            if (obj != null) list.add(Illust.fromJson(obj));
                        }
                    }
                    postSuccess(cb, list);
                } catch (Exception e) {
                    postError(cb, e);
                }
            }
        });
    }

    private <T> void postSuccess(final ResultCallback<T> cb, final T result) {
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                cb.onSuccess(result);
            }
        });
    }

    private <T> void postError(final ResultCallback<T> cb, final Exception e) {
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                cb.onError(e);
            }
        });
    }

    private <T> void postPagedSuccess(final PagedCallback<T> cb, final T result, final Long nextId) {
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                cb.onSuccess(result, nextId);
            }
        });
    }

    private <T> void postPagedError(final PagedCallback<T> cb, final Exception e) {
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                cb.onError(e);
            }
        });
    }

    public static void clearNetworkCache() {
        NetworkCache.clear();
    }

    /**
     * 内存中的 API JSON 短期缓存。
     * 仅在“缓存”或“强力缓存”模式下生效。
     */
    private static class NetworkCache {
        private static final long TTL_NORMAL_MS = 5 * 60 * 1000; // 5 分钟
        private static final long TTL_HARD_MS = 30 * 60 * 1000;  // 30 分钟
        private static final Map<String, Entry> sMap = Collections.synchronizedMap(new LinkedHashMap<String, Entry>());

        static class Entry {
            String body;
            long time;
        }

        static String get(String key, int mode) {
            Entry e = sMap.get(key);
            if (e == null) return null;
            long ttl = mode == SettingsManager.CACHE_MODE_HARD ? TTL_HARD_MS : TTL_NORMAL_MS;
            if (System.currentTimeMillis() - e.time > ttl) {
                sMap.remove(key);
                return null;
            }
            return e.body;
        }

        static void put(String key, String body) {
            Entry e = new Entry();
            e.body = body;
            e.time = System.currentTimeMillis();
            sMap.put(key, e);
        }

        static void clear() {
            sMap.clear();
        }
    }

}
