/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.block.radio;

import dev.theatricalmod.theatrical.block.led.LedGeometry;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityOnAirConsole;
import net.minecraft.block.SoundType;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;

import javax.annotation.Nullable;

/**
 * A two-block on-air mixing console. Its faders slide when clicked (a click on a fader's slot sets
 * it where the click landed) and its VU meters swing with whatever the nearest playout
 * workstation has on air. The faders are for show: the station's level is the station's.
 *
 * The main cell is the operator's left half; the second cell is to their right. Both halves'
 * models share one layout, worked out in "console pixels": x 0..32 from the operator's left, z
 * 0..16 from the back, as {@link #CHANNELS} strips across a flat top in front of a meter bridge.
 */
public class BlockOnAirConsole extends BlockRadioPair {

    /** Fader strips across the two halves. */
    public static final int CHANNELS = 12;
    /** Left edge of the first strip, and each strip's width, in console pixels. */
    public static final double STRIP_START = 1.5D;
    public static final double STRIP_WIDTH = 2.5D;
    /** A fader's travel along z, in console pixels: fully down at the operator's end. */
    public static final double FADER_DOWN_Z = 14.0D;
    public static final double FADER_UP_Z = 7.0D;
    /** The console top's height, in pixels. */
    public static final double TOP_Y = 3.0D;

    public BlockOnAirConsole() {
        super(Material.IRON, SoundType.METAL, LedGeometry.px(0, 0, 1, 16, 8, 15));
    }

    @Override
    protected EnumFacing secondDirection(EnumFacing facing) {
        // The operator faces the console's front; their right hand is the console's left turn.
        return facing.rotateYCCW();
    }

    @Override
    public boolean hasTileEntity(IBlockState state) {
        return !state.getValue(SECOND);
    }

    @Nullable
    @Override
    public TileEntity createTileEntity(World world, IBlockState state) {
        return state.getValue(SECOND) ? null : new TileEntityOnAirConsole();
    }

    @Override
    public boolean onBlockActivated(World world, BlockPos pos, IBlockState state, EntityPlayer player, EnumHand hand, EnumFacing side, float hitX, float hitY, float hitZ) {
        if (player.isSneaking() || side != EnumFacing.UP) {
            return false;
        }
        // Turn the hit back into the model's own frame (front facing south).
        double[] model = unrotate(hitX, hitZ, yRotation(state.getValue(FACING)));
        double x = model[0] * 16D + (state.getValue(SECOND) ? 16D : 0D);
        double z = model[1] * 16D;
        int channel = (int) Math.floor((x - STRIP_START) / STRIP_WIDTH);
        if (channel < 0 || channel >= CHANNELS || z < FADER_UP_Z - 1D || z > FADER_DOWN_Z + 1D) {
            return false;
        }
        if (!world.isRemote) {
            TileEntity tile = world.getTileEntity(mainPos(state, pos));
            if (tile instanceof TileEntityOnAirConsole) {
                double level = (FADER_DOWN_Z - z) / (FADER_DOWN_Z - FADER_UP_Z);
                ((TileEntityOnAirConsole) tile).setFader(channel, (int) Math.round(Math.max(0D, Math.min(1D, level)) * 100D));
            }
        }
        return true;
    }

    /** Undoes a blockstate y rotation on a point in block coordinates (0..1). */
    static double[] unrotate(double x, double z, int yRotation) {
        double cx = x - 0.5D;
        double cz = z - 0.5D;
        for (int i = 0; i < Math.floorMod(-yRotation / 90, 4); i++) {
            // One quarter turn the same way as the blockstate: north -> east.
            double nx = -cz;
            double nz = cx;
            cx = nx;
            cz = nz;
        }
        return new double[]{cx + 0.5D, cz + 0.5D};
    }
}
