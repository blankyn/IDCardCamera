package me.blankm.idcardlib.camera;

import android.content.Context;
import android.hardware.Camera;
import android.util.AttributeSet;
import me.blankm.idcardlib.utils.LogUtils;
import android.view.SurfaceHolder;


import java.util.List;

/**
 * 传统 Camera API 的预览控件（{@link android.hardware.Camera}）。
 * <p>继承自 {@link ResizeAbleSurfaceView}，自动调整预览尺寸以匹配相机输出。
 * 内置传感器监听（{@link SensorControler}），在设备倾斜稳定时自动触发对焦。
 *
 * <p>生命周期需外部管理：{@link #onStart} 注册传感器和 Surface 回调，
 * {@link #onStop} 反注册传感器，{@link SurfaceHolder.Callback#surfaceDestroyed} 释放相机资源。
 */
public class CameraPreview extends ResizeAbleSurfaceView implements SurfaceHolder.Callback {

    private static String TAG = CameraPreview.class.getName();

    private Camera camera;
    private AutoFocusManager mAutoFocusManager;
    private SensorControler mSensorControler;
    private Context mContext;
    private SurfaceHolder mSurfaceHolder;

    /**
     * 单参数构造。
     */
    public CameraPreview(Context context) {
        super(context);
        init(context);
    }

    /**
     * 双参数构造，从布局 XML 实例化时调用。
     */
    public CameraPreview(Context context, AttributeSet attrs) {
        super(context, attrs);
        init(context);
    }

    public CameraPreview(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        init(context);
    }

    //minSdk 21 已满足该构造器要求，无需 @TargetApi
    public CameraPreview(Context context, AttributeSet attrs, int defStyleAttr, int defStyleRes) {
        super(context, attrs, defStyleAttr, defStyleRes);
        init(context);
    }

    /**
     * 初始化 Surface 和传感器监听。
     * <p>设置 {@link SurfaceHolder.SURFACE_TYPE_PUSH_BUFFERS}（已废弃但仍需声明兼容旧设备）。
     */
    private void init(Context context) {
        mContext = context;
        mSurfaceHolder = getHolder();
        mSurfaceHolder.addCallback(this);
        mSurfaceHolder.setKeepScreenOn(true);
        mSurfaceHolder.setType(SurfaceHolder.SURFACE_TYPE_PUSH_BUFFERS);
        mSensorControler = SensorControler.getInstance(context.getApplicationContext());
    }

    /**
     * Surface 创建时打开后置摄像头并启动预览。
     * <p>选择与 View 尺寸最接近的预览分辨率，竖屏时旋转 90 度。
     * 启动失败时会重试一次降级配置（无最优预览尺寸）。
     */
    private int previewRotation;
    private int captureRotation;
    private boolean frontCamera;

    public int getCaptureRotation() { return captureRotation; }
    public boolean isFrontCamera() { return frontCamera; }

    public int getPreviewRotation() { return previewRotation; }
    public Camera getActiveCamera() { return camera; }

    public void surfaceCreated(SurfaceHolder holder) {
        if (camera != null) return;
        camera = CameraUtils.openCamera();
        if (camera == null) return;
        try {
            camera.setPreviewDisplay(holder);
            updateRotation();
            startPreview();
        } catch (Exception e) {
            LogUtils.e(TAG, "相机预览初始化失败", e);
            release();
        }
    }

    public void updateRotation() {
        if (camera == null || getDisplay() == null || !isEnabled()) return;
        try {
            int degrees = getDisplay().getRotation() * 90;
            Camera.CameraInfo info = new Camera.CameraInfo();
            Camera.getCameraInfo(CameraUtils.getCameraId(), info);
            frontCamera = info.facing == Camera.CameraInfo.CAMERA_FACING_FRONT;
            captureRotation = frontCamera ? (info.orientation + degrees) % 360
                    : (info.orientation - degrees + 360) % 360;
            previewRotation = frontCamera
                    ? (360 - (info.orientation + degrees) % 360) % 360
                    : (info.orientation - degrees + 360) % 360;
            camera.stopPreview();
            camera.setDisplayOrientation(previewRotation);
            Camera.Parameters parameters = camera.getParameters();
            Camera.Size size = parameters.getPreviewSize();
            if (previewRotation == 90 || previewRotation == 270) resize(size.height, size.width);
            else resize(size.width, size.height);
            // The preview frame is rotated explicitly by the capture path.
            parameters.setRotation(previewRotation);
            camera.setParameters(parameters);
            camera.startPreview();
        } catch (RuntimeException e) {
            LogUtils.w(TAG, "更新相机方向失败: " + e);
        }
    }

    /**
     * 获取最佳预览大小
     *
     * @param sizes 所有支持的预览大小
     * @param w     SurfaceView宽
     * @param h     SurfaceView高
     * @return
     */
    private Camera.Size getOptimalPreviewSize(List<Camera.Size> sizes, int w, int h) {
        final double ASPECT_TOLERANCE = 0.1;
        double targetRatio = (double) w / h;
        if (sizes == null)
            return null;

        Camera.Size optimalSize = null;
        double minDiff = Double.MAX_VALUE;

        int targetHeight = h;

        // Try to find an size match aspect ratio and size
        for (Camera.Size size : sizes) {
            double ratio = (double) size.width / size.height;
            if (Math.abs(ratio - targetRatio) > ASPECT_TOLERANCE)
                continue;
            if (Math.abs(size.height - targetHeight) < minDiff) {
                optimalSize = size;
                minDiff = Math.abs(size.height - targetHeight);
            }
        }

        // Cannot find the one match the aspect ratio, ignore the requirement
        if (optimalSize == null) {
            minDiff = Double.MAX_VALUE;
            for (Camera.Size size : sizes) {
                if (Math.abs(size.height - targetHeight) < minDiff) {
                    optimalSize = size;
                    minDiff = Math.abs(size.height - targetHeight);
                }
            }
        }
        return optimalSize;



    }

    /**
     * Surface 尺寸变化时的回调。
     * <p>大屏设备可能忽略方向锁定，需要同步更新预览方向。
     */
    public void surfaceChanged(SurfaceHolder holder, int format, int w, int h) {
        updateRotation();
    }

    /**
     * Surface 销毁时释放相机资源。
     */
    public void surfaceDestroyed(SurfaceHolder holder) {
        //回收释放资源
        release();
    }

    /**
     * 释放资源
     */
    private void release() {
        if (camera != null) {
            try {
                camera.setPreviewCallback(null);
                camera.stopPreview();
                camera.release();
            } catch (RuntimeException e) {
                LogUtils.w(TAG, "释放相机失败: " + e);
            }
            camera = null;
            if (mAutoFocusManager != null) {
                mAutoFocusManager.stop();
                mAutoFocusManager = null;
            }
        }
    }

    /**
     * 对焦，在CameraActivity中触摸对焦或者自动对焦
     */
    public void focus() {
        if (camera != null) {
            try {
                camera.autoFocus(null);
            } catch (Exception e) {
                LogUtils.w(TAG, "对焦失败: " + e);
            }
        }
    }

    /**
     * 开关闪光灯
     *
     * @return 闪光灯是否开启
     */
    public boolean switchFlashLight() {
        if (camera != null) {
            Camera.Parameters parameters = camera.getParameters();
            if (parameters.getFlashMode().equals(Camera.Parameters.FLASH_MODE_OFF)) {
                parameters.setFlashMode(Camera.Parameters.FLASH_MODE_TORCH);
                camera.setParameters(parameters);
                return true;
            } else {
                parameters.setFlashMode(Camera.Parameters.FLASH_MODE_OFF);
                camera.setParameters(parameters);
                return false;
            }
        }
        return false;
    }

    /**
     * 拍摄照片
     *
     * @param pictureCallback 在pictureCallback处理拍照回调
     */
    public void takePhoto(Camera.PictureCallback pictureCallback) {
        if (camera != null) {
            try {
                camera.takePicture(null, null, pictureCallback);
            } catch (Exception e) {
                LogUtils.w(TAG, "拍照失败: " + e);
            }
        }
    }

    /**
     * 启动相机预览（外部调用，例如重新拍摄时恢复预览）。
     */
    public void startPreview() {
        // Apply any orientation change deferred while waiting for a captured frame.
        updateRotation();
    }

    /**
     * Activity 进入前台时调用，注册 Surface 回调和传感器监听。
     * <p>传感器检测到设备倾斜稳定时自动触发 {@link #focus()}。
     */
    public void onStart() {
        addCallback();
        if (camera == null && getVisibility() == VISIBLE && mSurfaceHolder.getSurface().isValid()) {
            surfaceCreated(mSurfaceHolder);
        }
        if (mSensorControler != null) {
            mSensorControler.onStart();
            mSensorControler.setCameraFocusListener(new SensorControler.CameraFocusListener() {
                @Override
                public void onFocus() {
                    focus();
                }
            });
        }
    }

    /**
     * Activity 退到后台时调用，反注册传感器监听以节省电量。
     */
    public void onStop() {
        release();
        // A pending one-shot callback is cancelled when the camera is released.
        setEnabled(true);
        if (mSensorControler != null) {
            mSensorControler.onStop();
        }
    }

    /**
     * 重新注册 Surface 回调。
     * <p>外部调用场景：刷新重拍时需要重新启动预览，通过此方法触发 {@link #surfaceCreated}。
     */
    public void addCallback() {
        if (mSurfaceHolder != null) {
            mSurfaceHolder.addCallback(this);
        }
    }
}
