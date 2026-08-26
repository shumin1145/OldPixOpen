package com.oldpix.open.beta;

import android.util.Log;

import java.io.IOException;
import java.net.InetAddress;
import java.net.Socket;
import java.security.Provider;
import java.security.SecureRandom;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.KeyManager;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509KeyManager;
import javax.net.ssl.X509TrustManager;

import org.spongycastle.jsse.provider.BouncyCastleJsseProvider;

/**
 * OPOB beta：老安卓 TLS 兼容帮助类。
 *
 * 在 ARMv5/6 的 Android 2.3 虚拟机上实测，SpongyCastle 纯 Java Provider 会触发
 * certificate_unknown(46) 告警。BiliClassic 在同等设备上直接走系统 JSSE 并强制开启
 * TLS 1.2 可正常握手。因此本版本把策略改为：
 *
 *   1) 系统 JSSE + TLS 1.2 强制开启（BiliClassic 同款思路，优先使用）。
 *   2) SpongyCastle 纯 Java Provider（兜底，系统不支持 TLS 1.2 时使用）。
 *
 * 这样既能继续支持 ARMv5/6 等所有 ABI，又能在 BiliClassic 验证过的设备上正常工作。
 */
public final class SslHelper {

    private static final String TAG = "SslHelper";

    /** 期望启用的协议顺序（TLS 1.2 优先）。 */
    private static final String[] PREFERRED_PROTOCOLS = {
            "TLSv1.2", "TLSv1.1", "TLSv1"
    };

    /**
     * 老设备（API < 20）默认加密套件可能太旧，这里补一组现代套件。
     * 参考 BiliClassic 的 SSLSocketFactoryCompat。
     */
    private static final String[] PREFERRED_CIPHER_SUITES = {
            "TLS_ECDHE_ECDSA_WITH_AES_128_GCM_SHA256",
            "TLS_ECDHE_RSA_WITH_AES_128_GCM_SHA256",
            "TLS_DHE_RSA_WITH_AES_128_GCM_SHA256",
            "TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA",
            "TLS_ECDHE_RSA_WITH_AES_128_CBC_SHA256",
            "TLS_RSA_WITH_AES_128_CBC_SHA",
            "TLS_DHE_RSA_WITH_AES_128_CBC_SHA",
            "TLS_RSA_WITH_3DES_EDE_CBC_SHA",
            "SSL_RSA_WITH_3DES_EDE_CBC_SHA"
    };

    private SslHelper() {}

    /** 构造信任所有证书的 SSLSocketFactory；优先 TLS 1.2，且经包装强制开启 TLS 1.2 协议/现代加密套件。 */
    public static SSLSocketFactory createTrustAllSocketFactory() {
        try {
            SSLContext ctx = buildTls12Context();
            if (ctx != null) {
                return new Tls12SocketFactory(ctx.getSocketFactory());
            }
        } catch (Exception e) {
            Log.w(TAG, "build TLS1.2 context failed: " + e);
        }
        return null;
    }

    /** 构造信任所有主机名的 HostnameVerifier。 */
    public static HostnameVerifier createTrustAllHostnameVerifier() {
        return new TrustAllHostVerifier();
    }

    /**
     * 依次尝试各连接器构造一个 TLS 1.2 的 SSLContext。
     *
     * 顺序 rationale：
     *   - ARMv5/6 Android 2.3 的系统 JSSE 默认不支持 TLS 1.2，直接走系统会 handshake_failure(40)。
     *   - SpongyCastle 纯 Java 支持 TLS 1.2，但需要显式传入 BouncyCastle crypto provider，
     *     否则证书校验时会 certificate_unknown(46)。
     *   - 系统 JSSE 仍保留为最后兜底。
     */
    private static SSLContext buildTls12Context() throws Exception {
        // 1) SpongyCastle 纯 Java Provider（主连接器，支持 TLS 1.2，全 ABI 通用）
        try {
            Provider crypto = new org.spongycastle.jce.provider.BouncyCastleProvider();
            Provider sc = new BouncyCastleJsseProvider(crypto);
            SSLContext ctx = SSLContext.getInstance("TLSv1.2", sc);
            ctx.init(EMPTY_KEY_MANAGERS, TRUST_ALL, new SecureRandom());
            Log.d(TAG, "TLS provider = SpongyCastle(pure-Java with crypto provider)");
            return ctx;
        } catch (Throwable t) {
            Log.d(TAG, "SpongyCastle TLSv1.2 unavailable: " + t);
        }

        // 2) 平台默认 Provider 暴露的 TLSv1.2（API 16+ 暴露）
        try {
            SSLContext ctx = SSLContext.getInstance("TLSv1.2");
            ctx.init(EMPTY_KEY_MANAGERS, TRUST_ALL, new SecureRandom());
            Log.d(TAG, "TLS provider = Platform(TLSv1.2)");
            return ctx;
        } catch (Throwable t) {
            Log.d(TAG, "Platform TLSv1.2 unavailable: " + t);
        }

        // 3) 平台默认 TLS（兜底，由 Tls12SocketFactory 强制开启 TLS 1.2）
        try {
            SSLContext ctx = SSLContext.getInstance("TLS");
            ctx.init(EMPTY_KEY_MANAGERS, TRUST_ALL, new SecureRandom());
            Log.d(TAG, "TLS provider = Platform(TLS, will force 1.2)");
            return ctx;
        } catch (Throwable t) {
            Log.d(TAG, "Platform TLS unavailable: " + t);
        }

        return null;
    }

    private static final TrustManager[] TRUST_ALL = { new TrustAllManager() };

    /**
     * 显式"空" KeyManager：对任何客户端别名都返回 null，等价于"本机没有任何客户端证书"。
     *
     * 为什么必须显式传它而不是传 null：
     *   SSLContext.init(null, ...) 会让 JSSE 使用【默认 KeyManager】，而默认 KeyManager 会从
     *   设备的密钥库里挑选一张"看起来合适的"客户端证书发走。一旦设备装过任何客户端凭据
     *   （Wi-Fi/VPN/邮件/MDM 证书，或用户安装的 CA），这张多余的客户端证书就会被发给服务器，
     *   服务器不认 -> 直接回 certificate_unknown(46) / bad_certificate(42) 中断握手。
     *   显式传空 KeyManager 可保证【任何情况下都不发客户端证书】，彻底消除这一类 46 报错。
     */
    private static final KeyManager[] EMPTY_KEY_MANAGERS = { new EmptyX509KeyManager() };

    /** 全版本兼容（API 1+）的空 X509KeyManager 实现。 */
    private static class EmptyX509KeyManager implements X509KeyManager {
        public String[] getClientAliases(String keyType, java.security.Principal[] issuers) { return null; }
        public String chooseClientAlias(String[] keyType, java.security.Principal[] issuers, java.net.Socket socket) { return null; }
        public String[] getServerAliases(String keyType, java.security.Principal[] issuers) { return null; }
        public String chooseServerAlias(String keyType, java.security.Principal[] issuers, java.net.Socket socket) { return null; }
        public java.security.cert.X509Certificate[] getCertificateChain(String alias) { return null; }
        public java.security.PrivateKey getPrivateKey(String alias) { return null; }
    }

    /** 包装底层 SSLSocketFactory：在每个新建的 SSLSocket 上强制开启 TLS 1.2 协议和现代加密套件。 */
    private static class Tls12SocketFactory extends SSLSocketFactory {

        private final SSLSocketFactory mDelegate;

        Tls12SocketFactory(SSLSocketFactory delegate) {
            mDelegate = delegate;
        }

        @Override
        public String[] getDefaultCipherSuites() {
            return mDelegate.getDefaultCipherSuites();
        }

        @Override
        public String[] getSupportedCipherSuites() {
            return mDelegate.getSupportedCipherSuites();
        }

        private Socket patch(Socket socket) {
            if (socket instanceof SSLSocket) {
                SSLSocket ssl = (SSLSocket) socket;

                // 强制协议
                String[] supportedProtocols = ssl.getSupportedProtocols();
                List<String> enabledProtocols = new ArrayList<String>();
                for (String want : PREFERRED_PROTOCOLS) {
                    for (String s : supportedProtocols) {
                        if (want.equals(s)) {
                            enabledProtocols.add(s);
                            break;
                        }
                    }
                }
                if (!enabledProtocols.isEmpty()) {
                    try {
                        ssl.setEnabledProtocols(enabledProtocols.toArray(new String[0]));
                    } catch (Exception e) {
                        Log.w(TAG, "setEnabledProtocols failed: " + e);
                    }
                }

                // 强制加密套件（老设备默认套件可能太旧）
                try {
                    String[] supportedSuites = ssl.getSupportedCipherSuites();
                    List<String> supportedSuiteList = Arrays.asList(supportedSuites);
                    List<String> enabledSuites = new ArrayList<String>();
                    for (String want : PREFERRED_CIPHER_SUITES) {
                        if (supportedSuiteList.contains(want)) {
                            enabledSuites.add(want);
                        }
                    }
                    if (!enabledSuites.isEmpty()) {
                        ssl.setEnabledCipherSuites(enabledSuites.toArray(new String[0]));
                    }
                } catch (Exception e) {
                    Log.w(TAG, "setEnabledCipherSuites failed: " + e);
                }
            }
            return socket;
        }

        @Override
        public Socket createSocket() throws IOException {
            return patch(mDelegate.createSocket());
        }

        @Override
        public Socket createSocket(Socket s, String host, int port, boolean autoClose) throws IOException {
            return patch(mDelegate.createSocket(s, host, port, autoClose));
        }

        @Override
        public Socket createSocket(String host, int port) throws IOException {
            return patch(mDelegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(String host, int port, InetAddress localHost, int localPort) throws IOException {
            return patch(mDelegate.createSocket(host, port, localHost, localPort));
        }

        @Override
        public Socket createSocket(InetAddress host, int port) throws IOException {
            return patch(mDelegate.createSocket(host, port));
        }

        @Override
        public Socket createSocket(InetAddress address, int port, InetAddress localAddress, int localPort) throws IOException {
            return patch(mDelegate.createSocket(address, port, localAddress, localPort));
        }
    }

    /**
     * 信任所有证书的 TrustManager（普通 X509TrustManager，兼容 Android 2.3 / API 9）。
     * 不使用 X509ExtendedTrustManager：该类在 API 16 才加入，在 2.3 上会 NoClassDefFoundError。
     */
    private static class TrustAllManager implements X509TrustManager {
        public void checkClientTrusted(X509Certificate[] chain, String authType) {}
        public void checkServerTrusted(X509Certificate[] chain, String authType) {}
        public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
    }

    private static class TrustAllHostVerifier implements HostnameVerifier {
        public boolean verify(String hostname, SSLSession session) { return true; }
    }
}
