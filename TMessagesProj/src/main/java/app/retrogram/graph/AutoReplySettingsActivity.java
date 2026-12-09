package app.retrogram.graph;

import android.content.Context;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Business.AwayMessagesActivity;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;
import java.util.List;

/** Settings → Retrogram → Auto-reply (WP 6.3): the switch, when to answer, and the rule list. */
public class AutoReplySettingsActivity extends BaseFragment {

    private static final int VIEW_HEADER = 0;
    private static final int VIEW_SETTING = 1;
    private static final int VIEW_CHECK = 2;
    private static final int VIEW_INFO = 3;
    private static final int VIEW_ADD = 4;
    private static final int VIEW_RULE = 5;

    private RecyclerListView listView;
    private Adapter adapter;
    private List<AutoReplyRule> rules = new ArrayList<>();

    private int rowCount;
    private int enabledRow, enabledInfoRow;
    private int whenHeaderRow, onlyAwayRow, skipMutedRow, resetRow, statsRow;
    private int rulesHeaderRow, rulesStartRow, rulesEndRow, addRuleRow, rulesInfoRow;
    private int businessRow, businessInfoRow;

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(LocaleController.getString(R.string.RetroAutoReply));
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
        listView.setOnItemClickListener((RecyclerListView.OnItemClickListenerExtended) this::onRowClick);
        listView.setOnItemLongClickListener((view, position) -> onRowLongClick(position));
        frame.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        updateRows();
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        updateRows();
    }

    private boolean showBusiness() {
        return getUserConfig().isPremium();
    }

    private void updateRows() {
        rules = AutoReply.rules();
        boolean on = AutoReply.isEnabled();
        rowCount = 0;
        enabledRow = rowCount++;
        enabledInfoRow = rowCount++;
        if (on) {
            whenHeaderRow = rowCount++;
            onlyAwayRow = rowCount++;
            skipMutedRow = rowCount++;
            resetRow = rowCount++;
            statsRow = rowCount++;
            rulesHeaderRow = rowCount++;
            rulesStartRow = rowCount;
            rowCount += rules.size();
            rulesEndRow = rowCount;
            addRuleRow = rowCount++;
            rulesInfoRow = rowCount++;
        } else {
            whenHeaderRow = onlyAwayRow = skipMutedRow = resetRow = statsRow = -1;
            rulesHeaderRow = addRuleRow = rulesInfoRow = -1;
            rulesStartRow = rulesEndRow = -1;
        }
        if (showBusiness()) {
            businessRow = rowCount++;
            businessInfoRow = rowCount++;
        } else {
            businessRow = businessInfoRow = -1;
        }
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    private boolean isRuleRow(int position) {
        return position >= rulesStartRow && position < rulesEndRow;
    }

    private void onRowClick(View view, int position, float x, float y) {
        if (position == enabledRow) {
            boolean enable = !AutoReply.isEnabled();
            if (!enable) {
                AutoReply.setEnabled(false);
                updateRows();
            } else {
                showWarning(() -> {
                    AutoReply.setEnabled(true);
                    updateRows();
                });
            }
        } else if (position == onlyAwayRow) {
            boolean on = !AutoReply.onlyWhenAway();
            AutoReply.setOnlyWhenAway(on);
            ((TextCheckCell) view).setChecked(on);
        } else if (position == skipMutedRow) {
            boolean on = !AutoReply.skipMuted();
            AutoReply.setSkipMuted(on);
            ((TextCheckCell) view).setChecked(on);
        } else if (position == resetRow) {
            AutoReply.resetCooldowns(currentAccount);
            BulletinFactory.of(this).createSimpleBulletin(R.raw.done, LocaleController.getString(R.string.RetroAutoReplyResetDone)).show();
            updateRows();
        } else if (position == addRuleRow) {
            presentFragment(new AutoReplyRuleActivity(0));
        } else if (position == businessRow) {
            presentFragment(new AwayMessagesActivity());
        } else if (isRuleRow(position)) {
            AutoReplyRule rule = rules.get(position - rulesStartRow);
            boolean onSwitch = LocaleController.isRTL ? x < AndroidUtilities.dp(76) : x > view.getMeasuredWidth() - AndroidUtilities.dp(76);
            if (onSwitch) {
                AutoReply.setRuleEnabled(rule.id, !rule.enabled);
                rule.enabled = !rule.enabled;
                ((TextCheckCell) view).setChecked(rule.enabled);
            } else {
                presentFragment(new AutoReplyRuleActivity(rule.id));
            }
        }
    }

    private boolean onRowLongClick(int position) {
        if (!isRuleRow(position) || getParentActivity() == null) {
            return false;
        }
        int index = position - rulesStartRow;
        AutoReplyRule rule = rules.get(index);
        ArrayList<CharSequence> items = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        items.add(LocaleController.getString(rule.enabled ? R.string.RetroAutoReplyTurnOff : R.string.RetroAutoReplyTurnOn));
        actions.add(() -> {
            AutoReply.setRuleEnabled(rule.id, !rule.enabled);
            updateRows();
        });
        if (index > 0) {
            items.add(LocaleController.getString(R.string.RetroAutoReplyMoveUp));
            actions.add(() -> {
                AutoReply.moveRuleUp(rule.id);
                updateRows();
            });
        }
        items.add(LocaleController.getString(R.string.RetroAutoReplyDelete));
        actions.add(() -> confirmDelete(this, rule.id, this::updateRows));
        AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity(), getResourceProvider());
        b.setTitle(AutoReplyUi.rulePreview(rule));
        b.setItems(items.toArray(new CharSequence[0]), (d, which) -> actions.get(which).run());
        showDialog(b.create());
        return true;
    }

    static void confirmDelete(BaseFragment fragment, long ruleId, Runnable after) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
        b.setTitle(LocaleController.getString(R.string.RetroAutoReplyDelete));
        b.setMessage(LocaleController.getString(R.string.RetroAutoReplyDeleteConfirm));
        b.setPositiveButton(LocaleController.getString(R.string.Delete), (d, w) -> {
            AutoReply.deleteRule(ruleId);
            after.run();
        });
        b.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        AlertDialog dialog = b.create();
        fragment.showDialog(dialog);
        View button = dialog.getButton(android.content.DialogInterface.BUTTON_POSITIVE);
        if (button instanceof android.widget.TextView) {
            ((android.widget.TextView) button).setTextColor(Theme.getColor(Theme.key_text_RedBold));
        }
    }

    private void showWarning(Runnable apply) {
        if (getParentActivity() == null) {
            return;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity(), getResourceProvider());
        b.setTitle(LocaleController.getString(R.string.RetroAutoReply));
        b.setMessage(LocaleController.getString(R.string.RetroAutoReplyWarning));
        b.setPositiveButton(LocaleController.getString(R.string.OK), (d, w) -> apply.run());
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
            if (position == whenHeaderRow || position == rulesHeaderRow) {
                return VIEW_HEADER;
            } else if (position == enabledRow || position == onlyAwayRow || position == skipMutedRow) {
                return VIEW_CHECK;
            } else if (position == enabledInfoRow || position == statsRow || position == rulesInfoRow || position == businessInfoRow) {
                return VIEW_INFO;
            } else if (position == addRuleRow) {
                return VIEW_ADD;
            } else if (isRuleRow(position)) {
                return VIEW_RULE;
            }
            return VIEW_SETTING;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return holder.getItemViewType() != VIEW_HEADER && holder.getItemViewType() != VIEW_INFO;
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
                case VIEW_RULE:
                    view = new TextCheckCell(context);
                    view.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                    break;
                case VIEW_INFO:
                    view = new TextInfoPrivacyCell(context);
                    break;
                case VIEW_ADD: {
                    TextCell cell = new TextCell(context);
                    cell.setColors(Theme.key_windowBackgroundWhiteBlueIcon, Theme.key_windowBackgroundWhiteBlueButton);
                    view = cell;
                    view.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                    break;
                }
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
                    cell.setText(LocaleController.getString(position == whenHeaderRow ? R.string.RetroAutoReplyWhen : R.string.RetroAutoReplyRules));
                    break;
                }
                case VIEW_CHECK: {
                    TextCheckCell cell = (TextCheckCell) holder.itemView;
                    if (position == enabledRow) {
                        cell.setTextAndCheck(LocaleController.getString(R.string.RetroAutoReply), AutoReply.isEnabled(), false);
                    } else if (position == onlyAwayRow) {
                        cell.setTextAndCheck(LocaleController.getString(R.string.RetroAutoReplyOnlyAway), AutoReply.onlyWhenAway(), true);
                    } else if (position == skipMutedRow) {
                        cell.setTextAndCheck(LocaleController.getString(R.string.RetroAutoReplySkipMuted), AutoReply.skipMuted(), true);
                    }
                    break;
                }
                case VIEW_RULE: {
                    TextCheckCell cell = (TextCheckCell) holder.itemView;
                    AutoReplyRule rule = rules.get(position - rulesStartRow);
                    cell.setTextAndValueAndCheck(AutoReplyUi.rulePreview(rule), AutoReplyUi.ruleSummary(rule), rule.enabled, false, true);
                    break;
                }
                case VIEW_INFO: {
                    TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                    if (position == enabledInfoRow) {
                        cell.setText(LocaleController.getString(R.string.RetroAutoReplyInfo));
                    } else if (position == statsRow) {
                        cell.setText(LocaleController.formatString(R.string.RetroAutoReplyStats,
                                AutoReply.sentLastHour(currentAccount), AutoReplyEngine.MAX_PER_HOUR, AutoReply.sentTotal()));
                    } else if (position == rulesInfoRow) {
                        cell.setText(LocaleController.getString(R.string.RetroAutoReplyRulesInfo));
                    } else {
                        cell.setText(LocaleController.getString(R.string.RetroAutoReplyBusinessInfo));
                    }
                    boolean last = position == rowCount - 1;
                    cell.setBackground(Theme.getThemedDrawableByKey(context, last ? R.drawable.greydivider_bottom : R.drawable.greydivider, Theme.key_windowBackgroundGrayShadow));
                    break;
                }
                case VIEW_ADD: {
                    TextCell cell = (TextCell) holder.itemView;
                    cell.setTextAndIcon(LocaleController.getString(R.string.RetroAutoReplyAddRule), R.drawable.msg_add, false);
                    break;
                }
                case VIEW_SETTING: {
                    TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                    if (position == resetRow) {
                        cell.setText(LocaleController.getString(R.string.RetroAutoReplyReset), false);
                    } else if (position == businessRow) {
                        cell.setText(LocaleController.getString(R.string.RetroAutoReplyBusiness), false);
                    }
                    break;
                }
            }
        }
    }
}
