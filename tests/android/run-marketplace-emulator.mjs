import assert from 'node:assert/strict';
import { spawn } from 'node:child_process';
import { existsSync } from 'node:fs';
import { readFile } from 'node:fs/promises';
import { join } from 'node:path';
import { fileURLToPath } from 'node:url';

const root = fileURLToPath(new URL('../../', import.meta.url));
const expectedProject = 'demo-loopi-rules';
const uiOnly = process.argv[2] === '--ui';
const marketplaceTests = [
  'com.campus.share.data.MarketplaceEmulatorIntegrationTest',
  'com.campus.share.data.UserProfileEmulatorIntegrationTest',
  'com.campus.share.data.UserProfileEmulatorUiTest',
  'com.campus.share.data.ListingPhotoEmulatorIntegrationTest',
  'com.campus.share.data.ListingPhotoFormEmulatorUiTest',
  'com.campus.share.data.CloudinaryPhotoEmulatorIntegrationTest',
  'com.campus.share.data.ChatEmulatorIntegrationTest',
];
const deviceUiTests = [
  'AccountThreePillarsPolishUiTest',
  'AccountUiTest',
  'ChatInboxUiTest',
  'Cluster9PolishUiTest',
  'DetailsAndChatThreePillarsUiTest',
  'DialogStyleUiTest',
  'EditPostUiTest',
  'ExploreThreePillarsUiTest',
  'HomeThreePillarsUiTest',
  'IconConsistencyUiTest',
  'MarketplacePolishUiTest',
  'OnboardingUiTest',
  'PostDraftScopeUiTest',
  'PostFormUiTest',
  'ProductChatUiTest',
  'ProfileUiTest',
  'StoreComplianceUiTest',
  'StoreShellUiTest',
  'ui.auth.FirebaseAuthUiTest',
].map((name) => 'com.campus.share.' + name);
const ownedListingDialogTest =
  'com.campus.share.DialogStyleUiTest#ownedListingActionsAndDeleteCancelPreserveTheListing';
const emulatorUiTests = [
  'com.campus.share.data.UserProfileEmulatorUiTest',
  'com.campus.share.data.ListingPhotoFormEmulatorUiTest',
];
const signedUiTests = [ownedListingDialogTest, 'com.campus.share.LoopiUiFlowTest'];

// Validate every endpoint before invoking adb, installing an APK or starting Gradle.
assert.equal(process.env.GCLOUD_PROJECT, expectedProject,
  'Run npm run test:android:marketplace; only the fixed demo project is supported.');
assert.equal(process.env.FIRESTORE_EMULATOR_HOST, '127.0.0.1:8080',
  'Firestore must use the explicit local emulator endpoint.');
assert.equal(process.env.FIREBASE_AUTH_EMULATOR_HOST, '127.0.0.1:9099',
  'Auth must use the explicit local emulator endpoint.');
assert.equal(process.env.FIREBASE_STORAGE_EMULATOR_HOST, '127.0.0.1:9199',
  'Storage must use the explicit local emulator endpoint.');
if (process.env.FIREBASE_CONFIG) {
  assert.equal(JSON.parse(process.env.FIREBASE_CONFIG).projectId, expectedProject);
}

async function command(executable, args, { quiet = false, env = process.env } = {}) {
  return new Promise((resolve, reject) => {
    const child = spawn(executable, args, { cwd: root, env, windowsHide: true,
      stdio: ['ignore', 'pipe', 'pipe'] });
    let output = '';
    child.stdout.on('data', (chunk) => {
      output += chunk.toString();
      if (!quiet) process.stdout.write(chunk);
    });
    child.stderr.on('data', (chunk) => {
      output += chunk.toString();
      if (!quiet) process.stderr.write(chunk);
    });
    child.once('error', reject);
    child.once('close', (code, signal) => {
      if (code === 0) resolve(output);
      else reject(new Error(`${executable} exited with ${code ?? signal}.\n${output}`));
    });
  });
}

async function sdkDirectory() {
  const configured = process.env.ANDROID_SDK_ROOT || process.env.ANDROID_HOME;
  if (configured) return configured;
  const properties = await readFile(join(root, 'local.properties'), 'utf8');
  const value = /^sdk\.dir\s*=\s*(.+)$/m.exec(properties)?.[1]?.trim();
  assert.ok(value, 'Configure ANDROID_SDK_ROOT or sdk.dir in local.properties.');
  return value.replace(/\\([\\:= ])/g, '$1');
}

const sdk = await sdkDirectory();
const adb = join(sdk, 'platform-tools', process.platform === 'win32' ? 'adb.exe' : 'adb');
assert.ok(existsSync(adb), `Android platform-tools not found: ${adb}`);
const devices = (await command(adb, ['devices'], { quiet: true }))
  .split(/\r?\n/).map((line) => line.trim().split(/\s+/))
  .filter(([serial, state]) => /^emulator-\d+$/.test(serial) && state === 'device')
  .map(([serial]) => serial);
const requestedDevice = process.env.ANDROID_SERIAL;
assert.ok(requestedDevice ? devices.includes(requestedDevice) : devices.length === 1,
  'Start one Android emulator, or set ANDROID_SERIAL to one connected emulator serial. Physical devices are not selected.');
const serial = requestedDevice || devices[0];
const adbOnDevice = (args, options) => command(adb, ['-s', serial, ...args], options);
assert.equal((await adbOnDevice(['shell', 'getprop', 'sys.boot_completed'], { quiet: true })).trim(), '1',
  'Wait for the Android emulator to finish booting.');

const existingRoutes = (await adbOnDevice(['reverse', '--list'], { quiet: true }))
  .split(/\r?\n/).map((line) => line.trim().split(/\s+/));
const addedRoutes = [];
const gradleEnv = { ...process.env, ANDROID_SERIAL: serial };

async function runTests(label, classes, expectedCount, options = {}) {
  const { localFirebase, excludedTest, signedUi } = options;
  const localArgs = localFirebase ? ['-e', 'loopiLocalMarketplace', 'true',
    '-e', 'loopiEmulatorHost', '127.0.0.1'] : [];
  const output = await adbOnDevice(['shell', 'am', 'instrument', '-w', '-r',
    '-e', 'class', classes.join(','), ...localArgs,
    ...(signedUi ? ['-e', 'loopiSignedUi', 'true'] : []),
    ...(excludedTest ? ['-e', 'notClass', excludedTest] : []),
    'com.campus.share.test/androidx.test.runner.AndroidJUnitRunner']);
  assert.ok(!/INSTRUMENTATION_STATUS_CODE: -(?:2|3|4)\b|FAILURES!!!|INSTRUMENTATION_FAILED|shortMsg=/.test(output),
    label + ' failed, was skipped or was interrupted.');
  const count = /OK \((\d+) tests?\)/.exec(output);
  assert.equal(Number(count?.[1]), expectedCount, label + ' executed an unexpected number of tests.');
  console.log(label + ' passed: ' + expectedCount + '/' + expectedCount + '.');
}

try {
  for (const port of ['8080', '9099', '9199']) {
    const endpoint = `tcp:${port}`;
    const existing = existingRoutes.find((fields) => fields.at(-2) === endpoint);
    assert.ok(!existing || existing.at(-1) === endpoint,
      `An existing adb reverse route for ${endpoint} points elsewhere; it was left unchanged.`);
    if (!existing) {
      await adbOnDevice(['reverse', '--no-rebind', endpoint, endpoint]);
      addedRoutes.push(endpoint);
    }
  }

  const java = process.env.JAVA_HOME
    ? join(process.env.JAVA_HOME, 'bin', process.platform === 'win32' ? 'java.exe' : 'java')
    : 'java';
  console.log(`Building and testing on ${serial}; Firebase project ${expectedProject}.`);
  // Invoke the wrapper class directly to avoid shell quoting and platform-specific .bat execution.
  await command(java, ['-classpath', join(root, 'gradle', 'wrapper', 'gradle-wrapper.jar'),
    'org.gradle.wrapper.GradleWrapperMain', ':app:assembleDebug', ':app:assembleDebugAndroidTest',
    ...(uiOnly ? [] : [':app:testDebugUnitTest'])], { env: gradleEnv });
  await adbOnDevice(['install', '-r', join(root, 'app/build/outputs/apk/debug/app-debug.apk')]);
  await adbOnDevice(['install', '-r', join(root, 'app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk')]);
  if (uiOnly) {
    // The signed-in flows replace the default Firebase app only in their instrumentation process.
    await runTests('Android signed-in UI', signedUiTests, 4, { localFirebase: true, signedUi: true });
    await runTests('Android Firebase Emulator UI', emulatorUiTests, 6, { localFirebase: true });
    await runTests('Android device UI', deviceUiTests, 44, { excludedTest: ownedListingDialogTest });
  } else {
    await runTests('Android marketplace and private profile integration', marketplaceTests, 25, { localFirebase: true });
  }
} finally {
  const cleanupErrors = [];
  for (const endpoint of addedRoutes.reverse()) {
    try {
      await adbOnDevice(['reverse', '--remove', endpoint]);
    } catch (error) {
      cleanupErrors.push(error);
    }
  }
  if (cleanupErrors.length) throw new AggregateError(cleanupErrors, 'Could not remove test-created adb routes.');
}
