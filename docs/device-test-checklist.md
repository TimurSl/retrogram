# Device test checklist (manual script, WP 5.4 first version)

**Signing (changed in the run after 22):** until run 22 every CI run signed its APK with a freshly generated key, so no CI build could be installed over another one
(Android refuses the update, or you had to uninstall and lose the local login). From the next run on, unofficial CI builds are signed with the fixed, public debug key
`tools/ci-debug.keystore` (alias/password `retrogram-ci`), so later CI APKs update in place. The first install of such a build still cannot update over an APK signed with another key.
That key is for debug builds only; releases use the real keystore from the CI secrets.

How to test a build: Actions tab → latest green "Build" run on the branch → artifact `retrogram-normal` (debug APK, signed with a throwaway key, 7-day
retention). It installs next to nothing else (package `app.retrogram.messenger`) and will not update over a differently signed build. Push notifications will not work
(placeholder `google-services.json`) and login needs a real `api_id` (open decision 2 in `docs/plans/README.md`), so what you can test depends on that.

Since 2026-11-22 all the classic switches below are on by default (fresh installs; a stored choice is kept). Send me screenshots (light and night theme if you can) and say which switch was on. Switches live in N-Settings → Retrogram.

## Switches (N-Settings → Retrogram)
| Switch | Default | Applies |
| :--- | :--- | :--- |
| Classic interface | on | after restart |
| Remote update checks | off | after restart |
| Classic settings page | on | next time Settings opens |
| Classic input bar (experimental) | on | chats opened afterwards |
| Classic chat header (experimental) | on | chats opened afterwards |
| Classic emoji panel (experimental) | on | chats opened afterwards |
| Classic round buttons (experimental) | on | chats opened afterwards |
| Classic theme colors (experimental) | on | after restart |
| Favorite chats | on | at once |
| Clean links when sending | on | at once |
| Clean links when opening | on | at once |
| Confirm with screen lock | off | at once |
| Scroll long chat titles | off | chats opened afterwards |
| Ask before reacting in chats you did not join | off | at once |
| Ask before banning from recent actions | on | at once |
| Remember poll settings | on | next poll |
| Snooze chats | on | at once |
| Sort albums by size | off | next time the attach menu loads albums |

## Checks
**Shell (tested once, 2026-11-07)**
- [x] Drawer opens, rows classic, account switcher works
- [x] Search icon in the action bar; folder pill under it
- [x] FAB: camera on the big button, pencil on the small one
- [ ] Tap search: pill opens, keyboard shows, back closes it; archive; "Connecting…" state; stories row
- [ ] Cold start, account switch and "open from notification" land on the same shell
- [ ] Back: chat → list, list with drawer open → closes drawer, root → exit
- [ ] Navigation bar: 3-button and gesture, list bottom and FAB not hidden

**Settings (classic page on)**
- [x] Page renders; rows present
- [ ] N-Settings card has no blank area (fixed in run 20)
- [ ] Every row opens its screen (`docs/settings-rows.md`); back animation; avatar change; account switcher
- [ ] "My Profile" in the drawer is unchanged and still the 13.x profile
- [ ] Turn the switch off: the new Settings screen opens

**Chat input bar (classic input on)**
- [ ] Bar is flat and full width, flush with the bottom, no gap above the nav bar
- [ ] Keyboard open/close animation, emoji panel switch, no jump
- [ ] Reply / edit / forward bar above the input
- [ ] Attach button, AI and rich-text buttons, send / voice, hold-to-record overlay
- [ ] Bot keyboard, scheduled/silent long-press sheet, search-in-chat bar, "join/mute" bottom bar
- [ ] Turn it off: the floating island returns (new chats)

**Chat header (classic chat header on)**
- [ ] Solid bar with back arrow, avatar, name and subtitle, menu; no floating pills
- [ ] First/last messages are not hidden under the bar; no fade/dim band over the list
- [ ] Pinned / translate panels under the bar, forum topics, search in chat, selection mode bar

**Emoji panel (classic emoji panel on)**
- [ ] Open emoji, GIFs, stickers: a full-width bottom bar with tab icons, search and backspace; no floating pill
- [ ] Tab switching, scrolling under the bar, backspace repeat, sticker settings button
- [ ] Inline search box (top of each page): normal grey box, readable hint/text in light and night; tab, category-strip and sticker-set-name colors

**Round buttons (classic round buttons on)**
- [ ] Page-down, mentions and reactions: solid circle (white on the default theme) with a soft shadow, arrow/icon visible, counter badge above it
- [ ] Press feedback, loading spinner while jumping to a far message, search-in-chat up/down arrows, reply/forward buttons in selection mode, channel buttons
- [ ] Night theme: circle and icon contrast; turn it off: glass circles return (new chats)

**Classic theme colors (switch on, restart, theme "Blue" / default)**
- [ ] Chat list: blue action bar with white icons and title, white status text; search icon; folder tabs
- [ ] Chat screen action bar, profile and settings pages, sheets and dialogs: nothing unreadable (dark text on dark, white on white)
- [ ] Switch to a dark theme and back: no leftovers

**Top panels, attach and share sheets (retro on; added 2026-11-22, not yet seen)**
- [ ] Chat list: call bar / archive hint / auth hint under the folder tabs are a flat full-width strip, no rounded card, no fade band under the tabs
- [ ] Attach sheet (paperclip): bottom tab bar is a full-width solid strip, no floating pill, no fade behind it; tabs still tappable and scroll if many
- [ ] Share sheet: caption bar, "Send" bar and the emoji panel under the caption are flat and full width, no fade at the bottom

**Restored chat-list changes and message side buttons (added 2026-11-23, not yet seen)**
- [ ] Opening the side panel moves and dims the chat list a little (phones); closing returns it
- [ ] Pinned chats have a slightly lighter band; status dot on avatars (grey offline, accent online)
- [ ] Three-dots menu on the chat list lists Saved Messages, Archive, Feed, Hashtags+, Favorites, Games, Scan QR, In-app browser
- [ ] Classic input on: the area behind the system navigation bar is the input bar colour, not the wallpaper
- [ ] Settings > Retrogram > "Edit button beside your messages" on: a pencil sits left of your own editable messages; tap starts editing; no pencil on polls, stories, messages past the edit window
- [ ] "Save button beside messages" on (default): a bookmark sits right of other people's messages in groups and private chats (not in channels, which keep the forward arrow, nor in Saved Messages or no-forward chats); tap forwards to Saved Messages and shows the undo bar
- [ ] Message menu "Add to Favorites" (star) on a message; open Favorites from the three-dots menu, the message is listed. Delete or clear that chat, reopen Favorites: the text/caption copy and the chat name are still there (media file only if still cached)

**Classic tab strips and header colour (retro on; added 2026-11-27, not yet seen)**
- [ ] Chat list with folders: tabs sit on a full-width strip in the action bar colour (blue with Classic theme colors), a white 4dp line under the selected folder's name, no rounded pill; switching folders slides the line; unread counters readable
- [ ] Chat list header (status bar, action bar, stories row) is one solid colour: blue with Classic theme colors, white with them off; icons and title readable; the "+" ring on your story avatar blends in
- [ ] Select a chat (long press): header and tabs turn to the selection colours; cancel: back to blue, counters still readable
- [ ] Archive: grey (archived) header with white icons (Classic theme colors on)
- [ ] Search in the chat list: white header, Chats / Media / Links ... tabs with an underline (no pill), full width
- [ ] Profile of a user or group, scroll down to media: Media / Files / Links / Voice ... tabs fill the width on a white strip with a thin line under it and an underline under the selected tab; no floating pill; the first row of media is not hidden under the tabs
- [ ] Settings > Data and Storage > Data usage, and a channel's Boosts page: underline under the selected tab

**Input icons, send button, attach caption, photo editor (retro on; added 2026-11-28, not yet seen)**
- [ ] Chat input bar: emoji, attach, bot, "/" and other icons are opaque grey (not a dark translucent tint) in the default theme; light grey-blue in Night; page-down/mentions button icons the same grey
- [ ] Type a message: the send button is a blue paper plane with no filled circle/pill behind it (Classic input bar on); paid-message chats still show the price pill; long-press send still opens the preview/menu
- [ ] Channel you are subscribed to: the bottom "Mute"/"Unmute" label is blue on the flat bar; pressing it shows a square highlight, not a pill
- [ ] Attach sheet, pick a photo: the caption field is a flat full-width bar (no rounded floating field); open the emoji panel from it: square top edge
- [ ] Photo editor (attach → photo → tap it): the crop/paint/tune row has no pill behind it; the send button is a plain blue circle without a lighter ring

**Caption font and animation speed (added 2026-12-03, not yet seen)**
- [ ] With a custom font picked (Settings > Retrogram > Font, restart): the media caption field (attach sheet and photo viewer "Add a caption...") shows the hint and the typed text in that font, same as the chat input bar; with the default font nothing changes
- [ ] Settings > Retrogram > Animations > Animation speed = Faster (2x): context menus, three-dots menus, attach/share sheets, dialogs, bulletins, the drawer and screen transitions open and close about twice as fast; menu items no longer trail in one by one slowly; applies without a restart
- [ ] Back to Normal: everything returns to the usual speed. With Developer options > Animator duration scale = 0.5x the two multiply; with animations off it stays off
- [ ] Stickers, GIFs, videos and voice playback keep their normal speed at Fastest (3x)

**Locked and hidden chats (Settings > Retrogram > Privacy > Locked and hidden chats; added 2026-12-09, not yet seen)**
- [ ] Turn on "Lock chats": it asks for a new code first (PIN, or "Use a password instead"), entered twice; the switch is on afterwards
- [ ] Open a chat, ⋮ > Lock chat: a bulletin says it is locked; the chat stays open. Leave it and tap it again: the code screen (avatar, name, field, keyboard up) comes first; the right PIN opens the chat with a normal slide; a wrong one shakes the field and says "Wrong code"; 6 wrong tries block input for 30 s
- [ ] Long-press the locked chat in the list: no preview pops up (selection mode as usual). Open it from search, from a notification, from a home-screen shortcut and from a t.me link: the code screen comes first every time
- [ ] Lock again = When I leave the chat: open the locked chat, press Home, come back: the code screen covers it; Back on that screen closes the chat. With After 1 minute: leaving the chat and coming back within a minute does not ask again
- [ ] A message in a locked chat: the notification says "New message" with no name, photo, text or reply button
- [ ] "Unlock with fingerprint" on: the code screen shows the fingerprint prompt by itself; Use code falls back to the field
- [ ] Turn on "Hide chats" (warning dialog), then ⋮ > Hide chat in a chat: it disappears from the chat list, its folder tab, the archive, search (chats, messages, recent searches, top people row) and the share sheet
- [ ] Long-press the chat list title: the code screen, then "Hidden chats" with the chat; tap opens it, long-press offers Unhide / Lock; Add chats picks more from the normal list
- [ ] A message in a hidden chat: no notification (Notifications = Off), or one without name and text (Without name and text)
- [ ] Settings > Retrogram > Locked and hidden chats asks for the code once one is set; turning a switch off there shows the chats again
- [ ] Tablet / landscape split view: opening a locked chat from the left column shows the code screen, then the chat in the right column
- [ ] Hide a contact's chat (or ⋮ > Hide chat on their profile, also for a contact you never wrote to): they vanish from Contacts (both sort orders), contact search, New group / Add members, the attach menu's contact search, the calls list (paging past them still loads older calls), the birthday hint and the stories row (also when swiping on in the story viewer); they appear in Hidden chats; Unhide brings them back everywhere without a restart
- [ ] The hidden contact can still be picked in Settings > Privacy > Last Seen > Never Share With > Add users, and in a story's privacy lists

**Auto-reply (Settings > Retrogram > Auto-reply; added 2026-12-09, not yet seen; use a second account to send)**
- [ ] Turning it on shows the spam warning; Cancel leaves it off
- [ ] Add rule: empty text, no "Reply to" box ticked, a keyword match without keywords or no day each refuse to save with a shake and a message; Back with changes asks Save / Discard
- [ ] Rule "Any message", contacts + others, every day, all day, After 24 hours: with Retrogram in the background a message from the other account gets the reply within seconds; a second message gets none; the stats line counts 1
- [ ] "Only when I'm not using the app" on: with Retrogram open on screen nothing is sent; off: it answers while open too
- [ ] `{name}` in the text becomes the sender's first name
- [ ] Keyword rule ("price", Containing a keyword) above an "Any message" rule: "what's the price?" gets the keyword reply, "hello" the other one
- [ ] Schedule 22:00–07:00 on one day only: answers that night, not the next evening
- [ ] Group: a plain message gets nothing; a message that mentions you or replies to you gets a reply quoting it (rule with "Groups" ticked)
- [ ] Muted chat: no reply while "Skip muted chats" is on
- [ ] Bot, channel, Saved Messages, a secret chat: never answered
- [ ] Two phones both running auto-reply to each other: at most one reply a minute each way, and it stops at 20 an hour
- [ ] Switch on a rule row toggles it; long-press offers Turn off / Move up / Delete; "Forget who was answered" lets the same sender get a reply again
- [ ] Premium account: "Telegram Business away message" opens Telegram's own away message settings

**Voice changer (Settings > Retrogram > Voice changer; added 2026-12-09, not yet heard)**
- [ ] Record a test: asks for the microphone once; records up to 5 s (tap to stop early), then plays it back with the chosen effect; each effect sounds as named, no clicks or crackle
- [ ] With the switch on and Robot chosen, record a voice message: the lock → stop → listen preview already sounds robotic; the sent message does too, on another device
- [ ] Same with the new recorder (AudioRecorderV2) on and off on the audio recorder settings page, and with noise suppression on
- [ ] Pause and resume a locked recording: the effect continues after resuming
- [ ] Chat ⋮ > Voice effect: the list shows a check at the current effect; picking one shows "Voice messages: …"; None gives your own voice back
- [ ] Round video messages and calls keep your own voice
- [ ] Long recording (2 min) with Chipmunk: no stutter in the recording timer, phone does not get warm (note device)

**Contact watch (Settings > Retrogram > Contact watch; added 2026-12-09, not yet seen; use a second account as the watched person)**
- [ ] Turn it on; in the chat with the second account ⋮ > Watch changes: a bulletin with "Change log" opens that person's (empty) log; the menu entry now reads Stop watching
- [ ] On the second account change the first name, the username, the profile photo, then remove the photo: each appears in the log with old → new, newest first, and as a notification (Notify about profile changes on)
- [ ] Second account in your contacts under another name: changing their real name is still logged (the saved name stays in the chat list)
- [ ] Notify when they come online on: opening Telegram on the second account notifies "came online"; closing it logs "went offline" (when their last seen is visible to you)
- [ ] Second account hides last seen: no online / offline entries appear
- [ ] Hide or lock the chat with the second account: changes are still logged but no notification appears
- [ ] Restart the app: the log and the watched list are still there; no burst of fake changes after the restart
- [ ] Watched people: tap shows the person's log, long-press > Stop watching keeps their log; the delete button on a log clears it

**Download manager (Settings > Retrogram > Download manager; added 2026-12-09, not yet seen)**
- [ ] Start downloading two big files from chats: both appear under Downloading with percent and size, updating every second; tap pauses / resumes one; Pause all / Resume all work; Telegram's downloads tab in search shows the same state
- [ ] Long-press a running download > Cancel download: it disappears and the partial file is gone (chat shows the download button again)
- [ ] Turn on Only on Wi-Fi, switch to mobile data: running downloads pause and show "Waiting for Wi-Fi"; a file paused by hand stays "Paused"; back on Wi-Fi only the waiting ones continue
- [ ] On mobile data with Only on Wi-Fi, tap a file in a chat: a bulletin says it waits for Wi-Fi; in the manager, Download now starts it anyway
- [ ] Only at certain hours with a window starting in two minutes: downloads wait, then start by themselves when the window opens (app open)
- [ ] Restart the app while files wait: after the restart they still wait and continue when allowed
- [ ] Finished: tap opens the file; Save all to device puts photos and videos in the gallery and documents in Downloads, with a "Files saved" bulletin; Show in chat jumps to the message; Delete file removes it
- [ ] Drawer: enable "Download manager" and "Contact watch" in the sidebar manager; both open their screens

**Chat categories and favorite chats (Settings > Retrogram > Chat categories; added 2026-12-10, not yet seen)**
- [ ] Chat folders shows "Create a local category" below the folders, also when you are at Telegram's folder limit; create one with a name, an icon and 3 chats: a tab appears, its row says "Only on this device, 3 chats"
- [ ] Add more chats than Telegram allows in one folder (over 100 without Premium): no limit sheet; the picker's subtitle shows a plain count
- [ ] The category's editor has no "Share folder" section; long-press its tab > Edit opens it; a built-in folder (e.g. Bots) still says it cannot be edited
- [ ] Unread badge on the category tab counts its chats; reorder tabs and restart: the order and the category stay
- [ ] Open Telegram on another device: the category is not there, and your server folders there are unchanged
- [ ] Chat list: select one chat > ⋮ > Add to favorite chats: a "Favorites" tab with a star appears; select it again: the item says Remove; remove it: the tab disappears
- [ ] Select three chats, one already a favorite: the item says Add; afterwards all three are in Favorites; select those three: Remove takes all out
- [ ] A chat's ⋮ > Add to favorite chats / Remove from favorite chats, bulletin each time; not offered in a secret chat
- [ ] Settings > Retrogram > Favorite chats off: both menu items are gone, the Favorites tab stays until you delete it

**Link cleaner (Settings > Retrogram > Links; added 2026-12-10, not yet seen)**
- [ ] Send `https://youtu.be/abc?si=xyz&t=42`: the sent message reads `https://youtu.be/abc?t=42`
- [ ] Send a text link (Ctrl+K / format menu) whose target has `utm_source=...`: the text stays, the target is cleaned
- [ ] Tap a link `https://l.facebook.com/l.php?u=https%3A%2F%2Fexample.com%2F` in a message: example.com opens directly
- [ ] Both switches off: links are sent and opened unchanged
- [ ] N-settings > Chat > fix link preview on, type an x.com status link: the preview loads (from fixupx)

**Confirm with screen lock (Settings > Retrogram; added 2026-12-10, not yet seen)**
- [ ] Switch on, delete a chat: after Telegram's dialog the fingerprint / PIN prompt appears; cancel it: the chat stays
- [ ] Confirm it: the chat is deleted, with the usual undo bulletin
- [ ] Clear history, leave a group, delete several selected chats: each asks once, not twice
- [ ] Clear the cache of a public channel you are not in: no prompt
- [ ] Log out: the prompt appears before logging out; cancel keeps you logged in
- [ ] Phone without a screen lock: the switch on changes nothing
- [ ] Switch off (default): no prompt anywhere

**Scroll long chat titles (Settings > Retrogram; added 2026-12-10, not yet seen)**
- [ ] On: open a chat with a name longer than the header: it scrolls slowly; a short name does not move; verified / premium badges stay readable
- [ ] Off (default): the long name ends in "..." as before

**Snooze chats (Settings > Retrogram; added 2026-12-10, not yet seen)**
- [ ] Select a chat > ⋮ > Snooze > 1 hour: the chat moves to the archive, shows muted, bulletin "Chat snoozed until ..."
- [ ] Keep the app open past the hour: the chat comes back to the main list and is unmuted
- [ ] Snooze for 1 hour, close the app, open it two hours later: the chat is back once the chat list shows
- [ ] Select three chats > Snooze: "3 chats snoozed until ..."; Saved Messages in the selection hides Snooze; Snooze is not offered inside the archive
- [ ] Unarchive a snoozed chat by hand before the time: nothing odd happens when the time is up

**Small tweaks (Settings > Retrogram; added 2026-12-10, not yet seen)**
- [ ] Poll: create a poll with anonymous off and multiple answers on, send it; the next poll in a group starts that way; in a channel it starts anonymous; "Quiz" from the attach menu still opens a quiz
- [ ] Sort albums by size on: the attach menu's album list shows All / Camera first, then the biggest album
- [ ] Ask before reacting on: open a public channel you have not joined, react: "Send reaction?"; React sends it, a second reaction in that channel does not ask; cancel sends nothing; a chat you are in never asks; a star reaction shows Telegram's own sheet only
- [ ] Recent actions of a group you admin: long-press a message > Ban: "Ban member" asks; Cancel bans nobody; Ban removes the user with the usual bulletin

**Glass leftovers (retro on)**
- [ ] Any blurred or translucent panel you can find: share sheet, attach sheet, photo viewer, profile of another user, chat action bar, top panels (pinned, translate)
- [ ] Scrolling a long chat and the chat list feels smooth (note device and refresh rate)

**UniGif on other screens (WP U.9; UniGif selected and set up in Settings > Retrogram; added 2026-12-09, not yet seen)**
- [ ] Attach menu > search icon > GIFs: the library's most used GIFs may appear only after a search (type a word: matching GIFs; scroll: more load); pick one and send: it arrives as a normal GIF; again with a caption, scheduled, and in a secret chat
- [ ] Tap a GIF there: the preview plays
- [ ] Story editor > stickers > GIFs: the library is listed (no Telegram recents); tap a GIF: a short spinner, then a moving sticker; the same GIF again is instant; the published story shows it animated
- [ ] Turn the server off and repeat: an error bulletin (attach menu) or toast (story editor); nothing is sent or added
- [ ] Change your profile photo > search > GIFs still uses Telegram's GIF search

**Shot and Quote photo (app.retrogram.shot; added 2026-12-10, not yet seen)**
- [ ] Group chat: select 3 messages from two people (one with a reply, one with reactions) > ⋮ > Shot: the preview shows them as in the chat, avatars at the bottom of each run, date pill on top; Send posts a PNG; Save puts it in the gallery; Share opens the share sheet
- [ ] Shot options: time off hides times; reactions off and replies off hide them (the chat itself unchanged); admin titles off; avatars off; reveal spoilers shows spoiler text; scale 3× gives a bigger file
- [ ] Shot backgrounds: chat wallpaper, colour (pick a preset and a custom `red/blue`), photo (pick one, darken 40%), GIF (pick one: the preview moves, Send posts an animated GIF), transparent (Send as file keeps transparency)
- [ ] Shot with an album and 12 messages, messages per page 5: several pages ("Page 1 of 3"), the album not split; Send posts them as one album
- [ ] Quote photo of one text message: a sticker like the Quotly bot's (glass bubble, coloured name, avatar); Send posts it as a sticker
- [ ] Quote photo types: PNG (sent as a photo; as a file keeps transparency), Picture (backdrop, margin, shadow; set a signature: it shows bottom right), Story (720×1280)
- [ ] Quote options: classic style, bubble colours (default, white, random twice: new colours, custom `//teal`, invalid text: error), include reply, media show / crop / hide on a photo with caption, forwards as their author on and off, a voice message (waveform row), a file, a sticker
- [ ] Long-press a single message: Shot and Quote photo are there; Settings > Retrogram > "Shot and Quote photo in message menu" off removes them (selection menu keeps them); a secret chat and a protected group never offer them
- [ ] Settings > Retrogram > Shot / Quote photo: the defaults pages change the same options; Reset to defaults

**Not testable yet**: calls, push, `plugins=true` builds (`-plugins` APK is not uploaded by default; run the workflow manually with `plugins` and `upload` on).
