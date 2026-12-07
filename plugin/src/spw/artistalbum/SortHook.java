package spw.artistalbum;

import com.xuncorp.spw.workshop.api.hook.MethodHook;
import com.xuncorp.spw.workshop.api.hook.MethodHookParam;

import java.util.List;
import java.util.Map;

/**
 * Hook on the app's section sorter (ascending and descending variant).
 *
 * <p>The host hook engine cannot replace a return value in Salt Player for Windows 1.2.0: its
 * ByteBuddy advice only honours the "skip original" flag and discards the frame result,
 * so a skip returns the JVM default (null). The after() hook, however, receives the real
 * returned object, so we can re-sort the section lists inside it.</p>
 *
 * <p>Two phases: before() re-sorts the sorter's own input so the app's grouping sees an
 * already ordered list, and after() re-sorts every section list again, because the app
 * re-sorts each section with a raw-artist comparator and would otherwise split albums
 * whose tracks are credited differently.</p>
 *
 * <p>Each host sorter method (ascending/descending) owns its own hook instance, so the
 * direction inferred by after() is remembered per instance and applied by the next
 * before() call. The keys built by before() are cached on the current thread and reused
 * by after() to avoid a second full reflection pass.</p>
 */
final class SortHook extends MethodHook {
    private final String methodName;
    /** Leading-artist direction of this sorter method; inferred from the section keys. */
    private volatile Boolean cachedArtistDesc;
    private int calls;
    private int mutated;
    private int sections;
    private int reordered;
    private int immutable;
    private int errors;

    SortHook(String methodName) {
        this.methodName = methodName;
    }

    @Override
    public void before(MethodHookParam param) {
        // Also protects against the previous invocation's original method having thrown
        // before after() could run its cleanup.
        TrackOrder.clearCachedKeys();
        if (!Settings.enabled()) return;
        Order order = Order.capture();
        Boolean cachedDesc = cachedArtistDesc;
        if (cachedDesc != null) order = order.withArtistDesc(cachedDesc);

        Object[] args = param.getArgs();
        if (args == null || args.length < 2) return;
        Object input = args[0];
        if (!(input instanceof List) || !TrackOrder.isArtistSort(args[1])) return;

        List<?> tracks = (List<?>) input;
        int size = tracks.size();
        if (size < 2) return;

        int call = ++calls;
        boolean changed;
        try {
            changed = TrackOrder.sortInputInPlace(tracks, order);
        } catch (UnsupportedOperationException e) {
            if (immutable++ < 3) {
                Log.i("artist input is not mutable on " + methodName + ": " + tracks.getClass().getName());
            }
            return;
        } catch (Throwable t) {
            if (errors++ < 5) Log.e("artist input sort failed on " + methodName, t);
            return;
        }
        if (changed) mutated++;

        if (call <= 8 || call % 50 == 0) {
            Log.i("artist input #" + call + " method=" + methodName
                    + " tracks=" + size
                    + " changed=" + changed + " changedTotal=" + mutated
                    + " " + order
                    + " head=" + sample(tracks));
        }
    }

    @Override
    public void after(MethodHookParam param) {
        try {
            if (!Settings.enabled()) return;
            Object[] args = param.getArgs();
            if (args == null || args.length < 2 || !TrackOrder.isArtistSort(args[1])) return;
            Object result = param.getResult();
            if (!(result instanceof Map)) return;
            Map<?, ?> map = (Map<?, ?>) result;
            if (map.isEmpty()) return;

            Order order = Order.capture();
            Boolean inferred = TrackOrder.inferArtistDesc(map);
            if (inferred != null) cachedArtistDesc = inferred;
            boolean desc = inferred != null ? inferred : Boolean.TRUE.equals(cachedArtistDesc);
            order = order.withArtistDesc(desc);

            int call = ++sections;
            boolean changed;
            try {
                changed = TrackOrder.sortGroupsInPlace(map, order);
            } catch (UnsupportedOperationException e) {
                if (immutable++ < 3) {
                    Log.i("artist sections are not mutable on " + methodName + ": " + map.getClass().getName());
                }
                return;
            } catch (Throwable t) {
                if (errors++ < 5) Log.e("artist section sort failed on " + methodName, t);
                return;
            }
            if (changed) reordered++;

            if (call <= 8 || call % 50 == 0) {
                Log.i("artist sections #" + call + " method=" + methodName
                        + " groups=" + map.size()
                        + " changed=" + changed + " changedTotal=" + reordered
                        + " desc=" + desc
                        + " " + order);
            }
        } finally {
            // Never keep Track references on a pooled thread.
            TrackOrder.clearCachedKeys();
        }
    }

    /** Compact "artist|album|number" listing of the first entries, for diagnostics. */
    private static String sample(List<?> tracks) {
        TrackAccess access = TrackAccess.ensure(tracks.isEmpty() ? null : tracks.get(0));
        if (access == null) return "[]";
        StringBuilder sb = new StringBuilder("[");
        for (int i = 0; i < tracks.size() && i < 8; i++) {
            Object track = tracks.get(i);
            if (i > 0) sb.append(", ");
            sb.append(access.artist(track)).append('|').append(access.album(track)).append('|').append(access.number(track));
        }
        if (tracks.size() > 8) sb.append(", ...(").append(tracks.size()).append(')');
        return sb.append(']').toString();
    }
}
