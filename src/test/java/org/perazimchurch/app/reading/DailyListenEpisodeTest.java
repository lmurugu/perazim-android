package org.perazimchurch.app.reading;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;
import org.perazimchurch.app.domain.reading.DailyListenEpisode;

public final class DailyListenEpisodeTest {
    @Test public void digestIsStableAndExact() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad",
                DailyListenEpisode.hash("abc"));
        assertNotEquals(DailyListenEpisode.hash("God’s"), DailyListenEpisode.hash("God's"));
    }

    @Test public void resumeStateCannotCrossAccountsDatesOrPassages() {
        String expected = key("guest", "2026-12-11", "JHN.1", "hash");
        assertEquals(expected, key("guest", "2026-12-11", "JHN.1", "hash"));
        assertNotEquals(expected, key("member", "2026-12-11", "JHN.1", "hash"));
        assertNotEquals(expected, key("guest", "2026-12-12", "JHN.1", "hash"));
        assertNotEquals(expected, key("guest", "2026-12-11", "JHN.2", "hash"));
        assertNotEquals(expected, key("guest", "2026-12-11", "JHN.1", "new text"));
        assertNotEquals(key("a:b", "c", "d", "e"), key("a", "b:c", "d", "e"));
    }

    @Test public void previousDaysCrossMonthYearAndLeapDay() {
        assertEquals("2026-12-11", DailyListenEpisode.dayBefore("2026-12-11", 0));
        assertEquals("2025-12-31", DailyListenEpisode.dayBefore("2026-01-01", 1));
        assertEquals("2024-02-29", DailyListenEpisode.dayBefore("2024-03-01", 1));
        assertEquals("2026-10-31", DailyListenEpisode.dayBefore("2026-11-15", 15));
        assertEquals("2026-11-11", DailyListenEpisode.dayBefore("2026-12-11", 30));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectInvalidDayInsteadOfSilentlyPlayingAnother() {
        DailyListenEpisode.dayBefore("2026-02-29", 1);
    }

    @Test public void resumeClampsOutsideNewAudioDuration() {
        assertEquals(200, DailyListenEpisode.resumeAt(200, 600));
        assertEquals(599, DailyListenEpisode.resumeAt(700, 600));
        assertEquals(0, DailyListenEpisode.resumeAt(-5, 700));
        assertEquals(0, DailyListenEpisode.resumeAt(700, 0));
    }

    @Test public void skipUsesFiveSecondsInEitherDirection() {
        assertEquals(13_000, DailyListenEpisode.skipFrom(8_000, 30_000, true));
        assertEquals(3_000, DailyListenEpisode.skipFrom(8_000, 30_000, false));
    }

    @Test public void skipClampsAtBothEndsAndHandlesUnavailableAudio() {
        assertEquals(0, DailyListenEpisode.skipFrom(3_000, 30_000, false));
        assertEquals(29_999, DailyListenEpisode.skipFrom(28_000, 30_000, true));
        assertEquals(0, DailyListenEpisode.skipFrom(0, 0, true));
        assertEquals(Integer.MAX_VALUE - 1,
                DailyListenEpisode.skipFrom(Integer.MAX_VALUE - 10, Integer.MAX_VALUE, true));
    }

    private String key(String user, String day, String reading, String text) {
        return DailyListenEpisode.identity(user, day, reading, text);
    }
}
