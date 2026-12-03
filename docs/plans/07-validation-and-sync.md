# Phases 7 and 8 — Device gate and upstream sync

## Phase 7 — POCO X4 Pro 5G gate (every release)

The test runs on a physical `veux` (Android 13 / HyperOS 1.0). Until one is on hand, use an emulator for
functional checks only; the numbers below are only valid on the device.

### Setup
- Debug build with `FrameMetricsOverlayView` (added in 12.4; confirm it exists: `find . -name FrameMetricsOverlayView.java`).
- Release build with a **baseline profile** for cold start (`androidx.profileinstaller`/Macrobenchmark module; not in
  the NagramXF tree today, so adding it is a WP: 7.1, M).
- Scripts in `tools/perf/` (adb): fling test (30 s `input swipe` loop in chat list and a long chat), `dumpsys gfxinfo <pkg>`
  for jank, `am start -W` for cold start, `dumpsys meminfo <pkg>` for PSS, perfetto trace for GPU.

### Checks (from PLAN.md §6 Phase 7)
| Check | Target | How |
| :--- | :--- | :--- |
| Chat list/chat scroll at 120 Hz | p95 frame ≤ 8.3 ms over a 30 s fling | gfxinfo / FrameMetrics overlay |
| Cold start → chat list | ≤ 1.5 s, arm64 release + baseline profile | `am start -W`, median of 10 |
| PSS, 3 accounts, idle in chat list | ≤ 350 MB | `dumpsys meminfo` after 2 min idle |
| Performance class | AVERAGE; Lite Mode preset MEDIUM | log `SharedConfig.getDevicePerformanceClass()`; see `SharedConfig.LOW_SOC` (SM6375 not in it) |
| HyperOS push | arrives under default battery settings; in-app tip for "No restrictions" | overnight test |
| Calls | voice/video over Wi-Fi and 5G; no ANR with Bluetooth LE audio | manual |
| Media | 1080p60 HEVC/VP9 hardware decode, voice notes (incl. voice changer), round video | manual |
| APK size (arm64, normal) | track; alert > +5% | CI script on `apkanalyzer` |

Also: one Android 15/16 Pixel-class phone and one Android 10 low-end phone (minSdk 27 is the floor).

### Gate
A release tag requires: all rows green or an explicit waiver in `docs/release/<tag>.md`; `glass-guard` clean;
CI green for plugins off and on.

## Phase 8 — Upstream sync

### `tools/sync-upstream.sh` (WP 8.1, M)
> **Status: written, `bash -n` only (not run: it fetches and branches).** `tools/sync-upstream.sh <name> [<ref>]` adds the `nagramxf`/`telegram`
> remotes if missing, fetches blobless, creates `sync/<name>`, merges (stops with a conflict list and exit 2; never resolves, never pushes), then prints
> glass-guard hits for `merge-base..HEAD`, the TL `LAYER` change and new top-level classes. Steps 1-5 below; step 6 (PR) stays manual.
1. `git fetch nagramxf dev --tags` (and `telegram master` for the fallback path).
2. Create `sync/<X>` from `main`; `git merge nagramxf/<tag-or-sha>`.
3. Conflict policy: conflicts live almost entirely in the files with Retrogram hooks (`LaunchActivity`,
   `DialogsActivity`, `ChatActivity`, `ChatActivityEnterView`, `SettingsActivity`, `ProfileActivity`, `build.gradle`,
   blur3 sources). Resolve by re-applying the hook, never by taking "theirs" wholesale.
4. Run `tools/glass-guard.sh <merge-base>..HEAD`; the new hits are the to-do list.
5. Print the TL layer diff (`LAYER` in `TLRPC.java`) and new top-level classes → seed rows for the Phase 5 matrix.
6. Open a PR; CI builds `plugins=false` and `plugins=true`.

### Release flow
sync PR green → POCO checklist (Phase 7) → merge → tag `retrogram-<X>.r<n>` → release APKs.

### Fallback if NagramXF stalls
Merge DrKLO directly (`upstream/telegram` already has history); NagramXF-only features (ghost mode, AyuGram parts,
plugins) then have to be re-applied by hand — keep a list in `docs/nagram-delta.md` of Retrogram's dependencies on
NagramXF-only code (start it in Phase 0, it is cheap to maintain then and costly to reconstruct later).

### Health signals to watch
- **2026-11-07 check:** `git fetch --filter=blob:none --tags nagramxf dev` works (the first half of `tools/sync-upstream.sh`); `nagramxf/dev` is still at `49ae647f`,
  our import base, i.e. 0 commits ahead, so there is nothing to merge yet. The merge/report half of the script is still untested.
Days between DrKLO release and NagramXF merge (NagramXF's latest commit here is 2026-11-06, 13.1.1 landed on
the DrKLO release day); open `glass-guard` hits; size of the Retrogram diff vs NagramXF
(`git diff --stat nagramxf/dev -- TMessagesProj | tail -1`) — if it grows past what a person can re-review in a day,
move code into `app.retrogram.*`.

### Sync log

**2026-12-03: Telegram 13.4.3 (7403).** Two merge commits on `ccr-4b35288a-xleyy3`:
1. `0a552f157`: NagramXF `dev` @ `b3eb3a75` (Telegram 13.2.2).
2. `bac005a3d`: DrKLO `master` @ `ac44f6f2` directly (the fallback path above), because NagramXF had not merged 13.3/13.4 yet.

What changed upstream and how it was handled:
- About 260 `MessagesController` app-config fields moved to `AppGlobalConfig` (`getMessagesController().config.X.get()`).
  NagramXF/Retrogram call sites were rewritten mechanically.
- Camera2 is gone (Camera1 only). Retrogram/Nagram camera-type settings were reduced to "Camera 1", and the debug items for
  the big round camera and the wallpaper shader were removed.
- `MotionBackgroundDrawable` moved to `org.telegram.utils.wallpaper.drawable`, `org.webrtc` moved to the `:TMessagesProj_Modules:webrtc`
  module, and `Theme.PatternsLoader` was removed.
- **Retro choke point:** the 13.2+ glass engine reads `GlassEngine.checkGlassSettings()`, which now forces `isBlurEnabled` and
  `isLiquidGlassEnabled` off in retro mode. Every `BlurredBackgroundDrawable` then takes its static (theme color) source, and
  `BaseFragmentSimpleGlass` stops capturing. The older `BlurredBackgroundProviderImpl.checkBlurEnabled` and
  `LiteMode` FLAG_LIQUID_GLASS hooks still apply.
- `MainTabsActivity` keeps NagramXF's configurable tabs (`MainTabsConfigManager`). Telegram's News tab (`NewsActivity`,
  `news_feed` app config) is **not wired in** yet, because adding a `NEWS` tab type to `MainTabsConfigManager` is follow-up work.
- `tools/glass-guard.sh bac005a3d^1..bac005a3d`: 191 hits. The new 13.2–13.4 files are allow-listed (their glass is flattened by
  the choke point). 58 hits remain in `ChatActivityEnterView`, `ChatActivity`, `ChatAttachAlert`, `SimpleActionBar`, `BaseFragment`,
  `MainTabsLayout`, `ItemOptions` and `DialogsActivity`. All of them are `BlurredBackgroundDrawable` factories or colors that the choke point
  flattens. The pill shapes (voice-live islands, pill menus) keep their geometry with a flat fill, and a classic re-skin is still to do.
- Build tooling (AGP 9.5 / Gradle 9.9, NDK 27.2) follows upstream. KGP 2.3.0 is pinned in `buildSrc`, because AGP 9 already puts it
  on the classpath. Native: `--exclude-libs` now takes colon-separated basenames. With `-Wl,` commas, every entry was also a link input,
  and that broke once sqlite became prebuilt.
- CI (`plugins=false`) is green from `420762041`: Kotlin, javac, unit tests, native build and APKs. Merge leftovers fixed on the way:
  a stray `</resources>` in `values-ru-rRU/strings_neko.xml`, an extra brace in `SettingsActivity`, a half-merged `MainTabsActivity`,
  and 17 javac errors. The `plugins=true` flavor and the app itself were not run on a device.
