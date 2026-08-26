package com.oldpix.open.beta;

import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteOpenHelper;

import com.squareup.okhttp.OkHttpClient;
import com.squareup.okhttp.Request;
import com.squareup.okhttp.Response;

import org.json.JSONArray;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 强力缓存管理器。
 * 在“强力缓存”模式下，把列表/详情页见到的作品元数据、缩略图、详情页图片
 * 全部写入本地（OldPixOpen/hc），断网时可直接读取。
 */
public class HardCacheManager {

    private static final String DB_NAME = "hard_cache.db";
    private static final int DB_VERSION = 2;
    private static final String TABLE_NAME = "hard_cache";

    private static final String COL_ID = "illust_id";
    private static final String COL_TITLE = "title";
    private static final String COL_AUTHOR = "author_name";
    private static final String COL_CAPTION = "caption";
    private static final String COL_TAGS = "tags";
    private static final String COL_PAGE_COUNT = "page_count";
    private static final String COL_VIEW_COUNT = "view_count";
    private static final String COL_LIKE_COUNT = "like_count";
    private static final String COL_BOOKMARK_COUNT = "bookmark_count";
    private static final String COL_CREATE_DATE = "create_date";
    private static final String COL_WIDTH = "width";
    private static final String COL_HEIGHT = "height";
    private static final String COL_X_RESTRICT = "x_restrict";
    private static final String COL_IS_BOOKMARKED = "is_bookmarked";
    private static final String COL_CACHED_TIME = "cached_time";
    private static final String COL_IMAGE_URLS = "image_urls";
    private static final String COL_THUMB_URLS = "thumb_urls";
    private static final String COL_ORIGINAL_URLS = "original_urls";
    private static final String COL_ORIGINAL = "original_url";

    private static final int MAX_PAGE_GUESS = 200;

    private final DBHelper mHelper;
    private final Context mContext;

    private static final ExecutorService sExecutor = Executors.newFixedThreadPool(2);

    public HardCacheManager(Context ctx) {
        mContext = ctx.getApplicationContext();
        mHelper = new DBHelper(mContext);
    }

    /**
     * 异步把作品元数据、缩略图、低质量详情页图片全部写入本地。
     */
    public void enqueueCache(final Illust illust) {
        if (illust == null) return;
        sExecutor.execute(new Runnable() {
            @Override
            public void run() {
                saveIllust(illust);
                downloadIcon(illust);
                for (int i = 0; i < illust.pageCount; i++) {
                    String url = illust.getPageUrl(i, SettingsManager.QUALITY_LOW);
                    if (url != null && url.length() > 0) {
                        downloadImage(illust.id, url, i);
                    }
                }
            }
        });
    }

    public File getHardCacheDir() {
        String dirPath = new SettingsManager(mContext).getDownloadDir();
        File base = DownloadManager.resolveBaseDir(mContext, dirPath);
        return new File(base, "hc");
    }

    public File getIconDir() {
        File dir = new File(getHardCacheDir(), "icon");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public File getImageDir() {
        File dir = new File(getHardCacheDir(), "image");
        if (!dir.exists()) dir.mkdirs();
        return dir;
    }

    public File getIconFile(long illustId) {
        return new File(getIconDir(), illustId + ".jpg");
    }

    public File getImageFile(long illustId, int page) {
        return new File(getImageDir(), illustId + "_" + page + ".jpg");
    }

    public boolean hasIcon(long illustId) {
        return getIconFile(illustId).exists();
    }

    public boolean hasImage(long illustId, int page) {
        return getImageFile(illustId, page).exists();
    }

    public boolean hasAllImages(long illustId, int pageCount) {
        for (int i = 0; i < pageCount; i++) {
            if (!getImageFile(illustId, i).exists()) return false;
        }
        return pageCount > 0;
    }

    public void saveIllust(Illust illust) {
        if (illust == null) return;
        SQLiteDatabase db = null;
        try {
            db = mHelper.getWritableDatabase();
            ContentValues cv = new ContentValues();
            cv.put(COL_ID, illust.id);
            cv.put(COL_TITLE, illust.title);
            cv.put(COL_AUTHOR, illust.authorName);
            cv.put(COL_CAPTION, illust.caption);
            cv.put(COL_TAGS, joinTags(illust.tags));
            cv.put(COL_PAGE_COUNT, illust.pageCount);
            cv.put(COL_VIEW_COUNT, illust.viewCount);
            cv.put(COL_LIKE_COUNT, illust.likeCount);
            cv.put(COL_BOOKMARK_COUNT, illust.bookmarkCount);
            cv.put(COL_CREATE_DATE, illust.createDate);
            cv.put(COL_WIDTH, illust.width);
            cv.put(COL_HEIGHT, illust.height);
            cv.put(COL_X_RESTRICT, illust.xRestrict);
            cv.put(COL_IS_BOOKMARKED, illust.isBookmarked ? 1 : 0);
            cv.put(COL_CACHED_TIME, System.currentTimeMillis());
            cv.put(COL_IMAGE_URLS, toJsonString(illust.imageUrls));
            cv.put(COL_THUMB_URLS, toJsonString(illust.thumbUrls));
            cv.put(COL_ORIGINAL_URLS, toJsonString(illust.pageOriginalUrls));
            cv.put(COL_ORIGINAL, illust.originalUrl);
            db.replace(TABLE_NAME, null, cv);
        } catch (Exception e) {
            // 强力缓存写失败不应影响主流程
        } finally {
            if (db != null) db.close();
        }
    }

    public Illust getIllust(long illustId) {
        SQLiteDatabase db = null;
        Cursor c = null;
        Illust illust = null;
        try {
            db = mHelper.getReadableDatabase();
            c = db.query(TABLE_NAME, null, COL_ID + "=?",
                    new String[]{String.valueOf(illustId)}, null, null, null);
            if (c != null && c.moveToFirst()) {
                illust = cursorToIllust(c);
            }
        } catch (Exception e) {
            // ignore
        } finally {
            if (c != null) c.close();
            if (db != null) db.close();
        }
        return illust;
    }

    public List<Illust> getAllIllusts() {
        List<Illust> list = new ArrayList<Illust>();
        SQLiteDatabase db = null;
        Cursor c = null;
        try {
            db = mHelper.getReadableDatabase();
            c = db.query(TABLE_NAME, null, null, null, null, null,
                    COL_CACHED_TIME + " DESC");
            if (c != null) {
                while (c.moveToNext()) {
                    list.add(cursorToIllust(c));
                }
            }
        } catch (Exception e) {
            // ignore
        } finally {
            if (c != null) c.close();
            if (db != null) db.close();
        }
        return list;
    }

    public int getIllustCount() {
        SQLiteDatabase db = null;
        Cursor c = null;
        try {
            db = mHelper.getReadableDatabase();
            c = db.rawQuery("SELECT COUNT(*) FROM " + TABLE_NAME, null);
            if (c != null && c.moveToFirst()) {
                return c.getInt(0);
            }
        } catch (Exception e) {
            // ignore
        } finally {
            if (c != null) c.close();
            if (db != null) db.close();
        }
        return 0;
    }

    public void deleteIllust(long illustId) {
        SQLiteDatabase db = null;
        try {
            db = mHelper.getWritableDatabase();
            db.delete(TABLE_NAME, COL_ID + "=?",
                    new String[]{String.valueOf(illustId)});
        } catch (Exception e) {
            // ignore
        } finally {
            if (db != null) db.close();
        }
        File icon = getIconFile(illustId);
        if (icon.exists()) icon.delete();
        for (int i = 0; i < MAX_PAGE_GUESS; i++) {
            File img = getImageFile(illustId, i);
            if (img.exists()) img.delete();
            else if (i > 0) break;
        }
    }

    public void clearAll() {
        SQLiteDatabase db = null;
        try {
            db = mHelper.getWritableDatabase();
            db.delete(TABLE_NAME, null, null);
        } catch (Exception e) {
            // ignore
        } finally {
            if (db != null) db.close();
        }
        deleteDir(getHardCacheDir());
    }

    private void deleteDir(File dir) {
        if (dir == null || !dir.exists()) return;
        File[] files = dir.listFiles();
        if (files != null) {
            for (File f : files) {
                if (f.isDirectory()) deleteDir(f);
                else f.delete();
            }
        }
        dir.delete();
    }

    /**
     * 在后台线程下载作品缩略图到本地。
     */
    public boolean downloadIcon(final Illust illust) {
        if (illust == null) return false;
        String url = null;
        if (illust.thumbUrls != null && !illust.thumbUrls.isEmpty()) {
            url = illust.thumbUrls.get(0);
        }
        if (url == null || url.length() == 0) {
            if (illust.imageUrls != null && !illust.imageUrls.isEmpty()) {
                url = illust.imageUrls.get(0);
            }
        }
        if (url == null || url.length() == 0) return false;
        final File file = getIconFile(illust.id);
        if (file.exists()) return true;
        return downloadFile(url, file);
    }

    /**
     * 在后台线程下载详情页单张图片到本地。
     */
    public boolean downloadImage(final long illustId, final String url, final int page) {
        if (url == null || url.length() == 0) return false;
        final File file = getImageFile(illustId, page);
        if (file.exists()) return true;
        return downloadFile(url, file);
    }

    private boolean downloadFile(final String url, final File outFile) {
        if (url == null || url.length() == 0) return false;
        InputStream in = null;
        FileOutputStream fos = null;
        Response response = null;
        try {
            File parent = outFile.getParentFile();
            if (parent != null && !parent.exists()) parent.mkdirs();

            SettingsManager sm = new SettingsManager(mContext);
            String finalUrl = DirectConnectHelper.rewriteImageUrl(url, sm.getImgProxy());
            String originalHost = null;
            if (sm.isDirectMode()) {
                try {
                    URL u = new URL(finalUrl);
                    originalHost = u.getHost();
                    String ip = new DirectConnectHelper(mContext).pickIp(originalHost);
                    if (ip != null) {
                        finalUrl = u.getProtocol() + "://" + ip
                                + (u.getPort() == -1 ? "" : ":" + u.getPort())
                                + u.getFile();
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

            OkHttpClient client = OkHttpProvider.get(mContext);
            response = client.newCall(rb.build()).execute();
            if (!response.isSuccessful()) {
                response.body().close();
                if (outFile.exists()) outFile.delete();
                return false;
            }
            in = response.body().byteStream();
            fos = new FileOutputStream(outFile);
            byte[] buf = new byte[8192];
            int len;
            while ((len = in.read(buf)) > 0) {
                fos.write(buf, 0, len);
            }
            fos.flush();
            return true;
        } catch (Exception e) {
            if (outFile.exists()) outFile.delete();
            return false;
        } finally {
            if (fos != null) try { fos.close(); } catch (Exception ignored) {}
            if (in != null) try { in.close(); } catch (Exception ignored) {}
            if (response != null) try { response.body().close(); } catch (Exception ignored) {}
        }
    }

    private String toJsonString(List<String> list) {
        if (list == null || list.isEmpty()) return "[]";
        JSONArray arr = new JSONArray();
        for (String s : list) {
            if (s == null) s = "";
            arr.put(s);
        }
        return arr.toString();
    }

    private List<String> parseJsonString(String s) {
        List<String> list = new ArrayList<String>();
        if (s == null || s.length() == 0) return list;
        try {
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) {
                String v = arr.optString(i, "");
                if (v.length() > 0) list.add(v);
            }
        } catch (Exception e) {
            // ignore
        }
        return list;
    }

    private String joinTags(List<String> tags) {
        if (tags == null || tags.isEmpty()) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < tags.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append(tags.get(i));
        }
        return sb.toString();
    }

    private List<String> splitTags(String s) {
        List<String> list = new ArrayList<String>();
        if (s == null || s.length() == 0) return list;
        String[] arr = s.split(",");
        for (String t : arr) {
            if (t != null && t.length() > 0) list.add(t);
        }
        return list;
    }

    private Illust cursorToIllust(Cursor c) {
        Illust illust = new Illust();
        illust.id = c.getLong(c.getColumnIndexOrThrow(COL_ID));
        illust.title = c.getString(c.getColumnIndexOrThrow(COL_TITLE));
        illust.authorName = c.getString(c.getColumnIndexOrThrow(COL_AUTHOR));
        illust.caption = c.getString(c.getColumnIndexOrThrow(COL_CAPTION));
        illust.tags = splitTags(c.getString(c.getColumnIndexOrThrow(COL_TAGS)));
        illust.pageCount = c.getInt(c.getColumnIndexOrThrow(COL_PAGE_COUNT));
        illust.viewCount = c.getInt(c.getColumnIndexOrThrow(COL_VIEW_COUNT));
        illust.likeCount = c.getInt(c.getColumnIndexOrThrow(COL_LIKE_COUNT));
        illust.bookmarkCount = c.getInt(c.getColumnIndexOrThrow(COL_BOOKMARK_COUNT));
        illust.createDate = c.getString(c.getColumnIndexOrThrow(COL_CREATE_DATE));
        illust.width = c.getInt(c.getColumnIndexOrThrow(COL_WIDTH));
        illust.height = c.getInt(c.getColumnIndexOrThrow(COL_HEIGHT));
        illust.xRestrict = c.getInt(c.getColumnIndexOrThrow(COL_X_RESTRICT));
        illust.isBookmarked = c.getInt(c.getColumnIndexOrThrow(COL_IS_BOOKMARKED)) != 0;
        illust.imageUrls = parseJsonString(c.getString(c.getColumnIndexOrThrow(COL_IMAGE_URLS)));
        illust.thumbUrls = parseJsonString(c.getString(c.getColumnIndexOrThrow(COL_THUMB_URLS)));
        illust.pageOriginalUrls = parseJsonString(c.getString(c.getColumnIndexOrThrow(COL_ORIGINAL_URLS)));
        illust.originalUrl = c.getString(c.getColumnIndexOrThrow(COL_ORIGINAL));
        if (illust.originalUrl == null) illust.originalUrl = "";
        return illust;
    }

    private static class DBHelper extends SQLiteOpenHelper {
        DBHelper(Context ctx) {
            super(ctx, DB_NAME, null, DB_VERSION);
        }

        @Override
        public void onCreate(SQLiteDatabase db) {
            db.execSQL("CREATE TABLE IF NOT EXISTS " + TABLE_NAME + " (" +
                    COL_ID + " INTEGER PRIMARY KEY," +
                    COL_TITLE + " TEXT," +
                    COL_AUTHOR + " TEXT," +
                    COL_CAPTION + " TEXT," +
                    COL_TAGS + " TEXT," +
                    COL_PAGE_COUNT + " INTEGER," +
                    COL_VIEW_COUNT + " INTEGER," +
                    COL_LIKE_COUNT + " INTEGER," +
                    COL_BOOKMARK_COUNT + " INTEGER," +
                    COL_CREATE_DATE + " TEXT," +
                    COL_WIDTH + " INTEGER," +
                    COL_HEIGHT + " INTEGER," +
                    COL_X_RESTRICT + " INTEGER," +
                    COL_IS_BOOKMARKED + " INTEGER," +
                    COL_CACHED_TIME + " INTEGER," +
                    COL_IMAGE_URLS + " TEXT," +
                    COL_THUMB_URLS + " TEXT," +
                    COL_ORIGINAL_URLS + " TEXT," +
                    COL_ORIGINAL + " TEXT" +
                    ")");
        }

        @Override
        public void onUpgrade(SQLiteDatabase db, int oldVersion, int newVersion) {
            db.execSQL("DROP TABLE IF EXISTS " + TABLE_NAME);
            onCreate(db);
        }
    }
}
