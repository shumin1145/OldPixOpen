package com.oldpix.open.beta;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class Illust {

    public long id;
    public String title;
    public String caption;
    public int pageCount;
    public List<String> imageUrls = new ArrayList<String>();
    public List<String> thumbUrls = new ArrayList<String>();
    public List<String> pageOriginalUrls = new ArrayList<String>();
    public String originalUrl;
    public String authorName;
    public long authorId;
    public String authorAvatar;
    public List<String> tags = new ArrayList<String>();
    public int viewCount;
    public int likeCount;
    public int bookmarkCount;
    public String createDate;
    public int width;
    public int height;
    public boolean isBookmarked;
    public int xRestrict;

    public boolean isRestricted() {
        return xRestrict > 0;
    }

    public String getPageUrl(int pageIndex, int quality) {
        if (pageIndex < 0 || pageIndex >= pageCount) return null;

        if (quality == 2) { // 原画
            if (pageIndex < pageOriginalUrls.size()) {
                String u = pageOriginalUrls.get(pageIndex);
                if (u != null && u.length() > 0) return u;
            }
            if (pageIndex == 0 && originalUrl != null && originalUrl.length() > 0) return originalUrl;
        }

        if (quality >= 1) { // 高/中 优先 large
            int idx = pageIndex * 2 + 1;
            if (idx < imageUrls.size()) {
                String u = imageUrls.get(idx);
                if (u != null && u.length() > 0) return u;
            }
        }

        // 低质量兜底 medium
        int idx = pageIndex * 2;
        if (idx < imageUrls.size()) {
            String u = imageUrls.get(idx);
            if (u != null && u.length() > 0) return u;
        }

        // 最后的兜底
        if (quality >= 1 && pageIndex == 0 && originalUrl != null && originalUrl.length() > 0) return originalUrl;
        if (pageIndex < pageOriginalUrls.size()) {
            String u = pageOriginalUrls.get(pageIndex);
            if (u != null && u.length() > 0) return u;
        }
        return null;
    }

    public static Illust fromJson(JSONObject obj) {
        Illust illust = new Illust();
        illust.id = obj.optLong("id");
        illust.title = safeStr(obj, "title");
        illust.caption = safeStr(obj, "caption");
        illust.pageCount = obj.optInt("page_count", 1);
        illust.viewCount = obj.optInt("total_view", 0);
        illust.likeCount = obj.optInt("total_like", 0);
        illust.bookmarkCount = obj.optInt("total_bookmarks", 0);
        illust.createDate = safeStr(obj, "create_date");
        illust.width = obj.optInt("width", 0);
        illust.height = obj.optInt("height", 0);
        illust.isBookmarked = obj.optBoolean("is_bookmarked", false);
        illust.xRestrict = obj.optInt("x_restrict", 0);

        JSONObject user = obj.optJSONObject("user");
        if (user != null) {
            illust.authorName = safeStr(user, "name");
            illust.authorId = user.optLong("id");
            illust.authorAvatar = extractUrl(user, "profile_image_urls");
        }

        JSONObject urls = obj.optJSONObject("image_urls");
        if (urls != null) {
            illust.thumbUrls.add(safeStr(urls, "square_medium"));
            illust.imageUrls.add(safeStr(urls, "medium"));
            illust.imageUrls.add(safeStr(urls, "large"));
        }

        JSONArray metaPages = obj.optJSONArray("meta_pages");
        if (metaPages != null && metaPages.length() > 0) {
            for (int i = 0; i < metaPages.length(); i++) {
                JSONObject page = metaPages.optJSONObject(i);
                if (page == null) continue;
                JSONObject pageUrls = page.optJSONObject("image_urls");
                if (pageUrls != null) {
                    illust.thumbUrls.add(safeStr(pageUrls, "square_medium"));
                    illust.imageUrls.add(safeStr(pageUrls, "medium"));
                    illust.imageUrls.add(safeStr(pageUrls, "large"));
                    String pageOriginal = safeStr(pageUrls, "original");
                    if (pageOriginal.length() > 0) {
                        illust.pageOriginalUrls.add(pageOriginal);
                    }
                }
            }
        }

        if (illust.thumbUrls.isEmpty()) {
            illust.thumbUrls.add(extractUrl(obj, "image_urls"));
        }

        JSONObject metaSinglePage = obj.optJSONObject("meta_single_page");
        if (metaSinglePage != null) {
            illust.originalUrl = safeStr(metaSinglePage, "original_image_url");
        }
        if (illust.originalUrl == null || illust.originalUrl.length() == 0) {
            JSONObject imageUrls = obj.optJSONObject("image_urls");
            if (imageUrls != null) {
                illust.originalUrl = safeStr(imageUrls, "original");
            }
        }

        JSONArray tagsArr = obj.optJSONArray("tags");
        if (tagsArr != null) {
            for (int i = 0; i < tagsArr.length(); i++) {
                JSONObject tagObj = tagsArr.optJSONObject(i);
                if (tagObj != null) {
                    String t = safeStr(tagObj, "name");
                    if (t.length() > 0) illust.tags.add(t);
                }
            }
        }

        return illust;
    }

    private static String extractUrl(JSONObject root, String key) {
        JSONObject obj = root.optJSONObject(key);
        if (obj == null) return "";
        return safeStr(obj, "medium");
    }

    private static String safeStr(JSONObject obj, String key) {
        if (obj == null) return "";
        if (obj.isNull(key)) return "";
        String s = obj.optString(key, "");
        return "null".equals(s) ? "" : s;
    }
}
