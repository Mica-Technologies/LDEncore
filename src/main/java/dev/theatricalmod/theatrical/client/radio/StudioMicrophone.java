/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.radio;

import dev.theatricalmod.theatrical.TheatricalMod;
import dev.theatricalmod.theatrical.network.TheatricalNetworkHandler;
import dev.theatricalmod.theatrical.network.VoiceUpPacket;
import dev.theatricalmod.theatrical.radio.VoiceCodec;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.FontRenderer;
import net.minecraft.client.gui.Gui;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextFormatting;
import net.minecraftforge.client.event.RenderGameOverlayEvent;
import net.minecraftforge.fml.common.Loader;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nullable;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.DataLine;
import javax.sound.sampled.Mixer;
import javax.sound.sampled.TargetDataLine;
import java.util.UUID;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * This player's own microphone while they are on air from a studio. It is open only from the
 * moment they press the button on the workstation until they press it again, walk away or the
 * server closes it, and "MIC LIVE" is on the screen for all of that time.
 *
 * A thread captures, brings the level up to a steady loudness and encodes; the client thread sends.
 *
 * With City Super Mod's handheld radios installed, their microphone settings (on or off, gain,
 * automatic gain) count here too, so there is one place to set the microphone up. The capture is
 * this class's own: theirs belongs to the talk key, and one would cut the other off.
 */
@SideOnly(Side.CLIENT)
@Mod.EventBusSubscriber(modid = TheatricalMod.MOD_ID, value = Side.CLIENT)
public final class StudioMicrophone {

    /** Capture rates to try, the voice's own first; most devices take one of them. */
    private static final float[] RATES = {16000F, 48000F, 44100F, 8000F};
    private static final String LDIC_API = "com.micatechnologies.minecraft.ldic.api.LdicApi";
    private static final String CSM_RADIO = "com.micatechnologies.minecraft.csm.technology.radio.RadioConfig";
    /** Half a second. Beyond that the game has stalled, and old voice is of no use. */
    private static final int MAX_WAITING = 10;

    private static final ConcurrentLinkedQueue<byte[]> FRAMES = new ConcurrentLinkedQueue<>();
    /** The capture now wanted; a thread whose token is not this one stops. */
    @Nullable
    private static volatile Object token;
    private static volatile boolean failed;
    /** The device is there, but the player has turned the microphone off for City Super Mod's radios. */
    private static volatile boolean turnedOff;
    /** The AirDeck covers the message about it, so the AirDeck shows it too, until then. */
    private static long problemUntil;
    private static final long PROBLEM_MILLIS = 8000L;
    private static volatile float level;
    @Nullable
    private static UUID station;
    private static String label = "";

    private StudioMicrophone() {
    }

    /** Whether this player's microphone is open to that station. */
    public static boolean isOpen(@Nullable UUID id) {
        return id != null && id.equals(station);
    }

    /** How loud the voice going out is, 0 to about 1. */
    public static float level() {
        return level;
    }

    /** Starts talking to a station; the server has been asked to open its microphone first. */
    public static void open(UUID id, String name) {
        close();
        station = id;
        label = name;
        failed = false;
        turnedOff = false;
        FRAMES.clear();
        Object mine = new Object();
        token = mine;
        Thread thread = new Thread(() -> capture(mine), "LDEncore studio microphone");
        thread.setDaemon(true);
        thread.start();
    }

    /** Stops talking, and tells the server. */
    public static void close() {
        if (station != null) {
            UUID id = station;
            stop();
            if (Minecraft.getMinecraft().getConnection() != null) {
                TheatricalNetworkHandler.MAIN.sendToServer(VoiceUpPacket.talk(id, new byte[0]));
            }
        }
    }

    /** The server closed the station's microphone. */
    public static void onClosed(UUID id) {
        if (id.equals(station)) {
            stop();
        }
    }

    private static void stop() {
        token = null;
        station = null;
        level = 0F;
        FRAMES.clear();
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END || station == null) {
            return;
        }
        Minecraft mc = Minecraft.getMinecraft();
        if (mc.world == null || mc.player == null || mc.getConnection() == null) {
            stop();
            return;
        }
        if (failed) {
            close();
            problemUntil = System.currentTimeMillis() + PROBLEM_MILLIS;
            mc.player.sendStatusMessage(new TextComponentString(TextFormatting.YELLOW
                    + (turnedOff ? "Your microphone is off in City Super Mod's radio settings" : "No microphone could be opened")), true);
            return;
        }
        byte[] frame;
        while ((frame = FRAMES.poll()) != null) {
            TheatricalNetworkHandler.MAIN.sendToServer(VoiceUpPacket.talk(station, frame));
        }
    }

    @SubscribeEvent
    public static void onOverlay(RenderGameOverlayEvent.Text event) {
        if (station == null) {
            return;
        }
        FontRenderer font = Minecraft.getMinecraft().fontRenderer;
        String text = "MIC LIVE  " + label;
        int w = font.getStringWidth(text) + 18;
        int x = (event.getResolution().getScaledWidth() - w) / 2;
        Gui.drawRect(x, 3, x + w, 16, 0xC0000000);
        Gui.drawRect(x + 4, 7, x + 9, 12, System.currentTimeMillis() % 1000L < 650L ? 0xFFFF4030 : 0xFF6A1A12);
        font.drawString(text, x + 13, 6, 0xFFFFFF);
        int bar = (int) ((w - 2) * Math.min(1F, level * 3F));
        Gui.drawRect(x + 1, 14, x + 1 + bar, 15, 0xFF3FA65A);
    }

    // --- Capture ---

    /** Why the microphone did not open just now, in up to two lines, or null. */
    @Nullable
    public static String[] problem() {
        if (System.currentTimeMillis() > problemUntil) {
            return null;
        }
        return turnedOff ? new String[]{"Your microphone is off in", "City Super Mod's settings."}
                : new String[]{"No microphone could be", "opened on your computer."};
    }

    private static void capture(Object mine) {
        if (!Boolean.TRUE.equals(csmSetting("isMicrophoneEnabled", true))) {
            turnedOff = true;
            failed = true;
            return;
        }
        float boost = ((Number) csmSetting("getMicGain", 1F)).floatValue();
        boolean automatic = Boolean.TRUE.equals(csmSetting("isAutomaticGain", true));
        TargetDataLine line = null;
        int rate = 0;
        Mixer.Info chosen = chosenDevice();
        for (float r : RATES) {
            AudioFormat format = new AudioFormat(r, 16, 1, true, false);
            try {
                line = openLine(chosen, new DataLine.Info(TargetDataLine.class, format));
                line.open(format, (int) (r / 5) * 2);
                rate = (int) r;
                break;
            } catch (Exception | LinkageError e) {
                line = null;
            }
        }
        if (line == null) {
            if (token == mine) {
                TheatricalMod.LOGGER.warn("Radio: no microphone could be opened");
                failed = true;
            }
            return;
        }
        try {
            line.start();
            byte[] raw = new byte[rate / 20 * 2];
            VoiceCodec codec = new VoiceCodec();
            float[] gain = {1F};
            while (token == mine) {
                int read = 0;
                while (read < raw.length && token == mine) {
                    int n = line.read(raw, read, raw.length - read);
                    if (n <= 0) {
                        // Nothing from the device just now: wait rather than spin.
                        Thread.sleep(10L);
                    } else {
                        read += n;
                    }
                }
                if (token != mine) {
                    break;
                }
                short[] samples = resample(raw);
                level = steady(samples, gain, boost, automatic);
                FRAMES.add(codec.encode(samples));
                while (FRAMES.size() > MAX_WAITING) {
                    FRAMES.poll();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            line.stop();
            line.close();
        }
    }

    /** One frame at the voice's rate from 50 ms at the device's: averaged going down, joined up going up. */
    private static short[] resample(byte[] raw) {
        int count = raw.length / 2;
        short[] in = new short[count];
        for (int i = 0; i < count; i++) {
            in[i] = (short) ((raw[i * 2] & 0xFF) | (raw[i * 2 + 1] << 8));
        }
        if (count == VoiceCodec.FRAME_SAMPLES) {
            return in;
        }
        short[] out = new short[VoiceCodec.FRAME_SAMPLES];
        double step = count / (double) out.length;
        for (int i = 0; i < out.length; i++) {
            double from = i * step;
            if (step > 1D) {
                int a = (int) from;
                int b = Math.min(count, Math.max(a + 1, (int) (from + step)));
                int sum = 0;
                for (int j = a; j < b; j++) {
                    sum += in[j];
                }
                out[i] = (short) (sum / (b - a));
            } else {
                int a = (int) from;
                double part = from - a;
                out[i] = (short) (in[a] * (1D - part) + in[Math.min(count - 1, a + 1)] * part);
            }
        }
        return out;
    }

    /**
     * Brings a voice to a steady loudness, as a station's processing would: up to eight times
     * louder, slowly, and down at once. Below a quiet room's level the gain is left alone, so a
     * pause does not bring up the noise. Returns the level that goes out.
     */
    private static float steady(short[] samples, float[] gain, float boost, boolean automatic) {
        for (int i = 0; boost != 1F && i < samples.length; i++) {
            samples[i] = (short) Math.max(-32768, Math.min(32767, Math.round(samples[i] * boost)));
        }
        int peak = 1;
        double sum = 0D;
        for (short s : samples) {
            peak = Math.max(peak, Math.abs((int) s));
            sum += (double) s * s;
        }
        double rms = Math.sqrt(sum / samples.length);
        if (!automatic) {
            return (float) (rms / 32768D);
        }
        float before = gain[0];
        float wanted = Math.min(8F, 20000F / peak);
        if (wanted < before) {
            gain[0] = wanted;
        } else if (rms > 150D) {
            gain[0] = Math.min(wanted, before * 1.04F);
        }
        for (int i = 0; i < samples.length; i++) {
            // Going down it has to be at once, or the start of the frame would clip.
            float g = gain[0] < before ? gain[0] : before + (gain[0] - before) * i / samples.length;
            samples[i] = (short) Math.max(-32768, Math.min(32767, Math.round(samples[i] * g)));
        }
        return (float) (rms * gain[0] / 32768D);
    }

    /** One of City Super Mod's radio settings, or {@code otherwise} without that mod. */
    private static Object csmSetting(String getter, Object otherwise) {
        if (!Loader.isModLoaded("csm_technology")) {
            return otherwise;
        }
        try {
            return Class.forName(CSM_RADIO).getMethod(getter).invoke(null);
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            TheatricalMod.LOGGER.warn("Radio: could not read City Super Mod's {} ({})", getter, e.toString());
            return otherwise;
        }
    }

    private static TargetDataLine openLine(@Nullable Mixer.Info chosen, DataLine.Info info) throws Exception {
        if (chosen != null) {
            Mixer mixer = AudioSystem.getMixer(chosen);
            if (mixer.isLineSupported(info)) {
                return (TargetDataLine) mixer.getLine(info);
            }
        }
        return (TargetDataLine) AudioSystem.getLine(info);
    }

    /** The microphone picked in LDIC's sound settings, if that mod is here and one is picked; else null. */
    @Nullable
    private static Mixer.Info chosenDevice() {
        if (!Loader.isModLoaded("ldic")) {
            return null;
        }
        try {
            Class<?> api = Class.forName(LDIC_API);
            if (api.getField("API_VERSION").getInt(null) < 4) {
                return null;
            }
            // Through the interface it returns: the class behind it is LDIC's own.
            java.lang.reflect.Method audio = api.getMethod("audio");
            return (Mixer.Info) audio.getReturnType().getMethod("voiceCaptureMixer").invoke(audio.invoke(null));
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            TheatricalMod.LOGGER.warn("Radio: could not ask LDIC for the microphone ({}); using the default", e.toString());
            return null;
        }
    }
}
