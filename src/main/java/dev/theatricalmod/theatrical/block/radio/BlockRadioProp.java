/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.block.radio;

import dev.theatricalmod.theatrical.block.led.LedGeometry;
import net.minecraft.block.Block;
import net.minecraft.block.BlockHorizontal;
import net.minecraft.block.SoundType;
import net.minecraft.block.material.Material;
import net.minecraft.block.properties.PropertyDirection;
import net.minecraft.block.state.BlockFaceShape;
import net.minecraft.block.state.BlockStateContainer;
import net.minecraft.block.state.IBlockState;
import net.minecraft.entity.EntityLivingBase;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.Mirror;
import net.minecraft.util.Rotation;
import net.minecraft.util.math.AxisAlignedBB;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.IBlockAccess;
import net.minecraft.world.World;

import java.util.EnumMap;
import java.util.Map;

/**
 * A piece of radio studio equipment that stands on a desk or the floor and turns to face whoever
 * placed it.
 *
 * Every model is drawn with its front facing south; the blockstate turns it (south 0, west 90,
 * north 180, east 270, as the LED sconces do), and the selection box is the model's own box
 * turned the same way, so the two cannot disagree.
 */
public class BlockRadioProp extends Block {

    public static final PropertyDirection FACING = BlockHorizontal.FACING;

    private final AxisAlignedBB modelShape;
    private final Map<EnumFacing, AxisAlignedBB> shapes = new EnumMap<>(EnumFacing.class);

    /**
     * @param modelShape the model's whole extent in sixteenths, front facing south, as model
     *                   JSON writes it
     */
    public BlockRadioProp(Material material, SoundType sound, AxisAlignedBB modelShape) {
        super(material);
        setSoundType(sound);
        this.modelShape = modelShape;
        setDefaultState(blockState.getBaseState().withProperty(FACING, EnumFacing.SOUTH));
    }

    public BlockRadioProp(AxisAlignedBB modelShape) {
        this(Material.IRON, SoundType.METAL, modelShape);
    }

    /** The blockstate's y rotation for a facing; must match the blockstate JSON. */
    public static int yRotation(EnumFacing facing) {
        switch (facing) {
            case WEST:
                return 90;
            case NORTH:
                return 180;
            case EAST:
                return 270;
            case SOUTH:
            default:
                return 0;
        }
    }

    @Override
    protected BlockStateContainer createBlockState() {
        return new BlockStateContainer(this, FACING);
    }

    @Override
    public IBlockState getStateFromMeta(int meta) {
        return getDefaultState().withProperty(FACING, EnumFacing.byHorizontalIndex(meta & 3));
    }

    @Override
    public int getMetaFromState(IBlockState state) {
        return state.getValue(FACING).getHorizontalIndex();
    }

    @Override
    public IBlockState getStateForPlacement(World world, BlockPos pos, EnumFacing side, float hitX, float hitY, float hitZ, int meta, EntityLivingBase placer, EnumHand hand) {
        return getDefaultState().withProperty(FACING, placer.getHorizontalFacing().getOpposite());
    }

    @Override
    public IBlockState withRotation(IBlockState state, Rotation rotation) {
        return state.withProperty(FACING, rotation.rotate(state.getValue(FACING)));
    }

    @Override
    public IBlockState withMirror(IBlockState state, Mirror mirror) {
        return state.withRotation(mirror.toRotation(state.getValue(FACING)));
    }

    /** The model-space box for this state; subclasses with more than one shape override it. */
    protected AxisAlignedBB getModelShape(IBlockState state) {
        return modelShape;
    }

    @Override
    public AxisAlignedBB getBoundingBox(IBlockState state, IBlockAccess source, BlockPos pos) {
        EnumFacing facing = state.getValue(FACING);
        AxisAlignedBB model = getModelShape(state);
        if (model != modelShape) {
            return LedGeometry.rotate(model, 0, yRotation(facing));
        }
        return shapes.computeIfAbsent(facing, f -> LedGeometry.rotate(modelShape, 0, yRotation(f)));
    }

    @Override
    public boolean isOpaqueCube(IBlockState state) {
        return false;
    }

    @Override
    public boolean isFullCube(IBlockState state) {
        return false;
    }

    @Override
    @net.minecraftforge.fml.relauncher.SideOnly(net.minecraftforge.fml.relauncher.Side.CLIENT)
    public net.minecraft.util.BlockRenderLayer getRenderLayer() {
        // Grilles, foam and cable textures have see-through pixels.
        return net.minecraft.util.BlockRenderLayer.CUTOUT;
    }

    @Override
    public BlockFaceShape getBlockFaceShape(IBlockAccess world, IBlockState state, BlockPos pos, EnumFacing face) {
        return BlockFaceShape.UNDEFINED;
    }
}
