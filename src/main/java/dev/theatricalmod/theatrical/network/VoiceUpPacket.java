/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.network;

import dev.theatricalmod.theatrical.radio.VoiceRelay;
import io.netty.buffer.ByteBuf;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

import java.util.UUID;

/**
 * Client -> server, about a station's microphone: a frame of the sender's voice (an empty one hangs
 * up), or a request to be sent the voice of whoever is talking. See {@link VoiceRelay}.
 */
public class VoiceUpPacket implements IMessage {

    private UUID station;
    private boolean listen;
    private byte[] frame = new byte[0];

    public VoiceUpPacket() {
    }

    private VoiceUpPacket(UUID station, boolean listen, byte[] frame) {
        this.station = station;
        this.listen = listen;
        this.frame = frame;
    }

    public static VoiceUpPacket talk(UUID station, byte[] frame) {
        return new VoiceUpPacket(station, false, frame);
    }

    public static VoiceUpPacket listen(UUID station) {
        return new VoiceUpPacket(station, true, new byte[0]);
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        station = new UUID(buf.readLong(), buf.readLong());
        listen = buf.readBoolean();
        frame = VoiceDownPacket.readFrame(buf);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeLong(station.getMostSignificantBits());
        buf.writeLong(station.getLeastSignificantBits());
        buf.writeBoolean(listen);
        buf.writeBytes(frame);
    }

    public static class Handler implements IMessageHandler<VoiceUpPacket, IMessage> {

        @Override
        public IMessage onMessage(VoiceUpPacket message, MessageContext ctx) {
            PacketUtil.onServerThread(ctx, () -> {
                if (message.listen) {
                    VoiceRelay.listen(ctx.getServerHandler().player, message.station);
                } else {
                    VoiceRelay.talk(ctx.getServerHandler().player, message.station, message.frame);
                }
            });
            return null;
        }
    }
}
