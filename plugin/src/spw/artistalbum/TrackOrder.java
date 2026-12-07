package spw.artistalbum;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Re-orders the track lists produced by the app's section sorter.
 *
 * <p>The host groups tracks by the pinyin initial of each track's raw {@code artist} and
 * then stable-sorts every section with a raw-artist-only comparator, which splits albums
 * whose tracks are credited differently. This class gives an album one
 * <em>base artist</em> and re-sorts both the caller's input list (before the host groups
 * it) and the returned section lists (after the host sorted them).</p>
 *
 * <p>Behaviour notes:</p>
 * <ul>
 *   <li>The leading-artist direction follows the host's ascending/descending sorter
 *       ({@link #inferArtistDesc}); album year, album name, track number and title keep
 *       the module's own order.</li>
 *   <li>Collaboration detection is word-boundary based: only explicit separators
 *       ({@code / \ &amp; , 、 ， · ; ； ×}) or whitespace-delimited connectors
 *       ({@code feat. ft. featuring with vs. x}) split credits. A shared character prefix
 *       such as {@code Queen} / {@code Queensrÿche} is not a collaboration.</li>
 *   <li>A base artist is usable only when the library contains that base as a solo
 *       credit or at least two different collaboration credits for it
 *       ({@link #knownBases}); a single fixed credit that happens to contain a slash
 *       (e.g. {@code +α/あるふぁきゅん。/猫アレルギー}) is kept whole.</li>
 *   <li>The album-artist tag is honoured only when the raw credit is a collaboration of
 *       that artist; {@code Various Artists} style compilation tags are ignored.</li>
 *   <li>Identity keys are {@code idNorm} based, pinyin is only used for ordering, so
 *       homophone albums such as {@code 十年} / {@code 拾年} stay separate.</li>
 *   <li>Keys computed by before() are reused by after() through a {@link ThreadLocal}.</li>
 * </ul>
 */
final class TrackOrder {
    /** Separator that cannot occur in an artist/album name; used inside the album block key. */
    private static final char BLOCK_SEPARATOR = '\u0000';

    /** Explicit collaboration separators. A plain space and '-' are deliberately not separators. */
    private static final char[] EXPLICIT_SEPARATORS = {
            '/', '\\', '&', ',', '、', '，', '·', ';', '；', '×'
    };

    /** Whitespace-delimited collaboration connectors, matched on the idNorm-ed strings. */
    private static final String[] CONNECTORS = {
            "feat.", "feat", "ft.", "ft", "featuring", "with", "vs.", "vs", "x"
    };

    /** Keys built by before() for the matching after() call on the same thread. */
    private static final ThreadLocal<IdentityHashMap<Object, Key>> KEY_CACHE = new ThreadLocal<>();

    private TrackOrder() {
    }

    static boolean isArtistSort(Object sortType) {
        if (!(sortType instanceof Enum)) return false;
        try {
            return "Artist".equals(((Enum<?>) sortType).name());
        } catch (Throwable t) {
            return false;
        }
    }

    /** Drops the keys cached for the previous sort; called by before(), after()'s finally. */
    static void clearCachedKeys() {
        KEY_CACHE.remove();
    }

    /**
     * Sorts the caller's own track list in place, honouring the snapshot taken by the caller.
     * The generated keys are cached for the matching {@link #sortGroupsInPlace} call.
     *
     * @return {@code true} when the order actually changed.
     */
    static boolean sortInputInPlace(List<?> list, Order order) {
        clearCachedKeys();
        if (list == null || list.size() < 2) return false;
        if (isSnapshotList(list)) return false;
        Order effective = order == null ? Order.defaults() : order;

        @SuppressWarnings("unchecked")
        List<Object> target = (List<Object>) list;
        IdentityHashMap<Object, Key> keys = plan(target);
        if (keys == null) return false;

        Object[] before = target.toArray();
        target.sort((a, b) -> compare(keys.get(a), keys.get(b), effective));
        KEY_CACHE.set(keys);
        return changed(before, target);
    }

    /**
     * Re-sorts every list of the sorter's result map in place. The host runs a stable
     * "raw artist only" comparator inside every section right after our before() hook, so
     * the section lists it returns are no longer album-aware; sorting them here (before the
     * caller can observe the map) restores the intended order.
     *
     * <p>When before() computed the keys for the very same track objects, they are reused;
     * otherwise the keys are rebuilt from the section contents.</p>
     *
     * @return {@code true} when at least one list changed.
     */
    static boolean sortGroupsInPlace(Map<?, ?> result, Order order) {
        if (result == null || result.isEmpty()) return false;
        Order effective = order == null ? Order.defaults() : order;

        List<List<Object>> groups = new ArrayList<>();
        List<Object> all = new ArrayList<>();
        for (Map.Entry<?, ?> entry : result.entrySet()) {
            Object value = entry.getValue();
            if (!(value instanceof List)) continue;
            List<?> raw = (List<?>) value;
            if (raw.size() < 2 || isSnapshotList(raw)) continue;
            @SuppressWarnings("unchecked")
            List<Object> group = (List<Object>) raw;
            groups.add(group);
            all.addAll(group);
        }
        if (groups.isEmpty()) return false;

        IdentityHashMap<Object, Key> reused = cachedKeysFor(all);
        final IdentityHashMap<Object, Key> keys = reused != null ? reused : plan(all);
        if (keys == null) return false;

        boolean changed = false;
        for (List<Object> group : groups) {
            Object[] before = group.toArray();
            try {
                group.sort((a, b) -> compare(keys.get(a), keys.get(b), effective));
            } catch (UnsupportedOperationException e) {
                continue;
            }
            if (changed(before, group)) changed = true;
        }
        return changed;
    }

    /** The before() keys when they cover every member of {@code tracks}, else {@code null}. */
    private static IdentityHashMap<Object, Key> cachedKeysFor(List<Object> tracks) {
        IdentityHashMap<Object, Key> cached = KEY_CACHE.get();
        if (cached == null) return null;
        for (Object track : tracks) {
            if (track != null && !cached.containsKey(track)) return null;
        }
        return cached;
    }

    // ---------------------------------------------------------------- plan

    /**
     * One pass over the tracks: collect the base-artist candidates and every raw credit,
     * decide which base artists are real (solo credit or at least two collaboration
     * credits), then derive the leading artist, the album identity block and the earliest
     * album year for every track.
     */
    private static IdentityHashMap<Object, Key> plan(List<?> tracks) {
        Object sample = null;
        for (Object track : tracks) {
            if (track != null) {
                sample = track;
                break;
            }
        }
        TrackAccess access = TrackAccess.ensure(sample);
        if (access == null) return null;

        int size = tracks.size();
        String[] rawArtistIds = new String[size];
        String[] albumArtistIds = new String[size];
        String[] albums = new String[size];
        String[] titles = new String[size];
        String[] primaryIds = new String[size];
        int[] numbers = new int[size];
        int[] years = new int[size];

        Set<String> allRawArtists = new HashSet<>(Math.max(8, size));
        Map<String, Set<String>> variantsByPrimary = new HashMap<>(Math.max(8, size));
        for (int i = 0; i < size; i++) {
            Object track = tracks.get(i);
            if (track == null) continue;
            String rawArtistId = idNorm(access.artist(track));
            rawArtistIds[i] = rawArtistId;
            albumArtistIds[i] = idNorm(access.albumArtist(track));
            albums[i] = access.album(track);
            titles[i] = access.title(track);
            numbers[i] = access.number(track);
            years[i] = access.year(track);
            if (rawArtistId.isEmpty()) continue;
            allRawArtists.add(rawArtistId);
            String primary = primaryArtist(rawArtistId);
            primaryIds[i] = primary;
            if (!primary.isEmpty()) {
                variantsByPrimary.computeIfAbsent(primary, k -> new HashSet<>(4)).add(rawArtistId);
            }
        }

        Set<String> knownBases = new HashSet<>();
        for (Map.Entry<String, Set<String>> entry : variantsByPrimary.entrySet()) {
            if (allRawArtists.contains(entry.getKey()) || entry.getValue().size() >= 2) {
                knownBases.add(entry.getKey());
            }
        }

        String[] leadingIds = new String[size];
        String[] blockKeys = new String[size];
        Map<String, Integer> albumYears = new HashMap<>(Math.max(8, size * 2));
        for (int i = 0; i < size; i++) {
            if (rawArtistIds[i] == null) continue;
            String rawArtistId = rawArtistIds[i];
            String albumArtistId = albumArtistIds[i];
            String leading;
            if (!albumArtistId.isEmpty() && isCollaboratorOf(rawArtistId, albumArtistId)) {
                leading = albumArtistId;
            } else {
                String primary = primaryIds[i] != null ? primaryIds[i] : primaryArtist(rawArtistId);
                leading = !primary.isEmpty() && knownBases.contains(primary) ? primary : rawArtistId;
            }
            leadingIds[i] = leading;
            blockKeys[i] = leading + BLOCK_SEPARATOR + idNorm(albums[i]);
            int year = years[i];
            if (year <= 0) continue;
            Integer existing = albumYears.get(blockKeys[i]);
            if (existing == null || year < existing) albumYears.put(blockKeys[i], year);
        }

        IdentityHashMap<Object, Key> keys = new IdentityHashMap<>(Math.max(16, size * 2));
        for (int i = 0; i < size; i++) {
            Object track = tracks.get(i);
            if (track == null) continue;
            Integer year = albumYears.get(blockKeys[i]);
            keys.put(track, new Key(leadingIds[i], rawArtistIds[i],
                    idNorm(albums[i]), albums[i],
                    idNorm(titles[i]), titles[i],
                    numbers[i], year == null ? 0 : year));
        }
        return keys;
    }

    // ---------------------------------------------------------------- collaboration rules

    /** Identity normalization: trim + lower-case only; pinyin must never be used here. */
    static String idNorm(String s) {
        return s == null ? "" : s.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * The base artist of a raw (idNorm-ed) credit: the text before the earliest collaboration
     * separator, or the whole credit when that text would be empty.
     */
    static String primaryArtist(String rawArtistId) {
        if (rawArtistId == null || rawArtistId.isEmpty()) return rawArtistId == null ? "" : rawArtistId;
        int index = separatorIndex(rawArtistId);
        if (index < 0) return rawArtistId;
        String base = rawArtistId.substring(0, index).trim();
        return base.isEmpty() ? rawArtistId : base;
    }

    /**
     * True when {@code fullArtistId} is {@code candidateBaseId} itself or a collaboration
     * credit that starts with it at a word boundary (an explicit separator or a
     * whitespace-delimited connector followed by real content).
     */
    static boolean isCollaboratorOf(String fullArtistId, String candidateBaseId) {
        if (fullArtistId == null || candidateBaseId == null) return false;
        if (fullArtistId.isEmpty() || candidateBaseId.isEmpty()) return false;
        if (fullArtistId.equals(candidateBaseId)) return true;
        if (!fullArtistId.startsWith(candidateBaseId)) return false;
        String rest = fullArtistId.substring(candidateBaseId.length());

        int i = 0;
        while (i < rest.length() && Character.isWhitespace(rest.charAt(i))) i++;
        if (i < rest.length() && isExplicitSeparator(rest.charAt(i))) {
            return !rest.substring(i + 1).trim().isEmpty();
        }
        if (i > 0) {
            for (String connector : CONNECTORS) {
                if (!rest.startsWith(connector, i)) continue;
                int after = i + connector.length();
                if (after < rest.length()
                        && Character.isWhitespace(rest.charAt(after))
                        && !rest.substring(after).trim().isEmpty()) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Earliest index of an explicit separator or of a whitespace-delimited connector. */
    private static int separatorIndex(String s) {
        int length = s.length();
        for (int i = 0; i < length; i++) {
            char c = s.charAt(i);
            if (isExplicitSeparator(c)) return i;
            if (!Character.isWhitespace(c)) continue;
            int j = i;
            while (j < length && Character.isWhitespace(s.charAt(j))) j++;
            if (j >= length) return -1;
            for (String connector : CONNECTORS) {
                if (!s.startsWith(connector, j)) continue;
                int after = j + connector.length();
                if (after < length && Character.isWhitespace(s.charAt(after))) return i;
            }
        }
        return -1;
    }

    private static boolean isExplicitSeparator(char c) {
        for (char separator : EXPLICIT_SEPARATORS) {
            if (c == separator) return true;
        }
        return false;
    }

    // ---------------------------------------------------------------- order

    /** leading artist -> (year | album name) -> album -> track number/title, honouring the snapshot. */
    private static int compare(Key a, Key b, Order order) {
        if (a == b) return 0;
        if (a == null) return 1;
        if (b == null) return -1;

        // The empty-artist bucket always stays last, in both directions.
        int c = Boolean.compare(a.artistEmpty, b.artistEmpty);
        if (c != 0) return c;
        c = a.artistPinyin.compareTo(b.artistPinyin);
        if (c == 0) c = a.artistId.compareTo(b.artistId);
        if (c != 0) return order.artistDesc ? -c : c;

        if (Settings.MODE_NAME_ONLY.equals(order.mode)) {
            c = compareAlbum(a, b);
        } else if (Settings.MODE_NAME_THEN_YEAR.equals(order.mode)) {
            c = compareAlbum(a, b);
            if (c == 0) c = compareYear(a, b, order);
        } else {
            c = compareYear(a, b, order);
            if (c == 0) c = compareAlbum(a, b);
        }
        if (c != 0) return c;

        if (order.byTitle()) {
            c = compareTitle(a, b);
            if (c != 0) return c;
            c = Integer.compare(a.number, b.number);
            if (c != 0) return c;
        } else {
            c = Integer.compare(a.number, b.number);
            if (c != 0) return c;
            c = compareTitle(a, b);
            if (c != 0) return c;
        }
        return a.rawArtistId.compareTo(b.rawArtistId);
    }

    private static int compareYear(Key a, Key b, Order order) {
        if (a.unknownYear != b.unknownYear) {
            int unknown = order.unknownYearLast ? 1 : -1;
            return a.unknownYear ? unknown : -unknown;
        }
        return order.yearDesc
                ? Integer.compare(b.albumYear, a.albumYear)
                : Integer.compare(a.albumYear, b.albumYear);
    }

    private static int compareAlbum(Key a, Key b) {
        int c = Boolean.compare(a.albumEmpty, b.albumEmpty);
        if (c != 0) return c;
        c = a.albumPinyin.compareTo(b.albumPinyin);
        return c != 0 ? c : a.albumId.compareTo(b.albumId);
    }

    private static int compareTitle(Key a, Key b) {
        int c = a.titlePinyin.compareTo(b.titlePinyin);
        return c != 0 ? c : a.titleId.compareTo(b.titleId);
    }

    // ---------------------------------------------------------------- direction inference

    /**
     * Infers the host's leading-artist direction from the section keys of the result map:
     * the host's own slot order is ascending {@code 0..9 A..Z #} (rank 0..36) and descending
     * the reverse. The first adjacent pair of valid section keys decides. When fewer than
     * two valid keys exist, the section contents are used as a fallback: the first adjacent
     * pair of different raw-artist pinyins decides. Returns {@code null} when undecidable.
     */
    static Boolean inferArtistDesc(Map<?, ?> result) {
        if (result == null || result.isEmpty()) return null;
        int validKeys = 0;
        int previousRank = Integer.MIN_VALUE;
        boolean havePrevious = false;
        for (Object key : result.keySet()) {
            int rank = sectionRank(key);
            if (rank < 0) continue;
            validKeys++;
            if (havePrevious && rank != previousRank) {
                return previousRank > rank ? Boolean.TRUE : Boolean.FALSE;
            }
            previousRank = rank;
            havePrevious = true;
        }
        if (validKeys >= 2) return null;

        for (Map.Entry<?, ?> entry : result.entrySet()) {
            Object value = entry.getValue();
            if (!(value instanceof List)) continue;
            List<?> list = (List<?>) value;
            TrackAccess access = TrackAccess.ensure(firstNonNull(list));
            if (access == null) continue;
            String previous = null;
            for (Object track : list) {
                if (track == null) continue;
                String current = Pinyin.norm(access.artist(track));
                if (previous != null && !previous.equals(current)) {
                    return previous.compareTo(current) > 0 ? Boolean.TRUE : Boolean.FALSE;
                }
                previous = current;
            }
        }
        return null;
    }

    /** Slot order of a section key ({@code Pinyin(char=Z)} or a single character), or -1. */
    static int sectionRank(Object key) {
        if (key == null) return -1;
        String s = String.valueOf(key);
        char ch;
        if (s.length() == 1) {
            ch = s.charAt(0);
        } else {
            int index = s.indexOf("char=");
            if (index < 0 || index + 5 >= s.length()) return -1;
            ch = s.charAt(index + 5);
        }
        if (ch >= '0' && ch <= '9') return ch - '0';
        if (ch >= 'A' && ch <= 'Z') return 10 + (ch - 'A');
        if (ch >= 'a' && ch <= 'z') return 10 + (Character.toUpperCase(ch) - 'A');
        if (ch == '#') return 36;
        return -1;
    }

    private static Object firstNonNull(List<?> list) {
        for (Object item : list) {
            if (item != null) return item;
        }
        return null;
    }

    private static boolean isSnapshotList(List<?> list) {
        return list.getClass().getName().contains("SnapshotStateList");
    }

    private static boolean changed(Object[] before, List<Object> after) {
        for (int i = 0; i < before.length; i++) {
            if (before[i] != after.get(i)) return true;
        }
        return false;
    }

    private static final class Key {
        final String artistId;
        final String artistPinyin;
        final String rawArtistId;
        final String albumId;
        final String albumPinyin;
        final String titleId;
        final String titlePinyin;
        final int number;
        final int albumYear;
        final boolean unknownYear;
        final boolean artistEmpty;
        final boolean albumEmpty;

        Key(String artistId, String rawArtistId, String albumId, String rawAlbum,
            String titleId, String rawTitle, int number, int albumYear) {
            this.artistId = artistId == null ? "" : artistId;
            this.artistPinyin = Pinyin.norm(this.artistId);
            this.rawArtistId = rawArtistId == null ? "" : rawArtistId;
            this.albumId = albumId == null ? "" : albumId;
            this.albumPinyin = Pinyin.norm(rawAlbum);
            this.titleId = titleId == null ? "" : titleId;
            this.titlePinyin = Pinyin.norm(rawTitle);
            this.number = number;
            this.albumYear = Math.max(albumYear, 0);
            this.unknownYear = albumYear <= 0;
            this.artistEmpty = this.artistId.isEmpty();
            this.albumEmpty = this.albumId.isEmpty();
        }
    }
}
