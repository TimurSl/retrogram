package app.retrogram.links;

import java.io.UnsupportedEncodingException;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Offline link cleaning (feature seen in Inugram and Momogram, written here from their feature lists, no code copied):
 * <ul>
 *   <li>{@link #cleanUrl}: drops tracking query parameters ({@code utm_*}, {@code fbclid}, YouTube / Spotify {@code si},
 *       X {@code s} / {@code t}, ...) and unwraps known redirect links ({@code l.facebook.com/l.php?u=},
 *       {@code google.com/url?q=}, {@code youtube.com/redirect?q=}, {@code vk.com/away.php?to=}, ...).</li>
 *   <li>{@link #cleanText}: the same for every {@code http(s)://} link inside a message.</li>
 *   <li>{@link #previewUrl}: rewrites X / Twitter post links to {@code fixupx.com} for the link preview only, so
 *       Telegram's preview shows the post (NagramX's "Fix link preview" switch, which otherwise relies on rules
 *       downloaded from NagramX's channel; Retrogram does not download those by default).</li>
 * </ul>
 * Pure Java: no Android types, so it runs in plain JUnit. Nothing is fetched: a short link such as {@code t.co/...} is
 * left as it is, because resolving it would mean asking its server.
 */
public final class LinkCleaner {

    private LinkCleaner() {
    }

    /** Dropped on every host. */
    private static final Set<String> GLOBAL_KEYS = new HashSet<>(Arrays.asList(
            "fbclid", "gclid", "gclsrc", "dclid", "gbraid", "wbraid", "msclkid", "mc_cid", "mc_eid", "yclid", "ysclid",
            "_openstat", "igshid", "igsh", "ttclid", "twclid", "li_fat_id", "mkt_tok", "_hsenc", "_hsmi", "__hssc",
            "__hstc", "__hsfp", "hsctatracking", "oly_anon_id", "oly_enc_id", "rb_clickid", "s_cid", "vero_conv",
            "vero_id", "wickedid", "_branch_match_id", "_branch_referrer", "epik", "srsltid", "mibextid"));

    /** Dropped on every host when the key starts with one of these. */
    private static final String[] GLOBAL_PREFIXES = {"utm_", "pk_campaign", "pk_kwd", "pk_source", "pk_medium"};

    private static final class HostRule {
        final String[] hosts;
        final Set<String> keys;
        final String[] prefixes;

        HostRule(String[] hosts, String[] keys, String... prefixes) {
            this.hosts = hosts;
            this.keys = new HashSet<>(Arrays.asList(keys));
            this.prefixes = prefixes;
        }

        boolean matches(String host) {
            for (String h : hosts) {
                if (h.endsWith(".")) {
                    // "amazon." = any amazon.<tld>, with or without subdomains
                    if (host.startsWith(h) || host.contains("." + h)) {
                        return true;
                    }
                } else if (host.equals(h) || host.endsWith("." + h)) {
                    return true;
                }
            }
            return false;
        }

        boolean drops(String key) {
            if (keys.contains(key)) {
                return true;
            }
            for (String p : prefixes) {
                if (key.startsWith(p)) {
                    return true;
                }
            }
            return false;
        }
    }

    private static final HostRule[] HOST_RULES = {
            // the "t" (start time) parameter of YouTube links is kept on purpose
            new HostRule(new String[]{"youtube.com", "youtu.be"}, new String[]{"si", "feature", "pp"}),
            new HostRule(new String[]{"spotify.com"}, new String[]{"si", "nd", "context"}),
            new HostRule(new String[]{"x.com", "twitter.com"}, new String[]{"s", "t", "ref_src", "ref_url"}),
            new HostRule(new String[]{"instagram.com"}, new String[]{"img_index"}),
            new HostRule(new String[]{"tiktok.com"}, new String[]{"_r", "_t", "is_from_webapp", "sender_device",
                    "sender_web_id", "share_app_id", "share_link_id", "social_sharing", "tt_from", "u_code", "preview_pb",
                    "timestamp", "user_id", "sec_user_id", "checksum", "share_item_id", "is_copy_url", "web_id"}),
            new HostRule(new String[]{"reddit.com"}, new String[]{"share_id", "rdt", "ref", "ref_source"}),
            new HostRule(new String[]{"facebook.com"}, new String[]{"rdid", "sfnsn", "share_url", "__tn__", "__cft__[0]"}),
            new HostRule(new String[]{"amazon."}, new String[]{"ref_", "qid", "sr", "sprefix", "crid", "dib", "dib_tag",
                    "_encoding", "linkcode", "linkid", "content-id"}, "pd_rd_", "pf_rd_"),
            new HostRule(new String[]{"aliexpress.com", "aliexpress.ru"}, new String[]{"spm", "scm", "algo_pvid",
                    "algo_exp_id", "pvid", "pdp_npi", "pdp_ext_f", "sourcetype", "gatewayadapt", "_randl_shipto"}),
            new HostRule(new String[]{"linkedin.com"}, new String[]{"trk", "trackingid", "lipi", "refid", "midtoken",
                    "midsig", "eid", "otptoken", "trkemail"}),
            new HostRule(new String[]{"music.apple.com", "podcasts.apple.com"}, new String[]{"uo", "at", "ct", "itsct", "itscg", "ls"}),
            new HostRule(new String[]{"medium.com"}, new String[]{"source", "sk"}),
    };

    /** Redirect hosts: host (exact or subdomain), path prefix ("" = any), query key holding the target ("" = whole query). */
    private static final String[][] REDIRECTS = {
            {"l.facebook.com", "/l.php", "u"},
            {"lm.facebook.com", "/l.php", "u"},
            {"l.instagram.com", "", "u"},
            {"l.threads.net", "", "u"},
            {"l.threads.com", "", "u"},
            {"youtube.com", "/redirect", "q"},
            {"vk.com", "/away.php", "to"},
            {"vk.ru", "/away.php", "to"},
            {"t.umblr.com", "/redirect", "z"},
            {"steamcommunity.com", "/linkfilter", "url"},
            {"slack-redir.net", "/link", "url"},
            {"linkedin.com", "/redir/redirect", "url"},
            {"safelinks.protection.outlook.com", "", "url"},
            {"out.reddit.com", "", "url"},
            {"href.li", "", ""},
            {"away.vk.com", "", "to"},
            {"exit.sc", "", "url"},
            {"click.discord.com", "", "url"},
    };

    /** A link in text: http(s)://, up to whitespace or a character URLs do not contain. */
    private static final Pattern URL_IN_TEXT = Pattern.compile("(?i)\\bhttps?://[^\\s<>\"'`\\u00A0\\u2028\\u2029]+");

    private static final Pattern X_POST = Pattern.compile("(?i)^https?://(?:www\\.|mobile\\.)?(?:x|twitter)\\.com(/[^/?#]+/status/\\d+.*)$");

    // ---- one URL ------------------------------------------------------------------------------------------------

    /** The cleaned URL; {@code url} itself when nothing changes or it is not an http(s) link. */
    public static String cleanUrl(String url) {
        if (url == null) {
            return null;
        }
        String current = url;
        // a redirect may wrap another redirect; three levels is plenty
        for (int i = 0; i < 3; i++) {
            String target = unwrap(current);
            if (target == null) {
                break;
            }
            current = target;
        }
        return stripTracking(current);
    }

    /** The target of a known redirect link, or null when {@code url} is not one (or its target is not http(s)). */
    public static String unwrap(String url) {
        Parts p = Parts.parse(url);
        if (p == null || p.query == null) {
            return null;
        }
        String host = p.host();
        String path = p.path();
        for (String[] r : REDIRECTS) {
            if (!(host.equals(r[0]) || host.endsWith("." + r[0]))) {
                continue;
            }
            if (!r[1].isEmpty() && !path.toLowerCase(Locale.ROOT).startsWith(r[1])) {
                continue;
            }
            String target;
            if (r[2].isEmpty()) {
                target = decode(p.query);
            } else {
                target = null;
                for (String pair : p.query.split("&")) {
                    int eq = pair.indexOf('=');
                    String key = eq < 0 ? pair : pair.substring(0, eq);
                    if (key.equals(r[2]) && eq >= 0) {
                        target = decode(pair.substring(eq + 1));
                        break;
                    }
                }
            }
            if (target != null && isHttp(target)) {
                return target;
            }
        }
        // google.<tld>/url?q= or ?url=
        if ((host.startsWith("google.") || host.startsWith("www.google.")) && path.equals("/url")) {
            for (String pair : p.query.split("&")) {
                int eq = pair.indexOf('=');
                if (eq < 0) {
                    continue;
                }
                String key = pair.substring(0, eq);
                if (key.equals("q") || key.equals("url")) {
                    String target = decode(pair.substring(eq + 1));
                    if (isHttp(target)) {
                        return target;
                    }
                }
            }
        }
        return null;
    }

    /** {@code url} without tracking query parameters; the order of the rest and the #fragment are kept. */
    public static String stripTracking(String url) {
        Parts p = Parts.parse(url);
        if (p == null || p.query == null || p.query.isEmpty()) {
            return url;
        }
        String host = p.host();
        List<HostRule> rules = new ArrayList<>();
        for (HostRule rule : HOST_RULES) {
            if (rule.matches(host)) {
                rules.add(rule);
            }
        }
        StringBuilder kept = new StringBuilder();
        boolean removed = false;
        for (String pair : p.query.split("&", -1)) {
            if (pair.isEmpty()) {
                removed = true; // "a=1&&b=2" or a trailing "&"
                continue;
            }
            int eq = pair.indexOf('=');
            String key = decode(eq < 0 ? pair : pair.substring(0, eq)).toLowerCase(Locale.ROOT);
            if (dropsKey(key, rules)) {
                removed = true;
                continue;
            }
            if (kept.length() > 0) {
                kept.append('&');
            }
            kept.append(pair);
        }
        if (!removed) {
            return url;
        }
        String result = p.beforeQuery + (kept.length() > 0 ? "?" + kept : "");
        return p.fragment == null ? result : result + "#" + p.fragment;
    }

    private static boolean dropsKey(String key, List<HostRule> rules) {
        if (GLOBAL_KEYS.contains(key)) {
            return true;
        }
        for (String prefix : GLOBAL_PREFIXES) {
            if (key.startsWith(prefix)) {
                return true;
            }
        }
        for (HostRule rule : rules) {
            if (rule.drops(key)) {
                return true;
            }
        }
        return false;
    }

    /** The X / Twitter post link as a fixupx.com link (for the preview request), or {@code url} unchanged. */
    public static String previewUrl(String url) {
        if (url == null) {
            return null;
        }
        Matcher m = X_POST.matcher(url);
        return m.matches() ? "https://fixupx.com" + m.group(1) : url;
    }

    // ---- links inside text --------------------------------------------------------------------------------------

    /** A link found in text: {@code [start, end)} and its cleaned form. */
    public static final class Replacement {
        public final int start;
        public final int end;
        public final String original;
        public final String replacement;

        Replacement(int start, int end, String original, String replacement) {
            this.start = start;
            this.end = end;
            this.original = original;
            this.replacement = replacement;
        }
    }

    /** Every link in {@code text} that {@code cleaner} would change, in order. */
    public static List<Replacement> findChanges(CharSequence text, java.util.function.UnaryOperator<String> cleaner) {
        List<Replacement> result = new ArrayList<>();
        if (text == null || text.length() == 0) {
            return result;
        }
        Matcher m = URL_IN_TEXT.matcher(text);
        while (m.find()) {
            int start = m.start();
            int end = trimEnd(text, start, m.end());
            String original = text.subSequence(start, end).toString();
            String cleaned = cleaner.apply(original);
            if (cleaned != null && !cleaned.equals(original)) {
                result.add(new Replacement(start, end, original, cleaned));
            }
        }
        return result;
    }

    /** {@code text} with every link cleaned by {@link #cleanUrl}. */
    public static String cleanText(String text) {
        return apply(text, findChanges(text, LinkCleaner::cleanUrl));
    }

    /** {@code text} with every X / Twitter post link rewritten by {@link #previewUrl}. */
    public static String previewText(String text) {
        return apply(text, findChanges(text, LinkCleaner::previewUrl));
    }

    private static String apply(String text, List<Replacement> changes) {
        if (changes.isEmpty()) {
            return text;
        }
        StringBuilder sb = new StringBuilder(text);
        for (int i = changes.size() - 1; i >= 0; i--) {
            Replacement r = changes.get(i);
            sb.replace(r.start, r.end, r.replacement);
        }
        return sb.toString();
    }

    /** Leaves trailing sentence punctuation and an unbalanced closing bracket outside the link. */
    static int trimEnd(CharSequence text, int start, int end) {
        while (end > start) {
            char c = text.charAt(end - 1);
            if (c == '.' || c == ',' || c == '!' || c == '?' || c == ';' || c == ':' || c == '*' || c == '_' || c == '~') {
                end--;
            } else if (c == ')' || c == ']' || c == '}') {
                char open = c == ')' ? '(' : c == ']' ? '[' : '{';
                int balance = 0;
                for (int i = start; i < end; i++) {
                    char x = text.charAt(i);
                    if (x == open) {
                        balance++;
                    } else if (x == c) {
                        balance--;
                    }
                }
                if (balance < 0) {
                    end--;
                } else {
                    break;
                }
            } else {
                break;
            }
        }
        return end;
    }

    // ---- helpers ------------------------------------------------------------------------------------------------

    static boolean isHttp(String url) {
        if (url == null) {
            return false;
        }
        String lower = url.toLowerCase(Locale.ROOT);
        return (lower.startsWith("http://") || lower.startsWith("https://")) && lower.length() > 8;
    }

    private static String decode(String s) {
        try {
            return URLDecoder.decode(s, "UTF-8");
        } catch (IllegalArgumentException | UnsupportedEncodingException e) {
            return s;
        }
    }

    /** An http(s) URL split at '?' and '#', without normalising anything (the rest is kept byte for byte). */
    static final class Parts {
        final String beforeQuery;
        final String query;
        final String fragment;
        private final int authorityStart;

        private Parts(String beforeQuery, String query, String fragment, int authorityStart) {
            this.beforeQuery = beforeQuery;
            this.query = query;
            this.fragment = fragment;
            this.authorityStart = authorityStart;
        }

        static Parts parse(String url) {
            if (!isHttp(url)) {
                return null;
            }
            String rest = url;
            String fragment = null;
            int hash = rest.indexOf('#');
            if (hash >= 0) {
                fragment = rest.substring(hash + 1);
                rest = rest.substring(0, hash);
            }
            String query = null;
            int q = rest.indexOf('?');
            if (q >= 0) {
                query = rest.substring(q + 1);
                rest = rest.substring(0, q);
            }
            return new Parts(rest, query, fragment, rest.indexOf("://") + 3);
        }

        /** Lower-case host without user info, port or a leading "www."-style dot. */
        String host() {
            int slash = beforeQuery.indexOf('/', authorityStart);
            String authority = slash < 0 ? beforeQuery.substring(authorityStart) : beforeQuery.substring(authorityStart, slash);
            int at = authority.lastIndexOf('@');
            if (at >= 0) {
                authority = authority.substring(at + 1);
            }
            int colon = authority.indexOf(':');
            if (colon >= 0) {
                authority = authority.substring(0, colon);
            }
            return authority.toLowerCase(Locale.ROOT);
        }

        String path() {
            int slash = beforeQuery.indexOf('/', authorityStart);
            return slash < 0 ? "/" : beforeQuery.substring(slash);
        }
    }
}
