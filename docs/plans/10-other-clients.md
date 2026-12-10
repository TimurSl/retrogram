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

## WP O.4 — Small tweaks (done, pure rules unit-tested, built in CI, not run on a device)

`app.retrogram.tweaks.RetroTweaks`, pure parts in `TweakRules` (`TweakRulesTest`):

| Switch | Default | Hook | What |
| :--- | :--- | :--- | :--- |
| `RetroRememberPollSettings` | on | `PollCreateActivity` constructor and send | a new poll starts with the last poll's anonymous / multiple / quiz switches; only switches the screen showed are saved; channels stay anonymous; a forced quiz or plain poll wins |
| `RetroSortAlbumsBySize` | off | `MediaController.loadGalleryPhotosAlbums` | attach-menu albums by photo count; "All" and camera albums first |
| `RetroConfirmReactionsNotJoined` | off | `ChatActivity.selectReaction` | first reaction in a group or channel you are not in asks first (once per chat until restart); paid star reactions keep Telegram's own sheet |
| `RetroConfirmBanFromLog` | on | `ChannelAdminLogActivity` `OPTION_BAN` | "Ban member" asks before acting |

Checked and dropped (NagramX has them): select all chats, call confirmation, link-open
confirmation, hide phone number, proxy off while a VPN is on, proxy import from clipboard,
hide keyboard on scroll, disable pull-to-next-channel.

## WP O.5 — Snooze chats (done, rules unit-tested, built in CI, not run on a device)

`app.retrogram.tweaks.ChatSnooze`, pure parts in `SnoozeRules` (`SnoozeRulesTest`). Switch
`RetroChatSnooze` (on). Chat list > select chats > ⋮ > Snooze > 1 hour / 3 hours / 8 hours /
1 day / 1 week: the chats are muted with Telegram's own timed mute (`muteUntil`) and moved to the
archive; the end time is kept per account (`retro_snoozed_chats` in the main settings).
When the time is up, `check()` moves each chat that is still archived back to the main list:
on a UI-thread timer while the app runs, else from `DialogsActivity.onResume`. A chat that is not
in the loaded list waits; an entry whose chat is gone for a week is dropped. Not offered for
Saved Messages or inside the archive.

## WP O.6 — Shot and Quote photo (written, pure parts unit-tested, not run on a device)

`app.retrogram.shot`. In a chat, select messages > ⋮ > **Shot** or **Quote photo** (also in a single
message's menu while `RetroShotInMessageMenu` is on; never offered in secret or protected chats).
Both open `ShotActivity`: a live preview of every page (tap a side to turn pages), all options
below, and Send / Send as file / Save to gallery / Share. Choices are kept per mode in the
`retro_shot` preferences; Settings > Retrogram has the two defaults pages.

- **Shot** (as AyuGram Desktop's Message Shot): copies of the messages (so hiding reactions or
  replies and revealing spoilers never change the chat) drawn by the chat's own `ChatMessageCell`s in
  the chat's theme, on an off-screen stage attached to the screen so pictures load, then cut to
  what they cover (`MessageShotRenderer`). Options: messages per page (albums never split), background
  (chat wallpaper, colour, photo, GIF, transparent) with darkening and padding, scale, time, date
  separators, reactions, replies, admin titles, avatars, reveal spoilers. AyuGram's theme picker is not
  ported (Android cells share the app's paints).
- **Quote photo** (as the Quotly bot, LyoSU/quote-bot with LyoSU/quote-api): `QuoteBuilder` turns the
  messages into what `QuoteRenderer` draws (glass and classic styles, Telegram name colours, replies,
  forwards, photos, stickers, round videos, voice waveforms, files, music, spoilers); `ShotCompose` makes
  the bot's outputs: a 512 px sticker with the 75 px strip (WebP, sent as a sticker; too tall becomes a
  PNG), a transparent PNG, a picture with margin, soft shadow and signature, or a 720×1280 story.
  Options: type, style, bubble colour in the bot's syntax (`QuoteColor`: names, hex, `a/b`, `//x`,
  random), scale, messages per page, include reply, media show / crop / hide, forwards as their author,
  avatars, admin titles, reveal spoilers, and for pictures the background (bubble colours, colour, photo,
  GIF, transparent), margin and signature. No "@QuotLyBot" mark: the signature is the user's own (empty
  by default). Custom emoji are drawn as plain emoji.
- A GIF background makes an animated GIF (`GifEncoder`, median-cut palette, ≤720 px, ≤120 frames).
- Tests: `QuoteColorTest`, `ShotPagingTest`, `GifEncoderTest`; `RetroConfigTest` for the switch.
- Touches `ChatActivity` (selection and message menu entries, `retroSetupShotCell`, `retroAdminRank`,
  `retroIsOwner`, `retroSendShotFiles`) and `ChatMessageCell` (`retroHideTime`).

## Candidates not done yet

- Custom pull-down action in the chat list (NagramX only has "open archive on pull").
- Auto-dismiss deleted accounts from join requests.
