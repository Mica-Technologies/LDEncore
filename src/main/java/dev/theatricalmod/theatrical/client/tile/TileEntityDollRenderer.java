/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.tile;

import dev.theatricalmod.theatrical.TheatricalMod;
import dev.theatricalmod.theatrical.block.radio.BlockRadioProp;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityDoll;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.client.event.TextureStitchEvent;
import net.minecraftforge.client.model.animation.FastTESR;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * Rusty's head -- face, muzzle, ears and cowboy hat -- turned as one to watch whoever is nearest.
 * The body is the baked model. A FastTESR: a few boxes are not worth a draw call of their own.
 *
 * The boxes are the same as the head in models/block/radio/mule_doll_item.json, in model pixels
 * with the front facing south; the two must be changed together.
 */
@SideOnly(Side.CLIENT)
@Mod.EventBusSubscriber(modid = TheatricalMod.MOD_ID, value = Side.CLIENT)
public class TileEntityDollRenderer extends FastTESR<TileEntityDoll> {

    private static final String[] SPRITES = {"mule_fur", "mule_face", "mule_muzzle", "mule_hat"};
    private static final int FUR = 0;
    private static final int FACE = 1;
    private static final int MUZZLE = 2;
    private static final int HAT = 3;

    /** x0, y0, z0, x1, y1, z1, sprite for every face, sprite for the front (south) face. */
    private static final double[][] HEAD = {
            {6, 6, 6.5, 10, 10, 10, FUR, FACE},
            {6.5, 6, 10, 9.5, 8.25, 11.75, MUZZLE, MUZZLE},
            {5.5, 10.5, 7.75, 6.5, 13.5, 8.5, FUR, FUR},
            {9.5, 10.5, 7.75, 10.5, 13.5, 8.5, FUR, FUR},
            {4.5, 10, 5.25, 11.5, 10.5, 11.25, HAT, HAT},
            {6.75, 10.5, 7, 9.25, 12.25, 9.5, HAT, HAT},
    };
    private static final double PX = 1D / 16D;

    private static final TextureAtlasSprite[] sprites = new TextureAtlasSprite[SPRITES.length];

    @SubscribeEvent
    public static void onTextureStitch(TextureStitchEvent.Pre event) {
        for (int i = 0; i < SPRITES.length; i++) {
            sprites[i] = event.getMap().registerSprite(new ResourceLocation(TheatricalMod.MOD_ID, "blocks/radio/" + SPRITES[i]));
        }
    }

    @Override
    public void renderTileEntityFast(TileEntityDoll te, double x, double y, double z, float partialTicks, int destroyStage, float partial, BufferBuilder buffer) {
        IBlockState state = te.getWorld().getBlockState(te.getPos());
        if (!(state.getBlock() instanceof BlockRadioProp) || sprites[0] == null) {
            return;
        }
        float body = BlockRadioProp.yRotation(state.getValue(BlockRadioProp.FACING));
        float head = te.prevHeadYaw + (te.headYaw - te.prevHeadYaw) * partialTicks;
        double yaw = Math.toRadians(body + head);
        double cos = Math.cos(yaw);
        double sin = Math.sin(yaw);
        int light = te.getWorld().getCombinedLight(te.getPos(), 0);
        int sky = (light >> 16) & 0xFFFF;
        int block = light & 0xFFFF;
        for (double[] box : HEAD) {
            box(buffer, x, y, z, cos, sin, box, sky, block);
        }
    }

    private static void box(BufferBuilder buffer, double x, double y, double z, double cos, double sin, double[] b, int sky, int block) {
        double x0 = b[0];
        double y0 = b[1];
        double z0 = b[2];
        double x1 = b[3];
        double y1 = b[4];
        double z1 = b[5];
        TextureAtlasSprite side = sprites[(int) b[6]];
        TextureAtlasSprite front = sprites[(int) b[7]];
        // Each face top-left, bottom-left, bottom-right, top-right as seen from outside.
        face(buffer, x, y, z, cos, sin, sky, block, front, 0.8F, x0, y1, z1, x0, y0, z1, x1, y0, z1, x1, y1, z1);
        face(buffer, x, y, z, cos, sin, sky, block, side, 0.8F, x1, y1, z0, x1, y0, z0, x0, y0, z0, x0, y1, z0);
        face(buffer, x, y, z, cos, sin, sky, block, side, 0.6F, x0, y1, z0, x0, y0, z0, x0, y0, z1, x0, y1, z1);
        face(buffer, x, y, z, cos, sin, sky, block, side, 0.6F, x1, y1, z1, x1, y0, z1, x1, y0, z0, x1, y1, z0);
        face(buffer, x, y, z, cos, sin, sky, block, side, 1.0F, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0);
        face(buffer, x, y, z, cos, sin, sky, block, side, 0.5F, x0, y0, z1, x0, y0, z0, x1, y0, z0, x1, y0, z1);
    }

    private static void face(BufferBuilder buffer, double x, double y, double z, double cos, double sin, int sky, int block,
                             TextureAtlasSprite sprite, float shade, double... v) {
        int c = (int) (255 * shade);
        float[] us = {sprite.getMinU(), sprite.getMinU(), sprite.getMaxU(), sprite.getMaxU()};
        float[] vs = {sprite.getMinV(), sprite.getMaxV(), sprite.getMaxV(), sprite.getMinV()};
        for (int i = 0; i < 4; i++) {
            // Model pixels about the block's centre, turned clockwise from above by the yaw.
            double mx = (v[i * 3] - 8D) * PX;
            double my = v[i * 3 + 1] * PX;
            double mz = (v[i * 3 + 2] - 8D) * PX;
            double rx = mx * cos - mz * sin;
            double rz = mx * sin + mz * cos;
            buffer.pos(x + 0.5D + rx, y + my, z + 0.5D + rz).color(c, c, c, 255).tex(us[i], vs[i]).lightmap(sky, block).endVertex();
        }
    }
}
