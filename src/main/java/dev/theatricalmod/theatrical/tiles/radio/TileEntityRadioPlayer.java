/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.tiles.radio;

import dev.theatricalmod.theatrical.radio.RadioRegistry;
import dev.theatricalmod.theatrical.radio.StationProgram;
import dev.theatricalmod.theatrical.tiles.TileEntityTheatricalBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ITickable;

import javax.annotation.Nullable;

/**
 * Something that plays a station out loud: a radio, or a studio speaker.
 *
 * The server works out which program it hears (the subclass says how) twice a second and syncs
 * it only when it changes, which is when a track starts or stops, not as it plays: the client
 * works out where in the track it is from the program's start tick. The client's audio engine
 * then plays each station once, from the nearest player of it.
 */
public abstract class TileEntityRadioPlayer extends TileEntityTheatricalBase implements ITickable {

    private static final int RESOLVE_TICKS = 10;

    private StationProgram program = StationProgram.OFF_AIR;
    private boolean powered = true;
    /** 0 to 100. */
    private int volume = 80;
    private int ticks = RESOLVE_TICKS;

    /** Which program this player hears now; called on the server only. */
    protected abstract StationProgram resolve();

    @Override
    public void onLoad() {
        super.onLoad();
        RadioRegistry.add(this);
    }

    @Override
    public void invalidate() {
        super.invalidate();
        RadioRegistry.remove(this);
    }

    @Override
    public void onChunkUnload() {
        super.onChunkUnload();
        RadioRegistry.remove(this);
    }

    @Override
    public void update() {
        if (world.isRemote || ++ticks < RESOLVE_TICKS) {
            return;
        }
        ticks = 0;
        refresh();
    }

    /** Re-reads the program now and syncs it if it changed. */
    public void refresh() {
        StationProgram next = powered ? resolve() : StationProgram.OFF_AIR;
        if (!next.equals(program)) {
            program = next;
            sync();
        }
    }

    public StationProgram getProgram() {
        return program;
    }

    public boolean isPowered() {
        return powered;
    }

    public void setPowered(boolean powered) {
        this.powered = powered;
        refresh();
        sync();
    }

    public int getVolume() {
        return volume;
    }

    public void setVolume(int volume) {
        this.volume = Math.max(0, Math.min(100, volume));
        sync();
    }

    @Override
    public void readNBT(NBTTagCompound nbt) {
        program = StationProgram.read(nbt.hasKey("Program") ? nbt.getCompoundTag("Program") : null);
        powered = !nbt.hasKey("Powered") || nbt.getBoolean("Powered");
        volume = nbt.hasKey("Volume") ? nbt.getInteger("Volume") : 80;
    }

    @Override
    public NBTTagCompound getNBT(@Nullable NBTTagCompound nbt) {
        NBTTagCompound tag = super.getNBT(nbt);
        tag.setTag("Program", program.write());
        tag.setBoolean("Powered", powered);
        tag.setInteger("Volume", volume);
        return tag;
    }
}
