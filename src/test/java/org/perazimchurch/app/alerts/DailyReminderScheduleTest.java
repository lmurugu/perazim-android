package org.perazimchurch.app.alerts;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import org.junit.Test;

public class DailyReminderScheduleTest {
    @Test public void sendsForTheCurrentTime() {
        assertTrue(DailyReminderSchedule.matches(1140, 1140));
    }

    @Test public void oldTimeCannotFireAfterReschedule() {
        assertFalse(DailyReminderSchedule.matches(1140, 1200));
    }

    @Test public void disabledOrLegacyAlarmCannotFire() {
        assertFalse(DailyReminderSchedule.matches(1140, -1));
        assertFalse(DailyReminderSchedule.matches(-1, 1140));
        assertFalse(DailyReminderSchedule.matches(-1, -1));
    }

    @Test public void validatesMinuteBoundaries() {
        assertTrue(DailyReminderSchedule.matches(0, 0));
        assertTrue(DailyReminderSchedule.matches(1439, 1439));
        assertFalse(DailyReminderSchedule.matches(1440, 1440));
    }
}
