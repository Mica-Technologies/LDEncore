/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.gui.screen;

import dev.theatricalmod.theatrical.TheatricalConfigHandler;
import dev.theatricalmod.theatrical.client.gui.container.ContainerRadio;
import dev.theatricalmod.theatrical.network.TheatricalNetworkHandler;
import dev.theatricalmod.theatrical.network.TransmitterPacket;
import dev.theatricalmod.theatrical.radio.StationProgram;
import dev.theatricalmod.theatrical.radio.Transmitter;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityRadioAntenna;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * An FM antenna's transmitter screen: which station it carries (the nearest, or one picked from
 * the list, from any distance), on what frequency (the station's, or its own), and how far it
 * reaches. Every change goes to the server at once; the screen draws from the tile's synced copy.
 */
public class ScreenTransmitter extends GuiContainer {

    private static final int W = 240;
    private static final int H = 176;
    private static final int ROW = 10;
    private static final int LIST_TOP = 40;
    private static final int LIST_ROWS = 6;

    private static final int BG = 0xFFE9E5B4;
    private static final int PANEL = 0xFFF4F1CF;
    private static final int TITLE_BAR = 0xFF2C5F6E;
    private static final int TEXT = 0xFF1E1E1E;
    private static final int TEXT_DIM = 0xFF6B6650;
    private static final int GREEN = 0xFF2E7D4F;
    private static final int ROW_ON = 0xFFF2D95C;
    private static final int PAD = 0xFFD8D3A8;
    private static final int PAD_ON = 0xFF3D7DA3;

    private static final class Pad {
        final int x;
        final int y;
        final int w;
        final int h;
        final Runnable action;

        Pad(int x, int y, int w, int h, Runnable action) {
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.action = action;
        }
    }

    private final ContainerRadio<TileEntityRadioAntenna> container;
    private final List<Pad> pads = new ArrayList<>();
    private GuiTextField rangeField;
    private int scroll;
    private int shownRange = -1;

    public ScreenTransmitter(ContainerRadio<TileEntityRadioAntenna> container) {
        super(container);
        this.container = container;
        this.xSize = W;
        this.ySize = H;
    }

    @Override
    public void initGui() {
        super.initGui();
        Keyboard.enableRepeatEvents(true);
        rangeField = new GuiTextField(0, fontRenderer, guiLeft + 104, guiTop + H - 31, 50, 12);
        rangeField.setMaxStringLength(6);
    }

    @Override
    public void onGuiClosed() {
        super.onGuiClosed();
        Keyboard.enableRepeatEvents(false);
        sendRangeField();
    }

    private void sendRange(int blocks) {
        TileEntityRadioAntenna tile = container.blockEntity;
        if (tile != null) {
            TheatricalNetworkHandler.MAIN.sendToServer(TransmitterPacket.range(tile.getPos(), blocks));
        }
    }

    private void sendRangeField() {
        TileEntityRadioAntenna tile = container.blockEntity;
        if (tile == null || rangeField == null) {
            return;
        }
        try {
            int value = Integer.parseInt(rangeField.getText().trim());
            if (value != tile.getRange()) {
                sendRange(value);
            }
        } catch (NumberFormatException ignored) {
            // Leave it; the field shows the real value again on the next sync.
        }
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1F, 1F, 1F, 1F);
        pads.clear();
        TileEntityRadioAntenna tile = container.blockEntity;
        int x = guiLeft;
        int y = guiTop;
        drawRect(x - 2, y - 2, x + W + 2, y + H + 2, 0xFF111111);
        drawRect(x, y, x + W, y + H, BG);
        if (tile == null) {
            return;
        }
        drawRect(x, y, x + W, y + 11, TITLE_BAR);
        fontRenderer.drawString("FM Transmitter", x + 4, y + 2, 0xFFFFFF);

        StationProgram carried = tile.getCarried();
        drawRect(x + 3, y + 14, x + W - 3, y + 34, PANEL);
        if (carried.stationId == null) {
            fontRenderer.drawString("Off air: no station to carry", x + 7, y + 17, TEXT_DIM);
            fontRenderer.drawString(tile.getClientChosen() == null
                    ? "Put a workstation within " + TheatricalConfigHandler.RADIO.studioLinkRange + " blocks, or pick one"
                    : "The picked station is gone; pick another", x + 7, y + 25, TEXT_DIM);
        } else {
            fontRenderer.drawString("Transmitting " + carried.callSign + " on " + carried.frequencyText() + " FM", x + 7, y + 17, GREEN);
            fontRenderer.drawString("Covers " + tile.getRange() + " blocks around the antenna", x + 7, y + 25, TEXT_DIM);
        }

        // Station: nearest, or one picked.
        UUID chosen = tile.getClientChosen();
        List<TileEntityRadioAntenna.StationEntry> stations = tile.getClientStations();
        int rows = stations.size() + 1;
        scroll = Math.max(0, Math.min(scroll, rows - LIST_ROWS));
        drawRect(x + 3, y + LIST_TOP - 1, x + W - 3, y + LIST_TOP + LIST_ROWS * ROW + 1, 0xFFFFFFF0);
        for (int row = 0; row < LIST_ROWS; row++) {
            int index = scroll + row;
            if (index >= rows) {
                break;
            }
            int ry = y + LIST_TOP + row * ROW;
            TileEntityRadioAntenna.StationEntry entry = index == 0 ? null : stations.get(index - 1);
            boolean on = entry == null ? chosen == null : entry.id.equals(chosen);
            if (on) {
                drawRect(x + 4, ry, x + W - 4, ry + ROW, ROW_ON);
            }
            if (entry == null) {
                fontRenderer.drawString("Nearest station (within " + TheatricalConfigHandler.RADIO.studioLinkRange + " blocks)", x + 7, ry + 1, TEXT);
            } else {
                fontRenderer.drawString(entry.callSign, x + 7, ry + 1, TEXT);
                fontRenderer.drawString(StationProgram.formatFrequency(entry.frequency) + " FM", x + 70, ry + 1, TEXT_DIM);
                String far = entry.distance + " blocks away";
                fontRenderer.drawString(far, x + W - 10 - fontRenderer.getStringWidth(far), ry + 1, TEXT_DIM);
            }
            final UUID pick = entry == null ? null : entry.id;
            pads.add(new Pad(4, LIST_TOP + row * ROW, W - 8, ROW,
                    () -> TheatricalNetworkHandler.MAIN.sendToServer(TransmitterPacket.station(tile.getPos(), pick))));
        }

        // Frequency.
        int fy = y + LIST_TOP + LIST_ROWS * ROW + 6;
        int own = tile.getClientFrequency();
        fontRenderer.drawString("Frequency", x + 6, fy + 2, TEXT_DIM);
        pad(x + 60, fy, 52, 12, own == 0 ? PAD_ON : PAD, "Station's", own == 0 ? 0xFFFFFF : TEXT,
                () -> TheatricalNetworkHandler.MAIN.sendToServer(TransmitterPacket.frequency(tile.getPos(), 0)));
        int shown = own == 0 ? (carried.stationId == null ? 1011 : carried.frequency) : own;
        pad(x + 120, fy, 12, 12, PAD, "-", TEXT,
                () -> TheatricalNetworkHandler.MAIN.sendToServer(TransmitterPacket.frequency(tile.getPos(), Math.max(879, shown - 2))));
        String freq = StationProgram.formatFrequency(shown) + " FM";
        fontRenderer.drawString(freq, x + 136, fy + 2, own == 0 ? TEXT_DIM : TEXT);
        pad(x + 182, fy, 12, 12, PAD, "+", TEXT,
                () -> TheatricalNetworkHandler.MAIN.sendToServer(TransmitterPacket.frequency(tile.getPos(), Math.min(1079, shown + 2))));

        // Range.
        int ry = y + H - 32;
        int range = tile.getRange();
        if (range != shownRange && !rangeField.isFocused()) {
            rangeField.setText(Integer.toString(range));
            shownRange = range;
        }
        fontRenderer.drawString("Range", x + 6, ry + 3, TEXT_DIM);
        pad(x + 36, ry, 32, 13, PAD, "-1000", TEXT, () -> sendRange(range - 1000));
        pad(x + 70, ry, 28, 13, PAD, "-100", TEXT, () -> sendRange(range - 100));
        rangeField.x = x + 104;
        rangeField.y = ry;
        rangeField.drawTextBox();
        pad(x + 160, ry, 28, 13, PAD, "+100", TEXT, () -> sendRange(range + 100));
        pad(x + 190, ry, 34, 13, PAD, "+1000", TEXT, () -> sendRange(range + 1000));
        String limits = "blocks (" + Transmitter.MIN_RANGE + " to " + tile.getClientRangeLimit() + ")";
        fontRenderer.drawString(limits, x + 104, ry + 16, TEXT_DIM);
    }

    private void pad(int x, int y, int w, int h, int colour, String label, int textColour, Runnable action) {
        drawRect(x, y, x + w, y + h, 0xFF7D7860);
        drawRect(x + 1, y + 1, x + w - 1, y + h - 1, colour);
        int tw = fontRenderer.getStringWidth(label);
        fontRenderer.drawString(label, x + (w - tw) / 2, y + (h - 8) / 2, textColour);
        pads.add(new Pad(x - guiLeft, y - guiTop, w, h, action));
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        boolean wasFocused = rangeField.isFocused();
        rangeField.mouseClicked(mouseX, mouseY, mouseButton);
        if (wasFocused && !rangeField.isFocused()) {
            sendRangeField();
        }
        if (mouseButton == 0) {
            int mx = mouseX - guiLeft;
            int my = mouseY - guiTop;
            for (int i = pads.size() - 1; i >= 0; i--) {
                Pad pad = pads.get(i);
                if (mx >= pad.x && mx < pad.x + pad.w && my >= pad.y && my < pad.y + pad.h) {
                    mc.getSoundHandler().playSound(net.minecraft.client.audio.PositionedSoundRecord.getMasterRecord(
                            net.minecraft.init.SoundEvents.UI_BUTTON_CLICK, 1.0F));
                    pad.action.run();
                    return;
                }
            }
        }
        super.mouseClicked(mouseX, mouseY, mouseButton);
    }

    @Override
    public void handleMouseInput() throws IOException {
        super.handleMouseInput();
        int wheel = Mouse.getEventDWheel();
        if (wheel != 0) {
            scroll = Math.max(0, scroll + (wheel > 0 ? -1 : 1));
        }
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (rangeField.isFocused()) {
            if (keyCode == Keyboard.KEY_RETURN) {
                sendRangeField();
                rangeField.setFocused(false);
                return;
            }
            if (keyCode != Keyboard.KEY_ESCAPE) {
                if (Character.isDigit(typedChar) || keyCode == Keyboard.KEY_BACK || keyCode == Keyboard.KEY_DELETE
                        || keyCode == Keyboard.KEY_LEFT || keyCode == Keyboard.KEY_RIGHT) {
                    rangeField.textboxKeyTyped(typedChar, keyCode);
                }
                return;
            }
        }
        super.keyTyped(typedChar, keyCode);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
