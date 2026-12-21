/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.network;

import dev.theatricalmod.theatrical.TheatricalConfigHandler;
import dev.theatricalmod.theatrical.radio.LiveStreams;
import dev.theatricalmod.theatrical.radio.RadioStation;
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

/** Client -> server: an operator action on a playout workstation's screen. */
public class StationActionPacket implements IMessage {

    /** Append new actions at the end: the ordinal is what travels. */
    public enum Action {
        GO, FADE_STOP, TOGGLE_AUTO, TOGGLE_STOP_AFTER, FIRE_HOT, SET_HOT, LOG_ADD, LOG_REMOVE, LOG_UP, LOG_DOWN,
        LOG_CUE, LOG_CLEAR, LOG_FILL, LOG_SHUFFLE, SET_CALL_SIGN, SET_FREQUENCY,
        /** a = live source index: on air until Go or Fade/Stop. */
        LIVE_TAKE,
        /** a = live source index, b = minutes: into the log. */
        LIVE_LOG,
        /** text = name + '|' + address; operators only. */
        LIVE_ADD,
        /** a = index among the station's own (not the server's) streams; operators only. */
        LIVE_REMOVE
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
                if ((action == Action.LIVE_ADD || action == Action.LIVE_REMOVE) && !mayEditStreams(player)) {
                    player.sendStatusMessage(new TextComponentString(TextFormatting.YELLOW
                            + "Only operators can add or remove stream addresses here"), true);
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
                            station.addToLog(message.a);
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
                                station.addLiveToLog(source, message.b);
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
                        default:
                            break;
                    }
                });
            });
            return null;
        }

        private static boolean mayEditStreams(EntityPlayerMP player) {
            return TheatricalConfigHandler.RADIO.opsMayAddStreams && player.canUseCommand(2, "");
        }
    }
}
