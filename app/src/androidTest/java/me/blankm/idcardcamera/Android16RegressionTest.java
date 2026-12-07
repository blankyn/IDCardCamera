package me.blankm.idcardcamera;

import android.Manifest;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.net.Uri;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.MediaStore;

import androidx.test.filters.SdkSuppress;
import androidx.test.core.app.ActivityScenario;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.uiautomator.By;
import androidx.test.uiautomator.BySelector;
import androidx.test.uiautomator.UiDevice;
import androidx.test.uiautomator.UiObject2;
import androidx.test.uiautomator.Until;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TestName;
import org.junit.runner.RunWith;

import java.io.File;
import java.io.FileInputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import me.blankm.idcardlib.camera.IDCardCameraSelect;

import static org.junit.Assert.*;

/** Run on an API 36 AVD or an explicitly enabled, isolated physical-device test build. */
@SdkSuppress(minSdkVersion = 29)
@RunWith(AndroidJUnit4.class)
public class Android16RegressionTest {
    private static final String APP = BuildConfig.APPLICATION_ID;
    private static final String LIB = "me.blankm.idcardlib";
    private static final long TIMEOUT = 15000;
    @Rule public final TestName name = new TestName();
    private UiDevice device;
    private Context context;
    private ActivityScenario<MainActivity> scenario;
    private int screenshotIndex;
    private boolean physicalDevice;
    private final List<Uri> media = new ArrayList<>();

    @Before public void setup() throws Exception {
        context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation());
        physicalDevice = "true".equals(InstrumentationRegistry.getArguments().getString("physicalDevice"));
        if (physicalDevice) {
            assertEquals("Physical tests require the isolated app variant", "me.blankm.idcardcamera.devicetest", APP);
        } else {
            assertEquals("Emulator regression requires Android 16", 36, android.os.Build.VERSION.SDK_INT);
        }
        device.setOrientationNatural();
        if (!name.getMethodName().contains("Permission")) {
            shell("pm grant " + APP + " android.permission.CAMERA");
        } else {
            assertEquals("Camera permission must be denied before the settings-return test", PackageManager.PERMISSION_DENIED,
                    context.checkSelfPermission(Manifest.permission.CAMERA));
        }
        scenario = ActivityScenario.launch(MainActivity.class);
        step("main");
    }

    @After public void cleanup() throws Exception {
        step("final");
        if (scenario != null) scenario.close();
        device.setOrientationNatural();
        device.unfreezeRotation();
        for (Uri uri : media) context.getContentResolver().delete(uri, null, null);
    }

    @Test public void legacyPermissionSettings() throws Exception { permissionSettings(false); }
    @Test public void cameraXPermissionSettings() throws Exception { permissionSettings(true); }
    @Test public void legacyContinuousBothSides() throws Exception { continuous(false); }
    @Test public void cameraXContinuousBothSides() throws Exception { continuous(true); }
    @Test public void legacyRotationAndBackground() throws Exception { rotationAndBackground(false); }
    @Test public void cameraXRotationAndBackground() throws Exception { rotationAndBackground(true); }

    @Test public void albumCropRotationAndBackground() throws Exception {
        insertFixture("front");
        open(false, IDCardCameraSelect.TYPE_IDCARD_FRONT);
        chooseAlbum();
        device.setOrientationLeft();
        SystemClock.sleep(700);
        backgroundAndReturn();
        step("album_landscape");
        click(lib("iv_camera_result_ok"));
        assertResults(1);
    }

    @Test public void albumContinuousBothSides() throws Exception {
        insertFixture("front");
        open(false, IDCardCameraSelect.TYPE_IDCARD_All);
        chooseAlbum();
        click(lib("iv_camera_result_ok"));
        waitFor(lib("iv_camera_album"));
        insertFixture("back");
        chooseAlbum();
        click(lib("iv_camera_result_ok"));
        assertResults(2);
    }

    @Test public void resultSurvivesHostRotationAndBackground() throws Exception {
        open(false, IDCardCameraSelect.TYPE_IDCARD_FRONT);
        capture(false);
        confirm(false);
        assertResults(1);
        device.setOrientationLeft();
        SystemClock.sleep(700);
        backgroundAndReturn();
        assertResults(1);
        device.setOrientationNatural();
        SystemClock.sleep(700);
        assertResults(1);
    }

    private void permissionSettings(boolean cameraX) throws Exception {
        open(cameraX, IDCardCameraSelect.TYPE_IDCARD_FRONT);
        if (physicalDevice) {
            UiObject2 deny = device.wait(Until.findObject(By.res(Pattern.compile(".*:id/permission_deny(_and_dont_ask_again)?_button"))), 2500);
            if (deny != null) deny.click();
            else waitFor(lib("btn_commit")); // A settings-level denial can suppress the system prompt.
        } else {
            click(By.res(Pattern.compile(".*:id/permission_deny_button")));
        }
        step("permission_denied");
        click(lib("btn_commit"));
        assertPhysicalPermissionOwner();
        BySelector allowWhileUsing = By.text(Pattern.compile("Allow only while using the app|仅.*使用.*允许|使用时允许"));
        // ColorOS may restore the previously opened camera permission page directly.
        if (!(physicalDevice && device.hasObject(allowWhileUsing)
                && device.getCurrentPackageName().contains("permissioncontroller"))) {
            click(By.text(Pattern.compile("Permissions|权限|应用权限|权限管理")));
            assertPhysicalPermissionOwner();
            click(By.text(Pattern.compile("Camera|相机|摄像头")));
            assertPhysicalPermissionOwner();
        }
        click(allowWhileUsing);
        step("settings_granted");
        for (int i = 0; i < 5; i++) {
            device.pressBack();
            if (device.wait(Until.hasObject(cameraX ? lib("camera_capture_button") : lib("iv_camera_take")), 1500)) break;
        }
        waitFor(cameraX ? lib("camera_capture_button") : lib("iv_camera_take"));
        assertEquals(PackageManager.PERMISSION_GRANTED, context.checkSelfPermission(Manifest.permission.CAMERA));
        capture(cameraX);
        confirm(cameraX);
        assertResults(1);
    }

    private void assertPhysicalPermissionOwner() {
        if (!physicalDevice) return;
        java.util.Set<String> allowed = new java.util.HashSet<>(java.util.Arrays.asList(
                "com.android.settings", "com.android.permissioncontroller",
                "com.google.android.permissioncontroller", "com.oplus.securitypermission"));
        long deadline = SystemClock.uptimeMillis() + TIMEOUT;
        while (!allowed.contains(device.getCurrentPackageName()) && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(100);
        }
        assertTrue("Permission UI must belong to system settings", allowed.contains(device.getCurrentPackageName()));
        waitFor(By.text(context.getString(R.string.app_name)));
    }

    private void continuous(boolean cameraX) throws Exception {
        open(cameraX, IDCardCameraSelect.TYPE_IDCARD_All);
        capture(cameraX);
        confirm(cameraX);
        waitFor(cameraX ? lib("camera_capture_button") : lib("iv_camera_take"));
        step("second_side");
        capture(cameraX);
        confirm(cameraX);
        assertResults(2);
    }

    private void rotationAndBackground(boolean cameraX) throws Exception {
        open(cameraX, IDCardCameraSelect.TYPE_IDCARD_All);
        waitFor(cameraX ? lib("camera_capture_button") : lib("iv_camera_take"));
        device.setOrientationLeft();
        SystemClock.sleep(800);
        backgroundAndReturn();
        step("landscape_preview");
        capture(cameraX);
        device.setOrientationNatural();
        SystemClock.sleep(600);
        backgroundAndReturn();
        step("portrait_review");
        confirm(cameraX);
        capture(cameraX);
        confirm(cameraX);
        assertResults(2);
    }

    private void open(boolean cameraX, int type) {
        scenario.onActivity(activity -> {
            IDCardCameraSelect select = IDCardCameraSelect.create(activity);
            if (cameraX) select.takePhoto(type); else select.openCamera(type);
        });
    }

    private void capture(boolean cameraX) throws Exception {
        // The virtual-scene camera needs several frames before its first capture.
        waitFor(cameraX ? lib("camera_capture_button") : lib("iv_camera_take"));
        SystemClock.sleep(1200);
        click(cameraX ? lib("camera_capture_button") : lib("iv_camera_take"));
        waitFor(cameraX ? lib("img_picture_save") : lib("iv_camera_result_ok"));
        step("captured");
    }

    private void confirm(boolean cameraX) throws Exception {
        click(cameraX ? lib("img_picture_save") : lib("iv_camera_result_ok"));
    }

    private void backgroundAndReturn() throws Exception {
        device.pressHome();
        SystemClock.sleep(700);
        // Bring the existing task forward, preserving the top camera/review activity.
        shell("am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n " + APP + "/me.blankm.idcardcamera.MainActivity");
        SystemClock.sleep(700);
    }

    private void chooseAlbum() throws Exception {
        click(lib("iv_camera_album"));
        step("picker");
        if (physicalDevice) {
            // Restrict selection to fixtures created by this test, never a personal photo.
            click(By.text(Pattern.compile("Albums|相册|相簿|影集")));
            if (!device.hasObject(By.text("IDCardRegressionDeviceTest"))) {
                androidx.test.uiautomator.UiScrollable albums = new androidx.test.uiautomator.UiScrollable(
                        new androidx.test.uiautomator.UiSelector().resourceIdMatches(".*:id/picker_tab_recyclerview").scrollable(true));
                albums.setMaxSearchSwipes(12);
                assertTrue("Test album must be reachable", albums.scrollIntoView(
                        new androidx.test.uiautomator.UiSelector().text("IDCardRegressionDeviceTest")));
            }
            click(By.text("IDCardRegressionDeviceTest"));
        }
        BySelector thumbnails = By.res(Pattern.compile(".*:id/(icon_thumbnail|thumbnail|image_thumbnail)"));
        UiObject2 item = device.wait(Until.findObject(thumbnails), TIMEOUT);
        assertNotNull("Photo picker must show inserted fixture", item);
        item.click();
        // Some system pickers require an explicit Add confirmation.
        UiObject2 add = device.wait(Until.findObject(By.text(Pattern.compile("Add.*"))), 1000);
        if (add != null) add.click();
        waitFor(lib("album_clip_iv"));
        step("album_crop");
    }

    private void assertResults(int count) throws Exception {
        UiObject2 result = waitFor(By.res(APP, "show_path_tv"));
        long deadline = SystemClock.uptimeMillis() + TIMEOUT;
        while ((result.getText() == null || !result.getText().contains("1、")) && SystemClock.uptimeMillis() < deadline) {
            SystemClock.sleep(100);
            result = waitFor(By.res(APP, "show_path_tv"));
        }
        String text = result.getText();
        assertNotNull("Result paths must be returned", text);
        Matcher matcher = Pattern.compile("[12]、([^\\n]+)").matcher(text);
        List<String> paths = new ArrayList<>();
        while (matcher.find()) paths.add(matcher.group(1));
        assertEquals("Expected number of result images: " + text, count, paths.size());
        assertEquals("Paths must be distinct", count, new java.util.HashSet<>(paths).size());
        for (int index = 0; index < paths.size(); index++) {
            String path = paths.get(index);
            File file = new File(path);
            assertTrue("Saved image must exist: " + path, file.isFile() && file.length() > 0);
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, bounds);
            assertTrue("Image must decode with useful dimensions", bounds.outWidth >= 32 && bounds.outHeight >= 32);
            if (name.getMethodName().startsWith("album")) {
                assertEquals("Album crop keeps the configured 8:5 frame", 1.6,
                        bounds.outWidth / (double) bounds.outHeight, .03);
            }
            if (name.getMethodName().startsWith("album")) {
                BitmapFactory.Options sample = new BitmapFactory.Options();
                sample.inSampleSize = 8;
                Bitmap picture = BitmapFactory.decodeFile(path, sample);
                assertNotNull(picture);
                int color = picture.getPixel((int) (picture.getWidth() * .95), (int) (picture.getHeight() * .9));
                picture.recycle();
                boolean back = index == 1;
                assertTrue("Album content and order must match the selected side", back
                        ? Color.red(color) - Color.blue(color) > 20
                        : Color.blue(color) - Color.red(color) > 15);
            }
            Bundle evidence = new Bundle();
            evidence.putString("stream", "image=" + path + " size=" + bounds.outWidth + "x" + bounds.outHeight + " bytes=" + file.length() + "\n");
            InstrumentationRegistry.getInstrumentation().sendStatus(0, evidence);
        }
        step("returned_" + count + "_images");
    }

    private void insertFixture(String side) throws Exception {
        ContentValues values = new ContentValues();
        values.put(MediaStore.Images.Media.DISPLAY_NAME, "idcard_regression_" + side + ".png");
        values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
        values.put(MediaStore.Images.Media.RELATIVE_PATH, physicalDevice
                ? "Pictures/IDCardRegressionDeviceTest" : "Pictures/IDCardRegression");
        values.put(MediaStore.Images.Media.IS_PENDING, 1);
        values.put(MediaStore.Images.Media.DATE_TAKEN, System.currentTimeMillis());
        Uri uri = context.getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
        assertNotNull(uri);
        media.add(uri);
        Bitmap bitmap = Bitmap.createBitmap(1280, 800, Bitmap.Config.ARGB_8888);
        Canvas canvas = new Canvas(bitmap);
        canvas.drawColor("back".equals(side) ? Color.rgb(250, 230, 210) : Color.rgb(220, 240, 250));
        Paint paint = new Paint();
        paint.setColor(Color.BLUE);
        canvas.drawRect(40, 40, 320, 760, paint);
        paint.setColor(Color.BLACK);
        paint.setTextSize(64);
        canvas.drawText("TEST " + side, 380, 220, paint);
        canvas.drawText("ANDROID 16", 380, 380, paint);
        canvas.drawText("NO PERSONAL DATA", 380, 540, paint);
        try (OutputStream output = context.getContentResolver().openOutputStream(uri)) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
        }
        bitmap.recycle();
        values.clear();
        values.put(MediaStore.Images.Media.IS_PENDING, 0);
        values.put(MediaStore.Images.Media.WIDTH, 1280);
        values.put(MediaStore.Images.Media.HEIGHT, 800);
        context.getContentResolver().update(uri, values, null, null);
        if (physicalDevice) {
            String path = null;
            try (android.database.Cursor cursor = context.getContentResolver().query(uri,
                    new String[]{MediaStore.Images.Media.DATA}, null, null, null)) {
                if (cursor != null && cursor.moveToFirst()) path = cursor.getString(0);
            }
            if (path != null) {
                java.util.concurrent.CountDownLatch scanned = new java.util.concurrent.CountDownLatch(1);
                android.media.MediaScannerConnection.scanFile(context, new String[]{path},
                        new String[]{"image/png"}, (file, scannedUri) -> scanned.countDown());
                assertTrue("Fixture scan must complete", scanned.await(15, java.util.concurrent.TimeUnit.SECONDS));
            }
            try (android.database.Cursor cursor = context.getContentResolver().query(uri,
                    new String[]{MediaStore.Images.Media.BUCKET_DISPLAY_NAME, MediaStore.Images.Media.WIDTH,
                            MediaStore.Images.Media.HEIGHT}, null, null, null)) {
                assertNotNull(cursor);
                assertTrue(cursor.moveToFirst());
                Bundle evidence = new Bundle();
                evidence.putString("stream", "Fixture bucket=" + cursor.getString(0) + " size="
                        + cursor.getInt(1) + "x" + cursor.getInt(2) + "\n");
                InstrumentationRegistry.getInstrumentation().sendStatus(0, evidence);
            }
        }
    }

    private BySelector lib(String id) { return By.res(APP, id); }
    private UiObject2 waitFor(BySelector selector) {
        UiObject2 view = device.wait(Until.findObject(selector), TIMEOUT);
        if (view == null) reportMissingUi(selector);
        assertNotNull("Missing UI: " + selector, view);
        return view;
    }

    private void reportMissingUi(BySelector selector) {
        Bundle status = new Bundle();
        String owner = device.getCurrentPackageName();
        StringBuilder details = new StringBuilder("Missing ").append(selector)
                .append("; foreground=").append(owner).append("\n");
        File snapshot = null;
        try {
            if (owner != null && (APP.equals(owner) || owner.matches(
                    ".*(gallery|photos|documentsui|providers\\.media|permissioncontroller|securitypermission).*"))) {
                snapshot = File.createTempFile("idcard_ui_", ".xml", context.getCacheDir());
                device.dumpWindowHierarchy(snapshot);
                try (FileInputStream input = new FileInputStream(snapshot)) {
                    org.xmlpull.v1.XmlPullParser parser = android.util.Xml.newPullParser();
                    parser.setInput(input, "UTF-8");
                    while (parser.next() != org.xmlpull.v1.XmlPullParser.END_DOCUMENT) {
                        if (parser.getEventType() != org.xmlpull.v1.XmlPullParser.START_TAG
                                || !"node".equals(parser.getName())) continue;
                        String id = parser.getAttributeValue(null, "resource-id");
                        if (id != null && !id.isEmpty()) details.append("id=").append(id).append("\n");
                        for (String field : new String[]{"text", "content-desc"}) {
                            String text = parser.getAttributeValue(null, field);
                            if (text != null && text.matches("Photos|Albums|照片|图片|相片|相册|相簿|影集|照片和视频|"
                                    + "继续|允许|不允许|完成|取消|选择照片|选择照片和视频|使用时允许|提示|确定|去设置|"
                                    + "IDCardRegressionDeviceTest|IDCardCamera 真机回归")) {
                                details.append(field).append("=").append(text).append("\n");
                            }
                        }
                    }
                }
            }
        } catch (Exception error) {
            details.append("UI diagnostic unavailable: ").append(error.getClass().getSimpleName());
        } finally {
            if (snapshot != null) snapshot.delete();
        }
        status.putString("stream", details.toString());
        InstrumentationRegistry.getInstrumentation().sendStatus(0, status);
    }
    private void click(BySelector selector) { waitFor(selector).click(); }
    private void step(String label) {
        Bundle status = new Bundle();
        status.putString("stream", name.getMethodName() + ": " + label + "\n");
        InstrumentationRegistry.getInstrumentation().sendStatus(0, status);
        File folder = new File(context.getExternalFilesDir(null), "regression");
        folder.mkdirs();
        // A physical photo picker may also show personal photos; do not capture that screen.
        if (!physicalDevice || APP.equals(device.getCurrentPackageName())) {
            device.takeScreenshot(new File(folder, name.getMethodName() + "_" + (++screenshotIndex) + "_" + label + ".png"));
        }
    }
    private void shell(String command) throws Exception {
        try (ParcelFileDescriptor result = InstrumentationRegistry.getInstrumentation().getUiAutomation().executeShellCommand(command);
             FileInputStream input = new FileInputStream(result.getFileDescriptor())) {
            byte[] buffer = new byte[4096];
            while (input.read(buffer) != -1) { }
        }
    }
}
