package spw.artistalbum;

import java.lang.reflect.Method;

/** Reflective access to the app's Track entity (host classes are not on our compile classpath). */
final class TrackAccess {
    private static volatile TrackAccess current;
    private static volatile boolean failed;

    private final Class<?> type;
    private final Method getArtist;
    private final Method getAlbumArtist;
    private final Method getAlbum;
    private final Method getNumber;
    private final Method getTitle;
    private final Method getYear;

    private TrackAccess(Class<?> type, Method artist, Method albumArtist, Method album,
                        Method number, Method title, Method year) {
        this.type = type;
        this.getArtist = artist;
        this.getAlbumArtist = albumArtist;
        this.getAlbum = album;
        this.getNumber = number;
        this.getTitle = title;
        this.getYear = year;
    }

    static TrackAccess ensure(Object track) {
        if (track == null) return null;
        TrackAccess existing = current;
        if (existing != null && existing.type == track.getClass()) return existing;
        if (failed) return null;
        try {
            Class<?> type = track.getClass();
            Method year;
            try {
                year = type.getMethod("getYear");
            } catch (Throwable ignored) {
                year = null;
            }
            Method albumArtist;
            try {
                albumArtist = type.getMethod("getAlbumArtist");
            } catch (Throwable ignored) {
                albumArtist = null;
            }
            TrackAccess access = new TrackAccess(
                    type,
                    type.getMethod("getArtist"),
                    albumArtist,
                    type.getMethod("getAlbum"),
                    type.getMethod("getNumber"),
                    type.getMethod("getTitle"),
                    year);
            current = access;
            Log.i("track access ready for " + type.getName() + (year == null ? " (no year)" : ""));
            return access;
        } catch (Throwable t) {
            failed = true;
            Log.e("cannot access Track entity", t);
            return null;
        }
    }

    String artist(Object track) {
        return invoke(getArtist, track);
    }

    String album(Object track) {
        return invoke(getAlbum, track);
    }

    /** Album-artist tag of the track, or "" when the host entity has none. */
    String albumArtist(Object track) {
        return getAlbumArtist == null ? "" : invoke(getAlbumArtist, track);
    }

    String title(Object track) {
        return invoke(getTitle, track);
    }

    int number(Object track) {
        Object value = invokeRaw(getNumber, track);
        return value instanceof Number ? ((Number) value).intValue() : 0;
    }

    /** Release year of the track's album, or 0 when the host entity has no year. */
    int year(Object track) {
        if (getYear == null) return 0;
        Object value = invokeRaw(getYear, track);
        return value instanceof Number ? ((Number) value).intValue() : 0;
    }

    private static String invoke(Method method, Object target) {
        Object value = invokeRaw(method, target);
        return value instanceof String ? (String) value : "";
    }

    private static Object invokeRaw(Method method, Object target) {
        try {
            return method.invoke(target);
        } catch (Throwable t) {
            return null;
        }
    }
}
