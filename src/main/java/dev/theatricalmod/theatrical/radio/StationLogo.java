/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.radio;

/**
 * What a station's logo may be: a PNG small enough to travel and be saved with the station. The
 * client that sets one makes it so; the server checks, since every player near the desk decodes it.
 */
public final class StationLogo {

    public static final int MAX_WIDTH = 96;
    public static final int MAX_HEIGHT = 64;
    /** Below what a client may send in one packet (32767). */
    public static final int MAX_BYTES = 24_000;

    private static final int[] SIGNATURE = {0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13, 'I', 'H', 'D', 'R'};

    private StationLogo() {
    }

    public static boolean isAcceptable(byte[] png) {
        if (png.length < 33 || png.length > MAX_BYTES) {
            return false;
        }
        for (int i = 0; i < SIGNATURE.length; i++) {
            if ((png[i] & 0xFF) != SIGNATURE[i]) {
                return false;
            }
        }
        int width = number(png, 16);
        int height = number(png, 20);
        return width > 0 && width <= MAX_WIDTH && height > 0 && height <= MAX_HEIGHT;
    }

    private static int number(byte[] data, int at) {
        return (data[at] & 0xFF) << 24 | (data[at + 1] & 0xFF) << 16 | (data[at + 2] & 0xFF) << 8 | (data[at + 3] & 0xFF);
    }
}
