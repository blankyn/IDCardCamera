package me.blankm.idcardlib.camera;

import static me.blankm.idcardlib.camera.IDCardCameraSelect.PERMISSION_CODE_FIRST;

import android.Manifest;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.RectF;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Surface;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.camera.core.Camera;
import androidx.camera.core.CameraInfo;
import androidx.camera.core.CameraInfoUnavailableException;
import androidx.camera.core.CameraSelector;
import androidx.camera.core.CameraState;
import androidx.camera.core.ImageAnalysis;
import androidx.camera.core.ImageCapture;
import androidx.camera.core.ImageCaptureException;
import androidx.camera.core.Preview;
import androidx.camera.core.UseCaseGroup;
import androidx.camera.lifecycle.ProcessCameraProvider;
import androidx.camera.view.PreviewView;
import androidx.constraintlayout.widget.ConstraintLayout;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;
import androidx.lifecycle.Observer;

import com.google.common.util.concurrent.ListenableFuture;

import java.io.File;
import java.util.ArrayList;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import me.blankm.idcardlib.R;
import me.blankm.idcardlib.dialog.IDCardDialog;
import me.blankm.idcardlib.utils.BitmapPool;
import me.blankm.idcardlib.utils.LogUtils;
import me.blankm.idcardlib.utils.PermissionChecker;
import me.blankm.idcardlib.utils.PermissionUtils;
import me.blankm.idcardlib.utils.ProgressDialogHelper;
import me.blankm.idcardlib.utils.ScreenUtils;
import me.blankm.idcardlib.utils.Tools;
import me.blankm.idcardlib.utils.WindowUtils;
import me.blankm.idcardlib.utils.ImageUtils;

/**
 * 身份证拍照界面（CameraX 实现）
 *
 * <p>入口：通过 {@link IDCardCameraSelect#takePhoto(int)} 启动，支持三种模式：
 * 单拍正面（{@code TYPE_IDCARD_FRONT}）、单拍反面（{@code TYPE_IDCARD_BACK}）、
 * 连拍双面（{@code TYPE_IDCARD_All}）。
 *
 * <p>拍照后会先预览照片，用户确认后裁剪保存，再以
 * {@link IDCardCameraSelect#RESULT_CODE} 回传结果，
 * 用 {@link IDCardCameraSelect#getImagePath(android.content.Intent)} 取路径列表。
 *
 * <p>与 {@link CameraActivity} 的主要区别：
 * 本类使用 CameraX（{@link androidx.camera.lifecycle.ProcessCameraProvider}），
 * 裁剪逻辑完全由 {@link me.blankm.idcardlib.utils.Tools#saveBitmap} 独立实现，
 * 不复用 {@code cropper/} 包的手动四点框。
 */
public class CameraXActivity extends AppCompatActivity {

    private final String TAG = this.getClass().getSimpleName();
    private PreviewView viewFinder;
    private ConstraintLayout cameraContainer;
    private int displayId = -1;
    private int lensFacing = CameraSelector.LENS_FACING_BACK;
    private Preview preview;
    private ImageCapture imageCapture;
    private ImageView ivCameraCrop;
    private TextView textTips;
    private FrameLayout viewMask;
    private ImageButton ibBack, cameraCaptureButton;
    private LinearLayout ll_picture_parent;
    private ImageView imgPicture, img_picture_cancel, img_picture_save;
    private RelativeLayout rl_result_picture;

    private ImageAnalysis imageAnalyzer;
    private Camera camera;
    private ProcessCameraProvider cameraProvider;


    //拍摄类型
    private int mType;
    //是否弹吐司，保证权限for循环只弹一次
    private boolean isToast = true;
    //是否进入setting
    protected boolean isEnterSetting;
    //0 拍照正面 1 拍照反面 2 相册选择正面 3 相册选择反面
    private int curIDCardCamera = 0;
    //结果结合
    private ArrayList<String> mIDCardResult = new ArrayList<>();

    //提示的LayoutParams
    private FrameLayout.LayoutParams tipParams;
    private String takePhotoPath;
    private String reviewPath;
    private boolean takingPicture;
    private int boundWidth;
    private int boundHeight;

    //后台线程处理图片解码/裁剪/写盘，避免阻塞主线程
    private final ExecutorService mIoExecutor = Executors.newSingleThreadExecutor();
    private final Handler mMainHandler = new Handler(Looper.getMainLooper());

    //进度提示辅助类
    private ProgressDialogHelper mProgressHelper;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        supportRequestWindowFeature(Window.FEATURE_NO_TITLE);
        boolean checkPermissionFirst = PermissionUtils.checkPermissionFirst(this, PERMISSION_CODE_FIRST);
        if (checkPermissionFirst) init();
    }

    /**
     * 权限校验通过后的初始化入口，设置布局、读取拍摄类型参数、依次初始化控件、监听器和相机数据。
     */
    private boolean initialized;

    private void init() {
        if (initialized) return;
        initialized = true;
        setContentView(R.layout.activity_camera_x);
        me.blankm.idcardlib.utils.WindowUtils.applyInsets(this, findViewById(R.id.camera_container));
        mType = getIntent().getIntExtra(IDCardCameraSelect.TAKE_TYPE, 0);
        initView();
        initListener();
        initData();
    }


    /**
     * 初始化UI
     */
    private void initView() {
        mProgressHelper = new ProgressDialogHelper(this);
        viewFinder = findViewById(R.id.view_finder);
        cameraContainer = findViewById(R.id.camera_container);
        ivCameraCrop = findViewById(R.id.iv_camera_crop);
        textTips = findViewById(R.id.text_tips);
        ibBack = findViewById(R.id.ib_back);
        cameraCaptureButton = findViewById(R.id.camera_capture_button);
        viewMask = findViewById(R.id.view_mask);
        ll_picture_parent = findViewById(R.id.ll_picture_parent);
        imgPicture = findViewById(R.id.img_picture);
        rl_result_picture = findViewById(R.id.rl_result_picture);
        img_picture_cancel = findViewById(R.id.img_picture_cancel);
        img_picture_save = findViewById(R.id.img_picture_save);
    }


    /**
     * 监听事件
     */
    private void initListener() {
        ibBack.setOnClickListener(v -> finish());
        img_picture_cancel.setOnClickListener(v -> resetPreview());
        img_picture_save.setOnClickListener(v -> {
            if (reviewPath == null || takingPicture) return;
            mIDCardResult.add(reviewPath);
            reviewPath = null;
            if (mType == IDCardCameraSelect.TYPE_IDCARD_All && mIDCardResult.size() == 1) {
                curIDCardCamera = 1;
                settingCameraType();
                resetPreview();
            } else {
                Intent result = new Intent();
                result.putStringArrayListExtra(IDCardCameraSelect.IMAGE_PATH, mIDCardResult);
                setResult(IDCardCameraSelect.RESULT_CODE, result);
                finish();
            }
        });
        cameraCaptureButton.setOnClickListener(v -> capturePhoto());
    }

    private void resetPreview() {
        if (reviewPath != null) new File(reviewPath).delete();
        reviewPath = null;
        imgPicture.setImageDrawable(null);
        ll_picture_parent.setVisibility(View.GONE);
        rl_result_picture.setVisibility(View.GONE);
        ibBack.setVisibility(View.VISIBLE);
        cameraCaptureButton.setVisibility(View.VISIBLE);
        viewMask.setVisibility(View.VISIBLE);
        bindCameraUseCases();
    }

    private void capturePhoto() {
        if (imageCapture == null || takingPicture) return;
        final RectF selection = WindowUtils.normalizedSelection(viewFinder, viewMask);
        if (selection == null) return;
        // Front preview is mirrored, while the saved JPEG is not.
        if (lensFacing == CameraSelector.LENS_FACING_FRONT) {
            float left = selection.left;
            selection.left = 1 - selection.right;
            selection.right = 1 - left;
        }
        takingPicture = true;
        cameraCaptureButton.setEnabled(false);
        final String rawPath = getPictureTempPath();
        final String outputPath = Tools.getPicturePath(this);
        takePhotoPath = rawPath;
        imageCapture.takePicture(new ImageCapture.OutputFileOptions.Builder(new File(rawPath)).build(),
                ContextCompat.getMainExecutor(this), new ImageCapture.OnImageSavedCallback() {
                    @Override
                    public void onImageSaved(@NonNull ImageCapture.OutputFileResults output) {
                        if (isFinishing() || isDestroyed()) {
                            new File(rawPath).delete();
                            return;
                        }
                        mProgressHelper.show(R.string.loading_processing);
                        mIoExecutor.execute(() -> {
                            Bitmap processed = null;
                            boolean success = false;
                            try {
                                Bitmap upright = ImageUtils.decodeUpright(rawPath, 4096);
                                processed = ImageUtils.cropNormalized(upright, selection);
                                if (upright != null && upright != processed) upright.recycle();
                                success = processed != null && ImageUtils.save(processed,
                                        outputPath, Bitmap.CompressFormat.JPEG);
                            } catch (RuntimeException | OutOfMemoryError error) {
                                LogUtils.e(TAG, "处理拍照图片失败", error);
                            }
                            final Bitmap cropped = processed;
                            final boolean saved = success;
                            new File(rawPath).delete();
                            if (isFinishing() || isDestroyed()) {
                                new File(outputPath).delete();
                                return;
                            }
                            mMainHandler.post(() -> {
                                mProgressHelper.dismiss();
                                takingPicture = false;
                                cameraCaptureButton.setEnabled(true);
                                if (isFinishing() || isDestroyed()) {
                                    new File(outputPath).delete();
                                    return;
                                }
                                if (saved) {
                                    reviewPath = outputPath;
                                    imgPicture.setImageBitmap(cropped);
                                    viewMask.setVisibility(View.GONE);
                                    cameraCaptureButton.setVisibility(View.GONE);
                                    ll_picture_parent.setVisibility(View.VISIBLE);
                                    rl_result_picture.setVisibility(View.VISIBLE);
                                } else {
                                    new File(outputPath).delete();
                                    bindCameraUseCases();
                                    Toast.makeText(CameraXActivity.this, R.string.error_image_save_failed,
                                            Toast.LENGTH_SHORT).show();
                                }
                            });
                        });
                    }

                    @Override
                    public void onError(@NonNull ImageCaptureException error) {
                        new File(rawPath).delete();
                        takingPicture = false;
                        if (!isFinishing() && !isDestroyed()) {
                            cameraCaptureButton.setEnabled(true);
                            bindCameraUseCases();
                            Toast.makeText(CameraXActivity.this, R.string.error_camera_unavailable,
                                    Toast.LENGTH_SHORT).show();
                        }
                        LogUtils.e(TAG, "拍照失败", error);
                    }
                });
    }

    /**
     * 初始化相机数据：反射设置预览比例、获取当前 Display ID、构建 CameraX 用例。
     * <p>需在 {@code viewFinder.post} 回调中执行，以确保 Display 已就绪。
     */
    private void initData() {
        viewFinder.setScaleType(PreviewView.ScaleType.FILL_CENTER);
        viewFinder.setImplementationMode(PreviewView.ImplementationMode.COMPATIBLE);
        viewFinder.addOnLayoutChangeListener((v, l, t, r, b, oldL, oldT, oldR, oldB) -> {
            int availableHeight = Math.max(1, v.getHeight() - ScreenUtils.dip2px(this, 200));
            int width = Math.max(1, Math.min(v.getWidth() - ScreenUtils.dip2px(this, 40),
                    Math.round(availableHeight * 1.6f)));
            ConstraintLayout.LayoutParams params = (ConstraintLayout.LayoutParams) viewMask.getLayoutParams();
            int height = Math.max(1, Math.round(width / 1.6f));
            if (params.width != width || params.height != height) {
                params.width = width;
                params.height = height;
                viewMask.setLayoutParams(params);
            }
            if (v.getWidth() != boundWidth || v.getHeight() != boundHeight) bindCameraUseCases();
        });
        viewFinder.post(this::setUpCamera);
        tipParams = (FrameLayout.LayoutParams) textTips.getLayoutParams();
        settingCameraType();
    }

    /**
     * 根据当前拍摄状态（{@code curIDCardCamera} 和 {@code mType}）切换扫描框图标和提示文字位置，
     * 逻辑与 {@link CameraActivity#settingCameraType()} 对称。
     */
    private void settingCameraType() {
        switch (mType) {
            case IDCardCameraSelect.TYPE_IDCARD_FRONT:
                ivCameraCrop.setImageResource(R.mipmap.idcard_lib_positive_bg_icon);
                textTips.setText(R.string.type_idcard_front_str);
                tipParams.leftMargin = ScreenUtils.dip2px(this, 32);
                break;
            case IDCardCameraSelect.TYPE_IDCARD_BACK:
                ivCameraCrop.setImageResource(R.mipmap.idcard_lib_reverse_bg_icon);
                tipParams.leftMargin = ScreenUtils.dip2px(this, 88);
                textTips.setText(R.string.type_idcard_back_str);
                break;
            case IDCardCameraSelect.TYPE_IDCARD_All:
                if (curIDCardCamera == 0 || curIDCardCamera == 2) {
                    ivCameraCrop.setImageResource(R.mipmap.idcard_lib_positive_bg_icon);
                    textTips.setText(R.string.type_idcard_front_str);
                    tipParams.leftMargin = ScreenUtils.dip2px(this, 32);
                } else if (curIDCardCamera == 1 || curIDCardCamera == 3) {
                    ivCameraCrop.setImageResource(R.mipmap.idcard_lib_reverse_bg_icon);
                    tipParams.leftMargin = ScreenUtils.dip2px(this, 88);
                    textTips.setText(R.string.type_idcard_back_str);
                }
                break;
            default:
                break;
        }
        //增加0.5秒过渡界面，解决个别手机首次申请权限导致预览界面启动慢的问题
//        new Handler().postDelayed(() -> runOnUiThread(() -> mCameraPreview.setVisibility(View.VISIBLE)), 500);
    }


    /**
     * 根据正式输出路径生成临时文件路径（在文件名末尾插入 {@code _temp}）。
     * <p>拍照时先写入临时路径，用户确认后再裁剪保存到最终路径，
     * 临时文件由 {@link me.blankm.idcardlib.utils.Tools#deletTempFile} 清理。
     *
     * @return 临时文件的绝对路径
     */
    public String getPictureTempPath() {
        File file = new File(Tools.getPicturePath(this));
        String pictureName = file.getName();
        String newName = null;
        if (pictureName.contains(".")) {
            int lastDotIndex = pictureName.lastIndexOf('.');
            newName = pictureName.substring(0, lastDotIndex) + "_temp" + pictureName.substring(lastDotIndex);
        }
        if (newName == null) {
            newName = pictureName;
        }
        return file.getParent() + File.separator + newName;
    }


    /**
     * 构建相机操作 UI（预留方法，暂无实现内容）。
     */
    private void updateCameraUi() {

    }

    /**
     * Initialize CameraX, and prepare to bind the camera use cases
     */
    private void setUpCamera() {
        ListenableFuture<ProcessCameraProvider> cameraProviderFuture = ProcessCameraProvider.getInstance(this);
        cameraProviderFuture.addListener(new Runnable() {
            @Override
            public void run() {
                if (isFinishing() || isDestroyed()) return;
                // CameraProvider
                try {
                    cameraProvider = cameraProviderFuture.get();
                } catch (ExecutionException e) {
                    LogUtils.e(TAG, "获取 CameraProvider 失败", e);
                } catch (InterruptedException e) {
                    LogUtils.e(TAG, "获取 CameraProvider 被中断", e);
                    Thread.currentThread().interrupt();
                }

                //取不到 provider 时后续 hasCamera / bindToLifecycle 必然 NPE，直接提示并退出
                if (cameraProvider == null) {
                    if (!isFinishing()) {
                        Toast.makeText(getApplicationContext(),
                                getString(R.string.picture_camera), Toast.LENGTH_SHORT).show();
                        finish();
                    }
                    return;
                }

                // Select lensFacing depending on the available cameras
                if (hasBackCamera()) {
                    lensFacing = CameraSelector.LENS_FACING_BACK;
                } else {
                    lensFacing = CameraSelector.LENS_FACING_FRONT;
                }

                // Build and bind the camera use cases
                bindCameraUseCases();
            }
        }, ContextCompat.getMainExecutor(this));
    }

    /**
     * Declare and bind preview, capture and analysis use cases
     * 声明和绑定预览，捕获和分析用例
     */
    private void bindCameraUseCases() {
        if (cameraProvider == null || takingPicture || reviewPath != null
                || isFinishing() || isDestroyed() || viewFinder.getViewPort() == null) return;
        boundWidth = viewFinder.getWidth();
        boundHeight = viewFinder.getHeight();
        // Bind capture and preview to the same viewport so their normalized coordinates agree.
        int screenAspectRatio = viewFinder.getWidth() * 1.0 / viewFinder.getHeight() > 1.5
                || viewFinder.getHeight() * 1.0 / viewFinder.getWidth() > 1.5
                ? androidx.camera.core.AspectRatio.RATIO_16_9 : androidx.camera.core.AspectRatio.RATIO_4_3;
        LogUtils.d(TAG, "Preview aspect ratio: " + screenAspectRatio);
        int rotation = viewFinder.getDisplay() == null ? Surface.ROTATION_0 : viewFinder.getDisplay().getRotation();
        if (cameraProvider == null) {
            LogUtils.w(TAG, "cameraProvider 为空，跳过用例绑定");
            return;
        }
        // Preview
        preview = new Preview.Builder()
                // We request aspect ratio but no resolution
                .setTargetAspectRatio(screenAspectRatio)
                // Set initial target rotation
                .setTargetRotation(rotation)
                .build();
        // ImageCapture
        imageCapture = new ImageCapture.Builder()
                .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
                // We request aspect ratio but no resolution to match preview config, but letting
                // CameraX optimize for whatever specific resolution best fits our use cases
                .setTargetAspectRatio(screenAspectRatio)
                // Set initial target rotation, we will have to call this again if rotation changes
                // during the lifecycle of this use case
                .setTargetRotation(rotation)
                .build();

        // Must unbind the use-cases before rebinding them
        if (camera != null) camera.getCameraInfo().getCameraState().removeObservers(this);
        cameraProvider.unbindAll();

        // ImageAnalysis 指定分辨率
        imageAnalyzer = new ImageAnalysis.Builder()
                // We request aspect ratio but no resolution
                .setTargetAspectRatio(screenAspectRatio)
                // Set initial target rotation, we will have to call this again if rotation changes
                // during the lifecycle of this use case
                .setTargetRotation(rotation)
                .build();

        // CameraSelector
        CameraSelector cameraSelector = new CameraSelector.Builder().requireLensFacing(lensFacing).build();


        try {
            // A variable number of use-cases can be passed here -
            // camera provides access to CameraControl & CameraInfo
//            camera = cameraProvider.bindToLifecycle(
//                    this, cameraSelector, preview, imageCapture, imageAnalyzer);

            UseCaseGroup group = new UseCaseGroup.Builder()
                    .setViewPort(viewFinder.getViewPort())
                    .addUseCase(preview).addUseCase(imageCapture).build();
            camera = cameraProvider.bindToLifecycle(this, cameraSelector, group);

            // Attach the viewfinder's surface provider to preview use case
            preview.setSurfaceProvider(viewFinder.getSurfaceProvider());
            observeCameraState(camera.getCameraInfo());
        } catch (Exception exc) {
            LogUtils.e(TAG, "相机用例绑定失败", exc);
        }

    }

    /**
     * 监控相机当前状态
     */
    private void observeCameraState(CameraInfo cameraInfo) {

        cameraInfo.getCameraState().observe(this, new Observer<CameraState>() {
            @Override
            public void onChanged(CameraState cameraState) {
                switch (cameraState.getType()) {
                    case PENDING_OPEN:
                        // Ask the user to close other camera apps
                        Toast.makeText(CameraXActivity.this,
                                "CameraState: Pending Open",
                                Toast.LENGTH_SHORT).show();
                        break;

                    case OPENING:
                        // Show the Camera UI
                        Toast.makeText(CameraXActivity.this,
                                "CameraState: Opening",
                                Toast.LENGTH_SHORT).show();

                        break;
                    case OPEN:
                        // Setup Camera resources and begin processing
                        Toast.makeText(CameraXActivity.this,
                                "CameraState: Open",
                                Toast.LENGTH_SHORT).show();

                        break;
                    case CLOSING:
                        // Close camera UI
                        Toast.makeText(CameraXActivity.this,
                                "CameraState: Closing",
                                Toast.LENGTH_SHORT).show();

                        break;
                    case CLOSED:
                        // Free camera resources
                        Toast.makeText(CameraXActivity.this,
                                "CameraState: Closed",
                                Toast.LENGTH_SHORT).show();

                        break;
                    default:
                        throw new IllegalStateException("Unexpected value: " + cameraState.getType());
                }

                if (cameraState.getError() != null) {
                    switch (cameraState.getError().getCode()) {
                        // Open errors
                        case CameraState.ERROR_STREAM_CONFIG: {
                            // Make sure to setup the use cases properly
                            Toast.makeText(CameraXActivity.this,
                                    "Stream config error",
                                    Toast.LENGTH_SHORT).show();
                        }
                        break;
                        // Opening errors
                        case CameraState.ERROR_CAMERA_IN_USE: {
                            // Close the camera or ask user to close another camera app that's using the
                            // camera
                            Toast.makeText(CameraXActivity.this,
                                    "Camera in use",
                                    Toast.LENGTH_SHORT).show();
                        }
                        break;
                        case CameraState.ERROR_MAX_CAMERAS_IN_USE: {
                            // Close another open camera in the app, or ask the user to close another
                            // camera app that's using the camera
                            Toast.makeText(CameraXActivity.this,
                                    "Max cameras in use",
                                    Toast.LENGTH_SHORT).show();
                        }
                        break;
                        case CameraState.ERROR_OTHER_RECOVERABLE_ERROR: {
                            Toast.makeText(CameraXActivity.this,
                                    "Other recoverable error",
                                    Toast.LENGTH_SHORT).show();
                        }
                        break;
                        // Closing errors
                        case CameraState.ERROR_CAMERA_DISABLED: {
                            // Ask the user to enable the device's cameras
                            Toast.makeText(CameraXActivity.this,
                                    "Camera disabled",
                                    Toast.LENGTH_SHORT).show();
                        }
                        break;
                        case CameraState.ERROR_CAMERA_FATAL_ERROR: {
                            // Ask the user to reboot the device to restore camera function
                            Toast.makeText(CameraXActivity.this,
                                    "Fatal error",
                                    Toast.LENGTH_SHORT).show();
                        }
                        break;
                        // Closed errors
                        case CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED: {
                            // Ask the user to disable the "Do Not Disturb" mode, then reopen the camera
                            Toast.makeText(CameraXActivity.this,
                                    "Do not disturb mode enabled",
                                    Toast.LENGTH_SHORT).show();
                        }
                        break;
                    }
                }


            }
        });
    }


    /**
     * Returns true if the device has an available back camera. False otherwise
     */
    /**
     * 检查设备是否有后置摄像头。
     *
     * @return 有后置摄像头返回 {@code true}；设备不支持或查询异常时返回 {@code false}
     */
    private boolean hasBackCamera() {
        try {
            return cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA);
        } catch (CameraInfoUnavailableException e) {
            LogUtils.w(TAG, "查询摄像头可用性失败: " + e);
        }
        return false;
    }

    /**
     * Returns true if the device has an available front camera. False otherwise
     */
    /**
     * 检查设备是否有前置摄像头。
     *
     * @return 有前置摄像头返回 {@code true}；设备不支持或查询异常时返回 {@code false}
     */
    private boolean hasFrontCamera() {
        try {
            return cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA);
        } catch (CameraInfoUnavailableException e) {
            LogUtils.w(TAG, "查询摄像头可用性失败: " + e);
        }
        return false;

    }


    @Override
    public void onConfigurationChanged(@NonNull android.content.res.Configuration configuration) {
        super.onConfigurationChanged(configuration);
        if (viewFinder != null) viewFinder.post(this::bindCameraUseCases);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (isEnterSetting) {
            isEnterSetting = false;
            if (PermissionChecker.checkSelfPermission(this, Manifest.permission.CAMERA)) {
                init();
            } else {
                showPermissionsDialog(getString(R.string.picture_camera));
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        //移除未执行的回调并停止后台线程，避免页面销毁后仍持有 Activity 引用
        mMainHandler.removeCallbacksAndMessages(null);
        mIoExecutor.shutdownNow();
        //关闭可能未关闭的进度对话框，避免窗口泄漏
        if (mProgressHelper != null) {
            mProgressHelper.dismiss();
        }
        if (reviewPath != null) new File(reviewPath).delete();
        //清理 Bitmap 复用池，释放内存
        BitmapPool.get().clear();
        //拒绝权限或预览尚未就绪时 cameraProvider 仍为 null，此处必须判空
        if (cameraProvider != null) {
            cameraProvider.unbindAll();
        }
    }

    /**
     * 处理请求权限的响应
     *
     * @param requestCode  请求码
     * @param permissions  权限数组
     * @param grantResults 请求权限结果数组
     */
    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode != PERMISSION_CODE_FIRST) return;
        boolean isPermissions = grantResults.length > 0;
        for (int i = 0; i < grantResults.length; i++) {
            if (grantResults[i] == PackageManager.PERMISSION_DENIED) {
                isPermissions = false;
                if (!ActivityCompat.shouldShowRequestPermissionRationale(this, permissions[i])) {
                    //用户选择了"不再询问"
                    if (isToast) {
                        Toast.makeText(this, getString(R.string.permission_open_str), Toast.LENGTH_SHORT).show();
                        isToast = false;
                    }
                }
            }
        }
        isToast = true;
        if (isPermissions) {
            LogUtils.d(TAG, "允许所有权限");
            init();
        } else {
            LogUtils.d(TAG, "有权限不允许");
            showPermissionsDialog(getString(R.string.permission_not_granted));
        }
    }


    /**
     * 弹出权限说明对话框，「去设置」跳转系统应用详情页，
     * 用户授权返回后通过 {@link #onResume} 重新检查权限。
     *
     * @param errorMsg 对话框正文，描述缺少的具体权限
     */
    private void showPermissionsDialog(String errorMsg) {
        if (isFinishing()) {
            return;
        }
        final IDCardDialog dialog = new IDCardDialog(this, R.layout.picture_wind_base_dialog);
        dialog.setCancelable(false);
        dialog.setCanceledOnTouchOutside(false);
        Button btn_cancel = dialog.findViewById(R.id.btn_cancel);
        Button btn_commit = dialog.findViewById(R.id.btn_commit);
        btn_commit.setText(getString(R.string.picture_go_setting));
        TextView tvTitle = dialog.findViewById(R.id.tvTitle);
        TextView tv_content = dialog.findViewById(R.id.tv_content);
        tvTitle.setText(getString(R.string.picture_prompt));
        tv_content.setText(errorMsg);
        btn_cancel.setOnClickListener(v -> {
            if (!isFinishing()) {
                dialog.dismiss();
                finish();
            }
        });
        btn_commit.setOnClickListener(v -> {
            if (!isFinishing()) {
                dialog.dismiss();
            }
            PermissionChecker.launchAppDetailsSettings(this);
            isEnterSetting = true;
        });
        dialog.show();
    }


}