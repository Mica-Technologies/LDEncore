/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.radio;

import dev.theatricalmod.theatrical.tiles.radio.TileEntityPlayoutWorkstation;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityRadioAntenna;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityRadioPlayer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The loaded workstations, antennas and players in each world, so a receiver asks "which
 * antennas are on 101.1" of a short list instead of searching the world.
 *
 * Tiles join in onLoad and leave when invalidated or unloaded. Both sides keep their own lists
 * (the worlds are different objects); the client's players are what the audio engine plays.
 * Worlds are weak keys, so a world that is gone takes its lists with it.
 */
public final class RadioRegistry {

    private static final Map<World, Set<TileEntityPlayoutWorkstation>> STATIONS = new WeakHashMap<>();
    private static final Map<World, Set<TileEntityRadioAntenna>> ANTENNAS = new WeakHashMap<>();
    private static final Map<World, Set<TileEntityRadioPlayer>> PLAYERS = new WeakHashMap<>();

    private RadioRegistry() {
    }

    private static <T extends TileEntity> Set<T> set(Map<World, Set<T>> map, World world) {
        return map.computeIfAbsent(world, w -> Collections.newSetFromMap(new java.util.IdentityHashMap<>()));
    }

    public static void add(TileEntity tile) {
        World world = tile.getWorld();
        if (world == null) {
            return;
        }
        if (tile instanceof TileEntityPlayoutWorkstation) {
            set(STATIONS, world).add((TileEntityPlayoutWorkstation) tile);
        } else if (tile instanceof TileEntityRadioAntenna) {
            set(ANTENNAS, world).add((TileEntityRadioAntenna) tile);
        } else if (tile instanceof TileEntityRadioPlayer) {
            set(PLAYERS, world).add((TileEntityRadioPlayer) tile);
        }
    }

    public static void remove(TileEntity tile) {
        World world = tile.getWorld();
        if (world == null) {
            return;
        }
        Set<?> set = tile instanceof TileEntityPlayoutWorkstation ? STATIONS.get(world)
                : tile instanceof TileEntityRadioAntenna ? ANTENNAS.get(world)
                : tile instanceof TileEntityRadioPlayer ? PLAYERS.get(world) : null;
        if (set != null) {
            set.remove(tile);
        }
    }

    public static List<TileEntityPlayoutWorkstation> stations(World world) {
        Set<TileEntityPlayoutWorkstation> set = STATIONS.get(world);
        return set == null ? Collections.emptyList() : new ArrayList<>(set);
    }

    public static List<TileEntityRadioAntenna> antennas(World world) {
        Set<TileEntityRadioAntenna> set = ANTENNAS.get(world);
        return set == null ? Collections.emptyList() : new ArrayList<>(set);
    }

    public static List<TileEntityRadioPlayer> players(World world) {
        Set<TileEntityRadioPlayer> set = PLAYERS.get(world);
        return set == null ? Collections.emptyList() : new ArrayList<>(set);
    }

    /** The nearest loaded workstation within range of a position, or null. */
    @Nullable
    public static TileEntityPlayoutWorkstation nearestStation(World world, BlockPos pos, double range) {
        Set<TileEntityPlayoutWorkstation> set = STATIONS.get(world);
        if (set == null) {
            return null;
        }
        TileEntityPlayoutWorkstation best = null;
        double bestSq = range * range;
        for (TileEntityPlayoutWorkstation station : set) {
            if (station.isInvalid()) {
                continue;
            }
            double d = station.getPos().distanceSq(pos);
            if (d <= bestSq) {
                bestSq = d;
                best = station;
            }
        }
        return best;
    }

    /**
     * The program a receiver at this position hears on this frequency: the on-air station of the
     * nearest antenna that reaches it, or off-air.
     */
    public static StationProgram tune(World world, BlockPos pos, int frequency) {
        Set<TileEntityRadioAntenna> set = ANTENNAS.get(world);
        if (set == null) {
            return StationProgram.OFF_AIR;
        }
        StationProgram best = StationProgram.OFF_AIR;
        double bestSq = Double.MAX_VALUE;
        for (TileEntityRadioAntenna antenna : set) {
            if (antenna.isInvalid()) {
                continue;
            }
            StationProgram program = antenna.getCarried();
            if (program.stationId == null || program.frequency != frequency) {
                continue;
            }
            double range = antenna.getRange();
            double d = antenna.getPos().distanceSq(pos);
            if (d <= range * range && d < bestSq) {
                bestSq = d;
                best = program;
            }
        }
        return best;
    }
}
