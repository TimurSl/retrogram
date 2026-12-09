package app.retrogram.graph;

import android.content.Context;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Cells.UserCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.ProfileActivity;

import java.util.ArrayList;
import java.util.List;

/**
 * Contact watch (WP 6.6): with {@code userId} 0 the settings and the whole change log; with a user id only that person's
 * log, from the watched list or the chat menu.
 */
public class ContactWatchActivity extends BaseFragment {

    private static final int VIEW_HEADER = 0;
    private static final int VIEW_CHECK = 1;
    private static final int VIEW_INFO = 2;
    private static final int VIEW_SETTING = 3;
    private static final int VIEW_ENTRY = 4;

    private static final int MENU_CLEAR = 1;
    private static final int MAX_SHOWN = 500;

    private final long userId;
    private RecyclerListView listView;
    private Adapter adapter;
    private List<ContactWatchLog.Entry> entries = new ArrayList<>();
    private final Runnable onChanged = () -> AndroidUtilities.runOnUIThread(this::updateRows);

    private int rowCount;
    private int enabledRow, enabledInfoRow;
    private int watchedRow, notifyProfileRow, notifyOnlineRow, settingsInfoRow;
    private int logHeaderRow, logStartRow, logEndRow, logInfoRow;

    public ContactWatchActivity(long userId) {
        this.userId = userId;
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        if (userId != 0) {
            TLRPC.User user = getMessagesController().getUser(userId);
            actionBar.setTitle(user != null ? UserObject.getUserName(user) : LocaleController.getString(R.string.RetroWatch));
            actionBar.setSubtitle(LocaleController.getString(R.string.RetroWatchLog));
        } else {
            actionBar.setTitle(LocaleController.getString(R.string.RetroWatch));
        }
        actionBar.createMenu().addItem(MENU_CLEAR, R.drawable.msg_delete);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_CLEAR) {
                    confirmClear();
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
        listView.setOnItemClickListener(this::onRowClick);
        frame.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        updateRows();
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        ContactWatch.addListener(onChanged);
        updateRows();
    }

    @Override
    public void onPause() {
        super.onPause();
        ContactWatch.removeListener(onChanged);
    }

    private void updateRows() {
        boolean on = ContactWatch.isEnabled();
        entries = on || userId != 0 ? ContactWatch.entries(currentAccount, userId) : new ArrayList<>();
        if (entries.size() > MAX_SHOWN) {
            entries = new ArrayList<>(entries.subList(0, MAX_SHOWN));
        }
        rowCount = 0;
        enabledRow = enabledInfoRow = watchedRow = notifyProfileRow = notifyOnlineRow = settingsInfoRow = -1;
        if (userId == 0) {
            enabledRow = rowCount++;
            enabledInfoRow = rowCount++;
            if (on) {
                watchedRow = rowCount++;
                notifyProfileRow = rowCount++;
                notifyOnlineRow = rowCount++;
                settingsInfoRow = rowCount++;
            }
        }
        if (on || userId != 0) {
            logHeaderRow = rowCount++;
            logStartRow = rowCount;
            rowCount += entries.size();
            logEndRow = rowCount;
            logInfoRow = rowCount++;
        } else {
            logHeaderRow = logInfoRow = -1;
            logStartRow = logEndRow = -1;
        }
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    private void onRowClick(View view, int position) {
        if (position == enabledRow) {
            ContactWatch.setEnabled(!ContactWatch.isEnabled());
            updateRows();
        } else if (position == watchedRow) {
            presentFragment(new ContactWatchListActivity());
        } else if (position == notifyProfileRow) {
            boolean v = !ContactWatch.notifyProfile();
            ContactWatch.setNotifyProfile(v);
            ((TextCheckCell) view).setChecked(v);
        } else if (position == notifyOnlineRow) {
            boolean v = !ContactWatch.notifyOnline();
            ContactWatch.setNotifyOnline(v);
            ((TextCheckCell) view).setChecked(v);
        } else if (position >= logStartRow && position < logEndRow) {
            ContactWatchLog.Entry e = entries.get(position - logStartRow);
            Bundle args = new Bundle();
            args.putLong("user_id", e.userId);
            presentFragment(new ProfileActivity(args));
        }
    }

    private void confirmClear() {
        if (getParentActivity() == null) {
            return;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity(), getResourceProvider());
        b.setTitle(LocaleController.getString(R.string.RetroWatchClear));
        b.setMessage(LocaleController.getString(userId == 0 ? R.string.RetroWatchClearAll : R.string.RetroWatchClearOne));
        b.setPositiveButton(LocaleController.getString(R.string.Delete), (d, w) -> {
            ContactWatch.clearLog(currentAccount, userId);
            updateRows();
        });
        b.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(b.create());
    }

    static String when(long timeMs) {
        return LocaleController.formatDateAudio(timeMs / 1000, true);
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
            if (position == logHeaderRow) {
                return VIEW_HEADER;
            } else if (position == enabledRow || position == notifyProfileRow || position == notifyOnlineRow) {
                return VIEW_CHECK;
            } else if (position == enabledInfoRow || position == settingsInfoRow || position == logInfoRow) {
                return VIEW_INFO;
            } else if (position >= logStartRow && position < logEndRow) {
                return VIEW_ENTRY;
            }
            return VIEW_SETTING;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            int t = holder.getItemViewType();
            return t == VIEW_CHECK || t == VIEW_SETTING || t == VIEW_ENTRY;
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view;
            switch (viewType) {
                case VIEW_HEADER:
                    view = new HeaderCell(context);
                    view.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                    break;
                case VIEW_CHECK:
                    view = new TextCheckCell(context);
                    view.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                    break;
                case VIEW_INFO:
                    view = new TextInfoPrivacyCell(context);
                    break;
                case VIEW_ENTRY:
                    view = new UserCell(context, 6, 0, false);
                    view.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                    break;
                default:
                    view = new TextSettingsCell(context);
                    view.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                    break;
            }
            view.setLayoutParams(new RecyclerView.LayoutParams(RecyclerView.LayoutParams.MATCH_PARENT, RecyclerView.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            switch (holder.getItemViewType()) {
                case VIEW_HEADER:
                    ((HeaderCell) holder.itemView).setText(LocaleController.getString(R.string.RetroWatchLog));
                    break;
                case VIEW_CHECK: {
                    TextCheckCell cell = (TextCheckCell) holder.itemView;
                    if (position == enabledRow) {
                        cell.setTextAndCheck(LocaleController.getString(R.string.RetroWatch), ContactWatch.isEnabled(), false);
                    } else if (position == notifyProfileRow) {
                        cell.setTextAndCheck(LocaleController.getString(R.string.RetroWatchNotifyProfile), ContactWatch.notifyProfile(), true);
                    } else {
                        cell.setTextAndCheck(LocaleController.getString(R.string.RetroWatchNotifyOnline), ContactWatch.notifyOnline(), false);
                    }
                    break;
                }
                case VIEW_SETTING: {
                    TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                    cell.setTextAndValue(LocaleController.getString(R.string.RetroWatchPeople), String.valueOf(ContactWatch.watchedIds(currentAccount).size()), true);
                    break;
                }
                case VIEW_ENTRY: {
                    UserCell cell = (UserCell) holder.itemView;
                    ContactWatchLog.Entry e = entries.get(position - logStartRow);
                    TLRPC.User user = getMessagesController().getUser(e.userId);
                    String status = ContactWatch.describe(e) + " · " + when(e.timeMs);
                    String name = user != null ? UserObject.getUserName(user) : String.valueOf(e.userId);
                    cell.setData(user, name, status, 0, position != logEndRow - 1);
                    break;
                }
                case VIEW_INFO: {
                    TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                    if (position == enabledInfoRow) {
                        cell.setText(LocaleController.getString(R.string.RetroWatchInfo));
                    } else if (position == settingsInfoRow) {
                        cell.setText(LocaleController.getString(R.string.RetroWatchNotifyInfo));
                    } else {
                        cell.setText(LocaleController.getString(entries.isEmpty() ? R.string.RetroWatchEmpty : R.string.RetroWatchLogInfo));
                    }
                    boolean last = position == rowCount - 1;
                    cell.setBackground(Theme.getThemedDrawableByKey(context, last ? R.drawable.greydivider_bottom : R.drawable.greydivider, Theme.key_windowBackgroundGrayShadow));
                    break;
                }
            }
        }
    }
}
