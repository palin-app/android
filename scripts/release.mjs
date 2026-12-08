import { spawnSync } from "node:child_process";
import { createHash } from "node:crypto";
import {
  existsSync, mkdirSync, mkdtempSync, readFileSync, realpathSync, renameSync, rmSync, statSync, writeFileSync,
} from "node:fs";
import { homedir, tmpdir } from "node:os";
import { basename, dirname, isAbsolute, join, relative, resolve, sep } from "node:path";
import { createInterface } from "node:readline";
import { Writable } from "node:stream";
import { fileURLToPath } from "node:url";

const root = fileURLToPath(new URL("../", import.meta.url));
const windows = process.platform === "win32";
const appId = "org.persiansms.app";
const minimumSdk = 24;
const modelEntry = "assets/palin.pack";
const packagedAssets = new Set([
  modelEntry, "assets/emoji/search.tsv", "assets/emoji/UNICODE-LICENSE.txt",
  "assets/dexopt/baseline.prof", "assets/dexopt/baseline.profm",
]);
const elfArchitectures = {
  "arm64-v8a": [2, 183],
  "armeabi-v7a": [1, 40],
  x86: [1, 3],
  x86_64: [2, 62],
};
const signingVariables = [
  "PALIN_KEYSTORE", "PALIN_KEY_ALIAS", "PALIN_STORE_PASSWORD", "PALIN_KEY_PASSWORD", "PALIN_RELEASE_CERT_SHA256",
];
const buildEnvironment = { ...process.env };
for (const name of signingVariables) delete buildEnvironment[name];

function requireCondition(condition, message) {
  if (!condition) throw new Error(message);
}

function readProperties(text) {
  return Object.fromEntries([...text.matchAll(/^([A-Z][A-Z_0-9]*)=([^\r\n]+)/gm)].map(([, key, value]) => [key, value.trim()]));
}

function run(program, args, options = {}) {
  const { cwd = root, env = buildEnvironment, capture = true, shell = false, quietFailure = false } = options;
  const result = spawnSync(program, args, {
    cwd, env, shell, encoding: "utf8", stdio: capture ? "pipe" : "inherit", maxBuffer: 8 * 1024 * 1024,
  });
  if (result.error || result.status !== 0) {
    const detail = quietFailure ? "" : result.stderr?.trim();
    throw new Error(`${program} failed${detail ? ` (${detail})` : ""}.`);
  }
  return result.stdout ?? "";
}

function sha256(path) {
  return createHash("sha256").update(readFileSync(path)).digest("hex");
}

function semver(value) {
  requireCondition(typeof value === "string" && /^(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)$/.test(value),
    "Expected a stable version in major.minor.patch form.");
  const parts = value.split(".").map(Number);
  requireCondition(parts.every(Number.isSafeInteger), "Invalid version component.");
  return parts;
}

function checkPublishedVersions(version, code) {
  const next = semver(version);
  const tags = run("git", ["tag", "--list", "v*"]).trim().split(/\s+/).filter((tag) => /^v\d+\.\d+\.\d+$/.test(tag));
  for (const tag of tags) {
    const previous = semver(tag.slice(1));
    const index = next.findIndex((part, i) => part !== previous[i]);
    requireCondition(index >= 0 && next[index] > previous[index], `The release version must be newer than ${tag}.`);
    const properties = readProperties(run("git", ["show", `${tag}:config/branding.properties`]));
    const previousCode = Number(properties.APP_VERSION_CODE);
    requireCondition(Number.isInteger(previousCode) && code > previousCode, `versionCode must increase after ${tag}.`);
  }
}

function localData() {
  const data = windows ? process.env.LOCALAPPDATA : process.env.XDG_DATA_HOME || join(homedir(), ".local", "share");
  requireCondition(data && isAbsolute(data), "The local application data path must be absolute.");
  return join(data, windows ? "PALIN" : "palin");
}

function localKey() {
  return process.env.PALIN_KEYSTORE || join(localData(), "Signing", "palin-release.p12");
}

function signingInputs(local, config) {
  if (!local) {
    requireCondition(signingVariables.every((name) => process.env[name]), `Signing requires ${signingVariables.join(", ")}.`);
  }
  const path = local ? localKey() : process.env.PALIN_KEYSTORE;
  requireCondition(isAbsolute(path) && existsSync(path), "Set PALIN_KEYSTORE to the absolute path of the official keystore.");
  const key = realpathSync(path);
  const fromRoot = relative(realpathSync(root), key);
  requireCondition(isAbsolute(fromRoot) || fromRoot.startsWith(`..${sep}`), "Keep the signing keystore outside the checkout.");
  requireCondition(statSync(key).isFile(), "The release keystore must be a file.");
  const certificate = local ? config.RELEASE_CERT_SHA256 : process.env.PALIN_RELEASE_CERT_SHA256;
  const fingerprint = certificate?.replaceAll(":", "").toLowerCase();
  requireCondition(/^[\da-f]{64}$/.test(fingerprint), "The approved signer must be a SHA-256 certificate fingerprint.");
  const alias = local ? config.RELEASE_KEY_ALIAS : process.env.PALIN_KEY_ALIAS;
  requireCondition(alias, "The release key alias is missing.");
  return { key, fingerprint, alias };
}

function readPassword() {
  return new Promise((resolvePassword, reject) => {
    const { stdin, stdout } = process;
    const hidden = new Writable({ write(_chunk, _encoding, done) { done(); } });
    const prompt = createInterface({ input: stdin, output: hidden, terminal: true, historySize: 0 });
    stdout.write("PALIN release keystore password: ");
    prompt.once("close", () => {
      stdout.write("\n");
      reject(new Error("Signing cancelled."));
    });
    prompt.once("SIGINT", () => prompt.close());
    prompt.question("", (password) => {
      if (password) resolvePassword(password);
      prompt.close();
    });
  });
}

function apkInputs(metadata, version, code, targetNames) {
  requireCondition(metadata.applicationId === appId && metadata.variantName === "release", "Expected AGP Release APK metadata.");
  requireCondition(metadata.elements.length === targetNames.size, "AGP did not produce the expected number of standalone APKs.");
  const seen = new Set();
  return metadata.elements.map((element) => {
    const { filters, outputFile, versionName, versionCode } = element;
    requireCondition(versionName === version && Number(versionCode) === code, "AGP outputs do not share the release version.");
    requireCondition(filters.length === 0 || (filters.length === 1 && filters[0].filterType === "ABI"),
      "An unexpected APK split filter is present.");
    const abi = filters[0]?.value ?? "universal";
    requireCondition(targetNames.has(abi) && !seen.has(abi), `Unexpected or repeated ABI output: ${abi}.`);
    requireCondition(/^[A-Za-z0-9._-]+\.apk$/.test(outputFile), "Invalid AGP APK filename.");
    seen.add(abi);
    return { abi, outputFile };
  });
}

function inspectApk(apk, extractDir, expectedAbis, modelHash, version, code, aapt2) {
  const badging = run(aapt2, ["dump", "badging", apk]);
  const manifest = run(aapt2, ["dump", "xmltree", "--file", "AndroidManifest.xml", apk]);
  const apkPackage = badging.match(/^package: name='([^']+)' versionCode='([^']+)' versionName='([^']+)'/m);
  const versionCode = Number(apkPackage?.[2]);
  requireCondition(apkPackage?.[1] === appId && apkPackage[3] === version &&
    Number.isInteger(versionCode) && versionCode > 0 && (code === undefined || versionCode === code),
    "APK application ID or version differs from the release configuration.");
  requireCondition(Number(badging.match(/^minSdkVersion:'(\d+)'/m)?.[1]) === minimumSdk, "APK minimum SDK changed.");
  requireCondition(!/application-debuggable|android\.permission\.(?:INTERNET|RECEIVE_MMS|RECEIVE_WAP_PUSH)'/.test(badging),
    "Unexpected debug flag or permission in the Release APK.");
  for (const permission of ["READ_SMS", "SEND_SMS", "RECEIVE_SMS"]) {
    requireCondition(badging.split(/\r?\n/).includes(`uses-permission: name='android.permission.${permission}'`),
      `Release APK is missing the ${permission} permission.`);
  }
  requireCondition(!/\buses-split\b|\bA:\s+(?:split|[^\s]+:isSplitRequired)\b/.test(manifest),
    "APK depends on or belongs to an Android install-time split.");
  const entries = run("jar", ["tf", apk]).trim().split(/\r?\n/);
  const libs = entries.filter((entry) => /^lib\/[^/]+\/[^/]+\.so$/.test(entry)).sort();
  const dex = entries.filter((entry) => /^classes\d*\.dex$/.test(entry)).sort();
  const abis = [...new Set(libs.map((entry) => entry.split("/")[1]))].sort();
  requireCondition(JSON.stringify(abis) === JSON.stringify([...expectedAbis].sort()),
    `APK native ABIs \(${abis.join(", ")}\) differ from the expected set.`);
  requireCondition(entries.filter((entry) => entry === modelEntry).length === 1 && dex.length > 0,
    "APK is missing the production model or application code.");
  requireCondition(entries.filter((entry) => entry.startsWith("assets/") && !entry.endsWith("/"))
    .every((entry) => packagedAssets.has(entry)), "Unexpected files in Release assets.");
  mkdirSync(extractDir);
  run("jar", ["xf", apk, modelEntry, ...libs, ...dex], { cwd: extractDir });
  requireCondition(sha256(join(extractDir, modelEntry)) === modelHash, "The model inside the APK differs from the reviewed pack.");
  for (const entry of libs) {
    const [elfClass, machine] = elfArchitectures[entry.split("/")[1]];
    const header = readFileSync(join(extractDir, entry)).subarray(0, 20);
    requireCondition(header.length === 20 && header.readUInt32BE(0) === 0x7f454c46 && header[4] === elfClass &&
      header[5] === 1 && header.readUInt16LE(18) === machine, `Native library ABI does not match its directory: ${entry}.`);
  }
  return { abis, libs, dexHashes: dex.map((entry) => sha256(join(extractDir, entry))), extractDir, versionCode };
}

function checkApkParity(results) {
  const universal = results.find((result) => result.abi === "universal");
  for (const apk of results.filter((result) => result.abi !== "universal")) {
    const expected = universal.libs.filter((entry) => entry.startsWith(`lib/${apk.abi}/`));
    requireCondition(JSON.stringify(apk.libs) === JSON.stringify(expected) &&
      expected.every((entry) => sha256(join(apk.extractDir, entry)) === sha256(join(universal.extractDir, entry))),
    `${apk.abi} libraries differ from the same ABI in the Universal APK.`);
    requireCondition(JSON.stringify(apk.dexHashes) === JSON.stringify(universal.dexHashes),
      `${apk.abi} DEX files differ from Universal.`);
  }
}

function signAndVerify(raw, apk, aligned, inputs, tools) {
  run(tools.zipalign, ["-P", "16", "4", raw, aligned]);
  run("java", ["-jar", tools.apksigner, "sign", "--ks", inputs.key, "--ks-key-alias", inputs.alias,
    "--ks-pass", "env:PALIN_STORE_PASSWORD", "--key-pass", "env:PALIN_KEY_PASSWORD", "--out", apk, aligned],
  { env: { ...buildEnvironment, PALIN_STORE_PASSWORD: inputs.storePassword, PALIN_KEY_PASSWORD: inputs.keyPassword },
    quietFailure: true });
  return verifySignature(apk, inputs.fingerprint, tools);
}

function verifySignature(apk, fingerprint, tools) {
  run(tools.zipalign, ["-c", "-P", "16", "4", apk]);
  const output = run("java", ["-jar", tools.apksigner, "verify", "--min-sdk-version", String(minimumSdk),
    "--verbose", "--print-certs", apk]);
  const signers = [...output.matchAll(/^Signer #\d+ certificate SHA-256 digest: ([\da-f]{64})/gim)];
  requireCondition(signers.length === 1 && signers[0][1].toLowerCase() === fingerprint &&
    !/CN=Android Debug/i.test(output), "APK signer differs from the pinned Release certificate.");
  return fingerprint;
}

function notes(version, code, source, universal) {
  const changelog = readFileSync(join(root, "CHANGELOG.md"), "utf8");
  const unreleased = changelog.split(/^## Unreleased\s*$/m)[1]?.split(/^## /m)[0].trim();
  requireCondition(unreleased, "Add release notes to the Unreleased section of CHANGELOG.md.");
  const packages = universal ? "Includes a standalone Universal APK for all four ABIs." :
    "Includes five standalone Release APKs. Universal supports all four ABIs.";
  return `# PALIN ${version}\n\n${unreleased}\n\n- ${packages}\n- Minimum Android version is 7.0 (API 24). Build code is ${code}.\n- Source commit is \`${source}\`.\n`;
}

function sdkPath() {
  const sdk = process.env.ANDROID_HOME || process.env.ANDROID_SDK_ROOT;
  requireCondition(sdk, "Set ANDROID_HOME to the Android SDK path.");
  return sdk;
}

function sdkTools(config) {
  const bin = join(sdkPath(), "build-tools", config.RELEASE_BUILD_TOOLS);
  const tools = {
    aapt2: join(bin, windows ? "aapt2.exe" : "aapt2"),
    zipalign: join(bin, windows ? "zipalign.exe" : "zipalign"),
    apksigner: join(bin, "lib", "apksigner.jar"),
  };
  requireCondition(Object.values(tools).every(existsSync), `Install Android Build Tools ${config.RELEASE_BUILD_TOOLS}.`);
  return tools;
}

function localOutput(version, unsigned = false) {
  return join(localData(), unsigned ? "UnsignedReleases" : "Releases", `v${version}`);
}

function verifyExisting(apk, config) {
  const [, version, abi] = basename(apk).match(/^PALIN-v([\d.]+)-(universal|arm64-v8a|armeabi-v7a|x86_64|x86)\.apk$/) ?? [];
  requireCondition(version && existsSync(apk), "Pass the path to a signed PALIN APK with its original filename.");
  semver(version);
  const tools = sdkTools(config);
  verifySignature(apk, config.RELEASE_CERT_SHA256, tools);
  const staging = mkdtempSync(join(tmpdir(), "palin-verify-"));
  try {
    const abis = abi === "universal" ? config.RELEASE_ABIS.split(",") : [abi];
    const details = inspectApk(apk, join(staging, "apk"), abis, config.RELEASE_MODEL_SHA256, version, undefined, tools.aapt2);
    console.log(`Verified PALIN ${version} (code ${details.versionCode}) for ${details.abis.join(", ")}`);
    console.log(`SHA-256: ${sha256(apk)}`);
  } finally {
    rmSync(staging, { recursive: true, force: true });
  }
}

async function build(args, branding, config) {
  requireCondition(new Set(args).size === args.length && args.every((arg) => ["--local", "--unsigned", "--universal"].includes(arg)),
    "Usage: pnpm release:build [--unsigned] [--universal] or pnpm release:signed [--universal]");
  const local = args.includes("--local");
  const unsigned = args.includes("--unsigned");
  const universal = args.includes("--universal");
  const signing = unsigned ? null : signingInputs(local, config);
  requireCondition(!signing || !local || process.stdin.isTTY, "Run pnpm release:signed from an interactive terminal.");
  const version = branding.APP_VERSION_NAME;
  const code = Number(branding.APP_VERSION_CODE);
  requireCondition(Number.isInteger(code) && code > 2 && code <= 2_100_000_000, "Release versionCode must exceed the previously installed code 2.");
  semver(version);
  checkPublishedVersions(version, code);
  const source = run("git", ["rev-parse", "HEAD"]).trim();
  const sourceStatus = run("git", ["status", "--porcelain"]).trim();
  requireCondition(unsigned || !sourceStatus, "Commit the Release source before signing APKs.");
  const modelPath = join(root, "app/src/main", modelEntry);
  requireCondition(existsSync(modelPath) && sha256(modelPath) === config.RELEASE_MODEL_SHA256,
    "The pinned PALIN production model must be present before assembling a Release.");
  const tools = sdkTools(config);
  const knownAbis = config.RELEASE_ABIS.split(",");
  const targetNames = new Set(universal ? ["universal"] : ["universal", ...knownAbis]);
  const destination = local ? localOutput(version, unsigned) :
    join(root, "artifacts", unsigned ? "release-unsigned" : "release", `v${version}`);
  requireCondition(!existsSync(destination), `Output already exists at ${destination}. Move it before rebuilding.`);
  const parent = dirname(destination);
  if (signing) {
    signing.storePassword = local ? await readPassword() : process.env.PALIN_STORE_PASSWORD;
    signing.keyPassword = local ? signing.storePassword : process.env.PALIN_KEY_PASSWORD;
  }

  const gradleArgs = [
    `-PpalinMultiAbiRelease=${!universal}`, "-Porg.gradle.java.installations.fromEnv=JAVA_HOME_17_X64,JAVA_HOME_25_X64",
    ...(local ? [
      ":app:packageRelease", "-x", ":app:lintVitalRelease", "-x", ":app:lintVitalReportRelease", "-x", ":app:lintVitalAnalyzeRelease",
    ] : [":app:assembleRelease"]),
  ];
  if (windows) run(`.\\gradlew.bat ${gradleArgs.join(" ")}`, [], { capture: false, shell: true });
  else run("./gradlew", gradleArgs, { capture: false });
  const gradleOutput = join(root, "app/build/outputs/apk/release");
  const metadata = JSON.parse(readFileSync(join(gradleOutput, "output-metadata.json"), "utf8"));
  const apks = apkInputs(metadata, version, code, targetNames);
  mkdirSync(parent, { recursive: true });
  const staging = mkdtempSync(join(parent, ".palin-"));
  try {
    const verified = join(staging, "verified");
    mkdirSync(verified);
    const comparisons = [];
    const report = [];
    for (const { abi, outputFile } of apks) {
      const name = `PALIN-v${version}-${abi}${unsigned ? "-unsigned" : ""}.apk`;
      const raw = join(gradleOutput, outputFile);
      const apk = join(verified, name);
      let signerSha256 = null;
      if (signing) signerSha256 = signAndVerify(raw, apk, join(staging, `${abi}-aligned.apk`), signing, tools);
      else run(tools.zipalign, ["-P", "16", "4", raw, apk]);
      const inspection = inspectApk(apk, join(staging, abi), abi === "universal" ? knownAbis : [abi],
        config.RELEASE_MODEL_SHA256, version, code, tools.aapt2);
      comparisons.push({ abi, ...inspection });
      report.push({ name, abi, bytes: statSync(apk).size, sha256: sha256(apk), nativeAbis: inspection.abis,
        nativeLibraries: inspection.libs, signerSha256, standalone: true, modelSha256: config.RELEASE_MODEL_SHA256 });
    }
    checkApkParity(comparisons);
    const sorted = [...targetNames].map((abi) => report.find((file) => file.abi === abi));
    requireCondition(new Set(sorted.map((file) => file.sha256)).size === sorted.length, "Duplicate APK content across ABIs.");
    writeFileSync(join(verified, "SHA256SUMS.txt"), sorted.map((file) => `${file.sha256}  ${file.name}\n`).join(""));
    writeFileSync(join(verified, "RELEASE_NOTES.md"), notes(version, code, source, universal));
    writeFileSync(join(verified, "verification.json"), JSON.stringify(
      { appId, version, code, minimumSdk, source, sourceDirty: Boolean(sourceStatus), signed: !unsigned, files: sorted }, null, 2,
    ) + "\n");
    renameSync(verified, destination);
    console.log(`Verified ${sorted.length} ${unsigned ? "unsigned local" : "signed"} Release APKs in ${destination}`);
    console.table(sorted.map(({ name, bytes, nativeAbis, signerSha256 }) => ({
      name, bytes, nativeAbis: nativeAbis.join(", "), signature: signerSha256 ? "verified" : "unsigned",
    })));
  } finally {
    rmSync(staging, { recursive: true, force: true });
  }
}

try {
  const [command, ...args] = process.argv.slice(2);
  const config = readProperties(readFileSync(join(root, "config/release.properties"), "utf8"));
  if (command === "key") {
    requireCondition(args.length === 0, "Usage: pnpm release:key");
    const { key, alias, fingerprint } = signingInputs(true, config);
    console.log(`Release keystore: ${key}\nAlias: ${alias}\nCertificate SHA-256: ${fingerprint}`);
  } else {
    const branding = readProperties(readFileSync(join(root, "config/branding.properties"), "utf8"));
    if (command === "verify" || command === "install") {
      requireCondition(args.length <= 1, `Usage: pnpm release:${command} [APK]`);
      const version = branding.APP_VERSION_NAME;
      semver(version);
      const apk = args.length ? resolve(args[0]) : join(localOutput(version), `PALIN-v${version}-universal.apk`);
      verifyExisting(apk, config);
      if (command === "install") {
        const adb = join(sdkPath(), "platform-tools", windows ? "adb.exe" : "adb");
        run(adb, ["install", "-r", apk], { capture: false });
      }
    } else {
      await build(command ? [command, ...args] : [], branding, config);
    }
  }
} catch (error) {
  console.error(error.message);
  process.exitCode = 1;
}
