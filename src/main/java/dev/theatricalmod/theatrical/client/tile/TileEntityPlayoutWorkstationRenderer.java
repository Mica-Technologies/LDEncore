/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.tile;

import dev.theatricalmod.theatrical.block.radio.BlockRadioProp;
import dev.theatricalmod.theatrical.block.radio.BlockRadioTileProp;
import dev.theatricalmod.theatrical.client.gui.screen.ScreenPlayoutWorkstation;
import dev.theatricalmod.theatrical.radio.RadioCatalog;
import dev.theatricalmod.theatrical.radio.RadioStation;
import dev.theatricalmod.theatrical.radio.StationProgram;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityPlayoutWorkstation;
import net.minecraft.block.state.IBlockState;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import net.minecraft.client.renderer.tileentity.TileEntitySpecialRenderer;
import net.minecraft.world.World;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

/**
 * The playout workstation's monitor, live: the station, what is on air, the countdown to its end
 * with its progress bar, and what is next, in the screen's own colours. Drawn only within a
 * short distance, where the text can be read at all; beyond it the monitor shows its baked
 * screen texture.
 */
@SideOnly(Side.CLIENT)
public class TileEntityPlayoutWorkstationRenderer extends TileEntitySpecialRenderer<TileEntityPlayoutWorkstation> {

    /** The display area on the monitor's front face, in model pixels (front facing south). */
    private static final double SCREEN_LEFT = 2.0D;
    private static final double SCREEN_TOP = 14.0D;
    private static final double SCREEN_Z = 9.03D;
    /** Font units per model pixel: the display is 12 px wide, so 120 units across. */
    private static final float UNITS_PER_PX = 10F;
    private static final int WIDTH = 120;
    private static final int HEIGHT = 85;
    private static final double MAX_DISTANCE_SQ = 12D * 12D;

    @Override
    public void render(TileEntityPlayoutWorkstation te, double x, double y, double z, float partialTicks, int destroyStage, float alpha) {
        World world = te.getWorld();
        IBlockState state = world.getBlockState(te.getPos());
        if (!(state.getBlock() instanceof BlockRadioTileProp) || x * x + y * y + z * z > MAX_DISTANCE_SQ) {
            return;
        }
        FontRenderer font = getFontRenderer();
        if (font == null) {
            return;
        }
        long now = world.getTotalWorldTime();

        GlStateManager.pushMatrix();
        GlStateManager.translate(x + 0.5D, y, z + 0.5D);
        GlStateManager.rotate(-BlockRadioProp.yRotation(state.getValue(BlockRadioProp.FACING)), 0F, 1F, 0F);
        GlStateManager.translate(-0.5D, 0D, -0.5D);
        GlStateManager.translate(SCREEN_LEFT / 16D, SCREEN_TOP / 16D, SCREEN_Z / 16D);
        float scale = 1F / 16F / UNITS_PER_PX;
        GlStateManager.scale(scale, -scale, scale);
        GlStateManager.disableLighting();
        GlStateManager.depthMask(false);
        OpenGlHelper.setLightmapTextureCoords(OpenGlHelper.lightmapTexUnit, 240F, 240F);

        Gui.drawRect(0, 0, WIDTH, HEIGHT, 0xFFE9E5B4);
        Gui.drawRect(0, 0, WIDTH, 9, 0xFF2C5F6E);
        GlStateManager.enableTexture2D();
        String head = te.getCallSign() + " " + StationProgram.formatFrequency(te.getFrequency());
        font.drawString(head, 2, 1, 0xFFFFFF);
        String clock = worldClockShort(world.getWorldTime());
        font.drawString(clock, WIDTH - 2 - font.getStringWidth(clock), 1, 0xFFFFFF);

        RadioStation station = te.station();
        StationProgram program = te.getProgram();
        if (station == null || !program.isOnAir()) {
            font.drawString("OFF AIR", 4, 16, 0xFF8A836A);
        } else {
            font.drawString(font.trimStringToWidth(program.title(), WIDTH - 6), 3, 12, 0xFF1E1E1E);
            String countdown = ScreenPlayoutWorkstation.countdownFor(station, now);
            GlStateManager.pushMatrix();
            GlStateManager.translate(WIDTH - 3 - font.getStringWidth(countdown) * 2, 23, 0);
            GlStateManager.scale(2F, 2F, 1F);
            font.drawString(countdown, 0, 0, 0xFF2E7D4F);
            GlStateManager.popMatrix();
            boolean live = program.isLive();
            boolean event = !station.getAirEvent().isEmpty();
            font.drawString(event ? station.isAirId() ? "ID" : "BREAK" : live ? "STREAM" : station.isAuto() ? "AUTO" : "LIVE", 3, 25,
                    event || live || !station.isAuto() ? 0xFFC0392B : 0xFF4B3A8C);
            long end = station.getAirEnd();
            if (end > station.getAirStart()) {
                double fraction = Math.min(1D, (now - station.getAirStart()) / (double) (end - station.getAirStart()));
                int done = (int) ((WIDTH - 6) * Math.max(0D, fraction));
                GlStateManager.disableTexture2D();
                Gui.drawRect(3, 42, 3 + done, 45, 0xFF3FA65A);
                Gui.drawRect(3 + done, 42, WIDTH - 3, 45, 0xFFD9534F);
                GlStateManager.enableTexture2D();
            }
        }
        RadioStation.LogItem next = station == null ? null : station.getCuedItem();
        font.drawString("Next:", 3, 52, 0xFF6B6650);
        font.drawString(next == null ? "-" : font.trimStringToWidth(station.itemTitle(next), WIDTH - 6), 3, 62, 0xFF2B4F2B);
        font.drawString("Encore AirDeck", 3, 75, 0xFF9C967A);

        GlStateManager.depthMask(true);
        GlStateManager.enableLighting();
        GlStateManager.popMatrix();
    }

    private static String worldClockShort(long worldTime) {
        long day = Math.floorMod(worldTime, 24000L);
        long minutes = (day * 36L / 600L + 6L * 60L) % (24L * 60L);
        long hours = minutes / 60L;
        long h12 = hours % 12L == 0 ? 12L : hours % 12L;
        return String.format("%d:%02d %s", h12, minutes % 60L, hours < 12 ? "AM" : "PM");
    }
}
