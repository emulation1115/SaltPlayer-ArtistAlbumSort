package spw.artistalbum;

/** Minimal stand-in for the host's Track entity: TrackAccess binds getters by name. */
public final class FakeTrack {
    final String artist;
    final String albumArtist;
    final String album;
    final String title;
    final int number;
    final int year;

    FakeTrack(String artist, String album, String title, int number, int year) {
        this(artist, null, album, title, number, year);
    }

    FakeTrack(String artist, String albumArtist, String album, String title, int number, int year) {
        this.artist = artist;
        this.albumArtist = albumArtist;
        this.album = album;
        this.title = title;
        this.number = number;
        this.year = year;
    }

    public String getArtist() {
        return artist;
    }

    public String getAlbumArtist() {
        return albumArtist;
    }

    public String getAlbum() {
        return album;
    }

    public String getTitle() {
        return title;
    }

    public int getNumber() {
        return number;
    }

    public int getYear() {
        return year;
    }

    @Override
    public String toString() {
        return artist + "/" + album + "#" + number + ":" + title;
    }
}
