package spw.artistalbum;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.function.Function;

/**
 * Offline checks for the sort comparator: no host classes, no hooks.
 *
 * <p>Run by {@code python build_spmod.py --test}. Every scenario builds a shuffled list,
 * sorts it through the production entry point and inspects the resulting order.</p>
 */
public final class SortTest {
    private static int checks;
    private static int failures;

    public static void main(String[] args) {
        testAlbumOrderPerMode();
        testUnknownYearPlacement();
        testTrackOrderModes();
        testArtistContiguity();
        testEdgeCases();
        testChineseNames();
        testCollaborationAlbums();
        testAlbumArtistTag();
        testAlbumArtistTagIsPerTrack();
        testHostResortAfter();
        testNoCommonPrefixFallback();
        testStrayArtistDoesNotMoveAlbum();
        testDescendingSectionOrder();
        testWordBoundaryPrefixAndMultiCollabAlbums();
        testVariousArtistsTagDoesNotMisplaceInSection();
        testChineseHomophoneAlbumsStaySeparate();
        testLargeListWithNullsTotalOrder();
        System.out.println(checks + " checks, failures=" + failures);
        System.out.println(failures == 0 ? "PASS" : "FAIL");
        if (failures != 0) System.exit(1);
    }

    // ---------------------------------------------------------------- scenarios

    private static void testAlbumOrderPerMode() {
        assertAlbums("year_then_name asc", Order.of("year_then_name", false, true, "number"),
                "Alice", "[Zalbum, Aalbum]");
        assertAlbums("year_then_name desc", Order.of("year_then_name", true, true, "number"),
                "Alice", "[Aalbum, Zalbum]");
        assertAlbums("name_only", Order.of("name_only", false, true, "number"),
                "Alice", "[Aalbum, Zalbum]");
        assertAlbums("name_then_year", Order.of("name_then_year", false, true, "number"),
                "Alice", "[Aalbum, Zalbum]");
        assertAlbums("name_then_year desc year", Order.of("name_then_year", true, true, "number"),
                "Alice", "[Aalbum, Zalbum]");
    }

    private static void testUnknownYearPlacement() {
        List<FakeTrack> list = tracks(
                new FakeTrack("Dave", "Unknown", "u1", 1, 0),
                new FakeTrack("Dave", "Known", "k1", 1, 2010),
                new FakeTrack("Dave", "Known", "k2", 2, 2010));
        sort(list, Order.of("year_then_name", false, true, "number"));
        check("unknown year last", "[Known, Unknown]".equals(albumsOf(list, "Dave")));

        list = tracks(
                new FakeTrack("Dave", "Unknown", "u1", 1, 0),
                new FakeTrack("Dave", "Known", "k1", 1, 2010),
                new FakeTrack("Dave", "Known", "k2", 2, 2010));
        sort(list, Order.of("year_then_name", false, false, "number"));
        check("unknown year first", "[Unknown, Known]".equals(albumsOf(list, "Dave")));
    }

    private static void testTrackOrderModes() {
        List<FakeTrack> list = tracks(
                new FakeTrack("Mix", "Album", "zzz", 1, 2000),
                new FakeTrack("Mix", "Album", "aaa", 3, 2000),
                new FakeTrack("Mix", "Album", "mmm", 2, 2000));
        sort(list, Order.of("year_then_name", false, true, "number"));
        check("track order number", "1,2,3".equals(numbers(list)));

        list = tracks(
                new FakeTrack("Mix", "Album", "zzz", 1, 2000),
                new FakeTrack("Mix", "Album", "aaa", 3, 2000),
                new FakeTrack("Mix", "Album", "mmm", 2, 2000));
        sort(list, Order.of("year_then_name", false, true, "title"));
        check("track order title", "aaa,mmm,zzz".equals(titles(list)));

        // Missing track numbers fall through to the title.
        list = tracks(
                new FakeTrack("Mix", "Debut", "b", 0, 2000),
                new FakeTrack("Mix", "Debut", "a", 0, 2000));
        sort(list, Order.of("year_then_name", false, true, "number"));
        check("missing number falls back to title", "a,b".equals(titles(list)));
    }

    private static void testArtistContiguity() {
        List<FakeTrack> list = tracks(
                new FakeTrack("Zoe", "Mid", "m1", 1, 2015),
                new FakeTrack("Alice", "Zalbum", "z1", 1, 2001),
                new FakeTrack("Bob", "Beta", "b1", 1, 2012),
                new FakeTrack("Alice", "Aalbum", "a1", 1, 2020),
                new FakeTrack("Zoe", "Alpha", "q1", 1, 2010),
                new FakeTrack("Alice", "Zalbum", "z2", 2, 2001),
                new FakeTrack("Bob", "Beta", "b2", 2, 2012),
                new FakeTrack("Zoe", "Mid", "m2", 2, 2015));
        boolean changed = sort(list, Order.of("year_then_name", false, true, "number"));
        check("contiguity: list changed", changed);
        check("contiguity: albums never restart", albumsContiguous(list));
        check("contiguity: artists ascending", "[Alice, Bob, Zoe]".equals(artistsOf(list)));
    }

    private static void testEdgeCases() {
        check("empty list untouched", !sort(new ArrayList<>(), Order.defaults()));
        check("single track untouched", !sort(tracks(new FakeTrack("A", "B", "c", 1, 2000)), Order.defaults()));

        List<FakeTrack> withNull = tracks(
                new FakeTrack("A", "B", "c", 2, 2000),
                null,
                new FakeTrack("A", "B", "d", 1, 2000));
        try {
            sort(withNull, Order.defaults());
            check("null element tolerated", withNull.size() == 3);
        } catch (Throwable t) {
            check("null element tolerated (" + t + ")", false);
        }

        boolean threw = false;
        try {
            List<FakeTrack> immutable = List.of(
                    new FakeTrack("A", "B", "c", 2, 2000),
                    new FakeTrack("A", "B", "d", 1, 2000));
            TrackOrder.sortInputInPlace(immutable, Order.defaults());
        } catch (UnsupportedOperationException expected) {
            threw = true;
        }
        check("immutable list raises UnsupportedOperationException for SortHook to catch", threw);

        check("null order falls back to defaults", sort(tracks(
                new FakeTrack("A", "B", "c", 2, 2000),
                new FakeTrack("A", "B", "d", 1, 2000)), null));
    }

    private static void testChineseNames() {
        List<FakeTrack> list = tracks(
                new FakeTrack("张学友", "后", "三", 3, 1998),
                new FakeTrack("张学友", "前", "一", 1, 1995),
                new FakeTrack("张学友", "前", "二", 2, 1995));
        try {
            boolean changed = sort(list, Order.of("year_then_name", false, true, "number"));
            check("chinese sort does not throw", true);
            check("chinese sort keeps albums together", albumsContiguous(list));
            check("chinese sort reports change", changed);
        } catch (Throwable t) {
            check("chinese sort does not throw (" + t + ")", false);
        }
    }

    private static void testCollaborationAlbums() {
        List<FakeTrack> list = collaborationFixture();
        boolean changed = sort(list, Order.of("year_then_name", false, true, "number"));
        check("collab: list changed", changed);
        check("collab: album blocks never restart", albumBlocksContiguous(list));
        check("collab: Dear... track numbers", "1001,1007".equals(numbersOfAlbum(list, "Dear...")));
        check("collab: Luv(sic) track numbers",
                "1001,1002,1003,1004,1005,1006".equals(numbersOfAlbum(list, "Luv(sic) Hexalogy")));
        check("collab: all tracks kept", list.size() == 10);
    }

    private static void testAlbumArtistTag() {
        Order order = Order.of("year_then_name", false, true, "number");

        List<FakeTrack> split = tracks(
                new FakeTrack("VerseQuence", "Collab", "a", 1, 2022),
                new FakeTrack("Milkoi", "Collab", "b", 2, 2022));
        boolean changed = sort(split, order);
        check("no tag: raw artist order", changed && "2,1".equals(numbers(split)));

        // Only an artist tag that actually names a collaboration of the track is honoured;
        // a shared folder tag (here the base artist "Nujabes") is not applied to the other
        // credit, but it is still a collaboration, so the two tracks share the album block.
        List<FakeTrack> merged = tracks(
                new FakeTrack("Nujabes/Fat Jon", "Nujabes", "Collab", "a", 2, 2022),
                new FakeTrack("Nujabes/Shing02", "Nujabes", "Collab", "b", 1, 2022));
        sort(merged, order);
        check("albumArtist tag keeps album contiguous", albumBlocksContiguous(merged));
        check("albumArtist tag orders by number", "1,2".equals(numbers(merged)));
    }

    /**
     * Regression: an ALBUMARTIST tag is per track. Tagging only the stray TK track must not
     * pull THE MUSMUS's untagged album into the TK artist block (an earlier implementation
     * kept one tag per album name and applied it to every track that shared that name).
     */
    private static void testAlbumArtistTagIsPerTrack() {
        List<FakeTrack> list = tracks(
                new FakeTrack("THE MUSMUS", "花火の色", "花火の色", 1001, 2007),
                new FakeTrack("THE MUSMUS", "花火の色", "気球になった風船", 1002, 2007),
                new FakeTrack("THE MUSMUS", "花火の色", "白い鳩", 1003, 2007),
                new FakeTrack("THE MUSMUS", "花火の色", "虹のふもと", 1004, 2007),
                new FakeTrack("THE MUSMUS", "花火の色", "魔法の子守唄", 1005, 2007),
                new FakeTrack("TK from 凛として時雨", "TK from 凛として時雨", "花火の色", "katharsis", 1001, 2018),
                new FakeTrack("THE MUSMUS", "射的", "射的", 1001, 2006),
                new FakeTrack("THE MUSMUS", "螺旋", "螺旋", 1001, 2007));
        sort(list, Order.of("year_then_name", false, true, "number"));
        check("tagged stray: 射的 before 花火の色",
                indexOfAlbum(list, "射的") < indexOfAlbum(list, "花火の色"));
        check("tagged stray: THE MUSMUS album order",
                "[射的, 花火の色, 螺旋]".equals(albumsOf(list, "THE MUSMUS")));
        check("tagged stray: five untagged tracks stay together, TK last",
                "1001,1002,1003,1004,1005,1001".equals(numbersOfAlbum(list, "花火の色")));
        check("tagged stray: tagged TK track is not inside the MUSMUS block",
                list.get(list.size() - 1).title.equals("katharsis"));
    }

    private static void testHostResortAfter() {
        Order order = Order.of("year_then_name", false, true, "number");
        List<FakeTrack> list = collaborationFixture();
        sort(list, order);

        Map<String, List<FakeTrack>> sections = hostResort(list);
        check("after: host split the album again", !albumBlocksContiguous(flatten(sections)));

        boolean changed = TrackOrder.sortGroupsInPlace(sections, order);
        List<FakeTrack> all = flatten(sections);
        check("after: re-sort changed the sections", changed);
        check("after: album blocks never restart", albumBlocksContiguous(all));
        check("after: Luv(sic) track numbers",
                "1001,1002,1003,1004,1005,1006".equals(numbersOfAlbum(all, "Luv(sic) Hexalogy")));
        check("after: Dear... track numbers", "1001,1007".equals(numbersOfAlbum(all, "Dear...")));
    }

    private static void testNoCommonPrefixFallback() {
        List<FakeTrack> list = tracks(
                new FakeTrack("VerseQuence", "DEEMO II", "g", 1002, 2022),
                new FakeTrack("Milkoi", "DEEMO II", "h", 1001, 2022));
        sort(list, Order.of("year_then_name", false, true, "number"));
        check("no common prefix keeps raw artist grouping", "[Milkoi, VerseQuence]".equals(artistsOf(list)));
    }

    /**
     * Regression for the same-named album plus one track by an unrelated artist: the synthetic
     * prefix of "THE MUSMUS" and "TK from ..." is "t", which is not a credited artist. That
     * track must stay its own block, and the original album must keep its place after 射的.
     */
    private static void testStrayArtistDoesNotMoveAlbum() {
        List<FakeTrack> list = tracks(
                new FakeTrack("THE MUSMUS", "花火の色", "花火の色", 1001, 2007),
                new FakeTrack("THE MUSMUS", "花火の色", "気球になった風船", 1002, 2007),
                new FakeTrack("THE MUSMUS", "花火の色", "白い鳩", 1003, 2007),
                new FakeTrack("THE MUSMUS", "花火の色", "虹のふもと", 1004, 2007),
                new FakeTrack("THE MUSMUS", "花火の色", "魔法の子守唄", 1005, 2007),
                new FakeTrack("TK from 凛として時雨", "花火の色", "katharsis", 1001, 2018),
                new FakeTrack("THE MUSMUS", "射的", "射的", 1001, 2006),
                new FakeTrack("THE MUSMUS", "螺旋", "螺旋", 1001, 2007));
        sort(list, Order.of("year_then_name", false, true, "number"));
        check("stray artist: 射的 before 花火の色",
                indexOfAlbum(list, "射的") < indexOfAlbum(list, "花火の色"));
        check("stray artist: THE MUSMUS album order",
                "[射的, 花火の色, 螺旋]".equals(albumsOf(list, "THE MUSMUS")));
        check("stray artist: five original tracks stay together, TK last",
                "1001,1002,1003,1004,1005,1001".equals(numbersOfAlbum(list, "花火の色")));
    }

    private static int indexOfAlbum(List<FakeTrack> list, String album) {
        for (int i = 0; i < list.size(); i++) {
            FakeTrack track = list.get(i);
            if (track != null && album.equals(track.album)) return i;
        }
        return -1;
    }

    private static List<FakeTrack> collaborationFixture() {
        return tracks(
                new FakeTrack("MAY'S", "Dear...", "Appreciation", 1007, 2007),
                new FakeTrack("Nujabes", "Luv(sic) Hexalogy", "Luv (sic.) pt3", 1003, 2015),
                new FakeTrack("MAY'S/CLIFF EDGE", "Dear...", "Dear...", 1001, 2007),
                new FakeTrack("Nujabes", "Luv(sic) Hexalogy", "Luv (Sic)", 1001, 2015),
                new FakeTrack("Nujabes/Fat Jon", "Departure", "Aruarian Dance", 1003, 2004),
                new FakeTrack("Nujabes", "Counting Stars", "Counting Stars", 1015, 2014),
                new FakeTrack("Nujabes/Shing02", "Luv(sic) Hexalogy", "Luv (sic) pt4", 1004, 2015),
                new FakeTrack("Nujabes", "Luv(sic) Hexalogy", "Luv (sic) pt2", 1002, 2015),
                new FakeTrack("Nujabes/Shing02", "Luv(sic) Hexalogy", "Luv (sic) pt5", 1005, 2015),
                new FakeTrack("Nujabes/Shing02", "Luv(sic) Hexalogy", "Luv (sic) Grand Finale", 1006, 2015));
    }

    /** Mimics the host: group by pinyin initial, then stable-sort each section by raw artist. */
    private static Map<String, List<FakeTrack>> hostResort(List<FakeTrack> sorted) {
        Map<String, List<FakeTrack>> sections = new LinkedHashMap<>();
        for (FakeTrack track : sorted) {
            String artist = Pinyin.norm(track.artist);
            String key = artist.isEmpty() ? "#" : artist.substring(0, 1).toUpperCase();
            sections.computeIfAbsent(key, k -> new ArrayList<>()).add(track);
        }
        for (List<FakeTrack> section : sections.values()) {
            section.sort(Comparator.comparing(t -> Pinyin.norm(t.artist)));
        }
        return sections;
    }

    // ---------------------------------------------------------------- fixtures

    private static List<FakeTrack> tracks(FakeTrack... items) {
        return new ArrayList<>(Arrays.asList(items));
    }

    private static boolean sort(List<FakeTrack> list, Order order) {
        return TrackOrder.sortInputInPlace(list, order);
    }

    private static void assertAlbums(String label, Order order, String artist, String expected) {
        List<FakeTrack> list = tracks(
                new FakeTrack("Alice", "Zalbum", "z1", 1, 2001),
                new FakeTrack("Alice", "Aalbum", "a1", 1, 2020),
                new FakeTrack("Bob", "Mid", "m1", 1, 2015),
                new FakeTrack("Alice", "Zalbum", "z2", 2, 2001),
                new FakeTrack("Alice", "Aalbum", "a2", 2, 2020),
                new FakeTrack("Alice", "Zalbum", "z3", 3, 2001),
                new FakeTrack("Bob", "Alpha", "q1", 1, 2010),
                new FakeTrack("Alice", "Aalbum", "a3", 3, 2020));
        sort(list, order);
        check(label + " albums", expected.equals(albumsOf(list, artist)));
        check(label + " tracks ordered", numbersAscendingWithinArtist(list, artist));
    }

    // ---------------------------------------------------------------- inspection

    private static String albumsOf(List<FakeTrack> list, String artist) {
        List<String> albums = new ArrayList<>();
        for (FakeTrack track : list) {
            if (track != null && artist.equals(track.artist) && !albums.contains(track.album)) {
                albums.add(track.album);
            }
        }
        return albums.toString();
    }

    private static String artistsOf(List<FakeTrack> list) {
        List<String> artists = new ArrayList<>();
        for (FakeTrack track : list) {
            if (track != null && !artists.contains(track.artist)) artists.add(track.artist);
        }
        return artists.toString();
    }

    private static String numbers(List<FakeTrack> list) {
        StringBuilder sb = new StringBuilder();
        for (FakeTrack track : list) {
            if (track == null) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(track.number);
        }
        return sb.toString();
    }

    private static String titles(List<FakeTrack> list) {
        StringBuilder sb = new StringBuilder();
        for (FakeTrack track : list) {
            if (track == null) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(track.title);
        }
        return sb.toString();
    }

    private static boolean albumsContiguous(List<FakeTrack> list) {
        String previousArtist = null;
        String previousAlbum = null;
        List<String> artistAlbums = new ArrayList<>();
        for (FakeTrack track : list) {
            if (track == null) continue;
            if (!track.artist.equals(previousArtist)) {
                artistAlbums.clear();
                previousArtist = track.artist;
                previousAlbum = null;
            }
            if (!track.album.equals(previousAlbum)) {
                if (artistAlbums.contains(track.album)) return false;
                artistAlbums.add(track.album);
                previousAlbum = track.album;
            }
        }
        return true;
    }

    private static boolean numbersAscendingWithinArtist(List<FakeTrack> list, String artist) {
        List<String> albumOrder = new ArrayList<>();
        int previousAlbumIndex = -1;
        int previousNumber = Integer.MIN_VALUE;
        for (FakeTrack track : list) {
            if (track == null || !artist.equals(track.artist)) continue;
            int albumIndex = albumOrder.indexOf(track.album);
            if (albumIndex < 0) {
                albumOrder.add(track.album);
                albumIndex = albumOrder.size() - 1;
                previousNumber = Integer.MIN_VALUE;
            }
            if (albumIndex == previousAlbumIndex && track.number < previousNumber) return false;
            previousAlbumIndex = albumIndex;
            previousNumber = track.number;
        }
        return true;
    }

    /**
     * The host's descending sorter really puts its sections in the opposite slot order and
     * orders the artists inside them descending; the module has to follow it in both places.
     */
    private static void testDescendingSectionOrder() {
        Map<String, List<FakeTrack>> sections = new LinkedHashMap<>();
        sections.put("#", tracks(new FakeTrack("9Lives", "Niner", "n1", 1, 2005)));
        sections.put("Z", tracks(
                new FakeTrack("Zed", "Early", "a", 1, 2001),
                new FakeTrack("Zed", "Early", "b", 2, 2001),
                new FakeTrack("Zara", "Alpha", "c", 1, 2010),
                new FakeTrack("Zara", "Alpha", "d", 2, 2010),
                new FakeTrack("Zara", "Beta", "e", 1, 2015)));
        sections.put("A", tracks(
                new FakeTrack("Alice", "Four", "f", 1, 2000),
                new FakeTrack("Amy", "Three", "g", 1, 2001),
                new FakeTrack("Aaron", "Two", "h", 1, 2002)));

        check("desc: direction inferred from slot order",
                Boolean.TRUE.equals(TrackOrder.inferArtistDesc(sections)));
        Order descOrder = Order.defaults().withArtistDesc(true);
        TrackOrder.clearCachedKeys();
        TrackOrder.sortGroupsInPlace(sections, descOrder);
        check("desc: Z section artists", "[Zed, Zara]".equals(artistsOf(sections.get("Z"))));
        check("desc: one artist's albums stay ascending",
                "[Alpha, Beta]".equals(albumsOf(sections.get("Z"), "Zara")));
        check("desc: album track numbers", "1,2".equals(numbersOfAlbum(sections.get("Z"), "Early")));
        check("desc: A section artists", "[Amy, Alice, Aaron]".equals(artistsOf(sections.get("A"))));
    }

    /** Character-prefix artists are not collaborations; multi-credit albums group by base artist. */
    private static void testWordBoundaryPrefixAndMultiCollabAlbums() {
        Order order = Order.of("year_then_name", false, true, "number");
        List<FakeTrack> list = tracks(
                new FakeTrack("Queensrÿche", "Greatest Hits", "q2", 2, 2001),
                new FakeTrack("Queen", "Greatest Hits", "q1", 1, 2001),
                new FakeTrack("THE ORAL CIGARETTES", "ReI", "o1", 1, 2020),
                new FakeTrack("THE MUSMUS", "ReI", "m1", 1, 2020),
                new FakeTrack("DJ Krush", "Same", "k1", 1, 2010),
                new FakeTrack("DJ Okawari", "Same", "o2", 1, 2010),
                new FakeTrack("澤野弘之/小林未郁", "ギルティクラウン", "g1", 1001, 2012),
                new FakeTrack("澤野弘之/Cyua", "ギルティクラウン", "g2", 1019, 2012),
                new FakeTrack("澤野弘之/Cyua", "THEME SONGS", "t1", 1003, 2012),
                new FakeTrack("澤野弘之/小林未郁", "THEME SONGS", "t2", 1004, 2012),
                new FakeTrack("澤野弘之/R!N/Gemie", "S2", "s1", 1003, 2017),
                new FakeTrack("小野道ono/karin", "Girls'Pop", "p1", 1001, 2017),
                new FakeTrack("小野道ono/乌拉喵", "Girls'Pop", "p2", 1004, 2017),
                new FakeTrack("小野道ono/墨橙", "眠", "n1", 1002, 2020),
                new FakeTrack("Nujabes/Fat Jon", "Departure", "d1", 1003, 2004),
                new FakeTrack("Nujabes", "Counting Stars", "c1", 1015, 2014),
                new FakeTrack("+α/あるふぁきゅん。/猫アレルギー", "α", "a1", 1, 2015),
                new FakeTrack("+α/あるふぁきゅん。/猫アレルギー", "α", "a2", 2, 2015));
        sort(list, order);

        check("prefix: Queen before Queensrÿche",
                indexOfArtist(list, "Queen") < indexOfArtist(list, "Queensrÿche"));
        check("prefix: Queen block contiguous", artistTracksContiguous(list, "Queen"));
        check("prefix: Queensrÿche block contiguous", artistTracksContiguous(list, "Queensrÿche"));
        check("prefix: THE MUSMUS before THE ORAL CIGARETTES",
                indexOfArtist(list, "THE MUSMUS") < indexOfArtist(list, "THE ORAL CIGARETTES"));
        check("prefix: DJ Okawari block contiguous", artistTracksContiguous(list, "DJ Okawari"));
        check("prefix: DJ Krush block contiguous", artistTracksContiguous(list, "DJ Krush"));

        check("multicollab: ギルティクラウン numbers",
                "1001,1019".equals(numbersOfCreditAlbum(list, "澤野弘之", "ギルティクラウン")));
        check("multicollab: THEME SONGS numbers",
                "1003,1004".equals(numbersOfCreditAlbum(list, "澤野弘之", "THEME SONGS")));
        check("multicollab: 澤野弘之 2012 albums before S2",
                firstIndexOfCreditAlbum(list, "澤野弘之", "ギルティクラウン")
                        < firstIndexOfCreditAlbum(list, "澤野弘之", "S2")
                        && firstIndexOfCreditAlbum(list, "澤野弘之", "THEME SONGS")
                        < firstIndexOfCreditAlbum(list, "澤野弘之", "S2")
                        && firstIndexOfCreditAlbum(list, "澤野弘之", "ギルティクラウン") >= 0);

        check("multicollab: 小野道ono album numbers",
                "1001,1004".equals(numbersOfCreditAlbum(list, "小野道ono", "Girls'Pop")));
        check("multicollab: 小野道ono albums by year",
                firstIndexOfCreditAlbum(list, "小野道ono", "Girls'Pop")
                        < firstIndexOfCreditAlbum(list, "小野道ono", "眠"));
        check("multicollab: Nujabes Departure before Counting Stars",
                firstIndexOfCreditAlbum(list, "Nujabes", "Departure")
                        < firstIndexOfCreditAlbum(list, "Nujabes", "Counting Stars"));

        check("fixed credit: one album block", albumContiguous(list, "α"));
        check("fixed credit: track numbers", "1,2".equals(numbersOfAlbum(list, "α")));
    }

    /** Various Artists is a compilation marker, never a track's base artist. */
    private static void testVariousArtistsTagDoesNotMisplaceInSection() {
        Order order = Order.of("year_then_name", false, true, "number");
        List<FakeTrack> letters = tracks(
                new FakeTrack("Avril", "Various Artists", "Best", "v1", 1, 2002),
                new FakeTrack("Adele", "Various Artists", "Best", "v2", 2, 2002),
                new FakeTrack("Alice", "A", "x", 1, 2001),
                new FakeTrack("Amy", "A", "y", 2, 2001),
                new FakeTrack("Anna", "A", "z", 3, 2001));
        sort(letters, order);
        check("various: leading artists alphabetical",
                "[Adele, Alice, Amy, Anna, Avril]".equals(artistsOf(letters)));

        List<FakeTrack> merged = tracks(
                new FakeTrack("Nujabes/Shing02", "Nujabes", "Luv(sic) Hexalogy", "t1", 1004, 2015),
                new FakeTrack("Nujabes", "Luv(sic) Hexalogy", "t2", 1001, 2015));
        sort(merged, order);
        check("various: albumArtist collaboration merges",
                "1001,1004".equals(numbersOfAlbum(merged, "Luv(sic) Hexalogy")));
    }

    /** Homophone albums (十年 / 拾年) have the same pinyin but must not merge. */
    private static void testChineseHomophoneAlbumsStaySeparate() {
        Pinyin.setConverterForTest(new Function<String, String>() {
            @Override
            public String apply(String text) {
                if ("十年".equals(text) || "拾年".equals(text)) return "SHINIAN";
                return text;
            }
        });
        try {
            List<FakeTrack> list = tracks(
                    new FakeTrack("周杰伦", "拾年", "s1", 1, 2013),
                    new FakeTrack("周杰伦", "十年", "t2", 2, 2003),
                    new FakeTrack("周杰伦", "十年", "t1", 1, 2003),
                    new FakeTrack("周杰伦", "拾年", "s3", 3, 2013),
                    new FakeTrack("周杰伦", "拾年", "s2", 2, 2013));
            sort(list, Order.of("year_then_name", false, true, "number"));
            check("homophone: 十年 block contiguous", albumContiguous(list, "十年"));
            check("homophone: 拾年 block contiguous", albumContiguous(list, "拾年"));
            check("homophone: 十年 numbers", "1,2".equals(numbersOfAlbum(list, "十年")));
            check("homophone: 拾年 numbers", "1,2,3".equals(numbersOfAlbum(list, "拾年")));
            check("homophone: 十年 album first",
                    indexOfAlbum(list, "十年") < indexOfAlbum(list, "拾年"));
        } finally {
            Pinyin.setConverterForTest(null);
        }
    }

    /** 75 elements with nulls: total order, nulls last in both directions, no exception. */
    private static void testLargeListWithNullsTotalOrder() {
        List<FakeTrack> list = new ArrayList<>();
        String[] artists = {"Adele", "Amy", "Anna", "Avril", "Alice"};
        for (int a = 0; a < artists.length; a++) {
            for (int i = 0; i < 14; i++) {
                list.add(new FakeTrack(artists[a], artists[a] + " Album " + (i / 2),
                        "T" + i, (i % 2) + 1, 2000 + a));
            }
        }
        for (int i = 0; i < 5; i++) list.add(null);
        Collections.shuffle(list, new Random(20251207L));
        int size = list.size();

        TrackOrder.sortInputInPlace(list, Order.defaults());
        int firstNull = list.indexOf(null);
        int nulls = 0;
        for (FakeTrack track : list) {
            if (track == null) nulls++;
        }
        check("large: size preserved", list.size() == size);
        check("large: nulls last", nulls == 5 && firstNull == size - 5);
        check("large: albums contiguous", albumBlocksContiguous(list));

        Collections.shuffle(list, new Random(1337L));
        TrackOrder.sortInputInPlace(list, Order.defaults().withArtistDesc(true));
        check("large desc: nulls still last", list.indexOf(null) == size - 5);
        check("large desc: albums contiguous", albumBlocksContiguous(list));
    }

    private static List<FakeTrack> flatten(Map<String, List<FakeTrack>> sections) {
        List<FakeTrack> all = new ArrayList<>();
        for (List<FakeTrack> section : sections.values()) all.addAll(section);
        return all;
    }

    /** True when no album appears again after its block ended, regardless of credited artist. */
    private static boolean albumBlocksContiguous(List<FakeTrack> list) {
        String previous = null;
        List<String> seen = new ArrayList<>();
        for (FakeTrack track : list) {
            if (track == null) continue;
            if (track.album.equals(previous)) continue;
            if (seen.contains(track.album)) return false;
            seen.add(track.album);
            previous = track.album;
        }
        return true;
    }

    private static String numbersOfAlbum(List<FakeTrack> list, String album) {
        StringBuilder sb = new StringBuilder();
        for (FakeTrack track : list) {
            if (track == null || !album.equals(track.album)) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(track.number);
        }
        return sb.toString();
    }

    private static int indexOfArtist(List<FakeTrack> list, String artist) {
        for (int i = 0; i < list.size(); i++) {
            FakeTrack track = list.get(i);
            if (track != null && artist.equals(track.getArtist())) return i;
        }
        return -1;
    }

    /** True when every track of one raw artist forms a single run. */
    private static boolean artistTracksContiguous(List<FakeTrack> list, String artist) {
        int first = -1;
        int last = -1;
        int count = 0;
        for (int i = 0; i < list.size(); i++) {
            FakeTrack track = list.get(i);
            if (track == null || !artist.equals(track.getArtist())) continue;
            if (first < 0) first = i;
            last = i;
            count++;
        }
        return first >= 0 && last - first + 1 == count;
    }

    private static boolean albumContiguous(List<FakeTrack> list, String album) {
        int first = -1;
        int last = -1;
        int count = 0;
        for (int i = 0; i < list.size(); i++) {
            FakeTrack track = list.get(i);
            if (track == null || !album.equals(track.getAlbum())) continue;
            if (first < 0) first = i;
            last = i;
            count++;
        }
        return first >= 0 && last - first + 1 == count;
    }

    private static String numbersOfCreditAlbum(List<FakeTrack> list, String creditPrefix, String album) {
        StringBuilder sb = new StringBuilder();
        for (FakeTrack track : list) {
            if (track == null) continue;
            if (!track.getArtist().startsWith(creditPrefix)) continue;
            if (!album.equals(track.getAlbum())) continue;
            if (sb.length() > 0) sb.append(',');
            sb.append(track.getNumber());
        }
        return sb.toString();
    }

    private static int firstIndexOfCreditAlbum(List<FakeTrack> list, String creditPrefix, String album) {
        for (int i = 0; i < list.size(); i++) {
            FakeTrack track = list.get(i);
            if (track == null) continue;
            if (track.getArtist().startsWith(creditPrefix) && album.equals(track.getAlbum())) return i;
        }
        return -1;
    }

    private static void check(String label, boolean ok) {
        checks++;
        if (!ok) {
            failures++;
            System.out.println("FAIL " + label);
        }
    }

    private SortTest() {
    }
}
