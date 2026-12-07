#!/usr/bin/env python3
"""Regress an explicitly selected real device using a separate test application ID."""
import argparse
import json
from pathlib import Path
import re
import subprocess
import sys
import time
import xml.etree.ElementTree as ET

ROOT = Path(__file__).resolve().parents[1]
APP = 'me.blankm.idcardcamera.devicetest'
TEST_LABEL = 'IDCardCamera 真机回归'
CLASS = 'me.blankm.idcardcamera.Android16RegressionTest'
CASES = [
    'legacyPermissionSettings', 'cameraXPermissionSettings',
    'legacyContinuousBothSides', 'cameraXContinuousBothSides',
    'legacyRotationAndBackground', 'cameraXRotationAndBackground',
    'albumCropRotationAndBackground', 'albumContinuousBothSides',
    'resultSurvivesHostRotationAndBackground',
]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', required=True)
    parser.add_argument('--adb', default='/Volumes/software/android-studio/sdk/platform-tools/adb')
    parser.add_argument('--fast', action='store_true', help='Run assertions without copying screenshots or photos over ADB')
    parser.add_argument('--skip-install', action='store_true', help='Use the already installed isolated test APKs')
    parser.add_argument('--case', choices=CASES, action='append', dest='cases')
    parser.add_argument('--output', type=Path, default=ROOT / 'build/reports/physical-device-regression')
    args = parser.parse_args()
    if args.serial.startswith('emulator-'):
        parser.error('Select the physical device explicitly.')
    adb = [args.adb, '-s', args.serial]

    def run(*commands, check=True):
        return subprocess.run(adb + list(commands), check=check, text=True,
                              stdout=subprocess.PIPE, stderr=subprocess.STDOUT).stdout

    def camera_granted():
        state = run('shell', 'dumpsys', 'package', APP)
        grant = re.search(r'android.permission.CAMERA: granted=(true|false)', state)
        if grant is None:
            raise RuntimeError('Cannot determine isolated app camera permission')
        return grant.group(1) == 'true'

    def camera_permission_in_settings(granted):
        # Some OEMs forbid adb permission commands. Use the user-facing settings of this isolated app.
        # OEM wireless shells may forbid WRITE_SETTINGS; UI instrumentation still controls rotation.
        run('shell', 'settings', 'put', 'system', 'accelerometer_rotation', '0', check=False)
        run('shell', 'settings', 'put', 'system', 'user_rotation', '0', check=False)
        run('shell', 'am', 'start', '-W', '-f', '0x10008000', '-a', 'android.settings.APPLICATION_DETAILS_SETTINGS', '-d', 'package:' + APP)
        time.sleep(1)
        def nodes():
            run('shell', 'uiautomator', 'dump', '/data/local/tmp/idcard-permission-ui.xml')
            xml = run('exec-out', 'cat', '/data/local/tmp/idcard-permission-ui.xml')
            page = list(ET.fromstring(xml).iter('node'))
            allowed = {'com.android.settings', 'com.android.permissioncontroller',
                       'com.google.android.permissioncontroller', 'com.oplus.securitypermission'}
            if not page or page[0].get('package') not in allowed:
                raise RuntimeError('Permission UI is outside the expected system settings packages')
            if not any(n.get('text') == TEST_LABEL for n in page):
                raise RuntimeError('Permission UI does not identify the isolated test app')
            return page
        def tap(node):
            print('Permission setup control:', node.get('package'), node.get('text'), node.get('bounds'), flush=True)
            bounds = [int(v) for v in re.findall(r'\d+', node.get('bounds', ''))]
            if len(bounds) != 4:
                raise RuntimeError('Invalid permission UI bounds')
            run('shell', 'input', 'tap', str((bounds[0] + bounds[2]) // 2), str((bounds[1] + bounds[3]) // 2))
            time.sleep(1)
        for _ in range(8):
            if camera_granted() == granted:
                run('shell', 'input', 'keyevent', 'KEYCODE_HOME')
                return
            page = nodes()
            chosen = None
            camera_page = any(re.search(r'Camera permission|摄像头权限|相机权限',
                                       n.get('text', '') + ' ' + n.get('content-desc', ''), re.IGNORECASE)
                              for n in page)
            # App details can show "Don't allow" as a notification summary. Only tap denial
            # on the camera permission page, never on a generic app-details summary row.
            choice = r'使用时允许|仅.*使用.*允许|Allow only while using the app' if granted else r"不允许|Don't allow|Deny|仍然不允许|仍要拒绝"
            expressions = [choice] if camera_page else [
                r'Camera|相机|摄像头', r'Permissions|权限|应用权限|权限管理']
            for expression in expressions:
                matches = [n for n in page if re.fullmatch(expression, n.get('text', ''))]
                if matches:
                    chosen = next((n for n in matches if n.get('resource-id') in ['android:id/button1', 'android:id/button2']), matches[0])
                    break
            if chosen is None:
                raise RuntimeError('Unable to locate camera permission controls for the isolated app')
            tap(chosen)
        raise RuntimeError('Camera permission did not reach the requested test state')

    api = int(run('shell', 'getprop', 'ro.build.version.sdk').strip())
    if api < 29:
        parser.error('This UI harness requires API 29+; the library still supports API 21.')
    args.output = args.output / ('run-' + str(time.time_ns()))
    args.output.mkdir(parents=True, exist_ok=True)
    print('Report directory:', args.output, flush=True)
    environment = {key: run('shell', 'getprop', key).strip() for key in
                   ['ro.product.manufacturer', 'ro.product.model', 'ro.build.fingerprint',
                    'ro.build.version.release', 'ro.build.version.sdk', 'ro.product.cpu.abi']}
    environment['page_size'] = run('shell', 'getconf', 'PAGE_SIZE').strip()
    environment['original_rotation'] = {key: run('shell', 'settings', 'get', 'system', key).strip()
                                        for key in ['accelerometer_rotation', 'user_rotation']}
    (args.output / 'environment.json').write_text(json.dumps(environment, indent=2))
    if not args.skip_install:
        print(run('install', '-r', str(ROOT / 'app/build/outputs/apk/deviceTest/app-deviceTest.apk')), flush=True)
        print(run('install', '-r', '-t', str(ROOT / 'app/build/outputs/apk/androidTest/deviceTest/app-deviceTest-androidTest.apk')), flush=True)
    packages = run('shell', 'pm', 'list', 'packages', '-U', APP)
    uid = re.search(r'package:' + re.escape(APP) + r' uid:(\d+)', packages)
    if uid is None:
        parser.error('The isolated target app is not installed.')
    uid = uid.group(1)
    environment['test_app_uid'] = uid
    (args.output / 'environment.json').write_text(json.dumps(environment, indent=2))
    results = []
    (args.output / 'summary.json').write_text('[]')
    try:
        for name in args.cases or CASES:
            folder = args.output / name
            folder.mkdir(parents=True, exist_ok=True)
            run('shell', 'am', 'force-stop', APP)
            if 'Permission' in name:
                run('shell', 'pm', 'revoke', APP, 'android.permission.CAMERA', check=False)
                run('shell', 'pm', 'clear-permission-flags', APP, 'android.permission.CAMERA', 'user-set', 'user-fixed', check=False)
                if camera_granted():
                    camera_permission_in_settings(False)
            else:
                run('shell', 'pm', 'grant', APP, 'android.permission.CAMERA', check=False)
                if not camera_granted():
                    camera_permission_in_settings(True)
            # Clear only this isolated test case's screenshots so a retry cannot export old evidence.
            run('shell', 'rm', '-f', '/sdcard/Android/data/' + APP + '/files/regression/' + name + '_*.png', check=False)
            started = run('shell', 'date "+%m-%d %H:%M:%S.000"').strip()
            print('RUN', name, flush=True)
            timed_out = False
            try:
                result = subprocess.run(adb + ['shell', 'am', 'instrument', '-w', '-r',
                                              '-e', 'physicalDevice', 'true', '-e', 'class', CLASS + '#' + name,
                                              APP + '.test/androidx.test.runner.AndroidJUnitRunner'],
                                        text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=210)
                output, code = result.stdout, result.returncode
            except subprocess.TimeoutExpired as error:
                timed_out = True
                output = error.stdout or ''
                if isinstance(output, bytes):
                    output = output.decode(errors='replace')
                output += '\nRunner timeout after 210 seconds\n'
                code = -1
                run('shell', 'am', 'force-stop', APP, check=False)
            (folder / 'instrumentation.txt').write_text(output)
            (folder / 'logcat.txt').write_text(run('logcat', '-d', '--uid=' + uid, '-T', started, '-v', 'threadtime',
                                                   '-s', 'IDCardCamera', 'AndroidRuntime', 'TestRunner', check=False))
            if not args.fast:
                # Wireless export can be slow; copy this case's key screenshots, not every previous run.
                remote_screenshots = '/sdcard/Android/data/' + APP + '/files/regression'
                names = run('shell', 'ls', remote_screenshots, check=False).splitlines()
                selected = [item for item in names if re.fullmatch(
                    re.escape(name) + r'_\d+_(returned_\d+_images|portrait_review|album_landscape|landscape_preview)\.png', item)]
                if selected:
                    destination = folder / 'regression'
                    destination.mkdir(exist_ok=True)
                    run('pull', *[remote_screenshots + '/' + item for item in selected], str(destination), check=False)
                # Export only the result images explicitly returned by this case.
                images = folder / 'images'
                images.mkdir(exist_ok=True)
                for path in set(re.findall(r'image=(/storage/emulated/0/Android/data/' + re.escape(APP) + r'/files/Pictures/cache/[^\s]+)', output)):
                    run('pull', path, str(images), check=False)
            interrupted = not timed_out and 'INSTRUMENTATION_CODE:' not in output
            passed = code == 0 and 'OK (1 test)' in output and 'FAILURES!!!' not in output
            results.append({'case': name, 'passed': passed, 'timed_out': timed_out, 'interrupted': interrupted})
            (args.output / 'summary.json').write_text(json.dumps(results, indent=2))
            print('PASS' if passed else 'FAIL', name, flush=True)
            if not passed:
                print(output[-7000:], flush=True)
            if interrupted:
                print('Instrumentation transport interrupted; stopping without treating remaining cases as app failures.', flush=True)
                break
    finally:
        run('shell', 'am', 'force-stop', APP, check=False)
        for key, value in environment['original_rotation'].items():
            if value in ['0', '1', '2', '3']:
                run('shell', 'settings', 'put', 'system', key, value, check=False)
    return 0 if results and all(item['passed'] for item in results) else 1


if __name__ == '__main__':
    sys.exit(main())
