# TaSaS — Tag Space and Search

A purely local, FOSS, native Android file-tagging application built with Kotlin, Jetpack Compose (Material 3), and SQLite (Room).

## Principles

- **100% Local & Offline**: `INTERNET` permission is intentionally omitted from `AndroidManifest.xml`.
- **Zero File Mutation**: Tags and Workspaces live exclusively in an internal SQLite database (`WAL` mode + foreign keys). Your local files are never modified, renamed, or moved.
- **Flat File-First Organization**: No folder hierarchy clutter inside Workspaces. Pick only the files you want to manage.
- **Global Tag Vocabulary, Isolated Workspace Views**: A file can belong to multiple Workspaces with independent tags; each Workspace only displays its own tags (no tag pollution), while sharing global tag identity (e.g., `TODO`) for cross-workspace search.
- **Hybrid File Identity**: Fast `file_path` lookup paired with a lightweight partial SHA-256 fingerprint (`size_bytes` + head/mid/tail 64 KiB slices) for instant broken-link recovery when files are moved or renamed externally.
- **Atomic SQLite Backups**: Native `VACUUM INTO` single-file `.db` snapshot export and integrity-verified restore.

## Development Environment (Nix Flake + direnv)

```bash
direnv allow
# or enter the dev shell directly:
nix develop
```

Build debug APK & run unit tests:

```bash
gradle testDebugUnitTest assembleDebug
```

## License

GNU General Public License v3.0 — see [LICENSE](LICENSE).
