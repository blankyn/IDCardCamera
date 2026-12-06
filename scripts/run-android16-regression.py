#!/usr/bin/env python3
"""Run isolated UI regression cases on an explicitly selected Android 16 emulator."""
import argparse
import json
from pathlib import Path
import subprocess
import sys

ROOT = Path(__file__).resolve().parents[1]
APP = 'me.blankm.idcardcamera'
TEST_APP = APP + '.test'
CLASS = APP + '.Android16RegressionTest'
CASES = [
    'legacyPermissionSettings', 'cameraXPermissionSettings',
    'legacyContinuousBothSides', 'cameraXContinuousBothSides',
    'legacyRotationAndBackground', 'cameraXRotationAndBackground',
    'albumCropRotationAndBackground', 'albumContinuousBothSides',
    'resultSurvivesHostRotationAndBackground',
]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--serial', required=True, help='emulator serial, e.g. emulator-5556')
    parser.add_argument('--adb', default='/Volumes/software/android-studio/sdk/platform-tools/adb')
    parser.add_argument('--case', choices=CASES, action='append', dest='cases')
    parser.add_argument('--output', type=Path, default=ROOT / 'build/reports/android16-regression')
    args = parser.parse_args()
    if not args.serial.startswith('emulator-'):
        parser.error('This runner clears app data and must only target an emulator.')
    adb = [args.adb, '-s', args.serial]

    def run(*commands, check=True):
        return subprocess.run(adb + list(commands), check=check, text=True,
                              stdout=subprocess.PIPE, stderr=subprocess.STDOUT).stdout

    if run('shell', 'getprop', 'ro.build.version.sdk').strip() != '36':
        parser.error('The selected emulator must run API 36.')
    args.output.mkdir(parents=True, exist_ok=True)
    run('install', '-r', str(ROOT / 'app/build/outputs/apk/debug/app-debug.apk'))
    run('install', '-r', '-t', str(ROOT / 'app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk'))
    environment = {key: run('shell', 'getprop', key).strip() for key in
                   ['ro.build.fingerprint', 'ro.build.version.sdk', 'ro.product.cpu.abi']}
    environment['page_size'] = run('shell', 'getconf', 'PAGE_SIZE').strip()
    (args.output / 'environment.json').write_text(json.dumps(environment, indent=2))
    results = []
    (args.output / 'summary.json').write_text('[]')
    for name in args.cases or CASES:
        folder = args.output / name
        folder.mkdir(parents=True, exist_ok=True)
        # Deliberately isolate permissions/state so each test starts from a fresh install state.
        run('shell', 'pm', 'clear', APP)
        run('logcat', '-c')
        print('RUN', name, flush=True)
        timed_out = False
        try:
            result = subprocess.run(adb + ['shell', 'am', 'instrument', '-w', '-r', '-e', 'class',
                                          CLASS + '#' + name, TEST_APP + '/androidx.test.runner.AndroidJUnitRunner'],
                                    text=True, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, timeout=180)
            output = result.stdout
            returncode = result.returncode
        except subprocess.TimeoutExpired as error:
            timed_out = True
            output = error.stdout or ''
            if isinstance(output, bytes):
                output = output.decode(errors='replace')
            output += '\nRunner timeout after 180 seconds\n'
            returncode = -1
            run('shell', 'am', 'force-stop', APP, check=False)
        (folder / 'instrumentation.txt').write_text(output)
        (folder / 'logcat.txt').write_text(run('logcat', '-d', '-v', 'threadtime'))
        run('pull', '/sdcard/Android/data/' + APP + '/files/regression', str(folder), check=False)
        run('pull', '/sdcard/Android/data/' + APP + '/files/Pictures/cache', str(folder / 'images'), check=False)
        passed = returncode == 0 and 'OK (1 test)' in output and 'FAILURES!!!' not in output
        results.append({'case': name, 'passed': passed, 'timed_out': timed_out})
        (args.output / 'summary.json').write_text(json.dumps(results, indent=2))
        print('PASS' if passed else 'FAIL', name, flush=True)
        if not passed:
            print(output[-6000:], flush=True)
    return 0 if all(item['passed'] for item in results) else 1


if __name__ == '__main__':
    sys.exit(main())
