/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.radio;

import net.minecraft.nbt.NBTTagCompound;

import javax.annotation.Nullable;
import java.util.Objects;
import java.util.UUID;

/**
 * What a station is putting on air right now: enough for any client to play the same moment of
 * the same track, wherever it is listening from.
 *
 * Time is in world ticks ({@code World#getTotalWorldTime}), which the server keeps in step on
 * every client, so a receiver across town and the studio monitors next to the desk agree on where
 * in the track they are without any per-listener timing.
 *
 * Immutable; a station makes a new one whenever what is on air changes.
 */
public final class StationProgram {

    /** How long Fade/Stop takes to bring a track down, in ticks. */
    public static final long FADE_TICKS = 40L;

    public static final StationProgram OFF_AIR = new StationProgram(null, "", 0, -1, 0L, -1L);

    @Nullable
    public final UUID stationId;
    public final String callSign;
    /** In tenths of a megahertz: 1011 is 101.1 FM. */
    public final int frequency;
    /** The catalog index on air, or -1 when nothing is. */
    public final int track;
    /** The world tick the track started at; may be before now by any amount. */
    public final long startTick;
    /** The world tick a Fade/Stop began, or -1. */
    public final long fadeTick;

    public StationProgram(@Nullable UUID stationId, String callSign, int frequency, int track, long startTick, long fadeTick) {
        this.stationId = stationId;
        this.callSign = callSign == null ? "" : callSign;
        this.frequency = frequency;
        this.track = track;
        this.startTick = startTick;
        this.fadeTick = fadeTick;
    }

    public boolean isOnAir() {
        return stationId != null && track >= 0;
    }

    /** How far into the track the station is at this world time, in milliseconds. */
    public long positionMs(long worldTime, float partialTicks) {
        return Math.max(0L, (long) ((worldTime - startTick + partialTicks) * 50D));
    }

    /** The fade's gain at this world time: 1 unless a Fade/Stop is running. */
    public float fadeGain(long worldTime) {
        if (fadeTick < 0) {
            return 1F;
        }
        float done = (worldTime - fadeTick) / (float) FADE_TICKS;
        return Math.max(0F, Math.min(1F, 1F - done));
    }

    /**
     * A key that changes whenever a listener must start again: another station, another track or
     * another start. A fade alone does not change it.
     */
    public String streamKey() {
        return isOnAir() ? stationId + "/" + track + "/" + startTick : "";
    }

    @Nullable
    public RadioCatalog.Track getTrack() {
        return RadioCatalog.get().get(track);
    }

    public String frequencyText() {
        return formatFrequency(frequency);
    }

    public static String formatFrequency(int tenths) {
        return (tenths / 10) + "." + (tenths % 10);
    }

    public NBTTagCompound write() {
        NBTTagCompound tag = new NBTTagCompound();
        if (stationId != null) {
            tag.setUniqueId("Station", stationId);
        }
        tag.setString("Call", callSign);
        tag.setInteger("Freq", frequency);
        tag.setInteger("Track", track);
        tag.setLong("Start", startTick);
        tag.setLong("Fade", fadeTick);
        return tag;
    }

    public static StationProgram read(@Nullable NBTTagCompound tag) {
        if (tag == null || !tag.hasUniqueId("Station")) {
            return OFF_AIR;
        }
        return new StationProgram(tag.getUniqueId("Station"), tag.getString("Call"), tag.getInteger("Freq"),
                tag.getInteger("Track"), tag.getLong("Start"), tag.hasKey("Fade") ? tag.getLong("Fade") : -1L);
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) {
            return true;
        }
        if (!(o instanceof StationProgram)) {
            return false;
        }
        StationProgram other = (StationProgram) o;
        return frequency == other.frequency && track == other.track && startTick == other.startTick
                && fadeTick == other.fadeTick && Objects.equals(stationId, other.stationId)
                && callSign.equals(other.callSign);
    }

    @Override
    public int hashCode() {
        return Objects.hash(stationId, callSign, frequency, track, startTick, fadeTick);
    }
}
