/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.tiles.radio;

import dev.theatricalmod.theatrical.TheatricalConfigHandler;
import dev.theatricalmod.theatrical.radio.LiveStreams;
import dev.theatricalmod.theatrical.radio.OutsideTemperature;
import dev.theatricalmod.theatrical.radio.RadioRegistry;
import dev.theatricalmod.theatrical.radio.RadioStation;
import dev.theatricalmod.theatrical.radio.RadioWorldData;
import dev.theatricalmod.theatrical.radio.StationProgram;
import dev.theatricalmod.theatrical.tiles.TileEntityTheatricalBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.network.NetworkManager;
import net.minecraft.network.play.server.SPacketUpdateTileEntity;
import net.minecraft.tileentity.TileEntity;
import net.minecraftforge.common.util.Constants;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * A radio station's playout workstation: the console a station is run from.
 *
 * The station itself ({@link RadioStation}: its log, what is on air, its settings) belongs to the
 * world and is kept and ticked by {@link RadioWorldData}, so it plays on while nobody is near the
 * studio. This tile names its station and passes the operator's actions to it. It also keeps a
 * copy of the station's state in its own save, so a studio copied with /clone or a schematic
 * arrives with its log, and becomes a station of its own rather than a second console of the
 * first.
 *
 * On the client the tile holds a read-only copy of its station, sent whenever it changes, which
 * is what the screen and the in-world monitor draw.
 */
public class TileEntityPlayoutWorkstation extends TileEntityTheatricalBase {

    public static final int MAX_LOG = RadioStation.MAX_LOG;
    public static final int HOT_BUTTONS = RadioStation.HOT_BUTTONS;
    public static final int MIN_FREQUENCY = RadioStation.MIN_FREQUENCY;
    public static final int MAX_FREQUENCY = RadioStation.MAX_FREQUENCY;
    public static final int MAX_CALL_SIGN = RadioStation.MAX_CALL_SIGN;

    @Nullable
    private UUID stationId;
    /** The station state from this tile's save, until the server has placed it in the world's data. */
    @Nullable
    private NBTTagCompound savedState;
    /** Client: the copy of the station last sent. Server: unused. */
    @Nullable
    private RadioStation clientView;
    /** Client: the server's live stream list, as last sent. */
    private List<RadioStation.LiveSource> clientPresets = Collections.emptyList();
    private boolean clientOpsMayAdd;
    private boolean clientMicAllowed;
    private boolean clientMicOpsOnly;
    /** Client: how far the server's clock, in the server's time zone, is ahead of this one's, in ms. */
    private long clientClockOffset;

    @Override
    public void onLoad() {
        super.onLoad();
        if (!world.isRemote) {
            attach();
        }
        RadioRegistry.add(this);
    }

    /** Server: finds this console's station in the world's data, or puts one there. */
    private void attach() {
        RadioWorldData data = RadioWorldData.get(world);
        if (stationId == null) {
            stationId = UUID.randomUUID();
        }
        RadioStation station = data.station(stationId);
        if (station == null) {
            data.putStation(fromSave(stationId));
        } else if (!station.getHome().equals(pos)) {
            boolean originalStillThere = false;
            if (world.isBlockLoaded(station.getHome())) {
                TileEntity there = world.getTileEntity(station.getHome());
                originalStillThere = there instanceof TileEntityPlayoutWorkstation
                        && stationId.equals(((TileEntityPlayoutWorkstation) there).stationId);
            } else {
                // Cannot tell; a second console of the same station is the worse mistake.
                originalStillThere = true;
            }
            if (originalStillThere) {
                // A copy: carry on as a station of its own, from the state it was copied with.
                UUID fresh = UUID.randomUUID();
                RadioStation source = savedState != null ? RadioStation.read(savedState) : station;
                stationId = fresh;
                data.putStation(source.copyAs(fresh, pos));
            } else {
                // The workstation was moved: the station comes with it.
                data.moveStation(station, pos);
            }
        }
        savedState = null;
        markDirty();
    }

    private RadioStation fromSave(UUID id) {
        if (savedState == null) {
            return RadioStation.createNew(id, pos);
        }
        // A workstation saved before stations belonged to the world, never set up: start it fresh.
        if (!savedState.hasKey("Items") && !savedState.getBoolean("Init") && savedState.getIntArray("Log").length == 0) {
            return RadioStation.createNew(id, pos);
        }
        return RadioStation.read(savedState).copyAs(id, pos);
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

    /** Server, when the block is broken: the station goes off air for good. */
    public void onRemoved() {
        if (world != null && !world.isRemote && stationId != null) {
            RadioWorldData.get(world).removeStation(stationId);
        }
    }

    /** Server: the station changed (by itself or by an action); show it on the clients. */
    public void onStationChanged() {
        sync();
    }

    @Nullable
    public UUID getStationId() {
        return stationId;
    }

    /** The station this console runs: the world's on the server, the last copy sent on the client. */
    @Nullable
    public RadioStation station() {
        if (world == null) {
            return null;
        }
        if (world.isRemote) {
            if (clientView != null) {
                clientView.setClock(world.getTotalWorldTime(), System.currentTimeMillis() + clientClockOffset);
            }
            return clientView;
        }
        return stationId == null ? null : RadioWorldData.get(world).station(stationId);
    }

    // --- Operator actions (server side, from StationActionPacket) ---

    /** Runs an action on the station, then saves and shows the result. */
    public void act(java.util.function.Consumer<RadioStation> action) {
        RadioStation station = station();
        if (station == null) {
            return;
        }
        action.accept(station);
        RadioWorldData.get(world).markDirty();
        sync();
    }

    public long now() {
        return world.getTotalWorldTime();
    }

    // --- Reading (both sides) ---

    public StationProgram getProgram() {
        RadioStation station = station();
        return station == null ? StationProgram.OFF_AIR : station.getProgram();
    }

    public String getCallSign() {
        RadioStation station = station();
        return station == null ? "" : station.getCallSign();
    }

    public int getFrequency() {
        RadioStation station = station();
        return station == null ? RadioStation.MIN_FREQUENCY : station.getFrequency();
    }

    /** The live streams this station may take, in the order the screen and the packets use. */
    public List<RadioStation.LiveSource> getLiveSources() {
        RadioStation station = station();
        if (station == null) {
            return Collections.emptyList();
        }
        return LiveStreams.available(world.isRemote ? clientPresets : LiveStreams.presets(), station);
    }

    public int getPresetCount() {
        return world.isRemote ? clientPresets.size() : LiveStreams.presets().size();
    }

    public boolean opsMayAddStreams() {
        return world.isRemote ? clientOpsMayAdd : TheatricalConfigHandler.RADIO.opsMayAddStreams;
    }

    /** The temperature outside, for the screen's footer and the monitor; "" when the station hides it. */
    public String temperatureText() {
        RadioStation station = station();
        return station == null ? "" : OutsideTemperature.text(world, pos, station.getTemperatureUnit());
    }

    /** Client: whether the main microphone is for operators only. */
    public boolean isMicOpsOnly() {
        return clientMicOpsOnly;
    }

    /** Client: whether the server lets anyone, or operators, use the microphone. */
    public boolean isMicAllowed() {
        return clientMicAllowed;
    }

    // --- Save and sync ---

    @Override
    public void readNBT(NBTTagCompound nbt) {
        if (nbt.hasUniqueId("Station")) {
            stationId = nbt.getUniqueId("Station");
        }
        // "State" from this version on; before it, the station's fields sat in the tile's own tag.
        NBTTagCompound state = nbt.hasKey("State") ? nbt.getCompoundTag("State") : nbt.hasKey("Freq") ? nbt : null;
        if (world != null && world.isRemote) {
            if (state != null) {
                clientView = RadioStation.read(state);
            }
            List<RadioStation.LiveSource> presets = new ArrayList<>();
            NBTTagList list = nbt.getTagList("Presets", Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < list.tagCount(); i++) {
                NBTTagCompound s = list.getCompoundTagAt(i);
                presets.add(new RadioStation.LiveSource(s.getString("Name"), s.getString("Url")));
            }
            clientPresets = presets;
            clientOpsMayAdd = nbt.getBoolean("OpsMayAdd");
            clientMicAllowed = nbt.getBoolean("MicAllowed");
            clientMicOpsOnly = nbt.getBoolean("MicOpsOnly");
            clientClockOffset = nbt.getLong("ClockNow") - System.currentTimeMillis();
        } else {
            savedState = state == null ? null : state.copy();
        }
    }

    @Override
    public NBTTagCompound getNBT(@Nullable NBTTagCompound nbt) {
        NBTTagCompound tag = super.getNBT(nbt);
        if (stationId != null) {
            tag.setUniqueId("Station", stationId);
        }
        RadioStation station = world == null || world.isRemote ? null : station();
        if (station != null) {
            tag.setTag("State", station.write());
        } else if (savedState != null) {
            tag.setTag("State", savedState.copy());
        }
        return tag;
    }

    private NBTTagCompound syncTag(NBTTagCompound tag) {
        NBTTagList list = new NBTTagList();
        for (RadioStation.LiveSource source : LiveStreams.presets()) {
            NBTTagCompound s = new NBTTagCompound();
            s.setString("Name", source.name);
            s.setString("Url", source.url);
            list.appendTag(s);
        }
        tag.setTag("Presets", list);
        tag.setBoolean("OpsMayAdd", TheatricalConfigHandler.RADIO.opsMayAddStreams);
        tag.setBoolean("MicAllowed", TheatricalConfigHandler.RADIO.allowMicrophone);
        tag.setBoolean("MicOpsOnly", TheatricalConfigHandler.RADIO.microphoneOpsOnly);
        tag.setLong("ClockNow", RadioWorldData.localClockMs());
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
