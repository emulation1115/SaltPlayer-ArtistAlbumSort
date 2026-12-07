package spw.artistalbum;

import com.xuncorp.voxzen.data.entity.ReplayGain;
import com.xuncorp.voxzen.data.entity.Track;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Offline harness: drives the real app sorter with the current strategy (re-sort the
 * sorter's INPUT list in place) and checks contiguity plus the configured album order
 * for every settings combination.
 */
public final class T3 {
    private static Class<?> sortClass;
    private static Class<?> enumClass;
    private static Object artistMode;
    private static boolean ok = true;

    public static void main(String[] args) throws Exception {
        Target target = new TargetFinder().find();
        System.out.println("TARGET=" + target);
        if (target == null) {
            System.out.println("RESULT=FAIL");
            // 加载过宿主 jar 后宿主静态初始化会启动非守护线程，必须显式退出。
            System.exit(1);
            return;
        }
        sortClass = Class.forName(target.className);
        for (String name : target.methods.keySet()) {
            for (Method method : sortClass.getDeclaredMethods()) {
                if (method.getName().equals(name)) enumClass = method.getParameterTypes()[1];
            }
        }
        artistMode = Enum.valueOf(enumClass.asSubclass(Enum.class), "Artist");

        // Alice/Zalbum is the older release (2001) but sorts last by name; Aalbum is 2020.
        check("year_then_name asc", "year_then_name", false, "Alice[Zalbum, Aalbum]");
        check("year_then_name desc", "year_then_name", true, "Alice[Aalbum, Zalbum]");
        check("name_only", "name_only", false, "Alice[Aalbum, Zalbum]");
        check("name_then_year", "name_then_year", false, "Alice[Aalbum, Zalbum]");

        System.out.println("RESULT=" + (ok ? "PASS" : "FAIL"));
        // 加载过宿主 jar 后宿主静态初始化会启动非守护线程，必须显式退出，否则 main 结束进程仍挂起。
        System.exit(ok ? 0 : 1);
    }

    private static void check(String label, String mode, boolean yearDesc, String expectedAliceAlbums) throws Exception {
        set("mode", mode);
        set("yearDesc", yearDesc);

        for (String name : targetMethods()) {
            List<Object> input = shuffled();
            boolean changed = TrackOrder.sortInputInPlace(input,
                    Order.of(mode, yearDesc, Settings.unknownYearLast(), Order.TRACK_NUMBER));
            Method method = sortClass.getDeclaredMethod(name, List.class, enumClass);
            @SuppressWarnings("unchecked")
            Map<Object, Object> result = (Map<Object, Object>) method.invoke(null, input, artistMode);
            System.out.println("=== " + label + "/" + name + " changed=" + changed + " -> " + render(result));

            boolean contiguous = contiguous(result);
            String albums = albumsOf(result, "Alice");
            boolean orderOk = albums.equals(expectedAliceAlbums);
            ok &= contiguous && orderOk;
            if (!contiguous || !orderOk) {
                System.out.println("  !! contiguous=" + contiguous + " albums=" + albums + " expected=" + expectedAliceAlbums);
            }
        }
    }

    private static void set(String field, Object value) throws Exception {
        Field f = Settings.class.getDeclaredField(field);
        f.setAccessible(true);
        f.set(null, value);
    }

    private static List<String> targetMethods() throws Exception {
        return new ArrayList<>(new TargetFinder().find().methods.keySet());
    }

    private static List<Object> shuffled() {
        List<Object> tracks = new ArrayList<>();
        tracks.add(track("t1", "Alice", "Zalbum", "z1", 1, 2001));
        tracks.add(track("t2", "Alice", "Aalbum", "a1", 1, 2020));
        tracks.add(track("t3", "Zoe", "Mid", "m1", 1, 2015));
        tracks.add(track("t4", "Alice", "Zalbum", "z2", 2, 2001));
        tracks.add(track("t5", "Alice", "Aalbum", "a2", 2, 2020));
        tracks.add(track("t6", "Alice", "Zalbum", "z3", 3, 2001));
        tracks.add(track("t7", "Zoe", "Alpha", "q1", 1, 2010));
        tracks.add(track("t8", "Alice", "Aalbum", "a3", 3, 2020));
        tracks.add(track("t9", "Zoe", "Mid", "m2", 2, 2015));
        return tracks;
    }

    /** Album runs per section, e.g. "Alice[Zalbum#1,2,3 Aalbum#1,2,3] Zoe[...]". */
    private static String render(Map<Object, Object> map) {
        StringBuilder sb = new StringBuilder();
        for (Object value : map.values()) {
            String previous = null;
            for (Object o : (List<?>) value) {
                Track t = (Track) o;
                if (!t.getAlbum().equals(previous)) {
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(t.getArtist()).append('[').append(t.getAlbum()).append('#').append(t.getNumber());
                    previous = t.getAlbum();
                } else {
                    sb.append(',').append(t.getNumber());
                }
            }
        }
        return sb.toString();
    }

    private static String albumsOf(Map<Object, Object> map, String artist) {
        List<String> albums = new ArrayList<>();
        for (Object value : map.values()) {
            for (Object o : (List<?>) value) {
                Track t = (Track) o;
                if (t.getArtist().equals(artist) && !albums.contains(t.getAlbum())) albums.add(t.getAlbum());
            }
        }
        return artist + albums;
    }

    private static boolean contiguous(Map<Object, Object> map) {
        for (Object value : map.values()) {
            List<?> tracks = (List<?>) value;
            List<String> seen = new ArrayList<>();
            String previous = null;
            for (Object o : tracks) {
                Track t = (Track) o;
                if (previous == null || !previous.equals(t.getAlbum())) {
                    if (seen.contains(t.getAlbum())) {
                        System.out.println("  gap: " + t.getArtist() + " album " + t.getAlbum() + " reappears");
                        return false;
                    }
                    seen.add(t.getAlbum());
                    previous = t.getAlbum();
                }
            }
        }
        return true;
    }

    private static Track track(String id, String artist, String album, String title, int number, int year) {
        ReplayGain gain = new ReplayGain(0f, 0f, 0f, 0f);
        return new Track(id, title, artist, album, artist, "Pop", year, number, false, 0, 0,
                "C:/music/" + album + "/" + title + ".flac", true, 1000L, 1L, 1L, 0, 180000L,
                16, 44100, 320f, gain, "hash-" + id);
    }

    private T3() {
    }
}
