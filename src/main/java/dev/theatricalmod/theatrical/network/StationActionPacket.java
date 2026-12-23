/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.network;

import dev.theatricalmod.theatrical.TheatricalConfigHandler;
import dev.theatricalmod.theatrical.radio.LiveStreams;
import dev.theatricalmod.theatrical.radio.RadioStation;
import dev.theatricalmod.theatrical.radio.VoiceRelay;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityPlayoutWorkstation;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.fml.common.network.ByteBufUtils;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

import javax.annotation.Nullable;

/** Client -> server: an operator action on a playout workstation's screen. */
public class StationActionPacket implements IMessage {

    /** Append new actions at the end: the ordinal is what travels. */
    public enum Action {
        GO, FADE_STOP, TOGGLE_AUTO, TOGGLE_STOP_AFTER, FIRE_HOT, SET_HOT, LOG_ADD, LOG_REMOVE, LOG_UP, LOG_DOWN,
        LOG_CUE, LOG_CLEAR, LOG_FILL, LOG_SHUFFLE, SET_CALL_SIGN, SET_FREQUENCY,
        /** a = live source index: on air until Go or Fade/Stop. */
        LIVE_TAKE,
        /** a = live source index, b = seconds, text = log row to go after: into the log. */
        LIVE_LOG,
        /** text = name + '|' + address; operators only. */
        LIVE_ADD,
        /** a = index among the station's own (not the server's) streams; operators only. */
        LIVE_REMOVE,
        /** text = name + '|' + address, b = length in ms; operators only. */
        SPOT_ADD,
        /** a = cart id; operators only. */
        SPOT_REMOVE,
        BREAK_NEW,
        /** a = break id, for this and the rest of the break actions. */
        BREAK_REMOVE,
        /** text = name + '|' + times past the hour, as AdBreak reads them. */
        BREAK_EDIT,
        /** b = log row to go after, or -1 for the end. */
        BREAK_LOG,
        /** b = track index or cart ref. */
        BREAK_ITEM_ADD,
        /** b = index in the break, for this and the next two. */
        BREAK_ITEM_REMOVE, BREAK_ITEM_UP, BREAK_ITEM_DOWN,
        SWEEP_TOGGLE, SWEEP_STYLE,
        /** a = the Legal ID the row airs, or -1 for the next in turn; b = log row to go after, or -1 for the end. */
        SWEEP_LOG,
        SWEEP_NOW,
        /** a = track index or cart ref to serve as a Legal ID. */
        ID_ADD,
        /** a = the spoken ID to replace, or 0 for a new one; text = voice + '|' + words. */
        ID_SPEAK,
        /** a = place in the list of Legal IDs. */
        ID_REMOVE,
        /** a = cart id, b = length in ms, text = hash of the words measured. */
        SPEECH_LENGTH,
        /** a = log row, b = seconds as in LogItem: a length, or for a music row the time it plays until. */
        LOG_LENGTH,
        /** a = AutoSweep log row, b = the Legal ID it airs, or -1 for the next in turn. */
        LOG_ID,
        /** b = log row to go after, or -1 for the end. */
        MUSIC_LOG,
        MIC_ON,
        /** Cuts everyone off. */
        MIC_OFF,
        TEMPERATURE_UNIT,
        GUEST_MODE
    }

    private static final int MAX_TEXT = LiveStreams.MAX_NAME + 1 + LiveStreams.MAX_URL;

    private BlockPos pos;
    private int action;
    private int a;
    private int b;
    private String text;

    public StationActionPacket() {
    }

    public StationActionPacket(BlockPos pos, Action action, int a, int b, String text) {
        this.pos = pos;
        this.action = action.ordinal();
        this.a = a;
        this.b = b;
        this.text = text == null ? "" : text;
    }

    public StationActionPacket(BlockPos pos, Action action, int a) {
        this(pos, action, a, 0, "");
    }

    public StationActionPacket(BlockPos pos, Action action) {
        this(pos, action, 0, 0, "");
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        pos = BlockPos.fromLong(buf.readLong());
        action = buf.readByte();
        a = buf.readInt();
        b = buf.readInt();
        text = ByteBufUtils.readUTF8String(buf);
        if (text.length() > MAX_TEXT) {
            text = text.substring(0, MAX_TEXT);
        }
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeLong(pos.toLong());
        buf.writeByte(action);
        buf.writeInt(a);
        buf.writeInt(b);
        ByteBufUtils.writeUTF8String(buf, text);
    }

    public static class Handler implements IMessageHandler<StationActionPacket, IMessage> {

        @Override
        public IMessage onMessage(StationActionPacket message, MessageContext ctx) {
            PacketUtil.onServerThread(ctx, () -> {
                TileEntityPlayoutWorkstation tile = PacketUtil.getTile(ctx, message.pos, TileEntityPlayoutWorkstation.class);
                Action[] actions = Action.values();
                if (tile == null || message.action < 0 || message.action >= actions.length) {
                    return;
                }
                EntityPlayerMP player = ctx.getServerHandler().player;
                long now = tile.now();
                Action action = actions[message.action];
                if ((action == Action.LIVE_ADD || action == Action.LIVE_REMOVE || action == Action.SPOT_ADD
                        || action == Action.SPOT_REMOVE) && !mayEditStreams(player)) {
                    player.sendStatusMessage(new TextComponentString(TextFormatting.YELLOW
                            + "Only operators can add or remove web addresses here"), true);
                    return;
                }
                // Every index is range-checked by the station itself.
                tile.act(station -> {
                    switch (action) {
                        case GO:
                            station.go(now);
                            break;
                        case FADE_STOP:
                            station.fadeStop(now);
                            break;
                        case TOGGLE_AUTO:
                            station.toggleAuto();
                            break;
                        case TOGGLE_STOP_AFTER:
                            station.toggleStopAfter();
                            break;
                        case FIRE_HOT:
                            station.fireHot(message.a, now);
                            break;
                        case SET_HOT:
                            station.setHot(message.a, message.b);
                            break;
                        case LOG_ADD:
                            station.addToLog(message.a, message.b);
                            break;
                        case LOG_REMOVE:
                            station.removeFromLog(message.a);
                            break;
                        case LOG_UP:
                            station.moveInLog(message.a, -1);
                            break;
                        case LOG_DOWN:
                            station.moveInLog(message.a, 1);
                            break;
                        case LOG_CUE:
                            station.setCue(message.a);
                            break;
                        case LOG_CLEAR:
                            station.clearLog();
                            break;
                        case LOG_FILL:
                            station.fillLog(false, now);
                            break;
                        case LOG_SHUFFLE:
                            station.fillLog(true, now);
                            break;
                        case SET_CALL_SIGN:
                            station.setCallSign(message.text);
                            break;
                        case SET_FREQUENCY:
                            station.setFrequency(message.a);
                            break;
                        case LIVE_TAKE: {
                            RadioStation.LiveSource source = LiveStreams.at(LiveStreams.presets(), station, message.a);
                            if (source != null) {
                                station.takeLive(source, now);
                            }
                            break;
                        }
                        case LIVE_LOG: {
                            RadioStation.LiveSource source = LiveStreams.at(LiveStreams.presets(), station, message.a);
                            if (source != null) {
                                station.addLiveToLog(source, message.b, number(message.text, -1));
                            }
                            break;
                        }
                        case LIVE_ADD: {
                            int bar = message.text.indexOf('|');
                            RadioStation.LiveSource source = bar < 0 ? null
                                    : LiveStreams.clean(message.text.substring(0, bar), message.text.substring(bar + 1));
                            if (source == null) {
                                player.sendStatusMessage(new TextComponentString(TextFormatting.YELLOW
                                        + "Not a stream address: it must start with http:// or https://"), true);
                            } else if (!station.addCustomLive(source)) {
                                player.sendStatusMessage(new TextComponentString(TextFormatting.YELLOW
                                        + "This station already lists " + RadioStation.MAX_LIVE_SOURCES + " streams of its own"), true);
                            }
                            break;
                        }
                        case LIVE_REMOVE:
                            station.removeCustomLive(message.a);
                            break;
                        case SPOT_ADD: {
                            String[] parts = split(message.text);
                            RadioStation.LiveSource source = LiveStreams.cleanAudio(parts[0], parts[1]);
                            if (source != null && !station.addSpot(source, message.b)) {
                                player.sendStatusMessage(new TextComponentString(TextFormatting.YELLOW
                                        + "This station already has " + RadioStation.MAX_CARTS + " spots and spoken IDs"), true);
                            }
                            break;
                        }
                        case SPOT_REMOVE:
                            station.removeCart(message.a);
                            break;
                        case BREAK_NEW:
                            station.addBreak();
                            break;
                        case BREAK_REMOVE:
                            station.removeBreak(message.a);
                            break;
                        case BREAK_EDIT: {
                            String[] parts = split(message.text);
                            station.editBreak(message.a, parts[0], parts[1]);
                            break;
                        }
                        case BREAK_LOG:
                            station.addBreakToLog(message.a, message.b);
                            break;
                        case BREAK_ITEM_ADD:
                            station.addToBreak(message.a, message.b);
                            break;
                        case BREAK_ITEM_REMOVE:
                            station.removeBreakItem(message.a, message.b);
                            break;
                        case BREAK_ITEM_UP:
                            station.moveBreakItem(message.a, message.b, -1);
                            break;
                        case BREAK_ITEM_DOWN:
                            station.moveBreakItem(message.a, message.b, 1);
                            break;
                        case SWEEP_TOGGLE:
                            station.toggleSweep();
                            break;
                        case SWEEP_STYLE:
                            station.toggleSweepFade();
                            break;
                        case SWEEP_LOG:
                            station.addSweepToLog(message.a, message.b);
                            break;
                        case SWEEP_NOW:
                            station.sweepNow(now);
                            break;
                        case ID_ADD:
                            station.addId(message.a);
                            break;
                        case ID_SPEAK: {
                            String[] parts = split(message.text);
                            station.setSpokenId(message.a, parts[1], parts[0]);
                            break;
                        }
                        case ID_REMOVE:
                            station.removeId(message.a);
                            break;
                        case SPEECH_LENGTH:
                            station.measured(message.a, message.b, number(message.text, 0));
                            break;
                        case LOG_LENGTH:
                            station.setRowSeconds(message.a, message.b);
                            break;
                        case LOG_ID:
                            station.setRowId(message.a, message.b);
                            break;
                        case MUSIC_LOG:
                            station.addMusicToLog(message.b);
                            break;
                        case MIC_ON:
                            tell(player, VoiceRelay.open(player, station));
                            break;
                        case MIC_OFF:
                            if (VoiceRelay.mayTalk(player)) {
                                for (int mic = 0; mic < RadioStation.MICS; mic++) {
                                    VoiceRelay.close(player.world, station, mic);
                                }
                            }
                            break;
                        case GUEST_MODE:
                            if (VoiceRelay.mayTalk(player)) {
                                station.toggleGuestMode();
                                if (!station.isGuestMode()) {
                                    VoiceRelay.close(player.world, station, RadioStation.GUEST_MIC);
                                }
                            }
                            break;
                        case TEMPERATURE_UNIT:
                            station.nextTemperatureUnit();
                            break;
                        default:
                            break;
                    }
                });
            });
            return null;
        }

        /** The text before and after its first bar; the second is empty when there is none. */
        private static String[] split(String text) {
            int bar = text.indexOf('|');
            return bar < 0 ? new String[]{text, ""} : new String[]{text.substring(0, bar), text.substring(bar + 1)};
        }

        private static int number(String text, int otherwise) {
            try {
                return Integer.parseInt(text);
            } catch (NumberFormatException e) {
                return otherwise;
            }
        }

        private static void tell(EntityPlayerMP player, @Nullable String problem) {
            if (problem != null) {
                player.sendStatusMessage(new TextComponentString(TextFormatting.YELLOW + problem), true);
            }
        }
    }

    /** Whether a player may add web addresses, and a logo, to a station. */
    static boolean mayEditStreams(EntityPlayerMP player) {
        return TheatricalConfigHandler.RADIO.opsMayAddStreams && player.canUseCommand(2, "");
    }
}
