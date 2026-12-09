package app.retrogram.graph;

import android.app.TimePickerDialog;
import android.content.Context;
import android.os.Bundle;
import android.text.format.DateFormat;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AccountInstance;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.DialogObject;
import org.telegram.messenger.DownloadController;
import org.telegram.messenger.ImageLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MediaController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextDetailSettingsCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

import java.util.ArrayList;
import java.util.List;

/**
 * Download manager (WP 6.5): the rules (Wi-Fi only, time window), the files being downloaded (pause, resume, cancel,
 * all at once) and the finished ones (open, show in chat, save to the phone's Downloads, delete).
 */
public class DownloadManagerActivity extends BaseFragment implements NotificationCenter.NotificationCenterDelegate {

    private static final int VIEW_HEADER = 0;
    private static final int VIEW_CHECK = 1;
    private static final int VIEW_INFO = 2;
    private static final int VIEW_SETTING = 3;
    private static final int VIEW_ACTION = 4;
    private static final int VIEW_FILE = 5;

    private RecyclerListView listView;
    private Adapter adapter;
    private List<MessageObject> downloading = new ArrayList<>();
    private List<MessageObject> completed = new ArrayList<>();
    private boolean resumed;

    private int rowCount;
    private int statusRow;
    private int rulesHeaderRow, wifiRow, scheduleRow, fromRow, toRow, rulesInfoRow;
    private int downloadingHeaderRow, pauseAllRow, resumeAllRow, downloadingStartRow, downloadingEndRow, downloadingInfoRow;
    private int completedHeaderRow, saveAllRow, completedStartRow, completedEndRow, completedInfoRow;

    private final Runnable refresh = new Runnable() {
        @Override
        public void run() {
            if (!resumed) {
                return;
            }
            if (adapter != null && downloadingStartRow >= 0 && downloadingEndRow > downloadingStartRow) {
                adapter.notifyItemRangeChanged(downloadingStartRow, downloadingEndRow - downloadingStartRow);
                adapter.notifyItemChanged(statusRow);
            }
            AndroidUtilities.runOnUIThread(this, 1000);
        }
    };

    @Override
    public boolean onFragmentCreate() {
        getNotificationCenter().addObserver(this, NotificationCenter.onDownloadingFilesChanged);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        getNotificationCenter().removeObserver(this, NotificationCenter.onDownloadingFilesChanged);
        super.onFragmentDestroy();
    }

    @Override
    public void didReceivedNotification(int id, int account, Object... args) {
        if (id == NotificationCenter.onDownloadingFilesChanged) {
            updateRows();
        }
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(LocaleController.getString(R.string.RetroDownloads));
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
        listView.setItemAnimator(null);
        adapter = new Adapter(context);
        listView.setAdapter(adapter);
        listView.setOnItemClickListener(this::onRowClick);
        listView.setOnItemLongClickListener((view, position) -> onRowLongClick(position));
        frame.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        updateRows();
        return fragmentView;
    }

    @Override
    public void onResume() {
        super.onResume();
        resumed = true;
        updateRows();
        AndroidUtilities.cancelRunOnUIThread(refresh);
        AndroidUtilities.runOnUIThread(refresh, 1000);
    }

    @Override
    public void onPause() {
        super.onPause();
        resumed = false;
        AndroidUtilities.cancelRunOnUIThread(refresh);
    }

    private void updateRows() {
        downloading = DownloadManager.downloading(currentAccount);
        completed = DownloadManager.completed(currentAccount);
        rowCount = 0;
        statusRow = rowCount++;
        rulesHeaderRow = rowCount++;
        wifiRow = rowCount++;
        scheduleRow = rowCount++;
        boolean scheduled = DownloadManager.scheduled();
        fromRow = scheduled ? rowCount++ : -1;
        toRow = scheduled ? rowCount++ : -1;
        rulesInfoRow = rowCount++;
        downloadingHeaderRow = rowCount++;
        if (!downloading.isEmpty()) {
            pauseAllRow = rowCount++;
            resumeAllRow = rowCount++;
        } else {
            pauseAllRow = resumeAllRow = -1;
        }
        downloadingStartRow = rowCount;
        rowCount += downloading.size();
        downloadingEndRow = rowCount;
        downloadingInfoRow = rowCount++;
        completedHeaderRow = rowCount++;
        saveAllRow = completed.isEmpty() ? -1 : rowCount++;
        completedStartRow = rowCount;
        rowCount += completed.size();
        completedEndRow = rowCount;
        completedInfoRow = rowCount++;
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    private boolean isDownloadingRow(int p) {
        return p >= downloadingStartRow && p < downloadingEndRow;
    }

    private boolean isCompletedRow(int p) {
        return p >= completedStartRow && p < completedEndRow;
    }

    private void onRowClick(View view, int position) {
        if (position == wifiRow) {
            DownloadManager.setWifiOnly(!DownloadManager.wifiOnly());
            updateRows();
        } else if (position == scheduleRow) {
            DownloadManager.setScheduled(!DownloadManager.scheduled());
            updateRows();
        } else if (position == fromRow || position == toRow) {
            pickTime(position == fromRow);
        } else if (position == pauseAllRow) {
            DownloadManager.pauseAll(currentAccount);
        } else if (position == resumeAllRow) {
            DownloadManager.resumeAll(currentAccount);
        } else if (position == saveAllRow) {
            saveToDevice(new ArrayList<>(completed));
        } else if (isDownloadingRow(position)) {
            MessageObject mo = downloading.get(position - downloadingStartRow);
            if (DownloadManager.status(currentAccount, mo) == DownloadManager.STATUS_DOWNLOADING) {
                DownloadManager.pause(currentAccount, mo);
            } else {
                DownloadManager.resume(currentAccount, mo);
            }
            adapter.notifyItemChanged(position);
        } else if (isCompletedRow(position)) {
            MessageObject mo = completed.get(position - completedStartRow);
            if (getParentActivity() != null) {
                AndroidUtilities.openForView(mo, getParentActivity(), getResourceProvider(), false);
            }
        }
    }

    private boolean onRowLongClick(int position) {
        if (getParentActivity() == null || !isDownloadingRow(position) && !isCompletedRow(position)) {
            return false;
        }
        boolean active = isDownloadingRow(position);
        MessageObject mo = active ? downloading.get(position - downloadingStartRow) : completed.get(position - completedStartRow);
        ArrayList<CharSequence> items = new ArrayList<>();
        ArrayList<Runnable> actions = new ArrayList<>();
        if (active) {
            boolean running = DownloadManager.status(currentAccount, mo) == DownloadManager.STATUS_DOWNLOADING;
            items.add(LocaleController.getString(running ? R.string.RetroDownloadsPause : R.string.RetroDownloadsResume));
            actions.add(() -> {
                if (running) {
                    DownloadManager.pause(currentAccount, mo);
                } else {
                    DownloadManager.resume(currentAccount, mo);
                }
            });
        } else {
            items.add(LocaleController.getString(R.string.RetroDownloadsSave));
            ArrayList<MessageObject> one = new ArrayList<>();
            one.add(mo);
            actions.add(() -> saveToDevice(one));
        }
        items.add(LocaleController.getString(R.string.RetroDownloadsShowInChat));
        actions.add(() -> showInChat(mo));
        items.add(LocaleController.getString(active ? R.string.RetroDownloadsCancel : R.string.RetroDownloadsDelete));
        actions.add(() -> DownloadManager.cancel(currentAccount, mo));
        AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity(), getResourceProvider());
        b.setTitle(fileName(mo));
        b.setItems(items.toArray(new CharSequence[0]), (d, which) -> actions.get(which).run());
        showDialog(b.create());
        return true;
    }

    private void showInChat(MessageObject mo) {
        long did = mo.getDialogId();
        Bundle args = new Bundle();
        if (DialogObject.isUserDialog(did)) {
            args.putLong("user_id", did);
        } else if (DialogObject.isChatDialog(did)) {
            args.putLong("chat_id", -did);
        } else {
            return;
        }
        args.putInt("message_id", mo.getId());
        presentFragment(new ChatActivity(args));
    }

    private void saveToDevice(ArrayList<MessageObject> list) {
        if (getParentActivity() == null || list.isEmpty()) {
            return;
        }
        MediaController.saveFilesFromMessages(getParentActivity(), AccountInstance.getInstance(currentAccount), list, count -> {
            if (count > 0 && fragmentView != null) {
                BulletinFactory.of(this).createSimpleBulletin(R.raw.ic_download, LocaleController.formatString(R.string.RetroDownloadsSaved, count)).show();
            }
        });
    }

    private void pickTime(boolean from) {
        if (getParentActivity() == null) {
            return;
        }
        int minute = from ? DownloadManager.fromMinute() : DownloadManager.toMinute();
        new TimePickerDialog(getParentActivity(), (v, h, m) -> {
            int value = h * 60 + m;
            if (from) {
                DownloadManager.setWindow(value, DownloadManager.toMinute());
            } else {
                DownloadManager.setWindow(DownloadManager.fromMinute(), value);
            }
            updateRows();
        }, minute / 60, minute % 60, DateFormat.is24HourFormat(getParentActivity())).show();
    }

    static String fileName(MessageObject mo) {
        String name = mo.getDocumentName();
        return name == null || name.isEmpty() ? mo.getFileName() : name;
    }

    private String statusText() {
        int running = 0;
        int paused = 0;
        for (MessageObject mo : downloading) {
            if (DownloadManager.status(currentAccount, mo) == DownloadManager.STATUS_DOWNLOADING) {
                running++;
            } else {
                paused++;
            }
        }
        String counts = LocaleController.formatString(R.string.RetroDownloadsCounts, running, paused, completed.size());
        int state = DownloadManager.state();
        if (state == DownloadPolicy.WAIT_WIFI) {
            return counts + "\n" + LocaleController.getString(R.string.RetroDownloadsWaitingWifi);
        } else if (state == DownloadPolicy.WAIT_SCHEDULE) {
            return counts + "\n" + LocaleController.formatString(R.string.RetroDownloadsWaitingSchedule, AutoReplyUi.time(DownloadManager.fromMinute()));
        }
        return counts;
    }

    private String fileStatus(MessageObject mo) {
        long total = mo.getSize();
        int status = DownloadManager.status(currentAccount, mo);
        long[] sizes = ImageLoader.getInstance().getFileProgressSizes(mo.getFileName());
        long done = sizes != null ? sizes[0] : 0;
        if (sizes != null && sizes[1] > 0) {
            total = sizes[1];
        }
        StringBuilder sb = new StringBuilder();
        if (total > 0 && done > 0) {
            sb.append((int) (100 * done / total)).append("% · ")
                    .append(AndroidUtilities.formatFileSize(done)).append(" / ").append(AndroidUtilities.formatFileSize(total));
        } else if (total > 0) {
            sb.append(AndroidUtilities.formatFileSize(total));
        }
        if (sb.length() > 0) {
            sb.append(" · ");
        }
        switch (status) {
            case DownloadManager.STATUS_DOWNLOADING:
                sb.append(LocaleController.getString(R.string.RetroDownloadsStateDownloading));
                break;
            case DownloadManager.STATUS_WAIT_WIFI:
                sb.append(LocaleController.getString(R.string.RetroDownloadsStateWifi));
                break;
            case DownloadManager.STATUS_WAIT_SCHEDULE:
                sb.append(LocaleController.formatString(R.string.RetroDownloadsStateSchedule, AutoReplyUi.time(DownloadManager.fromMinute())));
                break;
            default:
                sb.append(LocaleController.getString(R.string.RetroDownloadsStatePaused));
        }
        return sb.toString();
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
            if (position == rulesHeaderRow || position == downloadingHeaderRow || position == completedHeaderRow) {
                return VIEW_HEADER;
            } else if (position == wifiRow || position == scheduleRow) {
                return VIEW_CHECK;
            } else if (position == statusRow || position == rulesInfoRow || position == downloadingInfoRow || position == completedInfoRow) {
                return VIEW_INFO;
            } else if (position == pauseAllRow || position == resumeAllRow || position == saveAllRow) {
                return VIEW_ACTION;
            } else if (isDownloadingRow(position) || isCompletedRow(position)) {
                return VIEW_FILE;
            }
            return VIEW_SETTING;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            int t = holder.getItemViewType();
            return t != VIEW_HEADER && t != VIEW_INFO;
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
                case VIEW_ACTION: {
                    TextCell cell = new TextCell(context);
                    cell.setColors(Theme.key_windowBackgroundWhiteBlueIcon, Theme.key_windowBackgroundWhiteBlueButton);
                    view = cell;
                    view.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                    break;
                }
                case VIEW_FILE:
                    view = new TextDetailSettingsCell(context);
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
                case VIEW_HEADER: {
                    int text = position == rulesHeaderRow ? R.string.RetroDownloadsRules
                            : position == downloadingHeaderRow ? R.string.RetroDownloadsActive : R.string.RetroDownloadsDone;
                    ((HeaderCell) holder.itemView).setText(LocaleController.getString(text));
                    break;
                }
                case VIEW_CHECK: {
                    TextCheckCell cell = (TextCheckCell) holder.itemView;
                    if (position == wifiRow) {
                        cell.setTextAndCheck(LocaleController.getString(R.string.RetroDownloadsWifiOnly), DownloadManager.wifiOnly(), true);
                    } else {
                        cell.setTextAndCheck(LocaleController.getString(R.string.RetroDownloadsSchedule), DownloadManager.scheduled(), fromRow != -1);
                    }
                    break;
                }
                case VIEW_SETTING: {
                    TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                    if (position == fromRow) {
                        cell.setTextAndValue(LocaleController.getString(R.string.RetroAutoReplyFrom), AutoReplyUi.time(DownloadManager.fromMinute()), true);
                    } else {
                        cell.setTextAndValue(LocaleController.getString(R.string.RetroAutoReplyTo), AutoReplyUi.time(DownloadManager.toMinute()), false);
                    }
                    break;
                }
                case VIEW_ACTION: {
                    TextCell cell = (TextCell) holder.itemView;
                    if (position == pauseAllRow) {
                        cell.setTextAndIcon(LocaleController.getString(R.string.RetroDownloadsPauseAll), R.drawable.msg_round_pause_m, true);
                    } else if (position == resumeAllRow) {
                        cell.setTextAndIcon(LocaleController.getString(R.string.RetroDownloadsResumeAll), R.drawable.msg_round_play_m, !downloading.isEmpty());
                    } else {
                        cell.setTextAndIcon(LocaleController.getString(R.string.RetroDownloadsSaveAll), R.drawable.msg_download, !completed.isEmpty());
                    }
                    break;
                }
                case VIEW_FILE: {
                    TextDetailSettingsCell cell = (TextDetailSettingsCell) holder.itemView;
                    if (isDownloadingRow(position)) {
                        MessageObject mo = downloading.get(position - downloadingStartRow);
                        cell.setTextAndValue(fileName(mo), fileStatus(mo), position != downloadingEndRow - 1);
                    } else {
                        MessageObject mo = completed.get(position - completedStartRow);
                        String size = mo.getSize() > 0 ? AndroidUtilities.formatFileSize(mo.getSize()) + " · " : "";
                        cell.setTextAndValue(fileName(mo), size + LocaleController.formatDateAudio(mo.messageOwner.date, true), position != completedEndRow - 1);
                    }
                    break;
                }
                case VIEW_INFO: {
                    TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                    if (position == statusRow) {
                        cell.setText(statusText());
                    } else if (position == rulesInfoRow) {
                        cell.setText(LocaleController.getString(R.string.RetroDownloadsRulesInfo));
                    } else if (position == downloadingInfoRow) {
                        cell.setText(LocaleController.getString(downloading.isEmpty() ? R.string.RetroDownloadsActiveEmpty : R.string.RetroDownloadsActiveInfo));
                    } else {
                        cell.setText(LocaleController.getString(completed.isEmpty() ? R.string.RetroDownloadsDoneEmpty : R.string.RetroDownloadsDoneInfo));
                    }
                    cell.setBackground(Theme.getThemedDrawableByKey(context, position == completedInfoRow ? R.drawable.greydivider_bottom : R.drawable.greydivider, Theme.key_windowBackgroundGrayShadow));
                    break;
                }
            }
        }
    }
}
