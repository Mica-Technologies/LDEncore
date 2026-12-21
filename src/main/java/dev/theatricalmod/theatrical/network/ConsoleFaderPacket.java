/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.network;

import dev.theatricalmod.theatrical.tiles.radio.TileEntityOnAirConsole;
import io.netty.buffer.ByteBuf;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

/** Client -> server: a fader moved on the on-air console's mixer screen. */
public class ConsoleFaderPacket implements IMessage {

    private BlockPos pos;
    private int channel;
    private int value;

    public ConsoleFaderPacket() {
    }

    public ConsoleFaderPacket(BlockPos pos, int channel, int value) {
        this.pos = pos;
        this.channel = channel;
        this.value = value;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        pos = BlockPos.fromLong(buf.readLong());
        channel = buf.readByte();
        value = buf.readByte();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeLong(pos.toLong());
        buf.writeByte(channel);
        buf.writeByte(value);
    }

    public static class Handler implements IMessageHandler<ConsoleFaderPacket, IMessage> {

        @Override
        public IMessage onMessage(ConsoleFaderPacket message, MessageContext ctx) {
            PacketUtil.onServerThread(ctx, () -> {
                TileEntityOnAirConsole tile = PacketUtil.getTile(ctx, message.pos, TileEntityOnAirConsole.class);
                if (tile != null) {
                    // The tile clamps the channel and the value.
                    tile.setFader(message.channel, message.value);
                }
            });
            return null;
        }
    }
}
