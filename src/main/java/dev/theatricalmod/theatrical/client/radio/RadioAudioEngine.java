/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.radio;

import dev.theatricalmod.theatrical.TheatricalConfigHandler;
import dev.theatricalmod.theatrical.TheatricalMod;
import dev.theatricalmod.theatrical.network.TheatricalNetworkHandler;
import dev.theatricalmod.theatrical.network.VoiceUpPacket;
import dev.theatricalmod.theatrical.radio.RadioRegistry;
import dev.theatricalmod.theatrical.radio.RadioStation;
import dev.theatricalmod.theatrical.radio.StationProgram;
import dev.theatricalmod.theatrical.radio.VoiceRelay;
import dev.theatricalmod.theatrical.tiles.radio.TileEntityRadioPlayer;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.util.SoundCategory;
import net.minecraft.world.World;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.network.FMLNetworkEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Plays the radio on this client.
 *
 * Once a tick it looks at every radio and studio speaker loaded around the player, and for each
 * station on air picks the nearest one within hearing range: that is where the station is heard
 * from. Each station is played once however many radios carry it, so a room full of radios on
 * the same station costs one download and one decoder, and the closest few stations are played
 * at all (config {@code radio.maxStations}).
 *
 * Loudness is worked out here, not by OpenAL: the radio's own volume, the game's Jukebox/Note
 * Blocks volume, and a straight fall-off to silence at the edge of hearing range. Master volume is
 * left to the game, which applies it to everything OpenAL plays.
 *
 * Another mod's speaker system (PortableRadio.tuneSpeakers) is one such radio with its own hearing
 * range, heard from between its speakers. At volume 0 it is held: its stream runs on unheard, so
 * the station is still there when a page over it ends.
 *
 * A Legal ID that cuts into the programme plays over it: the stream it interrupted moves to
 * {@link #TAILS} and carries on under the ID until the cut. A live stream is kept, unheard, until
 * the ID is over, so it is back at once rather than after connecting again.
 *
 * While a studio's microphone is open its voice plays over the programme ({@link #VOICES}), which is
 * turned down for it. This client then keeps asking the server for the voice; nobody is sent it unasked.
 *
 * Each station plays on one of the sources {@link RadioSources} reserved; with none free, a
 * station waits rather than asking OpenAL for one every tick.
 */
@SideOnly(Side.CLIENT)
@Mod.EventBusSubscriber(modid = TheatricalMod.MOD_ID, value = Side.CLIENT)
public final class RadioAudioEngine {

    /** Extra range before a station already playing is dropped, so walking the edge does not stutter it. */
    private static final double HYSTERESIS = 4D;
    /** How long a station that failed to play waits before it is tried again, in ticks. */
    private static final int RETRY_TICKS = 40;
    /** How long a live stream that dropped or would not connect waits before it is tried again. */
    private static final int LIVE_RETRY_TICKS = 200;

    private static final Map<UUID, StationStream> STREAMS = new HashMap<>();
    /** Streams a Legal ID interrupted, by station. */
    private static final Map<UUID, StationStream> TAILS = new HashMap<>();
    /** Voices from studio microphones, by station and then microphone; null where nobody has spoken. */
    private static final Map<UUID, VoiceStream[]> VOICES = new HashMap<>();
    /** The tick at which to ask the server for a station's voices again. */
    private static final Map<UUID, Long> ASK_AT = new HashMap<>();
    /** How far each station's programme is turned down for a voice: 1 is not at all. */
    private static final Map<UUID, Float> DUCKS = new HashMap<>();
    private static final float DUCKED = 0.22F;
    private static final Map<UUID, Float> LEVELS = new HashMap<>();
    private static final java.util.Set<String> FINISHED = new java.util.HashSet<>();
    private static final Map<UUID, Long> RETRY_AT = new HashMap<>();
    private static long ticks;
    private static volatile long worldTime;

    private RadioAudioEngine() {
    }

    /** How loud a station sounds on this client right now, 0 to about 1; 0 when it is not heard here. */
    public static float levelOf(@Nullable UUID station) {
        if (station == null) {
            return 0F;
        }
        Float level = LEVELS.get(station);
        return level == null ? 0F : level;
    }

    /** Whether this client is playing that station's audio. */
    public static boolean isPlaying(@Nullable UUID station) {
        return station != null && (STREAMS.containsKey(station) || VOICES.containsKey(station));
    }

    /** A frame of voice has come from a station's microphone. */
    public static void onVoice(UUID station, int mic, byte[] frame) {
        // Heard here in the last tick, or it would have no place to play from.
        if (mic >= RadioStation.MICS || !DUCKS.containsKey(station)) {
            return;
        }
        VoiceStream[] voices = VOICES.computeIfAbsent(station, id -> new VoiceStream[RadioStation.MICS]);
        if (voices[mic] == null) {
            int source = RadioSources.acquire();
            if (source < 0) {
                return;
            }
            voices[mic] = new VoiceStream(source);
        }
        voices[mic].add(frame);
    }

    /** The live stream's latest "now playing" text for a station heard here, or "". */
    public static String streamTitle(@Nullable UUID station) {
        StationStream stream = station == null ? null : STREAMS.get(station);
        return stream == null ? "" : stream.streamTitle();
    }

    /** Where a station is heard from: a radio block, or another mod's portable radio. */
    private static final class Heard {
        final StationProgram program;
        final double x;
        final double y;
        final double z;
        /** 0..1: the radio's own volume, and for a portable radio its signal. */
        final float volume;
        final double distanceSq;
        /** In the listener's own head: no fall-off with distance. */
        final boolean atListener;
        /** Distance at which it fades to nothing. */
        final double fadeRange;
        /** A speaker system: its level is smoothed, and volume 0 holds the stream. */
        final boolean speakers;

        Heard(StationProgram program, double x, double y, double z, float volume, double distanceSq, boolean atListener,
              double fadeRange, boolean speakers) {
            this.fadeRange = fadeRange;
            this.speakers = speakers;
            this.program = program;
            this.x = x;
            this.y = y;
            this.z = z;
            this.volume = volume;
            this.distanceSq = distanceSq;
            this.atListener = atListener;
        }

        /** Only keeping its stream running: gives way to anything that can be heard. */
        boolean held() {
            return volume <= 0F;
        }
    }

    /** Audible before held, then nearest first. */
    private static final Comparator<Heard> ORDER = Comparator.comparing(Heard::held).thenComparingDouble(h -> h.distanceSq);

    private static void offer(Map<UUID, Heard> heard, Heard h) {
        Heard best = heard.get(h.program.stationId);
        if (best == null || ORDER.compare(h, best) < 0) {
            heard.put(h.program.stationId, h);
        }
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        World world = mc.world;
        EntityPlayer listener = mc.player;
        // Nothing to hear with master or music volume at zero: do not download or decode at all. The
        // consoles' meters fall back to their simulated level.
        boolean audible = mc.gameSettings.getSoundLevel(SoundCategory.MASTER) > 0F
                && mc.gameSettings.getSoundLevel(SoundCategory.RECORDS) > 0F;
        ticks++;
        PortableRadios.INSTANCE.tick();
        boolean ready = RadioSources.refresh(TheatricalConfigHandler.RADIO.maxStations * (2 + RadioStation.MICS));
        if (world == null || listener == null || !TheatricalConfigHandler.RADIO.playAudio || !audible || !ready) {
            stopAll();
            return;
        }
        worldTime = world.getTotalWorldTime();

        double range = TheatricalConfigHandler.RADIO.hearingRange;
        Map<UUID, Heard> heard = new HashMap<>();
        for (TileEntityRadioPlayer player : RadioRegistry.players(world)) {
            if (player.isInvalid() || !player.isPowered() || player.getVolume() <= 0) {
                continue;
            }
            StationProgram program = player.getProgram();
            if (!program.isOnAir()) {
                continue;
            }
            double px = player.getPos().getX() + 0.5D;
            double py = player.getPos().getY() + 0.5D;
            double pz = player.getPos().getZ() + 0.5D;
            double d = listener.getDistanceSq(px, py, pz);
            double reach = STREAMS.containsKey(program.stationId) ? range + HYSTERESIS : range;
            if (d > reach * reach) {
                continue;
            }
            offer(heard, new Heard(program, px, py, pz, player.getVolume() / 100F, d, false, range + HYSTERESIS, false));
        }
        // Other mods' radios. Weak signal fades the station out over the last fifth of the range.
        for (PortableRadios.Entry entry : PortableRadios.INSTANCE.entries()) {
            StationProgram program = entry.program;
            if (entry.signal <= 0 || !program.isOnAir() || (entry.volume <= 0F && entry.speakers == null)) {
                continue;
            }
            float volume = entry.volume * Math.min(1F, entry.signal / 20F);
            if (entry.speakers != null) {
                double eyeY = listener.posY + listener.getEyeHeight();
                double d = entry.soundDistanceSq(listener.posX, eyeY, listener.posZ);
                double reach = STREAMS.containsKey(program.stationId) ? entry.range + HYSTERESIS : entry.range;
                if (d <= reach * reach) {
                    double[] at = entry.soundPosition(listener.posX, eyeY, listener.posZ);
                    offer(heard, new Heard(program, at[0], at[1], at[2], volume, d, false, entry.range, true));
                }
                continue;
            }
            if (entry.atListener) {
                offer(heard, new Heard(program, listener.posX, listener.posY + listener.getEyeHeight(), listener.posZ, volume, 0D, true, range, false));
                continue;
            }
            double d = listener.getDistanceSq(entry.x, entry.y, entry.z);
            double reach = STREAMS.containsKey(program.stationId) ? range + HYSTERESIS : range;
            if (d <= reach * reach) {
                offer(heard, new Heard(program, entry.x, entry.y, entry.z, volume, d, false, range + HYSTERESIS, false));
            }
        }

        // The closest stations, up to the limit.
        List<Heard> chosen = new ArrayList<>(heard.values());
        chosen.sort(ORDER);
        int limit = TheatricalConfigHandler.RADIO.maxStations;
        Map<UUID, Heard> keep = new HashMap<>();
        for (int i = 0; i < chosen.size() && i < limit; i++) {
            keep.put(chosen.get(i).program.stationId, chosen.get(i));
        }

        // Not master: the game sets that as OpenAL's listener gain, which already scales this source.
        float categoryVolume = mc.gameSettings.getSoundLevel(SoundCategory.RECORDS);
        boolean paused = mc.isGamePaused();
        Iterator<Map.Entry<UUID, StationStream>> it = STREAMS.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, StationStream> entry = it.next();
            Heard h = keep.get(entry.getKey());
            if (h != null && h.program.tail != null && !h.program.streamKey().equals(entry.getValue().key)
                    && h.program.tail.streamKey().equals(entry.getValue().key)) {
                // Cut into by a Legal ID: it goes on underneath.
                closeTail(entry.getKey());
                TAILS.put(entry.getKey(), entry.getValue());
                it.remove();
                continue;
            }
            if (h == null || !h.program.streamKey().equals(entry.getValue().key) || entry.getValue().isDone()) {
                if (entry.getValue().isDone() && entry.getValue().program.isLive()) {
                    // A live stream that dropped: try it again in a while rather than give up.
                    RETRY_AT.put(entry.getKey(), ticks + LIVE_RETRY_TICKS);
                } else if (entry.getValue().isDone()) {
                    // Played out: do not start it again while the server moves on to the next track.
                    if (FINISHED.size() > 64) {
                        FINISHED.clear();
                    }
                    FINISHED.add(entry.getValue().key);
                }
                entry.getValue().close();
                it.remove();
                LEVELS.remove(entry.getKey());
            }
        }
        TAILS.entrySet().removeIf(entry -> {
            Heard h = keep.get(entry.getKey());
            StationStream tail = entry.getValue();
            if (h != null && h.program.streamKey().equals(tail.key) && !tail.isDone()) {
                // The ID is over and the station is back on the stream: carry on with it.
                StationStream current = STREAMS.put(entry.getKey(), tail);
                if (current != null) {
                    current.close();
                }
                return true;
            }
            boolean wanted = h != null && h.program.tail != null && h.program.tail.streamKey().equals(tail.key)
                    && !tail.isDone() && (tail.program.isLive() || worldTime < h.program.tailCut);
            if (!wanted) {
                tail.close();
            }
            return !wanted;
        });
        VOICES.entrySet().removeIf(entry -> {
            Heard h = keep.get(entry.getKey());
            boolean any = false;
            VoiceStream[] voices = entry.getValue();
            for (int mic = 0; mic < voices.length; mic++) {
                if (voices[mic] != null && (h == null || !h.program.isMicOpen() && !voices[mic].isBusy())) {
                    voices[mic].close();
                    voices[mic] = null;
                }
                any |= voices[mic] != null;
            }
            return !any;
        });
        DUCKS.keySet().retainAll(keep.keySet());
        ASK_AT.keySet().retainAll(keep.keySet());
        for (Heard h : keep.values()) {
            if (h.program.standby != null) {
                ClipLoader.prepare(h.program.standby);
            }
            StationStream stream = STREAMS.get(h.program.stationId);
            double distance = Math.sqrt(h.distanceSq);
            float falloff = h.atListener ? 1F : (float) Math.max(0D, 1D - distance / h.fadeRange);
            float voiceGain = categoryVolume * h.volume * falloff;
            float voiceLevel = playVoice(h, voiceGain);
            float gain = voiceGain * duck(h.program) * h.program.fadeGain(worldTime);
            StationStream tail = TAILS.get(h.program.stationId);
            if (tail != null && !tail.update(h.x, h.y, h.z, worldTime < h.program.tailCut ? gain : 0F, paused)) {
                closeTail(h.program.stationId);
            }
            if (stream == null && voiceLevel > 0F) {
                LEVELS.put(h.program.stationId, voiceLevel);
            }
            if (stream == null && (!h.program.hasProgramme() || FINISHED.contains(h.program.streamKey()))) {
                if (voiceLevel <= 0F) {
                    LEVELS.remove(h.program.stationId);
                }
                continue;
            }
            if (stream == null) {
                Long retryAt = RETRY_AT.get(h.program.stationId);
                if (retryAt != null && ticks < retryAt) {
                    continue;
                }
                int source = RadioSources.acquire();
                if (source < 0) {
                    continue;
                }
                RETRY_AT.remove(h.program.stationId);
                stream = new StationStream(h.program, () -> worldTime, source);
                STREAMS.put(h.program.stationId, stream);
            }
            if (h.speakers) {
                // Eases about nine tenths of the way in a quarter of a second.
                float step = (gain - stream.lastGain) * 0.4F;
                gain = Math.abs(step) < 0.001F ? gain : stream.lastGain + step;
            }
            stream.lastGain = gain;
            boolean ok = stream.update(h.x, h.y, h.z, gain, paused);
            if (!ok) {
                stream.close();
                STREAMS.remove(h.program.stationId);
                LEVELS.remove(h.program.stationId);
                RETRY_AT.put(h.program.stationId, ticks + RETRY_TICKS);
            } else {
                if (h.program.upNext != null && stream.isSounding()) {
                    // Only now: downloads go one at a time, and what is on air comes first.
                    ClipLoader.prepare(h.program.upNext);
                }
                LEVELS.put(h.program.stationId, Math.max(voiceLevel,
                        stream.level() * duck(h.program) * h.program.fadeGain(worldTime)));
            }
        }
    }

    /** Keeps the voices from a station's microphones coming in and playing. Returns how loud they are. */
    private static float playVoice(Heard h, float gain) {
        UUID station = h.program.stationId;
        // A talker asks too: they hear the other microphone, though never their own voice.
        if (h.program.isMicOpen() && ticks >= ASK_AT.getOrDefault(station, 0L)) {
            ASK_AT.put(station, ticks + VoiceRelay.ASK_TICKS);
            TheatricalNetworkHandler.MAIN.sendToServer(VoiceUpPacket.listen(station));
        }
        float to = h.program.isMicOpen() ? DUCKED : 1F;
        float from = DUCKS.getOrDefault(station, to);
        // Down in a third of a second, back up in one.
        DUCKS.put(station, to < from ? Math.max(to, from - 0.12F) : Math.min(to, from + 0.04F));
        float level = StudioMicrophone.isOpen(station) ? StudioMicrophone.level() : 0F;
        VoiceStream[] voices = VOICES.get(station);
        for (int mic = 0; voices != null && mic < voices.length; mic++) {
            if (voices[mic] == null) {
                continue;
            }
            if (voices[mic].update(h.x, h.y, h.z, gain)) {
                level = Math.max(level, voices[mic].level());
            } else {
                voices[mic].close();
                voices[mic] = null;
            }
        }
        return level;
    }

    private static float duck(StationProgram program) {
        return DUCKS.getOrDefault(program.stationId, 1F);
    }

    private static void closeTail(UUID station) {
        StationStream tail = TAILS.remove(station);
        if (tail != null) {
            tail.close();
        }
    }

    private static void stopAll() {
        for (StationStream tail : TAILS.values()) {
            tail.close();
        }
        TAILS.clear();
        for (VoiceStream[] voices : VOICES.values()) {
            for (VoiceStream voice : voices) {
                if (voice != null) {
                    voice.close();
                }
            }
        }
        VOICES.clear();
        ASK_AT.clear();
        DUCKS.clear();
        for (StationStream stream : STREAMS.values()) {
            stream.close();
        }
        STREAMS.clear();
        LEVELS.clear();
    }

    @SubscribeEvent
    public static void onDisconnect(FMLNetworkEvent.ClientDisconnectionFromServerEvent event) {
        Minecraft.getMinecraft().addScheduledTask(() -> {
            stopAll();
            PortableRadios.INSTANCE.clear();
        });
    }
}
