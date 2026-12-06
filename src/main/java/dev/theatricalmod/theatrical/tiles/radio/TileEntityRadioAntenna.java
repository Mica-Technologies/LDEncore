/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.tiles.radio;

import dev.theatricalmod.theatrical.TheatricalConfigHandler;
import dev.theatricalmod.theatrical.radio.RadioRegistry;
import dev.theatricalmod.theatrical.radio.StationProgram;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.ITickable;

import javax.annotation.Nullable;

/**
 * A broadcast antenna. It carries the nearest playout workstation's program (its studio link)
 * out to every receiver tuned to that station within its range, and the higher it stands the
 * further it reaches, so a station's antenna belongs on a tall mast.
 *
 * It holds no state of its own worth saving: the link is found again a moment after loading.
 */
public class TileEntityRadioAntenna extends TileEntity implements ITickable {

    private static final int RELINK_TICKS = 40;

    @Nullable
    private TileEntityPlayoutWorkstation station;
    private int ticks = RELINK_TICKS;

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
        if (world.isRemote || ++ticks < RELINK_TICKS) {
            return;
        }
        ticks = 0;
        station = RadioRegistry.nearestStation(world, pos, TheatricalConfigHandler.RADIO.studioLinkRange);
    }

    /** The workstation this antenna carries, if it is still there. */
    @Nullable
    public TileEntityPlayoutWorkstation getStation() {
        if (station != null && (station.isInvalid() || station.getWorld() != world)) {
            station = null;
        }
        return station;
    }

    /** What this antenna is sending out now. */
    public StationProgram getCarried() {
        TileEntityPlayoutWorkstation linked = getStation();
        return linked == null ? StationProgram.OFF_AIR : linked.getProgram();
    }

    /** How far this antenna reaches, in blocks: more the higher it stands. */
    public int getRange() {
        TheatricalConfigHandler.Radio config = TheatricalConfigHandler.RADIO;
        int height = Math.max(0, pos.getY() - 63);
        long range = config.baseRange + (long) height * config.rangePerBlockOfHeight;
        return (int) Math.min(config.maxRange, range);
    }
}
