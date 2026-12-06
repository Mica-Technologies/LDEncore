/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.tiles.radio;

import dev.theatricalmod.theatrical.block.radio.BlockOnAirConsole;
import dev.theatricalmod.theatrical.tiles.TileEntityTheatricalBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nullable;

/**
 * The on-air console's fader positions. Saved and synced; nothing reads them but the renderer.
 * The meters need nothing stored: the client reads the level of the audio it is playing.
 */
public class TileEntityOnAirConsole extends TileEntityTheatricalBase {

    private final int[] faders = new int[BlockOnAirConsole.CHANNELS];

    /** Client render state for the VU needles: smoothed level per meter. Never saved. */
    public final float[] clientNeedles = new float[4];
    /** When the needles last moved, System.nanoTime(); client only. */
    public long clientNeedlesAt;

    public TileEntityOnAirConsole() {
        // A console as it would be left mid-show: mic and program up, the rest down.
        int[] preset = {75, 70, 0, 60, 0, 0, 80, 0, 0, 0, 75, 75};
        System.arraycopy(preset, 0, faders, 0, Math.min(preset.length, faders.length));
    }

    public int getFader(int channel) {
        return channel >= 0 && channel < faders.length ? faders[channel] : 0;
    }

    public void setFader(int channel, int value) {
        if (channel >= 0 && channel < faders.length) {
            faders[channel] = Math.max(0, Math.min(100, value));
            sync();
        }
    }

    @Override
    @SideOnly(Side.CLIENT)
    public AxisAlignedBB getRenderBoundingBox() {
        // The renderer draws across both halves.
        return new AxisAlignedBB(pos.add(-1, 0, -1), pos.add(2, 1, 2));
    }

    @Override
    public void readNBT(NBTTagCompound nbt) {
        int[] saved = nbt.getIntArray("Faders");
        for (int i = 0; i < faders.length && i < saved.length; i++) {
            faders[i] = saved[i];
        }
    }

    @Override
    public NBTTagCompound getNBT(@Nullable NBTTagCompound nbt) {
        NBTTagCompound tag = super.getNBT(nbt);
        tag.setIntArray("Faders", faders.clone());
        return tag;
    }
}
