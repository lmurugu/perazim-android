package org.perazimchurch.app.domain.games;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;

import org.junit.Test;

public class DailyVerseTest {

    @Test
    public void sameDateGivesTheSameSeed() {
        assertEquals(DailyVerse.seed("2026-12-04"), DailyVerse.seed("2026-12-04"));
    }

    @Test
    public void nextDayGivesADifferentSeed() {
        assertNotEquals(DailyVerse.seed("2026-12-04"), DailyVerse.seed("2026-12-05"));
    }
}
