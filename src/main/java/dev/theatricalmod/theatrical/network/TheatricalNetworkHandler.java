/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Part of the 1.12.2 port. Written by Mica Technologies after upstream's
 * network/TheatricalNetworkHandler.java (Theatrical Team, Apache License 2.0); the upstream
 * file targets Forge 1.16 and this is its 1.12.2 counterpart, not a copy.
 *
 * CHANGED FROM UPSTREAM:
 *   - 1.12's SimpleNetworkWrapper in place of the 1.16 SimpleChannel, with an
 *     IMessage/IMessageHandler pair per packet;
 *   - the discriminator ids are upstream's, so the two lines stay comparable;
 *   - a provider's universe is sent to the players tracking that block rather than to
 *     everyone in the dimension. Upstream broadcast a 512-byte array to every player in the
 *     world several times a second, whether or not they could see the block;
 *   - that universe is encoded with getPacketFrom and handed to each player's own connection,
 *     not sent with SimpleNetworkWrapper.sendTo. sendTo parks its target player in an attribute
 *     shared by the whole channel, and FML clears that attribute from the network thread
 *     whenever any connection opens or closes; a send landing in between dropped the
 *     receiving player's connection with "PLAYER target expects a Player arg". A player still in FML's
 *     handshake is skipped, since the connection cannot carry a mod packet yet;
 *   - fork-added messages take ids from 12 up (desk options, LED fixture settings and aim,
 *     the moving head's room mode, the radio station's playout, receiver, transmitter and
 *     mixer screens, the coverage queries for other mods' portable radios, and the radio
 *     station's microphone and logo).
 */
package dev.theatricalmod.theatrical.network;

import dev.theatricalmod.theatrical.TheatricalMod;
import dev.theatricalmod.theatrical.network.control.ConsoleGoPacket;
import dev.theatricalmod.theatrical.network.control.DeskOptionPacket;
import dev.theatricalmod.theatrical.network.control.MoveStepPacket;
import dev.theatricalmod.theatrical.network.control.ToggleModePacket;
import dev.theatricalmod.theatrical.network.control.UpdateConsoleFaderPacket;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.network.NetworkManager;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.WorldServer;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.network.NetworkRegistry;
import net.minecraftforge.fml.common.network.handshake.NetworkDispatcher;
import net.minecraftforge.fml.common.network.simpleimpl.IMessage;
import net.minecraftforge.fml.common.network.simpleimpl.SimpleNetworkWrapper;
import net.minecraftforge.fml.relauncher.Side;

public final class TheatricalNetworkHandler {

    public static SimpleNetworkWrapper MAIN;

    private TheatricalNetworkHandler() {
    }

    public static void init() {
        MAIN = NetworkRegistry.INSTANCE.newSimpleChannel(TheatricalMod.MOD_ID);

        MAIN.registerMessage(SendDMXProviderPacket.Handler.class, SendDMXProviderPacket.class, 2, Side.CLIENT);
        MAIN.registerMessage(UpdateDMXAddressPacket.Handler.class, UpdateDMXAddressPacket.class, 3, Side.SERVER);
        MAIN.registerMessage(UpdateArtNetInterfacePacket.Handler.class, UpdateArtNetInterfacePacket.class, 4, Side.SERVER);
        MAIN.registerMessage(UpdateFixturePacket.Handler.class, UpdateFixturePacket.class, 5, Side.SERVER);
        MAIN.registerMessage(ChangeDimmerPatchPacket.Handler.class, ChangeDimmerPatchPacket.class, 6, Side.SERVER);
        MAIN.registerMessage(UpdateConsoleFaderPacket.Handler.class, UpdateConsoleFaderPacket.class, 7, Side.SERVER);
        MAIN.registerMessage(ConsoleGoPacket.Handler.class, ConsoleGoPacket.class, 8, Side.SERVER);
        MAIN.registerMessage(MoveStepPacket.Handler.class, MoveStepPacket.class, 9, Side.SERVER);
        MAIN.registerMessage(ToggleModePacket.Handler.class, ToggleModePacket.class, 10, Side.SERVER);
        MAIN.registerMessage(SendArtNetToServerPacket.Handler.class, SendArtNetToServerPacket.class, 11, Side.SERVER);
        // Fork additions start at 12, above upstream's ids.
        MAIN.registerMessage(DeskOptionPacket.Handler.class, DeskOptionPacket.class, 12, Side.SERVER);
        MAIN.registerMessage(UpdateLedFixturePacket.Handler.class, UpdateLedFixturePacket.class, 13, Side.SERVER);
        MAIN.registerMessage(SetRoomModePacket.Handler.class, SetRoomModePacket.class, 14, Side.SERVER);
        MAIN.registerMessage(AimLedFixturePacket.Handler.class, AimLedFixturePacket.class, 15, Side.SERVER);
        MAIN.registerMessage(StationActionPacket.Handler.class, StationActionPacket.class, 16, Side.SERVER);
        MAIN.registerMessage(RadioReceiverPacket.Handler.class, RadioReceiverPacket.class, 17, Side.SERVER);
        MAIN.registerMessage(TransmitterPacket.Handler.class, TransmitterPacket.class, 18, Side.SERVER);
        MAIN.registerMessage(ConsoleFaderPacket.Handler.class, ConsoleFaderPacket.class, 19, Side.SERVER);
        MAIN.registerMessage(PortableTunePacket.Handler.class, PortableTunePacket.class, 20, Side.SERVER);
        MAIN.registerMessage(PortableReceptionPacket.Handler.class, PortableReceptionPacket.class, 21, Side.CLIENT);
        MAIN.registerMessage(VoiceUpPacket.Handler.class, VoiceUpPacket.class, 22, Side.SERVER);
        MAIN.registerMessage(VoiceDownPacket.Handler.class, VoiceDownPacket.class, 23, Side.CLIENT);
        MAIN.registerMessage(StationLogoPacket.Handler.class, StationLogoPacket.class, 24, Side.SERVER);
    }

    /**
     * Sends a DMX provider's whole universe to every player currently tracking that block,
     * so their copy of the provider tile can show it.
     *
     * Providers call this every few ticks, so it must not use SimpleNetworkWrapper.sendTo:
     * that stores the target player in a channel-wide attribute and writes afterwards, and FML
     * clears the attribute on the network thread each time any player connects or disconnects.
     * Losing that race throws inside the channel and FML drops the connection. getPacketFrom
     * encodes with a target that takes no player, and the player's own connection sends it.
     * One packet per player: its payload buffer is consumed when it is written.
     */
    public static void sendProviderUniverse(World world, BlockPos pos, byte[] data) {
        if (world == null || world.isRemote || MAIN == null) {
            return;
        }
        SendDMXProviderPacket packet = new SendDMXProviderPacket(pos, data);
        for (EntityPlayer player : world.playerEntities) {
            if (player instanceof EntityPlayerMP && isTracking((EntityPlayerMP) player, world, pos)) {
                EntityPlayerMP playerMP = (EntityPlayerMP) player;
                if (isReadyForModPackets(playerMP)) {
                    playerMP.connection.sendPacket(MAIN.getPacketFrom(packet));
                }
            }
        }
    }

    /** Sends one player a message on their own connection; see {@link #sendProviderUniverse} for why not sendTo. */
    public static void sendToPlayer(EntityPlayerMP player, IMessage message) {
        if (MAIN != null && isReadyForModPackets(player)) {
            player.connection.sendPacket(MAIN.getPacketFrom(message));
        }
    }

    /**
     * Whether FML has finished its handshake with this player. A joining player can already be
     * in the world while the handshake runs, and a mod packet written to the connection then
     * cannot be encoded ("Can't serialize unregistered packet") and drops it. FML records the
     * connection type only once the handshake completes.
     */
    private static boolean isReadyForModPackets(EntityPlayerMP player) {
        if (player.connection == null) {
            return false;
        }
        NetworkManager manager = player.connection.getNetworkManager();
        if (manager == null || !manager.isChannelOpen()) {
            return false;
        }
        NetworkDispatcher dispatcher = NetworkDispatcher.get(manager);
        return dispatcher != null && dispatcher.getConnectionType() != null;
    }

    /** Whether the player has the chunk containing this block loaded on their client. */
    private static boolean isTracking(EntityPlayerMP player, World world, BlockPos pos) {
        if (!(world instanceof WorldServer)) {
            return false;
        }
        return ((WorldServer) world).getPlayerChunkMap().isPlayerWatchingChunk(player, pos.getX() >> 4, pos.getZ() >> 4);
    }
}
