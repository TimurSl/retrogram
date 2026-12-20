package tw.nekomimi.nekogram.settings;

import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.text.TextUtils;
import android.view.View;

import androidx.annotation.NonNull;
import androidx.recyclerview.widget.RecyclerView;

import app.retrogram.RetroConfig;
import app.retrogram.RetroFont;
import app.retrogram.unigif.UnigifClient;
import app.retrogram.unigif.UnigifConfig;
import app.retrogram.unigif.UnigifErrors;
import app.retrogram.unigif.UnigifModels;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UndoView;

import java.util.ArrayList;

import okhttp3.Call;

import tw.nekomimi.nekogram.config.CellGroup;
import tw.nekomimi.nekogram.config.cell.AbstractConfigCell;
import tw.nekomimi.nekogram.config.cell.ConfigCellCustom;
import tw.nekomimi.nekogram.config.cell.ConfigCellDivider;
import tw.nekomimi.nekogram.config.cell.ConfigCellHeader;
import tw.nekomimi.nekogram.config.cell.ConfigCellSelectBox;
import tw.nekomimi.nekogram.config.cell.ConfigCellText;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextCheck;
import tw.nekomimi.nekogram.config.cell.ConfigCellTextDetail;

/** Settings → Retrogram. Holds the switches from {@link RetroConfig} and the GIF provider section (docs/plans/08-unigif.md, WP U.1). */
public class RetrogramSettingsActivity extends BaseNekoXSettingsActivity {

    private ListAdapter listAdapter;

    private final CellGroup cellGroup = new CellGroup(this);

    private final AbstractConfigCell headerInterface = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.RetrogramInterface)));
    private final AbstractConfigCell retroUiRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.retroUi, getString(R.string.RetroUiInfo)));
    private final AbstractConfigCell remoteMetadataRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.remoteMetadata, getString(R.string.RetroRemoteMetadataInfo)));
    private final AbstractConfigCell classicSettingsRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.classicSettings, getString(R.string.RetroClassicSettingsInfo)));
    private final AbstractConfigCell classicInputRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.classicInput, getString(R.string.RetroClassicInputInfo)));
    private final AbstractConfigCell classicChatHeaderRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.classicChatHeader, getString(R.string.RetroClassicChatHeaderInfo)));
    private final AbstractConfigCell classicEmojiPanelRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.classicEmojiPanel, getString(R.string.RetroClassicEmojiPanelInfo)));
    private final AbstractConfigCell classicRoundButtonsRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.classicRoundButtons, getString(R.string.RetroClassicRoundButtonsInfo)));
    private final AbstractConfigCell classicColorsRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.classicColors, getString(R.string.RetroClassicColorsInfo)));
    private final AbstractConfigCell editMessageButtonRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.editMessageButton, getString(R.string.RetroEditMessageButtonInfo)));
    private final AbstractConfigCell saveMessageButtonRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.saveMessageButton, getString(R.string.RetroSaveMessageButtonInfo)));
    private final AbstractConfigCell desktopCopyFormatRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.desktopCopyFormat, getString(R.string.RetroDesktopCopyFormatInfo)));
    private final AbstractConfigCell dividerInterface = cellGroup.appendCell(new ConfigCellDivider());

    // Font. The row shows the picked file's name; updateFontRow() swaps it when the choice changes.
    private static final int REQUEST_CODE_FONT = 6972;
    private final AbstractConfigCell headerFont = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.RetrogramFont)));
    private AbstractConfigCell fontRow = cellGroup.appendCell(newFontRow());
    private final AbstractConfigCell fontInfoRow = cellGroup.appendCell(new ConfigCellCustom("RetroFontInfo", CellGroup.ITEM_TYPE_TEXT, false));
    private final AbstractConfigCell dividerFont = cellGroup.appendCell(new ConfigCellDivider());

    // Animation speed ("quicker animations", app.retrogram.RetroAnimations). Live.
    private final AbstractConfigCell headerAnimations = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.RetrogramAnimations)));
    private final AbstractConfigCell animationSpeedRow = cellGroup.appendCell(new ConfigCellSelectBox(null, RetroConfig.animationSpeed, new String[]{
            getString(R.string.RetroAnimationSpeedNormal),
            getString(R.string.RetroAnimationSpeedFast),
            getString(R.string.RetroAnimationSpeedFaster),
            getString(R.string.RetroAnimationSpeedFastest),
    }, null));
    private final AbstractConfigCell animationSpeedInfoRow = cellGroup.appendCell(new ConfigCellCustom("RetroAnimationSpeedInfo", CellGroup.ITEM_TYPE_TEXT, false));
    // How long a tap on a message waits before its menu opens. Live (read when a chat resumes).
    private final AbstractConfigCell messageMenuDelayRow = cellGroup.appendCell(new ConfigCellSelectBox(null, RetroConfig.messageMenuDelay, new String[]{
            getString(R.string.RetroMessageMenuDelayInstant),
            getString(R.string.RetroMessageMenuDelayShort),
            getString(R.string.RetroMessageMenuDelayDoubleTap),
    }, null));
    private final AbstractConfigCell messageMenuDelayInfoRow = cellGroup.appendCell(new ConfigCellCustom("RetroMessageMenuDelayInfo", CellGroup.ITEM_TYPE_TEXT, false));
    private final AbstractConfigCell dividerAnimations = cellGroup.appendCell(new ConfigCellDivider());

    // Graph features (app.retrogram.graph, docs/plans/06-graph-features.md). Locked and hidden chats (WP 6.1 / 6.2): the page asks for the code itself.
    private final AbstractConfigCell headerPrivateChats = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.RetrogramGraphFeatures)));
    private final AbstractConfigCell privateChatsRow = cellGroup.appendCell(new ConfigCellText("RetroPrivateChats", () -> app.retrogram.graph.PrivateChatsSettingsActivity.open(this)));
    // Auto-reply (app.retrogram.graph, WP 6.3).
    private final AbstractConfigCell autoReplyRow = cellGroup.appendCell(new ConfigCellText("RetroAutoReply", () -> presentFragment(new app.retrogram.graph.AutoReplySettingsActivity())));
    // Voice changer (app.retrogram.graph, WP 6.4).
    private final AbstractConfigCell voiceChangerRow = cellGroup.appendCell(new ConfigCellText("RetroVoiceChanger", () -> presentFragment(new app.retrogram.graph.VoiceChangerSettingsActivity())));
    // Shot and Quote photo of selected messages (app.retrogram.shot): their defaults, and the single-message menu entries.
    private final AbstractConfigCell shotDefaultsRow = cellGroup.appendCell(new ConfigCellText("RetroShotDefaultsShot", () -> presentFragment(app.retrogram.shot.ShotActivity.defaults(app.retrogram.shot.ShotSettings.MODE_SHOT))));
    private final AbstractConfigCell quoteDefaultsRow = cellGroup.appendCell(new ConfigCellText("RetroShotDefaultsQuote", () -> presentFragment(app.retrogram.shot.ShotActivity.defaults(app.retrogram.shot.ShotSettings.MODE_QUOTE))));
    private final AbstractConfigCell shotInMessageMenuRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.shotInMessageMenu, getString(R.string.RetroShotInMessageMenuInfo)));
    // Contact watch / change log (app.retrogram.graph, WP 6.6).
    private final AbstractConfigCell contactWatchRow = cellGroup.appendCell(new ConfigCellText("RetroWatch", () -> presentFragment(new app.retrogram.graph.ContactWatchActivity(0))));
    // Screen lock before deleting chats or logging out (app.retrogram.RetroConfirm, from Inugram).
    private final AbstractConfigCell confirmDestructiveRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.confirmDestructive, getString(R.string.RetroConfirmDestructiveInfo)));
    // Long chat titles scroll in the chat header (from Inugram's feature list).
    private final AbstractConfigCell scrollLongTitlesRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.scrollLongTitles, getString(R.string.RetroScrollLongTitlesInfo)));
    // Small tweaks from other clients' feature lists (app.retrogram.tweaks.RetroTweaks).
    // Server banner above the chat list, such as the Roskomnadzor (RKN) registration notice (DialogsActivity.updateDialogsHint). Live.
    private final AbstractConfigCell hideServerBannerRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.hideServerBanner, getString(R.string.RetroHideServerBannerInfo)));
    private final AbstractConfigCell chatSnoozeRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.chatSnooze, getString(R.string.RetroChatSnoozeInfo)));
    private final AbstractConfigCell confirmReactionsRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.confirmReactionsNotJoined, getString(R.string.RetroConfirmReactionsNotJoinedInfo)));
    private final AbstractConfigCell confirmBanRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.confirmBanFromLog, getString(R.string.RetroConfirmBanFromLogInfo)));
    private final AbstractConfigCell rememberPollRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.rememberPollSettings, getString(R.string.RetroRememberPollSettingsInfo)));
    private final AbstractConfigCell sortAlbumsRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.sortAlbumsBySize, getString(R.string.RetroSortAlbumsBySizeInfo)));
    // Download manager (app.retrogram.graph, WP 6.5).
    private final AbstractConfigCell downloadsRow = cellGroup.appendCell(new ConfigCellText("RetroDownloads", () -> presentFragment(new app.retrogram.graph.DownloadManagerActivity())));
    // Chat categories (WP 6.8) and favorite chats (app.retrogram.graph.ChatCategories): Telegram's folder screen, where "Create a local category" sits.
    private final AbstractConfigCell chatCategoriesRow = cellGroup.appendCell(new ConfigCellText("RetroChatCategories", () -> presentFragment(new org.telegram.ui.FiltersSetupActivity())));
    private final AbstractConfigCell chatFavoritesRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.chatFavorites, getString(R.string.RetroChatFavoritesInfo)));
    private final AbstractConfigCell chatCategoriesInfoRow = cellGroup.appendCell(new ConfigCellCustom("RetroChatCategoriesInfo", CellGroup.ITEM_TYPE_TEXT, false));
    private final AbstractConfigCell dividerPrivateChats = cellGroup.appendCell(new ConfigCellDivider());

    // Link cleaning (app.retrogram.links.LinkCleaner): tracking parameters and redirect wrappers. Live.
    private final AbstractConfigCell headerLinks = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.RetrogramLinks)));
    private final AbstractConfigCell cleanLinksOnSendRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.cleanLinksOnSend, getString(R.string.RetroCleanLinksOnSendInfo)));
    private final AbstractConfigCell cleanLinksOnOpenRow = cellGroup.appendCell(new ConfigCellTextCheck(RetroConfig.cleanLinksOnOpen, getString(R.string.RetroCleanLinksOnOpenInfo)));
    private final AbstractConfigCell cleanLinksInfoRow = cellGroup.appendCell(new ConfigCellCustom("RetroCleanLinksInfo", CellGroup.ITEM_TYPE_TEXT, false));
    private final AbstractConfigCell dividerLinks = cellGroup.appendCell(new ConfigCellDivider());

    // XMPP client (app.retrogram.xmpp).
    private final AbstractConfigCell headerXmpp = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.RetrogramXmpp)));
    private final AbstractConfigCell xmppChatsRow = cellGroup.appendCell(new ConfigCellText("XmppSettingsChats", () -> presentFragment(new app.retrogram.xmpp.ui.XmppChatsActivity())));
    private final AbstractConfigCell xmppAccountsRow = cellGroup.appendCell(new ConfigCellText("XmppSettingsAccounts", () -> presentFragment(new app.retrogram.xmpp.ui.XmppAccountsActivity())));
    private final AbstractConfigCell dividerXmpp = cellGroup.appendCell(new ConfigCellDivider());

    // GIF provider. The UniGif rows are only in the list while UniGif is selected (see updateGifRows).
    private final AbstractConfigCell headerGifs = cellGroup.appendCell(new ConfigCellHeader(getString(R.string.RetrogramGifs)));
    private final AbstractConfigCell gifProviderRow = cellGroup.appendCell(new ConfigCellSelectBox(null, RetroConfig.gifProvider, new String[]{
            getString(R.string.UnigifProviderKlipy),
            getString(R.string.UnigifProviderUnigif),
    }, null));
    private final AbstractConfigCell unigifUrlRow = new ConfigCellTextDetail(RetroConfig.unigifUrl, null, getString(R.string.UnigifUrlHint),
            UnigifConfig::normalizeUrl,
            (raw, normalized) -> !normalized.isEmpty() && !UnigifConfig.isValidUrl(normalized),
            value -> TextUtils.isEmpty(value) ? getString(R.string.UnigifUrlHint) : value);
    private final AbstractConfigCell unigifKeyRow = new ConfigCellTextDetail(RetroConfig.unigifKey, null, null,
            String::trim,
            (raw, trimmed) -> false,
            RetrogramSettingsActivity::maskKey);
    private final AbstractConfigCell unigifTestRow = new ConfigCellText("UnigifTestConnection", this::testUnigifConnection);
    private final AbstractConfigCell unigifInfoRow = cellGroup.appendCell(new ConfigCellCustom("UnigifInfo", CellGroup.ITEM_TYPE_TEXT, false));

    public RetrogramSettingsActivity() {
        updateGifRows();
    }

    private ConfigCellText newFontRow() {
        String name = RetroFont.selectedName();
        return new ConfigCellText("RetroFont", name != null ? name : getString(R.string.RetroFontDefault), this::showFontDialog);
    }

    private void updateFontRow() {
        int index = cellGroup.rows.indexOf(fontRow);
        if (index < 0) {
            return;
        }
        fontRow = newFontRow();
        fontRow.bindCellGroup(cellGroup);
        cellGroup.rows.set(index, fontRow);
        addRowsToMap(cellGroup);
        if (listAdapter != null) {
            listAdapter.notifyDataSetChanged();
        }
    }

    private void showFontDialog() {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }
        boolean custom = RetroFont.selectedName() != null;
        ArrayList<CharSequence> items = new ArrayList<>();
        items.add(getString(R.string.RetroFontChoose));
        if (custom) {
            items.add(getString(R.string.RetroFontReset));
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(context, getResourceProvider());
        builder.setTitle(getString(R.string.RetroFont));
        builder.setItems(items.toArray(new CharSequence[0]), (dialog, which) -> {
            if (which == 0) {
                openFontPicker();
            } else {
                RetroFont.reset();
                updateFontRow();
                tooltip.showWithAction(0, UndoView.ACTION_NEED_RESTART, null, null);
            }
        });
        builder.setNegativeButton(getString(R.string.Cancel), null);
        showDialog(builder.create());
    }

    private void openFontPicker() {
        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
        // Fonts have no reliable MIME type across file managers, so offer every file and let RetroFont validate it.
        intent.setType("*/*");
        intent.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"font/ttf", "font/otf", "font/sfnt", "application/x-font-ttf", "application/x-font-otf", "application/x-font-opentype", "application/vnd.ms-opentype", "application/octet-stream"});
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(intent, REQUEST_CODE_FONT);
        } catch (ActivityNotFoundException e) {
            showFontError(getString(R.string.RetroFontError));
        }
    }

    @Override
    public void onActivityResultFragment(int requestCode, int resultCode, Intent data) {
        if (requestCode == REQUEST_CODE_FONT) {
            Uri uri = resultCode == Activity.RESULT_OK && data != null ? data.getData() : null;
            if (uri != null) {
                installFont(uri);
            }
            return;
        }
        super.onActivityResultFragment(requestCode, resultCode, data);
    }

    private void installFont(Uri uri) {
        Utilities.globalQueue.postRunnable(() -> {
            String error = null;
            try {
                RetroFont.install(ApplicationLoader.applicationContext, uri);
            } catch (RetroFont.InvalidFontException e) {
                error = getString(e.tooLarge ? R.string.RetroFontTooLarge : R.string.RetroFontInvalid);
            } catch (Exception e) {
                FileLog.e(e);
                error = getString(R.string.RetroFontError);
            }
            final String message = error;
            AndroidUtilities.runOnUIThread(() -> {
                if (message != null) {
                    showFontError(message);
                } else {
                    updateFontRow();
                    if (tooltip != null) {
                        tooltip.showWithAction(0, UndoView.ACTION_NEED_RESTART, null, null);
                    }
                }
            });
        });
    }

    private void showFontError(String message) {
        if (getParentActivity() == null) {
            return;
        }
        AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity(), getResourceProvider());
        builder.setTitle(getString(R.string.RetroFont));
        builder.setMessage(message);
        builder.setPositiveButton(getString(R.string.OK), null);
        showDialog(builder.create());
    }

    /** Puts the URL, key and test rows between the provider row and the info text when UniGif is selected, and removes them otherwise. */
    private void updateGifRows() {
        cellGroup.rows.remove(unigifUrlRow);
        cellGroup.rows.remove(unigifKeyRow);
        cellGroup.rows.remove(unigifTestRow);
        if (UnigifConfig.isSelected()) {
            int index = cellGroup.rows.indexOf(gifProviderRow) + 1;
            for (AbstractConfigCell row : new AbstractConfigCell[]{unigifUrlRow, unigifKeyRow, unigifTestRow}) {
                row.bindCellGroup(cellGroup);
                cellGroup.rows.add(index++, row);
            }
        }
        addRowsToMap(cellGroup);
    }

    private static String maskKey(String key) {
        String value = key == null ? "" : key.trim();
        if (value.isEmpty()) {
            return getString(R.string.None);
        }
        return value.length() > 8 ? value.substring(0, 4) + "********" + value.substring(value.length() - 4) : "********";
    }

    private void testUnigifConnection() {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }
        AlertDialog progress = new AlertDialog(context, AlertDialog.ALERT_TYPE_SPINNER);
        Call[] call = new Call[1];
        progress.setOnCancelListener(dialog -> {
            if (call[0] != null) {
                call[0].cancel();
            }
        });
        progress.show();
        call[0] = UnigifClient.me((me, error) -> {
            try {
                progress.dismiss();
            } catch (Exception ignore) {
            }
            if (getParentActivity() == null) {
                return;
            }
            AlertDialog.Builder builder = new AlertDialog.Builder(getParentActivity(), getResourceProvider());
            builder.setTitle(getString(R.string.UnigifTestConnection));
            builder.setMessage(me != null ? describeKey(me) : describeError(error));
            builder.setPositiveButton(getString(R.string.OK), null);
            showDialog(builder.create());
        });
    }

    private static String describeKey(UnigifModels.Me me) {
        StringBuilder text = new StringBuilder();
        text.append(LocaleController.formatString(R.string.UnigifTestOk, TextUtils.isEmpty(me.name) ? "?" : me.name));
        text.append('\n').append(LocaleController.formatString(R.string.UnigifTestScopes, me.scopes.isEmpty() ? getString(R.string.None) : TextUtils.join(", ", me.scopes)));
        if (!me.hasScope("read")) {
            text.append("\n\n").append(getString(R.string.UnigifTestNoRead));
        }
        if (!me.hasScope("upload")) {
            text.append("\n\n").append(getString(R.string.UnigifTestNoUpload));
        }
        return text.toString();
    }

    private static String describeError(UnigifModels.UnigifError error) {
        String text = UnigifErrors.message(error);
        // The server's own wording is shown here only (plan: "detail" appears in the test result, nowhere else).
        return error == null || error.detail.isEmpty() ? text : text + "\n\n" + error.detail;
    }

    @Override
    public View createView(Context context) {
        View superView = super.createView(context);

        listAdapter = new ListAdapter(context);
        listView.setAdapter(listAdapter);

        setupDefaultListeners();

        // The UI and metadata switches are read once per process start; the classic-settings and classic-input switches are live (input applies to chats opened afterwards).
        cellGroup.callBackSettingsChanged = (key, newValue) -> {
            if (!RetroConfig.classicSettings.getKey().equals(key) && !RetroConfig.classicInput.getKey().equals(key)
                && !RetroConfig.classicChatHeader.getKey().equals(key)
                && !RetroConfig.classicEmojiPanel.getKey().equals(key)
                && !RetroConfig.classicRoundButtons.getKey().equals(key)
                && !RetroConfig.editMessageButton.getKey().equals(key)
                && !RetroConfig.saveMessageButton.getKey().equals(key)
                && !RetroConfig.desktopCopyFormat.getKey().equals(key)
                && !RetroConfig.chatFavorites.getKey().equals(key)
                && !RetroConfig.cleanLinksOnSend.getKey().equals(key)
                && !RetroConfig.cleanLinksOnOpen.getKey().equals(key)
                && !RetroConfig.confirmDestructive.getKey().equals(key)
                && !RetroConfig.scrollLongTitles.getKey().equals(key)
                && !RetroConfig.rememberPollSettings.getKey().equals(key)
                && !RetroConfig.sortAlbumsBySize.getKey().equals(key)
                && !RetroConfig.confirmReactionsNotJoined.getKey().equals(key)
                && !RetroConfig.confirmBanFromLog.getKey().equals(key)
                && !RetroConfig.chatSnooze.getKey().equals(key)
                && !RetroConfig.hideServerBanner.getKey().equals(key)
                && !RetroConfig.animationSpeed.getKey().equals(key)
                && !RetroConfig.messageMenuDelay.getKey().equals(key)
                && !isGifKey(key)) {
                tooltip.showWithAction(0, UndoView.ACTION_NEED_RESTART, null, null);
            }
            if (RetroConfig.animationSpeed.getKey().equals(key)) {
                app.retrogram.RetroAnimations.update();
            }
            if (isGifKey(key)) {
                // Live settings: show or hide the UniGif rows and refresh the cleartext warning in the info text.
                updateGifRows();
                listAdapter.notifyDataSetChanged();
            }
        };

        return superView;
    }

    private static boolean isGifKey(String key) {
        return RetroConfig.gifProvider.getKey().equals(key) || RetroConfig.unigifUrl.getKey().equals(key) || RetroConfig.unigifKey.getKey().equals(key);
    }

    @Override
    protected boolean onItemLongClick(View view, int position, float x, float y) {
        // The default long-press menu copies a settings link that contains the row's value; never do that for the key.
        return position >= 0 && position < cellGroup.rows.size() && cellGroup.rows.get(position) == unigifKeyRow;
    }

    @Override
    protected RecyclerListView.SelectionAdapter getListAdapter() {
        return listAdapter;
    }

    @Override
    protected CellGroup getCellGroup() {
        return cellGroup;
    }

    @Override
    protected String getSettingsPrefix() {
        return "retrogram";
    }

    @Override
    public int getBaseGuid() {
        return 16000;
    }

    @Override
    public int getDrawable() {
        return R.drawable.msg_theme;
    }

    @Override
    public String getTitle() {
        return getString(R.string.Retrogram);
    }

    private class ListAdapter extends BaseListAdapter {
        public ListAdapter(Context context) {
            super(context);
        }

        @Override
        protected void onBindCustomViewHolder(@NonNull RecyclerView.ViewHolder holder, int position) {
            if (cellGroup.rows.get(position) == fontInfoRow) {
                ((TextInfoPrivacyCell) holder.itemView).setText(getString(R.string.RetroFontInfo));
            } else if (cellGroup.rows.get(position) == animationSpeedInfoRow) {
                ((TextInfoPrivacyCell) holder.itemView).setText(getString(R.string.RetroAnimationSpeedInfo));
            } else if (cellGroup.rows.get(position) == cleanLinksInfoRow) {
                ((TextInfoPrivacyCell) holder.itemView).setText(getString(R.string.RetroCleanLinksInfo));
            } else if (cellGroup.rows.get(position) == chatCategoriesInfoRow) {
                ((TextInfoPrivacyCell) holder.itemView).setText(getString(R.string.RetroChatCategoriesInfo));
            } else if (cellGroup.rows.get(position) == messageMenuDelayInfoRow) {
                ((TextInfoPrivacyCell) holder.itemView).setText(getString(R.string.RetroMessageMenuDelayInfo));
            } else if (cellGroup.rows.get(position) == unigifInfoRow) {
                String info = getString(R.string.UnigifInfo);
                if (UnigifConfig.isSelected() && UnigifConfig.isCleartext(UnigifConfig.normalizeUrl(RetroConfig.unigifUrl.String()))) {
                    info = getString(R.string.UnigifHttpWarning) + "\n\n" + info;
                }
                ((TextInfoPrivacyCell) holder.itemView).setText(info);
            }
        }
    }
}
