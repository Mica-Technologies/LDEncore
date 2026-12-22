/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.network;

import dev.theatricalmod.theatrical.radio.RadioWorldData;
import dev.theatricalmod.theatrical.radio.StationProgram;
import io.netty.buffer.ByteBuf;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.IMessageHandler;
import net.minecraftforge.fml.common.network.simpleimpl.MessageContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Client -> server: what reaches these radios? Sent twice a second for the portable radios other
 * mods tune through {@code PortableRadio}, and once a second for a scan. The server answers with
 * a {@link PortableReceptionPacket}.
 *
 * Positions further than {@link #MAX_DISTANCE} ({@link #MAX_SCAN_DISTANCE} for a scan) from the
 * sender get no signal, so a client cannot map the world's stations from afar; and a sender is
 * answered at most every few ticks. A radio may be further off than a scan because the receiver of
 * a speaker system can stand well away from the speaker the player hears.
 */
public class PortableTunePacket implements IMessage {

    /** A speaker linked 1024 blocks from its receiver, heard from the 64 blocks a speaker carries at most. */
    public static final double MAX_DISTANCE = 1088D;
    public static final double MAX_SCAN_DISTANCE = 128D;
    private static final int MAX_ENTRIES = 16;
    private static final long MIN_TICKS_BETWEEN = 4L;
    private static final Map<EntityPlayerMP, Long> LAST = new WeakHashMap<>();

    private final List<double[]> positions = new ArrayList<>();
    private final List<Integer> frequencies = new ArrayList<>();
    private boolean scan;
    private double scanX;
    private double scanY;
    private double scanZ;

    public PortableTunePacket() {
    }

    public void add(double x, double y, double z, int frequency) {
        positions.add(new double[]{x, y, z});
        frequencies.add(frequency);
    }

    public void scan(double x, double y, double z) {
        scan = true;
        scanX = x;
        scanY = y;
        scanZ = z;
    }

    @Override
    public void fromBytes(ByteBuf buf) {
        int n = Math.min(MAX_ENTRIES, buf.readUnsignedByte());
        for (int i = 0; i < n; i++) {
            add(buf.readDouble(), buf.readDouble(), buf.readDouble(), buf.readShort());
        }
        if (buf.readBoolean()) {
            scan(buf.readDouble(), buf.readDouble(), buf.readDouble());
        }
    }

    @Override
    public void toBytes(ByteBuf buf) {
        int n = Math.min(MAX_ENTRIES, positions.size());
        buf.writeByte(n);
        for (int i = 0; i < n; i++) {
            double[] p = positions.get(i);
            buf.writeDouble(p[0]);
            buf.writeDouble(p[1]);
            buf.writeDouble(p[2]);
            buf.writeShort(frequencies.get(i));
        }
        buf.writeBoolean(scan);
        if (scan) {
            buf.writeDouble(scanX);
            buf.writeDouble(scanY);
            buf.writeDouble(scanZ);
        }
    }

    public static class Handler implements IMessageHandler<PortableTunePacket, IMessage> {

        @Override
        public IMessage onMessage(PortableTunePacket message, MessageContext ctx) {
            PacketUtil.onServerThread(ctx, () -> {
                EntityPlayerMP player = ctx.getServerHandler().player;
                long now = player.world.getTotalWorldTime();
                Long last = LAST.get(player);
                if (last != null && now - last < MIN_TICKS_BETWEEN) {
                    return;
                }
                LAST.put(player, now);
                RadioWorldData data = RadioWorldData.get(player.world);
                List<StationProgram> programs = new ArrayList<>();
                int[] signals = new int[message.positions.size()];
                for (int i = 0; i < message.positions.size(); i++) {
                    double[] p = message.positions.get(i);
                    if (!near(player, p[0], p[1], p[2], MAX_DISTANCE)) {
                        programs.add(StationProgram.OFF_AIR);
                        continue;
                    }
                    RadioWorldData.Reception reception = data.receive(p[0], p[1], p[2], StationProgram.snapFrequency(message.frequencies.get(i)));
                    programs.add(reception.program);
                    signals[i] = reception.program.stationId == null ? 0 : reception.signal;
                }
                int[] scan = null;
                if (message.scan) {
                    scan = near(player, message.scanX, message.scanY, message.scanZ, MAX_SCAN_DISTANCE)
                            ? data.receivable(message.scanX, message.scanY, message.scanZ) : new int[0];
                }
                PortableReceptionPacket reply = new PortableReceptionPacket(programs, signals, scan);
                if (player.connection != null) {
                    player.connection.sendPacket(TheatricalNetworkHandler.MAIN.getPacketFrom(reply));
                }
            });
            return null;
        }

        private static boolean near(EntityPlayerMP player, double x, double y, double z, double reach) {
            return !Double.isNaN(x + y + z) && player.getDistanceSq(x, y, z) <= reach * reach;
        }
    }
}
