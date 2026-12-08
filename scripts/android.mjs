import { spawnSync } from "node:child_process";
import { copyFileSync, mkdirSync } from "node:fs";
import { fileURLToPath } from "node:url";

const root = fileURLToPath(new URL("../", import.meta.url));
const windows = process.platform === "win32";
const wrapper = windows ? ".\\gradlew.bat" : "./gradlew";
const debugAppId = "org.persiansms.app.debug";
const debugApk = "app/build/outputs/apk/debug/PALIN-debug.apk";
const releaseApk = "app/build/outputs/apk/release/PALIN-release-unsigned.apk";

function run(program, args, capture = false) {
  const options = { cwd: root, encoding: "utf8", stdio: capture ? ["ignore", "pipe", "inherit"] : "inherit" };
  // Windows launches batch shims through cmd. Arguments are fixed command literals or a validated numeric PID.
  const result = windows
    ? spawnSync([program, ...args].join(" "), { ...options, shell: true })
    : spawnSync(program, args, options);
  if (result.error) {
    console.error(`Could not start ${program}: ${result.error.message}`);
    process.exit(1);
  }
  if (result.status !== 0) process.exit(result.status ?? 1);
  return result.stdout;
}

function gradle(...tasks) {
  run(wrapper, tasks);
}

function assembleDebug() {
  gradle(":app:assembleDebug");
  copyFileSync(new URL("../app/build/outputs/apk/debug/app-debug.apk", import.meta.url), new URL(`../${debugApk}`, import.meta.url));
}

function android(...args) {
  const serial = process.env.ANDROID_SERIAL;
  if (serial) {
    if (!/^[a-zA-Z0-9._:[\]-]+$/.test(serial)) {
      console.error("ANDROID_SERIAL must be an ADB device serial.");
      process.exit(1);
    }
    args.push(`--device=${serial}`);
  }
  run("android", args);
}

switch (process.argv[2]) {
  case "dev": {
    assembleDebug();
    android("install", `--apks=${debugApk}`);
    const main = "android.intent.action.MAIN";
    const category = "android.intent.category.LAUNCHER";
    const output = run("adb", [
      "shell", "cmd", "package", "resolve-activity", "--brief", "-a", main, "-c", category, "-p", debugAppId,
    ], true);
    const launcher = output.split(/\r?\n/).map((line) => line.trim()).find((line) =>
      /^org\.persiansms\.app\.debug\/(?:org\.persiansms\.app\.debug)?\.(?:Persian|English|DeviceLanguage)Launcher$/.test(line),
    );
    if (!launcher) {
      console.error("Could not resolve the enabled PALIN launcher.");
      process.exit(1);
    }
    run("adb", ["shell", "am", "start", "-n", launcher, "-a", main, "-c", category]);
    break;
  }
  case "build":
    assembleDebug();
    break;
  case "install":
    assembleDebug();
    android("install", `--apks=${debugApk}`);
    break;
  case "release":
    gradle(":app:assembleRelease");
    copyFileSync(
      new URL("../app/build/outputs/apk/release/app-release-unsigned.apk", import.meta.url),
      new URL(`../${releaseApk}`, import.meta.url),
    );
    console.log(`Unsigned APK: ${releaseApk}`);
    break;
  case "lint":
    run("pnpm", ["exec", "biome", "lint", "."]);
    gradle(":app:ktlintCheck", ":app:lintDebug");
    break;
  case "format":
    run("pnpm", ["exec", "biome", "format", "--write", "."]);
    gradle(":app:ktlintFormat");
    break;
  case "check":
    run("pnpm", ["exec", "biome", "check", "."]);
    gradle(":app:ktlintCheck", ":app:lintDebug", ":app:assembleDebug");
    break;
  case "logs": {
    const pid = run("adb", ["shell", "pidof", "-s", debugAppId], true).trim();
    if (!/^[0-9]+$/.test(pid)) {
      console.error("PALIN Debug is not running on the connected Android device.");
      process.exit(1);
    }
    run("adb", ["logcat", `--pid=${pid}`]);
    break;
  }
  case "screenshot":
    mkdirSync(new URL("../artifacts", import.meta.url), { recursive: true });
    android("screen", "capture", "-o", "artifacts/palin.png");
    break;
  case "clean":
    gradle(":app:clean");
    break;
  default:
    console.error("Use a development command from package.json.");
    process.exitCode = 1;
}
