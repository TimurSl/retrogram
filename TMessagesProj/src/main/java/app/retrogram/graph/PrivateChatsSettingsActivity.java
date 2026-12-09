package app.retrogram.graph;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.ShadowSectionCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

/**
 * Settings → Retrogram → Locked and hidden chats (WP 6.1 / 6.2). Opened only after the code, once one is set
 * ({@link #open(BaseFragment)}), so nothing on this page asks for it again.
 */
public class PrivateChatsSettingsActivity extends BaseFragment {

    private static final int VIEW_HEADER = 0;
    private static final int VIEW_SETTING = 1;
    private static final int VIEW_CHECK = 2;
    private static final int VIEW_INFO = 3;
    private static final int VIEW_SHADOW = 4;

    private RecyclerListView listView;
    private Adapter adapter;

    private int rowCount;
    private int codeHeaderRow, codeRow, biometricRow, relockRow, codeInfoRow;
    private int lockHeaderRow, lockEnabledRow, lockedListRow, lockInfoRow;
    private int hiddenHeaderRow, hiddenEnabledRow, hiddenListRow, hiddenNotifyRow, gestureRow, hiddenInfoRow;

    /** Opens the page, behind the code when one is set. */
    public static void open(BaseFragment from) {
        if (PrivateChats.hasCode()) {
            from.presentFragment(ChatLockGateActivity.verify(LocaleController.getString(R.string.RetroPrivateChats),
                    gate -> gate.presentFragment(new PrivateChatsSettingsActivity(), true)));
        } else {
            from.presentFragment(new PrivateChatsSettingsActivity());
        }
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(LocaleController.getString(R.string.RetroPrivateChats));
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
        listView.setOnItemClickListener(this::onRowClick);
        frame.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        updateRows();
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        updateRows();
    }

    private void updateRows() {
        boolean hasCode = PrivateChats.hasCode();
        rowCount = 0;
        codeHeaderRow = rowCount++;
        codeRow = rowCount++;
        biometricRow = hasCode ? rowCount++ : -1;
        relockRow = hasCode ? rowCount++ : -1;
        codeInfoRow = rowCount++;
        lockHeaderRow = rowCount++;
        lockEnabledRow = rowCount++;
        lockedListRow = PrivateChats.isLockEnabled() ? rowCount++ : -1;
        lockInfoRow = rowCount++;
        hiddenHeaderRow = rowCount++;
        hiddenEnabledRow = rowCount++;
        boolean hidden = PrivateChats.isHiddenEnabled();
        hiddenListRow = hidden ? rowCount++ : -1;
        hiddenNotifyRow = hidden ? rowCount++ : -1;
        gestureRow = hidden ? rowCount++ : -1;
        hiddenInfoRow = rowCount++;
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    private void onRowClick(View view, int position) {
        if (position == codeRow) {
            presentFragment(ChatLockGateActivity.setup(gate -> {
                gate.finishFragment();
                updateRows();
            }));
        } else if (position == biometricRow) {
            boolean on = !PrivateChats.biometricEnabled();
            PrivateChats.setBiometricEnabled(on);
            ((TextCheckCell) view).setChecked(on);
        } else if (position == relockRow) {
            choose(LocaleController.getString(R.string.RetroPrivateRelock), relockNames(), PrivateChats.relockTimeout(), which -> {
                PrivateChats.setRelockTimeout(which);
                updateRows();
            });
        } else if (position == lockEnabledRow) {
            toggleFeature(true, !PrivateChats.isLockEnabled());
        } else if (position == hiddenEnabledRow) {
            toggleFeature(false, !PrivateChats.isHiddenEnabled());
        } else if (position == lockedListRow) {
            presentFragment(new PrivateChatsListActivity(PrivateChatsListActivity.MODE_LOCKED));
        } else if (position == hiddenListRow) {
            presentFragment(new PrivateChatsListActivity(PrivateChatsListActivity.MODE_HIDDEN));
        } else if (position == hiddenNotifyRow) {
            choose(LocaleController.getString(R.string.RetroPrivateHiddenNotifications), hiddenNotifyNames(), PrivateChats.hiddenNotifications(), which -> {
                PrivateChats.setHiddenNotifications(which);
                updateRows();
            });
        } else if (position == gestureRow) {
            boolean on = !PrivateChats.titleGestureEnabled();
            PrivateChats.setTitleGestureEnabled(on);
            ((TextCheckCell) view).setChecked(on);
        }
    }

    private void toggleFeature(boolean lock, boolean enable) {
        Runnable apply = () -> {
            if (lock) {
                PrivateChats.setLockEnabled(enable);
            } else {
                PrivateChats.setHiddenEnabled(enable);
            }
            updateRows();
        };
        if (!enable || PrivateChats.hasCode()) {
            if (enable && !lock) {
                showHiddenWarning(apply);
            } else {
                apply.run();
            }
            return;
        }
        // A feature needs the code: set it first, then switch on.
        presentFragment(ChatLockGateActivity.setup(gate -> {
            gate.finishFragment();
            if (lock) {
                apply.run();
            } else {
                showHiddenWarning(apply);
            }
        }));
    }

    private void showHiddenWarning(Runnable apply) {
        if (getParentActivity() == null) {
            apply.run();
            return;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity(), getResourceProvider());
        b.setTitle(LocaleController.getString(R.string.RetroPrivateHiddenChats));
        b.setMessage(LocaleController.getString(R.string.RetroPrivateHiddenWarning));
        b.setPositiveButton(LocaleController.getString(R.string.OK), (d, w) -> apply.run());
        b.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(b.create());
    }

    private interface IntCallback {
        void run(int value);
    }

    private void choose(String title, String[] names, int current, IntCallback onChosen) {
        if (getParentActivity() == null) {
            return;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity(), getResourceProvider());
        b.setTitle(title);
        CharSequence[] items = new CharSequence[names.length];
        for (int i = 0; i < names.length; i++) {
            items[i] = (i == current ? "✓ " : "") + names[i];
        }
        b.setItems(items, (d, which) -> onChosen.run(which));
        b.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(b.create());
    }

    private static String[] relockNames() {
        return new String[]{
                LocaleController.getString(R.string.RetroPrivateRelockNow),
                LocaleController.getString(R.string.RetroPrivateRelock1Min),
                LocaleController.getString(R.string.RetroPrivateRelock5Min),
                LocaleController.getString(R.string.RetroPrivateRelock1Hour),
        };
    }

    private static String[] hiddenNotifyNames() {
        return new String[]{
                LocaleController.getString(R.string.RetroPrivateHiddenNotifyOff),
                LocaleController.getString(R.string.RetroPrivateHiddenNotifyAnonymous),
        };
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
            if (position == codeHeaderRow || position == lockHeaderRow || position == hiddenHeaderRow) {
                return VIEW_HEADER;
            } else if (position == biometricRow || position == lockEnabledRow || position == hiddenEnabledRow || position == gestureRow) {
                return VIEW_CHECK;
            } else if (position == codeInfoRow || position == lockInfoRow || position == hiddenInfoRow) {
                return VIEW_INFO;
            }
            return VIEW_SETTING;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            int type = holder.getItemViewType();
            return type == VIEW_SETTING || type == VIEW_CHECK;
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
                case VIEW_SHADOW:
                    view = new ShadowSectionCell(context);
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
                case VIEW_HEADER: {
                    HeaderCell cell = (HeaderCell) holder.itemView;
                    if (position == codeHeaderRow) {
                        cell.setText(LocaleController.getString(R.string.RetroPrivateCode));
                    } else if (position == lockHeaderRow) {
                        cell.setText(LocaleController.getString(R.string.RetroPrivateLockedChats));
                    } else {
                        cell.setText(LocaleController.getString(R.string.RetroPrivateHiddenChats));
                    }
                    break;
                }
                case VIEW_CHECK: {
                    TextCheckCell cell = (TextCheckCell) holder.itemView;
                    if (position == biometricRow) {
                        cell.setTextAndCheck(LocaleController.getString(R.string.RetroPrivateUseFingerprint), PrivateChats.biometricEnabled(), true);
                    } else if (position == lockEnabledRow) {
                        cell.setTextAndCheck(LocaleController.getString(R.string.RetroPrivateLockEnabled), PrivateChats.isLockEnabled(), lockedListRow != -1);
                    } else if (position == hiddenEnabledRow) {
                        cell.setTextAndCheck(LocaleController.getString(R.string.RetroPrivateHiddenEnabled), PrivateChats.isHiddenEnabled(), hiddenListRow != -1);
                    } else if (position == gestureRow) {
                        cell.setTextAndCheck(LocaleController.getString(R.string.RetroPrivateTitleGesture), PrivateChats.titleGestureEnabled(), false);
                    }
                    break;
                }
                case VIEW_INFO: {
                    TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                    if (position == codeInfoRow) {
                        cell.setText(LocaleController.getString(R.string.RetroPrivateCodeInfo));
                    } else if (position == lockInfoRow) {
                        cell.setText(LocaleController.getString(R.string.RetroPrivateLockInfo));
                    } else {
                        cell.setText(LocaleController.getString(R.string.RetroPrivateHiddenInfo));
                    }
                    cell.setBackground(Theme.getThemedDrawableByKey(context, position == hiddenInfoRow ? R.drawable.greydivider_bottom : R.drawable.greydivider, Theme.key_windowBackgroundGrayShadow));
                    break;
                }
                case VIEW_SETTING: {
                    TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                    if (position == codeRow) {
                        boolean has = PrivateChats.hasCode();
                        String value = !has ? LocaleController.getString(R.string.RetroPrivateCodeNotSet)
                                : LocaleController.getString(PrivateChats.codeType() == PrivateChatsCode.TYPE_PIN ? R.string.RetroPrivatePin : R.string.RetroPrivatePassword);
                        cell.setTextAndValue(LocaleController.getString(has ? R.string.RetroPrivateChangeCode : R.string.RetroPrivateSetCode), value, biometricRow != -1);
                    } else if (position == relockRow) {
                        cell.setTextAndValue(LocaleController.getString(R.string.RetroPrivateRelock), relockNames()[PrivateChats.relockTimeout()], false);
                    } else if (position == lockedListRow) {
                        cell.setTextAndValue(LocaleController.getString(R.string.RetroPrivateLockedChats), String.valueOf(PrivateChats.lockedIds(currentAccount).size()), false);
                    } else if (position == hiddenListRow) {
                        cell.setTextAndValue(LocaleController.getString(R.string.RetroPrivateHiddenChats), String.valueOf(PrivateChats.hiddenIds(currentAccount).size()), true);
                    } else if (position == hiddenNotifyRow) {
                        cell.setTextAndValue(LocaleController.getString(R.string.RetroPrivateHiddenNotifications), hiddenNotifyNames()[Math.min(1, Math.max(0, PrivateChats.hiddenNotifications()))], true);
                    }
                    break;
                }
            }
        }
    }
}
