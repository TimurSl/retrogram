package app.retrogram.graph;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;

import java.text.DateFormatSymbols;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Locale;
import java.util.function.IntConsumer;

/** Names and summaries shared by the auto-reply pages (WP 6.3). */
final class AutoReplyUi {

    private AutoReplyUi() {
    }

    /** Calendar day constants for bit 0 (Monday) … bit 6 (Sunday). */
    private static final int[] CALENDAR_DAYS = {Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY,
            Calendar.FRIDAY, Calendar.SATURDAY, Calendar.SUNDAY};

    static String[] dayNames(boolean shortNames) {
        Locale locale = LocaleController.getInstance().getCurrentLocale();
        DateFormatSymbols symbols = DateFormatSymbols.getInstance(locale == null ? Locale.getDefault() : locale);
        String[] all = shortNames ? symbols.getShortWeekdays() : symbols.getWeekdays();
        String[] out = new String[7];
        for (int i = 0; i < 7; i++) {
            String n = all[CALENDAR_DAYS[i]];
            out[i] = n.isEmpty() ? n : n.substring(0, 1).toUpperCase(locale == null ? Locale.getDefault() : locale) + n.substring(1);
        }
        return out;
    }

    static String daysSummary(int days) {
        days &= AutoReplyRule.DAYS_ALL;
        if (days == AutoReplyRule.DAYS_ALL) {
            return LocaleController.getString(R.string.RetroAutoReplyEveryDay);
        } else if (days == 0x1f) {
            return LocaleController.getString(R.string.RetroAutoReplyWeekdays);
        } else if (days == 0x60) {
            return LocaleController.getString(R.string.RetroAutoReplyWeekend);
        }
        String[] names = dayNames(true);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 7; i++) {
            if ((days & (1 << i)) != 0) {
                if (sb.length() > 0) {
                    sb.append(", ");
                }
                sb.append(names[i]);
            }
        }
        return sb.toString();
    }

    static String time(int minute) {
        return String.format(Locale.US, "%02d:%02d", minute / 60, minute % 60);
    }

    static String scheduleSummary(AutoReplyRule r) {
        String days = daysSummary(r.days);
        return r.isAllDay() ? days : days + ", " + time(r.fromMinute) + "–" + time(r.toMinute);
    }

    static String chatsSummary(int chats) {
        ArrayList<String> parts = new ArrayList<>();
        if ((chats & AutoReplyRule.CHATS_CONTACTS) != 0) {
            parts.add(LocaleController.getString(R.string.RetroAutoReplyContacts));
        }
        if ((chats & AutoReplyRule.CHATS_NON_CONTACTS) != 0) {
            parts.add(LocaleController.getString(R.string.RetroAutoReplyOthers));
        }
        if ((chats & AutoReplyRule.CHATS_GROUPS) != 0) {
            parts.add(LocaleController.getString(R.string.RetroAutoReplyGroupsShort));
        }
        return String.join(", ", parts);
    }

    static String[] matchNames() {
        return new String[]{
                LocaleController.getString(R.string.RetroAutoReplyMatchAny),
                LocaleController.getString(R.string.RetroAutoReplyMatchContains),
                LocaleController.getString(R.string.RetroAutoReplyMatchExact),
        };
    }

    static String[] cooldownNames() {
        return new String[]{
                LocaleController.getString(R.string.RetroAutoReplyRepeatEvery),
                LocaleController.getString(R.string.RetroAutoReplyRepeat1h),
                LocaleController.getString(R.string.RetroAutoReplyRepeat6h),
                LocaleController.getString(R.string.RetroAutoReplyRepeat24h),
                LocaleController.getString(R.string.RetroAutoReplyRepeatNever),
        };
    }

    static String pick(String[] names, int index) {
        return names[Math.max(0, Math.min(names.length - 1, index))];
    }

    /** One line for the rule list: who, when, how often. */
    static String ruleSummary(AutoReplyRule r) {
        StringBuilder sb = new StringBuilder();
        sb.append(chatsSummary(r.chats));
        if (r.match != AutoReplyRule.MATCH_ANY) {
            sb.append(" · ").append(String.join(", ", r.keywordList()));
        }
        sb.append(" · ").append(scheduleSummary(r));
        sb.append(" · ").append(pick(cooldownNames(), r.cooldown));
        return sb.toString();
    }

    /** First line of the reply text, for the rule list. */
    static String rulePreview(AutoReplyRule r) {
        String t = r.text == null ? "" : r.text.trim();
        int nl = t.indexOf('\n');
        if (nl >= 0) {
            t = t.substring(0, nl) + "…";
        }
        return t.length() > 80 ? t.substring(0, 80) + "…" : t;
    }

    /** A single-choice list with a check in front of the current item. */
    static void choose(BaseFragment fragment, String title, String[] names, int current, IntConsumer onChosen) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        AlertDialog.Builder b = new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider());
        b.setTitle(title);
        CharSequence[] items = new CharSequence[names.length];
        for (int i = 0; i < names.length; i++) {
            items[i] = (i == current ? "✓ " : "") + names[i];
        }
        b.setItems(items, (d, which) -> onChosen.accept(which));
        b.setNegativeButton(LocaleController.getString(R.string.Cancel), null);
        fragment.showDialog(b.create());
    }
}
