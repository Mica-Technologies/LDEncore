/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Part of the 1.12.2 port. Written by Mica Technologies after upstream's
 * items/ItemWrench.java (Theatrical Team, Apache License 2.0); the upstream file targets
 * Forge 1.16 and this is its 1.12.2 counterpart, not a copy.
 *
 * CHANGED FROM UPSTREAM: 1.12 item API. Rotation goes through Block.rotateBlock, which is
 * 1.12's way of asking a block to turn on the clicked face; upstream rotated the state
 * directly. Fork addition: the wrench aims LED track heads, many at once (select heads, then
 * click the spot to light; or copy one head's aim and paste it onto others).
 */
package dev.theatricalmod.theatrical.items;

import dev.theatricalmod.theatrical.tiles.led.TileEntityLedFixture;
import net.minecraft.client.util.ITooltipFlag;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagLong;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.tileentity.TileEntity;
import net.minecraft.util.EnumActionResult;
import net.minecraft.util.EnumFacing;
import net.minecraft.util.EnumHand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.World;
import net.minecraftforge.common.util.Constants;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/**
 * The wrench turns blocks, and aims LED track heads.
 *
 * With track heads, as the Engineer's Hammer does with floodlights but for a whole room at once:
 * <ul>
 * <li>Right-click heads to select them (again to deselect), then right-click the spot they
 *     should light: every selected head turns to point at it.</li>
 * <li>Sneak + right-click a head to copy its aim; right-click other heads to paste it.</li>
 * <li>Sneak + right-click anything else to clear the selection and the copied aim.</li>
 * </ul>
 * The selection and the copied aim ride on the wrench's NBT, so they survive a relog. With
 * neither held, the wrench turns blocks as it always did.
 */
public class ItemWrench extends Item {

    /** Most heads one wrench holds selected. */
    public static final int MAX_SELECTED = 256;
    /** How far a selected head may be from the player and still be aimed. */
    private static final double AIM_REACH = 64D;

    private static final String TAG_SELECTED = "TrackHeads";
    private static final String TAG_DIM = "TrackDim";
    private static final String TAG_COPIED = "CopiedAim";

    public ItemWrench() {
        setMaxStackSize(1);
    }

    /**
     * Track-head handling runs before the clicked block's own right-click, which for a head opens
     * its screen and for most blocks would swallow the click meant for aiming.
     */
    @Override
    public EnumActionResult onItemUseFirst(EntityPlayer player, World world, BlockPos pos, EnumFacing side, float hitX, float hitY, float hitZ, EnumHand hand) {
        ItemStack stack = player.getHeldItem(hand);
        TileEntity tile = world.getTileEntity(pos);
        boolean head = tile instanceof TileEntityLedFixture && ((TileEntityLedFixture) tile).isAimed();
        boolean clear = !head && player.isSneaking() && (hasSelection(stack, world) || copiedAim(stack) != null);
        boolean aim = !head && !player.isSneaking() && hasSelection(stack, world);
        if (!head && !clear && !aim) {
            return EnumActionResult.PASS;
        }
        if (world.isRemote) {
            return EnumActionResult.SUCCESS;
        }
        if (head) {
            onHead(player, stack, (TileEntityLedFixture) tile);
        } else if (clear) {
            stack.setTagCompound(null);
            tell(player, "Track head selection and copied aim cleared");
        } else {
            aimSelectionAt(player, stack, world, new Vec3d(pos.getX() + hitX, pos.getY() + hitY, pos.getZ() + hitZ));
        }
        return EnumActionResult.SUCCESS;
    }

    @Override
    public EnumActionResult onItemUse(EntityPlayer player, World world, BlockPos pos, EnumHand hand, EnumFacing facing, float hitX, float hitY, float hitZ) {
        if (world.isRemote) {
            return EnumActionResult.SUCCESS;
        }
        EnumFacing axis = player.isSneaking() ? facing.getOpposite() : facing;
        if (world.getBlockState(pos).getBlock().rotateBlock(world, pos, axis)) {
            return EnumActionResult.SUCCESS;
        }
        return EnumActionResult.PASS;
    }

    private static void onHead(EntityPlayer player, ItemStack stack, TileEntityLedFixture head) {
        if (player.isSneaking()) {
            NBTTagCompound tag = tag(stack);
            tag.setIntArray(TAG_COPIED, new int[]{head.getAimPan(), head.getAimTilt()});
            tell(player, "Copied aim: bearing " + head.getAimPan() + ", " + head.getAimTilt() + " degrees from straight down");
            return;
        }
        int[] copied = copiedAim(stack);
        if (copied != null) {
            head.setAim(copied[0], copied[1]);
            tell(player, "Pasted aim: bearing " + copied[0] + ", " + copied[1] + " degrees from straight down");
            return;
        }
        List<BlockPos> selected = selection(stack, head.getWorld());
        BlockPos pos = head.getPos();
        if (selected.remove(pos)) {
            tell(player, "Deselected; " + selected.size() + " track head" + (selected.size() == 1 ? "" : "s") + " selected");
        } else if (selected.size() >= MAX_SELECTED) {
            tell(player, TextFormatting.YELLOW + "A wrench holds at most " + MAX_SELECTED + " track heads");
            return;
        } else {
            selected.add(pos);
            tell(player, selected.size() + " track head" + (selected.size() == 1 ? "" : "s")
                    + " selected; right-click where they should point");
        }
        setSelection(stack, head.getWorld(), selected);
    }

    private static void aimSelectionAt(EntityPlayer player, ItemStack stack, World world, Vec3d target) {
        int aimed = 0;
        int skipped = 0;
        for (BlockPos pos : selection(stack, world)) {
            TileEntity tile = world.isBlockLoaded(pos) ? world.getTileEntity(pos) : null;
            if (!(tile instanceof TileEntityLedFixture) || !((TileEntityLedFixture) tile).isAimed()
                    || player.getDistanceSq(pos) > AIM_REACH * AIM_REACH) {
                skipped++;
                continue;
            }
            int[] aim = aimAt(pos, target);
            ((TileEntityLedFixture) tile).setAim(aim[0], aim[1]);
            aimed++;
        }
        tell(player, "Aimed " + aimed + " track head" + (aimed == 1 ? "" : "s")
                + (skipped > 0 ? " (" + skipped + " gone or out of reach)" : ""));
    }

    /**
     * The pan (bearing clockwise from north) and tilt (degrees from straight down) that point a
     * head at a spot. A spot above the head gets the highest tilt a head has, level.
     */
    public static int[] aimAt(BlockPos head, Vec3d target) {
        double dx = target.x - (head.getX() + 0.5D);
        double dy = target.y - (head.getY() + 0.5D);
        double dz = target.z - (head.getZ() + 0.5D);
        double length = Math.sqrt(dx * dx + dy * dy + dz * dz);
        if (length < 1.0E-6D) {
            return new int[]{0, 0};
        }
        int tilt = (int) Math.round(Math.toDegrees(Math.acos(Math.max(-1D, Math.min(1D, -dy / length)))));
        int pan = (int) Math.round(Math.toDegrees(Math.atan2(dx, -dz)));
        return new int[]{Math.floorMod(pan, 360), Math.min(TileEntityLedFixture.MAX_TILT, tilt)};
    }

    // --- The wrench's NBT ---

    private static NBTTagCompound tag(ItemStack stack) {
        if (!stack.hasTagCompound()) {
            stack.setTagCompound(new NBTTagCompound());
        }
        return stack.getTagCompound();
    }

    @Nullable
    private static int[] copiedAim(ItemStack stack) {
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null || !tag.hasKey(TAG_COPIED)) {
            return null;
        }
        int[] aim = tag.getIntArray(TAG_COPIED);
        return aim.length == 2 ? aim : null;
    }

    private static boolean hasSelection(ItemStack stack, World world) {
        return !selection(stack, world).isEmpty();
    }

    /** The heads selected in this world's dimension; a selection made in another is ignored. */
    private static List<BlockPos> selection(ItemStack stack, World world) {
        List<BlockPos> out = new ArrayList<>();
        NBTTagCompound tag = stack.getTagCompound();
        if (tag == null || tag.getInteger(TAG_DIM) != world.provider.getDimension()) {
            return out;
        }
        NBTTagList list = tag.getTagList(TAG_SELECTED, Constants.NBT.TAG_LONG);
        for (int i = 0; i < list.tagCount(); i++) {
            out.add(BlockPos.fromLong(((NBTTagLong) list.get(i)).getLong()));
        }
        return out;
    }

    private static void setSelection(ItemStack stack, World world, List<BlockPos> selected) {
        NBTTagCompound tag = tag(stack);
        NBTTagList list = new NBTTagList();
        for (BlockPos pos : selected) {
            list.appendTag(new NBTTagLong(pos.toLong()));
        }
        tag.setTag(TAG_SELECTED, list);
        tag.setInteger(TAG_DIM, world.provider.getDimension());
    }

    private static void tell(EntityPlayer player, String text) {
        player.sendStatusMessage(new TextComponentString(text), true);
    }

    @Override
    @SideOnly(Side.CLIENT)
    public void addInformation(ItemStack stack, @Nullable World world, List<String> tooltip, ITooltipFlag flag) {
        NBTTagCompound tag = stack.getTagCompound();
        int selected = tag == null ? 0 : tag.getTagList(TAG_SELECTED, Constants.NBT.TAG_LONG).tagCount();
        if (selected > 0) {
            tooltip.add(TextFormatting.AQUA + "" + selected + " track head" + (selected == 1 ? "" : "s") + " selected");
        }
        int[] copied = copiedAim(stack);
        if (copied != null) {
            tooltip.add(TextFormatting.AQUA + "Copied aim: " + copied[0] + " / " + copied[1]);
        }
        tooltip.add(TextFormatting.GRAY + "Right-click track heads to select, then the spot to light");
        tooltip.add(TextFormatting.GRAY + "Sneak: copy a head's aim / clear");
    }
}
