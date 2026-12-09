# Feature track — UniGif GIF provider (HTTP)

**Goal:** a setting that reroutes the GIF panel from Telegram's GIF bot (`@gif`, backed by KLIPY) to a
self-hosted **UniGif** server over its HTTP API, plus an "Add to UniGif" action that uploads a GIF file to that
server. Independent of the UI phases; it can be built any time after WP 0.5 (`RetroConfig` pattern exists).

Nothing in this file has been built or run. WP U.0 was completed by code reading only. Line numbers are from the tree at commit `738213b8` and will drift.
Items marked **verify** were inferred from reading code and must be confirmed in the spike (WP U.0) before the
WPs that depend on them.

## Decisions (agreed with the owner)

| # | Decision |
| :--- | :--- |
| D1 | Two providers in one selector: **KLIPY (`@gif`)**, the default and today's behaviour, and **UniGif**. |
| D2 | UniGif is reached by **direct HTTP** from the client, not through an inline bot. (A bot may be added later as a third option; out of scope here.) |
| D3 | The server URL is **user-entered**; there is no default host. The API key is **one per user**, entered in settings. |
| D4 | While UniGif is selected, **"Add to UniGif" replaces "Save to GIFs"** everywhere "Save to GIFs" appears. |
| D5 | Add uploads **the file itself with no tags** (it lands in Unsorted on the server). No tag prompt. |
| D6 | The panel's first tab is the **UniGif library sorted by use** (`sort=used`). Telegram's saved GIFs are not shown in UniGif mode. They are not deleted; switching back to KLIPY shows them again. |
| D7 | The **emoji category tabs are hidden** in UniGif mode (the library is hashtag-based). |
| D8 | A **hashtag suggestion row** appears while typing in the GIF search field. |

Proposed, not yet confirmed by the owner (defaults used below; each is one line to change):

| # | Proposal |
| :--- | :--- |
| P1 | The second tab ("trending" slot) shows the library sorted by **newest** (`sort=new`), because "used" is already the first tab. Alternative: hide the tab. |
| P2 | "Delete" in the GIF preview menu on a library item calls `DELETE /gifs/{id}` (move to trash) and is shown only when the key has the `delete` scope. |
| P3 | The setting is **global**, not per Telegram account. |

## How the GIF panel works today (what we hook into)

| Fact | Where |
| :--- | :--- |
| There is no KLIPY code or key in the client. Search is `messages.getInlineBotResults` sent to the user named in `MessagesController.gifSearchBot` (default `"gif"`, overwritten from server config). | `MessagesController.java:579, 1725, 5859`; `EmojiView.java:9074` |
| The panel has two adapters of one class: `gifAdapter = new GifAdapter(context, true)` (recent documents, then a "Featured" header, then trending results) and `gifSearchAdapter = new GifAdapter(context)` (search and emoji-tab results). | `EmojiView.java:2085–2086`, class at `8747` |
| Both adapters hold results as `ArrayList<TLRPC.BotInlineResult>` and bind cells with `ContextLinkCell.setLink(result, bot, …)`; recents are `TLRPC.Document`s bound with `setGif`. | `EmojiView.java:8759, 8847–8851` |
| All network search goes through one method: `GifAdapter.search(query, offset, searchUser, isEmoji, cache)`; the response lands in `processResponse(…)`, which fills `results`, sets `nextSearchOffset` and `searchEndReached`. | `EmojiView.java:9018–9160` |
| Paging: `checkGifSearchFieldScroll` calls `search(lastSearchImageString, nextSearchOffset, …)` when the last visible item is within 5 of the end. | `EmojiView.java:5503–5512` |
| Results are cached in memory (`gifCache`) and on disk (`MessagesStorage.saveBotCache`) under the key `"gif_search_" + query + "_" + offset`. | `EmojiView.java:9048, 9107–9110` |
| `GifSearchPreloader` pre-fetches neighbouring emoji tabs with its own copy of the bot request. | `EmojiView.java:9161–9214` |
| Tabs are built in `updateGifTabs()`: recent (only if `recentGifs` is non-empty), trending (unless `NaConfig.disableFeaturedGifs`), then one tab per `MessagesController.gifSearchEmojies`. | `EmojiView.java:5838–5894` |
| The search field has its own emoji category strip (`categoriesListView`) with `recent` / `trending` / emoji categories. | `EmojiView.java:982–1047` |
| Grid cell size comes from `result.document` attributes, else `result.content.attributes`, else `result.thumb.attributes` (`TL_documentAttributeImageSize` or `TL_documentAttributeVideo`). | `EmojiView.java:9233–9303` |
| Tapping a result calls `delegate.onGifSelected(view, result, query, bot, …)`. In `ChatActivityEnterView` a `BotInlineResult` is sent with `params = {id, query_id, force_gif}` through `SendMessagesHelper.prepareSendingBotContextResult`. | `EmojiView.java:2097–2126`; `ChatActivityEnterView.java:13729–13750` |
| **`query_id` in the params makes the send a `messages.sendInlineBotResult`** (message type 9), i.e. Telegram's server sends the bot's result. A synthetic result has no valid `query_id`, so this path cannot be used as is. | `SendMessagesHelper.java:4828–5041, 6734` |
| Without `query_id`, a result of class `TL_botInlineResult` (not `TL_botInlineMediaResult`) with `type = "gif"` and a `content` URL is turned into a `TL_document` (`video/mp4` + `TL_documentAttributeAnimated` when the path ends in `mp4`) and sent with `path = cached file or the URL`. A path starting with `http` is downloaded by `ImageLoader.loadHttpFile(url, "gif", …)` and then uploaded. | `SendMessagesHelper.java:10501–10545, 10749–10766, 7058–7061`; `ImageLoader.java:3869` |
| After a successful send, the uploaded document is stored by `originalPath` (`putSentFile(originalPath, document, 2 or 1, …)`); `prepareSendingBotContextResult` sets `originalPath = result.content.url`. | `SendMessagesHelper.java:10701–10703, 9105–9118` |
| `ContextLinkCell` loads a GIF result from `inlineResult.content` / `thumb` **only when they are `TL_webDocument`**, through Telegram's web-file proxy (`WebFile`, needs a server-signed `access_hash`). A `TL_webDocumentNoProxy` content leaves `webDocument`, `webFile` and `urlLocation` all null, so nothing is drawn. | `ContextLinkCell.java:260–296, 327, 374–377` |
| "Save to GIFs" appears in: the message context menu (two branches) and its handler; the media viewer menu; the admin log; the GIF long-press preview. | `ChatActivity.java:50905, 50940, 36497–36504`; `PhotoViewer.java:5699–5713`; `ChannelAdminLogActivity.java:2280`; `ContentPreviewViewer.java:1103–1113, 1139–1142` |
| Other screens that search the GIF bot (not the main panel): attach-menu photo picker, story sticker sheet, story gallery. | `PhotoPickerActivity.java:1677–1714`; `EmojiBottomSheet.java:476–501`; `GalleryListView.java:1924–1951` |
| Fork settings: `RetroConfig` (Kotlin object of `ConfigItem`s in the `nkmrcfg` prefs) and `RetrogramSettingsActivity` (a `CellGroup` of `ConfigCell*` rows). String-valued keys with a dialog editor already exist (`ConfigCellTextDetail` + `showConfigDialog`, used for the LLM API key and URL). | `app/retrogram/RetroConfig.kt`; `tw/nekomimi/nekogram/settings/RetrogramSettingsActivity.java`; `NekoTranslatorSettingsActivity.java:144–174` |
| OkHttp 5.3.2 and Gson 2.13.2 are already dependencies. Cleartext HTTP is allowed app-wide (`usesCleartextTraffic="true"`). | `TMessagesProj/build.gradle:385, 412`; `AndroidManifest.xml:125` |

> Correction to what was said in chat earlier: sending a UniGif result does **not** work with the unchanged
> send path, because of `query_id` (row 8 above). WP U.6 handles it.

## UniGif API used

Base URL = the user-entered server URL without a trailing slash. Every call sends
`Authorization: Bearer <key>`. Media URLs (`/m/{id}/{variant}`) are public and are fetched **without** the header.
Relative URLs in responses are resolved against the base URL.

| Client action | Request | Scope | Notes |
| :--- | :--- | :--- | :--- |
| Test connection | `GET /me` | any | Show `name`, `scopes`; warn when `read` or `upload` is missing. |
| First tab (library by use) | `GET /gifs?sort=used&status=ready&limit=50&cursor=…` | read | |
| Second tab (newest, P1) | `GET /gifs?sort=new&status=ready&limit=50&cursor=…` | read | |
| Search | `GET /gifs?q=<text>&status=ready&limit=50&cursor=…` | read | `q` is passed as typed: words are AND-ed hashtags, the last word is a prefix, `-word` excludes. |
| Hashtag suggestions | `GET /tags?q=<last word>&sort=popular&limit=20` | read | Empty field: `GET /tags/suggest?limit=12` → `recent`. |
| Usage ping after send | `POST /gifs/{id}/use` | read | Fire-and-forget; errors are ignored. |
| Add to UniGif | `POST /gifs?source=telegram&source_id=<document id>&wait=0`, raw body, `Content-Type: video/mp4` (or `image/gif`) | upload | `200` + `duplicate: true` = already in library; `201` = created. `wait=0` so the call returns as soon as the bytes are stored. |
| Delete (P2) | `DELETE /gifs/{id}` | delete | Moves to the server's trash. |

Error model: non-2xx responses are `application/problem+json` with `code` and `detail`. The client maps `code` to a
string (table in WP U.2) and shows `detail` only in the "Test connection" result. `429` carries `Retry-After`.

Fields read from a `Gif`: `id`, `status`, `tags`, `width`, `height`, `duration_ms`, `media.mp4.{url,width,height,bytes}`,
`media.preview_mp4.url`, `media.poster.url`. Items with `media == null` or `media.mp4 == null` are skipped.

## New code layout

All new classes go in package `app.retrogram.unigif` under `TMessagesProj/src/main/java/app/retrogram/unigif/`
(Java, to match the files they are called from). Upstream files get only short guarded hooks
(`if (UnigifConfig.isActive()) …`), per the "hook, don't revert" convention in `README.md`.

| Class | Responsibility |
| :--- | :--- |
| `UnigifConfig` | Reads the three `RetroConfig` items; `isActive()` = provider is UniGif **and** URL and key are non-empty; `baseUrl()` normalised. |
| `UnigifClient` | OkHttp calls, JSON parsing (Gson), error mapping. No Android UI imports, so it can be unit-tested on the JVM. |
| `UnigifModels` | Plain data classes: `Gif`, `GifPage`, `Tag`, `Me`, `UnigifError`. |
| `UnigifResults` | Converts `Gif` → `TLRPC.TL_botInlineResult`; recognises a UniGif result (`id` prefix `ugf:`); builds the wrapper `messages_BotResults`. |
| `UnigifSender` | Send path for a UniGif result (WP U.6). |
| `UnigifUploader` | "Add to UniGif": resolve the file, download from Telegram if needed, upload, bulletin (WP U.7). |
| `UnigifTagSuggestView` | The horizontal hashtag chip row under the search field (WP U.5). |

## Work packages

### WP U.0 — Spike: rendering and sending a synthetic result (S) — DONE (code reading only)

Done by reading the code at the current tree; **no build was run and nothing was tried on a device or emulator.**
Each decision below says whether it rests on code alone. The "still to confirm on a device" list at the end is
the part that needs a real run, and U.4/U.6 should treat it as their first acceptance step.

**1. Rendering in the grid: Option A, with an explicit animation type (not an `.mp4` suffix).**
- `ContextLinkCell` only handles `TL_webDocument` (`:261`). `TL_webDocumentNoProxy` is a separate class, so for it
  `webDocument`, `webFile` and `urlLocation` all stay null and the cell draws nothing. The hook is needed, as planned.
- `ImageLocation.getForPath(url)` with an `http` URL is loaded by `ImageLoader.HttpImageTask` (plain
  `HttpURLConnection`, no auth header, 5 s timeouts, redirects followed). That suits the public `/m/…` URLs.
- Whether the result is decoded as an animation is decided at `ImageLoader.java:3165–3176`: by
  `imageLocation.imageType == IMAGE_TYPE_ANIMATION`, or else by `getHttpUrlExtension(path)` being `mp4`/`webm`/`gif`.
  **`getHttpUrlExtension` looks at the last path segment only** (`Uri.getLastPathSegment()`), so a `#.mp4` or `?.mp4`
  suffix does **not** work, and a segment such as `mp4` (no dot) falls back to the default `jpg`. This replaces the
  "`#.mp4` extension guard" idea in WP U.3.
- Decision: the hook builds `ImageLocation.getForPath(thumbUrl)` and sets `location.imageType =
  FileLoader.IMAGE_TYPE_ANIMATION` itself (the same thing `ContextLinkCell.java:369` and
  `ContentPreviewViewer.java:1937` already do for documents). It does not depend on the URL shape.
  The decode step (`AnimatedFileDrawable`, `ImageLoader.java:1048`) takes a file path, so the `.jpg` cache-file name
  that `getHttpUrlExtension(…, "jpg")` gives should not matter; that is **unconfirmed** (see list).
- Options B and C stay as fallbacks if the on-device check fails.

**2. Sending: the `http` path does not work for normal chats, so the sender pre-downloads (the fallback).**
- In `SendMessagesHelper.sendMessage`, the unencrypted document branches hard-code `boolean http = false`
  (`:3542`, `:5928`) and never set `delayedMessage.httpLocation` for documents. `attachPath` is set to the URL
  (`:5060`) and the type-2 upload then calls `uploadFile(attachPath, …)` on it (`:7075–7078`), which is not a file.
  So a synthetic result with an `http` content URL would fail to upload in private chats, groups and channels.
- `httpLocation` is set only in the secret-chat branch (`:6590`); that route downloads through `loadHttpFile` and then
  re-reads the file as `MD5(url) + ".gif"` (`:1475`), which is the wrong extension for an MP4. Not worth relying on.
- Decision: **`UnigifSender` downloads `media.mp4` itself** before calling `prepareSendingBotContextResult`, saving it
  to exactly `FileLoader.getDirectory(MEDIA_DIR_CACHE)/MD5(content.url) + ext`. `prepareSendingBotContextResult`
  already looks for that file first (`:10501–10511`); on a hit it uses the local path, so the document branch, the
  secret-chat branch and the thumbnail step (`createVideoThumbnail` on a local file) all take their normal local-file
  routes. `ext` must be what the code computes: `"." + getHttpUrlExtension(url, null)` when the last segment has a
  short extension, else `FileLoader.getExtensionByMimeType("video/mp4")` = `".mp4"`. The sender should use the same
  expression rather than hard-coding. `finalPath.endsWith("mp4")` (`:10529`) then holds, so the document gets
  `video/mp4` + `TL_documentAttributeAnimated`.
- The download is the user's own server over OkHttp (`UnigifClient`), with the progress shown as a normal pending
  message only after the file is in place (the message appears when the download finishes).
- `params` must be a non-null map: `params.put("originalPath", result.content.url)` is skipped when it is null
  (`:10699`), and that value is the key of the sent-file cache that makes the second send of a GIF free.
- Cache lookup for U.6 step 2.1: the sent-file row is written with type **2** for a GIF sent as animated MP4
  (`SendMessagesHelper.java:9109`) and type 1 otherwise, keyed by `MD5(originalPath)`; read it with
  `MessagesStorage.getSentFile(contentUrl, 2)`. Scheduled and ephemeral sends are not stored (`:9108`), so those
  always take the upload path.

**3. Long-press preview: needs one small hook.**
- `ContentPreviewViewer.java:1949–1957` builds `WebFile.createWithWebDocument(botInlineResult.content)`, which does
  handle `TL_webDocumentNoProxy` (`WebFile.java:61–72`: `noproxy = true`), and `ImageLocation.getForWebFile` turns that
  into `path = url` (`ImageLocation.java:96–98`). So it ends up in the same `HttpImageTask` route, but with no
  `imageType` set, which means it only animates if the URL's last segment ends in `.mp4` — which we cannot count on.
- Decision: add a UniGif branch in that method that uses `getForPath(content.url)` with
  `imageType = IMAGE_TYPE_ANIMATION`, like branch 1 above.

**4. Other findings that change later WPs** (the WP text below has been adjusted to match):
- U.3: no `#.mp4` suffix. Keep `media.mp4.url` as the content URL unchanged.
- U.4 step 8 and the preview: set `imageType` explicitly, as above.
- U.6: pre-download in the sender; `params` non-null; sent-file type 2.

**Still to confirm on a device or emulator (not verified by this spike):**
1. A grid cell with `imageLocation.path = http mp4` and `imageType = ANIMATION` actually animates (the `.jpg`
   cache name is fine for the decoder).
2. A pre-downloaded file at `MD5(url) + ".mp4"` is picked up and the message is sent as a looping GIF in a private
   chat, a group and a secret chat.
3. `createVideoThumbnail` yields a thumbnail from the local file, so the chat bubble has a preview while uploading.
4. `FILE_REFERENCE_EXPIRED` on a cached sent document (U.6 step 6) — still unread.
5. The real URL shape of `/m/{id}/{variant}` and whether the server sends `Content-Length` (used for progress only).

### WP U.1 — Settings and config (S) — CODE WRITTEN, not run on a device

Status: implemented as described below. The new non-UI classes and `UnigifConfigTest` were compiled and run
outside the Android build (against stubs, with a local HTTP server for `/me`); the app build, `RetroConfigTest`
and the settings screen itself have only been through CI, never a device. Selecting UniGif changes nothing in
the GIF panel until WP U.4.

What differs from the steps below:
- `RetroConfig.load` keeps its Boolean signature; the three new items are read by a separate `loadGif`.
- "Test connection" needed a client before WP U.2, so `UnigifClient` exists with `me()` only (own `OkHttpClient`,
  redirects not followed) and `UnigifModels` has `Me` and `UnigifError`. U.2 extends both; the full error table
  is still U.2's (U.1 maps: not set up, key rejected, cannot reach, not a UniGif answer, other status).
- The `http://` warning is the first line of the section's info text, not a line directly under the URL row
  (a text row in the middle would split the settings card).
- Step 5, checked: the export (`SettingsBackupHelper.spToJSON`) leaves out every `nkmrcfg` key ending in `Key`
  unless the user ticks "include API keys", so `RetroUnigifKey` is covered by its name. The import only accepts
  keys registered in `NekoConfig`/`NaConfig`, so no `Retro*` value (these three included) is restored from a
  backup; that was already the case for the other Retrogram switches.
- Long-press on the API key row is disabled: the default menu copies a settings link containing the row's value.


Files: `app/retrogram/RetroConfig.kt`, `tw/nekomimi/nekogram/settings/RetrogramSettingsActivity.java`,
`res/values/strings_neko.xml`, `app/retrogram/unigif/UnigifConfig.java`, `src/test/java/app/retrogram/RetroConfigTest.java`.

1. `RetroConfig`: add three items. `load()` currently reads every item as a Boolean (`RetroConfig.kt` `load`), so
   either give it a typed reader or load the new items separately in `init()`; keep `RetroConfigTest` passing.

   | Key | Type | Default |
   | :--- | :--- | :--- |
   | `RetroGifProvider` | int | `0` (0 = KLIPY, 1 = UniGif) |
   | `RetroUnigifUrl` | string | `""` |
   | `RetroUnigifKey` | string | `""` |

2. `RetrogramSettingsActivity`: new section after the interface section.
   - Header "GIFs".
   - `ConfigCellSelectBox` "GIF provider": "KLIPY (@gif)", "UniGif".
   - `ConfigCellTextDetail` "Server URL" (dialog editor, hint `https://gifs.example.com`).
   - `ConfigCellTextDetail` "API key" with the value masked, as the LLM key rows do
     (`NekoTranslatorSettingsActivity.java:169`).
   - `ConfigCellText` "Test connection" → `UnigifClient.me()`; result in an alert: key name, scopes, a warning line
     per missing scope (`read`, `upload`; `delete` is optional), or the mapped error.
   - Info text under the section: what is rerouted, that Telegram's saved GIFs are hidden while UniGif is on, and
     that media is fetched from the entered server.
   - URL and key rows are shown only when the provider is UniGif (rebuild rows in `callBackSettingsChanged`).
3. URL normalisation in `UnigifConfig.baseUrl()`: trim, strip trailing `/`, prepend `https://` when no scheme.
   Show a one-line warning under the URL row when the scheme is `http://` (the key travels in clear text).
4. The new keys are live (no restart): extend the `callBackSettingsChanged` exclusion list so no restart tooltip
   is shown for them.
5. **Check** whether the fork's settings export/backup includes `nkmrcfg` string values. If it does, exclude
   `RetroUnigifKey` from the export.

Acceptance: values persist across restart; "Test connection" shows the key name with a valid key, a clear message
with a wrong key, wrong URL and no network; `RetroConfigTest` passes.

### WP U.2 — `UnigifClient` (M) — CODE WRITTEN, not run against a real server

Status: implemented as described below. `UnigifClientTest` (16 tests, MockWebServer) was compiled and run outside
the Android build, against stubs for `AndroidUtilities` and `RetroConfig`; inside the Android build it has only
been through CI. No call has been made to a real UniGif server.

What differs from the steps below, and what was decided at the "check" points:
- **Response shapes are assumed, not read from a server.** The plan lists the fields of a `Gif` but not the
  envelopes. The parsers accept: a page as `{"items": [...], "next_cursor": ...}` (also `gifs` / `data`);
  `/tags` as a bare array or under `items` / `tags`; `/tags/suggest` under `recent`; a tag as
  `{"name", "gif_count"}` or a bare string; the upload answer as a `Gif` at the top level or under `gif`, with
  `duplicate`. Confirm against the server before U.4, and trim what is not needed.
- Step 1: `ExteraHttpClient` has no proxy handling (three timeouts and retry), so nothing is reused. The client
  keeps OkHttp's default proxy selection (the device's system proxy); Telegram's in-app proxy is not applied.
- Step 2: an extra `download(url, file, callback)` for media (U.6 needs it; it also carries the "no key on
  `/m/`" test). It follows redirects; API calls do not follow any redirect, same host or not, and report the
  3xx as an error.
- Step 3: the key is attached by the interceptor only for the same scheme, host and port as the base URL, only
  under the base URL's path, and not under `/m/`. A key that cannot go in a header counts as "not set up".
- Step 4: the mapping is two parts. `UnigifError.message()` picks the row (no Android imports, unit-tested);
  `UnigifErrors.message(error)` turns it into a string. The permission name comes from the problem's `scope`
  field when there is one, else from the call that failed (`read`, `upload`, `delete`). Status fallbacks when
  there is no `code`: 401, 403, 413, 415, 429. "The server answered, but not like a UniGif server" (a 2xx with
  an unexpected body) is kept from U.1 as a ninth row. The settings screen now uses the same mapping.
- Step 5: the wait is kept per base URL. A 429 from any call starts it; only `listGifs`, `listTags` and
  `suggestTags` are refused locally. No usable `Retry-After` (missing, or the date form) means 30 s; the cap is
  1 h.
- Step 6: the artifact is `com.squareup.okhttp3:mockwebserver3:5.3.2`. `testOptions.unitTests.returnDefaultValues`
  is now on, because the Android OkHttp artifact calls `android.util.Log` when it starts on the JVM.
- Relative media URLs: `m/…` resolves under the base URL's path, `/m/…` against its host.
- Cancelled calls deliver no callback.


1. One shared `OkHttpClient` (connect 10 s, read 20 s, write 60 s for uploads). Reuse `ExteraHttpClient`'s
   builder settings if it has proxy handling worth keeping; **check** whether the app's Telegram proxy setting
   should apply to these calls (default: no, direct connection).
2. Methods (all asynchronous, callbacks on the UI thread via `AndroidUtilities.runOnUIThread`):
   - `me(Callback<Me>)`
   - `listGifs(String q, String sort, String cursor, Callback<GifPage>)` → returns an `okhttp3.Call` so the
     adapter can cancel it.
   - `listTags(String prefix, Callback<List<Tag>>)`, `suggestTags(Callback<List<Tag>>)`
   - `use(String id)`
   - `add(File file, String mime, String sourceId, Callback<Gif>)`
   - `delete(String id, Callback<Void>)`
3. The `Authorization` header is added by an interceptor **only** for requests whose host equals the configured
   base URL host and whose path does not start with `/m/` (so the key never goes to media or redirect targets).
   Disable following redirects to a different host for authenticated calls.
4. Error mapping (`UnigifError.code` → string resource):

   | Condition | Message |
   | :--- | :--- |
   | no URL or key | "UniGif is not set up" |
   | `unauthorized`, `invalid_credentials` | "UniGif key was rejected" |
   | `scope_required`, `forbidden` | "This UniGif key lacks the %s permission" |
   | `rate_limited` (429) | "UniGif rate limit reached, try again in %d s" (`Retry-After`) |
   | `too_large` (413) | "File is too large for UniGif" |
   | `unsupported_media`, `invalid_media` | "UniGif cannot process this file" |
   | IO exception, timeout | "Cannot reach the UniGif server" |
   | anything else | "UniGif error (%d)" |

5. After a 429, the client refuses further list/search calls until `Retry-After` has passed (returns the same
   error locally) so scrolling does not hammer the server.
6. Unit tests (`src/test/java/app/retrogram/unigif/UnigifClientTest.java`) against OkHttp `MockWebServer`
   (add `testImplementation 'com.squareup.okhttp3:mockwebserver3:5.3.2'`; **check** the exact artifact name for
   OkHttp 5): request line and headers per method, `Gif` parsing with null `media`, problem+json parsing, 429
   back-off, no `Authorization` on `/m/` URLs.

Acceptance: unit tests pass in CI.

### WP U.3 — Result mapping (S) — CODE WRITTEN, not run in the Android build

Status: `UnigifResults` is implemented as described below. `UnigifResultsTest` (11 tests) was compiled and run
outside the Android build against a hand-written stub of the TL classes it touches; against the real `TLRPC` it
has only CI to go through. Nothing calls `UnigifResults` yet (U.4 and U.6 do).

What differs from the text below, and what was decided at the "check" point:
- `toInlineResult(Gif)` takes no `baseUrl`: `UnigifClient` already makes every media URL absolute when it parses
  (WP U.2), so the mapper copies them unchanged.
- It returns null for an item without an MP4 URL; `toBotResults` leaves such items out.
- Size: `Gif.width/height`, else the MP4 rendition's own size, else 100×100. A pair with one side missing counts
  as missing.
- `flags` are set to match the filled fields (title, thumb, content; `next_offset` on the page), and
  `gallery = true` as the `@gif` bot's answers have it. Neither is read by the panel today.
- The side map is `UnigifResults.gif(result)`: 500 entries, least recently read dropped first. A result whose
  item was dropped still sends and renders (everything those need is on the result); only the poster URL and
  tags are gone.
- **Check, TL classes on the JVM:** by reading, they should load. The classes used are plain field holders, and
  the only static state in `TLObject` is a `ThreadLocal` whose `NativeByteBuffer` is created on first use, not at
  class load. So the test builds real TL objects. This is unconfirmed until the CI unit-test step runs it; if it
  fails there, fall back to the split described at the end of this section.
- The cache-file name expression (WP U.0 finding 2) is not in this WP. It needs `ImageLoader.getHttpUrlExtension`
  (`android.net.Uri`, which is a stub in JVM tests) and `Utilities.MD5`, and U.6 is its only user, so
  `UnigifSender` calls those two directly.

`UnigifResults.toInlineResult(Gif g, String baseUrl)` builds a **`TLRPC.TL_botInlineResult`** (the non-media class,
so the send path takes the `content` branch):

| Field | Value |
| :--- | :--- |
| `id` | `"ugf:" + g.id` |
| `type` | `"gif"` |
| `title` | `g.tags` joined with spaces (used for accessibility only) |
| `content` | `TL_webDocumentNoProxy`: `url` = absolute `media.mp4.url` unchanged, `mime_type = "video/mp4"`, `size = media.mp4.bytes`, attributes = one `TL_documentAttributeVideo` with `w`, `h`, `duration = duration_ms / 1000.0` |
| `thumb` | `TL_webDocumentNoProxy`: `url` = absolute `media.preview_mp4.url` (fallback `media.mp4.url`), `mime_type = "video/mp4"`, same attributes |
| `send_message` | `TL_botInlineMessageMediaAuto` with `message = ""` |
| `query_id` | `0` |

- No extension guard on the URL: it does not work (WP U.0 finding 1; `getHttpUrlExtension` reads the last path
  segment only). Animation is forced with `imageType` in the cell hook, and the send path gets its `.mp4` from the
  local cache file the sender creates (WP U.0 finding 2).
- `width`/`height` null → fall back to 100×100 (the layout manager's own default).
- Keep `poster` URL and the raw `Gif` reachable from the result: a side map `id → Gif` in `UnigifResults`
  (bounded, e.g. 500 entries) rather than a new field on the TL class.
- `UnigifResults.toBotResults(GifPage)` → `TL_messages_botResults` with `results`, `next_offset = next_cursor`
  (empty string when null), `cache_time = 0` (so nothing is written to Telegram's bot cache).
- `UnigifResults.isUnigif(BotInlineResult)` = `id != null && id.startsWith("ugf:")`; `gifId(result)` strips the prefix.

Unit tests for the mapper are possible only if the TL classes load on the JVM; **check** how `RetroConfigTest`
handles Android dependencies. If they do not load, keep the pure parts (URL resolution, the cache-file name
expression from WP U.0 finding 2) in a helper that is tested and leave the TL assembly untested.

Acceptance: mapper tests pass (or the limitation is noted here).

### WP U.4 — Panel browse mode: tabs and the two library lists (M) — CODE WRITTEN, not compiled locally, not run on a device

Status: implemented as described below. There is no Android SDK in the environment it was written in, so the
changed files were only syntax-checked there; the first real compile is the CI build of the branch. Nothing was
run on a device or against a real server, so the whole acceptance list below is still open, and so are items 1
and 5 of the WP U.0 "still to confirm" list (the grid animating an `http` MP4).

What differs from the steps below, and what was found:
- **The GIF tab strip is not on screen in this tree.** `gifTabs` is created and kept up to date, but the line that
  adds it to the page is commented out (`EmojiView.java`, `gifContainer.addView(gifTabs, …)`), in upstream too.
  What the user sees is one list (recents, a "Featured" header, trending) and the category buttons inside the
  search field. So steps 3 and 4 could not give two visible tabs as written. Built instead:
  - the list behind the empty search field is the library by use ("Most used");
  - the search field's category strip, which holds the emoji categories in KLIPY mode, holds **one button,
    "Newest"** (clock icon) in UniGif mode. It works like an emoji category: tap = the library with `sort=new`,
    tap again or the back arrow = back to "Most used". This replaces step 9 ("do not create the strip"); the
    strip hides itself while text is typed, so WP U.5's suggestion row can still take that place.
  - the hidden `gifTabs` gets one tab ("Most used") and no emoji tabs; there is no `gifUnigifNewTabNum`.
  This is a design choice made without the owner; P1 is still a proposal. Undoing it is: drop
  `SearchField.unigifCategories()` and pass `null` in `applyUnigifMode()`.
- Tapping a GIF did nothing until WP U.6 (an early return in `ChatActivityEnterView.onGifSelected`); U.6
  replaced it with `UnigifSender.send`.
- Step 1: `unigifMode` is a field initialised from `UnigifConfig.isActive()` and re-read in `onOpen` (the keyboard
  panel being shown). UniGif selected but URL or key empty therefore shows the `@gif` panel, with no "not set up"
  message in the panel; that message only appears for a key that cannot be sent in a header.
- Step 5: the running call is tracked with a flag and a token, with `reqId = -1` meaning "busy" (the value the
  upstream code already uses for a cache read, so it is never passed to `ConnectionsManager.cancelRequest`).
  An error on a later page stops paging for that list until it is reloaded.
- Not in the steps: the "Most used" list is reloaded when the panel opens and the list is older than 60 s
  ("the panel reloads when it is opened", Out of scope).
- Not in the steps, grid layout: with no recents the upstream size lookup treats item 0 as the section header
  (full width) and shifts every size by one, and `getFlowItemCount()` returns one less than the item count, which
  gives the last item no width. Both are harmless with paged `@gif` results but would hide the only GIF of a
  one-item library, so UniGif mode has its own branch in `GifLayoutManager.getSizeForItem` and
  `getFlowItemCount`, and its own insert notification in `processResponse`.
- Step 7: the "Most used" adapter now owns a `GifProgressEmptyView` too; it is a row only in UniGif mode.
- Step 8: also the long-press preview (`ContentPreviewViewer`, WP U.0 finding 3), with no thumbnail while the
  MP4 loads.
- `StickerCategoriesListView` got `setCategories(…)` (the category array was private and filled once).

Hook lines in upstream files (search for `unigif`, case-insensitive): `EmojiView.java` (field, `SearchField`
category strip, `updateGifTabs`, `onOpen` → `checkUnigifMode`, `updateRecentGifs`, `GifAdapter`,
`GifSearchPreloader.preload`, `GifLayoutManager`, `GifProgressEmptyView.setMessage`), `ContextLinkCell.java`
(`onMeasure`, two places), `ContentPreviewViewer.java` (one branch), `StickerCategoriesListView.java`
(`setCategories`), `ChatActivityEnterView.java` (the early return above).

File: `org/telegram/ui/Components/EmojiView.java`; one hook in `org/telegram/ui/Cells/ContextLinkCell.java`.

1. **Mode snapshot.** `EmojiView` reads `UnigifConfig.isActive()` once into a field `unigifMode` when the GIF page
   is created (`:2085`), and re-reads it in the existing "panel shown" path (**find**: where `updateRecentGifs()` is
   called on open, `:5915` / `:6303`). When the value changes: clear both adapters' `results`, `resultsMap`,
   `gifCache`, call `updateGifTabs()` and reload.
2. **Recents off.** In `updateRecentGifs()` (`:6348`), when `unigifMode`, set `recentGifs` to an empty list instead of
   `MediaDataController.getRecentGifs()`. Everything that indexes `recentGifs` then sees zero items, and the
   "Featured" section header disappears on its own (`trendingSectionItem` is only set when `recentItemsCount > 0`,
   `:8880`).
3. **Tabs.** In `updateGifTabs()` (`:5838`), when `unigifMode`:
   - tab 0: "Most used" (reuse the recent icon `gifIcons[0]`), assigned to `gifTrendingTabNum` so the existing
     "trending tab → `gifAdapter`" logic applies;
   - tab 1: "Newest" (icon `gifIcons[1]`), stored in a new field `gifUnigifNewTabNum` (P1);
   - skip the emoji loop entirely (D7); `gifFirstEmojiTabNum` stays `-2`;
   - ignore `NaConfig.disableFeaturedGifs` in this mode (there is no "featured").
4. **Tab clicks.** In the tab delegate (`:2152–2183`): `gifUnigifNewTabNum` → `gifSearchAdapter.searchUnigifSort("new")`
   (new method: like `searchEmoji`, it sets `lastSearchIsEmoji = true` and a sentinel `lastSearchImageString = "\u0000new"`
   so paging and "same query → scroll to top" work unchanged). All `gifSearchEmojies.get(page - gifFirstEmojiTabNum)`
   call sites (`:2174`, `:8992`, `:1033`, `:2167`) must be guarded for `unigifMode`; an unguarded one throws
   `IndexOutOfBounds`.
5. **Data source.** At the top of `GifAdapter.search(query, offset, searchUser, isEmoji, cache)` (`:9018`), when
   `unigifMode`, branch to a new `searchUnigif(query, offset, isEmoji)` and return:
   - cancel the previous `okhttp3.Call` (new field next to `reqId`; set `reqId = 1` while a call is running so
     `checkGifSearchFieldScroll`'s `adapter.reqId == 0` guard keeps working, and reset it in the callback);
   - choose the request: empty query on `gifAdapter` → `sort=used`; sentinel `"\u0000new"` → `sort=new`; otherwise
     `q=query`;
   - on success call the existing `processResponse(query, offset, false, isEmoji, false, key, UnigifResults.toBotResults(page))`
     with `key = "ugf_" + query + "_" + offset` so nothing collides with the `@gif` cache; set `bot = null`;
   - on error: stop the progress indicators (`gifSearchField.showProgress(false)`), set `reqId = 0`, show the mapped
     message in the empty view (step 7); do **not** fall back to `@gif`.
6. **`loadTrendingGifs()`** (`:8933`): in `unigifMode` call `search("", "", false, true, false)` regardless of
   `disableFeaturedGifs`. **`GifSearchPreloader.preload`** (`:9172`): return immediately in `unigifMode`.
   **`searchBotUser()`** is never reached in this mode.
7. **Empty and error states.** `GifProgressEmptyView` (`:9310`) gets a `setMessage(CharSequence)` used for:
   "UniGif is not set up" (with the settings path), "No GIFs in your UniGif library yet", "Nothing found", and the
   error strings from WP U.2. `gifAdapter` (the `withRecent` one) has no empty view today (`progressEmptyView` is null
   for it, `:8787`); in `unigifMode` show the same view over the grid when its `results` is empty after a load.
8. **`ContextLinkCell` hook** (`:260–296`): when `UnigifResults.isUnigif(inlineResult)`, set
   `documentAttachType = DOCUMENT_ATTACH_TYPE_GIF` and the image source per the option chosen in WP U.0
   (A: `urlLocation = inlineResult.thumb.url`). Nothing else in the cell changes.
9. **Search-field category strip** (`:982–1047`): in `unigifMode` do not create `categoriesListView` for the GIF
   field (or keep it permanently hidden with `updateCategoriesShown(false, false)`); the suggestion row from WP U.5
   takes its place.
10. **Item clicks** (`:2097–2126`): `gifAdapter.bot` is null in this mode; pass `null` as parent. The receiving code
    casts `(TLRPC.User) parent` (`ChatActivityEnterView.java:13737`), which is safe for null, but WP U.6 intercepts
    before that line anyway.

Acceptance (device or emulator, against a real server):
- UniGif mode shows two tabs, no emoji tabs, the library by use on the first, newest on the second.
- Scrolling loads further pages until `next_cursor` is null; no duplicate rows.
- Switching the provider in settings and reopening the panel shows the other provider's content with no stale rows.
- With a wrong key / unreachable server the panel shows the message and does not spin forever.
- KLIPY mode is unchanged (compare with a build before the change: tabs, trending, emoji tabs, search, paging).

### WP U.5 — Search and hashtag suggestions (M) — CODE WRITTEN, not compiled locally, not run on a device

Status: implemented as described below. As with U.4 there is no Android SDK where it was written:
`UnigifQueryTest` (4 tests) was compiled and run with plain `javac` and JUnit; `EmojiView.java` and
`UnigifTagSuggestView.java` were only parsed. The first real compile is the CI build of the branch. Nothing was
run on a device or against a real server, so the acceptance line below is open.

What differs from the steps below, and what was decided:
- **Step 1, the query is not trimmed at the end.** Step 1 says to send `text.trim()`, step 3 relies on a trailing
  space to make the last hashtag exact; both cannot hold. `UnigifQuery.normalize` removes leading whitespace,
  keeps the case, and reduces trailing whitespace to one space. Blank text counts as an empty field. The
  case question for the owner (are tags case-insensitive on the server?) is still open; the client sends what
  was typed.
- Step 2: there are no tabs on screen (WP U.4), so clearing the field returns to "Most used", and typing while
  "Newest" is selected deselects it. That was already the behaviour after U.4; nothing was added.
- Step 3, placement: the row is **under** the search box, not inside it (inside, it would cover the typed text).
  It is a child of the GIF `SearchField`; while it is shown the field is 36 dp taller and the grid's top padding
  grows by the same amount (`setUnigifTagRowShown`, and a `setPadding` override on `gifGridView` so the upstream
  padding calls need no change). The "Newest" button stays in the box.
- Step 3, "empty and focused": taken as "the GIF search screen is open" (`openSearch` … `closeSearch`), not the
  edit text's focus flag, which can outlive the search screen.
- Step 3, typing: a leading `#` on the word is ignored for the tag lookup, like the leading `-`. While the
  answer for a new prefix is on its way the previous chips stay.
- Step 3, cache: per prefix, but emptied each time the panel opens (and on a provider change), so the recent
  tags are current and a changed server URL does not show the old server's tags.
- A failed tag call is not retried for the same prefix until the panel is reopened.
- Chip colours are read when the field is created (as the search box's own colours are); a theme switch with
  the panel alive is not followed.
- The pure text handling is in a new class `UnigifQuery` (`normalize`, `lastWord`, `replaceLastWord`), with tests.

Hook lines added to `EmojiView.java`: `unigifTagRowHeight`, `SearchField` (`afterTextChanged`,
`createUnigifTags`, `applyUnigifMode`), `openSearch`, `closeSearch`, the `gifGridView.setPadding` override,
`checkUnigifMode`, `setUnigifTagRowShown`, `GifAdapter.search(text, delay)`.

Files: `EmojiView.java`, `app/retrogram/unigif/UnigifTagSuggestView.java`, `app/retrogram/unigif/UnigifQuery.java`,
`src/test/java/app/retrogram/unigif/UnigifQueryTest.java`, `strings_neko.xml`.

1. Text search already funnels into `GifAdapter.search(text, delay)` (`:8964`) → the hook from U.4 step 5. In
   `unigifMode` do not lower-case the query before sending (`lastSearchImageString = text.toLowerCase()` at `:8997`
   is only used as the "current query" token; keep it, but send `text.trim()`). **Check** with the owner whether
   tags are case-insensitive on the server; if so, lower-casing is harmless.
2. Clearing the field in `unigifMode` returns to the tab that was selected (first or second), using the guarded
   branch from U.4 step 4.
3. `UnigifTagSuggestView`: a horizontal `RecyclerListView` of chips (`#tag`, with `gif_count` as secondary text),
   height 36 dp, placed in the search box where `categoriesListView` sits (`:1047`).
   - Field empty and focused → `suggestTags()` → `recent`.
   - Typing → debounce 250 ms → `listTags(lastWord)` where `lastWord` is the text after the last space, without a
     leading `-`. Fewer than 1 character → hide the row.
   - Tap a chip → replace the last word with the tag plus a trailing space (a trailing space makes the server match
     it exactly), keep a leading `-` if the word had one, move the cursor to the end, run the search without delay.
   - Results are cached per prefix in memory for the panel's lifetime; stale responses (prefix no longer current)
     are dropped.
   - Hidden when there are no tags, on error (silently), and in KLIPY mode.
4. Search hint text in `unigifMode`: "Search hashtags" instead of the upstream GIF hint.

Acceptance: typing `ca` lists tags starting with `ca`; tapping `cat` then typing `fu` and tapping `funny` runs the
search `cat funny ` and shows GIFs carrying both; `-dog` excludes; clearing the field restores the tab content.

### WP U.6 — Sending a UniGif result (M) — CODE WRITTEN, not compiled locally, not run on a device

Status: implemented as described below. No Android SDK where it was written, so `UnigifSender.java` and the
changed upstream files were only parsed; the first real compile is the CI build of the branch. No unit test was
added: the sender is glue between `UnigifClient` (tested) and `SendMessagesHelper`, and its one pure-looking part,
the cache-file name, needs `android.net.Uri`. Nothing was sent on a device, so the acceptance line below and
items 2 and 3 of the WP U.0 "still to confirm" list are open.

What differs from the steps below, and what was decided:
- Step 1, hook position: inside the send runnable of `onGifSelected`, as the first branch, so the schedule
  picker, slow mode, the paid-message confirmation and `beforeMessageSend` all run first as for any GIF. The
  early return from WP U.4 is gone. `onGifSelected` has no other implementation (the other `EmojiView` hosts
  keep the empty default).
- Step 2.1: the lookup uses type 2 (`SENT_FILE_TYPE_VIDEO`) and is skipped for secret chats, where sent
  documents are never stored; a secret-chat send always uploads, but reuses the downloaded file if it is still in
  the cache directory. A stored document that is no longer a GIF document is ignored (upload instead).
- Step 2.2: the stored `sent_…` parent string is passed to `sendSticker` as the parent object.
- Step 2.3: a download in progress is shared: a second tap on the same GIF waits for it and then sends too.
  A file already in the cache directory is used without a download. A failed download shows the mapped error as a
  bulletin and sends nothing. There is no progress indicator while the MP4 downloads; the message appears when
  the file is in place.
- Step 2.3, the story-reply case: upstream sends `result.document` there, which a UniGif result does not have, so
  the story item is passed to `prepareSendingBotContextResult` / `sendSticker` like any other reply target.
  Unverified.
- Step 3, decided with the default: while UniGif is active **no** sent GIF is added to Telegram's recent GIFs,
  UniGif-originated or not (`SendMessagesHelper`, the `save` condition). Owner can narrow this later.
- Step 4, **captions do not work for UniGif results**: `onGifSelectedForAddCaption` returns early for anything
  that is not a `TLRPC.Document` (upstream behaviour for every inline result). Spoiler: applied on a repeat send
  (`sendSticker` reads the flag), not on the first, uploading send (`prepareSendingBotContextResult` has no
  spoiler parameter). Scheduled and silent sends pass through the hook's arguments.
- Step 6, checked by reading: yes. `performSendMessageRequest` hands a file-reference error to
  `FileRefController.requestReference(parentObject, …)`, and a `sent_…` string parent is resolved by re-fetching
  that message. ~~So no drop-and-resend code was written.~~ **This did show up on a device** ("some GIFs can never
  be sent, and which ones changes over time"): when the message a GIF was first sent in is gone (deleted, an
  auto-delete timer), the refresh fails, and because the stored row is only replaced after an upload, that GIF
  failed on every tap. **Fixed (follow-up below).**

**Follow-up fix: a GIF must always be sendable.**
- A remembered document is now only a shortcut. Its send carries the message param `ugf_retry`; when the server
  refuses it with a document error (`FILE_…`, `FILEREF_…`, `MEDIA_…`, `DOCUMENT_…`, or any 5xx), the hook
  `UnigifSender.retryFailedSend` in `SendMessagesHelper.performSendMessageRequest` (the generic error branch, after
  `FileRefController` has given up) removes the failed message, marks that document id as stale for the rest of
  the process, and uploads the GIF again, once, with no bulletin. Permission, flood and slow-mode errors are not
  retried. The new upload replaces the stored row, so the next send is instant again. The remembered send still
  has no local path, on purpose: with one, `SendMessagesHelper` would build its own upload fallback, whose thumbnail
  upload can point at a file that does not exist.
- `UnigifMediaCache`: the MP4s now live in `files/unigif_media/` (not Telegram's cache directory, so "keep media"
  and Clear cache do not empty it), at most 200 MB, least recently used first. A file is used only when it starts
  with an `ftyp` box, so an error page saved under the MP4's name is never uploaded. A copy that the long-press
  preview already downloaded is adopted when its size is exactly the announced `bytes`. After a remembered send
  the MP4 is fetched in the background if it is not on the device, so a fallback upload does not wait for it.
- The upload no longer goes through `prepareSendingBotContextResult` (which only looks in the cache directory and
  gives the document no video attribute): `UnigifSender` builds the document itself (`video/mp4`, filename,
  `documentAttributeVideo` with the size and duration from the result, `documentAttributeAnimated`, a thumbnail
  from the file) and sends it with `originalPath` = the media URL, as before. The spoiler flag now applies to the
  first send too.
- `UnigifClient.download`: a `RuntimeException` while saving is reported as a network error instead of being
  swallowed by OkHttp (a send waiting for that download used to wait forever), and media calls have a 90 s
  overall timeout.
- Tests: `UnigifMediaCacheTest` (the MP4 check, the LRU trim) and `UnigifSenderTest` (which errors are retried).
  Not run on a device; the CI build is the first full compile.
- If the media URL's last path segment ever has a short extension other than `mp4`, the cache file gets that
  extension and the upstream code sends the file as `image/gif`. `/m/{id}/{variant}` has no extension, so this is
  not expected (WP U.0 "still to confirm", item 5).

Hook lines in upstream files: `ChatActivityEnterView.java` (`onGifSelected`, one branch),
`SendMessagesHelper.java` (the recent-GIF `save` condition, and `retryFailedSend` in the send-error branch).

Files: `ChatActivityEnterView.java` (one hook), `app/retrogram/unigif/UnigifSender.java`; possibly one hook each in
the other `onGifSelected` implementations (**find all**: `grep -n "onGifSelected" -r TMessagesProj/src/main/java`).

1. Hook at `ChatActivityEnterView.java:13729`, before the generic `BotInlineResult` branch:
   `if (UnigifResults.isUnigif(result)) { UnigifSender.send(…); return-equivalent; }`. Pass everything that branch
   has: dialog id, reply objects, quote, story item, notify, schedule date, send params, stars, mono-forum peer.
2. `UnigifSender.send`:
   1. Look up a previously uploaded Telegram document for this GIF:
      `MessagesStorage.getSentFile(contentUrl, isEncrypted ? SENT_FILE_TYPE_…_ENCRYPTED : SENT_FILE_TYPE_…)` on the
      storage queue. The store is filled by the existing code after each successful send
      (`SendMessagesHelper.java:9105–9118`, keyed by `originalPath` = the content URL). the type is **2** for a GIF sent as animated MP4 (WP U.0 finding 2).
   2. Hit → send that `TLRPC.Document` with `SendMessagesHelper.sendSticker(document, query, dialogId, …)` exactly
      as the "recent GIF" branch does (`ChatActivityEnterView.java:13722`). No upload.
   3. Miss → download `media.mp4` with `UnigifClient` to `MEDIA_DIR_CACHE/MD5(content.url) + ext` (expression in
      WP U.0 finding 2), then call `prepareSendingBotContextResult` with a **non-null** `params = {force_gif: "1"}`
      — **no `id`, no `query_id`** — so it finds the local file and uploads it. The `http` path in
      `SendMessagesHelper` is not used (it does not work for documents in normal chats).
   4. In both cases, after handing the message to `SendMessagesHelper`, call `UnigifClient.use(gifId)`.
3. Do **not** call `MediaDataController.addRecentGif` / `MessagesController.saveGif` for UniGif sends (D6).
   Also guard the automatic "add sent GIF to recents" at `SendMessagesHelper.java:9232–9237` when
   `UnigifConfig.isActive()` — otherwise every UniGif send is silently saved to Telegram's GIF list.
   **Decide with the owner**: skip that auto-save for all GIF sends in UniGif mode, or only for UniGif-originated ones
   (default: all, consistent with D4).
4. Scheduled sends, "send without sound", captions ("Add a caption", action 11 in `ContentPreviewViewer`) and
   spoiler go through the same `delegate.sendGif` → `onGifSelected` entry, so they reach the hook. Test each.
5. Secret chats: the miss path produces a normal encrypted document upload; **verify** in the spike.
6. A cached document whose `file_reference` has expired fails with `FILE_REFERENCE_EXPIRED`. **Check** whether
   `sendSticker` already retries through `FileRefController` with the parent object; if not, on that error drop the
   cache row and resend through the miss path once.

Acceptance: first send of a GIF uploads and appears as a looping GIF; second send of the same GIF is instant (no
upload progress); works in a private chat, a group, a channel comment thread, a secret chat, scheduled, and with a
caption; the server's `sort=used` order changes after sends; Telegram's saved GIFs list does not grow.

### WP U.7 — "Add to UniGif" (M) — CODE WRITTEN, not compiled locally, not run on a device

Status: implemented as described below. No Android SDK where it was written, so `UnigifUploader.java` and the
changed upstream files were only parsed with `javac`; the first real compile is the CI build of the branch. No
unit test was added: the uploader is glue between `FileLoader`, `UnigifClient.add` (tested in U.2) and bulletins.
Nothing was run on a device or against a real server, so the acceptance line below is open.

What differs from the steps below, and what was decided:
- Step 1, signature: a second `add(account, document, parentObject, container, resourcesProvider)` for the media
  viewer, which is not a fragment. The place for a bulletin is looked up again for each bulletin; when the screen
  that started the upload is gone, the bulletin goes to the top fragment.
- Step 1.1: three places are tried, in this order: the message's `attachPath` (only when the message's document
  is the one being added), `getPathToAttach(document)`, and the cache directory (`getPathToAttach(document, true)`).
  A document with no size counts as present when the file is not empty.
- Step 1.2: "Adding to UniGif…" is shown only when the file has to be downloaded first; an upload of a file that
  is already on the device shows just the result. On the 60 s timeout the Telegram download is left running (the
  chat may be showing it) and the user gets "Could not download the GIF from Telegram." (new string); the same
  for a failed or cancelled download. Tapping again later starts over.
- Step 1.5: a second tap on a GIF that is still being added does nothing, with no bulletin.
- Step 2, media viewer: the menu item is created once, so its title is set each time the item is shown
  (`updateSaveGifItemTitle`). In UniGif mode the upstream "GIF saved" bulletin is not shown.
- Step 2, admin log: both menu labels and the handler.
- Step 3: the new action constant is `nkbtn_unigif_add` (114). The bulletin goes to the top fragment (the preview
  has no fragment of its own and closes with its menu). `delegate.gifAddedOrDeleted()` is not called: nothing in
  Telegram's recents changed.
- Step 4: the document's own `mime_type` is sent, whatever it is; `UnigifClient.add` uses `video/mp4` when it is
  empty. A type the server does not take comes back as "UniGif cannot process this file".
- Not handled: the panel is not refreshed after an add. The new GIF shows under "Newest" the next time that list
  is loaded.

Hook lines in upstream files: `ChatActivity.java` (two menu labels, `OPTION_ADD_TO_GIFS` handler),
`PhotoViewer.java` (`updateSaveGifItemTitle` and its two calls, `gallery_menu_savegif` handler),
`ChannelAdminLogActivity.java` (two menu labels, `OPTION_SAVE_TO_GIFS` handler), `ContentPreviewViewer.java`
(`nkbtn_unigif_add`, the GIF menu entry and its click branch).

Files: `ChatActivity.java`, `PhotoViewer.java`, `ChannelAdminLogActivity.java`, `ContentPreviewViewer.java`,
`app/retrogram/unigif/UnigifUploader.java`, `strings_neko.xml`.

1. `UnigifUploader.add(int account, TLRPC.Document document, Object parentObject, BaseFragment fragment)`:
   1. Resolve the local file: `FileLoader.getInstance(account).getPathToAttach(document, true)`, also the
      message's `attachPath` when a `MessageObject` is available. Exists and length matches `document.size` → step 3.
   2. Otherwise start `FileLoader.loadFile(document, parentObject, PRIORITY_NORMAL, 0)` and wait for
      `NotificationCenter.fileLoaded` / `fileLoadFailed` for that file name (observer removed on completion and on a
      60 s timeout). Show a progress bulletin "Adding to UniGif…".
   3. `UnigifClient.add(file, document.mime_type, String.valueOf(document.id))`. Body is streamed from the file
      (`RequestBody` from `File`), not read into memory.
   4. Result bulletin: `201` → "Added to UniGif"; `200` with `duplicate` → "Already in your UniGif library";
      error → mapped message.
   5. Concurrent taps on the same document are collapsed (a set of in-flight document ids).
2. Call sites, each `if (UnigifConfig.isActive()) { label = "Add to UniGif"; action = UnigifUploader.add(…) } else { upstream code }`:

   | Place | Lines | Change |
   | :--- | :--- | :--- |
   | Message context menu items | `ChatActivity.java:50905, 50940` | Swap the label string; keep `OPTION_ADD_TO_GIFS` and the icon. |
   | Its handler | `ChatActivity.java:36497–36504` | In UniGif mode call the uploader and skip `saveGif`, the GIF hint and `addRecentGif`. |
   | Media viewer menu | `PhotoViewer.java:5699–5713` (+ where the `gallery_menu_savegif` item title is set — **find**) | Same swap, both the message and the page-block branch. |
   | Admin log | `ChannelAdminLogActivity.java:2280` (+ its menu label) | Same swap. |
   | GIF long-press preview | `ContentPreviewViewer.java:1103–1113, 1139–1142` | See step 3. |

3. `ContentPreviewViewer` GIF menu in UniGif mode:
   - `currentDocument != null` (a Telegram GIF previewed from an inline bot result or elsewhere): replace both the
     "Delete" (action 1) and "Save to GIFs" (action 2) entries with one "Add to UniGif" entry (new action constant).
   - `inlineResult` is a UniGif result (no document): no add entry; show "Delete" only per P2 (WP U.8).
4. Files that are GIFs by attribute but not MP4 (`image/gif` documents): upload with `Content-Type: image/gif`; the
   server converts.
5. Protected content: the menu items already sit behind the existing `noforwards` checks (`ChatActivity.java:50903`),
   so restricted chats do not offer the action. Do not add a path around that.

Acceptance: adding a GIF from a chat shows "Added to UniGif" and it appears on the "Newest" tab after reopening the
panel; adding it again shows "Already in your UniGif library"; a GIF that was never downloaded is downloaded and
then added; a key without the `upload` scope shows the permission message; KLIPY mode shows "Save to GIFs" and
behaves as before.

### WP U.8 — Delete from the library (S, proposal P2) — CODE WRITTEN, not compiled locally, not run on a device

Status: implemented as described below. The scope cache and `ensureScopes` are unit-tested (`UnigifConfigTest`,
`UnigifClientTest`; compiled and run with plain `javac` and JUnit against stubs for `AndroidUtilities` and
`RetroConfig`). `UnigifDeleter.java` and the changed upstream files were only parsed; the first real compile is
the CI build of the branch. Nothing was run on a device or against a real server, so the acceptance line below
is open. P2 is still a proposal; this WP builds it as proposed.

What differs from the steps below, and what was decided:
- Step 1: the scopes are stored together with the server URL and key they were read with, so a changed URL or
  key makes them unknown until the next `/me`. They are not saved across restarts. **Every** answered
  `GET /me` updates them (the settings test included), inside `UnigifClient.me`. "First use" is the GIF panel
  opening in UniGif mode (`checkUnigifMode`) and, as a fallback, the preview menu being built; a failed read is
  repeated at most once a minute (`UnigifClient.ensureScopes`).
- Step 2: while the scopes are not known yet the entry is not shown (a first long-press right after the app
  starts may come before the `/me` answer). There is no confirmation dialog: the server moves the item to its
  trash, and upstream's "Delete" for a saved GIF has none either.
- Step 2: the row is removed with a full rebind (`notifyDataSetChanged`), not an item-removal animation: the
  flow layout sizes its rows from the whole list. When the last loaded item of a list is deleted and the
  server has more, the first page is loaded again; otherwise the empty text is shown.
- A `404` counts as deleted (already removed from another device): the tile goes and the same bulletin shows.
- A "permission" or "key rejected" answer to a delete forgets the cached scopes, so they are read again.
- A second tap on a GIF whose delete is still running does nothing.
- The bulletin goes to the top fragment, as for "Add to UniGif".
- The new action constant is `nkbtn_unigif_delete` (115); the new delegate method is
  `ContentPreviewViewerDelegate.unigifDeleted(result)`, implemented by `EmojiView` only.
- Not handled: Telegram's sent-file row for the deleted GIF stays (it is only reachable through the tile).

Hook lines in upstream files: `ContentPreviewViewer.java` (`nkbtn_unigif_delete`, the delegate method, the menu
entry and its click branch), `EmojiView.java` (`unigifDeleted`, `ensureScopes` in `checkUnigifMode`,
`GifAdapter.removeUnigif`).

1. `UnigifConfig` caches the scopes from the last successful `GET /me` (refreshed by "Test connection" and once per
   process on first use).
2. `ContentPreviewViewer` (`:1103`): for a UniGif result with the `delete` scope cached, add "Delete" (red) →
   `UnigifClient.delete(id)` → on success remove the row from both adapters (`delegate.gifAddedOrDeleted()` currently
   only refreshes recents; add an `EmojiView` method that removes a result by id and notifies) and show
   "Moved to UniGif trash".
3. Without the scope the entry is not shown.

Acceptance: delete removes the tile immediately and the GIF is in the server's trash; a read-only key shows no entry.

### WP U.9 — The other three GIF search screens (M, second step) — CODE WRITTEN (2026-12-09), parse-checked only, not run on a device

Done (U.4–U.6 are still not accepted on a device, so this was written ahead of that):
- **Attach menu → Search → GIFs** (`PhotoPickerActivity`): with UniGif active, the GIF tab lists the library ("most used"
  for an empty query, else a search by the typed text, normalized as in the panel) with cursor paging. Each item is a
  `SearchImage` (`imageUrl` = MP4, `thumbUrl` = poster, else the preview MP4; `type = 1`) that keeps the UniGif result in
  `inlineResult` and has no `id` / `query_id` params. `ChatActivity.didSelectSearchPhotos` sends such a result through
  `UnigifSender` (remembered document or upload), not `prepareSendingBotContextResult`. Only the attach menu's search
  turns this on (`PhotoPickerSearchActivity.retroUseUnigif()`, called from `ChatAttachAlert`): the avatar and album
  pickers keep `@gif`, since their callers expect bot results. Errors show as a bulletin.
- **Story editor → stickers → GIFs** (`EmojiBottomSheet.GifPage`): with UniGif active the page lists the library in place
  of the GIF bot, without Telegram's recent GIFs (as in the panel), paging stops at the last page, and clearing the search
  goes back to "most used". The story editor needs a Telegram document for a GIF sticker, so a tap goes through the new
  `UnigifDocuments` behind a cancellable spinner (`UnigifStorySheet`): a document made earlier in this process, else a
  document Telegram remembers from sending the GIF in a chat (sent-file table, GIF documents only, not one marked stale),
  else the MP4 (from `UnigifMediaCache`, downloaded if needed) uploaded and turned into a document with
  `messages.uploadMedia` (`inputPeerSelf`, animated silent MP4, as `UnigifSender` builds it). No message is sent. The
  sticker is created with no parent object. Errors show as a toast (the editor has its own window).
- **Story gallery search** (`GalleryListView`): nothing to do. Its `SearchAdapter.type` is never set to
  `SEARCH_TYPE_GIFS`, so the screen only searches images (`imageSearchBot`).

Device checks still open: attach menu GIF tab lists, pages and searches the library, and a picked GIF is sent (normal
chat, secret chat, with a caption, scheduled); the media viewer's preview of a picked GIF plays; the story sticker sheet
lists the library and a tapped GIF appears as a moving sticker; the same GIF a second time is instant; the story
publishes with the GIF sticker animated.

Original plan:

| Screen | File | Result model | Approach |
| :--- | :--- | :--- | :--- |
| Attach menu → GIF search | `PhotoPickerActivity.java:1677–1714` | `MediaController.SearchImage` | Map `Gif` → `SearchImage` (`imageUrl` = MP4 URL, `thumbUrl` = poster, `type = 1`, size); the picker's own send path already handles URL-based search images (`SendMessagesHelper.java:11253`). **verify**. |
| Story sticker sheet → GIFs | `Stories/recorder/EmojiBottomSheet.java:476–501` | `BotInlineResult` | Reuse `UnigifResults`; the consumer downloads the file into the story editor — **read** how it resolves a result without `document`. |
| Story gallery search | `Stories/recorder/GalleryListView.java:1924–1951` | `BotInlineResult` → `MediaController.PhotoEntry` | Same as above. |

Until this WP lands, these screens keep using `@gif` in both modes; say so in the settings info text.

### WP U.10 — Strings, docs, checklist (S)

1. Strings in `res/values/strings_neko.xml` (English only; other locales fall back). Prefix `Unigif…`:
   provider row and options, URL, key, test connection and its results, info text, tab names, search hint, empty
   and error messages (WP U.2 table), "Add to UniGif", "Adding to UniGif…", "Added to UniGif",
   "Already in your UniGif library", "Moved to UniGif trash".
2. `docs/feature-matrix.md`: add a row for the feature. `docs/device-test-checklist.md`: add the acceptance lists
   from U.4–U.8.
3. `README.md` (repo root): one paragraph under features, including what data leaves the device (search text, the
   uploaded file and the Telegram document id go to the user's own server; nothing goes anywhere else).
4. Update the status column for this file in `docs/plans/README.md`.

### WP U.11 — Videos with sound: the panel's "Videos" page (M) — CODE WRITTEN, not compiled in the Android build, not run on a device

Server side (the unigif repo, migration `0004_videos`): a library item has a `kind`, either `gif` (stored silent,
loops) or `video` (keeps an AAC sound track; `has_audio` says whether it has one). `GET /gifs` takes
`kind=gif|video|any` and defaults to `gif`, so clients from before this WP never see videos. `POST /gifs` takes
`kind=gif|video|auto` and defaults to `gif`. A server from before videos ignores `kind` and sends no `kind` field.

Done:
- `UnigifModels.Gif` has `kind` (missing = `gif`) and `hasAudio`. `UnigifClient.listGifs` sends `kind=gif`,
  `listVideos` sends `kind=video`, and both drop items of any other kind themselves, so an old server's GIFs never
  reach the Videos page and a video never reaches the GIF page. `addVideo` uploads with `kind=video`. Media
  downloads of a video use a client with a 15-minute call timeout instead of 90 s.
- `UnigifResults`: a video becomes a result with the id prefix `ugv:` (GIFs keep `ugf:`); `type` stays `gif`, so
  the grid tile and the long-press preview play the silent preview MP4. `isUnigif` accepts both prefixes and
  `isVideo` tells them apart. The long-press preview of a video loads the preview MP4, not the full file.
- `UnigifSender`: a `ugv:` result is uploaded as a plain streamable video document (`video.mp4`, no
  `documentAttributeAnimated`), so Telegram shows a player with sound. A remembered document is reused only for
  the same kind of send. `ChatActivityEnterView` refuses the send with Telegram's own restriction text in a chat
  that does not allow videos.
- `UnigifVideosView` (new): the page. A grid of `ContextLinkCell` tiles (with a corner badge: speaker and
  length), endless scrolling by cursor, and a row of chips on top: "Most used", "Newest" and the library's popular
  hashtags (`GET /tags`). There is no text search on this page: the panel's search fields are tied to the other
  three pages. The list is re-read when the page is shown and the last load is more than a minute old.
- `EmojiView`: the page is pager item 3, after Stickers, with the tab title "Videos". It is in the pager only in
  UniGif mode and only when all three other pages are, so that the existing code that assumes items 0–2 is
  unaffected. The tab comes and goes when the provider changes (`checkUnigifMode`). `selected_page` = 3 remembers
  it; when the page is missing the panel opens on the GIFs instead. Tapping the current tab again scrolls to the
  top. A deleted item (WP U.8 preview "Delete") leaves this page too. Banned like the GIFs when stickers and GIFs
  are banned in the chat.
- "Add to UniGif as video": in the message menu (`ChatActivity`, any video message that is not a GIF, a round
  video or a video sticker, not in protected chats) and in the media viewer's menu. `UnigifUploader.addVideo`
  downloads from Telegram (10-minute wait), checks the file is complete, uploads with `kind=video`, and says
  "Added to UniGif as a GIF" when the server kept no sound or predates videos.
- `UnigifMediaCache.trim` no longer deletes `.part` files, which are downloads still being written.
- Tests: kind filtering and parameters, `has_audio`, `addVideo`, large downloads (`UnigifClientTest`); the `ugv:`
  prefix (`UnigifResultsTest`); trim and `.part` files (`UnigifMediaCacheTest`). They were run with plain `javac`
  and JUnit against stubs for the Android and Telegram classes, because this environment has no Android SDK; the
  Gradle unit tests still need a run.

Device checks still open: the page and its tab on a phone; a video tile animating; sending in a normal chat, a
group without video rights, and a secret chat; re-sending (the remembered document); "Add to UniGif as video"
with a video that is not yet downloaded.

## Order and dependencies

```
U.0 spike ─► U.1 settings ─► U.2 client ─► U.3 mapping ─► U.4 browse ─► U.5 search + tags
                                   │                          └──────► U.6 send ─► U.8 delete
                                   └────────────────────────► U.7 add
U.9 other screens (after U.4–U.6)        U.10 strings/docs (alongside each WP, closed last)
U.11 videos page (after U.4–U.8; needs a unigif server with migration 0004 for anything to show)
```

U.7 depends only on U.1 and U.2, so "Add to UniGif" can ship before the panel work if wanted.

## Risks and open points

| Risk / question | Handling |
| :--- | :--- |
| HTTP MP4 may not animate through `ImageLocation.getForPath(url)`. | Code reading says it does when `imageType = ANIMATION` is set (WP U.0); device check still open; options B/C remain as fallbacks. |
| The `http` path for document sends does not work in normal chats. | Confirmed by code reading (WP U.0): `UnigifSender` downloads the file itself. |
| Media URL has no `.mp4` suffix, so URL-extension checks treat it as a still image or `image/gif`. | Animation is forced with `imageType`; the sender names its cache file with the expression from WP U.0. A URL suffix cannot fix this. |
| `EmojiView` is a 10k-line upstream file that changes with every Telegram release; the hooks add merge cost. | Keep each hook to one `if (unigifMode)` line that calls into `app.retrogram.unigif`; list the hook lines in this file when done. |
| The API key is stored in plain app preferences, like the fork's other API keys. | Accepted for now; note it in the settings info text. Android Keystore-backed storage is a possible follow-up. |
| A user enters an `http://` URL. | Allowed (self-hosted LAN servers), with a visible warning (WP U.1 step 3). |
| Large library and `sort=used`: cursor stability while use counts change between pages. | Server concern; the client de-duplicates by id (`resultsMap`), so the worst case is a skipped item. |
| Uploading someone else's GIF to a personal server. | Same user intent as "Save to GIFs"; protected-content chats do not offer it (WP U.7 step 5). |
| No live test from CI: there is no UniGif server in the build environment. | Client logic is covered by `MockWebServer` tests; everything visual is on the device checklist. |
| P1–P3 are proposals. | Confirm with the owner before U.4 / U.8. |

## Out of scope

- UniGif through a Telegram inline bot (a possible third provider later).
- Tagging from the client (tag prompt on add, editing tags, the Unsorted queue).
- Browsing third-party providers through the server's `/search` endpoint and importing from them.
- Showing Telegram's saved GIFs and the UniGif library side by side.
- Per-account configuration, multiple servers.
- Server-sent events (`/events`) for live library updates; the panel reloads when it is opened.
