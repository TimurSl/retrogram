package app.retrogram.graph;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.function.ToLongFunction;

/**
 * An immutable, sorted set of dialog ids with an O(log n) {@link #contains(long)} that allocates nothing, so it can be
 * asked for every dialog while the chat list is sorted (WP 6.2). Stored as a comma-separated string. Pure Java.
 */
public final class DialogIdSet {

    public static final DialogIdSet EMPTY = new DialogIdSet(new long[0]);

    private final long[] ids;

    private DialogIdSet(long[] sortedUnique) {
        this.ids = sortedUnique;
    }

    public static DialogIdSet of(long... ids) {
        return fromArray(ids.clone());
    }

    public static DialogIdSet of(Collection<Long> ids) {
        long[] a = new long[ids.size()];
        int i = 0;
        for (Long id : ids) {
            a[i++] = id;
        }
        return fromArray(a);
    }

    private static DialogIdSet fromArray(long[] a) {
        int n = 0;
        for (long id : a) {
            if (id != 0) {
                a[n++] = id;
            }
        }
        long[] b = Arrays.copyOf(a, n);
        Arrays.sort(b);
        int u = 0;
        for (int i = 0; i < b.length; i++) {
            if (i == 0 || b[i] != b[i - 1]) {
                b[u++] = b[i];
            }
        }
        return u == 0 ? EMPTY : new DialogIdSet(Arrays.copyOf(b, u));
    }

    /** Parses a value made by {@link #serialize()}. Junk entries are skipped. */
    public static DialogIdSet parse(String s) {
        if (s == null || s.isEmpty()) {
            return EMPTY;
        }
        String[] parts = s.split(",");
        long[] a = new long[parts.length];
        int n = 0;
        for (String p : parts) {
            try {
                a[n++] = Long.parseLong(p.trim());
            } catch (NumberFormatException ignored) {
            }
        }
        return fromArray(Arrays.copyOf(a, n));
    }

    public String serialize() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ids.length; i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(ids[i]);
        }
        return sb.toString();
    }

    public boolean contains(long id) {
        return ids.length != 0 && Arrays.binarySearch(ids, id) >= 0;
    }

    public DialogIdSet with(long id) {
        if (id == 0 || contains(id)) {
            return this;
        }
        long[] a = Arrays.copyOf(ids, ids.length + 1);
        a[ids.length] = id;
        return fromArray(a);
    }

    public DialogIdSet without(long id) {
        if (!contains(id)) {
            return this;
        }
        long[] a = new long[ids.length - 1];
        int n = 0;
        for (long x : ids) {
            if (x != id) {
                a[n++] = x;
            }
        }
        return n == 0 ? EMPTY : new DialogIdSet(a);
    }

    public int size() {
        return ids.length;
    }

    public boolean isEmpty() {
        return ids.length == 0;
    }

    public long get(int index) {
        return ids[index];
    }

    public long[] toArray() {
        return ids.clone();
    }

    /**
     * [items] without those whose id is in this set: a new list when one is left out, otherwise [items] itself (no copy).
     * Null items are kept.
     */
    public <T> List<T> filterOut(List<T> items, ToLongFunction<T> idOf) {
        if (items == null || ids.length == 0) {
            return items;
        }
        ArrayList<T> out = null;
        for (int i = 0, n = items.size(); i < n; i++) {
            T item = items.get(i);
            boolean skip = item != null && contains(idOf.applyAsLong(item));
            if (skip && out == null) {
                out = new ArrayList<>(items.subList(0, i));
            } else if (!skip && out != null) {
                out.add(item);
            }
        }
        return out != null ? out : items;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof DialogIdSet && Arrays.equals(ids, ((DialogIdSet) o).ids);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(ids);
    }

    @Override
    public String toString() {
        return "DialogIdSet[" + serialize() + "]";
    }
}
