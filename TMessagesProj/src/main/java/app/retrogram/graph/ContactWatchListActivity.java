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
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.UserCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.DialogsActivity;

/** The people whose changes are logged (WP 6.6). Tap: their log; long-press: stop watching. */
public class ContactWatchListActivity extends BaseFragment {

    private static final int VIEW_ADD = 0;
    private static final int VIEW_USER = 1;
    private static final int VIEW_INFO = 2;

    private RecyclerListView listView;
    private Adapter adapter;
    private long[] ids = new long[0];

    private int rowCount, addRow, usersStartRow, usersEndRow, infoRow;

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(LocaleController.getString(R.string.RetroWatchPeople));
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
            if (position == addRow) {
                pickPeople();
            } else if (position >= usersStartRow && position < usersEndRow) {
                presentFragment(new ContactWatchActivity(ids[position - usersStartRow]));
            }
        });
        listView.setOnItemLongClickListener((view, position) -> {
            if (position >= usersStartRow && position < usersEndRow) {
                confirmStop(ids[position - usersStartRow]);
                return true;
            }
            return false;
        });
        frame.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        reload();
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        reload();
    }

    private void reload() {
        ids = ContactWatch.watchedIds(currentAccount).toArray();
        rowCount = 0;
        addRow = rowCount++;
        usersStartRow = rowCount;
        rowCount += ids.length;
        usersEndRow = rowCount;
        infoRow = rowCount++;
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    private void pickPeople() {
        Bundle args = new Bundle();
        args.putBoolean("onlySelect", true);
        args.putInt("dialogsType", DialogsActivity.DIALOGS_TYPE_USERS_ONLY);
        args.putBoolean("checkCanWrite", false);
        args.putBoolean("allowSwitchAccount", false);
        args.putBoolean("allowGlobalSearch", false);
        DialogsActivity picker = new DialogsActivity(args);
        picker.setDelegate((fragment, dids, message, param, notify, scheduleDate, scheduleRepeatPeriod, topicsFragment) -> {
            long self = getUserConfig().getClientUserId();
            for (MessagesStorage.TopicKey key : dids) {
                long id = key.dialogId;
                if (!DialogObject.isUserDialog(id) || id == self) {
                    continue;
                }
                TLRPC.User user = getMessagesController().getUser(id);
                if (user == null || user.bot || UserObject.isService(id)) {
                    continue;
                }
                ContactWatch.setWatched(currentAccount, id, true);
            }
            fragment.finishFragment();
            reload();
            return true;
        });
        presentFragment(picker);
    }

    private void confirmStop(long userId) {
        if (getParentActivity() == null) {
            return;
        }
        TLRPC.User user = getMessagesController().getUser(userId);
        AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity(), getResourceProvider());
        b.setTitle(user != null ? UserObject.getUserName(user) : LocaleController.getString(R.string.RetroWatch));
        b.setMessage(LocaleController.getString(R.string.RetroWatchStopConfirm));
        b.setPositiveButton(LocaleController.getString(R.string.RetroWatchStop), (d, w) -> {
            ContactWatch.setWatched(currentAccount, userId, false);
            reload();
        });
        b.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(b.create());
    }

    private class Adapter extends RecyclerListView.SelectionAdapter {

        private final Context context;

        Adapter(Context context) {
            this.context = context;
        }

        @Override
        public int getItemCount() {
            return rowCount;
        }

        @Override
        public int getItemViewType(int position) {
            if (position == addRow) {
                return VIEW_ADD;
            } else if (position == infoRow) {
                return VIEW_INFO;
            }
            return VIEW_USER;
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
                view = cell;
                view.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
            } else if (viewType == VIEW_USER) {
                view = new UserCell(context, 6, 0, false);
                view.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
            } else {
                view = new TextInfoPrivacyCell(context);
            }
            view.setLayoutParams(new RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            switch (holder.getItemViewType()) {
                case VIEW_ADD:
                    ((TextCell) holder.itemView).setTextAndIcon(LocaleController.getString(R.string.RetroWatchAdd), R.drawable.msg_add, ids.length > 0);
                    break;
                case VIEW_USER: {
                    long id = ids[position - usersStartRow];
                    TLRPC.User user = getMessagesController().getUser(id);
                    int count = ContactWatch.entries(currentAccount, id).size();
                    String status = LocaleController.formatString(R.string.RetroWatchEntries, count);
                    ((UserCell) holder.itemView).setData(user, user != null ? UserObject.getUserName(user) : String.valueOf(id), status, 0, position != usersEndRow - 1);
                    break;
                }
                case VIEW_INFO: {
                    TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                    cell.setText(LocaleController.getString(R.string.RetroWatchPeopleInfo));
                    cell.setBackground(Theme.getThemedDrawableByKey(context, R.drawable.greydivider_bottom, Theme.key_windowBackgroundGrayShadow));
                    break;
                }
            }
        }
    }
}
