# AGENTS.md

Technical reference for coding agents working on **Google Discover Bridge** (`io.github.entr0pia.googlediscoverbridge`).

## Project Overview

- **Purpose**: Headless modern Xposed module (`libxposed` API 101/102) restoring Google Discover `-1` screen binding for third-party Android launchers and companion bridge apps on `user` builds running Google App v17.83+.
- **Package ID**: `io.github.entr0pia.googlediscoverbridge` (follows LSPosed repository auto-approval naming `io.github.<user>.<module>`).
- **Target Scope**: `com.google.android.googlequicksearchbox` only (`app/src/main/resources/META-INF/xposed/scope.list`).
- **Process Routing**: Installs hooks only in `com.google.android.googlequicksearchbox:googleapp` and main-process fallback `com.google.android.googlequicksearchbox`; skips `:interactor`, `:search`, etc.

### Directory Layout

```text
.github/workflows/release.yml                        # CI build, zipalign, PKCS12 apksigner, metadata check & Release
app/build.gradle.kts                                 # AGP 8.11.1, Kotlin 2.1.21, compileOnly libxposed:api:102.0.0
app/proguard-rules.pro                               # Keeps XposedModule entry & adapts META-INF/xposed/java_init.list
app/src/main/AndroidManifest.xml                     # Headless manifest (no activities)
app/src/main/kotlin/io/github/entr0pia/googlediscoverbridge/
├── ModuleEntry.kt                                   # XposedModule lifecycle & process filter
└── hook/
    ├── CallerPolicy.kt                              # Eligibility check (FLAG_DEBUGGABLE / CATEGORY_HOME)
    └── DrawerOverlayHook.kt                         # ThreadLocal-gated onBind + ApplicationPackageManager hooks
app/src/main/resources/META-INF/xposed/
├── java_init.list                                   # Entry class
├── module.prop                                      # minApiVersion=101, targetApiVersion=102, protective
└── scope.list                                       # com.google.android.googlequicksearchbox
```

## Reverse Engineering Methodology & Verified Findings

Baseline analyzed sample: `com.google.android.googlequicksearchbox` `17.84.16.ve.arm64` (`versionCode=301851796`) on Android 13 (`ro.build.type=user`, `ro.debuggable=0`).

### How to Re-verify After Future Google App Updates

1. **Inspect active service & process via ADB**:
   ```bash
   adb shell "dumpsys package com.google.android.googlequicksearchbox | grep -iE -C 6 'WINDOW_OVERLAY|DrawerOverlay'"
   adb shell "dumpsys activity services com.google.android.googlequicksearchbox/com.google.android.apps.gsa.nowoverlayservice.DrawerOverlayService"
   ```
   Confirm the service class (`com.google.android.apps.gsa.nowoverlayservice.DrawerOverlayService`), intent action (`com.android.launcher3.WINDOW_OVERLAY`, scheme `app`), and runtime process (`:googleapp`).

2. **Extract APK and locate DEX without full JADX decompilation**:
   - Pull `base.apk` from `adb shell pm path com.google.android.googlequicksearchbox` into a scratch directory (never leave files under `/sdcard` or commit them to the repo).
   - Extract `classes*.dex` with `7z e base.apk "classes*.dex"`.
   - Scan raw DEX bytes for `DrawerOverlayService` and `"Only system apps"` to isolate the exact DEX file (in `17.84.16.ve.arm64`, both reside in `classes4.dex`).
   - Run Android SDK `dexdump -d <dex>` filtered to `Lcom/google/android/apps/gsa/nowoverlayservice/DrawerOverlayService;` to inspect exact Dalvik bytecode in seconds.

3. **Verified Caller Validation Logic (`17.84.16.ve.arm64`)**:
   In `DrawerOverlayService.onBind(Landroid/content/Intent;)Landroid/os/IBinder;` (un-obfuscated):
   - Reads `uri = intent.getData()` (`app://<packageName>:<uid>?v=<serverVer>&cv=<clientVer>`).
   - Verifies `uri.getHost()` is present in `pm.getPackagesForUid(uri.getPort())`.
   - Calls `pm.getApplicationInfo(pkg, 0).flags`:
     - `isSystem = (flags & 0x81) != 0` (`FLAG_SYSTEM | FLAG_UPDATED_SYSTEM_APP`).
     - `isDebugAllowed = ("userdebug".equals(Build.TYPE) || "eng".equals(Build.TYPE)) && (flags & 0x02) != 0`.
     - If `!isSystem && !isDebugAllowed`, logs `"Only system apps (or debuggable apps on userdebug/eng builds) are allowed"` and returns `null`.
   - Downstream `ILauncherOverlay` Binder (`Ldhbn.onTransact` in `classes6.dex`) only verifies `Binder.getCallingUid() == boundUid`; no secondary signature, allowlist, or flag checks exist.

4. **What to Check If a Future Update Breaks the Module**:
   - Check whether `DrawerOverlayService` moved to another process or component name.
   - Check whether `onBind` switched from `PackageManager.getApplicationInfo` to `getPackageInfo`, `getApplicationInfoAsUser`, or signature/signing-certificate validation.
   - Check whether the downstream Binder added extra checks in `onTransact`.

## Hook Architecture & Safety Invariants

- **Zero obfuscation / zero DexKit dependency**: Hooks only standard framework / un-obfuscated methods:
  1. `com.google.android.apps.gsa.nowoverlayservice.DrawerOverlayService.onBind(Intent)`
  2. `android.app.ApplicationPackageManager.getApplicationInfo(String, int)`
  3. `android.app.ApplicationPackageManager.getApplicationInfo(String, PackageManager.ApplicationInfoFlags)` (API 33+)
- **Fast-path isolation**: `activeBindPackage` `ThreadLocal<String?>` is set only around `DrawerOverlayService.onBind(Intent)` and always cleared in `finally`. All other `getApplicationInfo` calls return immediately via `chain.proceed()`.
- **Re-entrancy guard**: `inPolicyCheck` `ThreadLocal<Boolean>` guards `CallerPolicy.evaluate()` when querying `CATEGORY_HOME` via `PackageManager.queryIntentActivities`.
- **No shared-object mutation**: When granting access, `DrawerOverlayHook` constructs `ApplicationInfo(original)` and sets `FLAG_SYSTEM` on the copy only.
- **Eligibility policy (`CallerPolicy.kt`)**:
  - Already has `FLAG_SYSTEM | FLAG_UPDATED_SYSTEM_APP` -> pass through silently.
  - Has `FLAG_DEBUGGABLE` -> grant (`reason=debuggable_bridge`).
  - Resolves `Intent.ACTION_MAIN` + `Intent.CATEGORY_HOME` -> grant (`reason=home_launcher`).
  - Anything else -> deny (`reason=not_eligible`) and return `original`.
- **API 101/102 compatibility**: `HookBuilder.setId(...)` is only invoked when `module.getApiVersion() >= 102`.

## Build, R8 & Signing

### Prerequisites

- **JDK**: 17
- **Gradle**: 8.14.4 (via `./gradlew`)
- **Android SDK**: `compileSdk = 36`, `minSdk = 30`, `targetSdk = 36`
- **Dependencies**: `io.github.libxposed:api:102.0.0` must remain `compileOnly` (never `implementation`).

### Build Commands

```bash
./gradlew :app:assembleDebug --no-daemon
./gradlew :app:assembleRelease --no-daemon
```

Outputs:
- Debug: `app/build/outputs/apk/debug/GoogleDiscoverBridge-v<version>-debug.apk`
- Release: `app/build/outputs/apk/release/GoogleDiscoverBridge-v<version>-release[-unsigned].apk`

### R8 / ProGuard Checks

`app/proguard-rules.pro` uses `-adaptresourcefilecontents META-INF/xposed/java_init.list` and keeps the public no-arg constructor of `XposedModule` subclasses. After any R8 or Gradle upgrade, verify the built release APK:
1. Contains `META-INF/xposed/module.prop`, `META-INF/xposed/java_init.list`, and `META-INF/xposed/scope.list`.
2. The class listed in `META-INF/xposed/java_init.list` exists in `classes*.dex` with `public <init>()`.

### Signing & GitHub Actions

- **Local optional signing**: Reads untracked `local.properties` keys `RELEASE_STORE_FILE`, `RELEASE_STORE_PASSWORD`, `RELEASE_KEY_ALIAS`, `RELEASE_KEY_PASSWORD`. Never commit `local.properties`, keystores, or paths containing local usernames.
- **CI/CD** (`.github/workflows/release.yml`): Triggered on `v*` tag push or manual `workflow_dispatch`. Uses GitHub Secrets `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD` to run `zipalign`, PKCS12 `apksigner sign`, `apksigner verify`, and `META-INF/xposed/*` integrity verification before uploading the artifact and creating a GitHub Release. When optional secret `XPOSED_REPO_PAT` (Classic PAT with `public_repo` scope) is set, it also mirrors the signed APK release to `Xposed-Modules-Repo/io.github.entr0pia.googlediscoverbridge` under tag `<versionCode>-<versionName>`.

## On-Device Verification

After installing the APK and enabling the module for `com.google.android.googlequicksearchbox` in LSPosed Manager:

```bash
adb logcat -c
adb shell "am force-stop com.google.android.googlequicksearchbox; am force-stop com.teslacoilsw.launcherclientproxy"
adb shell "input keyevent KEYCODE_HOME"
adb logcat -d | grep -E "GoogleDiscoverBridge|Only system apps"
adb shell "dumpsys activity services com.google.android.googlequicksearchbox/com.google.android.apps.gsa.nowoverlayservice.DrawerOverlayService"
```

Expected log sequence:
1. `event=module_loaded process=...:googleapp api=102 framework=LSPosed`
2. `event=hooks_installed package=com.google.android.googlequicksearchbox process=...:googleapp count=3`
3. `event=caller_allowed ... caller=<bridge_or_launcher_pkg> reason=debuggable_bridge|home_launcher`
4. `event=on_bind_done ... caller=<bridge_or_launcher_pkg> bound=true`
5. `dumpsys` shows non-null `binder=android.os.BinderProxy@...` and `hasBound=true`.
