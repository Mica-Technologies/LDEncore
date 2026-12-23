/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.radio;

import net.minecraft.nbt.NBTTagCompound;

/**
 * A station's own piece of audio, besides the library: a spot (a recording at a web address: an
 * ad, a news report, a recorded Legal ID) or a spoken Legal ID (text for a computer voice).
 *
 * The log, breaks, hot buttons and Legal IDs name audio by one number: a library track by its
 * index, a cart by {@link #ref()}, which is always below -1.
 */
public final class Cart {

    public static final int MAX_NAME = 32;
    public static final int MAX_TEXT = 200;
    public static final long MIN_MS = 500L;
    public static final long MAX_RECORDING_MS = 60L * 60_000L;
    public static final long MAX_SPEECH_MS = 120_000L;

    public final int id;
    public final String name;
    public final String url;
    /** The text to speak, where {call} and {freq} stand for the station's own. */
    public final String text;
    public final String voice;
    private long durationMs;
    /** Which words and voice {@link #durationMs} was measured with; 0 while it is only an estimate. */
    private int measuredFor;

    private Cart(int id, String name, String url, String text, String voice, long durationMs, int measuredFor) {
        this.id = id;
        this.name = name;
        this.url = url;
        this.text = text;
        this.voice = voice;
        this.durationMs = durationMs;
        this.measuredFor = measuredFor;
    }

    static Cart recording(int id, String name, String url, long durationMs) {
        return new Cart(id, name, url, "", "", clamp(durationMs, MAX_RECORDING_MS), 0);
    }

    static Cart speech(int id, String text, String voice) {
        return new Cart(id, "", "", text, voice, 0L, 0);
    }

    private static long clamp(long ms, long max) {
        return Math.max(MIN_MS, Math.min(max, ms));
    }

    public static int refOf(int cartId) {
        return -1 - cartId;
    }

    public static boolean isCartRef(int ref) {
        return ref < -1;
    }

    static int idOf(int ref) {
        return -1 - ref;
    }

    public int ref() {
        return refOf(id);
    }

    public boolean isSpeech() {
        return !text.isEmpty();
    }

    // --- Speech ---

    /** The text as a listener reads it. */
    public String displayText(String callSign, int frequency) {
        return fill(callSign, frequency);
    }

    /**
     * The text as the voice is given it. The call sign is spelled out, because a voice reads one
     * it can pronounce (WABC) as a word.
     */
    public String spokenText(String callSign, int frequency) {
        String letters = callSign.replaceAll("[^A-Za-z0-9]", "").replaceAll("(?<=.)(?=.)", " ");
        return fill(letters, frequency);
    }

    private String fill(String call, int frequency) {
        return text.replace("{call}", call).replace("{freq}", StationProgram.formatFrequency(frequency));
    }

    /** Identifies the words and voice, so a length measured for other words is not trusted. Never 0. */
    public int speechHash(String callSign, int frequency) {
        int h = (voice + "|" + spokenText(callSign, frequency)).hashCode();
        return h == 0 ? 1 : h;
    }

    public boolean needsMeasuring(String callSign, int frequency) {
        return isSpeech() && measuredFor != speechHash(callSign, frequency);
    }

    void setMeasured(long ms, int hash) {
        durationMs = clamp(ms, MAX_SPEECH_MS);
        measuredFor = hash;
    }

    /** How long it plays. Speech nobody has measured yet is given a generous guess from its length. */
    public long durationMs(String callSign, int frequency) {
        if (!needsMeasuring(callSign, frequency)) {
            return durationMs;
        }
        return clamp(1500L + 90L * spokenText(callSign, frequency).length(), MAX_SPEECH_MS);
    }

    public Clip toClip(String callSign, int frequency) {
        long ms = durationMs(callSign, frequency);
        return isSpeech() ? Clip.speech(displayText(callSign, frequency), spokenText(callSign, frequency), voice, ms)
                : Clip.recording(name, url, ms);
    }

    // --- Save ---

    NBTTagCompound write() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("Id", id);
        tag.setLong("Ms", durationMs);
        if (isSpeech()) {
            tag.setString("Text", text);
            tag.setString("Voice", voice);
            tag.setInteger("For", measuredFor);
        } else {
            tag.setString("Name", name);
            tag.setString("Url", url);
        }
        return tag;
    }

    static Cart read(NBTTagCompound tag) {
        return new Cart(tag.getInteger("Id"), tag.getString("Name"), tag.getString("Url"), tag.getString("Text"),
                tag.getString("Voice"), tag.getLong("Ms"), tag.getInteger("For"));
    }
}
