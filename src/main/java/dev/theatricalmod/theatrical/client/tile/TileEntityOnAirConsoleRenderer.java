/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.tile;

import dev.theatricalmod.theatrical.block.radio.BlockOnAirConsole;
import dev.theatricalmod.theatrical.block.radio.BlockRadioProp;
import dev.theatricalmod.theatrical.client.radio.RadioAudioEngine;
import dev.theatricalmod.theatrical.radio.RadioRegistry;
import dev.theatricalmod.theatrical.radio.StationProgram;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityOnAirConsole;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityPlayoutWorkstation;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.renderer.BufferBuilder;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.Tessellator;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.client.renderer.vertex.DefaultVertexFormats;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.opengl.GL11;

/**
 * Draws what moves on the on-air console: the fader caps, a lamp per channel, and the needles of
 * the four VU meters. The housing, the fader slots and the meter faces are the baked model.
 *
 * The meters follow the audio this client is playing for the nearest workstation, so they move
 * with the music the player hears. A station on air that this client is not playing (audio off,
 * or out of range) gets a believable wander instead, so a console still looks alive.
 */
@SideOnly(Side.CLIENT)
public class TileEntityOnAirConsoleRenderer extends TileEntitySpecialRenderer<TileEntityOnAirConsole> {

    private static final double PX = 1D / 16D;
    /** The meter windows' centres, in console pixels from the operator's left. */
    private static final double[] METER_X = {5.5D, 11.5D, 20.5D, 26.5D};
    private static final double METER_PIVOT_Y = 4.0D;
    private static final double METER_FACE_Z = 5.02D;
    private static final double NEEDLE_LENGTH = 3.0D;
    private static final double MAX_DISTANCE_SQ = 32D * 32D;

    @Override
    public void render(TileEntityOnAirConsole te, double x, double y, double z, float partialTicks, int destroyStage, float alpha) {
        World world = te.getWorld();
        IBlockState state = world.getBlockState(te.getPos());
        if (!(state.getBlock() instanceof BlockOnAirConsole) || x * x + y * y + z * z > MAX_DISTANCE_SQ) {
            return;
        }
        float level = level(te, world);
        updateNeedles(te, level);

        GlStateManager.pushMatrix();
        GlStateManager.translate(x + 0.5D, y, z + 0.5D);
        GlStateManager.rotate(-BlockRadioProp.yRotation(state.getValue(BlockRadioProp.FACING)), 0F, 1F, 0F);
        GlStateManager.translate(-0.5D, 0D, -0.5D);
        GlStateManager.scale(PX, PX, PX);
        GlStateManager.disableTexture2D();
        GlStateManager.disableLighting();
        GlStateManager.disableCull();

        int light = world.getCombinedLight(te.getPos().up(), 0);
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, light & 0xFFFF, (light >> 16) & 0xFFFF);
        Tessellator tessellator = Tessellator.getInstance();
        BufferBuilder buffer = tessellator.getBuffer();
        buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        for (int channel = 0; channel < BlockOnAirConsole.CHANNELS; channel++) {
            double cx = BlockOnAirConsole.STRIP_START + channel * BlockOnAirConsole.STRIP_WIDTH + BlockOnAirConsole.STRIP_WIDTH / 2D;
            double fader = te.getFader(channel) / 100D;
            double cz = BlockOnAirConsole.FADER_DOWN_Z - fader * (BlockOnAirConsole.FADER_DOWN_Z - BlockOnAirConsole.FADER_UP_Z);
            boolean master = channel >= BlockOnAirConsole.CHANNELS - 2;
            int cap = master ? 0xC0392B : 0x3A3B3E;
            box(buffer, cx - 0.75D, BlockOnAirConsole.TOP_Y, cz - 0.45D, cx + 0.75D, BlockOnAirConsole.TOP_Y + 0.9D, cz + 0.45D, cap);
            box(buffer, cx - 0.8D, BlockOnAirConsole.TOP_Y + 0.9D, cz - 0.15D, cx + 0.8D, BlockOnAirConsole.TOP_Y + 1.0D, cz + 0.15D, 0xEEEEEE);
        }
        tessellator.draw();

        // Lamps and meter needles glow, so they are drawn full bright.
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240F, 240F);
        buffer.begin(GL11.GL_QUADS, DefaultVertexFormats.POSITION_COLOR);
        for (int channel = 0; channel < BlockOnAirConsole.CHANNELS; channel++) {
            double cx = BlockOnAirConsole.STRIP_START + channel * BlockOnAirConsole.STRIP_WIDTH + BlockOnAirConsole.STRIP_WIDTH / 2D;
            boolean on = te.getFader(channel) > 5;
            int colour = on ? (channel % 3 == 0 ? 0xFF4A2A : 0xFFA22E) : 0x5A3A22;
            box(buffer, cx - 0.7D, BlockOnAirConsole.TOP_Y, 5.6D, cx + 0.7D, BlockOnAirConsole.TOP_Y + 0.4D, 6.6D, colour);
        }
        for (int meter = 0; meter < METER_X.length; meter++) {
            double angle = Math.toRadians(-45D + 90D * te.clientNeedles[meter]);
            double px = METER_X[meter];
            double tipX = px + Math.sin(angle) * NEEDLE_LENGTH;
            double tipY = METER_PIVOT_Y + Math.cos(angle) * NEEDLE_LENGTH;
            needle(buffer, px, METER_PIVOT_Y, tipX, tipY, METER_FACE_Z, 0x1A1A1A);
        }
        tessellator.draw();

        GlStateManager.enableCull();
        GlStateManager.enableLighting();
        GlStateManager.enableTexture2D();
        GlStateManager.popMatrix();
    }

    /** How loud the console's station is right now, 0..1, as the meters should read it. */
    private static float level(TileEntityOnAirConsole te, World world) {
        TileEntityPlayoutWorkstation station = RadioRegistry.nearestStation(world, te.getPos(), 16D);
        if (station == null) {
            return 0F;
        }
        StationProgram program = station.getProgram();
        if (!program.isOnAir()) {
            return 0F;
        }
        if (RadioAudioEngine.isPlaying(program.stationId)) {
            return Math.min(1F, RadioAudioEngine.levelOf(program.stationId) * 3.2F);
        }
        // Not heard here: a plausible programme level that wanders.
        double t = (world.getTotalWorldTime() + te.getPos().hashCode()) * 0.37D;
        return (float) (0.55D + 0.2D * Math.sin(t) * Math.sin(t * 2.3D + 1D)) * program.fadeGain(world.getTotalWorldTime());
    }

    /** VU ballistics, roughly: the needle rises quickly and falls back more slowly. */
    private static void updateNeedles(TileEntityOnAirConsole te, float level) {
        // Scaled by the time since the last frame, so the needles move alike at any frame rate.
        long now = System.nanoTime();
        double dt = te.clientNeedlesAt == 0L ? 0D : Math.min(0.25D, (now - te.clientNeedlesAt) / 1.0E9D);
        te.clientNeedlesAt = now;
        float rise = (float) (1D - Math.exp(-dt * 25D));
        float fall = (float) (1D - Math.exp(-dt * 5D));
        for (int i = 0; i < te.clientNeedles.length; i++) {
            // The two pairs (program, monitor) read a touch differently, as real pairs do.
            float target = Math.min(1F, level * (i < 2 ? 1F : 0.85F) * (i % 2 == 0 ? 1F : 0.96F));
            float current = te.clientNeedles[i];
            float rate = target > current ? rise : fall;
            te.clientNeedles[i] = current + (target - current) * rate;
        }
    }

    private static void needle(BufferBuilder buffer, double x0, double y0, double x1, double y1, double z, int colour) {
        double dx = y1 - y0;
        double dy = -(x1 - x0);
        double length = Math.sqrt(dx * dx + dy * dy);
        double w = 0.12D / Math.max(1.0E-6D, length);
        dx *= w;
        dy *= w;
        int r = (colour >> 16) & 0xFF;
        int g = (colour >> 8) & 0xFF;
        int b = colour & 0xFF;
        buffer.pos(x0 - dx, y0 - dy, z).color(r, g, b, 255).endVertex();
        buffer.pos(x0 + dx, y0 + dy, z).color(r, g, b, 255).endVertex();
        buffer.pos(x1 + dx, y1 + dy, z).color(r, g, b, 255).endVertex();
        buffer.pos(x1 - dx, y1 - dy, z).color(r, g, b, 255).endVertex();
    }

    /** An axis-aligned box with its top lightest and its sides shaded, in model pixels. */
    static void box(BufferBuilder buffer, double x0, double y0, double z0, double x1, double y1, double z1, int colour) {
        int r = (colour >> 16) & 0xFF;
        int g = (colour >> 8) & 0xFF;
        int b = colour & 0xFF;
        face(buffer, r, g, b, 1F, x0, y1, z0, x0, y1, z1, x1, y1, z1, x1, y1, z0);
        face(buffer, r, g, b, 0.5F, x0, y0, z0, x1, y0, z0, x1, y0, z1, x0, y0, z1);
        face(buffer, r, g, b, 0.8F, x0, y0, z0, x0, y1, z0, x1, y1, z0, x1, y0, z0);
        face(buffer, r, g, b, 0.8F, x0, y0, z1, x1, y0, z1, x1, y1, z1, x0, y1, z1);
        face(buffer, r, g, b, 0.6F, x0, y0, z0, x0, y0, z1, x0, y1, z1, x0, y1, z0);
        face(buffer, r, g, b, 0.6F, x1, y0, z0, x1, y1, z0, x1, y1, z1, x1, y0, z1);
    }

    private static void face(BufferBuilder buffer, int r, int g, int b, float shade,
                             double ax, double ay, double az, double bx, double by, double bz,
                             double cx, double cy, double cz, double dx, double dy, double dz) {
        int sr = (int) (r * shade);
        int sg = (int) (g * shade);
        int sb = (int) (b * shade);
        buffer.pos(ax, ay, az).color(sr, sg, sb, 255).endVertex();
        buffer.pos(bx, by, bz).color(sr, sg, sb, 255).endVertex();
        buffer.pos(cx, cy, cz).color(sr, sg, sb, 255).endVertex();
        buffer.pos(dx, dy, dz).color(sr, sg, sb, 255).endVertex();
    }
}
