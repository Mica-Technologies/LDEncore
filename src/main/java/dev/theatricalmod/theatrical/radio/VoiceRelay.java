/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.radio;

import dev.theatricalmod.theatrical.TheatricalConfigHandler;
import dev.theatricalmod.theatrical.network.TheatricalNetworkHandler;
import dev.theatricalmod.theatrical.network.VoiceDownPacket;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.world.World;

import javax.annotation.Nullable;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Server: passes the voices from a studio's microphones on to whoever is listening to that station.
 *
 * Only a client knows what it can hear (a radio block, a studio speaker, another mod's portable
 * radio), so while a program says its microphone is open, each client that is playing the station
 * asks for the voice every couple of seconds. Nobody else is sent any. A listener costs about 8 KB
 * a second.
 *
 * A talker is not sent their own voice back, but does get the other microphone's. The main
 * microphone is for operators, unless the server's configuration opens it to everyone; the guest's is for
 * anyone at the desk while the station's guest mode is on. Server thread only.
 */
public final class VoiceRelay {

    /** How often a listening client asks, and how long asking lasts, in ticks. */
    public static final int ASK_TICKS = 40;
    private static final long LISTEN_TICKS = 100L;
    /** More frames than this in a second is not a microphone. */
    private static final int MAX_FRAMES_A_SECOND = 30;
    /** How far from the desk the talker may go, in blocks. */
    private static final double MAX_DISTANCE = 16D;

    /** By station, the players listening and until which world tick. */
    private static final Map<UUID, Map<UUID, Long>> LISTENERS = new HashMap<>();
    private static final Map<UUID, long[]> RATES = new HashMap<>();

    private VoiceRelay() {
    }

    public static void clear() {
        LISTENERS.clear();
        RATES.clear();
    }

    /** Whether a player may use the main microphone, and switch guest mode. */
    public static boolean mayTalk(EntityPlayer player) {
        return TheatricalConfigHandler.RADIO.allowMicrophone
                && (!TheatricalConfigHandler.RADIO.microphoneOpsOnly || player.canUseCommand(2, ""));
    }

    private static boolean mayUse(EntityPlayer player, RadioStation station, int mic) {
        return mic == RadioStation.MAIN_MIC ? mayTalk(player)
                : TheatricalConfigHandler.RADIO.allowMicrophone && station.isGuestMode();
    }

    /** Puts a player on the first microphone that is free and that they may use. Returns what is wrong, or null. */
    @Nullable
    public static String open(EntityPlayer player, RadioStation station) {
        for (int mic = 0; mic < RadioStation.MICS; mic++) {
            if (mayUse(player, station, mic)
                    && station.openMic(mic, player.getUniqueID(), player.getName(), player.world.getTotalWorldTime())) {
                return null;
            }
        }
        if (!TheatricalConfigHandler.RADIO.allowMicrophone) {
            return "The microphone is turned off on this server";
        }
        return mayTalk(player) || station.isGuestMode() ? station.micNames() + " has the microphone"
                : "Only operators can talk here, unless one turns guest mode on";
    }

    public static void listen(EntityPlayerMP player, UUID station) {
        if (RadioWorldData.get(player.world).station(station) != null) {
            LISTENERS.computeIfAbsent(station, id -> new HashMap<>())
                    .put(player.getUniqueID(), player.world.getTotalWorldTime() + LISTEN_TICKS);
        }
    }

    /** A frame from a player's microphone; an empty one is the player hanging up. */
    public static void talk(EntityPlayerMP player, UUID stationId, byte[] frame) {
        World world = player.world;
        RadioStation station = RadioWorldData.get(world).station(stationId);
        int mic = station == null ? -1 : station.micOf(player.getUniqueID());
        if (mic < 0) {
            // The microphone has been closed, or never was open: tell the client to stop.
            if (frame.length > 0) {
                TheatricalNetworkHandler.sendToPlayer(player, new VoiceDownPacket(stationId, 0, new byte[0]));
            }
            return;
        }
        if (frame.length == 0) {
            close(world, station, mic);
            return;
        }
        long now = world.getTotalWorldTime();
        if (!VoiceCodec.isFrame(frame) || isTooFast(player.getUniqueID(), now)) {
            return;
        }
        station.micHeard(mic, now);
        Map<UUID, Long> listeners = LISTENERS.get(stationId);
        if (listeners == null) {
            return;
        }
        Iterator<Map.Entry<UUID, Long>> it = listeners.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Long> entry = it.next();
            EntityPlayer listener = world.getPlayerEntityByUUID(entry.getKey());
            // A tick far ahead is from another world's clock: the player has changed dimension.
            if (listener == null || entry.getValue() < now || entry.getValue() > now + LISTEN_TICKS) {
                it.remove();
            } else if (listener != player && listener instanceof EntityPlayerMP) {
                TheatricalNetworkHandler.sendToPlayer((EntityPlayerMP) listener, new VoiceDownPacket(stationId, mic, frame));
            }
        }
    }

    private static boolean isTooFast(UUID player, long now) {
        long[] rate = RATES.computeIfAbsent(player, id -> new long[2]);
        if (now - rate[0] >= 20L || now < rate[0]) {
            rate[0] = now;
            rate[1] = 0L;
        }
        return ++rate[1] > MAX_FRAMES_A_SECOND;
    }

    /** Closes one of a station's microphones and tells the talker's client. */
    public static void close(World world, RadioStation station, int mic) {
        UUID talker = station.getMicPlayer(mic);
        if (talker == null) {
            return;
        }
        station.closeMic(mic);
        if (!station.isMicOpen()) {
            LISTENERS.remove(station.getId());
        }
        RATES.remove(talker);
        tellClosed(world, talker, station.getId());
        RadioWorldData.get(world).markDirty();
        RadioWorldData.notifyConsole(world, station);
    }

    static void tellClosed(World world, @Nullable UUID talker, UUID station) {
        EntityPlayer player = talker == null ? null : world.getPlayerEntityByUUID(talker);
        if (player instanceof EntityPlayerMP) {
            TheatricalNetworkHandler.sendToPlayer((EntityPlayerMP) player, new VoiceDownPacket(station, 0, new byte[0]));
        }
    }

    /** Closes the microphones of talkers who have left the desk, the world or their life. */
    static void check(World world, RadioStation station) {
        for (int mic = 0; mic < RadioStation.MICS; mic++) {
            UUID talker = station.getMicPlayer(mic);
            EntityPlayer player = talker == null ? null : world.getPlayerEntityByUUID(talker);
            if (talker != null && (player == null || player.isDead || player.getHealth() <= 0F
                    || player.getDistanceSq(station.getHome()) > MAX_DISTANCE * MAX_DISTANCE || !mayUse(player, station, mic))) {
                close(world, station, mic);
            }
        }
    }
}
