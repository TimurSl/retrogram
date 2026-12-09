package app.retrogram.graph;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.DialogObject;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.DialogCell;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.DialogsActivity;

import java.util.ArrayList;
import java.util.List;

/**
 * The hidden chats ({@link #MODE_HIDDEN}, opened only after the code) or the locked chats ({@link #MODE_LOCKED}), shown with
 * the normal chat list cells (WP 6.1 / 6.2). Tap opens the chat; long-press offers unhide / remove lock / lock / hide;
 * "Add chats" picks more from the normal chat list.
 */
public class PrivateChatsListActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    public static final int MODE_HIDDEN = 0;
    public static final int MODE_LOCKED = 1;

    private static final int VIEW_ADD = 0;
    private static final int VIEW_DIALOG = 1;
    private static final int VIEW_INFO = 2;

    private final int mode;
    private RecyclerListView listView;
    private Adapter adapter;
    private final ArrayList<TLRPC.Dialog> dialogs = new ArrayList<>();
    private int missing;

    public PrivateChatsListActivity(int mode) {
        this.mode = mode;
    }

    @Override
    public boolean onFragmentCreate() {
        getNotificationCenter().addObserver(this, NotificationCenter.dialogsNeedReload);
        getNotificationCenter().addObserver(this, NotificationCenter.updateInterfaces);
        getNotificationCenter().addObserver(this, NotificationCenter.didReceiveNewMessages);
        loadDialogs();
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        getNotificationCenter().removeObserver(this, NotificationCenter.dialogsNeedReload);
        getNotificationCenter().removeObserver(this, NotificationCenter.updateInterfaces);
        getNotificationCenter().removeObserver(this, NotificationCenter.didReceiveNewMessages);
        super.onFragmentDestroy();
    }

    private DialogIdSet ids() {
        return mode == MODE_HIDDEN ? PrivateChats.hiddenIds(currentAccount) : PrivateChats.lockedIds(currentAccount);
    }

    private void loadDialogs() {
        dialogs.clear();
        missing = 0;
        MessagesController mc = getMessagesController();
        DialogIdSet set = ids();
        for (int i = 0; i < set.size(); i++) {
            long id = set.get(i);
            TLRPC.Dialog d = mc.dialogs_dict.get(id);
            if (d == null && isKnownPeer(mc, id)) {
                // Loaded peer whose dialog is not in memory (old chat): a bare dialog still draws name and photo.
                d = new TLRPC.TL_dialog();
                d.id = id;
            }
            if (d != null) {
                dialogs.add(d);
            } else {
                missing++;
            }
        }
        mc.sortDialogsList(dialogs);
    }

    private static boolean isKnownPeer(MessagesController mc, long id) {
        if (DialogObject.isEncryptedDialog(id)) {
            return mc.getEncryptedChat(DialogObject.getEncryptedChatId(id)) != null;
        }
        return mc.getUserOrChat(id) != null;
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(LocaleController.getString(mode == MODE_HIDDEN ? R.string.RetroPrivateHiddenChats : R.string.RetroPrivateLockedChats));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                }
            }
        });

        FrameLayout frame = new FrameLayout(context);
        frame.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        fragmentView = frame;

        listView = new RecyclerListView(context);
        listView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        listView.setVerticalScrollBarEnabled(false);
        adapter = new Adapter(context);
        listView.setAdapter(adapter);
        listView.setOnItemClickListener((view, position) -> {
            if (position == 0) {
                pickChats();
            } else if (view instanceof DialogCell) {
                PrivateChatsUi.openChat(this, ((DialogCell) view).getDialogId());
            }
        });
        listView.setOnItemLongClickListener((view, position) -> {
            if (view instanceof DialogCell) {
                showOptions(((DialogCell) view).getDialogId());
                return true;
            }
            return false;
        });
        frame.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        reload();
    }

    private void reload() {
        loadDialogs();
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (account != currentAccount || listView == null) {
            return;
        }
        if (id == NotificationCenter.dialogsNeedReload || id == NotificationCenter.didReceiveNewMessages) {
            reload();
        } else if (id == NotificationCenter.updateInterfaces) {
            int mask = args.length > 0 && args[0] instanceof Integer ? (Integer) args[0] : 0;
            for (int i = 0; i < listView.getChildCount(); i++) {
                View child = listView.getChildAt(i);
                if (child instanceof DialogCell) {
                    ((DialogCell) child).update(mask);
                }
            }
        }
    }

    private void pickChats() {
        Bundle args = new Bundle();
        args.putBoolean("onlySelect", true);
        args.putInt("dialogsType", DialogsActivity.DIALOGS_TYPE_DEFAULT);
        args.putBoolean("checkCanWrite", false);
        args.putBoolean("allowSwitchAccount", false);
        args.putBoolean("allowGlobalSearch", false);
        DialogsActivity picker = new DialogsActivity(args);
        picker.setDelegate((fragment, dids, message, param, notify, scheduleDate, scheduleRepeatPeriod, topicsFragment) -> {
            for (MessagesStorage.TopicKey key : dids) {
                if (key.dialogId == 0 || key.dialogId == getUserConfig().getClientUserId() && mode == MODE_HIDDEN) {
                    continue;
                }
                if (mode == MODE_HIDDEN) {
                    PrivateChats.setHidden(currentAccount, key.dialogId, true);
                } else {
                    PrivateChats.setLocked(currentAccount, key.dialogId, true);
                }
            }
            fragment.finishFragment();
            reload();
            return true;
        });
        presentFragment(picker);
    }

    private void showOptions(long dialogId) {
        Context context = getParentActivity();
        if (context == null) {
            return;
        }
        List<CharSequence> items = new ArrayList<>();
        List<Integer> icons = new ArrayList<>();
        List<Runnable> actions = new ArrayList<>();
        boolean hidden = PrivateChats.hiddenIds(currentAccount).contains(dialogId);
        boolean locked = PrivateChats.lockedIds(currentAccount).contains(dialogId);
        if (mode == MODE_HIDDEN || hidden) {
            items.add(LocaleController.getString(R.string.RetroPrivateUnhideChat));
            icons.add(R.drawable.msg_archive_show);
            actions.add(() -> {
                PrivateChats.setHidden(currentAccount, dialogId, false);
                reload();
            });
        } else if (PrivateChats.isHiddenEnabled()) {
            items.add(LocaleController.getString(R.string.RetroPrivateHideChat));
            icons.add(R.drawable.msg_archive_hide);
            actions.add(() -> PrivateChats.setHidden(currentAccount, dialogId, true));
        }
        if (locked) {
            items.add(LocaleController.getString(R.string.RetroPrivateUnlockChat));
            icons.add(R.drawable.msg_unarchive);
            actions.add(() -> {
                PrivateChats.setLocked(currentAccount, dialogId, false);
                reload();
            });
        } else if (PrivateChats.isLockEnabled() || mode == MODE_LOCKED) {
            items.add(LocaleController.getString(R.string.RetroPrivateLockChat));
            icons.add(R.drawable.msg_secret);
            actions.add(() -> PrivateChats.setLocked(currentAccount, dialogId, true));
        }
        int[] iconArray = new int[icons.size()];
        for (int i = 0; i < iconArray.length; i++) {
            iconArray[i] = icons.get(i);
        }
        AlertDialog.Builder b = new AlertDialog.Builder(context, getResourceProvider());
        b.setTitle(DialogObject.getName(currentAccount, peerOf(dialogId)));
        b.setItems(items.toArray(new CharSequence[0]), iconArray, (d, which) -> actions.get(which).run());
        b.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(b.create());
    }

    private long peerOf(long dialogId) {
        if (DialogObject.isEncryptedDialog(dialogId)) {
            TLRPC.EncryptedChat chat = getMessagesController().getEncryptedChat(DialogObject.getEncryptedChatId(dialogId));
            return chat != null ? chat.user_id : 0;
        }
        return dialogId;
    }

    private class Adapter extends RecyclerListView.SelectionAdapter {

        private final Context context;

        Adapter(Context context) {
            this.context = context;
        }

        @Override
        public int getItemCount() {
            return 1 + dialogs.size() + 1;
        }

        @Override
        public int getItemViewType(int position) {
            if (position == 0) {
                return VIEW_ADD;
            }
            return position <= dialogs.size() ? VIEW_DIALOG : VIEW_INFO;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return holder.getItemViewType() != VIEW_INFO;
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view;
            if (viewType == VIEW_ADD) {
                TextCell cell = new TextCell(context);
                cell.setColors(Theme.key_windowBackgroundWhiteBlueIcon, Theme.key_windowBackgroundWhiteBlueButton);
                cell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                view = cell;
            } else if (viewType == VIEW_DIALOG) {
                DialogCell cell = new DialogCell(null, context, false, false, currentAccount, getResourceProvider());
                cell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                view = cell;
            } else {
                view = new TextInfoPrivacyCell(context);
            }
            view.setLayoutParams(new RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            int type = holder.getItemViewType();
            if (type == VIEW_ADD) {
                ((TextCell) holder.itemView).setTextAndIcon(LocaleController.getString(R.string.RetroPrivateAddChats), R.drawable.msg_add, !dialogs.isEmpty());
            } else if (type == VIEW_DIALOG) {
                DialogCell cell = (DialogCell) holder.itemView;
                cell.useSeparator = position < dialogs.size();
                cell.setDialog(dialogs.get(position - 1), DialogsActivity.DIALOGS_TYPE_DEFAULT, 0);
            } else {
                TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                String text = LocaleController.getString(mode == MODE_HIDDEN ? R.string.RetroPrivateHiddenListInfo : R.string.RetroPrivateLockedListInfo);
                if (missing > 0) {
                    text = text + "\n\n" + LocaleController.formatString(R.string.RetroPrivateNotLoaded, missing);
                }
                cell.setText(text);
                cell.setBackground(Theme.getThemedDrawableByKey(context, R.drawable.greydivider_bottom, Theme.key_windowBackgroundGrayShadow));
            }
        }
    }
}
