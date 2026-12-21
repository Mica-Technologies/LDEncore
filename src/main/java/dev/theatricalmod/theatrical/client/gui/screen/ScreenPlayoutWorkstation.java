/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.gui.screen;

import dev.theatricalmod.theatrical.client.gui.container.ContainerRadio;
import dev.theatricalmod.theatrical.client.radio.RadioAudioEngine;
import dev.theatricalmod.theatrical.network.StationActionPacket;
import dev.theatricalmod.theatrical.network.StationActionPacket.Action;
import dev.theatricalmod.theatrical.network.TheatricalNetworkHandler;
import dev.theatricalmod.theatrical.radio.LiveStreams;
import dev.theatricalmod.theatrical.radio.RadioCatalog;
import dev.theatricalmod.theatrical.radio.RadioStation;
import dev.theatricalmod.theatrical.radio.StationProgram;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityPlayoutWorkstation;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.GlStateManager;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * The playout workstation's screen: "Encore AirDeck", an operator's view of a radio station in the
 * layout broadcast playout software uses. Across the top, what is on air, a big countdown to its
 * end and the bar of its progress, with Auto, Fade/Stop and Stop After. Below, the next item and
 * Go. Then four tabs: the show log, eight hot buttons, the library to build the log from, and
 * Live Events, the internet streams the station can carry. Along the bottom, the station's call
 * sign and frequency and the station clock.
 *
 * Every control is a coloured pad drawn here rather than a vanilla button, to read like a
 * broadcast console's touchscreen. Every change goes to the server as a {@link StationActionPacket};
 * the screen redraws from the tile, which the server syncs back.
 */
public class ScreenPlayoutWorkstation extends GuiContainer {

    private static final int W = 300;
    private static final int H = 212;
    private static final int ROW = 10;
    private static final int LIST_TOP = 108;
    private static final int LIST_ROWS = 7;
    /** Live Events: rows of streams (the address fields take the rest). */
    private static final int LIVE_ROWS = 4;
    private static final int[] LIVE_MINUTES = {5, 10, 15, 30, 60, 120, 240};

    private static final int BG = 0xFFE9E5B4;
    private static final int PANEL = 0xFFF4F1CF;
    private static final int TITLE_BAR = 0xFF2C5F6E;
    private static final int TEXT = 0xFF1E1E1E;
    private static final int TEXT_DIM = 0xFF6B6650;
    private static final int GREEN = 0xFF2E7D4F;
    private static final int RED = 0xFFC0392B;
    private static final int PURPLE = 0xFF4B3A8C;
    private static final int PURPLE_OFF = 0xFF8F86B5;
    private static final int SALMON = 0xFFD9826F;
    private static final int SALMON_ON = 0xFFB33A2A;
    private static final int ROW_ON_AIR = 0xFFF2D95C;
    private static final int ROW_CUED = 0xFF9FD7B2;
    private static final int ROW_SELECTED = 0xFFB9D4E8;
    private static final int TAB_ON = 0xFF3D7DA3;
    private static final int TAB_OFF = 0xFFC9C4A0;
    private static final int PAD = 0xFFD8D3A8;
    private static final int STREAM = 0xFF7A4FA3;

    private enum Tab { LOG, HOT, LIBRARY, LIVE }

    /** A clickable pad: its box in screen-relative pixels and what it does. */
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

        boolean contains(int mx, int my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private final ContainerRadio<TileEntityPlayoutWorkstation> container;
    private final List<Pad> pads = new ArrayList<>();
    private Tab tab = Tab.LOG;
    private int scroll = 0;
    private int selected = -1;
    private int hotSlot = 0;
    private int liveMinutes = 3;
    private GuiTextField callSign;
    private GuiTextField streamName;
    private GuiTextField streamUrl;

    public ScreenPlayoutWorkstation(ContainerRadio<TileEntityPlayoutWorkstation> container) {
        super(container);
        this.container = container;
        this.xSize = W;
        this.ySize = H;
    }

    @Override
    public void initGui() {
        super.initGui();
        Keyboard.enableRepeatEvents(true);
        TileEntityPlayoutWorkstation tile = container.blockEntity;
        callSign = new GuiTextField(0, fontRenderer, guiLeft + 30, guiTop + H - 13, 48, 10);
        callSign.setMaxStringLength(RadioStation.MAX_CALL_SIGN);
        callSign.setEnableBackgroundDrawing(false);
        callSign.setTextColor(0xFFFFFF);
        callSign.setText(tile == null ? "" : tile.getCallSign());
        int fy = guiTop + LIST_TOP + LIVE_ROWS * ROW + 18;
        streamName = new GuiTextField(1, fontRenderer, guiLeft + 36, fy, 70, 11);
        streamName.setMaxStringLength(LiveStreams.MAX_NAME);
        streamUrl = new GuiTextField(2, fontRenderer, guiLeft + 140, fy, 112, 11);
        streamUrl.setMaxStringLength(LiveStreams.MAX_URL);
    }

    @Override
    public void onGuiClosed() {
        super.onGuiClosed();
        Keyboard.enableRepeatEvents(false);
        sendCallSign();
    }

    private void send(Action action, int a, int b, String text) {
        TileEntityPlayoutWorkstation tile = container.blockEntity;
        if (tile != null) {
            TheatricalNetworkHandler.MAIN.sendToServer(new StationActionPacket(tile.getPos(), action, a, b, text));
        }
    }

    private void send(Action action, int a) {
        send(action, a, 0, "");
    }

    private void send(Action action) {
        send(action, 0, 0, "");
    }

    private void sendCallSign() {
        TileEntityPlayoutWorkstation tile = container.blockEntity;
        if (tile != null && callSign != null && !callSign.getText().trim().isEmpty()
                && !callSign.getText().trim().equalsIgnoreCase(tile.getCallSign())) {
            send(Action.SET_CALL_SIGN, 0, 0, callSign.getText());
        }
    }

    private boolean mayEditStreams(TileEntityPlayoutWorkstation tile) {
        return tile.opsMayAddStreams() && mc.player != null && mc.player.canUseCommand(2, "");
    }

    // --- Drawing ---

    @Override
    public void drawScreen(int mouseX, int mouseY, float partialTicks) {
        drawDefaultBackground();
        super.drawScreen(mouseX, mouseY, partialTicks);
    }

    @Override
    protected void drawGuiContainerBackgroundLayer(float partialTicks, int mouseX, int mouseY) {
        GlStateManager.color(1F, 1F, 1F, 1F);
        pads.clear();
        TileEntityPlayoutWorkstation tile = container.blockEntity;
        int x = guiLeft;
        int y = guiTop;
        drawRect(x - 2, y - 2, x + W + 2, y + H + 2, 0xFF111111);
        drawRect(x, y, x + W, y + H, BG);
        RadioStation station = tile == null ? null : tile.station();
        if (station == null) {
            return;
        }
        long now = mc.world.getTotalWorldTime();
        RadioCatalog catalog = RadioCatalog.get();
        StationProgram program = station.getProgram();

        // Title bar.
        drawRect(x, y, x + W, y + 11, TITLE_BAR);
        String title = station.getCallSign().toLowerCase(java.util.Locale.ROOT) + "-fm-airdeck | Encore AirDeck 1.1 | "
                + StationProgram.formatFrequency(station.getFrequency()) + " FM";
        fontRenderer.drawString(title, x + 4, y + 2, 0xFFFFFF);
        boolean heard = RadioAudioEngine.isPlaying(program.stationId);
        String audio = heard ? "♫ monitor" : "";
        fontRenderer.drawString(audio, x + W - 4 - fontRenderer.getStringWidth(audio), y + 2, 0xBFE8C8);

        // On air.
        drawRect(x + 3, y + 14, x + W - 3, y + 58, PANEL);
        if (program.isOnAir()) {
            long elapsedMs = Math.max(0L, (now - station.getAirStart()) * 50L);
            long end = station.getAirEnd();
            String heading = program.isLive() ? RadioAudioEngine.streamTitle(program.stationId) : "";
            fontRenderer.drawString(trim(program.title(), 150), x + 8, y + 18, TEXT);
            String state = station.getFadeTick() >= 0 ? "Fading..." : program.isLive() ? "Live stream" + (end < 0 ? " (until stopped)" : "") : "On air";
            fontRenderer.drawString(state, x + 8, y + 29, station.getFadeTick() >= 0 ? RED : program.isLive() ? STREAM : GREEN);
            if (!heading.isEmpty()) {
                fontRenderer.drawString(trim(heading, 192), x + 8, y + 47, TEXT_DIM);
            }
            if (end > station.getAirStart()) {
                long lengthMs = (end - station.getAirStart()) * 50L;
                long remaining = Math.max(0L, lengthMs - elapsedMs);
                bigClock(clock(remaining), x, y, GREEN);
                int barX = x + 8;
                int barW = 192;
                int done = (int) (barW * Math.min(1D, elapsedMs / (double) Math.max(1L, lengthMs)));
                drawRect(barX, y + 41, barX + done, y + 45, 0xFF3FA65A);
                drawRect(barX + done, y + 41, barX + barW, y + 45, 0xFFD9534F);
                if (heading.isEmpty()) {
                    fontRenderer.drawString(clock(elapsedMs) + " / " + clock(lengthMs), barX, y + 47, TEXT_DIM);
                }
            } else {
                // A stream taken live counts up instead.
                bigClock(clock(elapsedMs), x, y, STREAM);
            }
        } else {
            fontRenderer.drawString("Off air", x + 8, y + 18, TEXT_DIM);
            fontRenderer.drawString("Press Go to start the log", x + 8, y + 29, TEXT_DIM);
        }
        pad(x + 206, y + 17, 28, 26, station.isAuto() ? PURPLE : PURPLE_OFF, "Auto", 0xFFFFFF, () -> send(Action.TOGGLE_AUTO));
        pad(x + 236, y + 17, 28, 26, 0xFF3B3B5C, "", 0xFFFFFF, () -> send(Action.FADE_STOP));
        pad(x + 266, y + 17, 28, 26, station.isStopAfter() ? SALMON_ON : SALMON, "", 0xFFFFFF, () -> send(Action.TOGGLE_STOP_AFTER));
        centred("Fade", x + 250, y + 21, 0xFFFFFF);
        centred("Stop", x + 250, y + 32, 0xFFFFFF);
        centred("Stop", x + 280, y + 21, 0xFFFFFF);
        centred("After", x + 280, y + 32, 0xFFFFFF);

        // Next.
        drawRect(x + 3, y + 61, x + W - 3, y + 92, PANEL);
        RadioStation.LogItem next = station.getCuedItem();
        fontRenderer.drawString("Next", x + 8, y + 64, TEXT_DIM);
        fontRenderer.drawString(next == null ? "(log is empty)" : trim(next.title(), 190), x + 8, y + 75, next != null && next.isLive() ? STREAM : TEXT);
        if (next != null) {
            fontRenderer.drawString(clock(next.durationTicks() * 50L), x + 200, y + 75, TEXT_DIM);
        }
        pad(x + 240, y + 64, 54, 25, GREEN, "Go", 0xFFFFFF, () -> send(Action.GO));

        // Tabs.
        tab(x + 3, y + 95, "Log", Tab.LOG);
        tab(x + 63, y + 95, "Hot Buttons", Tab.HOT);
        tab(x + 123, y + 95, "Library", Tab.LIBRARY);
        tab(x + 183, y + 95, "Live Events", Tab.LIVE);

        drawRect(x + 3, y + LIST_TOP - 1, x + W - 3, y + LIST_TOP + LIST_ROWS * ROW + 1, 0xFFFFFFF0);
        switch (tab) {
            case LOG:
                drawLog(station, x, y, now);
                break;
            case HOT:
                drawHot(station, x, y, catalog);
                break;
            case LIVE:
                drawLive(tile, station, x, y);
                break;
            case LIBRARY:
            default:
                drawLibrary(x, y, catalog);
                break;
        }

        // Footer: call sign, frequency, clock.
        drawRect(x, y + H - 16, x + W, y + H, TITLE_BAR);
        fontRenderer.drawString("Call", x + 4, y + H - 13, 0xBFD6DD);
        drawRect(x + 28, y + H - 15, x + 80, y + H - 2, 0xFF1C3F49);
        callSign.drawTextBox();
        pad(x + 86, y + H - 15, 12, 13, PAD, "-", TEXT, () -> send(Action.SET_FREQUENCY, station.getFrequency() - 2));
        String freq = StationProgram.formatFrequency(station.getFrequency()) + " FM";
        fontRenderer.drawString(freq, x + 102, y + H - 12, 0xFFFFFF);
        pad(x + 148, y + H - 15, 12, 13, PAD, "+", TEXT, () -> send(Action.SET_FREQUENCY, station.getFrequency() + 2));
        String time = worldClock(mc.world.getWorldTime());
        fontRenderer.drawString(time, x + W - 6 - fontRenderer.getStringWidth(time), y + H - 12, 0xFFFFFF);
    }

    private void bigClock(String text, int x, int y, int colour) {
        GlStateManager.pushMatrix();
        GlStateManager.translate(x + 200 - fontRenderer.getStringWidth(text) * 2, y + 16, 0);
        GlStateManager.scale(2F, 2F, 1F);
        fontRenderer.drawString(text, 0, 0, colour);
        GlStateManager.popMatrix();
    }

    private void drawLog(RadioStation station, int x, int y, long now) {
        List<RadioStation.LogItem> log = station.getLog();
        // Estimated start of each row: the on-air item's own start, then one after another.
        long[] starts = new long[log.size()];
        boolean[] scheduled = new boolean[log.size()];
        int onAir = station.getOnAirLogIndex();
        long t = now;
        long end = station.getAirEnd();
        if (end >= 0) {
            t = end;
        }
        int first = onAir >= 0 ? onAir : Math.max(0, station.getCue());
        if (onAir >= 0) {
            starts[onAir] = station.getAirStart();
        }
        boolean open = station.getProgram().isOnAir() && end < 0;
        for (int i = 0; i < log.size() && !open; i++) {
            int index = (first + (onAir >= 0 ? 1 : 0) + i) % Math.max(1, log.size());
            if (index == onAir) {
                break;
            }
            starts[index] = t;
            scheduled[index] = true;
            t += log.get(index).durationTicks();
        }
        clampScroll(log.size(), LIST_ROWS);
        for (int row = 0; row < LIST_ROWS; row++) {
            int index = scroll + row;
            if (index >= log.size()) {
                break;
            }
            int ry = y + LIST_TOP + row * ROW;
            int colour = index == onAir ? ROW_ON_AIR : index == station.getCue() ? ROW_CUED : index == selected ? ROW_SELECTED : 0;
            if (colour != 0) {
                drawRect(x + 4, ry, x + W - 4, ry + ROW, colour);
            }
            RadioStation.LogItem item = log.get(index);
            // When the row starts, counted down in real time.
            String when = index == onAir ? "ON AIR" : scheduled[index] ? "+" + clock(Math.max(0L, starts[index] - now) * 50L) : "";
            fontRenderer.drawString(when, x + 7, ry + 1, index == onAir ? RED : TEXT_DIM);
            int textColour = index == onAir ? TEXT : item.isLive() ? STREAM : 0xFF2B4F2B;
            fontRenderer.drawString(trim((item.isLive() ? "[Live] " : "") + item.title(), 170), x + 56, ry + 1, textColour);
            String length = clock(item.durationTicks() * 50L);
            fontRenderer.drawString(length, x + 250 - fontRenderer.getStringWidth(length), ry + 1, TEXT_DIM);
            final int clicked = index;
            pads.add(new Pad(4, LIST_TOP + row * ROW, W - 8, ROW, () -> selected = clicked));
        }
        scrollBar(x, y, log.size(), LIST_ROWS);
        int by = y + LIST_TOP + LIST_ROWS * ROW + 3;
        pad(x + 4, by, 38, 12, PAD, "Cue", TEXT, () -> {
            if (selected >= 0) {
                send(Action.LOG_CUE, selected);
            }
        });
        pad(x + 44, by, 30, 12, PAD, "Up", TEXT, () -> {
            if (selected > 0) {
                send(Action.LOG_UP, selected);
                selected--;
            }
        });
        pad(x + 76, by, 34, 12, PAD, "Down", TEXT, () -> {
            if (selected >= 0 && selected < log.size() - 1) {
                send(Action.LOG_DOWN, selected);
                selected++;
            }
        });
        pad(x + 112, by, 46, 12, PAD, "Remove", TEXT, () -> {
            if (selected >= 0) {
                send(Action.LOG_REMOVE, selected);
                selected = -1;
            }
        });
        pad(x + 182, by, 34, 12, PAD, "Fill", TEXT, () -> send(Action.LOG_FILL));
        pad(x + 218, by, 42, 12, PAD, "Shuffle", TEXT, () -> send(Action.LOG_SHUFFLE));
        pad(x + 262, by, 34, 12, SALMON, "Clear", 0xFFFFFF, () -> send(Action.LOG_CLEAR));
    }

    private void drawHot(RadioStation station, int x, int y, RadioCatalog catalog) {
        int w = (W - 8 - 3 * 4) / 4;
        for (int slot = 0; slot < RadioStation.HOT_BUTTONS; slot++) {
            int col = slot % 4;
            int row = slot / 4;
            int px = x + 4 + col * (w + 4);
            int py = y + LIST_TOP + 1 + row * 34;
            RadioCatalog.Track track = catalog.get(station.getHot(slot));
            boolean live = track != null && station.getAirTrack() == track.index && station.getOnAirLogIndex() < 0;
            final int s = slot;
            pad(px, py, w, 32, live ? ROW_ON_AIR : track == null ? TAB_OFF : 0xFF5E8FB8, "", TEXT, () -> send(Action.FIRE_HOT, s));
            fontRenderer.drawString("Hot " + (slot + 1), px + 3, py + 3, track == null ? TEXT_DIM : 0xFFFFFF);
            if (track != null) {
                fontRenderer.drawString(trim(track.title, w - 6), px + 3, py + 12, live ? TEXT : 0xFFFFFF);
                fontRenderer.drawString(clock(track.durationMs), px + 3, py + 22, live ? TEXT : 0xFFDDE8F2);
            }
        }
        fontRenderer.drawString("Assign hot buttons from the Library tab.", x + 6, y + LIST_TOP + LIST_ROWS * ROW + 5, TEXT_DIM);
    }

    private void drawLibrary(int x, int y, RadioCatalog catalog) {
        List<RadioCatalog.Track> tracks = catalog.getTracks();
        clampScroll(tracks.size(), LIST_ROWS);
        for (int row = 0; row < LIST_ROWS; row++) {
            int index = scroll + row;
            if (index >= tracks.size()) {
                break;
            }
            int ry = y + LIST_TOP + row * ROW;
            if (index == selected) {
                drawRect(x + 4, ry, x + W - 4, ry + ROW, ROW_SELECTED);
            }
            RadioCatalog.Track track = tracks.get(index);
            fontRenderer.drawString(String.format("%03d", index + 1), x + 7, ry + 1, TEXT_DIM);
            fontRenderer.drawString(trim(track.title, 170), x + 32, ry + 1, TEXT);
            String length = clock(track.durationMs);
            fontRenderer.drawString(length, x + 250 - fontRenderer.getStringWidth(length), ry + 1, TEXT_DIM);
            final int clicked = index;
            pads.add(new Pad(4, LIST_TOP + row * ROW, W - 8, ROW, () -> selected = clicked));
        }
        scrollBar(x, y, tracks.size(), LIST_ROWS);
        int by = y + LIST_TOP + LIST_ROWS * ROW + 3;
        pad(x + 4, by, 70, 12, GREEN, "Add to log", 0xFFFFFF, () -> {
            if (selected >= 0) {
                send(Action.LOG_ADD, selected);
            }
        });
        pad(x + 150, by, 54, 12, PAD, "Hot slot " + (hotSlot + 1), TEXT, () -> hotSlot = (hotSlot + 1) % RadioStation.HOT_BUTTONS);
        pad(x + 206, by, 90, 12, 0xFF5E8FB8, "Set as hot " + (hotSlot + 1), 0xFFFFFF, () -> {
            if (selected >= 0) {
                send(Action.SET_HOT, hotSlot, selected, "");
            }
        });
        fontRenderer.drawString(catalog.getName(), x + 80, by + 2, TEXT_DIM);
    }

    private void drawLive(TileEntityPlayoutWorkstation tile, RadioStation station, int x, int y) {
        List<RadioStation.LiveSource> sources = tile.getLiveSources();
        int presets = tile.getPresetCount();
        boolean editor = mayEditStreams(tile);
        StationProgram program = station.getProgram();
        clampScroll(sources.size(), LIVE_ROWS);
        if (sources.isEmpty()) {
            fontRenderer.drawString(editor ? "No streams yet: add one by its address below."
                    : "No streams: the server lists them in its config (radio.liveStreams).", x + 7, y + LIST_TOP + 2, TEXT_DIM);
        }
        for (int row = 0; row < LIVE_ROWS; row++) {
            int index = scroll + row;
            if (index >= sources.size()) {
                break;
            }
            int ry = y + LIST_TOP + row * ROW;
            RadioStation.LiveSource source = sources.get(index);
            boolean onAir = program.isLive() && program.liveUrl.equals(source.url);
            int colour = onAir ? ROW_ON_AIR : index == selected ? ROW_SELECTED : 0;
            if (colour != 0) {
                drawRect(x + 4, ry, x + W - 4, ry + ROW, colour);
            }
            fontRenderer.drawString(onAir ? "ON AIR" : index < presets ? "Server" : "Added", x + 7, ry + 1, onAir ? RED : TEXT_DIM);
            fontRenderer.drawString(trim(source.name, 80), x + 48, ry + 1, STREAM);
            fontRenderer.drawString(trim(source.url, 160), x + 132, ry + 1, TEXT_DIM);
            final int clicked = index;
            pads.add(new Pad(4, LIST_TOP + row * ROW, W - 8, ROW, () -> selected = clicked));
        }
        if (sources.size() > LIVE_ROWS) {
            scrollBarRows(x, y, sources.size(), LIVE_ROWS);
        }
        int by = y + LIST_TOP + LIVE_ROWS * ROW + 3;
        pad(x + 4, by, 64, 12, STREAM, "Take live", 0xFFFFFF, () -> {
            if (selected >= 0 && selected < sources.size()) {
                send(Action.LIVE_TAKE, selected);
            }
        });
        pad(x + 76, by, 12, 12, PAD, "-", TEXT, () -> liveMinutes = Math.max(0, liveMinutes - 1));
        centred(LIVE_MINUTES[liveMinutes] + " min", x + 109, by + 2, TEXT);
        pad(x + 130, by, 12, 12, PAD, "+", TEXT, () -> liveMinutes = Math.min(LIVE_MINUTES.length - 1, liveMinutes + 1));
        pad(x + 146, by, 64, 12, GREEN, "Add to log", 0xFFFFFF, () -> {
            if (selected >= 0 && selected < sources.size()) {
                send(Action.LIVE_LOG, selected, LIVE_MINUTES[liveMinutes], "");
            }
        });
        if (editor) {
            pad(x + 230, by, 66, 12, SALMON, "Remove", 0xFFFFFF, () -> {
                if (selected >= presets && selected < sources.size()) {
                    send(Action.LIVE_REMOVE, selected - presets);
                    selected = -1;
                }
            });
            int fy = y + LIST_TOP + LIVE_ROWS * ROW + 18;
            fontRenderer.drawString("Name", x + 6, fy + 2, TEXT_DIM);
            fontRenderer.drawString("URL", x + 114, fy + 2, TEXT_DIM);
            streamName.x = x + 36;
            streamName.y = fy;
            streamUrl.x = x + 140;
            streamUrl.y = fy;
            streamName.drawTextBox();
            streamUrl.drawTextBox();
            pad(x + 256, fy, 40, 12, GREEN, "Add", 0xFFFFFF, this::addStream);
        } else {
            fontRenderer.drawString("Stream addresses are set by operators.", x + 6, y + LIST_TOP + LIVE_ROWS * ROW + 20, TEXT_DIM);
        }
    }

    private void addStream() {
        String url = streamUrl.getText().trim();
        if (url.isEmpty()) {
            return;
        }
        send(Action.LIVE_ADD, 0, 0, streamName.getText().trim().replace("|", "/") + "|" + url);
        streamName.setText("");
        streamUrl.setText("");
    }

    private void tab(int x, int y, String label, Tab which) {
        pad(x, y, 58, 11, tab == which ? TAB_ON : TAB_OFF, label, tab == which ? 0xFFFFFF : TEXT, () -> {
            tab = which;
            scroll = 0;
            selected = -1;
        });
    }

    private void scrollBar(int x, int y, int size, int rows) {
        if (size <= rows) {
            return;
        }
        scrollBarRows(x, y, size, rows);
    }

    private void scrollBarRows(int x, int y, int size, int rows) {
        int top = y + LIST_TOP;
        int height = rows * ROW;
        int thumb = Math.max(6, height * rows / size);
        int offset = (height - thumb) * scroll / Math.max(1, size - rows);
        drawRect(x + W - 7, top, x + W - 4, top + height, 0xFFD6D2B0);
        drawRect(x + W - 7, top + offset, x + W - 4, top + offset + thumb, 0xFF7D7860);
    }

    private void clampScroll(int size, int rows) {
        scroll = Math.max(0, Math.min(scroll, size - rows));
    }

    private void pad(int x, int y, int w, int h, int colour, String label, int textColour, Runnable action) {
        drawRect(x, y, x + w, y + h, darker(colour));
        drawRect(x + 1, y + 1, x + w - 1, y + h - 1, colour);
        if (!label.isEmpty()) {
            int tw = fontRenderer.getStringWidth(label);
            fontRenderer.drawString(label, x + (w - tw) / 2, y + (h - 8) / 2, textColour);
        }
        pads.add(new Pad(x - guiLeft, y - guiTop, w, h, action));
    }

    private void centred(String text, int cx, int y, int colour) {
        fontRenderer.drawString(text, cx - fontRenderer.getStringWidth(text) / 2, y, colour);
    }

    private static int darker(int colour) {
        int r = Math.max(0, ((colour >> 16) & 0xFF) - 40);
        int g = Math.max(0, ((colour >> 8) & 0xFF) - 40);
        int b = Math.max(0, (colour & 0xFF) - 40);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private String trim(String text, int width) {
        return fontRenderer.getStringWidth(text) <= width ? text : fontRenderer.trimStringToWidth(text, width - 6) + "...";
    }

    /** m:ss, or h:mm:ss past an hour. */
    static String clock(long ms) {
        long s = ms / 1000L;
        if (s >= 3600L) {
            return String.format("%d:%02d:%02d", s / 3600L, (s / 60L) % 60L, s % 60L);
        }
        return String.format("%d:%02d", s / 60L, s % 60L);
    }

    /** The time of day a world time stands for, as a station clock shows it: 12:01:30 PM. */
    static String worldClock(long worldTime) {
        long day = Math.floorMod(worldTime, 24000L);
        // Tick 0 is 6:00 in the morning; a tick is 3.6 game seconds.
        long seconds = (day * 36L / 10L + 6L * 3600L) % (24L * 3600L);
        long hours = seconds / 3600L;
        long minutes = (seconds / 60L) % 60L;
        long secs = seconds % 60L;
        long h12 = hours % 12L == 0 ? 12L : hours % 12L;
        return String.format("%d:%02d:%02d %s", h12, minutes, secs, hours < 12 ? "AM" : "PM");
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
    }

    // --- Input ---

    private boolean streamFieldsActive() {
        TileEntityPlayoutWorkstation tile = container.blockEntity;
        return tab == Tab.LIVE && tile != null && mayEditStreams(tile);
    }

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        callSign.mouseClicked(mouseX, mouseY, mouseButton);
        if (!callSign.isFocused()) {
            sendCallSign();
        }
        if (streamFieldsActive()) {
            streamName.mouseClicked(mouseX, mouseY, mouseButton);
            streamUrl.mouseClicked(mouseX, mouseY, mouseButton);
        } else {
            streamName.setFocused(false);
            streamUrl.setFocused(false);
        }
        if (mouseButton == 0) {
            int mx = mouseX - guiLeft;
            int my = mouseY - guiTop;
            // Last drawn is on top, so search backwards.
            for (int i = pads.size() - 1; i >= 0; i--) {
                Pad pad = pads.get(i);
                if (pad.contains(mx, my)) {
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
            scroll += wheel > 0 ? -1 : 1;
            if (scroll < 0) {
                scroll = 0;
            }
        }
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        if (callSign.isFocused()) {
            if (keyCode == Keyboard.KEY_RETURN) {
                sendCallSign();
                callSign.setFocused(false);
                return;
            }
            if (keyCode != Keyboard.KEY_ESCAPE) {
                callSign.textboxKeyTyped(typedChar, keyCode);
                return;
            }
        }
        for (GuiTextField field : new GuiTextField[]{streamName, streamUrl}) {
            if (field.isFocused()) {
                if (keyCode == Keyboard.KEY_RETURN) {
                    addStream();
                    field.setFocused(false);
                    return;
                }
                if (keyCode == Keyboard.KEY_TAB) {
                    streamName.setFocused(field == streamUrl);
                    streamUrl.setFocused(field == streamName);
                    return;
                }
                if (keyCode != Keyboard.KEY_ESCAPE) {
                    field.textboxKeyTyped(typedChar, keyCode);
                    return;
                }
            }
        }
        if (keyCode == Keyboard.KEY_SPACE) {
            // Space is Go, as on a playout desk.
            send(Action.GO);
            return;
        }
        super.keyTyped(typedChar, keyCode);
    }

    @Override
    public boolean doesGuiPauseGame() {
        return false;
    }

    /** For the in-world monitor: the same clock text the screen shows. */
    public static String countdownFor(RadioStation station, long now) {
        long end = station.getAirEnd();
        if (!station.getProgram().isOnAir()) {
            return "--:--";
        }
        if (end < 0) {
            return clock(Math.max(0L, (now - station.getAirStart()) * 50L));
        }
        return clock(Math.max(0L, (end - now) * 50L));
    }
}
