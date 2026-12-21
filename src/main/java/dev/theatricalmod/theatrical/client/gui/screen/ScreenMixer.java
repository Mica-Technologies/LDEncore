/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.gui.screen;

import dev.theatricalmod.theatrical.block.radio.BlockOnAirConsole;
import dev.theatricalmod.theatrical.client.gui.container.ContainerRadio;
import dev.theatricalmod.theatrical.network.ConsoleFaderPacket;
import dev.theatricalmod.theatrical.network.TheatricalNetworkHandler;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityOnAirConsole;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.input.Mouse;

import java.io.IOException;

/**
 * The on-air console's mixer screen: its twelve faders side by side, as on the desk. Drag a fader
 * (or scroll over it) and the console in the world moves with it, for everyone, while the screen
 * is open. Values go to the server as they change, at most once a tick per fader, and the screen
 * draws what the player is holding until the server's copy catches up.
 */
public class ScreenMixer extends GuiContainer {

    private static final int CHANNELS = BlockOnAirConsole.CHANNELS;
    private static final int STRIP = 22;
    private static final int W = 12 + CHANNELS * STRIP;
    private static final int H = 150;
    private static final int TRACK_TOP = 32;
    private static final int TRACK_H = 90;

    private static final int BG = 0xFF2A2C30;
    private static final int STRIP_BG = 0xFF383B41;
    private static final int TITLE_BAR = 0xFF2C5F6E;
    private static final int TEXT = 0xFFE6E6E6;
    private static final int TEXT_DIM = 0xFF9DA3AD;

    /** Labels as a small talk/music station's board is usually laid out. */
    private static final String[] LABELS = {"MIC 1", "MIC 2", "MIC 3", "GUEST", "PHONE", "CD", "AIR", "AUX", "REMOTE", "SPARE", "PGM", "MON"};
    private static final int[] CAPS = {0xFFE8E8E8, 0xFFE8E8E8, 0xFFE8E8E8, 0xFFE8E8E8, 0xFF5DADE2, 0xFF58D68D, 0xFFF4D03F,
            0xFF58D68D, 0xFF5DADE2, 0xFFAAB7B8, 0xFFE74C3C, 0xFFE74C3C};

    private final ContainerRadio<TileEntityOnAirConsole> container;
    private int dragging = -1;
    /** What the player set and has not yet seen come back, per fader; -1 when there is none. */
    private final int[] pending = new int[CHANNELS];
    private final int[] lastSent = new int[CHANNELS];

    public ScreenMixer(ContainerRadio<TileEntityOnAirConsole> container) {
        super(container);
        this.container = container;
        this.xSize = W;
        this.ySize = H;
        java.util.Arrays.fill(pending, -1);
        java.util.Arrays.fill(lastSent, -1);
    }

    private int value(int channel) {
        TileEntityOnAirConsole tile = container.blockEntity;
        int server = tile == null ? 0 : tile.getFader(channel);
        if (pending[channel] >= 0 && pending[channel] == server) {
            pending[channel] = -1;
        }
        return pending[channel] >= 0 ? pending[channel] : server;
    }

    private void set(int channel, int value) {
        int v = Math.max(0, Math.min(100, value));
        pending[channel] = v;
    }

    @Override
    public void updateScreen() {
        super.updateScreen();
        // Send what changed since the last tick: dragging sends a steady stream, not one per pixel.
        TileEntityOnAirConsole tile = container.blockEntity;
        if (tile == null) {
            return;
        }
        for (int c = 0; c < CHANNELS; c++) {
            if (pending[c] >= 0 && pending[c] != lastSent[c]) {
                TheatricalNetworkHandler.MAIN.sendToServer(new ConsoleFaderPacket(tile.getPos(), c, pending[c]));
                lastSent[c] = pending[c];
            }
        }
    }

    @Override
    public void onGuiClosed() {
        updateScreen();
        super.onGuiClosed();
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1F, 1F, 1F, 1F);
        int x = guiLeft;
        int y = guiTop;
        drawRect(x - 2, y - 2, x + W + 2, y + H + 2, 0xFF111111);
        drawRect(x, y, x + W, y + H, BG);
        drawRect(x, y, x + W, y + 11, TITLE_BAR);
        fontRenderer.drawString("On-air console", x + 4, y + 2, 0xFFFFFF);
        for (int c = 0; c < CHANNELS; c++) {
            int sx = x + 6 + c * STRIP;
            drawRect(sx + 1, y + 14, sx + STRIP - 1, y + H - 6, STRIP_BG);
            String label = LABELS[c];
            GlStateManager.pushMatrix();
            GlStateManager.translate(sx + STRIP / 2F, y + 18, 0);
            GlStateManager.scale(0.5F, 0.5F, 1F);
            fontRenderer.drawString(label, -fontRenderer.getStringWidth(label) / 2, 0, TEXT_DIM);
            GlStateManager.popMatrix();
            // The slot.
            int cx = sx + STRIP / 2;
            drawRect(cx - 1, y + TRACK_TOP, cx + 1, y + TRACK_TOP + TRACK_H, 0xFF111111);
            for (int tick = 0; tick <= 10; tick++) {
                int ty = y + TRACK_TOP + TRACK_H - tick * TRACK_H / 10;
                drawRect(cx - 5, ty, cx - 3, ty + 1, 0xFF6B707A);
            }
            // The cap.
            int v = value(c);
            int capY = y + TRACK_TOP + TRACK_H - v * TRACK_H / 100;
            drawRect(cx - 6, capY - 4, cx + 6, capY + 4, 0xFF15171A);
            drawRect(cx - 5, capY - 3, cx + 5, capY + 3, CAPS[c]);
            drawRect(cx - 5, capY, cx + 5, capY + 1, 0xFF15171A);
            String text = Integer.toString(v);
            fontRenderer.drawString(text, cx - fontRenderer.getStringWidth(text) / 2, y + H - 18, TEXT);
        }
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
    }

    private int channelAt(int mouseX, int mouseY) {
        int mx = mouseX - guiLeft - 6;
        int my = mouseY - guiTop;
        if (mx < 0 || my < 14 || my > H - 6) {
            return -1;
        }
        int c = mx / STRIP;
        return c < CHANNELS ? c : -1;
    }

    private int valueAt(int mouseY) {
        double fraction = (guiTop + TRACK_TOP + TRACK_H - mouseY) / (double) TRACK_H;
        return (int) Math.round(Math.max(0D, Math.min(1D, fraction)) * 100D);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        int c = channelAt(mouseX, mouseY);
        if (mouseButton == 0 && c >= 0) {
            dragging = c;
            set(c, valueAt(mouseY));
            return;
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    protected void mouseClickMove(int mouseX, int mouseY, int clickedMouseButton, long timeSinceLastClick) {
        if (dragging >= 0) {
            set(dragging, valueAt(mouseY));
            return;
        }
        super.mouseClickMove(mouseX, mouseY, clickedMouseButton, timeSinceLastClick);
    }

    @Override
    protected void mouseReleased(int mouseX, int mouseY, int state) {
        dragging = -1;
        super.mouseReleased(mouseX, mouseY, state);
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) {
            int mouseX = Mouse.getEventX() * width / mc.displayWidth;
            int mouseY = height - Mouse.getEventY() * height / mc.displayHeight - 1;
            int c = channelAt(mouseX, mouseY);
            if (c >= 0) {
                set(c, value(c) + (wheel > 0 ? 5 : -5));
            }
        }
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
