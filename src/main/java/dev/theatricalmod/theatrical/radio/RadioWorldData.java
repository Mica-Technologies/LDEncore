/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.radio;

import dev.theatricalmod.theatrical.TheatricalConfigHandler;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityPlayoutWorkstation;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityRadioAntenna;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.storage.MapStorage;
import net.minecraft.world.storage.WorldSavedData;
import net.minecraftforge.common.util.Constants;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeSet;
import java.util.UUID;

/**
 * Every radio station and transmitter in one dimension, saved with the world
 * ({@code data/theatrical_radio.dat} in the dimension's folder) and ticked from the world tick.
 *
 * This is why a radio across town keeps its signal: a station plays through its log, and a
 * transmitter covers its area, whether or not anyone is near the studio or the tower. Before
 * this, both lived only in their tiles, and a receiver went silent as soon as the antenna's chunk
 * unloaded.
 *
 * Server only. The blocks keep the records current: a workstation or antenna adds its record when
 * it loads and removes it when it is broken. Records whose block has gone some other way (an
 * editor that skips breakBlock) are dropped the next time their chunk is loaded and checked.
 */
public final class RadioWorldData extends WorldSavedData {

    public static final String NAME = "theatrical_radio";

    private static final int LINK_TICKS = 40;
    private static final int CHECK_TICKS = 200;
    private static final int MIC_TICKS = 10;

    private final Map<UUID, RadioStation> stations = new LinkedHashMap<>();
    private final Map<BlockPos, Transmitter> transmitters = new HashMap<>();
    private int ticks;

    public RadioWorldData(String name) {
        super(name);
    }

    public RadioWorldData() {
        this(NAME);
    }

    /** The data of this world's dimension, loaded or created. Server worlds only. */
    public static RadioWorldData get(World world) {
        MapStorage storage = world.getPerWorldStorage();
        RadioWorldData data = (RadioWorldData) storage.getOrLoadData(RadioWorldData.class, NAME);
        if (data == null) {
            data = new RadioWorldData();
            storage.setData(NAME, data);
        }
        return data;
    }

    // --- Stations ---

    @Nullable
    public RadioStation station(@Nullable UUID id) {
        return id == null ? null : stations.get(id);
    }

    public Collection<RadioStation> stations() {
        return Collections.unmodifiableCollection(stations.values());
    }

    public void putStation(RadioStation station) {
        stations.put(station.getId(), station);
        markDirty();
    }

    public void removeStation(UUID id) {
        if (stations.remove(id) != null) {
            markDirty();
        }
    }

    public void moveStation(RadioStation station, BlockPos home) {
        station.setHome(home);
        markDirty();
    }

    /** The nearest station whose workstation is within range of a position, or null. */
    @Nullable
    public RadioStation nearestStation(BlockPos pos, double range) {
        RadioStation best = null;
        double bestSq = range * range;
        for (RadioStation station : stations.values()) {
            double d = station.getHome().distanceSq(pos);
            if (d <= bestSq) {
                bestSq = d;
                best = station;
            }
        }
        return best;
    }

    // --- Transmitters ---

    @Nullable
    public Transmitter transmitter(BlockPos pos) {
        return transmitters.get(pos);
    }

    public Collection<Transmitter> transmitters() {
        return Collections.unmodifiableCollection(transmitters.values());
    }

    public Transmitter ensureTransmitter(BlockPos pos, @Nullable NBTTagCompound settings) {
        Transmitter t = transmitters.get(pos);
        if (t == null) {
            t = new Transmitter(pos.toImmutable(), Transmitter.defaultRange(pos));
            if (settings != null && !settings.isEmpty()) {
                t.readSettings(settings);
            }
            transmitters.put(t.pos, t);
            relink(t);
            markDirty();
        }
        return t;
    }

    public void removeTransmitter(BlockPos pos) {
        if (transmitters.remove(pos) != null) {
            markDirty();
        }
    }

    private void relink(Transmitter t) {
        if (t.getChosen() != null) {
            return;
        }
        RadioStation nearest = nearestStation(t.pos, TheatricalConfigHandler.RADIO.studioLinkRange);
        UUID id = nearest == null ? null : nearest.getId();
        if (!java.util.Objects.equals(id, t.getLinked())) {
            t.setLinked(id);
            markDirty();
        }
    }

    /** What a transmitter is sending now. */
    public StationProgram carried(Transmitter t) {
        RadioStation station = station(t.getLinked());
        return station == null ? StationProgram.OFF_AIR : t.carry(station.getProgram());
    }

    // --- Reception ---

    /** What reaches a receiver: the program and how strong it is, 0 to 100. */
    public static final class Reception {
        public static final Reception NONE = new Reception(StationProgram.OFF_AIR, 0);

        public final StationProgram program;
        public final int signal;

        Reception(StationProgram program, int signal) {
            this.program = program;
            this.signal = signal;
        }
    }

    /**
     * The program a receiver at this position hears on this frequency: the on-air station of the
     * transmitter on that frequency that reaches it most strongly, or nothing.
     */
    public Reception receive(double x, double y, double z, int frequency) {
        Reception best = Reception.NONE;
        for (Transmitter t : transmitters.values()) {
            StationProgram program = carried(t);
            if (program.stationId == null || program.frequency != frequency) {
                continue;
            }
            int signal = signal(t, x, y, z);
            if (signal > best.signal) {
                best = new Reception(program, signal);
            }
        }
        return best;
    }

    /** The frequencies with a station on them at this position, lowest first. */
    public int[] receivable(double x, double y, double z) {
        TreeSet<Integer> found = new TreeSet<>();
        for (Transmitter t : transmitters.values()) {
            StationProgram program = carried(t);
            if (program.stationId != null && signal(t, x, y, z) > 0) {
                found.add(program.frequency);
            }
        }
        int[] out = new int[found.size()];
        int i = 0;
        for (int f : found) {
            out[i++] = f;
        }
        return out;
    }

    /** 100 at the antenna, falling to 1 at the edge of its range; 0 beyond it. */
    private static int signal(Transmitter t, double x, double y, double z) {
        double dx = t.pos.getX() + 0.5D - x;
        double dy = t.pos.getY() + 0.5D - y;
        double dz = t.pos.getZ() + 0.5D - z;
        double d = Math.sqrt(dx * dx + dy * dy + dz * dz);
        double range = t.getRange();
        if (d > range) {
            return 0;
        }
        return Math.max(1, (int) Math.round(100D * (1D - d / range)));
    }

    // --- Ticking ---

    /** Once a world tick, server side. */
    public void tick(World world) {
        long now = world.getTotalWorldTime();
        long localMs = localClockMs();
        List<RadioStation> changed = null;
        for (RadioStation station : stations.values()) {
            UUID main = station.getMicPlayer(RadioStation.MAIN_MIC);
            UUID guest = station.getMicPlayer(RadioStation.GUEST_MIC);
            if (station.update(now, localMs)) {
                // Nothing has come from a microphone for a while.
                if (main != null && station.micOf(main) < 0) {
                    VoiceRelay.tellClosed(world, main, station.getId());
                }
                if (guest != null && station.micOf(guest) < 0) {
                    VoiceRelay.tellClosed(world, guest, station.getId());
                }
                if (changed == null) {
                    changed = new ArrayList<>();
                }
                changed.add(station);
            }
        }
        if (changed != null) {
            markDirty();
            for (RadioStation station : changed) {
                notifyConsole(world, station);
            }
        }
        ticks++;
        if (ticks % MIC_TICKS == 0) {
            for (RadioStation station : stations.values()) {
                VoiceRelay.check(world, station);
            }
        }
        if (ticks % LINK_TICKS == 0) {
            for (Transmitter t : transmitters.values()) {
                relink(t);
            }
        }
        if (ticks % CHECK_TICKS == 0) {
            dropOrphans(world);
        }
    }

    /** The real clock, in the server's own time zone, so the top of the hour is the server's. */
    public static long localClockMs() {
        long wall = System.currentTimeMillis();
        return wall + TimeZone.getDefault().getOffset(wall);
    }

    /** Lets a loaded workstation show what its station just did. */
    public static void notifyConsole(World world, RadioStation station) {
        BlockPos home = station.getHome();
        if (!world.isBlockLoaded(home)) {
            return;
        }
        TileEntity tile = world.getTileEntity(home);
        if (tile instanceof TileEntityPlayoutWorkstation) {
            ((TileEntityPlayoutWorkstation) tile).onStationChanged();
        }
    }

    /** Drops records whose block is loaded and no longer there. */
    private void dropOrphans(World world) {
        Iterator<RadioStation> stationIt = stations.values().iterator();
        while (stationIt.hasNext()) {
            RadioStation station = stationIt.next();
            BlockPos home = station.getHome();
            if (world.isBlockLoaded(home)) {
                TileEntity tile = world.getTileEntity(home);
                if (!(tile instanceof TileEntityPlayoutWorkstation)
                        || !station.getId().equals(((TileEntityPlayoutWorkstation) tile).getStationId())) {
                    stationIt.remove();
                    markDirty();
                }
            }
        }
        Iterator<Transmitter> txIt = transmitters.values().iterator();
        while (txIt.hasNext()) {
            Transmitter t = txIt.next();
            if (world.isBlockLoaded(t.pos) && !(world.getTileEntity(t.pos) instanceof TileEntityRadioAntenna)) {
                txIt.remove();
                markDirty();
            }
        }
    }

    // --- Save ---

    @Override
    public void readFromNBT(NBTTagCompound nbt) {
        stations.clear();
        transmitters.clear();
        NBTTagList list = nbt.getTagList("Stations", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < list.tagCount(); i++) {
            RadioStation station = RadioStation.read(list.getCompoundTagAt(i));
            // Whoever was talking when the world was saved is not any more.
            station.closeMics();
            stations.put(station.getId(), station);
        }
        NBTTagList tx = nbt.getTagList("Transmitters", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < tx.tagCount(); i++) {
            Transmitter t = Transmitter.read(tx.getCompoundTagAt(i));
            transmitters.put(t.pos, t);
        }
    }

    @Override
    public NBTTagCompound writeToNBT(NBTTagCompound compound) {
        NBTTagList list = new NBTTagList();
        for (RadioStation station : stations.values()) {
            list.appendTag(station.write());
        }
        compound.setTag("Stations", list);
        NBTTagList tx = new NBTTagList();
        for (Transmitter t : transmitters.values()) {
            tx.appendTag(t.write());
        }
        compound.setTag("Transmitters", tx);
        return compound;
    }
}
