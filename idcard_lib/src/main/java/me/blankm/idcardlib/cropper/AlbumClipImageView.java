package me.blankm.idcardlib.cropper;

import android.content.Context;
import android.content.res.TypedArray;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.PorterDuff;
import android.graphics.PorterDuffXfermode;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.util.AttributeSet;
import android.view.GestureDetector;
import android.view.GestureDetector.SimpleOnGestureListener;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

import androidx.appcompat.widget.AppCompatImageView;

import me.blankm.idcardlib.R;
import me.blankm.idcardlib.utils.CropGeometry;

/**
 * 相册选图的手动裁剪视图（缩放拖动 + 矩形裁剪框）。
 * <p>用户可以双指缩放、单指拖动图片，通过叠加的 {@link CropOverlayView} 调整裁剪区域。
 * 主要用于 {@link me.blankm.idcardlib.camera.CameraActivity} 的相册选图路径。
 */
public class AlbumClipImageView extends AppCompatImageView
        implements ScaleGestureDetector.OnScaleGestureListener, View.OnTouchListener {
    //画笔
    private final Paint mPaint;
    // 颜色
    private final int mMaskColor;
    //x 方向
    private int mAspectX;
    //y 方向
    private int mAspectY;
    //提示的文本
    private String mTipText;
    //裁剪的边距
    private int mClipPadding;
    //缩放最大、最小倍数
    private float mScaleMax = 4.0f;
    private float mScaleMin = 2.0f;

    /**
     * 初始化时的缩放比例
     */
    private float mInitScale = 1.0f;

    /**
     * 用于存放矩阵
     */
    private final float[] mMatrixValues = new float[9];

    /**
     * 缩放的手势检查
     */
    private ScaleGestureDetector mScaleGestureDetector = null;
    private final Matrix mScaleMatrix = new Matrix();

    /**
     * 用于双击
     */
    private GestureDetector mGestureDetector;
    private boolean isAutoScale;
    private AutoScaleRunnable autoScaleTask;

    private float mLastX;
    private float mLastY;

    private boolean isCanDrag;
    private int lastPointerCount;

    private Rect mClipBorder = new Rect();
    private int mMaxOutputWidth = 0;

    private boolean mDrawCircleFlag;
    private float mRoundCorner;

    /**
     * 单参数构造。
     */
    public AlbumClipImageView(Context context) {
        this(context, null);
    }

    public AlbumClipImageView(Context context, AttributeSet attrs) {
        super(context, attrs);
        setScaleType(ScaleType.MATRIX);
        mGestureDetector = new GestureDetector(context,
                new SimpleOnGestureListener() {
                    @Override
                    public boolean onDoubleTap(MotionEvent e) {
                        if (isAutoScale)
                            return true;

                        float x = e.getX();
                        float y = e.getY();
                        if (getScale() < mScaleMin) {
                            startAutoScale(mScaleMin, x, y);
                        } else {
                            startAutoScale(mInitScale, x, y);
                        }
                        isAutoScale = true;

                        return true;
                    }
                });
        mScaleGestureDetector = new ScaleGestureDetector(context, this);
        this.setOnTouchListener(this);

        mPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        mPaint.setColor(Color.WHITE);

        TypedArray ta = context.obtainStyledAttributes(attrs, R.styleable.AlbumClipImageView);
        mAspectX = ta.getInteger(R.styleable.AlbumClipImageView_civWidth, 1);
        mAspectY = ta.getInteger(R.styleable.AlbumClipImageView_civHeight, 1);
        mClipPadding = (int) ta.getDimension(R.styleable.AlbumClipImageView_civClipPadding, 0);
        mTipText = ta.getString(R.styleable.AlbumClipImageView_civTipText);
        mMaskColor = ta.getColor(R.styleable.AlbumClipImageView_civMaskColor, 0xB2000000);
        mDrawCircleFlag = ta.getBoolean(R.styleable.AlbumClipImageView_civClipCircle, false);
        mRoundCorner = ta.getDimension(R.styleable.AlbumClipImageView_civClipRoundCorner, 0);
        final int textSize = ta.getDimensionPixelSize(R.styleable.AlbumClipImageView_civTipTextSize, 24);
        mPaint.setTextSize(textSize);
        ta.recycle();
        mPaint.setDither(true);
    }

    private void startAutoScale(float scale, float x, float y) {
        cancelAutoScale();
        autoScaleTask = new AutoScaleRunnable(scale, x, y);
        postDelayed(autoScaleTask, 16);
    }

    private void cancelAutoScale() {
        if (autoScaleTask != null) removeCallbacks(autoScaleTask);
        autoScaleTask = null;
        isAutoScale = false;
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelAutoScale();
        super.onDetachedFromWindow();
    }

    /**
     * 自动缩放的任务
     */
    private class AutoScaleRunnable implements Runnable {
        static final float BIGGER = 1.07f;
        static final float SMALLER = 0.93f;
        private float mTargetScale;
        private float tmpScale;

        /**
         * 缩放的中心
         */
        private float x;
        private float y;

        /**
         * 传入目标缩放值，根据目标值与当前值，判断应该放大还是缩小
         *
         * @param targetScale
         */
        public AutoScaleRunnable(float targetScale, float x, float y) {
            this.mTargetScale = targetScale;
            this.x = x;
            this.y = y;
            if (getScale() < mTargetScale) {
                tmpScale = BIGGER;
            } else {
                tmpScale = SMALLER;
            }

        }

        @Override
        public void run() {
            if (autoScaleTask != this || getDrawable() == null) return;
            // 进行缩放
            mScaleMatrix.postScale(tmpScale, tmpScale, x, y);
            checkBorder();
            setImageMatrix(mScaleMatrix);

            final float currentScale = getScale();
            // 如果值在合法范围内，继续缩放
            if (((tmpScale > 1f) && (currentScale < mTargetScale))
                    || ((tmpScale < 1f) && (mTargetScale < currentScale))) {
                AlbumClipImageView.this.postDelayed(this, 16);
            } else {
                // 设置为目标的缩放比例
                final float deltaScale = mTargetScale / currentScale;
                mScaleMatrix.postScale(deltaScale, deltaScale, x, y);
                checkBorder();
                setImageMatrix(mScaleMatrix);
                autoScaleTask = null;
                isAutoScale = false;
            }

        }
    }

    @Override
    public boolean onScale(ScaleGestureDetector detector) {
        float scale = getScale();
        float scaleFactor = detector.getScaleFactor();

        if (getDrawable() == null)
            return true;

        /**
         * 缩放的范围控制
         */
        if ((scale < mScaleMax && scaleFactor > 1.0f)
                || (scale > mInitScale && scaleFactor < 1.0f)) {
            /**
             * 缩放阙值最小值判断
             */
            if (scaleFactor * scale < mInitScale) {
                scaleFactor = mInitScale / scale;
            }
            if (scaleFactor * scale > mScaleMax) {
                scaleFactor = mScaleMax / scale;
            }
            /**
             * 设置缩放比例
             */
            mScaleMatrix.postScale(scaleFactor, scaleFactor,
                    detector.getFocusX(), detector.getFocusY());
            checkBorder();
            setImageMatrix(mScaleMatrix);
        }
        return true;
    }

    /**
     * 根据当前图片的Matrix获得图片的范围
     *
     * @return
     */
    /**
     * 获取图片在当前缩放/平移变换下的可见区域矩形。
     */
    private RectF getMatrixRectF() {
        Matrix matrix = mScaleMatrix;
        RectF rect = new RectF();
        Drawable d = getDrawable();
        if (null != d) {
            rect.set(0, 0, d.getIntrinsicWidth(), d.getIntrinsicHeight());
            matrix.mapRect(rect);
        }
        return rect;
    }

    @Override
    public boolean onScaleBegin(ScaleGestureDetector detector) {
        return true;
    }

    @Override
    public void onScaleEnd(ScaleGestureDetector detector) {
    }

    @Override
    public boolean onTouch(View v, MotionEvent event) {
        if (mGestureDetector.onTouchEvent(event))
            return true;
        mScaleGestureDetector.onTouchEvent(event);

        float x = 0, y = 0;
        // 拿到触摸点的个数
        final int pointerCount = event.getPointerCount();

        // 得到多个触摸点的x与y均值
        for (int i = 0; i < pointerCount; i++) {
            x += event.getX(i);
            y += event.getY(i);
        }
        x /= pointerCount;
        y /= pointerCount;

        /**
         * 每当触摸点发生变化时，重置mLasX , mLastY
         */
        if (pointerCount != lastPointerCount) {
            isCanDrag = false;
            mLastX = x;
            mLastY = y;
        }

        lastPointerCount = pointerCount;
        switch (event.getAction()) {
            case MotionEvent.ACTION_MOVE:
                float dx = x - mLastX;
                float dy = y - mLastY;

                if (!isCanDrag) {
                    isCanDrag = isCanDrag(dx, dy);
                }
                if (isCanDrag) {
                    if (getDrawable() != null) {

                        RectF rectF = getMatrixRectF();
                        // 如果宽度小于屏幕宽度，则禁止左右移动
                        if (rectF.width() <= mClipBorder.width()) {
                            dx = 0;
                        }

                        // 如果高度小雨屏幕高度，则禁止上下移动
                        if (rectF.height() <= mClipBorder.height()) {
                            dy = 0;
                        }
                        mScaleMatrix.postTranslate(dx, dy);
                        checkBorder();
                        setImageMatrix(mScaleMatrix);
                    }
                }
                mLastX = x;
                mLastY = y;
                break;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                lastPointerCount = 0;
                //无障碍服务要求：设置了 OnTouchListener 必须在适当时机调用 performClick
                performClick();
                break;
        }

        return true;
    }

    @Override
    public boolean performClick() {
        //无障碍框架通过此方法触发点击，即使这里没有实际点击逻辑也必须实现
        super.performClick();
        return true;
    }

    /**
     * 获得当前的缩放比例
     *
     * @return
     */
    public final float getScale() {
        mScaleMatrix.getValues(mMatrixValues);
        return mMatrixValues[Matrix.MSCALE_X];
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        super.onLayout(changed, left, top, right, bottom);
        int previousLeft = mClipBorder.left;
        int previousTop = mClipBorder.top;
        int previousRight = mClipBorder.right;
        int previousBottom = mClipBorder.bottom;
        updateBorder();
        if (previousLeft != mClipBorder.left || previousTop != mClipBorder.top
                || previousRight != mClipBorder.right || previousBottom != mClipBorder.bottom) {
            resetImageMatrix();
        }
    }

    /**
     * 更新裁剪边界，防止图片拖动超出裁剪框范围（自动回弹）。
     */
    private void updateBorder() {
        int[] bounds = CropGeometry.fitAspect(getWidth(), getHeight(), mClipPadding,
                mDrawCircleFlag ? 1 : mAspectX, mDrawCircleFlag ? 1 : mAspectY);
        if (bounds == null) mClipBorder.setEmpty();
        else mClipBorder.set(bounds[0], bounds[1], bounds[0] + bounds[2], bounds[1] + bounds[3]);
    }

    /**
     * 设置裁剪框的宽高比。
     */
    public void setAspect(int aspectX, int aspectY) {
        if (aspectX <= 0 || aspectY <= 0) throw new IllegalArgumentException("Aspect must be positive");
        mAspectX = aspectX;
        mAspectY = aspectY;
        updateBorder();
        resetImageMatrix();
        invalidate();
    }

    /**
     * 设置裁剪界面顶部的提示文字。
     */
    public void setTip(String tip) {
        mTipText = tip;
    }

    @Override
    /**
     * 设置待裁剪图片（Drawable）。
     */
    public void setImageDrawable(Drawable drawable) {
        super.setImageDrawable(drawable);
        postResetImageMatrix();
    }

    @Override
    /**
     * 设置待裁剪图片（资源 ID）。
     */
    public void setImageResource(int resId) {
        super.setImageResource(resId);
        postResetImageMatrix();
    }

    @Override
    /**
     * 设置待裁剪图片（URI）。
     */
    public void setImageURI(Uri uri) {
        super.setImageURI(uri);
        postResetImageMatrix();
    }

    /**
     * 这里没有使用post方式,因为图片会有明显的从初始位置移动到需要缩放的位置
     */
    /**
     * 在下一帧重置图片变换矩阵，使图片居中并缩放到裁剪框尺寸。
     */
    private void postResetImageMatrix() {
        if (getWidth() != 0) {
            resetImageMatrix();
        } else {
            post(new Runnable() {
                @Override
                public void run() {
                    resetImageMatrix();
                }
            });
        }
    }

    /**
     * 垂直方向与View的边矩
     */
    public void resetImageMatrix() {
        cancelAutoScale();
        lastPointerCount = 0;
        isCanDrag = false;
        updateBorder();
        final Drawable d = getDrawable();
        if (d == null) {
            return;
        }

        final int dWidth = d.getIntrinsicWidth();
        final int dHeight = d.getIntrinsicHeight();

        if (dWidth <= 0 || dHeight <= 0 || mClipBorder.isEmpty()) return;
        final int cWidth = mClipBorder.width();
        final int cHeight = mClipBorder.height();

        final int vWidth = getWidth();
        final int vHeight = getHeight();

        final float scale;
        final float dx;
        final float dy;

        if ((long) dWidth * cHeight > (long) cWidth * dHeight) {
            scale = cHeight / (float) dHeight;
        } else {
            scale = cWidth / (float) dWidth;
        }

        dx = (vWidth - dWidth * scale) * 0.5f;
        dy = (vHeight - dHeight * scale) * 0.5f;

        mScaleMatrix.setScale(scale, scale);
        mScaleMatrix.postTranslate((int) (dx + 0.5f), (int) (dy + 0.5f));

        setImageMatrix(mScaleMatrix);

        mInitScale = scale;
        mScaleMin = mInitScale * 2;
        mScaleMax = mInitScale * 4;
    }

    /**
     * 剪切图片
     *
     * @return 返回剪切后的bitmap对象
     */
    public Bitmap clip() {
        ClipSnapshot snapshot = snapshotClip();
        return snapshot == null ? null : snapshot.clip();
    }

    /** Capture view state on the UI thread; crop the immutable snapshot on a worker. */
    public ClipSnapshot snapshotClip() {
        Drawable drawable = getDrawable();
        if (!(drawable instanceof BitmapDrawable) || mClipBorder.isEmpty()) return null;
        Bitmap bitmap = ((BitmapDrawable) drawable).getBitmap();
        if (bitmap == null || bitmap.isRecycled() || drawable.getIntrinsicWidth() <= 0
                || drawable.getIntrinsicHeight() <= 0) return null;
        Matrix inverse = new Matrix();
        if (!mScaleMatrix.invert(inverse)) return null;
        RectF selection = new RectF(mClipBorder);
        inverse.mapRect(selection);
        int[] bounds = CropGeometry.toPixels(selection.left / drawable.getIntrinsicWidth(),
                selection.top / drawable.getIntrinsicHeight(),
                selection.right / drawable.getIntrinsicWidth(),
                selection.bottom / drawable.getIntrinsicHeight(), bitmap.getWidth(), bitmap.getHeight());
        return bounds == null ? null : new ClipSnapshot(bitmap, bounds, mMaxOutputWidth);
    }

    public static final class ClipSnapshot {
        private final Bitmap bitmap;
        private final int[] bounds;
        private final int maxOutputWidth;

        private ClipSnapshot(Bitmap bitmap, int[] bounds, int maxOutputWidth) {
            this.bitmap = bitmap;
            this.bounds = bounds;
            this.maxOutputWidth = maxOutputWidth;
        }

        public Bitmap clip() {
            if (bitmap.isRecycled()) return null;
            Matrix output = null;
            if (maxOutputWidth > 0 && bounds[2] > maxOutputWidth) {
                float scale = maxOutputWidth / (float) bounds[2];
                output = new Matrix();
                output.setScale(scale, scale);
            }
            // Always return an independent bitmap: callers may recycle their result.
            Bitmap cropped = Bitmap.createBitmap(bitmap, bounds[0], bounds[1], bounds[2], bounds[3], output, false);
            return cropped == bitmap ? bitmap.copy(Bitmap.Config.ARGB_8888, false) : cropped;
        }
    }

    /**
     * 边界检查
     */
    private void checkBorder() {
        RectF rect = getMatrixRectF();
        float deltaX = 0;
        float deltaY = 0;

        // 如果宽或高大于屏幕，则控制范围
        if (rect.width() >= mClipBorder.width()) {
            if (rect.left > mClipBorder.left) {
                deltaX = -rect.left + mClipBorder.left;
            }

            if (rect.right < mClipBorder.right) {
                deltaX = mClipBorder.right - rect.right;
            }
        }

        if (rect.height() >= mClipBorder.height()) {
            if (rect.top > mClipBorder.top) {
                deltaY = -rect.top + mClipBorder.top;
            }

            if (rect.bottom < mClipBorder.bottom) {
                deltaY = mClipBorder.bottom - rect.bottom;
            }
        }

        mScaleMatrix.postTranslate(deltaX, deltaY);
    }

    /**
     * 是否是拖动行为
     *
     * @param dx
     * @param dy
     * @return
     */
    private boolean isCanDrag(float dx, float dy) {
        return Math.sqrt((dx * dx) + (dy * dy)) >= 0;
    }

    public Rect getClipBorder() {
        return mClipBorder;
    }

    public void setMaxOutputWidth(int maxOutputWidth) {
        mMaxOutputWidth = maxOutputWidth;
    }

    public float[] getClipMatrixValues() {
        final float[] matrixValues = new float[9];
        mScaleMatrix.getValues(matrixValues);
        return matrixValues;
    }


    /**
     * 参考showtipsview的做法
     */
    public void drawRectangleOrCircle(Canvas canvas) {
        Bitmap bitmap = Bitmap.createBitmap(canvas.getWidth(), canvas.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas temp = new Canvas(bitmap);
        Paint transparentPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        PorterDuffXfermode porterDuffXfermode = new PorterDuffXfermode(PorterDuff.Mode.CLEAR);
        transparentPaint.setColor(Color.TRANSPARENT);
        temp.drawRect(0, 0, temp.getWidth(), temp.getHeight(), mPaint);
        transparentPaint.setXfermode(porterDuffXfermode);
        if (mDrawCircleFlag) { // 画圆
            float cx = mClipBorder.left + mClipBorder.width() / 2f;
            float cy = mClipBorder.top + mClipBorder.height() / 2f;
            float radius = mClipBorder.height() / 2f;
            temp.drawCircle(cx, cy, radius, transparentPaint);
        } else { // 画矩形(可以设置矩形的圆角)
            RectF rectF = new RectF(mClipBorder.left, mClipBorder.top, mClipBorder.right, mClipBorder.bottom);
            temp.drawRoundRect(rectF, mRoundCorner, mRoundCorner, transparentPaint);
        }
        canvas.drawBitmap(bitmap, 0, 0, null);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        final int width = getWidth();
        final int height = getHeight();

        mPaint.setColor(mMaskColor);
        mPaint.setStyle(Paint.Style.FILL);
//        canvas.drawRect(0, 0, width, mClipBorder.top, mPaint);
//        canvas.drawRect(0, mClipBorder.bottom, width, height, mPaint);
//        canvas.drawRect(0, mClipBorder.top, mClipBorder.left, mClipBorder.bottom, mPaint);
//        canvas.drawRect(mClipBorder.right, mClipBorder.top, width, mClipBorder.bottom, mPaint);

//        mPaint.setColor(Color.WHITE);
        mPaint.setStrokeWidth(1);
        drawRectangleOrCircle(canvas);
//        mPaint.setStyle(Paint.Style.STROKE);
//
//        canvas.drawRect(mClipBorder.left, mClipBorder.top, mClipBorder.right, mClipBorder.bottom, mPaint);

        if (mTipText != null) {
            final float textWidth = mPaint.measureText(mTipText);
            final float startX = (width - textWidth) / 2;
            final Paint.FontMetrics fm = mPaint.getFontMetrics();
            final float startY = mClipBorder.bottom + mClipBorder.top / 2 - (fm.descent - fm.ascent) / 2;
            mPaint.setStyle(Paint.Style.FILL);
            canvas.drawText(mTipText, startX, startY, mPaint);
        }
    }
}