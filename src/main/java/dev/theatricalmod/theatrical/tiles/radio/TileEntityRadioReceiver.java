/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.tiles.radio;

import dev.theatricalmod.theatrical.radio.RadioRegistry;
import dev.theatricalmod.theatrical.radio.StationProgram;
import net.minecraft.nbt.NBTTagCompound;

import javax.annotation.Nullable;

/** A tabletop radio: hears whichever station's antenna reaches it on the frequency it is tuned to. */
public class TileEntityRadioReceiver extends TileEntityRadioPlayer {

    private int frequency = 1011;

    @Override
    protected StationProgram resolve() {
        return RadioRegistry.tune(world, pos, frequency);
    }

    public int getFrequency() {
        return frequency;
    }

    public void setFrequency(int tenths) {
        int f = Math.max(TileEntityPlayoutWorkstation.MIN_FREQUENCY, Math.min(TileEntityPlayoutWorkstation.MAX_FREQUENCY, tenths));
        if ((f & 1) == 0) {
            f++;
        }
        frequency = Math.min(TileEntityPlayoutWorkstation.MAX_FREQUENCY, f);
        refresh();
        sync();
    }

    @Override
    public void readNBT(NBTTagCompound nbt) {
        super.readNBT(nbt);
        if (nbt.hasKey("Freq")) {
            frequency = nbt.getInteger("Freq");
        }
    }

    @Override
    public NBTTagCompound getNBT(@Nullable NBTTagCompound nbt) {
        NBTTagCompound tag = super.getNBT(nbt);
        tag.setInteger("Freq", frequency);
        return tag;
    }
}
