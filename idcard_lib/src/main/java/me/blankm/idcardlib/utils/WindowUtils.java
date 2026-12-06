package me.blankm.idcardlib.utils;

import android.app.Activity;
import android.content.Context;
import android.content.ContextWrapper;
import android.view.View;
import android.view.WindowManager;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;

/** Keeps interactive content inside the current window's system bars and cutout. */
public final class WindowUtils {
    private WindowUtils() { }

    static Insets getBarInsets(Context context, int type) {
        Context owner = context;
        while (owner instanceof ContextWrapper && !(owner instanceof Activity)) {
            Context base = ((ContextWrapper) owner).getBaseContext();
            if (base == owner) break;
            owner = base;
        }
        if (!(owner instanceof Activity)) return Insets.NONE;
        View decor = ((Activity) owner).getWindow().getDecorView();
        WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(decor);
        return insets == null ? Insets.NONE : insets.getInsetsIgnoringVisibility(type);
    }

    public static android.graphics.RectF normalizedSelection(View preview, View selection) {
        if (preview.getWidth() <= 0 || preview.getHeight() <= 0) return null;
        int[] p = new int[2];
        int[] s = new int[2];
        preview.getLocationInWindow(p);
        selection.getLocationInWindow(s);
        android.graphics.RectF rect = new android.graphics.RectF(
                (s[0] - p[0]) / (float) preview.getWidth(),
                (s[1] - p[1]) / (float) preview.getHeight(),
                (s[0] - p[0] + selection.getWidth()) / (float) preview.getWidth(),
                (s[1] - p[1] + selection.getHeight()) / (float) preview.getHeight());
        return rect.intersect(0, 0, 1, 1) ? rect : null;
    }

    public static void applyInsets(Activity activity, View content) {
        activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN
                | WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS
                | WindowManager.LayoutParams.FLAG_TRANSLUCENT_NAVIGATION);
        WindowCompat.setDecorFitsSystemWindows(activity.getWindow(), false);
        final int left = content.getPaddingLeft();
        final int top = content.getPaddingTop();
        final int right = content.getPaddingRight();
        final int bottom = content.getPaddingBottom();
        ViewCompat.setOnApplyWindowInsetsListener(content, (view, windowInsets) -> {
            Insets safe = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars()
                    | WindowInsetsCompat.Type.displayCutout());
            view.setPadding(left + safe.left, top + safe.top,
                    right + safe.right, bottom + safe.bottom);
            return windowInsets;
        });
        ViewCompat.requestApplyInsets(content);
    }
}
