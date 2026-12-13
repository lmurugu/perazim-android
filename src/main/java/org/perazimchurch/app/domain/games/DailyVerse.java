package org.perazimchurch.app.domain.games;

/** Today's verse set. The same local date always gives the same verses, offline, with no network. */
public final class DailyVerse {

    private DailyVerse() {}

    /** Seed for a date key such as {@code 2026-12-04}. Each day gets its own seed. */
    public static long seed(String dateKey) {
        return 0xDA11L * 1_000_003L + dateKey.hashCode();
    }
}
