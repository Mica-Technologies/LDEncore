/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.tiles.radio;

import dev.theatricalmod.theatrical.radio.RadioStation;
import dev.theatricalmod.theatrical.radio.RadioWorldData;
import dev.theatricalmod.theatrical.radio.StationProgram;
import dev.theatricalmod.theatrical.radio.Transmitter;
import dev.theatricalmod.theatrical.tiles.TileEntityTheatricalBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SPacketUpdateTileEntity;
import net.minecraftforge.common.util.Constants;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * An FM broadcast antenna: the block a {@link Transmitter} stands for. Its settings (station,
 * frequency, range) live in the world's {@link RadioWorldData}, so it covers its area whether or
 * not its chunk is loaded; the tile keeps a copy in its own save so a cloned antenna keeps them.
 *
 * On the client the tile holds what its screen shows: the settings, what it carries, and the
 * stations it could carry.
 */
public class TileEntityRadioAntenna extends TileEntityTheatricalBase {

    /** Most stations listed on the screen. */
    public static final int MAX_LISTED = 64;

    /** A station as the transmitter screen lists it. */
    public static final class StationEntry {
        public final UUID id;
        public final String callSign;
        public final int frequency;
        public final int distance;

        StationEntry(UUID id, String callSign, int frequency, int distance) {
            this.id = id;
            this.callSign = callSign;
            this.frequency = frequency;
            this.distance = distance;
        }
    }

    @Nullable
    private NBTTagCompound savedSettings;

    // Client copies, from the last sync.
    @Nullable
    private UUID clientChosen;
    private int clientFrequency;
    private int clientRange = Transmitter.MIN_RANGE;
    private StationProgram clientCarried = StationProgram.OFF_AIR;
    private List<StationEntry> clientStations = Collections.emptyList();
    private int clientRangeLimit = Transmitter.MIN_RANGE;

    @Override
    public void onLoad() {
        super.onLoad();
        if (!world.isRemote) {
            RadioWorldData.get(world).ensureTransmitter(pos, savedSettings);
            savedSettings = null;
        }
    }

    /** Server, when the block is broken. */
    public void onRemoved() {
        if (world != null && !world.isRemote) {
            RadioWorldData.get(world).removeTransmitter(pos);
        }
    }

    /** Server: this antenna's record. */
    @Nullable
    public Transmitter transmitter() {
        return world == null || world.isRemote ? null : RadioWorldData.get(world).ensureTransmitter(pos, savedSettings);
    }

    /** Server: what this antenna is sending out now. */
    public StationProgram getCarried() {
        if (world.isRemote) {
            return clientCarried;
        }
        Transmitter t = transmitter();
        return t == null ? StationProgram.OFF_AIR : RadioWorldData.get(world).carried(t);
    }

    /** Server: changes a setting, saves it, and shows it on the clients. */
    public void configure(java.util.function.Consumer<Transmitter> change) {
        Transmitter t = transmitter();
        if (t == null) {
            return;
        }
        change.accept(t);
        RadioWorldData.get(world).markDirty();
        markDirty();
        sync();
    }

    public int getRange() {
        if (world.isRemote) {
            return clientRange;
        }
        Transmitter t = transmitter();
        return t == null ? 0 : t.getRange();
    }

    // --- Client view ---

    @Nullable
    public UUID getClientChosen() {
        return clientChosen;
    }

    public int getClientFrequency() {
        return clientFrequency;
    }

    public List<StationEntry> getClientStations() {
        return clientStations;
    }

    public int getClientRangeLimit() {
        return clientRangeLimit;
    }

    // --- Save and sync ---

    @Override
    public void readNBT(NBTTagCompound nbt) {
        NBTTagCompound settings = nbt.getCompoundTag("Transmitter");
        if (world != null && world.isRemote) {
            clientChosen = settings.hasUniqueId("Chosen") ? settings.getUniqueId("Chosen") : null;
            clientFrequency = settings.getInteger("Freq");
            clientRange = settings.getInteger("Range");
            clientCarried = StationProgram.read(nbt.getCompoundTag("Carried"));
            clientRangeLimit = nbt.getInteger("RangeLimit");
            List<StationEntry> stations = new ArrayList<>();
            NBTTagList list = nbt.getTagList("Stations", Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < list.tagCount(); i++) {
                NBTTagCompound s = list.getCompoundTagAt(i);
                if (s.hasUniqueId("Id")) {
                    stations.add(new StationEntry(s.getUniqueId("Id"), s.getString("Call"), s.getInteger("Freq"), s.getInteger("Dist")));
                }
            }
            clientStations = stations;
        } else if (!settings.isEmpty()) {
            savedSettings = settings.copy();
        }
    }

    @Override
    public NBTTagCompound getNBT(@Nullable NBTTagCompound nbt) {
        NBTTagCompound tag = super.getNBT(nbt);
        Transmitter t = world == null || world.isRemote ? null : RadioWorldData.get(world).transmitter(pos);
        if (t != null) {
            tag.setTag("Transmitter", t.writeSettings());
        } else if (savedSettings != null) {
            tag.setTag("Transmitter", savedSettings.copy());
        }
        return tag;
    }

    private NBTTagCompound syncTag(NBTTagCompound tag) {
        if (world == null || world.isRemote) {
            return tag;
        }
        RadioWorldData data = RadioWorldData.get(world);
        Transmitter t = data.ensureTransmitter(pos, savedSettings);
        tag.setTag("Transmitter", t.writeSettings());
        tag.setTag("Carried", data.carried(t).write());
        tag.setInteger("RangeLimit", Transmitter.clampRange(Integer.MAX_VALUE));
        List<RadioStation> stations = new ArrayList<>(data.stations());
        stations.sort((a, b) -> Double.compare(a.getHome().distanceSq(pos), b.getHome().distanceSq(pos)));
        NBTTagList list = new NBTTagList();
        for (int i = 0; i < stations.size() && i < MAX_LISTED; i++) {
            RadioStation station = stations.get(i);
            NBTTagCompound s = new NBTTagCompound();
            s.setUniqueId("Id", station.getId());
            s.setString("Call", station.getCallSign());
            s.setInteger("Freq", station.getFrequency());
            s.setInteger("Dist", (int) Math.sqrt(station.getHome().distanceSq(pos)));
            list.appendTag(s);
        }
        tag.setTag("Stations", list);
        return tag;
    }

    @Nullable
    @Override
    public SPacketUpdateTileEntity getUpdatePacket() {
        return new SPacketUpdateTileEntity(pos, 0, syncTag(getNBT(null)));
    }

    @Override
    public NBTTagCompound getUpdateTag() {
        return syncTag(super.getUpdateTag());
    }

    @Override
    public void onDataPacket(NetworkManager net, SPacketUpdateTileEntity pkt) {
        readNBT(pkt.getNbtCompound());
    }
}
