/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.api.radio;

/**
 * Lets another mod's radios (a handheld radio, a walkie-talkie with a broadcast band) tune in to
 * LDEncore's FM stations. LDEncore does all the work: it asks its server what reaches each radio,
 * and plays the station through its own audio engine.
 *
 * Meant to be called by reflection, behind {@code Loader.isModLoaded("theatrical")}, so the
 * caller needs nothing of LDEncore at compile time: every signature uses only primitives,
 * {@code String}, {@code String[]} and {@code int[]}. Check {@link #apiVersion()} first and refuse
 * a version you do not know; a later version only ever adds methods.
 *
 * Every method is for the client thread of a game client. On a dedicated server, or with no
 * world loaded, they do nothing and report no signal. Both the client and the server need an
 * LDEncore with this class (the server answers the coverage queries); against an older server
 * every radio simply has no signal.
 *
 * Frequencies are in tenths of a megahertz, FM only, snapped to the odd tenths from 87.9 to
 * 107.9 (879 to 1079). Coverage is judged at the radio's position, which must be within 128
 * blocks of the local player; further away there is no signal.
 */
public final class PortableRadio {

    /** What the client side of LDEncore installs; callers never see it. */
    public interface Backend {
        void tune(String key, int frequencyTenths, float volume01, double x, double y, double z, boolean atListener);

        void release(String key);

        String[] nowPlaying(String key);

        int signal(String key);

        int[] receivable(double x, double y, double z);
    }

    private static volatile Backend backend;

    private PortableRadio() {
    }

    /** LDEncore's client installs its backend at start-up. */
    public static void setBackend(Backend b) {
        backend = b;
    }

    /** 1: tune, release, nowPlaying, signal, receivable. */
    public static int apiVersion() {
        return 1;
    }

    /**
     * Keeps a radio tuned: call it every client tick while the radio is on and on FM, with the
     * same key. A key not refreshed for a second is dropped by itself. One station carried by
     * several radios is played once, from the nearest of them.
     *
     * @param key         the caller's own stable id for this radio, at most 64 characters
     *                    (prefix it with your mod id)
     * @param volume01    the radio's own volume, 0 to 1
     * @param atListener  true for a radio the local player carries: heard in their head rather
     *                    than from x, y, z (which still decide the coverage)
     */
    public static void tune(String key, int frequencyTenths, float volume01, double x, double y, double z, boolean atListener) {
        Backend b = backend;
        if (b != null && key != null) {
            b.tune(key, frequencyTenths, volume01, x, y, z, atListener);
        }
    }

    /** Stops a radio at once (turned off, put away, retuned off FM). */
    public static void release(String key) {
        Backend b = backend;
        if (b != null && key != null) {
            b.release(key);
        }
    }

    /**
     * What the radio is receiving: {callSign, title, artist}, any of which may be "" (a track
     * with no artist, a live stream between titles), or null when nothing reaches it. The last
     * answer known, which may lag the server by up to half a second.
     */
    public static String[] nowPlaying(String key) {
        Backend b = backend;
        return b == null || key == null ? null : b.nowPlaying(key);
    }

    /** How strong the station is at the radio, 0 (nothing) to 100 (next to the antenna). */
    public static int signal(String key) {
        Backend b = backend;
        return b == null || key == null ? 0 : b.signal(key);
    }

    /**
     * The frequencies with a station on them at this position, lowest first, for a radio's scan
     * or seek. The last answer known: keep calling it while scanning and it is refreshed about
     * once a second for the latest position asked. Never null.
     */
    public static int[] receivable(double x, double y, double z) {
        Backend b = backend;
        int[] out = b == null ? null : b.receivable(x, y, z);
        return out == null ? new int[0] : out;
    }
}
