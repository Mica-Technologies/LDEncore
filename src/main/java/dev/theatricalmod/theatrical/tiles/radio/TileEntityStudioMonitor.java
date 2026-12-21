/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.tiles.radio;

import dev.theatricalmod.theatrical.radio.RadioStation;
import dev.theatricalmod.theatrical.radio.RadioWorldData;
import dev.theatricalmod.theatrical.radio.StationProgram;

/**
 * A studio monitor speaker: plays the program of the nearest playout workstation, the way a
 * studio's monitors play the air feed. No tuning, no antenna needed.
 */
public class TileEntityStudioMonitor extends TileEntityRadioPlayer {

    /** How far from its workstation a monitor still picks up the studio feed, in blocks. */
    public static final double STUDIO_RANGE = 16D;

    @Override
    protected StationProgram resolve() {
        RadioStation station = RadioWorldData.get(world).nearestStation(pos, STUDIO_RANGE);
        return station == null ? StationProgram.OFF_AIR : station.getProgram();
    }
}
