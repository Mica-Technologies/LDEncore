/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.network;

import dev.theatricalmod.theatrical.radio.StationLogo;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityPlayoutWorkstation;
import io.netty.buffer.ByteBuf;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

/** Client -> server: the logo of the station at a workstation, a small PNG, or empty to take it away. */
public class StationLogoPacket implements IMessage {

    private BlockPos pos;
    private byte[] png;

    public StationLogoPacket() {
    }

    public StationLogoPacket(BlockPos pos, byte[] png) {
        this.pos = pos;
        this.png = png;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        pos = BlockPos.fromLong(buf.readLong());
        png = new byte[Math.min(StationLogo.MAX_BYTES, buf.readableBytes())];
        buf.readBytes(png);
        buf.skipBytes(buf.readableBytes());
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeLong(pos.toLong());
        buf.writeBytes(png);
    }

    public static class Handler implements IMessageHandler<StationLogoPacket, IMessage> {

        @Override
        public IMessage onMessage(StationLogoPacket message, MessageContext ctx) {
            PacketUtil.onServerThread(ctx, () -> {
                TileEntityPlayoutWorkstation tile = PacketUtil.getTile(ctx, message.pos, TileEntityPlayoutWorkstation.class);
                if (tile != null && StationActionPacket.mayEditStreams(ctx.getServerHandler().player)) {
                    tile.act(station -> station.setLogo(message.png));
                }
            });
            return null;
        }
    }
}
