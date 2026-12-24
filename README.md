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

Every push to `main` runs `.github/workflows/build.yml`, which executes `./scripts/build.sh` and uploads the debug APK as a workflow artifact.
