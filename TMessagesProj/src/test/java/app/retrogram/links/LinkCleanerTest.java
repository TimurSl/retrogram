package app.retrogram.links;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

public class LinkCleanerTest {

    @Test
    public void dropsGlobalTrackingKeysAndKeepsTheRest() {
        assertEquals("https://example.com/a?id=5&page=2#top",
                LinkCleaner.cleanUrl("https://example.com/a?utm_source=tg&id=5&fbclid=XYZ&page=2&utm_medium=social#top"));
        assertEquals("https://example.com/a",
                LinkCleaner.cleanUrl("https://example.com/a?utm_source=tg&UTM_CAMPAIGN=x"));
        assertEquals("https://example.com/a#frag", LinkCleaner.cleanUrl("https://example.com/a?gclid=1#frag"));
    }

    @Test
    public void untouchedLinksAreReturnedAsIs() {
        String url = "https://example.com/search?q=utm_source&s=1";
        assertSame(url, LinkCleaner.cleanUrl(url));
        String noQuery = "https://example.com/path";
        assertSame(noQuery, LinkCleaner.cleanUrl(noQuery));
        assertEquals("ftp://example.com/?utm_source=x", LinkCleaner.cleanUrl("ftp://example.com/?utm_source=x"));
        assertNull(LinkCleaner.cleanUrl(null));
    }

    @Test
    public void hostSpecificKeysOnlyOnTheirHosts() {
        // YouTube: si goes, the start time stays
        assertEquals("https://youtu.be/dQw4w9WgXcQ?t=42", LinkCleaner.cleanUrl("https://youtu.be/dQw4w9WgXcQ?si=AbC123&t=42"));
        assertEquals("https://www.youtube.com/watch?v=abc", LinkCleaner.cleanUrl("https://www.youtube.com/watch?v=abc&feature=shared&si=q"));
        assertEquals("https://open.spotify.com/track/1", LinkCleaner.cleanUrl("https://open.spotify.com/track/1?si=9f"));
        assertEquals("https://x.com/user/status/123", LinkCleaner.cleanUrl("https://x.com/user/status/123?s=20&t=abc"));
        // "s" and "t" mean something else elsewhere
        assertEquals("https://example.com/?s=20&t=abc", LinkCleaner.cleanUrl("https://example.com/?s=20&t=abc"));
        assertEquals("https://www.amazon.de/dp/B0001?psc=1",
                LinkCleaner.cleanUrl("https://www.amazon.de/dp/B0001?pd_rd_w=x&pf_rd_p=y&psc=1&ref_=z&qid=1"));
        assertEquals("https://www.tiktok.com/@a/video/1",
                LinkCleaner.cleanUrl("https://www.tiktok.com/@a/video/1?_r=1&_t=8x&is_from_webapp=1&sender_device=pc"));
    }

    @Test
    public void unwrapsRedirects() {
        assertEquals("https://example.com/page?a=1",
                LinkCleaner.cleanUrl("https://l.facebook.com/l.php?u=https%3A%2F%2Fexample.com%2Fpage%3Fa%3D1%26utm_source%3Dfb&h=AT0"));
        assertEquals("https://example.org/x",
                LinkCleaner.cleanUrl("https://www.google.com/url?sa=t&url=https%3A%2F%2Fexample.org%2Fx&ved=2a"));
        assertEquals("https://example.org/",
                LinkCleaner.cleanUrl("https://www.youtube.com/redirect?event=video_description&q=https%3A%2F%2Fexample.org%2F&v=1"));
        assertEquals("https://example.net/a", LinkCleaner.cleanUrl("https://vk.com/away.php?to=https%3A%2F%2Fexample.net%2Fa&cc_key="));
        assertEquals("https://example.net/b", LinkCleaner.cleanUrl("https://href.li/?https://example.net/b"));
        // nested: google wrapping facebook
        assertEquals("https://example.com/",
                LinkCleaner.cleanUrl("https://www.google.com/url?q=" + "https%3A%2F%2Fl.facebook.com%2Fl.php%3Fu%3Dhttps%253A%252F%252Fexample.com%252F"));
    }

    @Test
    public void doesNotUnwrapToNonHttpOrUnknownRedirects() {
        String js = "https://l.facebook.com/l.php?u=javascript%3Aalert(1)";
        assertEquals(js, LinkCleaner.cleanUrl(js));
        String other = "https://example.com/redirect?url=https%3A%2F%2Fevil.example";
        assertEquals(other, LinkCleaner.cleanUrl(other));
        String shortLink = "https://t.co/abc123";
        assertSame(shortLink, LinkCleaner.cleanUrl(shortLink));
        // path must match: facebook.com itself is not a redirect
        String fb = "https://www.facebook.com/l.php?u=https%3A%2F%2Fexample.com";
        assertEquals(fb, LinkCleaner.cleanUrl(fb));
    }

    @Test
    public void cleansEveryLinkInText() {
        String text = "Look (https://youtu.be/x?si=1) and https://example.com/?utm_source=a&id=2. Also https://example.com/plain!";
        assertEquals("Look (https://youtu.be/x) and https://example.com/?id=2. Also https://example.com/plain!",
                LinkCleaner.cleanText(text));
        assertSame("no links here", LinkCleaner.cleanText("no links here"));
    }

    @Test
    public void trailingPunctuationAndBrackets() {
        String t = "see https://en.wikipedia.org/wiki/Foo_(bar), ok";
        int start = t.indexOf("https");
        assertEquals("https://en.wikipedia.org/wiki/Foo_(bar)".length() + start,
                LinkCleaner.trimEnd(t, start, t.indexOf(", ok") + 1));
        assertEquals("(https://example.com/?a=1)", LinkCleaner.cleanText("(https://example.com/?a=1&fbclid=2)"));
    }

    @Test
    public void findChangesReportsPositions() {
        String text = "a https://example.com/?fbclid=1 b";
        java.util.List<LinkCleaner.Replacement> changes = LinkCleaner.findChanges(text, LinkCleaner::cleanUrl);
        assertEquals(1, changes.size());
        assertEquals(2, changes.get(0).start);
        assertEquals(text.indexOf(" b"), changes.get(0).end);
        assertEquals("https://example.com/", changes.get(0).replacement);
    }

    @Test
    public void previewRewritesOnlyXPosts() {
        assertEquals("https://fixupx.com/user/status/123?s=20", LinkCleaner.previewUrl("https://x.com/user/status/123?s=20"));
        assertEquals("https://fixupx.com/user/status/1", LinkCleaner.previewUrl("https://mobile.twitter.com/user/status/1"));
        assertEquals("https://x.com/user", LinkCleaner.previewUrl("https://x.com/user"));
        assertEquals("https://example.com/user/status/1", LinkCleaner.previewUrl("https://example.com/user/status/1"));
        assertEquals("look https://fixupx.com/a/status/9 now", LinkCleaner.previewText("look https://twitter.com/a/status/9 now"));
    }
}
