package app.retrogram.graph;

import android.app.TimePickerDialog;
import android.content.Context;
import android.text.Editable;
import android.text.InputFilter;
import android.text.InputType;
import android.text.TextWatcher;
import android.text.format.DateFormat;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextCheckCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Cells.TextSettingsCell;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.LayoutHelper;

import java.util.Collections;

/** Edit one auto-reply rule (WP 6.3). Saved with the check mark; Back asks before dropping changes. */
public class AutoReplyRuleActivity extends BaseFragment {

    private static final int DONE = 1;
    private static final int MAX_TEXT = 4096;

    private final long ruleId;
    private AutoReplyRule rule;
    private String original;

    private EditTextBoldCursor textField;
    private EditTextBoldCursor keywordsField;
    private TextCheckCell contactsCell, othersCell, groupsCell, allDayCell;
    private TextSettingsCell matchCell, daysCell, fromCell, toCell, repeatCell;
    private View keywordsContainer;

    /** @param ruleId 0 for a new rule */
    public AutoReplyRuleActivity(long ruleId) {
        this.ruleId = ruleId;
    }

    @Override
    public boolean onFragmentCreate() {
        rule = ruleId != 0 ? AutoReply.rule(ruleId) : null;
        if (rule == null) {
            rule = AutoReply.newRule();
            original = "";
        } else {
            original = AutoReplyRule.serialize(Collections.singletonList(rule));
        }
        return super.onFragmentCreate();
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(LocaleController.getString(ruleId != 0 ? R.string.RetroAutoReplyEditRule : R.string.RetroAutoReplyNewRule));
        actionBar.createMenu().addItemWithWidth(DONE, R.drawable.ic_ab_done, AndroidUtilities.dp(56));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    if (onBackPressed(true)) {
                        finishFragment();
                    }
                } else if (id == DONE) {
                    save();
                }
            }
        });

        ScrollView scroll = new ScrollView(context);
        scroll.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundGray));
        scroll.setFillViewport(true);
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(content, new ScrollView.LayoutParams(ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        fragmentView = scroll;

        // Reply text
        content.addView(header(context, R.string.RetroAutoReplyText));
        textField = field(context, R.string.RetroAutoReplyTextHint, true);
        textField.setText(rule.text);
        textField.setFilters(new InputFilter[]{new InputFilter.LengthFilter(MAX_TEXT)});
        content.addView(wrap(context, textField));
        content.addView(info(context, LocaleController.getString(R.string.RetroAutoReplyTextInfo), false));

        // Who
        content.addView(header(context, R.string.RetroAutoReplyWho));
        contactsCell = check(context);
        contactsCell.setTextAndCheck(LocaleController.getString(R.string.RetroAutoReplyContacts), (rule.chats & AutoReplyRule.CHATS_CONTACTS) != 0, true);
        contactsCell.setOnClickListener(v -> toggleChats(contactsCell, AutoReplyRule.CHATS_CONTACTS));
        othersCell = check(context);
        othersCell.setTextAndCheck(LocaleController.getString(R.string.RetroAutoReplyOthers), (rule.chats & AutoReplyRule.CHATS_NON_CONTACTS) != 0, true);
        othersCell.setOnClickListener(v -> toggleChats(othersCell, AutoReplyRule.CHATS_NON_CONTACTS));
        groupsCell = check(context);
        groupsCell.setTextAndCheck(LocaleController.getString(R.string.RetroAutoReplyGroups), (rule.chats & AutoReplyRule.CHATS_GROUPS) != 0, false);
        groupsCell.setOnClickListener(v -> toggleChats(groupsCell, AutoReplyRule.CHATS_GROUPS));
        content.addView(contactsCell);
        content.addView(othersCell);
        content.addView(groupsCell);
        content.addView(info(context, null, false));

        // Which messages
        content.addView(header(context, R.string.RetroAutoReplyMatch));
        matchCell = setting(context);
        matchCell.setOnClickListener(v -> AutoReplyUi.choose(this, LocaleController.getString(R.string.RetroAutoReplyMatch),
                AutoReplyUi.matchNames(), rule.match, which -> {
                    rule.match = which;
                    bind();
                    if (which != AutoReplyRule.MATCH_ANY && keywordsField.length() == 0) {
                        keywordsField.requestFocus();
                        AndroidUtilities.showKeyboard(keywordsField);
                    }
                }));
        content.addView(matchCell);
        keywordsField = field(context, R.string.RetroAutoReplyKeywordsHint, false);
        keywordsField.setText(rule.keywords);
        keywordsContainer = wrap(context, keywordsField);
        content.addView(keywordsContainer);
        content.addView(info(context, null, false));

        // Schedule
        content.addView(header(context, R.string.RetroAutoReplySchedule));
        daysCell = setting(context);
        daysCell.setOnClickListener(v -> chooseDays());
        content.addView(daysCell);
        allDayCell = check(context);
        allDayCell.setOnClickListener(v -> {
            if (rule.isAllDay()) {
                rule.fromMinute = 22 * 60;
                rule.toMinute = 8 * 60;
            } else {
                rule.fromMinute = 0;
                rule.toMinute = 0;
            }
            bind();
        });
        content.addView(allDayCell);
        fromCell = setting(context);
        fromCell.setOnClickListener(v -> pickTime(true));
        content.addView(fromCell);
        toCell = setting(context);
        toCell.setOnClickListener(v -> pickTime(false));
        content.addView(toCell);
        content.addView(info(context, LocaleController.getString(R.string.RetroAutoReplyScheduleInfo), false));

        // Repeat
        content.addView(header(context, R.string.RetroAutoReplyRepeat));
        repeatCell = setting(context);
        repeatCell.setOnClickListener(v -> AutoReplyUi.choose(this, LocaleController.getString(R.string.RetroAutoReplyRepeat),
                AutoReplyUi.cooldownNames(), rule.cooldown, which -> {
                    rule.cooldown = which;
                    bind();
                }));
        content.addView(repeatCell);
        boolean existing = ruleId != 0;
        content.addView(info(context, LocaleController.formatString(R.string.RetroAutoReplyRepeatInfo, AutoReplyEngine.MAX_PER_HOUR), !existing));

        if (existing) {
            TextSettingsCell delete = setting(context);
            delete.setText(LocaleController.getString(R.string.RetroAutoReplyDelete), false);
            delete.setTextColor(Theme.getColor(Theme.key_text_RedRegular));
            delete.setOnClickListener(v -> AutoReplySettingsActivity.confirmDelete(this, rule.id, this::finishFragment));
            content.addView(delete);
            content.addView(info(context, null, true));
        }

        bind();
        return fragmentView;
    }

    private void toggleChats(TextCheckCell cell, int bit) {
        rule.chats ^= bit;
        cell.setChecked((rule.chats & bit) != 0);
    }

    /** Puts the rule's values into the cells (not the two text fields, which own their text). */
    private void bind() {
        matchCell.setTextAndValue(LocaleController.getString(R.string.RetroAutoReplyMatch), AutoReplyUi.pick(AutoReplyUi.matchNames(), rule.match), rule.match != AutoReplyRule.MATCH_ANY);
        keywordsContainer.setVisibility(rule.match == AutoReplyRule.MATCH_ANY ? View.GONE : View.VISIBLE);
        daysCell.setTextAndValue(LocaleController.getString(R.string.RetroAutoReplyDays), AutoReplyUi.daysSummary(rule.days), true);
        allDayCell.setTextAndCheck(LocaleController.getString(R.string.RetroAutoReplyAllDay), rule.isAllDay(), !rule.isAllDay());
        fromCell.setTextAndValue(LocaleController.getString(R.string.RetroAutoReplyFrom), AutoReplyUi.time(rule.fromMinute), true);
        toCell.setTextAndValue(LocaleController.getString(R.string.RetroAutoReplyTo), AutoReplyUi.time(rule.toMinute), false);
        fromCell.setVisibility(rule.isAllDay() ? View.GONE : View.VISIBLE);
        toCell.setVisibility(rule.isAllDay() ? View.GONE : View.VISIBLE);
        repeatCell.setTextAndValue(LocaleController.getString(R.string.RetroAutoReplyRepeat), AutoReplyUi.pick(AutoReplyUi.cooldownNames(), rule.cooldown), false);
    }

    private void readFields() {
        if (textField == null) {
            return;
        }
        rule.text = textField.getText().toString();
        rule.keywords = keywordsField.getText().toString();
    }

    private void chooseDays() {
        if (getParentActivity() == null) {
            return;
        }
        Context context = getParentActivity();
        String[] names = AutoReplyUi.dayNames(false);
        final int[] days = {rule.days};
        LinearLayout list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < 7; i++) {
            final int bit = 1 << i;
            TextCheckCell cell = new TextCheckCell(context);
            cell.setTextAndCheck(names[i], (days[0] & bit) != 0, false);
            cell.setBackground(Theme.getSelectorDrawable(false));
            cell.setOnClickListener(v -> {
                days[0] ^= bit;
                cell.setChecked((days[0] & bit) != 0);
            });
            list.addView(cell);
        }
        AlertDialog.Builder b = new AlertDialog.Builder(context, getResourceProvider());
        b.setTitle(LocaleController.getString(R.string.RetroAutoReplyDays));
        b.setView(list);
        b.setPositiveButton(LocaleController.getString(R.string.OK), (d, w) -> {
            rule.days = days[0];
            bind();
        });
        b.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        showDialog(b.create());
    }

    private void pickTime(boolean from) {
        if (getParentActivity() == null) {
            return;
        }
        int minute = from ? rule.fromMinute : rule.toMinute;
        TimePickerDialog dialog = new TimePickerDialog(getParentActivity(), (view, h, m) -> {
            int value = h * 60 + m;
            if (from) {
                rule.fromMinute = value;
            } else {
                rule.toMinute = value;
            }
            if (rule.isAllDay()) {
                // Same start and end would read as "all day": nudge the end by a minute.
                rule.toMinute = (rule.toMinute + 1) % (24 * 60);
            }
            bind();
        }, minute / 60, minute % 60, DateFormat.is24HourFormat(getParentActivity()));
        dialog.show();
    }

    private void save() {
        readFields();
        View bad = null;
        int error = 0;
        if (rule.text.trim().isEmpty()) {
            bad = textField;
            error = R.string.RetroAutoReplyErrorText;
        } else if (rule.chats == 0) {
            bad = contactsCell;
            error = R.string.RetroAutoReplyErrorWho;
        } else if (rule.match != AutoReplyRule.MATCH_ANY && rule.keywordList().isEmpty()) {
            bad = keywordsField;
            error = R.string.RetroAutoReplyErrorKeywords;
        } else if ((rule.days & AutoReplyRule.DAYS_ALL) == 0) {
            bad = daysCell;
            error = R.string.RetroAutoReplyErrorDays;
        }
        if (bad != null) {
            AndroidUtilities.shakeViewSpring(bad);
            BulletinFactory.of(this).createErrorBulletin(LocaleController.getString(error)).show();
            return;
        }
        AutoReply.saveRule(rule);
        finishFragment();
    }

    private boolean changed() {
        readFields();
        if (original.isEmpty()) {
            return !rule.text.trim().isEmpty() || !rule.keywords.trim().isEmpty();
        }
        return !original.equals(AutoReplyRule.serialize(Collections.singletonList(rule)));
    }

    @Override
    public boolean onBackPressed(boolean invoked) {
        if (!super.onBackPressed(invoked)) {
            return false;
        }
        if (!changed() || getParentActivity() == null) {
            return true;
        }
        if (!invoked) {
            return false;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(getParentActivity(), getResourceProvider());
        b.setTitle(LocaleController.getString(R.string.RetroAutoReplySaveChanges));
        b.setPositiveButton(LocaleController.getString(R.string.Save), (d, w) -> save());
        b.setNegativeButton(LocaleController.getString(R.string.Discard), (d, w) -> finishFragment());
        showDialog(b.create());
        return false;
    }

    @Override
    public boolean isSwipeBackEnabled(android.view.MotionEvent event) {
        return !changed();
    }

    @Override
    public void onPause() {
        super.onPause();
        if (textField != null) {
            AndroidUtilities.hideKeyboard(textField);
        }
    }

    // ---- small view helpers ----

    private HeaderCell header(Context context, int text) {
        HeaderCell cell = new HeaderCell(context);
        cell.setText(LocaleController.getString(text));
        cell.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        return cell;
    }

    private TextCheckCell check(Context context) {
        TextCheckCell cell = new TextCheckCell(context);
        cell.setBackground(Theme.getSelectorDrawable(true));
        return cell;
    }

    private TextSettingsCell setting(Context context) {
        TextSettingsCell cell = new TextSettingsCell(context);
        cell.setBackground(Theme.getSelectorDrawable(true));
        return cell;
    }

    private TextInfoPrivacyCell info(Context context, String text, boolean last) {
        TextInfoPrivacyCell cell = new TextInfoPrivacyCell(context);
        if (text != null) {
            cell.setText(text);
        } else {
            cell.setText("");
            cell.setFixedSize(12);
        }
        cell.setBackground(Theme.getThemedDrawableByKey(context, last ? R.drawable.greydivider_bottom : R.drawable.greydivider, Theme.key_windowBackgroundGrayShadow));
        return cell;
    }

    private EditTextBoldCursor field(Context context, int hint, boolean multiline) {
        EditTextBoldCursor e = new EditTextBoldCursor(context);
        e.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 17);
        e.setTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        e.setHintTextColor(Theme.getColor(Theme.key_windowBackgroundWhiteHintText));
        e.setHint(LocaleController.getString(hint));
        e.setBackground(null);
        e.setPadding(0, 0, 0, 0);
        e.setCursorColor(Theme.getColor(Theme.key_windowBackgroundWhiteBlackText));
        e.setCursorSize(AndroidUtilities.dp(20));
        e.setCursorWidth(1.5f);
        e.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP);
        if (multiline) {
            e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
            e.setMinLines(2);
            e.setMaxLines(10);
        } else {
            e.setInputType(InputType.TYPE_CLASS_TEXT);
            e.setSingleLine(true);
        }
        e.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                // Keep the rule current so that swipe-back sees unsaved text.
                if (e == textField) {
                    rule.text = s.toString();
                } else if (e == keywordsField) {
                    rule.keywords = s.toString();
                }
            }
        });
        return e;
    }

    private FrameLayout wrap(Context context, View field) {
        FrameLayout frame = new FrameLayout(context);
        frame.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
        frame.addView(field, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.TOP, 21, 8, 21, 14));
        return frame;
    }
}
