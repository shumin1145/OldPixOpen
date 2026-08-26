package com.oldpix.open.beta;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import com.squareup.okhttp.Callback;
import com.squareup.okhttp.OkHttpClient;
import com.squareup.okhttp.Request;
import com.squareup.okhttp.Response;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 作品原图下载管理器。
 */
public class DownloadManager {

    private static final String TAG = "PixivLite.DL";
    private static final String PREFS_NAME = "PixivLiteDownloads";
    private static final String KEY_HISTORY = "history";
    private static final int MAX_HISTORY = 20;

    private static DownloadManager sInstance;

    public static synchronized void init(Context ctx) {
        if (sInstance == null) {
            sInstance = new DownloadManager(ctx.getApplicationContext());
        }
    }

    public static DownloadManager get() {
        return sInstance;
    }

    public interface Listener {
        void onUpdate();
    }

    public static class Item {
        public long illustId;
        public String url;
        public String fileName;
        public String status;
        public int progress;
        public File file;
        public boolean done;
        public int pageIndex;
        public long time;
    }

    private final Context mContext;
    private final DirectConnectHelper mDirect;
    private final List<Item> mItems = new ArrayList<Item>();
    private final List<Listener> mListeners = new ArrayList<Listener>();
    private final Handler mMainHandler;

    private DownloadManager(Context ctx) {
        mContext = ctx.getApplicationContext();
        mMainHandler = new Handler(Looper.getMainLooper());
        mDirect = new DirectConnectHelper(mContext);
    }

    private OkHttpClient client() {
        return OkHttpProvider.get(mContext);
    }

    public void addListener(Listener l) {
        if (!mListeners.contains(l)) mListeners.add(l);
    }

    public void removeListener(Listener l) {
        mListeners.remove(l);
    }

    private void notifyUpdate() {
        mMainHandler.post(new Runnable() {
            @Override
            public void run() {
                for (Listener l : mListeners) {
                    l.onUpdate();
                }
            }
        });
    }

    public List<Item> getItems() {
        return mItems;
    }

    public void download(long illustId, String url) {
        download(illustId, url, 0);
    }

    public void download(long illustId, String url, int pageIndex) {
        if (url == null || url.length() == 0) return;

        String ext = ".jpg";
        if (url.lastIndexOf('.') > 0) {
            String e = url.substring(url.lastIndexOf('.'));
            if (e.indexOf('/') < 0 && e.indexOf('?') < 0 && e.length() < 6) {
                ext = e;
            }
        }

        String timeStamp = new SimpleDateFormat("yyyyMMdd_HHmmss", Locale.getDefault()).format(new Date());
        String fileName = timeStamp + "_p" + pageIndex + ext;

        final Item item = new Item();
        item.illustId = illustId;
        item.url = url;
        item.fileName = fileName;
        item.pageIndex = pageIndex;
        item.status = "等待中";
        item.progress = 0;
        item.time = System.currentTimeMillis();
        mItems.add(0, item);
        notifyUpdate();

        File dir = getDownloadDirFile();
        item.file = new File(dir, fileName);

        enqueue(item);
    }

    public void retry(Item item) {
        if (item == null) return;
        item.done = false;
        item.status = "等待中";
        item.progress = 0;
        notifyUpdate();
        enqueue(item);
    }

    private File getDownloadDirFile() {
        SettingsManager sm = new SettingsManager(mContext);
        return resolveBaseDir(mContext, sm.getDownloadDir());
    }

    public static File resolveBaseDir(Context ctx, String dirPath) {
        File dir;
        if (dirPath != null && dirPath.startsWith("/")) {
            dir = new File(dirPath);
        } else {
            dir = new File(Environment.getExternalStorageDirectory(), dirPath != null && dirPath.length() > 0 ? dirPath : SettingsManager.DEFAULT_DOWNLOAD_DIR);
        }
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    private void enqueue(final Item item) {
        SettingsManager sm = new SettingsManager(mContext);
        String finalUrl = DirectConnectHelper.rewriteImageUrl(item.url, sm.getImgProxy());
        String originalHost = null;

        if (sm.isDirectMode()) {
            try {
                URL u = new URL(finalUrl);
                originalHost = u.getHost();
                String ip = mDirect.pickIp(originalHost);
                if (ip != null) {
                    finalUrl = u.getProtocol() + "://" + ip + (u.getPort() == -1 ? "" : ":" + u.getPort()) + u.getFile();
                }
            } catch (Exception e) {
                // ignore
            }
        }

        Request.Builder rb = new Request.Builder().url(finalUrl);
        rb.header("Referer", "https://app-api.pixiv.net/");
        if (originalHost != null && originalHost.length() > 0) {
            rb.header("Host", originalHost);
        }
        Request req = rb.build();
        client().newCall(req).enqueue(new Callback() {
            @Override
            public void onFailure(Request request, IOException e) {
                item.status = "失败: " + e.getMessage();
                notifyUpdate();
            }
            @Override
            public void onResponse(Response response) throws IOException {
                if (!response.isSuccessful()) {
                    item.status = "失败: HTTP " + response.code();
                    notifyUpdate();
                    return;
                }
                InputStream is = null;
                FileOutputStream fos = null;
                try {
                    is = response.body().byteStream();
                    fos = new FileOutputStream(item.file);
                    long total = response.body().contentLength();
                    byte[] buf = new byte[8192];
                    long sum = 0;
                    int read;
                    while ((read = is.read(buf)) != -1) {
                        fos.write(buf, 0, read);
                        sum += read;
                        if (total > 0) {
                            item.progress = (int) (sum * 100 / total);
                            item.status = "下载中 " + item.progress + "%";
                        } else {
                            item.status = "下载中…";
                        }
                        notifyUpdate();
                    }
                    fos.flush();
                    item.done = true;
                    item.status = "完成: " + item.file.getAbsolutePath();
                    saveHistory(item);
                } catch (Exception e) {
                    item.status = "失败: " + e.getMessage();
                } finally {
                    if (is != null) try { is.close(); } catch (Exception ignored) {}
                    if (fos != null) try { fos.close(); } catch (Exception ignored) {}
                }
                notifyUpdate();
            }
        });
    }

    /**
     * 保存下载完成记录到 SharedPreferences，最多保留 20 条。
     */
    private void saveHistory(Item item) {
        try {
            SharedPreferences prefs = mContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String json = prefs.getString(KEY_HISTORY, "[]");
            JSONArray arr = new JSONArray(json);

            JSONObject obj = new JSONObject();
            obj.put("illustId", item.illustId);
            obj.put("fileName", item.fileName);
            obj.put("path", item.file.getAbsolutePath());
            obj.put("url", item.url);
            obj.put("time", item.time);
            obj.put("pageIndex", item.pageIndex);

            // 插入到头部
            JSONArray next = new JSONArray();
            next.put(obj);
            int count = Math.min(arr.length(), MAX_HISTORY - 1);
            for (int i = 0; i < count; i++) {
                next.put(arr.get(i));
            }
            prefs.edit().putString(KEY_HISTORY, next.toString()).commit();
        } catch (Exception e) {
            Log.w(TAG, "saveHistory failed: " + e.getMessage());
        }
    }

    /**
     * 读取最近下载记录。
     */
    public List<Item> loadHistory() {
        List<Item> list = new ArrayList<Item>();
        try {
            SharedPreferences prefs = mContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
            String json = prefs.getString(KEY_HISTORY, "[]");
            JSONArray arr = new JSONArray(json);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject obj = arr.getJSONObject(i);
                Item item = new Item();
                item.illustId = obj.optLong("illustId");
                item.fileName = obj.optString("fileName", "");
                item.url = obj.optString("url", "");
                item.time = obj.optLong("time");
                item.pageIndex = obj.optInt("pageIndex");
                item.done = true;
                item.status = "已下载";
                String path = obj.optString("path", "");
                if (path.length() > 0) {
                    item.file = new File(path);
                }
                list.add(item);
            }
        } catch (Exception e) {
            Log.w(TAG, "loadHistory failed: " + e.getMessage());
        }
        return list;
    }

}
