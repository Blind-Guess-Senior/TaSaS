# TaSaS

A purely local, offline-only Android app for organizing local files with tags and workspaces.

Built with Kotlin, Jetpack Compose (Material 3), and SQLite (Room).

## Features

- **Non-destructive tagging**: Tags and workspaces live solely in an internal SQLite database. Your files on disk are never modified, renamed, or moved.
- **Flat file-first browsing**: Pick individual files or recursively import folders without folder hierarchy clutter.
- **Workspaces**: Put the same file into multiple workspaces with independent tags; each workspace displays only its own tags while sharing global tag identity for optional cross-workspace search.
- **Unified `#tag` search**: Use `#tag` to match tags strictly, combine with filename terms (`#todo report`), and toggle `AND` / `OR` matching.
- **Video frame tagging**: Bind a tag to a specific video timestamp and preview that exact frame as the thumbnail when filtering by the tag.
- **Thumbnails & broken-link recovery**: Image, video, and PDF thumbnails, plus fast partial-hash fingerprinting to recover files moved or renamed externally.
- **Backups**: Atomic SQLite `.db` snapshot export and verified restore.
- **Material 3 & i18n**: Dynamic color, Material You themed icon, light/dark themes, English and Simplified Chinese.
- **Offline by design**: No `INTERNET` permission.

## Building

With Nix Flake (recommended):

```bash
nix develop
gradle testDebugUnitTest assembleDebug
```

Or with a standard JDK 17 + Android SDK (API 35) environment:

```bash
gradle testDebugUnitTest assembleDebug
```

## License

Licensed under the [GNU General Public License v3.0](LICENSE).
