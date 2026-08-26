package com.oldpix.open.beta;

import android.content.Context;
import android.content.SharedPreferences;

public class SettingsManager {

    private static final String NAME = "pixivlite_settings";
    private static final String KEY_API_BASE = "api_base";
    private static final String KEY_IMG_PROXY = "img_proxy";
    private static final String KEY_REFRESH_TOKEN = "refresh_token";
    private static final String KEY_ACCESS_TOKEN = "access_token";
    private static final String KEY_USER_ID = "user_id";
    private static final String KEY_DIRECT_MODE = "direct_mode";
    private static final String KEY_DOWNLOAD_QUALITY = "download_quality";
    private static final String KEY_VIEW_QUALITY = "view_quality";
    private static final String KEY_MAX_IMAGE_LOAD = "max_image_load";
    private static final String KEY_DOWNLOAD_DIR = "download_dir";
    private static final String KEY_DISCLAIMER_ACCEPTED = "disclaimer_accepted";
    private static final String KEY_AUTO_LOGIN = "auto_login";
    private static final String KEY_PROXY_ENABLED = "proxy_enabled";
    private static final String KEY_PROXY_HOST = "proxy_host";
    private static final String KEY_PROXY_PORT = "proxy_port";
    private static final String KEY_PROXY_USERNAME = "proxy_username";
    private static final String KEY_PROXY_PASSWORD = "proxy_password";
    private static final String KEY_RATING = "content_rating";
    private static final String KEY_CACHE_MODE = "cache_mode";

    public static final int RATING_UNRESTRICTED = 0; // 无限制级（默认安全）
    public static final int RATING_MIXED = 1;          // 混合
    public static final int RATING_RESTRICTED = 2;     // 纯限制级

    public static final int CACHE_MODE_NONE = 0;       // 不缓存
    public static final int CACHE_MODE_NORMAL = 1;     // 缓存
    public static final int CACHE_MODE_HARD = 2;       // 强力缓存

    public static final String DEFAULT_API_BASE = "https://app-api.pixiv.net";
    public static final String DEFAULT_OAUTH_URL = "https://oauth.secure.pixiv.net";
    public static final String DEFAULT_IMG_HOST = "https://i.pximg.net";
    public static final String DEFAULT_IMG_PROXY = "";
    public static final String DEFAULT_DOWNLOAD_DIR = "OldPixOpen";

    public static final int QUALITY_LOW = 0;
    public static final int QUALITY_MEDIUM = 1;
    public static final int QUALITY_ORIGINAL = 2;

    private final SharedPreferences mPref;

    public SettingsManager(Context ctx) {
        mPref = ctx.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    public String getApiBase() {
        String v = mPref.getString(KEY_API_BASE, DEFAULT_API_BASE);
        if (v == null || v.length() == 0) return DEFAULT_API_BASE;
        return v;
    }

    public void setApiBase(String v) {
        if (v == null || v.length() == 0) v = DEFAULT_API_BASE;
        mPref.edit().putString(KEY_API_BASE, v).commit();
    }

    public String getImgProxy() {
        return mPref.getString(KEY_IMG_PROXY, DEFAULT_IMG_PROXY);
    }

    public void setImgProxy(String v) {
        mPref.edit().putString(KEY_IMG_PROXY, v).commit();
    }

    public String getRefreshToken() {
        return mPref.getString(KEY_REFRESH_TOKEN, "");
    }

    public void setRefreshToken(String v) {
        mPref.edit().putString(KEY_REFRESH_TOKEN, v).commit();
    }

    public String getAccessToken() {
        return mPref.getString(KEY_ACCESS_TOKEN, "");
    }

    public void setAccessToken(String v) {
        mPref.edit().putString(KEY_ACCESS_TOKEN, v).commit();
    }

    public long getUserId() {
        return mPref.getLong(KEY_USER_ID, 0);
    }

    public void setUserId(long v) {
        mPref.edit().putLong(KEY_USER_ID, v).commit();
    }

    public boolean isDirectMode() {
        return mPref.getBoolean(KEY_DIRECT_MODE, false);
    }

    public void setDirectMode(boolean v) {
        mPref.edit().putBoolean(KEY_DIRECT_MODE, v).commit();
    }

    public boolean isLoggedIn() {
        return getAccessToken().length() > 0;
    }

    public void clearAuth() {
        mPref.edit().remove(KEY_ACCESS_TOKEN).remove(KEY_REFRESH_TOKEN).remove(KEY_USER_ID).commit();
    }

    public int getDownloadQuality() {
        return mPref.getInt(KEY_DOWNLOAD_QUALITY, QUALITY_LOW);
    }

    public void setDownloadQuality(int v) {
        mPref.edit().putInt(KEY_DOWNLOAD_QUALITY, v).commit();
    }

    public int getViewQuality() {
        return mPref.getInt(KEY_VIEW_QUALITY, QUALITY_LOW);
    }

    public void setViewQuality(int v) {
        mPref.edit().putInt(KEY_VIEW_QUALITY, v).commit();
    }

    public int getMaxImageLoad() {
        return mPref.getInt(KEY_MAX_IMAGE_LOAD, 5);
    }

    public void setMaxImageLoad(int v) {
        if (v < 1) v = 1;
        mPref.edit().putInt(KEY_MAX_IMAGE_LOAD, v).commit();
    }

    public String getDownloadDir() {
        String v = mPref.getString(KEY_DOWNLOAD_DIR, DEFAULT_DOWNLOAD_DIR);
        if (v == null || v.length() == 0) return DEFAULT_DOWNLOAD_DIR;
        return v;
    }

    public void setDownloadDir(String v) {
        if (v == null) v = "";
        mPref.edit().putString(KEY_DOWNLOAD_DIR, v).commit();
    }

    public boolean isDisclaimerAccepted() {
        return mPref.getBoolean(KEY_DISCLAIMER_ACCEPTED, false);
    }

    public void setDisclaimerAccepted(boolean v) {
        mPref.edit().putBoolean(KEY_DISCLAIMER_ACCEPTED, v).commit();
    }

    public boolean isAutoLogin() {
        return mPref.getBoolean(KEY_AUTO_LOGIN, false);
    }

    public void setAutoLogin(boolean v) {
        mPref.edit().putBoolean(KEY_AUTO_LOGIN, v).commit();
    }

    public boolean isProxyEnabled() {
        return mPref.getBoolean(KEY_PROXY_ENABLED, false);
    }

    public void setProxyEnabled(boolean v) {
        mPref.edit().putBoolean(KEY_PROXY_ENABLED, v).commit();
    }

    public String getProxyHost() {
        return mPref.getString(KEY_PROXY_HOST, "");
    }

    public void setProxyHost(String v) {
        mPref.edit().putString(KEY_PROXY_HOST, v == null ? "" : v).commit();
    }

    public int getProxyPort() {
        return mPref.getInt(KEY_PROXY_PORT, 0);
    }

    public void setProxyPort(int v) {
        mPref.edit().putInt(KEY_PROXY_PORT, v).commit();
    }

    public String getProxyUsername() {
        return mPref.getString(KEY_PROXY_USERNAME, "");
    }

    public void setProxyUsername(String v) {
        mPref.edit().putString(KEY_PROXY_USERNAME, v == null ? "" : v).commit();
    }

    public String getProxyPassword() {
        return mPref.getString(KEY_PROXY_PASSWORD, "");
    }

    public void setProxyPassword(String v) {
        mPref.edit().putString(KEY_PROXY_PASSWORD, v == null ? "" : v).commit();
    }

    public int getRating() {
        return mPref.getInt(KEY_RATING, RATING_UNRESTRICTED);
    }

    public void setRating(int v) {
        if (v < RATING_UNRESTRICTED || v > RATING_RESTRICTED) v = RATING_UNRESTRICTED;
        mPref.edit().putInt(KEY_RATING, v).commit();
    }

    public int getCacheMode() {
        return mPref.getInt(KEY_CACHE_MODE, CACHE_MODE_NONE);
    }

    public void setCacheMode(int v) {
        if (v < CACHE_MODE_NONE || v > CACHE_MODE_HARD) v = CACHE_MODE_NONE;
        mPref.edit().putInt(KEY_CACHE_MODE, v).commit();
    }
}
