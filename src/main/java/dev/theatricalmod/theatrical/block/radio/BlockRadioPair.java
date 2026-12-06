/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.block.radio;

import net.minecraft.block.Block;
import net.minecraft.block.SoundType;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.PropertyBool;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.init.Blocks;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.RayTraceResult;
import net.minecraft.world.World;

import java.util.Random;

/**
 * A prop two blocks big: a console two blocks wide, or a rack two blocks tall. The block the
 * player placed is the main cell and holds any tile entity; the other cell ({@link #SECOND}) is
 * placed with it, drops nothing, and goes when the main one goes (and the other way round), as a
 * door's halves do.
 */
public abstract class BlockRadioPair extends BlockRadioProp {

    public static final PropertyBool SECOND = PropertyBool.create("second");

    protected BlockRadioPair(Material material, SoundType sound, AxisAlignedBB modelShape) {
        super(material, sound, modelShape);
        setDefaultState(getDefaultState().withProperty(SECOND, false));
    }

    /** Where the second cell is from the main one, for a main cell facing this way. */
    protected abstract EnumFacing secondDirection(EnumFacing facing);

    public BlockPos partner(IBlockState state, BlockPos pos) {
        EnumFacing direction = secondDirection(state.getValue(FACING));
        return state.getValue(SECOND) ? pos.offset(direction.getOpposite()) : pos.offset(direction);
    }

    public BlockPos mainPos(IBlockState state, BlockPos pos) {
        return state.getValue(SECOND) ? partner(state, pos) : pos;
    }

    @Override
    protected BlockStateContainer createBlockState() {
        return new BlockStateContainer(this, FACING, SECOND);
    }

    @Override
    public IBlockState getStateFromMeta(int meta) {
        return super.getStateFromMeta(meta).withProperty(SECOND, (meta & 4) != 0);
    }

    @Override
    public int getMetaFromState(IBlockState state) {
        return super.getMetaFromState(state) | (state.getValue(SECOND) ? 4 : 0);
    }

    @Override
    public boolean canPlaceBlockAt(World world, BlockPos pos) {
        if (!super.canPlaceBlockAt(world, pos)) {
            return false;
        }
        // The facing is not known yet, so the second cell is checked again once it is; this only
        // refuses the obvious case for a rack, whose second cell is always above.
        EnumFacing up = secondDirection(EnumFacing.SOUTH);
        return up != EnumFacing.UP || world.getBlockState(pos.up()).getBlock().isReplaceable(world, pos.up());
    }

    @Override
    public void onBlockPlacedBy(World world, BlockPos pos, IBlockState state, EntityLivingBase placer, ItemStack stack) {
        super.onBlockPlacedBy(world, pos, state, placer, stack);
        if (world.isRemote) {
            return;
        }
        BlockPos other = partner(state, pos);
        if (world.getBlockState(other).getBlock().isReplaceable(world, other)) {
            world.setBlockState(other, state.withProperty(SECOND, true), 3);
        } else {
            // No room for the other half: take it back.
            world.setBlockToAir(pos);
            if (!(placer instanceof EntityPlayer) || !((EntityPlayer) placer).capabilities.isCreativeMode) {
                spawnAsEntity(world, pos, new ItemStack(this));
            }
        }
    }

    @Override
    public void neighborChanged(IBlockState state, World world, BlockPos pos, Block block, BlockPos fromPos) {
        BlockPos other = partner(state, pos);
        if (!fromPos.equals(other)) {
            return;
        }
        IBlockState partner = world.getBlockState(other);
        if (partner.getBlock() != this || partner.getValue(SECOND) == state.getValue(SECOND)) {
            if (!state.getValue(SECOND)) {
                dropBlockAsItem(world, pos, state, 0);
            }
            world.setBlockState(pos, Blocks.AIR.getDefaultState(), 3);
        }
    }

    @Override
    public void onBlockHarvested(World world, BlockPos pos, IBlockState state, EntityPlayer player) {
        // A creative player breaking the second cell must not have the main one drop.
        if (player.capabilities.isCreativeMode && state.getValue(SECOND)) {
            BlockPos main = partner(state, pos);
            if (world.getBlockState(main).getBlock() == this) {
                world.setBlockState(main, Blocks.AIR.getDefaultState(), 2);
            }
        }
        super.onBlockHarvested(world, pos, state, player);
    }

    @Override
    public Item getItemDropped(IBlockState state, Random rand, int fortune) {
        return state.getValue(SECOND) ? net.minecraft.init.Items.AIR : super.getItemDropped(state, rand, fortune);
    }

    @Override
    public ItemStack getPickBlock(IBlockState state, RayTraceResult target, World world, BlockPos pos, EntityPlayer player) {
        return new ItemStack(this);
    }
}
