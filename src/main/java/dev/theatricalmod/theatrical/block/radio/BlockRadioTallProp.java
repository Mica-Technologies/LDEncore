/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.block.radio;

import net.minecraft.block.SoundType;
import net.minecraft.block.material.Material;
import net.minecraft.block.state.IBlockState;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;

/** A prop two blocks tall (the equipment rack, the floor-stand mic); each half has its own box. */
public class BlockRadioTallProp extends BlockRadioPair {

    private final AxisAlignedBB upperShape;

    /**
     * @param lowerShape the lower half's model box in sixteenths, front facing south
     * @param upperShape the upper half's, in its own block's sixteenths
     */
    public BlockRadioTallProp(Material material, SoundType sound, AxisAlignedBB lowerShape, AxisAlignedBB upperShape) {
        super(material, sound, lowerShape);
        this.upperShape = upperShape;
    }

    @Override
    protected EnumFacing secondDirection(EnumFacing facing) {
        return EnumFacing.UP;
    }

    @Override
    protected AxisAlignedBB getModelShape(IBlockState state) {
        return state.getValue(SECOND) ? upperShape : super.getModelShape(state);
    }
}
