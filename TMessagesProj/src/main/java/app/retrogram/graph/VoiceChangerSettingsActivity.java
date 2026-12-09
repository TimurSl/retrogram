package app.retrogram.graph;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;
import android.media.AudioAttributes;
import android.media.AudioFormat;
import android.media.AudioRecord;
import android.media.AudioTrack;
import android.media.MediaRecorder;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.RadioCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;

/**
 * Settings → Retrogram → Voice changer (WP 6.4): the switch, the effect, and a test that records a few seconds and plays
 * them back with the effect (nothing is saved or sent).
 */
public class VoiceChangerSettingsActivity extends BaseFragment {

    private static final int VIEW_HEADER = 0;
    private static final int VIEW_CHECK = 1;
    private static final int VIEW_INFO = 2;
    private static final int VIEW_RADIO = 3;
    private static final int VIEW_SETTING = 4;

    private static final int RATE = 48_000;
    private static final int TEST_SECONDS = 5;

    private RecyclerListView listView;
    private Adapter adapter;

    private int rowCount;
    private int enabledRow, enabledInfoRow;
    private int effectHeaderRow, effectStartRow, effectEndRow, effectInfoRow;
    private int testHeaderRow, testRow, testInfoRow;

    private static final int TEST_IDLE = 0;
    private static final int TEST_RECORDING = 1;
    private static final int TEST_PLAYING = 2;
    private volatile int testState = TEST_IDLE;
    private volatile boolean testStop;
    /** Ends the recording early; what was recorded is still played. */
    private volatile boolean testStopRecording;
    private Thread testThread;

    /** The chat ⋮ menu entry: pick an effect for the next voice messages. */
    public static void chooseEffect(BaseFragment fragment) {
        AutoReplyUi.choose(fragment, LocaleController.getString(R.string.RetroVoiceEffect), VoiceChanger.effectNames(), VoiceChanger.effect(), which -> {
            VoiceChanger.setEffect(which);
            String text = which == VoiceEffect.NONE
                    ? LocaleController.getString(R.string.RetroVoiceEffectOff)
                    : LocaleController.formatString(R.string.RetroVoiceEffectOn, VoiceChanger.effectName(which));
            android.graphics.drawable.Drawable icon = fragment.getContext() == null ? null : fragment.getContext().getResources().getDrawable(R.drawable.msg_voice_unmuted).mutate();
            if (icon == null) {
                return;
            }
            icon.setColorFilter(new android.graphics.PorterDuffColorFilter(0xffffffff, android.graphics.PorterDuff.Mode.SRC_IN));
            BulletinFactory.of(fragment).createSimpleBulletin(icon, text).show();
        });
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(LocaleController.getString(R.string.RetroVoiceChanger));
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

    private void updateRows() {
        rowCount = 0;
        enabledRow = rowCount++;
        enabledInfoRow = rowCount++;
        effectHeaderRow = rowCount++;
        effectStartRow = rowCount;
        rowCount += VoiceEffect.COUNT;
        effectEndRow = rowCount;
        effectInfoRow = rowCount++;
        testHeaderRow = rowCount++;
        testRow = rowCount++;
        testInfoRow = rowCount++;
        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    private void onRowClick(View view, int position) {
        if (position == enabledRow) {
            boolean on = !VoiceChanger.isEnabled();
            VoiceChanger.setEnabled(on);
            ((TextCheckCell) view).setChecked(on);
        } else if (position >= effectStartRow && position < effectEndRow) {
            int old = VoiceChanger.effect();
            int effect = position - effectStartRow;
            if (old == effect) {
                return;
            }
            VoiceChanger.setEffect(effect);
            RecyclerView.ViewHolder holder = listView.findViewHolderForAdapterPosition(effectStartRow + old);
            if (holder != null && holder.itemView instanceof RadioCell) {
                ((RadioCell) holder.itemView).setChecked(false, true);
            }
            ((RadioCell) view).setChecked(true, true);
        } else if (position == testRow) {
            if (testState == TEST_IDLE) {
                startTest();
            } else if (testState == TEST_RECORDING) {
                testStopRecording = true;
            } else {
                testStop = true;
            }
        }
    }

    // ---- test: record, change, play back ----

    private void startTest() {
        Activity activity = getParentActivity();
        if (activity == null) {
            return;
        }
        if (activity.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            activity.requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, 3);
            return;
        }
        final int effect = VoiceChanger.effect();
        testStop = false;
        testStopRecording = false;
        setTestState(TEST_RECORDING);
        testThread = new Thread(() -> runTest(effect), "RetroVoiceTest");
        testThread.start();
    }

    private void runTest(int effect) {
        AudioRecord record = null;
        AudioTrack track = null;
        try {
            int min = AudioRecord.getMinBufferSize(RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT);
            record = new AudioRecord(MediaRecorder.AudioSource.MIC, RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, Math.max(min, 4096) * 2);
            if (record.getState() != AudioRecord.STATE_INITIALIZED) {
                throw new IllegalStateException("AudioRecord not initialized");
            }
            short[] pcm = new short[RATE * TEST_SECONDS];
            int got = 0;
            record.startRecording();
            while (got < pcm.length && !testStop && !testStopRecording) {
                int n = record.read(pcm, got, Math.min(2048, pcm.length - got));
                if (n <= 0) {
                    break;
                }
                got += n;
            }
            record.stop();
            record.release();
            record = null;
            if (testStop || got == 0) {
                return;
            }
            VoiceEffect fx = VoiceEffect.create(effect, RATE);
            if (fx != null) {
                for (int off = 0; off < got; off += 960) {
                    fx.process(pcm, off, Math.min(960, got - off));
                }
            }
            setTestState(TEST_PLAYING);
            int outMin = AudioTrack.getMinBufferSize(RATE, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT);
            track = new AudioTrack.Builder()
                    .setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_MEDIA)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                            .build())
                    .setAudioFormat(new AudioFormat.Builder()
                            .setSampleRate(RATE)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                            .build())
                    .setBufferSizeInBytes(Math.max(outMin, 8192))
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .build();
            track.play();
            int written = 0;
            while (written < got && !testStop) {
                int n = track.write(pcm, written, Math.min(2048, got - written));
                if (n <= 0) {
                    break;
                }
                written += n;
            }
            if (!testStop) {
                // Let the last buffer play out.
                long endAt = System.currentTimeMillis() + 300;
                while (System.currentTimeMillis() < endAt && !testStop) {
                    Thread.sleep(20);
                }
            }
        } catch (Throwable t) {
            FileLog.e(t);
            AndroidUtilities.runOnUIThread(() -> {
                if (fragmentView != null) {
                    BulletinFactory.of(this).createErrorBulletin(LocaleController.getString(R.string.RetroVoiceTestFailed)).show();
                }
            });
        } finally {
            if (record != null) {
                try {
                    record.release();
                } catch (Throwable ignore) {
                }
            }
            if (track != null) {
                try {
                    track.stop();
                } catch (Throwable ignore) {
                }
                track.release();
            }
            setTestState(TEST_IDLE);
        }
    }

    private void setTestState(int state) {
        testState = state;
        AndroidUtilities.runOnUIThread(() -> {
            if (adapter != null && testRow >= 0) {
                adapter.notifyItemChanged(testRow);
            }
        });
    }

    @Override
    public void onPause() {
        super.onPause();
        testStop = true;
    }

    @Override
    public void onFragmentDestroy() {
        testStop = true;
        super.onFragmentDestroy();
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
            if (position == effectHeaderRow || position == testHeaderRow) {
                return VIEW_HEADER;
            } else if (position == enabledRow) {
                return VIEW_CHECK;
            } else if (position == enabledInfoRow || position == effectInfoRow || position == testInfoRow) {
                return VIEW_INFO;
            } else if (position >= effectStartRow && position < effectEndRow) {
                return VIEW_RADIO;
            }
            return VIEW_SETTING;
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            int t = holder.getItemViewType();
            return t == VIEW_CHECK || t == VIEW_RADIO || t == VIEW_SETTING;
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
                case VIEW_RADIO:
                    view = new RadioCell(context);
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
                    ((HeaderCell) holder.itemView).setText(LocaleController.getString(position == effectHeaderRow ? R.string.RetroVoiceEffect : R.string.RetroVoiceTest));
                    break;
                case VIEW_CHECK:
                    ((TextCheckCell) holder.itemView).setTextAndCheck(LocaleController.getString(R.string.RetroVoiceChanger), VoiceChanger.isEnabled(), false);
                    break;
                case VIEW_RADIO: {
                    int effect = position - effectStartRow;
                    ((RadioCell) holder.itemView).setText(VoiceChanger.effectName(effect), VoiceChanger.effect() == effect, position != effectEndRow - 1);
                    break;
                }
                case VIEW_INFO: {
                    TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                    if (position == enabledInfoRow) {
                        cell.setText(LocaleController.getString(R.string.RetroVoiceChangerInfo));
                    } else if (position == effectInfoRow) {
                        cell.setText(LocaleController.getString(R.string.RetroVoiceEffectInfo));
                    } else {
                        cell.setText(LocaleController.formatString(R.string.RetroVoiceTestInfo, TEST_SECONDS));
                    }
                    cell.setBackground(Theme.getThemedDrawableByKey(context, position == testInfoRow ? R.drawable.greydivider_bottom : R.drawable.greydivider, Theme.key_windowBackgroundGrayShadow));
                    break;
                }
                case VIEW_SETTING: {
                    TextSettingsCell cell = (TextSettingsCell) holder.itemView;
                    int text;
                    switch (testState) {
                        case TEST_RECORDING:
                            text = R.string.RetroVoiceTestRecording;
                            break;
                        case TEST_PLAYING:
                            text = R.string.RetroVoiceTestPlaying;
                            break;
                        default:
                            text = R.string.RetroVoiceTestStart;
                    }
                    cell.setText(LocaleController.getString(text), false);
                    cell.setTextColor(Theme.getColor(testState == TEST_IDLE ? Theme.key_windowBackgroundWhiteBlueText4 : Theme.key_text_RedRegular));
                    break;
                }
            }
        }
    }
}
