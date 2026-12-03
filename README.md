# Retrogram

Telegram for Android with the classic (pre-Liquid-Glass) UI and current Telegram features, built from Telegram and Nagram XF, with the feature set of Graph Messenger (Databite).

See [PLAN.md](PLAN.md). Reference sources are pinned submodules in `upstream/` (`git submodule update --init`).

Detailed per-phase work packages: [docs/plans/](docs/plans/README.md).

## Upstream (Nagram XF)

Current base: Telegram **13.4.3 (7403)** (DrKLO `ac44f6f2`, merged directly) on top of Nagram XF `dev` @ `b3eb3a75` (13.2.2).

The text below is the README of the imported Nagram XF 13.1.1 tree. Build instructions apply to Retrogram until Phase 0.2 rebrands it.

## Nagram XF

A fork of [Nagram X](https://github.com/risin42/NagramX) with additional features.
Includes most features from exteraGram and AyuGram.

### Sponsor

* [爱发电](https://ifdian.net/a/nagramxf)
* [Ko-fi](https://ko-fi.com/nagramxf)

### Download

* [Telegram Channel](https://t.me/NagramXF)
* [Telegram Beta Channel](https://t.me/NagramXFBetaAPKs)
* [GitHub Releases](https://github.com/Keeperorowner/NagramXF/releases)

### Compilation Guide

1. Clone the repository with its submodules:

    ```bash
    git clone --recursive --shallow-submodules https://github.com/Keeperorowner/NagramXF.git NagramXF
    ```

    If you already cloned the repository without submodules, run:

    ```bash
    git submodule update --init --recursive --depth=1
    ```

2. Obtain API credentials (`TELEGRAM_APP_ID` and `TELEGRAM_APP_HASH`) from [Telegram Developer Portal](https://my.telegram.org/auth). Create `local.properties` in the project root with:

   ```properties
   TELEGRAM_APP_ID=<your_telegram_app_id>
   TELEGRAM_APP_HASH=<your_telegram_app_hash>
   ```

3. For APK signing: Replace `release.keystore` with your keystore and add signing configuration to `local.properties`:

   ```properties
   KEYSTORE_PASS=<your_keystore_password>
   ALIAS_NAME=<your_alias_name>
   ALIAS_PASS=<your_alias_password>
   ```

4. For FCM support: Replace `TMessagesProj/google-services.json` with your own configuration file.

5. Replace project-specific metadata:

    - Set your Google Maps API key in the `com.google.android.maps.v2.API_KEY` meta-data entry in `TMessagesProj/src/main/AndroidManifest.xml`.
    - Set `BaseRemoteHelper.CHANNEL_METADATA_ID` in `TMessagesProj/src/main/java/tw/nekomimi/nekogram/helpers/remote/BaseRemoteHelper.java` to your metadata channel's numeric ID, without the `-100` prefix.

6. Open the project in Android Studio to start building.

### Continuous deployment to Telegram

Every push to the default branch (and every `v*` tag) posts the built APK to a Telegram channel, captioned with the commit message. Manual runs of the Build workflow can do the same with the `telegram` input. To enable it, add these repository secrets (Settings → Secrets and variables → Actions):

| Secret | Value |
| --- | --- |
| `TELEGRAM_BOT_APP_ID`, `TELEGRAM_BOT_APP_HASH` | API credentials from [my.telegram.org](https://my.telegram.org/auth) used only by the uploader, never compiled into the APK |
| `TELEGRAM_BOT_TOKEN` | Token of a bot from [@BotFather](https://t.me/BotFather); add the bot to the channel as an admin with "Post messages" |
| `TELEGRAM_CHAT_ID` | The channel: `@username` for a public one, or its numeric id (`-100…`) |

Without them the step is skipped with a warning. The upload goes through MTProto (`Tools/scripts/upload.py`), so the Bot API's 50 MB file limit doesn't apply. A failed upload leaves the build green and adds a warning.

The api_id / api_hash compiled into CI APKs come from separate, optional secrets: `TELEGRAM_BUILD_APP_ID` and `TELEGRAM_BUILD_APP_HASH`. Without them, branch builds use a placeholder that compiles but cannot log in (users can still enter their own in the app's custom API setting). Tag (release) builds require them.

### Notice

This project reverse-engineered and uses some code from closed-source projects.

For the functionality obtained through reverse engineering in this section, I listed the original developers as the contributors.

### Acknowledgments

- [NagramX](https://github.com/risin42/NagramX)
- [AyuGram](https://github.com/AyuGram/AyuGram4A)
- [Cherrygram](https://github.com/arsLan4k1390/Cherrygram)
- [exteraGram](https://github.com/exteraSquad/exteraGram)
- [OctoGram](https://github.com/OctoGramApp/OctoGram)
