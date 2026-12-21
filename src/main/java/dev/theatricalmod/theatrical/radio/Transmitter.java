/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.radio;

import dev.theatricalmod.theatrical.TheatricalConfigHandler;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.BlockPos;

import javax.annotation.Nullable;
import java.util.UUID;

/**
 * An FM antenna as the world knows it: where it stands, which station it carries, on what
 * frequency, and how far it reaches. Kept in {@link RadioWorldData}, so a transmitter covers its
 * area whether or not its own chunk is loaded.
 *
 * A transmitter either links itself to the nearest station within the studio-link range (as every
 * antenna did before it had settings) or carries one station picked by id, from any distance,
 * the way a real station feeds a far-off transmitter over a studio-transmitter link. Its
 * frequency is the station's own unless it has one set, which is how one station goes out on
 * two frequencies in two places.
 */
public final class Transmitter {

    public static final int MIN_RANGE = 16;

    public final BlockPos pos;
    /** The station picked on the transmitter's screen, or null to link to the nearest one. */
    @Nullable
    private UUID chosen;
    /** The station it carries now: the chosen one, or the nearest it found. */
    @Nullable
    private UUID linked;
    /** Its own frequency in tenths, or 0 for the station's. */
    private int frequency;
    private int range;

    @Nullable
    private StationProgram cachedBase;
    @Nullable
    private StationProgram cachedProgram;

    public Transmitter(BlockPos pos, int range) {
        this.pos = pos;
        this.range = clampRange(range);
    }

    /** The range an antenna starts with: more the higher it stands, as antennas always worked. */
    public static int defaultRange(BlockPos pos) {
        TheatricalConfigHandler.Radio config = TheatricalConfigHandler.RADIO;
        int height = Math.max(0, pos.getY() - 63);
        long r = config.baseRange + (long) height * config.rangePerBlockOfHeight;
        return (int) Math.min(config.maxRange, r);
    }

    public static int clampRange(int range) {
        return Math.max(MIN_RANGE, Math.min(TheatricalConfigHandler.RADIO.transmitterRangeLimit, range));
    }

    @Nullable
    public UUID getChosen() {
        return chosen;
    }

    public void setChosen(@Nullable UUID chosen) {
        this.chosen = chosen;
        this.linked = chosen;
    }

    @Nullable
    public UUID getLinked() {
        return chosen != null ? chosen : linked;
    }

    void setLinked(@Nullable UUID linked) {
        this.linked = linked;
    }

    public int getFrequency() {
        return frequency;
    }

    /** 0 follows the station; anything else is snapped to an FM channel. */
    public void setFrequency(int tenths) {
        this.frequency = tenths <= 0 ? 0 : StationProgram.snapFrequency(tenths);
        // The carried program is cached per station program; it no longer matches.
        this.cachedBase = null;
    }

    public int getRange() {
        // Clamped on read as well: the server's limit may have been lowered since it was set.
        return clampRange(range);
    }

    public void setRange(int range) {
        this.range = clampRange(range);
    }

    /** What this transmitter sends out given its station's program, on its own frequency. */
    StationProgram carry(StationProgram base) {
        if (base != cachedBase) {
            cachedBase = base;
            cachedProgram = frequency > 0 ? base.onFrequency(frequency) : base;
        }
        return cachedProgram;
    }

    public NBTTagCompound write() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setLong("Pos", pos.toLong());
        if (chosen != null) {
            tag.setUniqueId("Chosen", chosen);
        }
        if (linked != null) {
            tag.setUniqueId("Linked", linked);
        }
        tag.setInteger("Freq", frequency);
        tag.setInteger("Range", range);
        return tag;
    }

    /** Settings only, for the antenna tile's own copy (a cloned antenna keeps them). */
    public NBTTagCompound writeSettings() {
        NBTTagCompound tag = write();
        tag.removeTag("Pos");
        tag.removeTag("Linked");
        return tag;
    }

    public void readSettings(NBTTagCompound tag) {
        chosen = tag.hasUniqueId("Chosen") ? tag.getUniqueId("Chosen") : null;
        linked = tag.hasUniqueId("Linked") ? tag.getUniqueId("Linked") : chosen;
        frequency = tag.getInteger("Freq");
        cachedBase = null;
        range = tag.hasKey("Range") ? tag.getInteger("Range") : defaultRange(pos);
    }

    public static Transmitter read(NBTTagCompound tag) {
        BlockPos pos = BlockPos.fromLong(tag.getLong("Pos"));
        Transmitter t = new Transmitter(pos, defaultRange(pos));
        t.readSettings(tag);
        return t;
    }
}
