/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.network;

import dev.theatricalmod.theatrical.tiles.radio.TileEntityRadioReceiver;
import io.netty.buffer.ByteBuf;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

/** Client -> server: set a tabletop radio's power, frequency and volume. */
public class RadioReceiverPacket implements IMessage {

    private BlockPos pos;
    private boolean powered;
    private int frequency;
    private int volume;

    public RadioReceiverPacket() {
    }

    public RadioReceiverPacket(BlockPos pos, boolean powered, int frequency, int volume) {
        this.pos = pos;
        this.powered = powered;
        this.frequency = frequency;
        this.volume = volume;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        pos = BlockPos.fromLong(buf.readLong());
        powered = buf.readBoolean();
        frequency = buf.readShort();
        volume = buf.readByte();
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeLong(pos.toLong());
        buf.writeBoolean(powered);
        buf.writeShort(frequency);
        buf.writeByte(volume);
    }

    public static class Handler implements IMessageHandler<RadioReceiverPacket, IMessage> {

        @Override
        public IMessage onMessage(RadioReceiverPacket message, MessageContext ctx) {
            PacketUtil.onServerThread(ctx, () -> {
                TileEntityRadioReceiver tile = PacketUtil.getTile(ctx, message.pos, TileEntityRadioReceiver.class);
                if (tile != null) {
                    // The tile clamps both; a forged value can only reach the ends of the dial.
                    tile.setVolume(message.volume);
                    tile.setFrequency(message.frequency);
                    tile.setPowered(message.powered);
                }
            });
            return null;
        }
    }
}
