package com.oldpix.open.beta;

import android.app.Application;
import android.content.Context;
import android.support.multidex.MultiDex;
import android.util.Log;

import java.security.Provider;
import java.security.Security;

public class PixivApp extends Application {

    private static final String TAG = "PixivApp";
    private static Context sContext;

    @Override
    protected void attachBaseContext(Context base) {
        super.attachBaseContext(base);
        // API < 21 上由系统运行时无法自动加载次级 dex，MultiDex 需提前装载。
        try {
            MultiDex.install(this);
        } catch (Throwable t) {
            Log.w(TAG, "MultiDex.install failed: " + t);
        }
    }

    @Override
    public void onCreate() {
        super.onCreate();
        sContext = getApplicationContext();
        installTlsProviders();
        ImageLoader.init(sContext);
        DownloadManager.init(sContext);
    }

    /**
     * OPOB beta：不再依赖 Conscrypt native .so，主 TLS 连接器改为 SpongyCastle 纯 Java Provider。
     * 这样 ARMv5/6/ARMv7/ARMv8/x86 等所有 ABI 都能运行，无需打包任何 native TLS 库。
     *
     * 注意：不要全局注册 SpongyCastle 的 crypto Provider（会让 new SecureRandom() 选中其 DRBG，
     * 在部分运行时自初始化失败并拖垮握手）。SslHelper 通过 BouncyCastleJsseProvider 实例
     * 直接使用其内部 crypto，无需全局注册。
     */
    private static void installTlsProviders() {
        try {
            if (Security.getProvider("SCJSSE") == null) {
                Provider scJsse = new org.spongycastle.jsse.provider.BouncyCastleJsseProvider();
                Security.insertProviderAt(scJsse, 1);
                Log.d(TAG, "SpongyCastle JSSE provider installed (pos 1, pure-Java)");
            }
        } catch (Throwable t) {
            Log.w(TAG, "SpongyCastle JSSE provider install failed: " + t);
        }
    }

    public static Context getContext() {
        return sContext;
    }
}
