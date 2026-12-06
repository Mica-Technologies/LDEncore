/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.gui.screen;

import dev.theatricalmod.theatrical.client.gui.container.ContainerRadio;
import dev.theatricalmod.theatrical.network.RadioReceiverPacket;
import dev.theatricalmod.theatrical.network.TheatricalNetworkHandler;
import dev.theatricalmod.theatrical.radio.RadioCatalog;
import dev.theatricalmod.theatrical.radio.StationProgram;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityPlayoutWorkstation;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityRadioReceiver;
import net.minecraft.client.gui.GuiButton;
import net.minecraft.client.gui.inventory.GuiContainer;

import java.io.IOException;

/**
 * The tabletop radio: power, a tuning dial in FM steps, and volume. What it hears comes from the
 * server, which tunes it to the nearest antenna carrying that frequency.
 */
public class ScreenRadioReceiver extends GuiContainer {

    private static final int BUTTON_POWER = 0;
    private static final int BUTTON_DOWN_BIG = 1;
    private static final int BUTTON_DOWN = 2;
    private static final int BUTTON_UP = 3;
    private static final int BUTTON_UP_BIG = 4;
    private static final int BUTTON_QUIETER = 5;
    private static final int BUTTON_LOUDER = 6;

    private final ContainerRadio<TileEntityRadioReceiver> container;

    public ScreenRadioReceiver(ContainerRadio<TileEntityRadioReceiver> container) {
        super(container);
        this.container = container;
        this.xSize = 200;
        this.ySize = 120;
    }

    @Override
    public void initGui() {
        super.initGui();
        int x = guiLeft;
        int y = guiTop;
        buttonList.add(new GuiButton(BUTTON_POWER, x + 8, y + 8, 40, 20, "Power"));
        buttonList.add(new GuiButton(BUTTON_DOWN_BIG, x + 8, y + 64, 28, 20, "<<"));
        buttonList.add(new GuiButton(BUTTON_DOWN, x + 38, y + 64, 28, 20, "<"));
        buttonList.add(new GuiButton(BUTTON_UP, x + 134, y + 64, 28, 20, ">"));
        buttonList.add(new GuiButton(BUTTON_UP_BIG, x + 164, y + 64, 28, 20, ">>"));
        buttonList.add(new GuiButton(BUTTON_QUIETER, x + 8, y + 92, 28, 20, "-"));
        buttonList.add(new GuiButton(BUTTON_LOUDER, x + 164, y + 92, 28, 20, "+"));
    }

    @Override
    protected void actionPerformed(GuiButton button) throws IOException {
        TileEntityRadioReceiver tile = container.blockEntity;
        if (tile == null) {
            return;
        }
        boolean powered = tile.isPowered();
        int frequency = tile.getFrequency();
        int volume = tile.getVolume();
        switch (button.id) {
            case BUTTON_POWER:
                powered = !powered;
                break;
            case BUTTON_DOWN_BIG:
                frequency -= 10;
                break;
            case BUTTON_DOWN:
                frequency -= 2;
                break;
            case BUTTON_UP:
                frequency += 2;
                break;
            case BUTTON_UP_BIG:
                frequency += 10;
                break;
            case BUTTON_QUIETER:
                volume -= 10;
                break;
            case BUTTON_LOUDER:
                volume += 10;
                break;
            default:
                return;
        }
        frequency = Math.max(TileEntityPlayoutWorkstation.MIN_FREQUENCY, Math.min(TileEntityPlayoutWorkstation.MAX_FREQUENCY, frequency));
        volume = Math.max(0, Math.min(100, volume));
        TheatricalNetworkHandler.MAIN.sendToServer(new RadioReceiverPacket(tile.getPos(), powered, frequency, volume));
    }

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        int x = guiLeft;
        int y = guiTop;
        drawRect(x - 2, y - 2, x + xSize + 2, y + ySize + 2, 0xFF2A1C12);
        drawRect(x, y, x + xSize, y + ySize, 0xFF6B4A2E);
        TileEntityRadioReceiver tile = container.blockEntity;
        if (tile == null) {
            return;
        }
        // The dial window.
        drawRect(x + 8, y + 34, x + xSize - 8, y + 60, tile.isPowered() ? 0xFFF2E3B3 : 0xFF8C826A);
        // Dial scale: 88 to 108, with the needle at the tuned frequency.
        int left = x + 14;
        int right = x + xSize - 14;
        for (int mhz = 88; mhz <= 108; mhz += 2) {
            int tx = left + (right - left) * (mhz - 88) / 20;
            drawRect(tx, y + 50, tx + 1, y + 58, 0xFF5A4A30);
            if ((mhz - 88) % 4 == 0) {
                String label = Integer.toString(mhz);
                fontRenderer.drawString(label, tx - fontRenderer.getStringWidth(label) / 2, y + 41, 0xFF5A4A30);
            }
        }
        int needle = left + (int) ((right - left) * (tile.getFrequency() - 880) / 200D);
        drawRect(needle, y + 36, needle + 1, y + 59, 0xFFC0392B);
        GuiButton power = buttonList.get(BUTTON_POWER);
        power.displayString = tile.isPowered() ? "On" : "Off";
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
        TileEntityRadioReceiver tile = container.blockEntity;
        if (tile == null) {
            return;
        }
        String freq = StationProgram.formatFrequency(tile.getFrequency()) + " FM";
        fontRenderer.drawString(freq, 100 - fontRenderer.getStringWidth(freq) / 2, 70, 0xFFF2E3B3);
        String volume = "Volume " + tile.getVolume() + "%";
        fontRenderer.drawString(volume, 100 - fontRenderer.getStringWidth(volume) / 2, 98, 0xFFF2E3B3);
        String status;
        StationProgram program = tile.getProgram();
        if (!tile.isPowered()) {
            status = "";
        } else if (program.stationId == null) {
            status = "No signal";
        } else {
            RadioCatalog.Track track = program.getTrack();
            status = program.callSign + (track == null ? " (silence)" : " ♫ " + track.title);
        }
        fontRenderer.drawString(fontRenderer.trimStringToWidth(status, 140), 54, 14, 0xFFF2E3B3);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }
}
