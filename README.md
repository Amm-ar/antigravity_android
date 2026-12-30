# Antigravity Android

Android app (Kotlin + Jetpack Compose) for running **Antigravity Desktop** and other Linux apps on Android using a **hybrid storage layout**:

- **App-private `ext4`/`f2fs` home** (`/data/data/com.antigravity.android/files/home`) bind-mounted to `/home/user` so symlinks, dotfiles, POSIX permissions, and Unix sockets work cleanly.
- **Android shared storage projects folder** (default `/storage/emulated/0/Projects`) bind-mounted to `/home/user/projects` for easy access from Android apps.

Supports both **PRoot (non-root)** and **Chroot (root)** command generation.

## Local Build & Tests

```bash
chmod +x scripts/build.sh
./scripts/build.sh
```

Run unit tests only:

```bash
./scripts/build.sh --test-only
```

## CI

Every push to `main` runs `.github/workflows/build.yml`, which runs unit tests, builds shrunk split-per-ABI release APKs (`arm64-v8a`, `armeabi-v7a`, `x86_64`), uploads all 3 as separate artifacts, and creates a GitHub Release.

## Bundling PRoot for Non-Rooted Devices

Android prevents executing binaries from shared storage or other apps. To enable zero-dependency PRoot on non-rooted devices, place the ABI-specific binaries in `app/src/main/jniLibs/<abi>/` before building:

- `app/src/main/jniLibs/arm64-v8a/libproot.so`
- `app/src/main/jniLibs/arm64-v8a/libproot-loader.so` *(optional)*
- `app/src/main/jniLibs/arm64-v8a/libtalloc.so` *(if dynamically linked)*

NeonDeck automatically resolves `nativeLibraryDir/libproot.so`, sets `PROOT_TMP_DIR` to the app cache directory, and sets `PROOT_LOADER` when present.

