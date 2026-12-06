package me.blankm.idcardcamera;

import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;


import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;

import me.blankm.idcardlib.camera.IDCardCameraSelect;
import me.blankm.idcardlib.utils.ScreenUtils;

import java.util.List;
import java.util.ArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;


/**
 * Author by Mr.Meng
 * created 2021/11/11
 *
 * @desc
 */
public class MainActivity extends AppCompatActivity {

    private static final String TAG = "MainActivity";

    private ImageView mIv;
    private TextView mShowPathTv;

    private static final String STATE_IMAGE_PATHS = "idcard_result_paths";
    private ArrayList<String> resultPaths;

    //后台解码图片，避免阻塞主线程
    private final ExecutorService mIoExecutor = Executors.newSingleThreadExecutor();
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        me.blankm.idcardlib.utils.WindowUtils.applyInsets(this, findViewById(R.id.main_content));
        mIv = findViewById(R.id.iv_front);
        mShowPathTv = findViewById(R.id.show_path_tv);
        findViewById(R.id.shoot_front).setOnClickListener(this::shootingClick);
        findViewById(R.id.shoot_back).setOnClickListener(this::backClick);
        findViewById(R.id.shoot_both).setOnClickListener(this::commonIDCardClick);
        if (savedInstanceState != null) {
            showImages(savedInstanceState.getStringArrayList(STATE_IMAGE_PATHS));
        }


        if (BuildConfig.DEBUG) {
            Log.d(TAG, "screen w:" + ScreenUtils.getScreenWidth(this)
                    + " h:" + ScreenUtils.getScreenHeight(this)
                    + " statusBar:" + ScreenUtils.getStatusBarHeight(this)
                    + " navBar:" + ScreenUtils.getNavBarHeight(this));
        }
    }

    public void shootingClick(View view) {
        IDCardCameraSelect.create(this).openCamera(IDCardCameraSelect.TYPE_IDCARD_FRONT);
    }

    public void backClick(View view) {
        IDCardCameraSelect.create(this).openCamera(IDCardCameraSelect.TYPE_IDCARD_BACK);
    }

    public void commonIDCardClick(View view) {
        IDCardCameraSelect.create(this).openCamera(IDCardCameraSelect.TYPE_IDCARD_All);
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != IDCardCameraSelect.RESULT_CODE) return;
        List<String> path = IDCardCameraSelect.getImagePath(data);
        if (path == null || path.isEmpty()) {
            Log.w(TAG, "未取到图片路径");
            return;
        }
        showImages(path);
    }

    private void showImages(List<String> paths) {
        if (paths == null || paths.isEmpty()) return;
        resultPaths = new ArrayList<>(paths);
        if (paths.size() > 1) {
            mShowPathTv.setText(getString(R.string.image_paths_both, paths.get(0), paths.get(1)));
        } else {
            mShowPathTv.setText(getString(R.string.image_path_single, paths.get(0)));
        }
        final String imagePath = paths.get(0);
        mIv.post(() -> {
            if (isFinishing() || isDestroyed()) return;
            // Read view geometry on the main thread and bound decoding even before the first image layout.
            final int width = Math.max(1, mIv.getWidth() > 0 ? mIv.getWidth() : ScreenUtils.getScreenWidth(this));
            final int height = Math.max(1, mIv.getHeight() > 0 ? mIv.getHeight() : ScreenUtils.getScreenHeight(this));
            mIoExecutor.execute(() -> {
                final Bitmap bitmap = decodeSampled(imagePath, width, height);
                mMainHandler.post(() -> {
                    if (isFinishing() || isDestroyed()) return;
                    if (bitmap != null) mIv.setImageBitmap(bitmap);
                });
            });
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle state) {
        if (resultPaths != null) state.putStringArrayList(STATE_IMAGE_PATHS, resultPaths);
        super.onSaveInstanceState(state);
    }

    /**
     * 按控件尺寸采样解码，避免整图加载
     */
    private static Bitmap decodeSampled(String filePath, int reqWidth, int reqHeight) {
        final BitmapFactory.Options options = new BitmapFactory.Options();
        options.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(filePath, options);
        if (options.outWidth <= 0 || options.outHeight <= 0) return null;

        int sampleSize = 1;
        if (reqWidth > 0 && reqHeight > 0) {
            while (options.outHeight / sampleSize > reqHeight
                    || options.outWidth / sampleSize > reqWidth) {
                sampleSize *= 2;
            }
        }
        options.inSampleSize = sampleSize;
        options.inJustDecodeBounds = false;
        try {
            return BitmapFactory.decodeFile(filePath, options);
        } catch (OutOfMemoryError e) {
            Log.e(TAG, "解码图片内存不足: " + filePath);
            return null;
        }
    }


    @Override
    protected void onDestroy() {
        super.onDestroy();
        //移除未执行的回调并停止后台线程，避免页面销毁后仍持有 Activity 引用
        mMainHandler.removeCallbacksAndMessages(null);
        mIoExecutor.shutdownNow();
        // Returned photos belong to the caller; configuration changes must not delete them.
    }

}
