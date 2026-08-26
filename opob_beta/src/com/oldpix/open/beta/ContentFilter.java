package com.oldpix.open.beta;

import java.util.ArrayList;
import java.util.List;

/**
 * 内容级别过滤工具。
 *
 * 级别说明：
 * - RATING_UNRESTRICTED：无限制级（默认），只显示全年龄内容；
 * - RATING_MIXED：混合，显示全部内容；
 * - RATING_RESTRICTED：纯限制级，只显示限制级内容。
 */
public final class ContentFilter {

    private ContentFilter() {}

    public static List<Illust> filter(List<Illust> source, int rating) {
        if (source == null) return new ArrayList<Illust>();
        if (rating == SettingsManager.RATING_MIXED) {
            return new ArrayList<Illust>(source);
        }
        List<Illust> result = new ArrayList<Illust>(source.size());
        for (Illust illust : source) {
            if (illust == null) continue;
            boolean restricted = illust.isRestricted();
            if (rating == SettingsManager.RATING_RESTRICTED && restricted) {
                result.add(illust);
            } else if (rating == SettingsManager.RATING_UNRESTRICTED && !restricted) {
                result.add(illust);
            }
        }
        return result;
    }

    public static boolean matches(Illust illust, int rating) {
        if (illust == null) return false;
        boolean restricted = illust.isRestricted();
        if (rating == SettingsManager.RATING_MIXED) return true;
        if (rating == SettingsManager.RATING_RESTRICTED) return restricted;
        return !restricted;
    }
}
