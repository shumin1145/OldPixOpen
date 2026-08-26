package com.oldpix.open.beta;

import android.content.Context;
import android.view.ViewGroup;
import android.widget.ImageView;

import java.io.File;

import com.squareup.okhttp.Interceptor;
import com.squareup.okhttp.OkHttpClient;
import com.squareup.okhttp.Request;
import com.squareup.okhttp.Response;
import com.squareup.picasso.OkHttpDownloader;
import com.squareup.picasso.Picasso;

import java.io.IOException;
import java.net.URL;

/**
 * 图片加载封装（Picasso 2.5.2 + OkHttp 2.x）。
 *
 * - 支持图片代理重写
 * - 信任所有证书，兼容老安卓 HTTPS
 * - 自动内存/磁盘缓存
 */
public class ImageLoader {

    private static Picasso sPicasso;
    private static Context sContext;

    public static void init(Context ctx) {
        if (sPicasso != null) return;
        sContext = ctx.getApplicationContext();
        buildPicasso();
    }

    /**
     * 代理等配置变更后重建 Picasso 下载器，使图片请求也走新代理。
     */
    public static void rebuild(Context ctx) {
        sContext = ctx.getApplicationContext();
        sPicasso = null;
        buildPicasso();
    }

    private static void buildPicasso() {
        OkHttpClient client = OkHttpProvider.get(sContext);
        client.interceptors().add(new PixivImageInterceptor(sContext));
        Picasso.Builder builder = new Picasso.Builder(sContext);
        builder.downloader(new OkHttpDownloader(client));
        sPicasso = builder.build();
    }

    private static String rewrite(String url) {
        if (sContext == null) return url;
        SettingsManager sm = new SettingsManager(sContext);
        return DirectConnectHelper.rewriteImageUrl(url, sm.getImgProxy());
    }

    /**
     * 获取 ImageView 的目标尺寸，优先使用已测量宽高，其次 LayoutParams，最后按屏幕宽度兜底。
     * Android 2.3 上 Picasso 的 fit() 在部分未布局完成的视图里会失效，改用显式 resize 更稳。
     */
    private static int[] getResizeDimens(ImageView iv) {
        int w = iv.getWidth();
        int h = iv.getHeight();
        if (w <= 0 || h <= 0) {
            ViewGroup.LayoutParams lp = iv.getLayoutParams();
            if (lp != null) {
                if (w <= 0 && lp.width > 0) w = lp.width;
                if (h <= 0 && lp.height > 0) h = lp.height;
            }
        }
        if (w <= 0 || h <= 0) {
            int screenW = iv.getContext().getResources().getDisplayMetrics().widthPixels;
            w = screenW;
            h = screenW;
        }
        return new int[]{w, h};
    }

    public static void load(String url, ImageView iv) {
        if (url == null || url.length() == 0) {
            iv.setImageDrawable(null);
            return;
        }
        int[] dim = getResizeDimens(iv);
        sPicasso.load(rewrite(url)).resize(dim[0], dim[1]).centerCrop().into(iv);
    }

    public static void loadFit(String url, ImageView iv) {
        if (url == null || url.length() == 0) {
            iv.setImageDrawable(null);
            return;
        }
        int width = iv.getContext().getResources().getDisplayMetrics().widthPixels;
        sPicasso.load(rewrite(url)).resize(width, width * 3).centerInside().into(iv);
    }

    public static void loadThumb(String url, ImageView iv) {
        if (url == null || url.length() == 0) {
            iv.setImageDrawable(null);
            return;
        }
        int[] dim = getResizeDimens(iv);
        sPicasso.load(rewrite(url)).placeholder(android.R.drawable.gallery_thumb)
                .resize(dim[0], dim[1]).centerCrop().into(iv);
    }

    /**
     * 强力缓存模式下优先读本地缩略图；
     * 本地没有或文件异常时，走和“不缓存/普通缓存”完全一致的 loadFit 网络加载。
     * 避免 Android 2.3 上 centerCrop 版本的 loadThumb(String) 出现预览空白。
     */
    public static void loadThumb(Illust illust, ImageView iv) {
        if (illust == null) return;
        if (sContext != null && new SettingsManager(sContext).getCacheMode() == SettingsManager.CACHE_MODE_HARD) {
            HardCacheManager hcm = new HardCacheManager(sContext);
            File icon = hcm.getIconFile(illust.id);
            if (icon.exists() && icon.length() >= 1024) {
                loadLocal(icon, iv);
                return;
            }
        }
        String url = getPreviewUrl(illust);
        if (url != null && url.length() > 0) {
            loadFit(url, iv);
        }
    }

    /**
     * 挑选最适合瀑布流/列表预览的 URL：竖图用原比例 medium，横图用方形缩略图。
     */
    private static String getPreviewUrl(Illust illust) {
        if (illust.width > 0 && illust.height > 0 && illust.width < illust.height) {
            if (illust.imageUrls != null && !illust.imageUrls.isEmpty()) {
                return illust.imageUrls.get(0);
            }
        }
        if (illust.thumbUrls != null && !illust.thumbUrls.isEmpty()) {
            return illust.thumbUrls.get(0);
        }
        if (illust.imageUrls != null && !illust.imageUrls.isEmpty()) {
            return illust.imageUrls.get(0);
        }
        return null;
    }

    public static void loadLocal(File file, ImageView iv) {
        if (file == null || !file.exists() || file.length() < 1024) {
            iv.setImageDrawable(null);
            return;
        }
        int[] dim = getResizeDimens(iv);
        sPicasso.load(file).placeholder(android.R.drawable.gallery_thumb)
                .resize(dim[0], dim[1]).centerCrop().into(iv);
    }

    public static void loadFull(String url, ImageView iv) {
        if (url == null || url.length() == 0) {
            iv.setImageDrawable(null);
            return;
        }
        // 全屏大图不 fit，按原图尺寸显示
        sPicasso.load(rewrite(url)).into(iv);
    }

    /**
     * 强力缓存模式下优先读本地大图；大图没缓存好时回退到本地缩略图；
     * 都没有再走网络。
     */
    public static void loadFull(long illustId, int page, String url, ImageView iv) {
        if (sContext != null && new SettingsManager(sContext).getCacheMode() == SettingsManager.CACHE_MODE_HARD) {
            HardCacheManager hcm = new HardCacheManager(sContext);
            File img = hcm.getImageFile(illustId, page);
            if (img.exists()) {
                sPicasso.load(img).into(iv);
                return;
            }
            File icon = hcm.getIconFile(illustId);
            if (icon.exists()) {
                sPicasso.load(icon).into(iv);
                return;
            }
        }
        if (url == null || url.length() == 0) {
            iv.setImageDrawable(null);
            return;
        }
        loadFull(url, iv);
    }

    /**
     * 图片请求拦截器：
     * - 应用图片代理 URL 重写
     * - 直连模式下替换为 IP 并保留原始 Host 头
     * - 添加 i.pximg.net 需要的 Referer
     */
    private static class PixivImageInterceptor implements Interceptor {
        private final Context mCtx;
        private final DirectConnectHelper mDirect;
        PixivImageInterceptor(Context ctx) {
            mCtx = ctx.getApplicationContext();
            mDirect = new DirectConnectHelper(mCtx);
        }
        @Override
        public Response intercept(Chain chain) throws IOException {
            Request original = chain.request();
            String url = original.urlString();
            SettingsManager sm = new SettingsManager(mCtx);

            // 图片代理重写
            url = DirectConnectHelper.rewriteImageUrl(url, sm.getImgProxy());

            String originalHost = null;
            if (sm.isDirectMode()) {
                try {
                    URL u = new URL(url);
                    originalHost = u.getHost();
                    String ip = mDirect.pickIp(originalHost);
                    if (ip != null) {
                        url = u.getProtocol() + "://" + ip + (u.getPort() == -1 ? "" : ":" + u.getPort()) + u.getFile();
                    }
                } catch (Exception e) {
                    // ignore
                }
            }

            Request.Builder builder = original.newBuilder().url(url);
            builder.header("Referer", "https://app-api.pixiv.net/");
            if (originalHost != null && originalHost.length() > 0) {
                builder.header("Host", originalHost);
            }
            return chain.proceed(builder.build());
        }
    }

}
