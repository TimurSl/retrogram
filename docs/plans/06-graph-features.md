# Phase 6 — Graph Messenger features (clean-room)

**Hard rule:** no decompiled or copied Graph Messenger code, resources or strings. Work from behaviour specs
written by someone who used the app (PLAN.md §4). Whoever writes the spec should not also be the only implementer
if that can be avoided (a second pair of eyes on the review checklist).

## Step 1 — Spec (needs a phone, ≈2 days)
Deliverable: `docs/graph-spec/<feature>.md`, one per feature, template:

```
# <Feature>
Evidence: listed | reported | verified-on-device (app version, date)
Menu path: Settings → … (screenshots in ./img/)
What the user sees / can configure (every option, default value)
Behaviour rules (what exactly happens, edge cases, what is NOT done)
Telegram API it implies (public API only)
Retrogram decision: reuse | build | reject  (+ reason)
```

Also: record **what the app sends over the network** (use a proxy on a test account) to confirm the SecurityLab
telemetry report. Retrogram ships none of it, but the spec should say which Graph features depend on third-party
servers (these become *rejected* or *local-only*).
In parallel send the GPL source request to Databite (PLAN.md §1). If source arrives, add it as `upstream/graph`
and reassess; until then everything below is clean-room.

## Status (2026-12-09)

> **WP 6.1 (per-chat lock) and WP 6.2 (hidden chats): written, unit tests for the core logic pass (CI `testNormalDebugUnitTest`),
> CI builds green, not run on a device.** Built from this plan's design without a
> device spec (`docs/graph-spec/` is still empty), so behaviour details are Retrogram's own choices, listed here.
> No Graph Messenger code, resources or strings were used.
>
> Code: `app.retrogram.graph` (`PrivateChats` = settings, per-account id sets, hooks; `PrivateChatsCode` = PBKDF2 code
> hash; `PrivateChatsLockState` = unlock / relock timer and wrong-code throttle; `DialogIdSet`; `ChatLockGateActivity` =
> code screen; `PrivateChatsListActivity`; `PrivateChatsSettingsActivity`; `PrivateChatsUi`). Tests:
> `src/test/java/app/retrogram/graph/`.
>
> | Decision | Choice |
> | :--- | :--- |
> | Code | One code for both features: 4-digit PIN or a password (≥ 4 chars), entered twice. Stored as `v1$iterations$salt$hash` (PBKDF2-HMAC-SHA256, 20 000 rounds) in `retro_private_chats` prefs; never the code itself. Separate from Telegram's app passcode and NagramXF's per-account passcodes. No reset: a forgotten code means clearing app data (said in the settings text). |
> | Where the gate sits | `ActionBarLayout.presentFragment` and `addFragmentToStack` swap a `ChatActivity` / `TopicsFragment` / `ProfileActivity` of a locked dialog (read from the fragment's arguments, before `onFragmentCreate`) for `ChatLockGateActivity`, which presents the original with `removeLast` once the code is right. So the chat is not created (no history load, no read receipts) until it is unlocked, and every entry point is covered: list, search, links, notifications, shortcuts, bubbles. Previews of a locked chat are refused (also in `DialogsActivity.showChatPreview`). |
> | Relock | "When I leave the chat" (default), after 1 min, 5 min, 1 h. Counted from when the chat's last open screen closes (`BaseFragment.onFragmentDestroy`) or the app is paused (`LaunchActivity.onPause`). On resume past the timeout every chat locks and a chat still on screen gets a cover (`MODE_COVER`): Back closes the chat. |
> | Wrong codes | 5 free tries, then 30 s × extra tries, max 10 min (in memory). |
> | Fingerprint | Optional, `BiometricPrompt` with `BIOMETRIC_WEAK`, no crypto object (it only gates UI). |
> | Locked chat notifications | Shown like chats behind the app passcode: no name, photo, text, reply action (`NotificationsController`: both message-string builders, `showOrUpdateNotification`, `showExtraNotifications` per dialog). |
> | Hidden chats | Kept in `allDialogs` / `dialogs_dict` (still loaded, still receive messages) but skipped in `MessagesController.sortDialogs` for every derived list (folders, archive, forward, groups/users/channels) and in both filter-sort loops, plus `ShareAlert`, `DialogsChannelsAdapter`, `DialogsSearchAdapter` (local, global, recent, message search), `MediaDataController.hints` (top people), the stories row (`DialogStoriesCell`, and swiping on in the story viewer: `StoryViewer` pagination) and the folder / archive unread counters (`MessagesStorage.calcUnreadCounters` and `updateFiltersReadCounter`; hiding or unhiding recounts them). Not filtered: other devices. |
> | Hidden people (contacts) | No separate list: hiding a private chat hides the person. `ContactsController` builds the alphabetical sections (all and mutual) without them, rebuilt on hide / unhide (`retroRebuildSections`), which covers the contacts list, "New message", admin / member pickers and the selector sheets. Screens that read the raw `contacts` list use `PrivateChats.visibleContacts` (`DialogIdSet.filterOut`): contacts sorted by last seen, the empty chat list's online contacts, contact search and phone search, the attach menu's contact search, new group, invite to group / voice chat, gift and stars recipient pickers. One-to-one calls with them are left out of the calls list (conference calls stay; "Delete all calls" still deletes theirs on the server), and the birthday hints skip them. Kept on purpose: story privacy lists and the privacy exception pickers ("Always / Never share with"), so a hidden person can still be excluded, Telegram's knowledge that they are a contact ("Add contact" bar, contact sign, phone sharing). A person can also be hidden from their profile's ⋮ menu. |
> | Hidden chat notifications | Off (default: `getNotifyOverride` returns muted and `processNewMessages` skips them) or without name and text. |
> | Revealing | Long-press the main chat list title (can be turned off), or Settings → Retrogram → Locked and hidden chats; both ask for the code. No drawer entry, so nothing on screen hints that hidden chats exist. |
> | Settings | The page itself is behind the code once one is set. Turning a feature on without a code asks to set one first. |
> | Entry points to lock / hide | Chat ⋮ menu (only while the feature is on) and "Add chats" on both list screens. Not in the chat list's multi-select bar (yet). |
>
> Known gaps / to check on a device: callers that call methods on a `ChatActivity` right after `presentFragment` returned true now
> talk to a fragment that is not created yet (the gate is on screen). The calls found are null-guarded, so nothing crashes, but
> a reply / forward panel asked for before the chat exists (forwarding *into* a locked chat) is kept and shown when the chat first resumes
> (`ChatActivity.retroPendingFieldPanel`). Coming back from a picker, the camera or a permission dialog the app opened
> (`onActivityResult` / `onRequestPermissionsResult`) does not count as leaving the app, as with Telegram's own passcode.

> **WP 6.3 (auto-reply): written, unit tests for the rule matcher and limits (`AutoReplyRuleTest`, `AutoReplyEngineTest`),
> not run on a device.** Built without a device spec, so the details below are Retrogram's own choices. No Graph Messenger code,
> resources or strings were used.
>
> Code: `app.retrogram.graph` (`AutoReplyRule` = rule, matcher, schedule, storage; `AutoReplyEngine` = picks the rule, cooldowns,
> limits; `AutoReply` = settings, hook, sending; `AutoReplySettingsActivity`; `AutoReplyRuleActivity`; `AutoReplyUi`).
>
> | Decision | Choice |
> | :--- | :--- |
> | Hook | `NotificationsController.processNewMessages` (not for FCM copies): the list that drives notifications, so only new unread incoming messages, never history. Runs on the UI thread. |
> | Sending | `SendMessagesHelper.sendMessage` (the normal path, as if typed): plain text, `{name}` replaced by the sender's first name; in groups a reply to the message. The server marks the chat as read for the sender when you send, as with any message (ghost mode does not hide this). |
> | Rule | Reply text; who (contacts / other people / groups when you are mentioned or replied to); messages (any / contains a keyword as a whole word / exactly a keyword, case and end punctuation ignored); days and a time window (crossing midnight belongs to the start day; from = to = all day); repeat to the same sender (every message, 1 h, 6 h, 24 h, never again). Rules are tried top to bottom, the first that fits answers. |
> | Fixed limits (no setting lifts them) | ≤ 20 replies an hour per account, ≤ 1 per chat a minute (against loops with another auto-replier), nothing for messages older than 1 h (history fetched after a long offline time). |
> | Never answered | Own messages, Saved Messages, bots, Telegram service notifications (777000), deleted / anonymous senders, channels, groups you cannot write to, secret chats, service messages, scheduled-message pushes, sponsored messages. Muted chats are skipped by default. |
> | When | Default "Only when I'm not using the app" (`ApplicationLoader.mainInterfacePaused` or screen off). Replies need the app running and online: nothing is answered while it is killed or offline. |
> | Storage | `retro_auto_reply` prefs: rules shared by all accounts; cooldowns per Telegram user id (entries older than a day dropped unless the rule is "never again"). Editing or deleting a rule clears its cooldowns. |
> | Off by default | Turning it on shows a warning that automatic messages can look like spam and Telegram may limit the account. |
> | Telegram Business | Premium users get a link to Telegram's own server-side away message (`AwayMessagesActivity`), which also works with the phone off. Both can be on: they do not know about each other. |
>
> Known gaps / to check on a device: replies are text only; forum topics rely on the server putting a reply in the replied
> message's topic; an account that is not the active one answers only while its connection is up (as with its notifications).

> **WP 6.4 (voice changer): written, DSP unit tests (`VoiceEffectTest`: pitch lands on the expected frequency, output
> independent of buffer sizes, silence stays silent, echo timing, band limits, no wrap-around on loud input), not run on a
> device, CPU not measured on the SM6375 yet.** Built without a device spec; no Graph Messenger code, resources or strings used.
>
> Code: `app.retrogram.graph` (`VoiceEffect` = the DSP, plain Java; `VoiceChanger` = settings and the factory the
> recorders call; `VoiceChangerSettingsActivity` = settings, effect list, record-and-play test, chat menu chooser).
>
> | Decision | Choice |
> | :--- | :--- |
> | Where | On the 48 kHz mono 16-bit PCM before Opus, in both recorders: `MediaController.recordRunnable` (classic, before the waveform is taken) and NagramX's `AudioCapture.encodeFrame` (after RNNoise). One effect instance per recording (created where the `AudioRecord` is made; a resumed recording starts a fresh one). |
> | Preview | Comes free: the effect is in the file, so Telegram's own lock → stop → listen preview plays it. The settings page also has a test that records up to 5 s and plays it back (nothing saved or sent). |
> | Effects | None, Higher (×1.4), Chipmunk (×1.8), Lower (×0.75), Giant (×0.55): delay-line pitch shifter, two taps half a 42 ms window apart with complementary raised-cosine gains (formants move with the pitch). Robot: 55 Hz ring modulator + 5 ms comb. Echo: 220 ms, 45 % feedback. Old radio: 500–3000 Hz band-pass (RBJ biquads) + drive. Soft limiter instead of hard clipping. |
> | Java, not native | The work is a few multiply-adds per sample at 48 kHz on a background thread; port to C beside `audio.c` only if the Phase 7 measurement says so. |
> | UI | Settings → Retrogram → Voice changer (off by default). While on, the chat ⋮ menu has "Voice effect" (chats where you may send voice), which picks the effect and confirms with a bulletin. |
> | Not changed | Round video messages, voice chats / calls, audio files. |

> **WP 6.6 (special contacts / change log): written, unit tests for the change detection and the log (`ContactWatchTest`),
> not run on a device.** Built without a device spec; no Graph Messenger code, resources or strings used.
>
> Code: `app.retrogram.graph` (`ContactWatchState` = last known profile per person and change detection; `ContactWatchLog` =
> capped log and its file format; `ContactWatch` = settings, hooks, storage, notifications; `ContactWatchActivity` = settings
> and log, or one person's log; `ContactWatchListActivity` = watched people; `ContactWatchUi` = chat menu entry).
>
> | Decision | Choice |
> | :--- | :--- |
> | What is logged | Name, username, profile photo (set / changed / removed or hidden), phone, online / offline transitions. Not bio (needs `users.getFullUser`, i.e. polling). |
> | Source | Push only, nothing polled: `MessagesController.putUser` (server objects, not the cache, UI thread), and the main-thread handlers of `updateUserStatus`, `updateUserName`, `updateUserPhoto`, `updateUserPhone`. A contact's name is taken only from `updateUserName`, because the user object carries the name you saved. "Last seen recently" statuses (privacy) say nothing. Min users give only what they carry. |
> | Baseline | The first value seen of each field logs nothing; adding a person takes the cached profile as baseline; online state is not stored, so the first status after a restart is a new baseline. An empty name or phone counts as unknown (privacy), a missing photo as "removed or hid". |
> | Storage | `retro_contact_watch` prefs: watched set and last known profiles per Telegram user id; the log in `files/retro_contact_watch_<user id>.log`, one line per entry, appended on `Utilities.globalQueue`, capped at 2000 entries. Stopping watching keeps the person's log; the page's delete button clears it. |
> | Notifications | Own channel "Contact watch". Profile changes on by default, coming online off. Never for hidden or locked chats (WP 6.1 / 6.2). Tapping opens the chat. |
> | UI | Settings → Retrogram → Contact watch (off by default): switch, watched people, notification switches, the log (newest first, 500 shown, tap → profile). While on, a private chat's ⋮ menu has "Watch changes" / "Stop watching", with a bulletin linking to that person's log. Drawer item "Contact watch" (hidden by default; enable it in the sidebar manager). |

> **WP 6.5 (download manager): written, unit tests for the rules and the pause / resume planning (`DownloadPolicyTest`),
> not run on a device.** Built without a device spec; no Graph Messenger code, resources or strings used.
>
> Code: `app.retrogram.graph` (`DownloadPolicy` = rules and planning, plain Java; `DownloadManager` = settings, network and
> clock watching, enforcement, user actions; `DownloadManagerActivity` = the screen).
>
> | Decision | Choice |
> | :--- | :--- |
> | List | Telegram's own manual-download list (`DownloadController.downloadingFiles` / `recentDownloadingFiles`: files you tapped to download, kept in `downloading_documents` across restarts). No second queue. Auto-download is left to Telegram's data settings. |
> | Pause / resume / cancel | Pause = `FileLoader.cancelLoadFile(document)` (keeps the partial file; the item stays in the list), resume = `FileLoader.loadFile(document, message, PRIORITY_NORMAL, 0)`, cancel / delete = `DownloadController.deleteRecentFiles` (stops, deletes the file, drops the row). Pause all / resume all. |
> | Rules | "Only on Wi-Fi" (Wi-Fi or Ethernet transport, `ConnectivityManager.registerDefaultNetworkCallback`) and "Only at certain hours" (window, may cross midnight; checked every 30 s while on). While a rule says no, running downloads are paused and remembered as held (per Telegram user id, stored); when it allows, only held ones resume, never ones you paused. A download started while a rule says no is held at once with a bulletin; resuming one by hand in the manager lets it through ("Download now"). |
> | Saving | "Save to device" / "Save all to device" use `MediaController.saveFilesFromMessages` (photos and videos to the gallery, other files to Downloads), as Telegram's multi-select save does. |
> | Where | Settings → Retrogram → Download manager, and a drawer item (hidden by default, enable in the sidebar manager). Telegram's own downloads tab in search keeps working on the same list. |
> | Limits | Downloads run only while the app runs (a night window needs the app alive, e.g. NagramX's keep-alive). Only documents (the list Telegram keeps): photos opened in chats are not listed. No per-file priority or speed limit. |

> **WP 6.8 (chat categories) and favorite chats: written (2026-12-10), unit tests for the pure rules (`ChatCategoryRulesTest`,
> run locally with JUnit), not compiled outside CI, not run on a device.** Built without a device spec; no Graph Messenger
> code, resources or strings used. Favorite chats come from Plus Messenger's "Favorites" tab (its store listing: "separated
> tabs for chats: users, groups, channels, bots, favorites, unread, admin"); NagramX already has every other tab on that list
> as built-in local folders.
>
> **Compared with folders (the question this WP asked):** NagramX's built-in local folders cover the type tabs (users, groups,
> channels, bots, unread, admin ...), and Telegram folders cover hand-picked chats. What a "category" adds over a Telegram
> folder is that it lives only on this device: no folder count limit (10 / 20 with Premium), no chats-per-folder limit
> (100 / 200), nothing sent to the server or synced to other devices. That is the gap this WP fills, and nothing more.
>
> Code: `app.retrogram.graph` (`ChatCategoryRules` = types, ids, add / remove rules, plain Java; `ChatCategories` = creating a
> category, the favorites toggle, the folder-list subtitle). Hooks are one-liners in `FiltersSetupActivity`,
> `FilterCreateActivity`, `UsersSelectActivity`, `DialogsActivity`, `ChatActivity`, `ProfileActivity` and NagramX's
> `LocalFolderHelper`.
>
> | Topic | Retrogram's choice |
> | :--- | :--- |
> | Storage | A NagramX local folder (`DialogFilter.local`, row in `dialog_filter_neko`, chats in `dialog_filter_pin_v2` / `dialog_filter_ep`), so tabs, unread counts, reordering and "Add to folder" already work. Category `type` = 40, ids 2000–9999; favorites `type` = 26 (`DIALOG_FILTER_TYPE_FAVS`, unused by NagramX), id 1900. `LocalFolderHelper.ensureLocalFilters` skips both types, so the recipe rebuild never deletes them; the server folder sync already skips local folders. |
> | Creating / editing | Chat folders → "Create a local category" (always shown, no limit) opens Telegram's own folder editor: name, icon, chat types, included / excluded chats, tag colour. The chat picker has no cap and shows a plain count. No "Share folder" section (a local folder cannot have invite links). Long-press on its tab → Edit works (built-in local folders still cannot be edited). |
> | Favorite chats | "Add to favorite chats" / "Remove from favorite chats" in the chat list selection menu (⋮, works on several chats; "Remove" when all selected are favorites) and in a chat's ⋮ menu. The list is created on the first add, named "Favorites" with the star icon, and deleted when its last chat leaves, so the tab only exists while it has something. It can be edited like any category (adding chat types to it makes "Remove" exclude the chat instead). Switch: Settings → Retrogram → Favorite chats (on by default; it only adds menu items). |
> | Limits | Per account and per device; no cloud copy (NagramX's settings sync does not carry folder rows). Secret chats cannot be in a category (folders drop them when read back), so they are skipped by the toggle. |
> | Settings | Settings → Retrogram: "Chat categories" (opens Chat folders) and the Favorite chats switch, with an info line. |

## Step 2 — Build (each behind a toggle: Settings → Retrogram → Graph features, default off)

Verified against NagramXF (grep for the names in the first column returned nothing in `src/main`):
auto-reply, voice changer and per-chat lock do not exist. The only "hidden chats" strings are Telegram's own
community section (`CommunitySectionHiddenChats`) and the exteraGram Feed integration, which are unrelated to
Graph-style hidden chats.

| WP | Feature | Design | Size | Notes / hooks |
| :--- | :--- | :--- | :--- | :--- |
| 6.1 | **Per-chat lock** | Store a set of locked `dialogId` per account in `app.retrogram.graph.ChatLockStore` (encrypted via Android Keystore-backed `EncryptedSharedPreferences` or the app's existing `SharedConfig` passcode hash, not plain prefs). On opening `ChatActivity` for a locked dialog show a passcode/biometric gate (reuse `PasscodeView`) before `presentFragment` completes; re-lock after timeout/app background. | L | Hook points: `LaunchActivity.presentFragment`, notification tap intents, share targets, widgets. Notification previews of locked chats are redacted. Does **not** encrypt message storage; document that honestly. |
| 6.2 | **Hidden chats** | `HiddenDialogs` set; filter in `MessagesController` dialog lists / `DialogsAdapter` / search / forward & share lists; reveal by passcode or gesture on the drawer header; notifications suppressed or redacted via `NotificationsController`. | L | Interaction with folders, archive, pinned order, and unread badges must be defined in the spec. Must still receive messages. |
| 6.3 | **Auto-reply** | Rules (per chat type: private/group, schedule, keyword, once per sender per N hours) in a local DB; sender goes through the normal `SendMessagesHelper` path; global rate limit + "only when away" flag; never replies in groups unless explicitly enabled. | L | Telegram also has server-side "quick replies / away message" for Business accounts (`QuickRepliesSettingsActivity` exists): compare in the spec; for Premium users prefer reusing the business feature and only build the local one for the rest. Account-restriction risk: off by default, banner at enable time. |
| 6.4 | **Voice changer** | DSP on the recorded PCM before Opus encode: pitch shift (WSOLA/phase vocoder), robot (ring modulator), echo. Preview before send. Implement in native code beside `audio.c` (`jni/audio.c`, `genann` already there) or in Kotlin first and port if CPU-bound. | L | Hook: `MediaController` recording → `AudioRecorderSettingsActivity` for the setting. Validate CPU on SM6375 (Phase 7). |
| 6.5 | **Download manager** | `DownloadsActivity` listing `FileLoader` operations (queue, pause/resume, cancel), Wi-Fi-only and scheduled downloads, bulk save to Downloads (SAF/MediaStore). | XL | Builds on `DownloadController` and `FileLoader` (both in `org/telegram/messenger`); pause/resume needs checking what `FileLoader` supports; add a drawer entry. |
| 6.6 | **Special contacts / change log** | Watch `updateUserStatus`, `updateUserName`, photo and phone updates for a chosen set; local log (SQLite) and optional notification; screen from the drawer. | M | Subscribe via `NotificationCenter` events (`updateInterfaces` flags `UPDATE_MASK_STATUS/NAME/AVATAR/PHONE`) rather than polling. Only sees what Telegram already sends for users you share a chat with. |
| 6.7 | Ghost-mode drawer toggle | Reuse NagramXF `GhostModeActivity` (already in the drawer as `nkbtnGhostMode`); add the one-tap toggle if the spec shows one. | S | **Reuse, nothing to build (2026-12-09):** the drawer row is already a one-tap toggle ("Enable / Disable ghost mode", `MainMenuActions.toggleGhostMode`); long-press opens `GhostModeActivity`. |
| 6.8 | Chat categories | Compare with folders; build only if different (spec). | M | **Built (2026-12-10):** device-only folders with no folder or chat limit, plus favorite chats (see Status). |
| 6.9 | Profile photo download / full-size viewer | Check `PhotoViewer` save action for avatars first. | S | **Reuse, nothing to build (2026-12-09):** tapping a profile photo opens it full size in `PhotoViewer` (all photos, swipe between them, date and DC in the subtitle) with ⋮ > Save to gallery (`gallery_menu_save`, avatars included) and the gallery button; both are hidden only when the peer forbids saving. |
| 6.10 | Graph-style theme presets | Only if spec shows unique ones; ship as normal `.attheme` assets. | S | |

Reuse as-is (no work beyond toggles/doc): 10 accounts, themes, player, ghost mode, anti-delete/edit history, forward without quote.

Each built feature needs: a toggle, a unit/instrumentation test for the core logic (lock store, hidden filter,
auto-reply rule matcher + rate limiter, DSP golden-file test, watcher), and a line in the PR-review checklist:
*"Implemented from `docs/graph-spec/…`; no Graph code or assets copied."*

## Acceptance
Every row in `docs/graph-spec/` is reused / built / consciously rejected; each built one has toggle + test;
no network call to third-party analytics or ad hosts (check with `NetworkSecurityConfig` allow-list and a proxy capture).
