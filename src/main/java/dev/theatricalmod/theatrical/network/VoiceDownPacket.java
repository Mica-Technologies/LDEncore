/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.network;

import dev.theatricalmod.theatrical.TheatricalMod;
import dev.theatricalmod.theatrical.radio.VoiceCodec;
import io.netty.buffer.ByteBuf;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

import java.util.UUID;

/**
 * Server -> client: a frame of voice from one of a station's microphones. An empty one goes to the talker
 * only, and says the microphone is closed.
 */
public class VoiceDownPacket implements IMessage {

    private UUID station;
    private int mic;
    private byte[] frame;

    public VoiceDownPacket() {
    }

    public VoiceDownPacket(UUID station, int mic, byte[] frame) {
        this.station = station;
        this.mic = mic;
        this.frame = frame;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        station = new UUID(buf.readLong(), buf.readLong());
        mic = buf.readUnsignedByte();
        frame = readFrame(buf);
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeLong(station.getMostSignificantBits());
        buf.writeLong(station.getLeastSignificantBits());
        buf.writeByte(mic);
        buf.writeBytes(frame);
    }

    /** The rest of the packet, if it is as long as a frame; else empty. */
    static byte[] readFrame(ByteBuf buf) {
        byte[] data = new byte[buf.readableBytes() == VoiceCodec.FRAME_BYTES ? VoiceCodec.FRAME_BYTES : 0];
        buf.readBytes(data);
        buf.skipBytes(buf.readableBytes());
        return data;
    }

    public static class Handler implements IMessageHandler<VoiceDownPacket, IMessage> {

        @Override
        public IMessage onMessage(VoiceDownPacket message, MessageContext ctx) {
            TheatricalMod.proxy.onStationVoice(message.station, message.mic, message.frame);
            return null;
        }
    }
}
