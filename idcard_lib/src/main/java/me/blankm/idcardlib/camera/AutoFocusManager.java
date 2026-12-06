/*
 * Copyright (C) 2012 ZXing authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package me.blankm.idcardlib.camera;

import android.hardware.Camera;
import android.os.Handler;
import android.os.Looper;

import java.lang.ref.WeakReference;

import me.blankm.idcardlib.utils.LogUtils;

/** Periodic focus for cameras in AUTO or MACRO mode. Call stop before releasing the camera. */
public class AutoFocusManager implements Camera.AutoFocusCallback {
    private static final String TAG = AutoFocusManager.class.getSimpleName();
    private static final long AUTO_FOCUS_INTERVAL_MS = 2000L;

    private final Camera camera;
    private final boolean useAutoFocus;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable focusTask = new FocusTask(this);
    private boolean stopped;
    private boolean focusing;
    private boolean scheduled;

    public AutoFocusManager(Camera camera) {
        this.camera = camera;
        String mode = camera.getParameters().getFocusMode();
        useAutoFocus = Camera.Parameters.FOCUS_MODE_AUTO.equals(mode)
                || Camera.Parameters.FOCUS_MODE_MACRO.equals(mode);
        start();
    }

    @Override
    public synchronized void onAutoFocus(boolean success, Camera source) {
        focusing = false;
        if (!stopped) schedule(AUTO_FOCUS_INTERVAL_MS);
    }

    /** Start or resume focus; all focus requests execute on the main looper. */
    public synchronized void start() {
        stopped = false;
        if (!focusing) schedule(0);
    }

    private void schedule(long delay) {
        if (!useAutoFocus || stopped || scheduled) return;
        scheduled = handler.postDelayed(focusTask, delay);
    }

    private synchronized void focus() {
        scheduled = false;
        if (stopped || focusing || !useAutoFocus) return;
        try {
            focusing = true;
            camera.autoFocus(this);
        } catch (RuntimeException error) {
            focusing = false;
            LogUtils.w(TAG, "请求自动对焦失败: " + error);
            schedule(AUTO_FOCUS_INTERVAL_MS);
        }
    }

    /** Cancel queued focus requests; late callbacks cannot restart a stopped manager. */
    public synchronized void stop() {
        stopped = true;
        focusing = false;
        scheduled = false;
        handler.removeCallbacks(focusTask);
        if (useAutoFocus) {
            try {
                camera.cancelAutoFocus();
            } catch (RuntimeException error) {
                LogUtils.w(TAG, "取消对焦失败: " + error);
            }
        }
    }

    private static final class FocusTask implements Runnable {
        private final WeakReference<AutoFocusManager> manager;

        FocusTask(AutoFocusManager manager) {
            this.manager = new WeakReference<>(manager);
        }

        @Override public void run() {
            AutoFocusManager owner = manager.get();
            if (owner != null) owner.focus();
        }
    }
}
