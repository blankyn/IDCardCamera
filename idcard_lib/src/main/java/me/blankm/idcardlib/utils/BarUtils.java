package me.blankm.idcardlib.utils;

import android.app.Activity;
import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import me.blankm.idcardlib.R;

import androidx.annotation.NonNull;

/**
 * Author by Mr.Meng
 * created 2022/2/25 14:08
 *
 * @desc
 */

public class BarUtils {


   private static final String TAG_STATUS_BAR = "TAG_STATUS_BAR";
   private static final String TAG_OFFSET     = "TAG_OFFSET";
   private static final int    KEY_OFFSET     = R.id.idcard_status_bar_offset;

   /** 工具类，禁止实例化 */
   private BarUtils() {
      throw new UnsupportedOperationException("u can't instantiate me...");
   }

   /**
    * Return the status bar's height.
    *
    * @return the status bar's height
    */
   public static int getStatusBarHeight(Context context) {
      return ScreenUtils.getStatusBarHeight(context);
   }


   /**
    * Set the status bar's visibility.
    *
    * @param activity  The activity.
    * @param isVisible True to set status bar visible, false otherwise.
    */
   public static void setStatusBarVisibility(@NonNull final Activity activity,
                                             final boolean isVisible) {
      setStatusBarVisibility(activity,activity.getWindow(), isVisible);
   }

   /**
    * Set the status bar's visibility.
    *
    * @param window    The window.
    * @param isVisible True to set status bar visible, false otherwise.
    */
   public static void setStatusBarVisibility(Context context, @NonNull final Window window,
                                             final boolean isVisible) {
      if (isVisible) {
         WindowCompat.getInsetsController(window, window.getDecorView()).show(WindowInsetsCompat.Type.statusBars());
         showStatusBarView(window);
         addMarginTopEqualStatusBarHeight(context,window);
      } else {
         WindowCompat.getInsetsController(window, window.getDecorView()).hide(WindowInsetsCompat.Type.statusBars());
         hideStatusBarView(window);
         subtractMarginTopEqualStatusBarHeight(context,window);
      }
   }




   /**
    * Add the top margin size equals status bar's height for view.
    *
    * @param view The view.
    */
   public static void addMarginTopEqualStatusBarHeight(Context context, @NonNull View view) {
      view.setTag(TAG_OFFSET);
      if (view.getTag(KEY_OFFSET) instanceof Integer) return;
      if (!(view.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) return;
      int offset = getStatusBarHeight(context);
      if (offset == 0) return;
      ViewGroup.MarginLayoutParams layoutParams = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
      layoutParams.setMargins(layoutParams.leftMargin,
              layoutParams.topMargin + offset,
              layoutParams.rightMargin,
              layoutParams.bottomMargin);
      view.setTag(KEY_OFFSET, offset);
      view.setLayoutParams(layoutParams);
   }

   /**
    * Subtract the top margin size equals status bar's height for view.
    *
    * @param view The view.
    */
   public static void subtractMarginTopEqualStatusBarHeight(Context context,@NonNull View view) {
      Object haveSetOffset = view.getTag(KEY_OFFSET);
      if (!(haveSetOffset instanceof Integer)) return;
      if (!(view.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) return;
      ViewGroup.MarginLayoutParams layoutParams = (ViewGroup.MarginLayoutParams) view.getLayoutParams();
      layoutParams.setMargins(layoutParams.leftMargin,
              layoutParams.topMargin - (Integer) haveSetOffset,
              layoutParams.rightMargin,
              layoutParams.bottomMargin);
      view.setTag(KEY_OFFSET, null);
      view.setLayoutParams(layoutParams);
   }



   /**
    * 为 Window decorView 中标记的 View 增加状态栏高度 margin（内部方法）。
    */
   private static void addMarginTopEqualStatusBarHeight(Context context, @NonNull final Window window) {
      View withTag = window.getDecorView().findViewWithTag(TAG_OFFSET);
      if (withTag == null) return;
      addMarginTopEqualStatusBarHeight(context,withTag);
   }

   private static void subtractMarginTopEqualStatusBarHeight(Context context,@NonNull final Window window) {
      View withTag = window.getDecorView().findViewWithTag(TAG_OFFSET);
      if (withTag == null) return;
      subtractMarginTopEqualStatusBarHeight(context,withTag);
   }













   private static void hideStatusBarView(@NonNull final Window window) {
      ViewGroup decorView = (ViewGroup) window.getDecorView();
      View fakeStatusBarView = decorView.findViewWithTag(TAG_STATUS_BAR);
      if (fakeStatusBarView == null) return;
      fakeStatusBarView.setVisibility(View.GONE);
   }

   private static void showStatusBarView(@NonNull final Window window) {
      ViewGroup decorView = (ViewGroup) window.getDecorView();
      View fakeStatusBarView = decorView.findViewWithTag(TAG_STATUS_BAR);
      if (fakeStatusBarView == null) return;
      fakeStatusBarView.setVisibility(View.VISIBLE);
   }




} 