/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.radio;

import net.minecraft.nbt.NBTTagCompound;

import java.util.Objects;

/**
 * One piece of audio ready to play, as clients are told about it: a recording at a web address, a
 * line of text to be spoken, or (only when naming what to fetch ahead) a library track.
 *
 * Immutable. The station keeps its own list as {@link Cart}s; a cart becomes a clip when it airs,
 * with the call sign and frequency filled in, so later edits do not disturb what is on air.
 */
public final class Clip {

    /** The library track, or -1. */
    public final int track;
    /** What a radio's display shows. */
    public final String name;
    /** The recording's address, or "". */
    public final String url;
    /** The words to speak, spelled for the voice, or "". */
    public final String speech;
    public final String voice;
    public final long durationMs;

    private Clip(int track, String name, String url, String speech, String voice, long durationMs) {
        this.track = track;
        this.name = name;
        this.url = url;
        this.speech = speech;
        this.voice = voice;
        this.durationMs = durationMs;
    }

    public static Clip track(int track) {
        return new Clip(track, "", "", "", "", 0L);
    }

    public static Clip recording(String name, String url, long durationMs) {
        return new Clip(-1, name, url, "", "", durationMs);
    }

    public static Clip speech(String name, String speech, String voice, long durationMs) {
        return new Clip(-1, name, "", speech, voice, durationMs);
    }

    public boolean isSpeech() {
        return !speech.isEmpty();
    }

    public long durationTicks() {
        return (durationMs + 49L) / 50L;
    }

    /** Names the audio itself: the same for the same recording or words, whenever they air. */
    public String audioKey() {
        return track >= 0 ? "track/" + track : isSpeech() ? "say/" + voice + "/" + speech : "url/" + durationMs + "/" + url;
    }

    public NBTTagCompound write() {
        NBTTagCompound tag = new NBTTagCompound();
        if (track >= 0) {
            tag.setInteger("Track", track);
            return tag;
        }
        tag.setString("Name", name);
        if (isSpeech()) {
            tag.setString("Say", speech);
            tag.setString("Voice", voice);
        } else {
            tag.setString("Url", url);
        }
        tag.setLong("Ms", durationMs);
        return tag;
    }

    public static Clip read(NBTTagCompound tag) {
        if (tag.hasKey("Track")) {
            return track(tag.getInteger("Track"));
        }
        return new Clip(-1, tag.getString("Name"), tag.getString("Url"), tag.getString("Say"), tag.getString("Voice"),
                tag.getLong("Ms"));
    }

    @Override
    public boolean equals(Object o) {
        if (!(o instanceof Clip)) {
            return false;
        }
        Clip other = (Clip) o;
        return track == other.track && durationMs == other.durationMs && name.equals(other.name) && url.equals(other.url)
                && speech.equals(other.speech) && voice.equals(other.voice);
    }

    @Override
    public int hashCode() {
        return Objects.hash(track, name, url, speech, voice, durationMs);
    }
}
