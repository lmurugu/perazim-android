package org.perazimchurch.app.domain.reading;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.ParsePosition;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** Stable identity and progression rules for a date-specific Scripture listening session. */
public final class DailyListenEpisode {
    private static final TimeZone UTC = TimeZone.getTimeZone("UTC");
    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private DailyListenEpisode() {}

    public static String hash(String text) {
        byte[] digest;
        try {
            digest = MessageDigest.getInstance("SHA-256").digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
        char[] result = new char[digest.length * 2];
        for (int i = 0; i < digest.length; i++) {
            int octet = digest[i] & 255;
            result[2 * i] = HEX[octet >>> 4];
            result[2 * i + 1] = HEX[octet & 15];
        }
        return new String(result);
    }

    public static String identity(String owner, String date, String readingId, String passageHash) {
        // Length framing avoids collisions even if an external identifier contains delimiters.
        return hash(framed(owner) + framed(date) + framed(readingId) + framed(passageHash));
    }

    private static String framed(String token) {
        return token.length() + ":" + token;
    }

    public static String dayBefore(String today, int days) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT);
        format.setTimeZone(UTC);
        format.setLenient(false);
        ParsePosition position = new ParsePosition(0);
        Date value = format.parse(today, position);
        if (value == null || position.getIndex() != today.length() || !format.format(value).equals(today)) {
            throw new IllegalArgumentException("Invalid daily listening date");
        }
        Calendar calendar = Calendar.getInstance(UTC, Locale.ROOT);
        calendar.setTime(value);
        calendar.add(Calendar.DAY_OF_MONTH, -days);
        return format.format(calendar.getTime());
    }

    public static int skipFrom(int positionMs, int durationMs, boolean forward) {
        int current = resumeAt(positionMs, durationMs);
        long desired = (long) current + (forward ? 5_000L : -5_000L);
        if (durationMs <= 1) return 0;
        return (int) Math.max(0, Math.min(desired, (long) durationMs - 1));
    }

    public static int resumeAt(int savedMs, int durationMs) {
        if (durationMs <= 1) return 0;
        // Never silently resume in a stale position beyond a possibly re-encoded file.
        return Math.max(0, Math.min(savedMs, durationMs - 1));
    }
}
