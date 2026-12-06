package me.blankm.idcardlib.utils;

import android.content.Context;
import androidx.core.view.WindowInsetsCompat;

/**
 * 屏幕相关工具类
 */
public class ScreenUtils {

    /**
     * 获取屏幕宽度（px）
     *
     * @param context
     * @return
     */
    public static int getScreenWidth(Context context) {
        return context.getResources().getDisplayMetrics().widthPixels;
    }

    /**
     * 获取屏幕高度（px）
     *
     * @param context
     * @return
     */
    public static int getScreenHeight(Context context) {
        return context.getResources().getDisplayMetrics().heightPixels;
    }

    /**
     * dp2px
     */
    public static int dip2px(Context context, float dpValue) {
        final float scale = context.getApplicationContext().getResources().getDisplayMetrics().density;
        return (int) (dpValue * scale + 0.5f);
    }

    /**
     * 当前窗口的状态栏高度。非 Activity Context 或窗口尚未附着时返回 0。
     * 布局避让应通过 WindowInsets 监听处理，不应缓存此值。
     */
    public static int getStatusBarHeight(Context context) {
        return WindowUtils.getBarInsets(context, WindowInsetsCompat.Type.statusBars()).top;
    }

    /** 当前窗口底部导航栏高度；侧边导航栏不计入底部高度。 */
    public static int getNavBarHeight(Context context) {
        return WindowUtils.getBarInsets(context, WindowInsetsCompat.Type.navigationBars()).bottom;
    }
}
