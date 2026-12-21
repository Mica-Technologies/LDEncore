/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.network;

import dev.theatricalmod.theatrical.TheatricalMod;
import dev.theatricalmod.theatrical.radio.StationProgram;
import io.netty.buffer.ByteBuf;
import net.minecraftforge.fml.common.network.ByteBufUtils;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.List;

/** Server -> client: what reaches each radio of a {@link PortableTunePacket}, in its order. */
public class PortableReceptionPacket implements IMessage {

    private List<StationProgram> programs = new ArrayList<>();
    private int[] signals = new int[0];
    @Nullable
    private int[] scan;

    public PortableReceptionPacket() {
    }

    public PortableReceptionPacket(List<StationProgram> programs, int[] signals, @Nullable int[] scan) {
        this.programs = programs;
        this.signals = signals;
        this.scan = scan;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        int n = Math.min(64, buf.readUnsignedByte());
        signals = new int[n];
        for (int i = 0; i < n; i++) {
            programs.add(StationProgram.read(ByteBufUtils.readTag(buf)));
            signals[i] = buf.readUnsignedByte();
        }
        if (buf.readBoolean()) {
            int count = Math.min(128, buf.readUnsignedByte());
            scan = new int[count];
            for (int i = 0; i < count; i++) {
                scan[i] = buf.readShort();
            }
        }
    }

    @Override
    public void toBytes(ByteBuf buf) {
        buf.writeByte(programs.size());
        for (int i = 0; i < programs.size(); i++) {
            ByteBufUtils.writeTag(buf, programs.get(i).write());
            buf.writeByte(Math.max(0, Math.min(100, signals[i])));
        }
        buf.writeBoolean(scan != null);
        if (scan != null) {
            int count = Math.min(128, scan.length);
            buf.writeByte(count);
            for (int i = 0; i < count; i++) {
                buf.writeShort(scan[i]);
            }
        }
    }

    public static class Handler implements IMessageHandler<PortableReceptionPacket, IMessage> {

        @Override
        public IMessage onMessage(PortableReceptionPacket message, MessageContext ctx) {
            TheatricalMod.proxy.onPortableReception(message.programs, message.signals, message.scan);
            return null;
        }
    }
}
