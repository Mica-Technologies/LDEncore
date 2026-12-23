/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.radio;

/**
 * Lengths and times past the hour as an operator types them: "2:35" is two minutes and thirty-five
 * seconds, "20" is twenty minutes, "1:00:00" is an hour.
 */
public final class HourTime {

    public static final int HOUR = 3600;

    private HourTime() {
    }

    /** The seconds a text stands for, or -1 if it is not a time. */
    public static int parse(String text) {
        String clean = text.trim();
        if (clean.startsWith(":")) {
            // ":20", twenty past.
            clean = clean.substring(1);
        }
        if (!clean.matches("\\d{1,4}(:\\d{1,2}){0,2}")) {
            return -1;
        }
        String[] parts = clean.split(":");
        int first = Integer.parseInt(parts[0]);
        if (parts.length == 1) {
            return first * 60;
        }
        int second = Integer.parseInt(parts[1]);
        if (second >= 60) {
            return -1;
        }
        if (parts.length == 2) {
            return first * 60 + second;
        }
        int third = Integer.parseInt(parts[2]);
        return third >= 60 ? -1 : first * 3600 + second * 60 + third;
    }

    /** "2:35", or "1:02:35" past an hour. */
    public static String format(long seconds) {
        long s = Math.max(0L, seconds);
        return s >= HOUR ? String.format("%d:%02d:%02d", s / 3600L, (s / 60L) % 60L, s % 60L)
                : String.format("%d:%02d", s / 60L, s % 60L);
    }

    /** A time past the hour: "52:30", and "60:00" for its end. */
    public static String formatPast(int secondOfHour) {
        return String.format("%02d:%02d", secondOfHour / 60, secondOfHour % 60);
    }
}
