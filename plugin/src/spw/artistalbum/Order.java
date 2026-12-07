package spw.artistalbum;

/**
 * Immutable snapshot of the sort settings, captured once per sort call.
 *
 * <p>Reading the live config from inside the comparator would let a settings change
 * during an in-flight sort flip the ordering rules halfway through, which can break
 * TimSort's contract ("Comparison method violates its general contract") and crash the
 * host. A snapshot keeps one sort internally consistent; the next sort picks up changes.</p>
 *
 * <p>{@link #artistDesc} is not a user setting: the host decides whether the leading
 * artist ordering is ascending (its ascending sorter method) or descending (its
 * descending sorter method), so that one component is captured from the section keys
 * the host returns and applied to the artist comparison only.</p>
 */
final class Order {
    static final String TRACK_NUMBER = "number";
    static final String TRACK_TITLE = "title";

    final String mode;
    final boolean yearDesc;
    final boolean unknownYearLast;
    final String trackOrder;
    /** When {@code true}, only the leading-artist comparison is reversed. */
    final boolean artistDesc;

    private Order(String mode, boolean yearDesc, boolean unknownYearLast, String trackOrder,
                  boolean artistDesc) {
        this.mode = mode;
        this.yearDesc = yearDesc;
        this.unknownYearLast = unknownYearLast;
        this.trackOrder = trackOrder;
        this.artistDesc = artistDesc;
    }

    /** Snapshot of the current settings; never fails, falls back to defaults per field. */
    static Order capture() {
        return new Order(
                Settings.mode(),
                Settings.yearDesc(),
                Settings.unknownYearLast(),
                Settings.trackOrder(),
                false);
    }

    static Order defaults() {
        return new Order(Settings.MODE_YEAR_THEN_NAME, false, true, TRACK_NUMBER, false);
    }

    /** Explicit order for callers that do not need the leading-artist direction. */
    static Order of(String mode, boolean yearDesc, boolean unknownYearLast, String trackOrder) {
        return of(mode, yearDesc, unknownYearLast, trackOrder, false);
    }

    /** Explicit order including the host-driven leading-artist direction. */
    static Order of(String mode, boolean yearDesc, boolean unknownYearLast, String trackOrder,
                    boolean artistDesc) {
        String normalizedMode;
        if (Settings.MODE_NAME_THEN_YEAR.equals(mode)) {
            normalizedMode = Settings.MODE_NAME_THEN_YEAR;
        } else if (Settings.MODE_NAME_ONLY.equals(mode)) {
            normalizedMode = Settings.MODE_NAME_ONLY;
        } else {
            normalizedMode = Settings.MODE_YEAR_THEN_NAME;
        }
        return new Order(
                normalizedMode,
                yearDesc,
                unknownYearLast,
                TRACK_TITLE.equals(trackOrder) ? TRACK_TITLE : TRACK_NUMBER,
                artistDesc);
    }

    /** Same snapshot with the host-driven artist direction applied. */
    Order withArtistDesc(boolean artistDesc) {
        if (this.artistDesc == artistDesc) return this;
        return new Order(mode, yearDesc, unknownYearLast, trackOrder, artistDesc);
    }

    boolean byTitle() {
        return TRACK_TITLE.equals(trackOrder);
    }

    @Override
    public String toString() {
        return "mode=" + mode + " yearDesc=" + yearDesc
                + " unknownYearLast=" + unknownYearLast + " trackOrder=" + trackOrder
                + " artistDesc=" + artistDesc;
    }
}
