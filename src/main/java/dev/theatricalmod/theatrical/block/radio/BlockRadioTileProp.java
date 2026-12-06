/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.block.radio;

import dev.theatricalmod.theatrical.TheatricalMod;
import dev.theatricalmod.theatrical.radio.StationProgram;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityDoll;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityPlayoutWorkstation;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityRadioAntenna;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityRadioReceiver;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityStudioMonitor;
import net.minecraft.block.SoundType;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.World;

import javax.annotation.Nullable;
import java.util.function.Supplier;

/**
 * The radio props that do something: each has a tile entity, and a right-click that opens its
 * screen or reports its state. One class with a {@link Kind}, since they differ only in those two.
 */
public class BlockRadioTileProp extends BlockRadioProp {

    public enum Kind {
        /** Opens the playout screen. */
        WORKSTATION(TileEntityPlayoutWorkstation::new),
        /** Opens the tuning screen. */
        RECEIVER(TileEntityRadioReceiver::new),
        /** A click steps the volume down, wrapping from off to full. */
        MONITOR(TileEntityStudioMonitor::new),
        /** A click reports what the antenna carries and how far. */
        ANTENNA(TileEntityRadioAntenna::new),
        /** No interaction; the tile only turns its head. */
        DOLL(TileEntityDoll::new);

        final Supplier<TileEntity> factory;

        Kind(Supplier<TileEntity> factory) {
            this.factory = factory;
        }
    }

    private final Kind kind;

    public BlockRadioTileProp(Kind kind, Material material, SoundType sound, AxisAlignedBB modelShape) {
        super(material, sound, modelShape);
        this.kind = kind;
    }

    public Kind getKind() {
        return kind;
    }

    @Override
    public boolean hasTileEntity(IBlockState state) {
        return true;
    }

    @Nullable
    @Override
    public TileEntity createTileEntity(World world, IBlockState state) {
        return kind.factory.get();
    }

    @Override
    public boolean onBlockActivated(World world, BlockPos pos, IBlockState state, EntityPlayer player, EnumHand hand, EnumFacing side, float hitX, float hitY, float hitZ) {
        if (player.isSneaking() || kind == Kind.DOLL) {
            return false;
        }
        if (world.isRemote) {
            return kind != Kind.DOLL;
        }
        TileEntity tile = world.getTileEntity(pos);
        switch (kind) {
            case WORKSTATION:
                player.openGui(TheatricalMod.instance, dev.theatricalmod.theatrical.client.gui.TheatricalGuiHandler.GUI_PLAYOUT,
                        world, pos.getX(), pos.getY(), pos.getZ());
                break;
            case RECEIVER:
                player.openGui(TheatricalMod.instance, dev.theatricalmod.theatrical.client.gui.TheatricalGuiHandler.GUI_RADIO_RECEIVER,
                        world, pos.getX(), pos.getY(), pos.getZ());
                break;
            case MONITOR:
                if (tile instanceof TileEntityStudioMonitor) {
                    TileEntityStudioMonitor monitor = (TileEntityStudioMonitor) tile;
                    int volume = monitor.getVolume() <= 0 ? 100 : monitor.getVolume() - 25;
                    monitor.setVolume(volume);
                    monitor.setPowered(volume > 0);
                    StationProgram program = monitor.getProgram();
                    String feed = program.stationId == null ? "no playout workstation within 16 blocks"
                            : program.callSign + " studio feed";
                    player.sendStatusMessage(new TextComponentString(volume > 0
                            ? "Monitor volume " + volume + "% (" + feed + ")" : "Monitor off"), true);
                }
                break;
            case ANTENNA:
                if (tile instanceof TileEntityRadioAntenna) {
                    TileEntityRadioAntenna antenna = (TileEntityRadioAntenna) tile;
                    TileEntityPlayoutWorkstation station = antenna.getStation();
                    if (station == null) {
                        player.sendStatusMessage(new TextComponentString(TextFormatting.YELLOW
                                + "No playout workstation within " + dev.theatricalmod.theatrical.TheatricalConfigHandler.RADIO.studioLinkRange
                                + " blocks to transmit"), true);
                    } else {
                        player.sendStatusMessage(new TextComponentString("Transmitting " + station.getCallSign() + " "
                                + StationProgram.formatFrequency(station.getFrequency()) + " FM, range "
                                + antenna.getRange() + " blocks"), true);
                    }
                }
                break;
            default:
                break;
        }
        return true;
    }
}
