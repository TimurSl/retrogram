package app.retrogram;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

import java.util.Calendar;
import java.util.TimeZone;

public class RetroCopyFormatTest {

    @Test
    public void headers() {
        assertEquals("[12/5/26 2:29 AM] МАХІТО:", RetroCopyFormat.header("12/5/26 2:29 AM", "МАХІТО", null));
        assertEquals("[12/5/26 2:16 AM] mƎλvi ᗜˬᗜ in reply to (fih)rekketio.:",
                RetroCopyFormat.header("12/5/26 2:16 AM", "mƎλvi ᗜˬᗜ", "(fih)rekketio."));
    }

    @Test
    public void shortQuoteIsIsolated() {
        assertEquals("> ‎⁨просто повезло⁩", RetroCopyFormat.quoteLine("просто повезло"));
    }

    @Test
    public void quoteKeepsFirstLineOnly() {
        assertEquals("> ‎⁨Профессиональные команды забанили Чена сто девять раз из ста...",
                RetroCopyFormat.quoteLine("Профессиональные команды забанили Чена сто девять раз из ста\nи ещё строка"));
    }

    @Test
    public void longQuoteIsCut() {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < 30; i++) {
            text.append("word ");
        }
        String line = RetroCopyFormat.quoteLine(text.toString());
        String body = line.substring("> ‎⁨".length());
        assertEquals(true, body.endsWith("..."));
        assertEquals(true, body.length() <= RetroCopyFormat.QUOTE_MAX_LENGTH + 3);
    }

    @Test
    public void longQuoteDoesNotSplitEmoji() {
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < RetroCopyFormat.QUOTE_MAX_LENGTH - 1; i++) {
            text.append('a');
        }
        text.append("😀 more");
        String line = RetroCopyFormat.quoteLine(text.toString());
        assertEquals(false, line.contains("\uD83D..."));
    }

    @Test
    public void dateLikeDesktop() {
        Calendar c = Calendar.getInstance(TimeZone.getTimeZone("UTC"));
        c.clear();
        c.set(2026, Calendar.DECEMBER, 5, 1, 46);
        java.text.SimpleDateFormat f12 = RetroCopyFormat.dateFormat(false);
        f12.setTimeZone(TimeZone.getTimeZone("UTC"));
        assertEquals("12/5/26 1:46 AM", f12.format(c.getTime()));
        c.set(Calendar.HOUR_OF_DAY, 14);
        java.text.SimpleDateFormat f24 = RetroCopyFormat.dateFormat(true);
        f24.setTimeZone(TimeZone.getTimeZone("UTC"));
        assertEquals("12/5/26 14:46", f24.format(c.getTime()));
    }
}
