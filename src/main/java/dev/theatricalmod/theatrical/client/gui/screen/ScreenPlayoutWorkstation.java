/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.gui.screen;

import dev.theatricalmod.theatrical.client.gui.container.ContainerRadio;
import dev.theatricalmod.theatrical.client.radio.ClipLoader;
import dev.theatricalmod.theatrical.client.radio.RadioAudioEngine;
import dev.theatricalmod.theatrical.client.radio.SpeechBridge;
import dev.theatricalmod.theatrical.client.radio.StationLogos;
import dev.theatricalmod.theatrical.client.radio.StudioMicrophone;
import dev.theatricalmod.theatrical.network.StationActionPacket;
import dev.theatricalmod.theatrical.network.StationActionPacket.Action;
import dev.theatricalmod.theatrical.network.StationLogoPacket;
import dev.theatricalmod.theatrical.network.TheatricalNetworkHandler;
import dev.theatricalmod.theatrical.radio.AdBreak;
import dev.theatricalmod.theatrical.radio.Cart;
import dev.theatricalmod.theatrical.radio.HourTime;
import dev.theatricalmod.theatrical.radio.LiveStreams;
import dev.theatricalmod.theatrical.radio.RadioCatalog;
import dev.theatricalmod.theatrical.radio.RadioStation;
import dev.theatricalmod.theatrical.radio.StationProgram;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityPlayoutWorkstation;
import net.minecraft.client.gui.GuiTextField;
import net.minecraft.client.gui.inventory.GuiContainer;
import net.minecraft.client.renderer.GlStateManager;
import net.minecraft.client.renderer.OpenGlHelper;
import org.lwjgl.input.Keyboard;
import org.lwjgl.input.Mouse;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * The playout workstation's screen: "Encore AirDeck", an operator's view of a radio station in the
 * layout broadcast playout software uses. Across the top, what is on air, a big countdown to its
 * end and the bar of its progress, with Auto, Fade/Stop and Stop After. Below, the next item and
 * Go. Then three tabs: Live (the show log), Hot Buttons, and Special Events (the studio's microphone
 * and internet streams).
 *
 * The bar along the bottom has the station's logo, name, the temperature outside and its clock, and
 * two buttons that open the pages behind the show: Menu (AutoSweep and the station's own settings)
 * and Catalog (the library, spots and breaks the log is built from).
 *
 * Every control is a coloured pad drawn here rather than a vanilla button, to read like a
 * broadcast console's touchscreen. Every change goes to the server as a {@link StationActionPacket};
 * the screen redraws from the tile, which the server syncs back.
 */
public class ScreenPlayoutWorkstation extends GuiContainer {

    private static final int W = 316;
    private static final int H = 236;
    private static final int ROW = 10;
    private static final int TABS_Y = 84;
    private static final int LIST_TOP = 100;
    private static final int LIST_ROWS = 7;
    /** Two rows of controls under a full list, and a line of text under those. */
    private static final int ROW1 = LIST_TOP + LIST_ROWS * ROW + 3;
    private static final int ROW2 = ROW1 + 14;
    private static final int STATUS = ROW2 + 15;
    private static final int FOOTER = 24;
    /** Special Events: the streams, under the microphone. */
    private static final int LIVE_TOP = LIST_TOP + 30;
    private static final int LIVE_ROWS = 4;
    /** Breaks: the list of breaks, left of the chosen break's items. */
    private static final int BREAK_LIST_W = 104;
    private static final int ID_ROWS = 3;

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
    /** Drawn round the chosen log row, so it shows on the rows on air and cued too. */
    private static final int SELECTED_EDGE = 0xFF1F4E79;
    private static final int TAB_ON = 0xFF3D7DA3;
    private static final int TAB_OFF = 0xFFC9C4A0;
    private static final int PAD = 0xFFD8D3A8;
    private static final int STREAM = 0xFF7A4FA3;
    private static final int SPOT = 0xFF9A5B13;

    private enum Page {
        LIVE, HOT, EVENTS, SWEEP, STATION, LIBRARY, SPOTS, BREAKS;

        boolean isMenu() {
            return this == SWEEP || this == STATION;
        }

        boolean isCatalog() {
            return ordinal() >= LIBRARY.ordinal();
        }
    }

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
    private Page page = Page.LIVE;
    /** The tab, menu page and catalog page last shown, to go back to. */
    private Page lastTab = Page.LIVE;
    private Page lastMenu = Page.SWEEP;
    private Page lastCatalog = Page.LIBRARY;
    /**
     * How far each page is scrolled and the row chosen on it, or -1. On the Live page that is also
     * the row new ones go after.
     */
    private final int[] scrolls = new int[Page.values().length];
    private final int[] picks = new int[Page.values().length];
    /** Until then the chosen log row may be one the server has yet to add. */
    private long newRowUntil;
    private boolean scrolledToAir;
    private int hotSlot = 0;
    private GuiTextField callSign;
    private GuiTextField logoSource;
    private GuiTextField rowLength;
    private GuiTextField liveLength;
    private GuiTextField streamName;
    private GuiTextField streamUrl;
    private GuiTextField breakName;
    private GuiTextField breakTimes;
    private GuiTextField idText;
    /** The row and length {@link #rowLength} was last filled in from. */
    private String rowLengthOf = "";
    /** The break the Breaks page shows and the Library and Spots pages add to, by id; 0 for none. */
    private int breakId;
    private int breakScroll;
    /** The spoken ID whose words are in {@link #idText}, or 0 while writing a new one. */
    private int editingId;
    private String idVoice = "";
    /** What became of the last address added, shown on the Spots page. */
    private String spotStatus = "";
    private boolean addingSpot;
    private String logoStatus = "";

    public ScreenPlayoutWorkstation(ContainerRadio<TileEntityPlayoutWorkstation> container) {
        super(container);
        this.container = container;
        this.xSize = W;
        this.ySize = H;
        Arrays.fill(picks, -1);
    }

    @Override
    public void initGui() {
        super.initGui();
        Keyboard.enableRepeatEvents(true);
        TileEntityPlayoutWorkstation tile = container.blockEntity;
        callSign = field(0, 70, LIST_TOP + 5, 60, RadioStation.MAX_CALL_SIGN);
        callSign.setText(tile == null ? "" : tile.getCallSign());
        rowLength = field(6, 100, ROW2, 44, 8);
        rowLengthOf = "";
        String length = liveLength == null ? "10:00" : liveLength.getText();
        liveLength = field(7, 108, ROW1, 44, 8);
        liveLength.setText(length);
        streamName = field(1, 36, ROW2, 74, LiveStreams.MAX_NAME);
        streamUrl = field(2, 140, ROW2, 126, LiveStreams.MAX_URL);
        breakName = field(3, 32, ROW2, 72, AdBreak.MAX_NAME);
        breakTimes = field(4, 146, ROW2, 98, 30);
        idText = field(5, 5, LIST_TOP + ID_ROWS * ROW + 33, W - 10, Cart.MAX_TEXT);
        logoSource = field(8, 70, LIST_TOP + 56, 136, LiveStreams.MAX_URL);
        showBreakFields();
    }

    private GuiTextField field(int id, int x, int y, int w, int max) {
        GuiTextField field = new GuiTextField(id, fontRenderer, guiLeft + x, guiTop + y, w, 11);
        field.setMaxStringLength(max);
        return field;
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
        if (tile != null && page == Page.STATION && !callSign.getText().trim().isEmpty()
                && !callSign.getText().trim().equalsIgnoreCase(tile.getCallSign())) {
            send(Action.SET_CALL_SIGN, 0, 0, callSign.getText());
        }
    }

    private List<GuiTextField> pageFields() {
        TileEntityPlayoutWorkstation tile = container.blockEntity;
        boolean editor = tile != null && mayEditStreams(tile);
        switch (page) {
            case LIVE: {
                RadioStation.LogItem item = tile == null || tile.station() == null ? null : pickedRow(tile.station());
                return item == null || item.kind == RadioStation.LogItem.Kind.SWEEP ? Collections.emptyList()
                        : Collections.singletonList(rowLength);
            }
            case EVENTS:
                return editor ? Arrays.asList(liveLength, streamName, streamUrl) : Collections.singletonList(liveLength);
            case SPOTS:
                return editor && spotStatus.isEmpty() ? Arrays.asList(streamName, streamUrl) : Collections.emptyList();
            case BREAKS:
                return breakId == 0 ? Collections.emptyList() : Arrays.asList(breakName, breakTimes);
            case SWEEP:
                return Collections.singletonList(idText);
            case STATION:
                return editor ? Arrays.asList(callSign, logoSource) : Collections.singletonList(callSign);
            default:
                return Collections.emptyList();
        }
    }

    /** What Enter does in one of a page's fields. */
    private void submit(GuiTextField field) {
        if (field == rowLength) {
            setRowLength();
        } else if (field == streamName || field == streamUrl) {
            if (page == Page.SPOTS) {
                addSpot();
            } else {
                addStream();
            }
        } else if (field == breakName || field == breakTimes) {
            saveBreak();
        } else if (field == idText) {
            speakId();
        } else if (field == callSign) {
            sendCallSign();
        } else if (field == logoSource) {
            setLogo();
        }
    }

    private int picked() {
        return picks[page.ordinal()];
    }

    private void pick(int row) {
        picks[page.ordinal()] = row;
    }

    private int scroll() {
        return scrolls[page.ordinal()];
    }

    /** The log row new rows go after; -1 adds at the end. */
    private int logRow() {
        return picks[Page.LIVE.ordinal()];
    }

    private RadioStation.LogItem pickedRow(RadioStation station) {
        int row = logRow();
        return row >= 0 && row < station.getLog().size() ? station.getLog().get(row) : null;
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
        for (Cart cart : station.getCarts()) {
            if (cart.needsMeasuring(station.getCallSign(), station.getFrequency())) {
                int hash = cart.speechHash(station.getCallSign(), station.getFrequency());
                ClipLoader.measureSpeech(cart, station.getCallSign(), station.getFrequency(),
                        ms -> send(Action.SPEECH_LENGTH, cart.id, (int) ms, String.valueOf(hash)));
            }
        }
        long now = mc.world.getTotalWorldTime();
        StationProgram program = station.getProgram();

        // Title bar.
        drawRect(x, y, x + W, y + 11, TITLE_BAR);
        String title = station.getCallSign().toLowerCase(java.util.Locale.ROOT) + "-fm-airdeck | Encore AirDeck 2.0 | "
                + StationProgram.formatFrequency(station.getFrequency()) + " FM";
        fontRenderer.drawString(title, x + 4, y + 2, 0xFFFFFF);
        boolean heard = RadioAudioEngine.isPlaying(program.stationId);
        String audio = heard ? "♫ monitor" : "";
        fontRenderer.drawString(audio, x + W - 4 - fontRenderer.getStringWidth(audio), y + 2, 0xBFE8C8);

        // On air.
        drawRect(x + 3, y + 14, x + W - 3, y + 58, PANEL);
        String mic = program.isMicOpen() ? "Mic: " + program.mic : "";
        if (program.hasProgramme()) {
            long elapsedMs = Math.max(0L, (now - station.getAirStart()) * 50L);
            long end = station.getAirEnd();
            String heading = !mic.isEmpty() ? mic : program.isLive() ? RadioAudioEngine.streamTitle(program.stationId) : "";
            fontRenderer.drawString(trim(program.title(), 150), x + 8, y + 18, TEXT);
            boolean fading = station.isFading(now);
            String state = fading ? "Fading..." : program.isLive() ? "Live stream" + (end < 0 ? " (until stopped)" : "")
                    : station.getAirEvent().isEmpty() ? "On air" : station.getAirEvent();
            fontRenderer.drawString(trim(state, 150), x + 8, y + 29, fading ? RED : program.isLive() ? STREAM : GREEN);
            if (!heading.isEmpty()) {
                fontRenderer.drawString(trim(heading, 200), x + 8, y + 47, mic.isEmpty() ? TEXT_DIM : RED);
            }
            if (end > station.getAirStart()) {
                long lengthMs = (end - station.getAirStart()) * 50L;
                long remaining = Math.max(0L, lengthMs - elapsedMs);
                bigClock(clock(remaining), x, y, GREEN);
                int barX = x + 8;
                int barW = 206;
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
        } else if (!mic.isEmpty()) {
            fontRenderer.drawString("Microphone on air", x + 8, y + 18, TEXT);
            fontRenderer.drawString(mic, x + 8, y + 29, RED);
            fontRenderer.drawString("Go starts the log under it.", x + 8, y + 47, TEXT_DIM);
        } else {
            fontRenderer.drawString("Off air", x + 8, y + 18, TEXT_DIM);
            fontRenderer.drawString("Press Go to start the log", x + 8, y + 29, TEXT_DIM);
        }
        pad(x + 219, y + 17, 29, 26, station.isAuto() ? PURPLE : PURPLE_OFF, "Auto", 0xFFFFFF, () -> send(Action.TOGGLE_AUTO));
        pad(x + 250, y + 17, 29, 26, 0xFF3B3B5C, "", 0xFFFFFF, () -> send(Action.FADE_STOP));
        pad(x + 281, y + 17, 29, 26, station.isStopAfter() ? SALMON_ON : SALMON, "", 0xFFFFFF, () -> send(Action.TOGGLE_STOP_AFTER));
        centred("Fade", x + 265, y + 21, 0xFFFFFF);
        centred("Stop", x + 265, y + 32, 0xFFFFFF);
        centred("Stop", x + 296, y + 21, 0xFFFFFF);
        centred("After", x + 296, y + 32, 0xFFFFFF);

        // Next.
        drawRect(x + 3, y + 60, x + W - 3, y + 81, PANEL);
        RadioStation.LogItem next = station.getCuedItem();
        fontRenderer.drawString("Next", x + 8, y + 67, TEXT_DIM);
        fontRenderer.drawString(next == null ? "(log is empty)" : trim(station.itemTitle(next), 166), x + 36, y + 67, next == null ? TEXT : itemColour(next));
        if (next != null && next.kind != RadioStation.LogItem.Kind.MUSIC) {
            String length = clock(station.itemTicks(next) * 50L);
            fontRenderer.drawString(length, x + 242 - fontRenderer.getStringWidth(length), y + 67, TEXT_DIM);
        }
        pad(x + 250, y + 62, 60, 17, GREEN, "Go", 0xFFFFFF, () -> send(Action.GO));

        // Tabs, and at the right the pages of the Menu or the Catalog while one of them is open.
        int tx = tab(x + 3, 44, "Live", Page.LIVE);
        tx = tab(tx, 66, "Hot Buttons", Page.HOT);
        tab(tx, 84, "Special Events", Page.EVENTS);
        if (page.isMenu()) {
            tx = tab(x + W - 3 - 107, 58, "AutoSweep", Page.SWEEP);
            tab(tx, 48, "Station", Page.STATION);
        } else if (page.isCatalog()) {
            tx = tab(x + W - 3 - 114, 42, "Library", Page.LIBRARY);
            tx = tab(tx, 32, "Spots", Page.SPOTS);
            tab(tx, 38, "Breaks", Page.BREAKS);
        }

        drawRect(x + 3, y + LIST_TOP - 1, x + W - 3, y + LIST_TOP + LIST_ROWS * ROW + 1, 0xFFFFFFF0);
        switch (page) {
            case LIVE:
                drawLog(station, x, y, now);
                break;
            case HOT:
                drawHot(station, x, y);
                break;
            case EVENTS:
                drawEvents(tile, station, x, y);
                break;
            case SPOTS:
                drawSpots(tile, station, x, y);
                break;
            case BREAKS:
                drawBreaks(station, x, y);
                break;
            case SWEEP:
                drawSweep(station, x, y, now);
                break;
            case STATION:
                drawStation(tile, station, x, y);
                break;
            case LIBRARY:
            default:
                drawLibrary(station, x, y, RadioCatalog.get());
                break;
        }
        drawFooter(tile, station, x, y + H - FOOTER, now);
    }

    /** Menu, the station, the weather and the time, Catalog. */
    private void drawFooter(TileEntityPlayoutWorkstation tile, RadioStation station, int x, int y, long now) {
        drawRect(x, y, x + W, y + FOOTER, TITLE_BAR);
        pad(x + 3, y + 3, 40, 18, page.isMenu() ? TAB_ON : GREEN, "Menu", 0xFFFFFF, () -> show(page.isMenu() ? lastTab : lastMenu));
        int left = x + 48;
        int logo = StationLogos.draw(station.getLogo(), left, y + 2, 40, 20, false);
        left += logo == 0 ? 0 : logo + 5;
        fontRenderer.drawString(station.getCallSign(), left, y + 3, 0xFFFFFF);
        fontRenderer.drawString(StationProgram.formatFrequency(station.getFrequency()) + " FM", left, y + 13, 0xBFD6DD);
        String time = timeOfDay(station.localTime(now), true);
        int right = x + W - 58 - fontRenderer.getStringWidth(time);
        fontRenderer.drawString(time, right, y + 8, 0xFFFFFF);
        String outside = tile.temperatureText();
        if (!outside.isEmpty()) {
            int w = Math.max(fontRenderer.getStringWidth("Outside"), fontRenderer.getStringWidth(outside));
            centred("Outside", right - 14 - w / 2, y + 3, 0xBFD6DD);
            centred(outside, right - 14 - w / 2, y + 13, 0xFFFFFF);
        }
        pad(x + W - 51, y + 3, 48, 18, page.isCatalog() ? TAB_ON : GREEN, "Catalog", 0xFFFFFF, () -> show(page.isCatalog() ? lastTab : lastCatalog));
    }

    private void bigClock(String text, int x, int y, int colour) {
        GlStateManager.pushMatrix();
        GlStateManager.translate(x + 214 - fontRenderer.getStringWidth(text) * 2, y + 16, 0);
        GlStateManager.scale(2F, 2F, 1F);
        fontRenderer.drawString(text, 0, 0, colour);
        GlStateManager.popMatrix();
    }

    private void drawLog(RadioStation station, int x, int y, long now) {
        List<RadioStation.LogItem> log = station.getLog();
        RadioStation.Schedule schedule = station.schedule(now);
        int onAir = station.getOnAirLogIndex();
        if (!scrolledToAir) {
            // Open on what is happening, not on the top of a long log.
            scrolledToAir = true;
            scrolls[Page.LIVE.ordinal()] = Math.max(0, (onAir >= 0 ? onAir : station.getCue()) - 1);
        }
        if (picked() >= log.size() && now > newRowUntil) {
            pick(log.size() - 1);
        }
        clampScroll(log.size() + (now <= newRowUntil ? 1 : 0), LIST_ROWS);
        if (log.isEmpty()) {
            fontRenderer.drawString("The log is empty. Add to it from the Catalog.", x + 7, y + LIST_TOP + 2, TEXT_DIM);
        }
        for (int row = 0; row < LIST_ROWS; row++) {
            int index = scroll() + row;
            if (index >= log.size()) {
                break;
            }
            int ry = y + LIST_TOP + row * ROW;
            boolean chosen = index == picked();
            int colour = index == onAir ? ROW_ON_AIR : index == station.getCue() ? ROW_CUED : chosen ? ROW_SELECTED : 0;
            if (chosen) {
                drawRect(x + 4, ry, x + W - 8, ry + ROW, SELECTED_EDGE);
            }
            if (colour != 0) {
                int in = chosen ? 1 : 0;
                drawRect(x + 4 + in, ry + in, x + W - 8 - in, ry + ROW - in, colour);
            }
            RadioStation.LogItem item = log.get(index);
            boolean music = item.kind == RadioStation.LogItem.Kind.MUSIC;
            String when = index == onAir ? "ON AIR" : schedule.starts[index] < 0 ? "" : timeOfDay(station.localTime(schedule.starts[index]), false);
            fontRenderer.drawString(when, x + 7, ry + 1, index == onAir ? RED : TEXT_DIM);
            // A row held to a length of its own is marked.
            boolean held = item.seconds > 0 && !music && !item.isLive();
            String length = music && index == onAir ? clock(Math.max(0L, station.getLogResumeTick() - now) * 50L)
                    : (held ? "=" : "") + clock(schedule.ticks[index] * 50L);
            int lengthX = x + W - 12 - fontRenderer.getStringWidth(length);
            fontRenderer.drawString(trim((item.isLive() ? "[Live] " : "") + station.itemTitle(item), lengthX - x - 62), x + 56, ry + 1,
                    index == onAir ? TEXT : itemColour(item));
            fontRenderer.drawString(length, lengthX, ry + 1, held ? TEXT : TEXT_DIM);
            pads.add(new Pad(4, LIST_TOP + row * ROW, W - 12, ROW, () -> pick(index)));
        }
        scrollBar(x, y + LIST_TOP, log.size(), LIST_ROWS);

        int by = y + ROW1;
        int chosen = picked();
        RadioStation.LogItem item = pickedRow(station);
        boolean any = item != null;
        pad(x + 4, by, 28, 12, PAD, "Cue", TEXT, any, () -> send(Action.LOG_CUE, chosen));
        pad(x + 34, by, 22, 12, PAD, "Up", TEXT, chosen > 0, () -> {
            send(Action.LOG_UP, chosen);
            pick(chosen - 1);
        });
        pad(x + 58, by, 32, 12, PAD, "Down", TEXT, any && chosen < log.size() - 1, () -> {
            send(Action.LOG_DOWN, chosen);
            pick(chosen + 1);
        });
        // The row that moves up into its place is chosen next, so a run of rows goes click by click.
        pad(x + 92, by, 46, 12, SALMON, "Remove", 0xFFFFFF, any, () -> {
            send(Action.LOG_REMOVE, chosen);
            pick(Math.min(chosen, log.size() - 2));
        });
        pad(x + 140, by, 50, 12, PAD, "Unselect", TEXT, any, () -> pick(-1));
        pad(x + 204, by, 28, 12, PAD, "Fill", TEXT, () -> send(Action.LOG_FILL));
        pad(x + 234, by, 42, 12, PAD, "Shuffle", TEXT, () -> send(Action.LOG_SHUFFLE));
        pad(x + 278, by, 34, 12, SALMON, "Clear", 0xFFFFFF, () -> send(Action.LOG_CLEAR));

        pad(x + 4, y + ROW2, 48, 12, GREEN, "+ Music", 0xFFFFFF, () -> {
            send(Action.MUSIC_LOG, 0, chosen, "");
            pick(any ? chosen + 1 : log.size());
            // Bring it into view: at the end of a long log it would be added out of sight.
            if (picked() < scroll() || picked() >= scroll() + LIST_ROWS) {
                scrolls[page.ordinal()] = Math.max(0, picked() - LIST_ROWS + 1);
            }
            newRowUntil = now + 40L;
        });
        if (!any) {
            fontRenderer.drawString("Select a row to change its length.", x + 60, y + ROW2 + 2, TEXT_DIM);
        } else if (item.kind == RadioStation.LogItem.Kind.SWEEP) {
            fontRenderer.drawString("Legal ID", x + 56, y + ROW2 + 2, TEXT_DIM);
            pad(x + 100, y + ROW2, 212, 12, PURPLE, trim(item.ref == -1 ? "Next in turn" : station.audioTitle(item.ref), 204), 0xFFFFFF, () -> {
                // Next in turn, then each ID, then round again.
                List<Integer> ids = station.getIds();
                int to = ids.indexOf(item.ref) + 1;
                send(Action.LOG_ID, chosen, to < ids.size() ? ids.get(to) : -1, "");
            });
        } else {
            drawRowLength(item, chosen, x, y + ROW2);
        }

        String where = !any ? "New rows go at the end." : "New rows go after row " + (chosen + 1) + ".";
        fontRenderer.drawString(where, x + 6, y + STATUS, TEXT_DIM);
        String hour = hourText(station, schedule);
        fontRenderer.drawString(hour, x + W - 6 - fontRenderer.getStringWidth(hour), y + STATUS,
                schedule.overMs != RadioStation.Schedule.UNKNOWN && Math.abs(schedule.overMs) < 5000L ? GREEN : TEXT_DIM);
    }

    /** How the log as it stands meets the hour. */
    private static String hourText(RadioStation station, RadioStation.Schedule schedule) {
        if (schedule.overMs == RadioStation.Schedule.UNKNOWN) {
            return station.getProgram().isLive() && station.getAirEnd() < 0 ? "Stream until stopped" : "No Legal ID row in the log";
        }
        // To the nearest second, as the rows' own lengths are shown.
        long seconds = Math.round(schedule.overMs / 1000D);
        return Math.abs(seconds) <= 1L ? "Legal ID row ends on the hour"
                : "Legal ID row ends " + HourTime.format(Math.abs(seconds)) + (seconds > 0 ? " after :00" : " before :00");
    }

    private void drawRowLength(RadioStation.LogItem item, int row, int x, int y) {
        boolean music = item.kind == RadioStation.LogItem.Kind.MUSIC;
        String of = row + "/" + item.kind + "/" + item.ref + "/" + item.seconds;
        if (!of.equals(rowLengthOf)) {
            rowLengthOf = of;
            rowLength.setText(item.seconds <= 0 ? "" : music ? HourTime.formatPast(item.seconds) : HourTime.format(item.seconds));
            rowLength.setCursorPositionEnd();
        }
        fontRenderer.drawString(music ? "Until" : "Length", x + 60, y + 2, TEXT_DIM);
        rowLength.drawTextBox();
        if (rowLength.getText().isEmpty() && !rowLength.isFocused()) {
            fontRenderer.drawString(music ? "52:30" : "2:35", x + 104, y + 2, 0xFF707070);
        }
        pad(x + 148, y, 26, 12, GREEN, "Set", 0xFFFFFF, this::setRowLength);
        if (music) {
            pad(x + 176, y, 74, 12, item.seconds < 0 ? PURPLE : PAD, "The Legal ID", item.seconds < 0 ? 0xFFFFFF : TEXT,
                    () -> send(Action.LOG_LENGTH, row, RadioStation.LogItem.UNTIL_ID, ""));
            fontRenderer.drawString("past hour", x + 256, y + 2, TEXT_DIM);
        } else if (item.isLive()) {
            fontRenderer.drawString("min:sec on air", x + 180, y + 2, TEXT_DIM);
        } else {
            pad(x + 176, y, 60, 12, item.seconds == 0 ? PURPLE : PAD, "All of it", item.seconds == 0 ? 0xFFFFFF : TEXT,
                    () -> send(Action.LOG_LENGTH, row, 0, ""));
            fontRenderer.drawString("then it fades", x + 242, y + 2, TEXT_DIM);
        }
    }

    private void setRowLength() {
        int seconds = HourTime.parse(rowLength.getText());
        if (seconds >= 0 && logRow() >= 0) {
            send(Action.LOG_LENGTH, logRow(), seconds, "");
        }
        rowLength.setFocused(false);
        // Shows what came of it, or puts back what was there.
        rowLengthOf = "";
    }

    private void drawHot(RadioStation station, int x, int y) {
        int w = (W - 8 - 3 * 4) / 4;
        for (int slot = 0; slot < RadioStation.HOT_BUTTONS; slot++) {
            int col = slot % 4;
            int row = slot / 4;
            int px = x + 4 + col * (w + 4);
            int py = y + LIST_TOP + 1 + row * 34;
            int ref = station.getHot(slot);
            boolean set = ref != -1;
            boolean live = set && station.getAirRef() == ref && station.getOnAirLogIndex() < 0;
            final int s = slot;
            pad(px, py, w, 32, live ? ROW_ON_AIR : set ? 0xFF5E8FB8 : TAB_OFF, "", TEXT, () -> send(Action.FIRE_HOT, s));
            fontRenderer.drawString("Hot " + (slot + 1), px + 3, py + 3, set ? 0xFFFFFF : TEXT_DIM);
            if (set) {
                fontRenderer.drawString(trim(station.audioTitle(ref), w - 6), px + 3, py + 12, live ? TEXT : 0xFFFFFF);
                fontRenderer.drawString(clock(station.audioMs(ref)), px + 3, py + 22, live ? TEXT : 0xFFDDE8F2);
            }
        }
        fontRenderer.drawString("Set what each one plays from the Catalog.", x + 6, y + ROW1 + 2, TEXT_DIM);
    }

    private void drawLibrary(RadioStation station, int x, int y, RadioCatalog catalog) {
        List<RadioCatalog.Track> tracks = catalog.getTracks();
        clampScroll(tracks.size(), LIST_ROWS);
        for (int row = 0; row < LIST_ROWS; row++) {
            int index = scroll() + row;
            if (index >= tracks.size()) {
                break;
            }
            int ry = y + LIST_TOP + row * ROW;
            if (index == picked()) {
                drawRect(x + 4, ry, x + W - 8, ry + ROW, ROW_SELECTED);
            }
            RadioCatalog.Track track = tracks.get(index);
            fontRenderer.drawString(String.format("%03d", index + 1), x + 7, ry + 1, TEXT_DIM);
            fontRenderer.drawString(trim(track.title, 220), x + 32, ry + 1, TEXT);
            String length = clock(track.durationMs);
            fontRenderer.drawString(length, x + W - 12 - fontRenderer.getStringWidth(length), ry + 1, TEXT_DIM);
            pads.add(new Pad(4, LIST_TOP + row * ROW, W - 12, ROW, () -> pick(index)));
        }
        scrollBar(x, y + LIST_TOP, tracks.size(), LIST_ROWS);
        int by = y + ROW1;
        int ref = picked() < tracks.size() ? picked() : -1;
        pad(x + 4, by, 66, 12, GREEN, "Add to log", 0xFFFFFF, ref != -1, () -> addToLog(ref));
        audioPads(station, x, by, ref);
        fontRenderer.drawString(catalog.getName() + ". " + afterText(), x + 6, y + STATUS, TEXT_DIM);
    }

    /** Where Add to log will put a row. */
    private String afterText() {
        return logRow() < 0 ? "Rows are added at the end of the log." : "Rows are added after row " + (logRow() + 1) + ".";
    }

    /** Where the Library and Spots pages can put the chosen audio, besides the log. */
    private void audioPads(RadioStation station, int x, int by, int ref) {
        boolean any = ref != -1;
        pad(x + 162, by, 54, 12, PAD, "Hot slot " + (hotSlot + 1), TEXT, () -> hotSlot = (hotSlot + 1) % RadioStation.HOT_BUTTONS);
        pad(x + 218, by, 94, 12, 0xFF5E8FB8, "Set as hot " + (hotSlot + 1), 0xFFFFFF, any, () -> send(Action.SET_HOT, hotSlot, ref, ""));
        int y2 = guiTop + ROW2;
        if (page == Page.SPOTS) {
            // The address fields are where the Library has these.
            y2 = guiTop + STATUS - 2;
        }
        AdBreak target = chosenBreak(station);
        if (target != null) {
            pad(x + 4, y2, 12, 12, PAD, "<", TEXT, () -> stepBreak(station, -1));
            pad(x + 18, y2, 126, 12, SPOT, trim("Add to " + target.getName(), 120), 0xFFFFFF, any,
                    () -> send(Action.BREAK_ITEM_ADD, target.id, ref, ""));
            pad(x + 146, y2, 12, 12, PAD, ">", TEXT, () -> stepBreak(station, 1));
        } else {
            fontRenderer.drawString("Make a break on the Breaks page.", x + 6, y2 + 2, TEXT_DIM);
        }
        pad(x + 218, y2, 94, 12, PURPLE, "Use as Legal ID", 0xFFFFFF, any, () -> send(Action.ID_ADD, ref));
    }

    private void addToLog(int ref) {
        send(Action.LOG_ADD, ref, logRow(), "");
        advanceLogRow();
    }

    /** So that adding several in a row keeps them in order. */
    private void advanceLogRow() {
        if (logRow() >= 0) {
            picks[Page.LIVE.ordinal()]++;
            newRowUntil = mc.world.getTotalWorldTime() + 40L;
        }
    }

    private static int itemColour(RadioStation.LogItem item) {
        switch (item.kind) {
            case LIVE:
                return STREAM;
            case BREAK:
                return SPOT;
            case SWEEP:
                return PURPLE;
            case MUSIC:
                return 0xFF1F6F8B;
            default:
                return Cart.isCartRef(item.ref) ? SPOT : 0xFF2B4F2B;
        }
    }

    private AdBreak chosenBreak(RadioStation station) {
        AdBreak chosen = station.getBreak(breakId);
        if (chosen == null && !station.getBreaks().isEmpty()) {
            chosen = station.getBreaks().get(0);
            chooseBreak(chosen);
        } else if (chosen == null) {
            breakId = 0;
        }
        return chosen;
    }

    private void chooseBreak(AdBreak b) {
        breakId = b.id;
        picks[Page.BREAKS.ordinal()] = -1;
        showBreakFields();
    }

    private void stepBreak(RadioStation station, int by) {
        List<AdBreak> all = station.getBreaks();
        chooseBreak(all.get(Math.floorMod(all.indexOf(station.getBreak(breakId)) + by, all.size())));
    }

    private void showBreakFields() {
        RadioStation station = container.blockEntity == null ? null : container.blockEntity.station();
        AdBreak b = station == null ? null : station.getBreak(breakId);
        breakName.setText(b == null ? "" : b.getName());
        breakTimes.setText(b == null ? "" : b.timesText());
    }

    private void saveBreak() {
        RadioStation station = container.blockEntity == null ? null : container.blockEntity.station();
        AdBreak b = station == null ? null : station.getBreak(breakId);
        if (b != null && !(b.getName().equals(breakName.getText()) && b.timesText().equals(breakTimes.getText()))) {
            send(Action.BREAK_EDIT, b.id, 0, breakName.getText().replace("|", "/") + "|" + breakTimes.getText());
        }
    }

    private void drawSpots(TileEntityPlayoutWorkstation tile, RadioStation station, int x, int y) {
        List<Cart> spots = new ArrayList<>();
        for (Cart cart : station.getCarts()) {
            if (!cart.isSpeech()) {
                spots.add(cart);
            }
        }
        boolean editor = mayEditStreams(tile);
        int rows = LIST_ROWS;
        clampScroll(spots.size(), rows);
        if (spots.isEmpty()) {
            fontRenderer.drawString(editor ? "No spots yet. Add an ad, news or Legal ID, MP3 or" : "No spots yet. Operators add them by web address.",
                    x + 7, y + LIST_TOP + 2, TEXT_DIM);
            if (editor) {
                fontRenderer.drawString("OGG, by its web address or mypack:radio/ad.ogg", x + 7, y + LIST_TOP + 12, TEXT_DIM);
            }
        }
        for (int row = 0; row < rows && scroll() + row < spots.size(); row++) {
            int index = scroll() + row;
            Cart spot = spots.get(index);
            int ry = y + LIST_TOP + row * ROW;
            boolean onAir = station.getAirRef() == spot.ref();
            if (index == picked()) {
                drawRect(x + 4, ry, x + W - 8, ry + ROW, SELECTED_EDGE);
            }
            if (onAir || index == picked()) {
                int in = index == picked() ? 1 : 0;
                drawRect(x + 4 + in, ry + in, x + W - 8 - in, ry + ROW - in, onAir ? ROW_ON_AIR : ROW_SELECTED);
            }
            fontRenderer.drawString(trim(spot.name, 160), x + 7, ry + 1, SPOT);
            fontRenderer.drawString(trim(spot.url, 96), x + 172, ry + 1, TEXT_DIM);
            String length = clock(spot.durationMs("", 0));
            fontRenderer.drawString(length, x + W - 12 - fontRenderer.getStringWidth(length), ry + 1, TEXT_DIM);
            pads.add(new Pad(4, LIST_TOP + row * ROW, W - 12, ROW, () -> pick(index)));
        }
        scrollBar(x, y + LIST_TOP, spots.size(), rows);
        int index = picked();
        Cart chosen = index >= 0 && index < spots.size() ? spots.get(index) : null;
        int fy = y + ROW2;
        if (!spotStatus.isEmpty()) {
            fontRenderer.drawString(trim(spotStatus, 300), x + 7, fy + 2, addingSpot ? TEXT_DIM : RED);
            pads.add(new Pad(4, fy - y, W - 8, 12, () -> spotStatus = addingSpot ? spotStatus : ""));
        } else if (editor) {
            drawAddressFields(x, fy, this::addSpot);
        }
        int by = y + ROW1;
        pad(x + 4, by, 66, 12, GREEN, "Add to log", 0xFFFFFF, chosen != null, () -> addToLog(chosen.ref()));
        if (editor) {
            pad(x + 72, by, 72, 12, SALMON, "Remove", 0xFFFFFF, chosen != null, () -> {
                send(Action.SPOT_REMOVE, chosen.id);
                pick(Math.min(index, spots.size() - 2));
            });
        }
        audioPads(station, x, by, chosen == null ? -1 : chosen.ref());
    }

    /** The server runs the log and needs to know how long a spot is, so this game fetches it first. */
    private void addSpot() {
        RadioStation.LiveSource source = LiveStreams.cleanAudio(streamName.getText().replace("|", "/"), streamUrl.getText());
        if (addingSpot || streamUrl.getText().trim().isEmpty()) {
            return;
        }
        if (source == null) {
            spotStatus = "Not a web address (http://...) or a pack file (pack:ad.ogg)";
            return;
        }
        addingSpot = true;
        spotStatus = "Downloading " + source.name + "...";
        ClipLoader.measureRecording(source.url, ms -> {
            addingSpot = false;
            spotStatus = "";
            send(Action.SPOT_ADD, 0, (int) ms, source.name + "|" + source.url);
            streamName.setText("");
            streamUrl.setText("");
        }, why -> {
            addingSpot = false;
            spotStatus = "Could not add it: " + why;
        });
    }

    private void drawBreaks(RadioStation station, int x, int y) {
        List<AdBreak> all = station.getBreaks();
        AdBreak chosen = chosenBreak(station);
        breakScroll = Math.max(0, Math.min(breakScroll, all.size() - LIST_ROWS));
        for (int row = 0; row < LIST_ROWS && breakScroll + row < all.size(); row++) {
            AdBreak b = all.get(breakScroll + row);
            int ry = y + LIST_TOP + row * ROW;
            if (b == chosen) {
                drawRect(x + 4, ry, x + 4 + BREAK_LIST_W, ry + ROW, ROW_SELECTED);
            }
            fontRenderer.drawString(trim(b.getName(), b.hasTimes() ? 58 : 98), x + 7, ry + 1, SPOT);
            if (b.hasTimes()) {
                String at = b.timesText().substring(0, 5) + (b.timesText().length() > 5 ? "+" : "");
                fontRenderer.drawString(at, x + 1 + BREAK_LIST_W - fontRenderer.getStringWidth(at), ry + 1, TEXT_DIM);
            }
            pads.add(new Pad(4, LIST_TOP + row * ROW, BREAK_LIST_W, ROW, () -> {
                saveBreak();
                chooseBreak(b);
            }));
        }
        drawRect(x + 5 + BREAK_LIST_W, y + LIST_TOP, x + 6 + BREAK_LIST_W, y + LIST_TOP + LIST_ROWS * ROW, TAB_OFF);
        int ix = x + 8 + BREAK_LIST_W;
        List<Integer> items = chosen == null ? Collections.emptyList() : chosen.getItems();
        clampScroll(items.size(), LIST_ROWS);
        if (chosen == null) {
            fontRenderer.drawString("A break is a set of ads that", ix, y + LIST_TOP + 2, TEXT_DIM);
            fontRenderer.drawString("airs as one. Press New.", ix, y + LIST_TOP + 12, TEXT_DIM);
        } else if (items.isEmpty()) {
            fontRenderer.drawString("Empty. Add to it from the", ix, y + LIST_TOP + 2, TEXT_DIM);
            fontRenderer.drawString("Spots or Library page.", ix, y + LIST_TOP + 12, TEXT_DIM);
        }
        for (int row = 0; row < LIST_ROWS && scroll() + row < items.size(); row++) {
            int index = scroll() + row;
            int ry = y + LIST_TOP + row * ROW;
            if (index == picked()) {
                drawRect(ix - 1, ry, x + W - 8, ry + ROW, ROW_SELECTED);
            }
            fontRenderer.drawString((index + 1) + ".", ix, ry + 1, TEXT_DIM);
            fontRenderer.drawString(trim(station.audioTitle(items.get(index)), 126), ix + 18, ry + 1, TEXT);
            String length = clock(station.audioMs(items.get(index)));
            fontRenderer.drawString(length, x + W - 12 - fontRenderer.getStringWidth(length), ry + 1, TEXT_DIM);
            pads.add(new Pad(ix - x, LIST_TOP + row * ROW, W - 8 - (ix - x), ROW, () -> pick(index)));
        }
        scrollBar(x, y + LIST_TOP, items.size(), LIST_ROWS);
        int by = y + ROW1;
        pad(x + 4, by, 30, 12, GREEN, "New", 0xFFFFFF, () -> send(Action.BREAK_NEW));
        if (chosen == null) {
            return;
        }
        pad(x + 36, by, 40, 12, SALMON, "Delete", 0xFFFFFF, () -> send(Action.BREAK_REMOVE, chosen.id));
        pad(x + 78, by, 62, 12, GREEN, "Add to log", 0xFFFFFF, () -> {
            send(Action.BREAK_LOG, chosen.id, logRow(), "");
            advanceLogRow();
        });
        int at = picked();
        boolean any = at >= 0 && at < items.size();
        pad(x + 176, by, 30, 12, PAD, "Up", TEXT, any && at > 0, () -> {
            send(Action.BREAK_ITEM_UP, chosen.id, at, "");
            pick(at - 1);
        });
        pad(x + 208, by, 34, 12, PAD, "Down", TEXT, any && at < items.size() - 1, () -> {
            send(Action.BREAK_ITEM_DOWN, chosen.id, at, "");
            pick(at + 1);
        });
        pad(x + 250, by, 62, 12, SALMON, "Take out", 0xFFFFFF, any, () -> {
            send(Action.BREAK_ITEM_REMOVE, chosen.id, at, "");
            pick(Math.min(at, items.size() - 2));
        });
        int fy = y + ROW2;
        fontRenderer.drawString("Name", x + 6, fy + 2, TEXT_DIM);
        breakName.drawTextBox();
        fontRenderer.drawString("Airs at", x + 110, fy + 2, TEXT_DIM);
        breakTimes.drawTextBox();
        if (breakTimes.getText().isEmpty() && !breakTimes.isFocused()) {
            fontRenderer.drawString("20:00,52:30", x + 150, fy + 2, 0xFF707070);
        }
        pad(x + 250, fy, 62, 12, GREEN, "Save", 0xFFFFFF, this::saveBreak);
        fontRenderer.drawString("Min:sec past every hour, once the song on air ends.", x + 6, y + STATUS, TEXT_DIM);
    }

    private void drawSweep(RadioStation station, int x, int y, long now) {
        List<Integer> ids = station.getIds();
        clampScroll(ids.size(), ID_ROWS);
        if (ids.isEmpty()) {
            fontRenderer.drawString("No Legal ID yet. Write one below, or pick a recording", x + 7, y + LIST_TOP + 2, TEXT_DIM);
            fontRenderer.drawString("in the Catalog.", x + 7, y + LIST_TOP + 12, TEXT_DIM);
        }
        for (int row = 0; row < ID_ROWS && scroll() + row < ids.size(); row++) {
            int index = scroll() + row;
            int ref = ids.get(index);
            Cart cart = station.cart(ref);
            int ry = y + LIST_TOP + row * ROW;
            if (index == picked()) {
                drawRect(x + 4, ry, x + W - 8, ry + ROW, ROW_SELECTED);
            }
            fontRenderer.drawString(index == station.getNextId() ? "Next" : "", x + 7, ry + 1, GREEN);
            fontRenderer.drawString(trim(station.audioTitle(ref), 230), x + 34, ry + 1, cart != null && cart.isSpeech() ? PURPLE : SPOT);
            String length = clock(station.audioMs(ref));
            fontRenderer.drawString(length, x + W - 12 - fontRenderer.getStringWidth(length), ry + 1, TEXT_DIM);
            pads.add(new Pad(4, LIST_TOP + row * ROW, W - 12, ROW, () -> pickId(station, picked() == index ? -1 : index)));
        }
        scrollBar(x, y + LIST_TOP, ids.size(), ID_ROWS);
        int chosen = picked() < ids.size() ? picked() : -1;

        int vy = y + LIST_TOP + ID_ROWS * ROW + 3;
        drawRect(x + 4, vy - 2, x + W - 4, vy - 1, TAB_OFF);
        boolean voice = SpeechBridge.isAvailable();
        fontRenderer.drawString(voice ? "Spoken ID. {call} and {freq} are filled in." : "Spoken IDs need City Super Mod's Text to Speech.",
                x + 7, vy + 2, voice ? TEXT_DIM : RED);
        fontRenderer.drawString(editingId == 0 ? "New ID" : "Editing", x + 7, vy + 16, TEXT_DIM);
        pad(x + 50, vy + 14, 150, 12, PAD, trim(SpeechBridge.voiceName(idVoice), 144), TEXT, this::nextVoice);
        pad(x + 206, vy + 14, 48, 12, GREEN, editingId == 0 ? "Add" : "Save", 0xFFFFFF, this::speakId);
        pad(x + 256, vy + 14, 56, 12, SALMON, "Remove", 0xFFFFFF, chosen >= 0, () -> {
            send(Action.ID_REMOVE, chosen);
            pickId(station, -1);
        });
        idText.drawTextBox();

        int by = y + ROW2 - 2;
        pad(x + 4, by, 76, 12, station.isSweep() ? PURPLE : PURPLE_OFF, "AutoSweep " + (station.isSweep() ? "on" : "off"), 0xFFFFFF,
                () -> send(Action.SWEEP_TOGGLE));
        pad(x + 82, by, 60, 12, PAD, station.isSweepFade() ? "Style: Fade" : "Style: Cut", TEXT, () -> send(Action.SWEEP_STYLE));
        // The row airs the ID chosen above, or with none chosen whichever is next in turn.
        pad(x + 144, by, 104, 12, GREEN, chosen >= 0 ? "Add this ID to log" : "Add next ID to log", 0xFFFFFF, () -> {
            send(Action.SWEEP_LOG, chosen >= 0 ? ids.get(chosen) : -1, logRow(), "");
            advanceLogRow();
        });
        pad(x + 250, by, 62, 12, SALMON, "Sweep now", 0xFFFFFF, () -> send(Action.SWEEP_NOW));
        long left = station.untilSweepMs(now);
        // An ID that has just aired counts as this hour's, so the countdown is to the one after.
        boolean counted = station.isIdRecent(now + left / 50L);
        fontRenderer.drawString(!station.isSweep() ? "Off: a Legal ID airs only from its row in the log."
                : !station.isAuto() ? "Waiting: AutoSweep runs only while Auto is on."
                : counted ? "An ID just aired; the next starts in " + clock(left + 3_600_000L) + "."
                : "Next ID starts in " + clock(left) + " and ends on the hour.", x + 6, y + STATUS, TEXT_DIM);
    }

    private void pickId(RadioStation station, int index) {
        pick(index);
        Cart cart = index < 0 ? null : station.cart(station.getIds().get(index));
        boolean speech = cart != null && cart.isSpeech();
        editingId = speech ? cart.id : 0;
        idText.setText(speech ? cart.text : "");
        idText.setCursorPositionZero();
        idVoice = speech ? cart.voice : idVoice;
    }

    private void drawStation(TileEntityPlayoutWorkstation tile, RadioStation station, int x, int y) {
        int top = y + LIST_TOP;
        fontRenderer.drawString("Call sign", x + 8, top + 7, TEXT_DIM);
        callSign.drawTextBox();
        pad(x + 134, top + 4, 30, 12, GREEN, "Set", 0xFFFFFF, this::sendCallSign);
        fontRenderer.drawString("Frequency", x + 8, top + 23, TEXT_DIM);
        pad(x + 70, top + 20, 14, 13, PAD, "-", TEXT, () -> send(Action.SET_FREQUENCY, station.getFrequency() - 2));
        centred(StationProgram.formatFrequency(station.getFrequency()) + " FM", x + 114, top + 23, TEXT);
        pad(x + 146, top + 20, 14, 13, PAD, "+", TEXT, () -> send(Action.SET_FREQUENCY, station.getFrequency() + 2));
        fontRenderer.drawString("Outside", x + 8, top + 41, TEXT_DIM);
        RadioStation.TemperatureUnit unit = station.getTemperatureUnit();
        pad(x + 70, top + 38, 90, 13, PAD, unit == RadioStation.TemperatureUnit.HIDDEN ? "Not shown"
                : unit == RadioStation.TemperatureUnit.CELSIUS ? "Celsius" : "Fahrenheit", TEXT, () -> send(Action.TEMPERATURE_UNIT));

        // The logo as it is kept, at twice the size the bar below shows it.
        drawRect(x + 222, top + 3, x + 306, top + 47, TITLE_BAR);
        if (StationLogos.draw(station.getLogo(), x + 224, top + 5, 80, 40, false) == 0) {
            centred("No logo", x + 264, top + 21, 0xBFD6DD);
        }
        fontRenderer.drawString("Logo", x + 8, top + 58, TEXT_DIM);
        if (!mayEditStreams(tile)) {
            fontRenderer.drawString("Operators set the logo.", x + 70, top + 58, TEXT_DIM);
            return;
        }
        logoSource.drawTextBox();
        pad(x + 210, top + 55, 26, 12, GREEN, "Set", 0xFFFFFF, this::setLogo);
        pad(x + 238, top + 55, 30, 12, SALMON, "None", 0xFFFFFF, station.getLogo().length > 0, () -> sendLogo(new byte[0]));
        pad(x + 270, top + 55, 38, 12, PAD, "Folder", TEXT, () -> {
            if (StationLogos.folder().isDirectory() || StationLogos.folder().mkdirs()) {
                OpenGlHelper.openFile(StationLogos.folder());
            }
        });
        if (logoStatus.isEmpty()) {
            fontRenderer.drawString("A web address, a pack file (pack:logo.png), or press Folder,", x + 6, y + ROW1 + 2, TEXT_DIM);
            fontRenderer.drawString("put the picture there and type its name, like logo.png.", x + 6, y + ROW1 + 13, TEXT_DIM);
        } else {
            fontRenderer.drawString(trim(logoStatus, 300), x + 6, y + ROW1 + 2, RED);
        }
    }

    private void setLogo() {
        if (logoSource.getText().trim().isEmpty()) {
            return;
        }
        logoStatus = "Loading the picture...";
        StationLogos.load(logoSource.getText(), png -> {
            logoStatus = "";
            sendLogo(png);
        }, why -> logoStatus = "Could not use it: " + why);
    }

    private void sendLogo(byte[] png) {
        if (container.blockEntity != null && mc.getConnection() != null) {
            TheatricalNetworkHandler.MAIN.sendToServer(new StationLogoPacket(container.blockEntity.getPos(), png));
        }
    }

    private void nextVoice() {
        List<String> voices = SpeechBridge.voices();
        int next = voices.indexOf(idVoice) + 1;
        idVoice = next < voices.size() ? voices.get(next) : "";
    }

    private void speakId() {
        if (!idText.getText().trim().isEmpty()) {
            send(Action.ID_SPEAK, editingId, 0, idVoice + "|" + idText.getText());
            if (editingId == 0) {
                idText.setText("");
            }
        }
    }

    private void drawEvents(TileEntityPlayoutWorkstation tile, RadioStation station, int x, int y) {
        drawMicrophone(tile, station, x, y + LIST_TOP);
        List<RadioStation.LiveSource> sources = tile.getLiveSources();
        int presets = tile.getPresetCount();
        boolean editor = mayEditStreams(tile);
        StationProgram program = station.getProgram();
        clampScroll(sources.size(), LIVE_ROWS);
        if (sources.isEmpty()) {
            fontRenderer.drawString(editor ? "No streams yet: add one by its address below."
                    : "No streams: the server lists them in its config.", x + 7, y + LIVE_TOP + 2, TEXT_DIM);
        }
        for (int row = 0; row < LIVE_ROWS; row++) {
            int index = scroll() + row;
            if (index >= sources.size()) {
                break;
            }
            int ry = y + LIVE_TOP + row * ROW;
            RadioStation.LiveSource source = sources.get(index);
            boolean onAir = program.isLive() && program.liveUrl.equals(source.url);
            if (index == picked()) {
                drawRect(x + 4, ry, x + W - 8, ry + ROW, SELECTED_EDGE);
            }
            if (onAir || index == picked()) {
                int in = index == picked() ? 1 : 0;
                drawRect(x + 4 + in, ry + in, x + W - 8 - in, ry + ROW - in, onAir ? ROW_ON_AIR : ROW_SELECTED);
            }
            fontRenderer.drawString(onAir ? "ON AIR" : index < presets ? "Server" : "Added", x + 7, ry + 1, onAir ? RED : TEXT_DIM);
            fontRenderer.drawString(trim(source.name, 90), x + 48, ry + 1, STREAM);
            fontRenderer.drawString(trim(source.url, 160), x + 142, ry + 1, TEXT_DIM);
            pads.add(new Pad(4, LIVE_TOP + row * ROW, W - 12, ROW, () -> pick(index)));
        }
        scrollBar(x, y + LIVE_TOP, sources.size(), LIVE_ROWS);
        int by = y + ROW1;
        int chosen = picked();
        boolean any = chosen >= 0 && chosen < sources.size();
        pad(x + 4, by, 58, 12, STREAM, "Take live", 0xFFFFFF, any, () -> send(Action.LIVE_TAKE, chosen));
        fontRenderer.drawString("Length", x + 70, by + 2, TEXT_DIM);
        liveLength.drawTextBox();
        int seconds = HourTime.parse(liveLength.getText());
        pad(x + 156, by, 64, 12, GREEN, "Add to log", 0xFFFFFF, any && seconds > 0, () -> {
            send(Action.LIVE_LOG, chosen, seconds, String.valueOf(logRow()));
            advanceLogRow();
        });
        if (editor) {
            pad(x + 250, by, 62, 12, SALMON, "Remove", 0xFFFFFF, any && chosen >= presets, () -> {
                send(Action.LIVE_REMOVE, chosen - presets);
                pick(chosen < sources.size() - 1 ? chosen : -1);
            });
            drawAddressFields(x, y + ROW2, this::addStream);
        } else {
            fontRenderer.drawString("Stream addresses are set by operators.", x + 6, y + ROW2 + 2, TEXT_DIM);
        }
        fontRenderer.drawString(seconds > 0 ? "In the log a stream plays for its length, min:sec." : "Length is min:sec, like 7:30.", x + 6, y + STATUS,
                seconds > 0 ? TEXT_DIM : RED);
    }

    /** Going on air with your own voice. */
    private void drawMicrophone(TileEntityPlayoutWorkstation tile, RadioStation station, int x, int top) {
        boolean mine = StudioMicrophone.isOpen(station.getId());
        boolean operator = tile.isMicAllowed() && (!tile.isMicOpsOnly() || mc.player.canUseCommand(2, ""));
        boolean guests = tile.isMicAllowed() && station.isGuestMode();
        boolean free = operator && station.getMicPlayer(RadioStation.MAIN_MIC) == null
                || guests && station.getMicPlayer(RadioStation.GUEST_MIC) == null;
        boolean cut = !mine && !free && operator;
        pad(x + 6, top + 3, 74, 22, mine || cut ? RED : GREEN, mine ? "Stop talking" : cut ? "Cut mic" : "Go live", 0xFFFFFF, mine || free || cut, () -> {
            if (mine) {
                StudioMicrophone.close();
            } else if (cut) {
                send(Action.MIC_OFF);
            } else {
                send(Action.MIC_ON);
                StudioMicrophone.open(station.getId(), station.getCallSign() + " " + StationProgram.formatFrequency(station.getFrequency()));
            }
        });
        int right = x + W - 6;
        if (operator) {
            pad(right - 58, top + 3, 58, 22, guests ? GREEN : PAD, guests ? "Guests on" : "Guests off", guests ? 0xFFFFFF : TEXT, true,
                    () -> send(Action.GUEST_MODE));
            right -= 62;
        }
        int left = x + 86;
        String talking = station.micNames();
        String line1 = mine ? "On air: " + talking : !talking.isEmpty() ? "Talking: " + talking
                : !tile.isMicAllowed() ? "The microphone is off on this server." : operator ? "Talk with your microphone." : guests ? "Talk on the guest microphone."
                : "Only operators can talk here.";
        String line2 = !tile.isMicAllowed() ? "" : operator ? guests ? "Anyone here can join you." : "The music goes down for it."
                : guests ? "The music goes down for it." : "One can turn on guest mode.";
        String[] problem = mine ? null : StudioMicrophone.problem();
        if (problem != null) {
            line1 = problem[0];
            line2 = problem[1];
        }
        fontRenderer.drawString(trim(line1, right - left), left, top + 5, talking.isEmpty() && problem == null ? TEXT : RED);
        if (mine) {
            drawRect(left, top + 17, right, top + 22, TAB_OFF);
            drawRect(left, top + 17, left + (int) ((right - left) * Math.min(1F, StudioMicrophone.level() * 3F)), top + 22, 0xFF3FA65A);
        } else {
            fontRenderer.drawString(trim(line2, right - left), left, top + 16, TEXT_DIM);
        }
        drawRect(x + 4, top + 28, x + W - 4, top + 29, TAB_OFF);
    }

    private void drawAddressFields(int x, int fy, Runnable add) {
        fontRenderer.drawString("Name", x + 6, fy + 2, TEXT_DIM);
        fontRenderer.drawString("URL", x + 116, fy + 2, TEXT_DIM);
        streamName.drawTextBox();
        streamUrl.drawTextBox();
        pad(x + 272, fy, 40, 12, GREEN, "Add", 0xFFFFFF, add);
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

    /** Draws a tab and returns where the next one goes. */
    private int tab(int x, int w, String label, Page which) {
        pad(x, guiTop + TABS_Y, w, 13, page == which ? TAB_ON : TAB_OFF, label, page == which ? 0xFFFFFF : TEXT, () -> show(which));
        return x + w + 1;
    }

    private void show(Page which) {
        if (page == Page.BREAKS) {
            saveBreak();
        }
        sendCallSign();
        for (GuiTextField field : pageFields()) {
            field.setFocused(false);
        }
        page = which;
        if (which.isMenu()) {
            lastMenu = which;
        } else if (which.isCatalog()) {
            lastCatalog = which;
        } else {
            lastTab = which;
        }
        // Started afresh; the Live page keeps its row, which is where new ones go.
        if (which != Page.LIVE) {
            pick(-1);
        }
        editingId = 0;
        idText.setText("");
        logoStatus = "";
        callSign.setText(container.blockEntity == null ? "" : container.blockEntity.getCallSign());
        showBreakFields();
    }

    private void scrollBar(int x, int top, int size, int rows) {
        if (size <= rows) {
            return;
        }
        int height = rows * ROW;
        int thumb = Math.max(6, height * rows / size);
        int offset = (height - thumb) * scroll() / Math.max(1, size - rows);
        drawRect(x + W - 7, top, x + W - 4, top + height, 0xFFD6D2B0);
        drawRect(x + W - 7, top + offset, x + W - 4, top + offset + thumb, 0xFF7D7860);
    }

    private void clampScroll(int size, int rows) {
        scrolls[page.ordinal()] = Math.max(0, Math.min(scroll(), size - rows));
    }

    /** A pad that does nothing, and looks it, while it is not {@code enabled}. */
    private void pad(int x, int y, int w, int h, int colour, String label, int textColour, boolean enabled, Runnable action) {
        pad(x, y, w, h, enabled ? colour : 0xFFDEDAB8, label, enabled ? textColour : 0xFFA8A488, enabled ? action : () -> { });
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

    /** The time of day on the station's clock: 12:01:30 PM. */
    public static String timeOfDay(long localMs, boolean half) {
        long seconds = Math.floorMod(localMs / 1000L, 24L * 3600L);
        long hours = seconds / 3600L;
        long h12 = hours % 12L == 0 ? 12L : hours % 12L;
        return String.format("%d:%02d:%02d", h12, (seconds / 60L) % 60L, seconds % 60L) + (!half ? "" : hours < 12 ? " AM" : " PM");
    }

    @Override
    protected void drawGuiContainerForegroundLayer(int mouseX, int mouseY) {
    }

    // --- Input ---

    @Override
    protected void mouseClicked(int mouseX, int mouseY, int mouseButton) throws IOException {
        for (GuiTextField field : pageFields()) {
            field.mouseClicked(mouseX, mouseY, mouseButton);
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
        int mouseX = Mouse.getEventX() * width / mc.displayWidth - guiLeft;
        if (wheel != 0 && page == Page.BREAKS && mouseX < 5 + BREAK_LIST_W) {
            breakScroll += wheel > 0 ? -1 : 1;
        } else if (wheel != 0) {
            scrolls[page.ordinal()] = Math.max(0, scroll() + (wheel > 0 ? -1 : 1));
        }
    }

    @Override
    protected void keyTyped(char typedChar, int keyCode) throws IOException {
        List<GuiTextField> fields = pageFields();
        for (GuiTextField field : fields) {
            if (field.isFocused()) {
                if (keyCode == Keyboard.KEY_RETURN) {
                    submit(field);
                    field.setFocused(false);
                    return;
                }
                if (keyCode == Keyboard.KEY_TAB) {
                    field.setFocused(false);
                    fields.get((fields.indexOf(field) + 1) % fields.size()).setFocused(true);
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
        if (!station.getProgram().hasProgramme()) {
            return "--:--";
        }
        if (end < 0) {
            return clock(Math.max(0L, (now - station.getAirStart()) * 50L));
        }
        return clock(Math.max(0L, (end - now) * 50L));
    }
}
