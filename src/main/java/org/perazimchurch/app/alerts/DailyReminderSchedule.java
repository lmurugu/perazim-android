package org.perazimchurch.app.alerts;

/** Checks a queued alarm against the latest reminder preference. */
final class DailyReminderSchedule {
    private DailyReminderSchedule() {}

    static boolean matches(int scheduledMinute, int currentMinute) {
        return scheduledMinute >= 0 && scheduledMinute < 1440 && scheduledMinute == currentMinute;
    }
}
