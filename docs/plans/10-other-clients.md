# Feature track — ideas from other open-source Telegram clients

Once the Graph Messenger list (Phase 6) was covered, other open-source clients were surveyed
for features NagramXF does not already have. Only feature lists, READMEs and public
descriptions were read; **no code was copied** from any of them. Everything below is
written from scratch in `app.retrogram.*`, with one-line hooks in upstream files.

## Clients surveyed (2026-12)

| Client | Base, licence | Notes |
| :--- | :--- | :--- |
| Inugram (`teidesu/inugram`) | patchset on Telegram for Android, MIT | long `FEATURES.md`; source of the link cleaner and the screen-lock confirmation |
| Momogram (`im030/Momogram`) | Nekogram-based, GPL-3.0 | link cleaning, ghost mode, many items NagramX already has |
| Plus Messenger | Telegram fork | Favorites tab (done as WP 6.8's favorite chats) |
| iMe | Telegram fork | folders, hidden chats (already in Retrogram / NagramX) |
| KangramX | archived in 2021 | nothing new |
| AyuGramX | Telegram-X based | ghost mode and message history, both already in NagramX |
| ulu (web) | web client | snooze, auto-archiver (candidates below) |

Checked and dropped because NagramX already has them: hiding blocked users' messages
(`NekoConfig.ignoreBlocked`), the x.com → fixupx preview switch (`NaConfig.fixLinkPreview`),
ghost mode, deleted-message history.

## WP O.1 — Link cleaner (done, built in CI, not run on a device)

`app.retrogram.links.LinkCleaner` (pure Java, `LinkCleanerTest`) removes tracking from links:

- global keys (`fbclid`, `gclid`, `utm_*`, ...) and per-host keys (YouTube `si`, Spotify `si`,
  X `s`/`t`, Instagram `igsh`, TikTok, Reddit, Amazon `pd_rd_*`, AliExpress, LinkedIn, ...);
- unwraps redirect links (Facebook `l.php`, Google `/url`, YouTube `/redirect`, VK `away.php`,
  Outlook safe links, Steam link filter, ...) to their http(s) target, up to three levels;
- keeps parameter order and the `#fragment`, and leaves the link untouched when nothing changes.

`LinkCleanerUi` hooks:

| Hook | Switch | What |
| :--- | :--- | :--- |
| `ChatActivityEnterView.processSendingText` | `RetroCleanLinksOnSend` (on) | links in an outgoing message, including text-link targets |
| `Browser.openUrl` | `RetroCleanLinksOnOpen` (on) | a tapped link is cleaned and unwrapped before it opens |
| `ChatActivity` link preview request | NagramX `fixLinkPreview` | preview of an X / Twitter status is asked for `fixupx.com` without the remote rule list (Retrogram turns remote metadata off) |

## WP O.2 — Confirm with screen lock (done, built in CI, not run on a device)

`app.retrogram.RetroConfirm`: after Telegram's own "Are you sure?" dialog the system prompt asks
for a fingerprint / face or the device PIN, pattern or password (`BIOMETRIC_WEAK |
DEVICE_CREDENTIAL`). Cancel = nothing happens. Switch `RetroConfirmDestructive`, **off** by default.

| Hook | What |
| :--- | :--- |
| `AlertsCreator.createClearOrDeleteDialogAlert` (full variant) | delete chat, leave group or channel, clear history; not for clearing a public channel's cache |
| `AlertsCreator.createClearOrDeleteDialogsAlert` | the same for several selected chats; not when only caches are cleared |
| `LogoutActivity.showLogOutDialog` | log out |

The callback is wrapped once (`Guarded`) and the method re-calls itself with it, because the
original callback is captured by lambdas and cannot be reassigned. On a device with no screen
lock the action goes ahead after Telegram's dialog, as without the switch.

## WP O.3 — Scroll long chat titles (done, built in CI, not run on a device)

Switch `RetroScrollLongTitles` (off): `ChatAvatarContainer` turns on `SimpleTextView`'s existing
"scroll text that does not fit" for the title, which Telegram only uses for centred headers.

## Candidates not done yet

- Custom pull-down action in the chat list (NagramX only has "open archive on pull").
- Snooze a chat (mute and archive until a time, then bring it back).
- Auto-dismiss deleted accounts from join requests.
