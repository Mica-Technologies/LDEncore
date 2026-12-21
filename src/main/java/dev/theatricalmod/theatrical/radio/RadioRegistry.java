/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.radio;

import dev.theatricalmod.theatrical.tiles.radio.TileEntityPlayoutWorkstation;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityRadioPlayer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * The loaded workstations and players (radios, studio speakers) in each world, so the audio
 * engine and the console renderer look through a short list instead of searching the world.
 *
 * Tiles join in onLoad and leave when invalidated or unloaded. Both sides keep their own lists
 * (the worlds are different objects). Worlds are weak keys, so a world that is gone takes its
 * lists with it.
 *
 * Coverage is not worked out here: stations and transmitters live in {@link RadioWorldData},
 * which does not depend on anything being loaded. {@link #tune} is the shortcut to it.
 */
public final class RadioRegistry {

    private static final Map<World, Set<TileEntityPlayoutWorkstation>> CONSOLES = new WeakHashMap<>();
    private static final Map<World, Set<TileEntityRadioPlayer>> PLAYERS = new WeakHashMap<>();

    private RadioRegistry() {
    }

    private static <T extends TileEntity> Set<T> set(Map<World, Set<T>> map, World world) {
        return map.computeIfAbsent(world, w -> Collections.newSetFromMap(new IdentityHashMap<>()));
    }

    public static void add(TileEntity tile) {
        World world = tile.getWorld();
        if (world == null) {
            return;
        }
        if (tile instanceof TileEntityPlayoutWorkstation) {
            set(CONSOLES, world).add((TileEntityPlayoutWorkstation) tile);
        } else if (tile instanceof TileEntityRadioPlayer) {
            set(PLAYERS, world).add((TileEntityRadioPlayer) tile);
        }
    }

    public static void remove(TileEntity tile) {
        World world = tile.getWorld();
        if (world == null) {
            return;
        }
        Set<?> set = tile instanceof TileEntityPlayoutWorkstation ? CONSOLES.get(world)
                : tile instanceof TileEntityRadioPlayer ? PLAYERS.get(world) : null;
        if (set != null) {
            set.remove(tile);
        }
    }

    public static List<TileEntityRadioPlayer> players(World world) {
        Set<TileEntityRadioPlayer> set = PLAYERS.get(world);
        return set == null ? Collections.emptyList() : new ArrayList<>(set);
    }

    /** The nearest loaded workstation within range of a position, or null. Either side. */
    @Nullable
    public static TileEntityPlayoutWorkstation nearestConsole(World world, BlockPos pos, double range) {
        Set<TileEntityPlayoutWorkstation> set = CONSOLES.get(world);
        if (set == null) {
            return null;
        }
        TileEntityPlayoutWorkstation best = null;
        double bestSq = range * range;
        for (TileEntityPlayoutWorkstation console : set) {
            if (console.isInvalid()) {
                continue;
            }
            double d = console.getPos().distanceSq(pos);
            if (d <= bestSq) {
                bestSq = d;
                best = console;
            }
        }
        return best;
    }

    /** Server: what a receiver at this position hears on this frequency. */
    public static StationProgram tune(World world, BlockPos pos, int frequency) {
        return RadioWorldData.get(world).receive(pos.getX() + 0.5D, pos.getY() + 0.5D, pos.getZ() + 0.5D, frequency).program;
    }
}
