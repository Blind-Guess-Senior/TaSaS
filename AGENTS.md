# TaSaS — Agent & Contributor Guide

TaSaS is a purely local, offline-only Android app for organizing local files with tags and workspaces (`minSdk = 30`, `targetSdk = 35`, Kotlin 2.0, Jetpack Compose Material 3, Room SQLite `SCHEMA_VERSION = 5`, manual DI via `AppContainer`).

Use this map to jump directly to the right files without scanning the whole repository. Keep this file updated whenever modules are added, split, or removed.

---

## 1. Non-Negotiable Product Invariants

1. **Offline by design**: Never add `android.permission.INTERNET` or any network/telemetry dependency.
2. **Zero disk mutation**: Never modify, rename, or move user files on storage. All tags, groups, and workspaces live solely in SQLite (`tasas.db`).
3. **Strict workspace ownership (`v3`)**:
   - `managed_files` can be linked to multiple workspaces via `workspace_files`.
   - `tags`, `color_groups`, `watched_folders`, and `auto_tag_rules` belong strictly to a single `workspace_id`.
   - Cross-workspace search deduplicates tag chips by normalized lowercase `tag.name` (`Locale.ROOT`), never by single-workspace `tag.id`.
4. **Folder units**: Store folder entries by path and keep tag bindings relative to their owning folder. Opening a folder from the library or search delegates to an external app.
5. **Database schema stability**: `TaSaSDatabase.SCHEMA_VERSION` is `5` (exported JSONs in `app/schemas/`). Do not bump the schema version casually; if a migration is genuinely required, add a `Migration` and test it in `DatabaseLifecycleTest.kt`.

---

## 2. Repository & Module Map

Base package: `app/src/main/java/io/github/blindguesssenior/tasas/`

### App Shell & Navigation
- `TaSaSApplication.kt` — Manual `AppContainer` (DI root), shared `DatabaseCoordinator`, active-workspace helper, folder-sync `Mutex`, and `onTrimMemory` cache eviction.
- `MainActivity.kt` — Single-Activity `NavHost`, storage permission gate, `ON_RESUME` foreground sync/refresh hook, and shared snackbar host.

### Persistence (`data/local/`)
- `TaSaSDatabase.kt` — Room database (`v5`), migrations `1 -> 2 -> 3 -> 4 -> 5`, WAL mode.
- `DatabaseCoordinator.kt` — Restore-safe `observe { db -> Flow }`, shared/exclusive read-write lock (`withSharedAccess` / `withExclusiveAccess`), and `replaceDatabase()` hot-swap.
- `dao/` — `WorkspaceDao.kt`, `ColorGroupDao.kt`, `TagDao.kt`, `FileDao.kt`, `AutomationDao.kt`.
- `entity/` — `WorkspaceEntity.kt`, `ManagedFileEntity.kt`, `WorkspaceFileEntity.kt`, `WorkspaceExcludedPathEntity.kt`, `TagEntity.kt`, `WorkspaceFileTagEntity.kt`, `ColorGroupEntity.kt`, `WatchedFolderEntity.kt`, `AutoTagRuleEntity.kt`.

### Data & Domain (`data/`)
- `repository/TaSaSRepository.kt` — Thin public facade delegating to 4 internal stores:
  - `WorkspaceStore.kt` — Workspace CRUD and default workspace bootstrap.
  - `TagAndColorStore.kt` — Workspace-scoped tags, 5 built-in + custom color groups, color-sync invariants.
  - `FileLibraryStore.kt` — Reactive file/tag projections, bulk import of files or folder units, tag assignment and order, video/PDF/folder-child bindings, broken-link recovery.
  - `AutomationStore.kt` — Watched folder CRUD and incremental sync in file mode (optional recursion) or folder mode (direct child folders), plus auto-tag rule CRUD and retroactive apply.
- `repository/TaSaSModels.kt` — Immutable UI/domain models (`FileItem`, `TagItem`, `WorkspaceItem`, `ColorGroupItem`, `UserPreferences`, `TagColorPalette`).
- `repository/FileExistenceTracker.kt` — Thread-safe `File.exists()` cache decoupled from reactive Room emissions; refreshed on app resume, import, relink, recovery, and backup restore.
- `repository/TagSorting.kt` — Pure-Kotlin tag sorting (`NAME_ASC`, `COLOR`, `CREATED_DESC`, `UPDATED_DESC`) and `colorBucketKey`. Zero Compose imports.
- `repository/SearchQueryParser.kt` — Pure-Kotlin `#tag` + filename query parser.
- `automation/AutoTagEngine.kt` — Pure-Kotlin GUI rule & declarative DSL tokenizer/parser/evaluator (supports regex & `$1` capture groups).
- `fingerprint/FileFingerprint.kt` — Size + 3×64 KiB SHA-256 partial-hash fingerprinting and directory move/rename recovery.
- `backup/DatabaseBackupManager.kt` — Atomic `VACUUM INTO` export and pre-validated restore coordinated via `DatabaseCoordinator`.
- `preferences/UserPreferencesRepository.kt` — Jetpack DataStore preferences.

### ViewModels (`ui/viewmodel/`)
- `MainViewModel.kt` — App preferences, startup and active workspaces, `LibraryUiState`, `LibraryAction` dispatch, resume sync, thumbnail cache controls, backup/restore.
- `SearchViewModel.kt` — Route-scoped to `Routes.SEARCH`; owns `SearchState`, cross-workspace deduplicated tag chips, and `searchHits` (filtered on `Dispatchers.Default`).
- `AutomationViewModel.kt` — Shared across `WatchedFoldersScreen` and `AutoTagScreen`; owns watched folders, auto-tag rules, manual sync, and retroactive apply.

### Screens (`ui/screens/`)
- `LibraryScreen.kt` + `LibraryContract.kt` — Main file library; all mutations route through `LibraryAction` and navigation through `LibraryNavTarget`.
- `SearchScreen.kt` — Unified `#tag` + filename + color-group search.
- `FilePickerScreen.kt` — In-app storage picker for file and folder-unit import, watched folders, recovery scans, and relinking files or folders.
- `WatchedFoldersScreen.kt`, `AutoTagScreen.kt`, `SettingsScreen.kt`, `PermissionScreen.kt`.

### Shared UI Components, Theme & Utils
- `ui/components/` — `LibraryTopBar.kt`, `LibraryDrawer.kt`, `ModalListItem.kt` (transparent `ListItem` wrapper for sheets/dialogs), `TagComponents.kt` (`TagPillsRow`, `TagFilterChip`, `MatchModeBar`, `ColorGroupFilterStrip`), `FileItemComponents.kt` (`FileListRow`, `FileGridCard`, `FileOverflowMenu`, `resolveActiveVideoFrameMs`, `resolveActivePdfPageIndex`, `resolveActiveFolderChildPath`), `FileTagSheets.kt` (`SingleFileTagSheet` and shared helpers), `BatchTagSheet.kt`, `TagManagerSheet.kt`, `TagEditDialogs.kt`, `WorkspaceDialogs.kt`, `FileThumbnail.kt`, `VideoFramePickerDialog.kt`, `PlayerSeekCoordinator.kt` (pure-Kotlin drag-coalescing & generation-tagged seek state machine), `VideoFramePlayerController.kt` (local-only Media3 ExoPlayer + DAR-sized `SurfaceView` + async `PixelCopy`, muted by default with audio toggle + focus, lifecycle `onStop`/`onStart`, two-stage SYNC/EXACT seek, black-intro skip), `PdfPagePickerDialog.kt`, `FolderChildFilePickerDialog.kt` (root-scoped file selection), `FolderOpenChooserDialog.kt`, `HsvColorPicker.kt`.
- `ui/theme/` — `Theme.kt`, `TagColorResolver.kt` (Compose `Color`/`ColorScheme` resolution for the 5 built-in wallpaper slots + custom colors).
- `util/` — `ThumbnailDecodeCache.kt` (bounded decode cache with waiter reference-counted cancellation, failure TTL, and interactive video gating), `ThumbnailDiskCache.kt` (read-write locked local video/PDF thumbnail persistence, stale-temp cleanup, retention policy, and size cap), `VideoFrameLoader.kt` (passive video thumbnails; cooperates with interactive picker sessions and avoids main-thread `stat()`), `VideoFrameSession.kt` (fallback scrubbing session reusing a single `MediaMetadataRetriever` and persistent `WarmSoftwareDecoder`), `WarmSoftwareDecoder.kt` (persistent `MediaExtractor` + `MediaCodec` session with same-GOP zero-flush stepping, codec blacklisting/failover, and guarded `flush()`), `SoftwareVideoFrameDecoder.kt` (cached `MediaCodecList`, `INFO_OUTPUT_FORMAT_CHANGED`, cooperative cancellation), `VideoFramePixelOps.kt` (pure-Kotlin 8-bit/P010 YUV→ARGB with crop, rotation, SAR scaling, BT.2020 + PQ/HLG Hable tone mapping, and luma checks), `FileActions.kt`, `LocalizedMessageException.kt`.

---

## 3. Rules & Enforcement Table

Every rule is enforced at the highest level that works (`verifyRepoInvariants` runs inside Gradle `check`, CI, release, and beta-release workflows). Exceptions require an inline comment:
`// guardrail-allow(<rule>): <reason> (expires YYYY-MM-DD, approved by <name>)`

| Rule | Enforced By |
| --- | --- |
| Offline-only (no `INTERNET` / `ACCESS_NETWORK_STATE` / HTTP Media3 sources) | `verifyRepoInvariants` (`[offline-manifest]`, `[video-stack]`) |
| Zero disk mutation on user files | Behavioral tests (`TaSaSRepositoryTest`) + Judgment |
| Strict workspace ownership & deduplicated global search | Schema FKs + `TaSaSRepositoryTest` / `ViewModelStateTest` |
| DB access & contiguous migrations (`SCHEMA_VERSION = 5`) | Scoped `DatabaseCoordinator.ExclusiveDatabaseAccess` + `TaSaSDatabase.ALL_MIGRATIONS` + `verifyRepoInvariants` (`[room-schemas]`) + `DatabaseLifecycleTest` |
| Preference defaults single source of truth | `UserPreferences()` in `UserPreferencesRepository` + `ViewModelStateTest` |
| Transparent rows inside sheets and dialogs | `ModalListItem` + `verifyRepoInvariants` (`[modal-list-item]`) |
| Folder-open manifest `<queries>` parity | `verifyRepoInvariants` (`[manifest-queries]`) + `SystemIntegrationTest` |
| No uncached `File.exists()` in Room `Flow` mappers | `FileExistenceTracker` + `verifyRepoInvariants` (`[no-raw-exists-in-flow]`) |
| Offline Media3 `SurfaceView` preview (no `MediaPlayer`/`TextureView`) | `VideoFramePlayerController` + `verifyRepoInvariants` (`[video-stack]`) |
| i18n 1:1 key/format parity & no hardcoded CJK in Kotlin | `verifyRepoInvariants` (`[i18n-parity]`, `[no-cjk-string]`) |
| File-size ceilings (≤ 650 lines, ratcheted legacy list) | `verifyRepoInvariants` (`[file-size]`) |
| Fast unified unit tests (single Robolectric `Application::class` sandbox, no `@GraphicsMode`, ≤ 1,300 LOC) | `verifyRepoInvariants` (`[test-hygiene]`) |
| Pragmatic design (no Hilt/single-impl interfaces/UseCases; filter/sort on `Dispatchers.Default`; route Library actions via `LibraryContract`; use `rememberSaveable` for modal/picker IDs) | Judgment |

---

## 4. Build & Verification

Run the exact CI check (repository invariants, unit tests, and debug APK assembly):

```bash
nix develop --command gradle verifyRepoInvariants testDebugUnitTest assembleDebug --no-daemon
```

Test suites live under `app/src/test/java/io/github/blindguesssenior/tasas/` (`CoreDomainTest`, `VideoFramePipelineTest`, `TaSaSRepositoryTest`, `DatabaseLifecycleTest`, `ViewModelStateTest`, `SystemIntegrationTest`).
