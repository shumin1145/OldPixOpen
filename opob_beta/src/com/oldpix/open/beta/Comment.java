package com.oldpix.open.beta;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

public class Comment {

    public long id;
    public String userName;
    public String userAvatar;
    public String comment;
    public String date;

    public static List<Comment> listFromJson(JSONArray arr) {
        List<Comment> list = new ArrayList<Comment>();
        if (arr == null) return list;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject obj = arr.optJSONObject(i);
            if (obj == null) continue;
            Comment c = new Comment();
            c.id = obj.optLong("id");
            c.comment = safeStr(obj, "comment");

            JSONObject user = obj.optJSONObject("user");
            if (user != null) {
                c.userName = safeStr(user, "name");
                JSONObject profile = user.optJSONObject("profile_image_urls");
                if (profile != null) {
                    c.userAvatar = safeStr(profile, "medium");
                }
            }

            c.date = safeStr(obj, "date");
            list.add(c);
        }
        return list;
    }

    private static String safeStr(JSONObject obj, String key) {
        if (obj == null) return "";
        if (obj.isNull(key)) return "";
        String s = obj.optString(key, "");
        return "null".equals(s) ? "" : s;
    }
}
