/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.network;

import dev.theatricalmod.theatrical.tiles.radio.TileEntityPlayoutWorkstation;
import io.netty.buffer.ByteBuf;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.network.ByteBufUtils;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

/** Client -> server: an operator action on a playout workstation's screen. */
public class StationActionPacket implements IMessage {

    public enum Action {
        GO, FADE_STOP, TOGGLE_AUTO, TOGGLE_STOP_AFTER, FIRE_HOT, SET_HOT, LOG_ADD, LOG_REMOVE, LOG_UP, LOG_DOWN,
        LOG_CUE, LOG_CLEAR, LOG_FILL, LOG_SHUFFLE, SET_CALL_SIGN, SET_FREQUENCY
    }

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
        if (text.length() > 32) {
            text = text.substring(0, 32);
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
                // Every index is range-checked by the tile itself.
                switch (actions[message.action]) {
                    case GO:
                        tile.go();
                        break;
                    case FADE_STOP:
                        tile.fadeStop();
                        break;
                    case TOGGLE_AUTO:
                        tile.toggleAuto();
                        break;
                    case TOGGLE_STOP_AFTER:
                        tile.toggleStopAfter();
                        break;
                    case FIRE_HOT:
                        tile.fireHot(message.a);
                        break;
                    case SET_HOT:
                        tile.setHot(message.a, message.b);
                        break;
                    case LOG_ADD:
                        tile.addToLog(message.a);
                        break;
                    case LOG_REMOVE:
                        tile.removeFromLog(message.a);
                        break;
                    case LOG_UP:
                        tile.moveInLog(message.a, -1);
                        break;
                    case LOG_DOWN:
                        tile.moveInLog(message.a, 1);
                        break;
                    case LOG_CUE:
                        tile.setCue(message.a);
                        break;
                    case LOG_CLEAR:
                        tile.clearLog();
                        break;
                    case LOG_FILL:
                        tile.fillLog(false);
                        break;
                    case LOG_SHUFFLE:
                        tile.fillLog(true);
                        break;
                    case SET_CALL_SIGN:
                        tile.setCallSign(message.text);
                        break;
                    case SET_FREQUENCY:
                        tile.setFrequency(message.a);
                        break;
                    default:
                        break;
                }
            });
            return null;
        }
    }
}
