/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.network;

import dev.theatricalmod.theatrical.radio.RadioWorldData;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityRadioAntenna;
import io.netty.buffer.ByteBuf;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

import javax.annotation.Nullable;
import java.util.UUID;

/** Client -> server: a change on an FM antenna's transmitter screen. */
public class TransmitterPacket implements IMessage {

    public enum Op { RANGE, FREQUENCY, STATION }

    private BlockPos pos;
    private int op;
    private int value;
    @Nullable
    private UUID station;

    public TransmitterPacket() {
    }

    private TransmitterPacket(BlockPos pos, Op op, int value, @Nullable UUID station) {
        this.pos = pos;
        this.op = op.ordinal();
        this.value = value;
        this.station = station;
    }

    public static TransmitterPacket range(BlockPos pos, int blocks) {
        return new TransmitterPacket(pos, Op.RANGE, blocks, null);
    }

    /** 0 sends on the station's own frequency. */
    public static TransmitterPacket frequency(BlockPos pos, int tenths) {
        return new TransmitterPacket(pos, Op.FREQUENCY, tenths, null);
    }

    /** Null links to the nearest station again. */
    public static TransmitterPacket station(BlockPos pos, @Nullable UUID station) {
        return new TransmitterPacket(pos, Op.STATION, 0, station);
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        pos = BlockPos.fromLong(buf.readLong());
        op = buf.readByte();
        value = buf.readInt();
        station = buf.readBoolean() ? new UUID(buf.readLong(), buf.readLong()) : null;
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeLong(pos.toLong());
        buf.writeByte(op);
        buf.writeInt(value);
        buf.writeBoolean(station != null);
        if (station != null) {
            buf.writeLong(station.getMostSignificantBits());
            buf.writeLong(station.getLeastSignificantBits());
        }
    }

    public static class Handler implements IMessageHandler<TransmitterPacket, IMessage> {

        @Override
        public IMessage onMessage(TransmitterPacket message, MessageContext ctx) {
            PacketUtil.onServerThread(ctx, () -> {
                TileEntityRadioAntenna tile = PacketUtil.getTile(ctx, message.pos, TileEntityRadioAntenna.class);
                Op[] ops = Op.values();
                if (tile == null || message.op < 0 || message.op >= ops.length) {
                    return;
                }
                switch (ops[message.op]) {
                    case RANGE:
                        tile.configure(t -> t.setRange(message.value));
                        break;
                    case FREQUENCY:
                        tile.configure(t -> t.setFrequency(message.value));
                        break;
                    case STATION:
                        // Only a station that exists in this dimension.
                        if (message.station == null || RadioWorldData.get(tile.getWorld()).station(message.station) != null) {
                            tile.configure(t -> t.setChosen(message.station));
                        }
                        break;
                    default:
                        break;
                }
            });
            return null;
        }
    }
}
