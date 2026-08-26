package com.oldpix.open.beta;

import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.view.View;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.reflect.Method;
import java.util.Random;

public class UiUtils {

    // View.setAlpha(float) 是 API 11 才加入的，Android 2.3 上直接调用会抛 NoSuchMethodError。
    // 这里只解析一次并缓存，解析不到就走低版本兜底方案。
    private static Method sSetAlpha;
    private static boolean sSetAlphaResolved;

    // 低版本用文字深浅代替透明度表达“禁用”状态
    private static final int COLOR_TEXT_ENABLED = 0xFF212121;
    private static final int COLOR_TEXT_DISABLED = 0xFF9E9E9E;

    /**
     * 设置控件透明度的兼容写法。
     * API 11+ 反射调用真正的 View.setAlpha；API 9/10 回退成改字体颜色，
     * 保证 Android 2.3 上既不闪退，视觉上也能区分启用与禁用。
     */
    public static void setViewAlpha(View v, float alpha) {
        if (v == null) return;
        if (!sSetAlphaResolved) {
            sSetAlphaResolved = true;
            try {
                sSetAlpha = View.class.getMethod("setAlpha", float.class);
            } catch (Throwable ignored) {
                sSetAlpha = null;
            }
        }
        if (sSetAlpha != null) {
            try {
                sSetAlpha.invoke(v, Float.valueOf(alpha));
                return;
            } catch (Throwable ignored) {
                // 反射失败继续走兜底
            }
        }
        if (v instanceof TextView) {
            ((TextView) v).setTextColor(alpha < 0.9f ? COLOR_TEXT_DISABLED : COLOR_TEXT_ENABLED);
        }
    }

    private static final String[] EMPTY_MESSAGES = {
        ":(",
        "不是数据呢？。",
        "要不刷新试试？。",
        "这是你的问题，然而我们可能没有错。",
        "门户网似了喵。",
        "请求被亚空间吃了。",
        "冷知识，我们要科学地上网。",
        "推荐去魔法学院找找原因。",
        "你只有在加载失败才能看到这条消息，或许吧。",
        "(这是一条报错)。"
    };
    private static final Random sRandom = new Random();

    public static String randomEmptyMessage() {
        return EMPTY_MESSAGES[sRandom.nextInt(EMPTY_MESSAGES.length)];
    }

    public static void toast(Context ctx, String msg) {
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show();
    }

    public static void alert(Context ctx, String title, String msg) {
        try {
            new AlertDialog.Builder(ctx)
                    .setTitle(title)
                    .setMessage(msg)
                    .setPositiveButton("确定", null)
                    .show();
        } catch (Exception e) {
            toast(ctx, title + ": " + msg);
        }
    }

    public static void alertError(Context ctx, String where, Throwable t) {
        String msg = t != null ? t.getMessage() : "未知错误";
        if (msg == null || msg.length() == 0) msg = t != null ? t.getClass().getSimpleName() : "未知错误";
        alert(ctx, where + " 失败", msg);
    }

    public static void alertError(Context ctx, String where, String detail) {
        alert(ctx, where + " 失败", detail);
    }

    public static void confirm(Context ctx, String title, String msg, final Runnable ok) {
        new AlertDialog.Builder(ctx)
                .setTitle(title)
                .setMessage(msg)
                .setPositiveButton("确定", new DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(DialogInterface dialog, int which) {
                        if (ok != null) ok.run();
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }
}
