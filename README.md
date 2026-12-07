# TaSaS — Tag Space and Search

A purely local, offline-only, FOSS native Android application for organizing local files with tags and workspaces.

Built with Kotlin, Jetpack Compose (Material 3), and SQLite (Room).

## Philosophy

- **100% Local & Offline**: `INTERNET` permission is intentionally omitted from `AndroidManifest.xml`. Zero telemetry, zero cloud sync, zero network access.
- **Zero File Mutation**: All tags, workspaces, and metadata live exclusively in an internal SQLite database (`WAL` mode with foreign keys). Your files on disk are never modified, renamed, or moved.
- **Tags First, Flat by Default**: Pick only the files or folders you want to manage. Inside a workspace, files are displayed flat without folder hierarchy clutter.
- **Keep Android Open**: TaSaS supports [Keep Android Open](https://keepandroidopen.org) — Android should remain open to sideloading and independent FOSS software.

## Features

- **File & Folder Import**: Built-in directory browser with interactive breadcrumbs, parent-folder navigation, and recursive flat folder import.
- **First-Class Tagging**:
  - One-tap tag editing on every file (configurable tap action: tap to open file vs. tap to edit tags).
  - Instant-save tag sheets with keyboard Done-to-add flow.
  - Custom per-file tag ordering (collapsible reorder section).
  - Neutral default tags with optional user-chosen colors.
  - Batch tagging and multi-select operations.
- **Workspaces Without Tag Pollution**:
  - A file can belong to multiple workspaces with independent tags.
  - Each workspace displays only its own tags while sharing global tag identity (e.g., `TODO`) for optional cross-workspace search.
- **Unified `#tag` Search**:
  - Type `#todo` to match tags strictly (ignoring filenames).
  - Type plain terms to match filenames or tags, or combine them (`#todo report`).
  - Switch between `AND` and `OR` tag matching, and optionally include other workspaces.
- **Thumbnails & System Integration**:
  - Image, video, and PDF thumbnails (Coil 3 + native `PdfRenderer`).
  - Opens files with your system default app (with optional per-file "Open with" and "Always ask" toggle).
- **Hybrid File Fingerprinting**:
  - Fast `file_path` lookup paired with a lightweight partial SHA-256 fingerprint (`size_bytes` + head/mid/tail 64 KiB slices) to recover missing files moved or renamed externally.
- **Atomic SQLite Backups**:
  - Native `VACUUM INTO` single-file `.db` snapshot export and integrity-verified restore.
- **Material 3 & i18n**:
  - Dynamic color (Material You), Material You monochrome themed icon, light/dark themes.
  - English (default) and Simplified Chinese (`zh-CN`).

## Building from Source

### Nix Flake + direnv (Recommended)

```bash
direnv allow
# or enter the dev shell directly:
nix develop
```

Run unit tests and build APKs:

```bash
gradle testDebugUnitTest assembleDebug
```

### Release Signing (Optional / F-Droid / CI)

Set the following environment variables to sign `assembleRelease` without hardcoding secrets:

- `TASAS_KEYSTORE_PATH`
- `TASAS_KEYSTORE_PASSWORD`
- `TASAS_KEY_ALIAS`
- `TASAS_KEY_PASSWORD`

Fastlane metadata for F-Droid is maintained under `fastlane/metadata/android/` (`en-US` and `zh-CN`), and Google's APK dependency metadata block is disabled (`dependenciesInfo { includeInApk = false }`).

## License

GNU General Public License v3.0 — see [LICENSE](LICENSE).
