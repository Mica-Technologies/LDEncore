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
 * A program is either a catalog track ({@link #track} at or above 0) or a live stream
 * ({@link #liveUrl} not empty), or one of the station's own clips ({@link #clip}). A live stream
 * has no position: every listener joins it as it is.
 *
 * A Legal ID that cut into something carries it as its {@link #tail}: a client already playing that
 * keeps it going under the ID until {@link #tailCut}.
 *
 * The studio's microphone ({@link #mic}) goes over all of this, or on its own when nothing else is on.
 * The voice itself travels in packets of its own ({@code VoiceRelay}); the program only says it is on.
 *
 * Immutable; a station makes a new one whenever what is on air changes.
 */
public final class StationProgram {

    /** How long Fade/Stop takes to bring a track down, in ticks. */
    public static final long FADE_TICKS = 40L;

    public static final StationProgram OFF_AIR = new StationProgram(null, "", 0, -1, 0L, -1L, "", "");

    @Nullable
    public final UUID stationId;
    public final String callSign;
    /** In tenths of a megahertz: 1011 is 101.1 FM. */
    public final int frequency;
    /** The catalog index on air, or -1 when nothing is (or a live stream is). */
    public final int track;
    /** The world tick the track started at; may be before now by any amount. */
    public final long startTick;
    /** The world tick the fade-out begins or began, or -1. Ahead of time for an item with a set length. */
    public final long fadeTick;
    /** The live stream's name as the station lists it, or "". */
    public final String liveName;
    /** The live stream's address, or "" when the program is not a live stream. */
    public final String liveUrl;
    /** The station's own recording or spoken line on air, or null. */
    @Nullable
    public final Clip clip;
    /** What this program interrupted, or null. */
    @Nullable
    public final StationProgram tail;
    /** The world tick the tail falls silent. */
    public final long tailCut;
    /** Audio that will be wanted at short notice, to fetch ahead of time, or null. */
    @Nullable
    public final Clip standby;
    /** What the log plays next, to fetch before it is due, or null. */
    @Nullable
    public final Clip upNext;
    /** Who is talking on the studio's microphone, over whatever else is on air; "" when it is off. */
    public final String mic;

    public StationProgram(@Nullable UUID stationId, String callSign, int frequency, int track, long startTick, long fadeTick) {
        this(stationId, callSign, frequency, track, startTick, fadeTick, "", "");
    }

    public StationProgram(@Nullable UUID stationId, String callSign, int frequency, int track, long startTick, long fadeTick,
                          String liveName, String liveUrl) {
        this(stationId, callSign, frequency, track, startTick, fadeTick, liveName, liveUrl, null, null, -1L, null, null, "");
    }

    public StationProgram(@Nullable UUID stationId, String callSign, int frequency, int track, long startTick, long fadeTick,
                          String liveName, String liveUrl, @Nullable Clip clip, @Nullable StationProgram tail, long tailCut,
                          @Nullable Clip standby, @Nullable Clip upNext, String mic) {
        this.upNext = upNext;
        this.mic = mic == null ? "" : mic;
        this.clip = clip;
        this.tail = tail;
        this.tailCut = tailCut;
        this.standby = standby;
        this.stationId = stationId;
        this.callSign = callSign == null ? "" : callSign;
        this.frequency = frequency;
        this.track = track;
        this.startTick = startTick;
        this.fadeTick = fadeTick;
        this.liveName = liveName == null ? "" : liveName;
        this.liveUrl = liveUrl == null ? "" : liveUrl;
    }

    /** The same program as sent out on another frequency (a second transmitter). */
    public StationProgram onFrequency(int otherFrequency) {
        if (otherFrequency == frequency || stationId == null) {
            return this;
        }
        return new StationProgram(stationId, callSign, otherFrequency, track, startTick, fadeTick, liveName, liveUrl,
                clip, tail, tailCut, standby, upNext, mic);
    }

    public boolean isLive() {
        return !liveUrl.isEmpty();
    }

    public boolean isOnAir() {
        return hasProgramme() || isMicOpen();
    }

    /** Whether something besides the microphone is on air. */
    public boolean hasProgramme() {
        return stationId != null && (track >= 0 || clip != null || isLive());
    }

    public boolean isMicOpen() {
        return stationId != null && !mic.isEmpty();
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
     * another start. A fade alone does not change it, and neither does the frequency it arrives on.
     */
    public String streamKey() {
        if (!hasProgramme()) {
            return "";
        }
        if (clip != null) {
            return stationId + "/clip/" + clip.audioKey() + "/" + startTick;
        }
        return isLive() ? stationId + "/live/" + liveUrl + "/" + startTick : stationId + "/" + track + "/" + startTick;
    }

    @Nullable
    public RadioCatalog.Track getTrack() {
        return RadioCatalog.get().get(track);
    }

    /** What a radio's display shows for the program: the track's title or the stream's name. */
    public String title() {
        if (isLive()) {
            return liveName;
        }
        if (clip != null) {
            return clip.name;
        }
        RadioCatalog.Track t = getTrack();
        return t != null ? t.title : isMicOpen() ? "Live: " + mic : "";
    }

    public String frequencyText() {
        return formatFrequency(frequency);
    }

    public static String formatFrequency(int tenths) {
        return (tenths / 10) + "." + (tenths % 10);
    }

    /** Snaps a frequency to the FM channels: odd tenths from 87.9 to 107.9 (the Americas' raster). */
    public static int snapFrequency(int tenths) {
        int f = Math.max(RadioStation.MIN_FREQUENCY, Math.min(RadioStation.MAX_FREQUENCY, tenths));
        if ((f & 1) == 0) {
            f++;
        }
        return Math.min(RadioStation.MAX_FREQUENCY, f);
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
        if (isLive()) {
            tag.setString("LiveName", liveName);
            tag.setString("LiveUrl", liveUrl);
        }
        if (clip != null) {
            tag.setTag("Clip", clip.write());
        }
        if (tail != null) {
            tag.setTag("Tail", tail.write());
            tag.setLong("TailCut", tailCut);
        }
        if (standby != null) {
            tag.setTag("Standby", standby.write());
        }
        if (upNext != null) {
            tag.setTag("UpNext", upNext.write());
        }
        if (!mic.isEmpty()) {
            tag.setString("Mic", mic);
        }
        return tag;
    }

    public static StationProgram read(@Nullable NBTTagCompound tag) {
        if (tag == null || !tag.hasUniqueId("Station")) {
            return OFF_AIR;
        }
        return new StationProgram(tag.getUniqueId("Station"), tag.getString("Call"), tag.getInteger("Freq"),
                tag.getInteger("Track"), tag.getLong("Start"), tag.hasKey("Fade") ? tag.getLong("Fade") : -1L,
                tag.getString("LiveName"), tag.getString("LiveUrl"),
                tag.hasKey("Clip") ? Clip.read(tag.getCompoundTag("Clip")) : null,
                tag.hasKey("Tail") ? read(tag.getCompoundTag("Tail")) : null, tag.getLong("TailCut"),
                tag.hasKey("Standby") ? Clip.read(tag.getCompoundTag("Standby")) : null,
                tag.hasKey("UpNext") ? Clip.read(tag.getCompoundTag("UpNext")) : null, tag.getString("Mic"));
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
                && callSign.equals(other.callSign) && liveName.equals(other.liveName) && liveUrl.equals(other.liveUrl)
                && Objects.equals(clip, other.clip) && Objects.equals(standby, other.standby)
                && Objects.equals(upNext, other.upNext) && mic.equals(other.mic)
                && Objects.equals(tail, other.tail) && (tail == null || tailCut == other.tailCut);
    }

    @Override
    public int hashCode() {
        return Objects.hash(stationId, callSign, frequency, track, startTick, fadeTick, liveUrl, clip);
    }
}
