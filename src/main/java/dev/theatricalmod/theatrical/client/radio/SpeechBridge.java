/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.radio;

import dev.theatricalmod.theatrical.TheatricalMod;
import dev.theatricalmod.theatrical.radio.SpeechSupport;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nullable;
import javax.sound.sampled.AudioInputStream;
import java.io.IOException;
import java.lang.reflect.Method;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;

/**
 * City Super Mod's voice, borrowed by reflection so neither mod needs the other. CSM ships a
 * speech engine too large to carry twice; LDEncore asks it for the audio of a line and plays that
 * through its own radios.
 *
 * The engine loads on first use, which takes seconds, so a caller waits for it on its own thread.
 */
@SideOnly(Side.CLIENT)
public final class SpeechBridge {

    private static final long LOAD_TIMEOUT_MS = 60_000L;

    private static boolean resolved;
    @Nullable
    private static Class<?> tts;

    private SpeechBridge() {
    }

    @Nullable
    private static synchronized Class<?> tts() {
        if (!resolved) {
            resolved = true;
            if (SpeechSupport.isAvailable()) {
                try {
                    Class<?> found = Class.forName(SpeechSupport.SPEECH_CLASS);
                    found.getMethod(SpeechSupport.METHOD, String.class, String.class);
                    found.getMethod("isLoading");
                    tts = found;
                } catch (ReflectiveOperationException | LinkageError e) {
                    TheatricalMod.LOGGER.warn("Radio: City Super Mod's speech could not be used: {}", e.toString());
                }
            }
        }
        return tts;
    }

    public static boolean isAvailable() {
        return tts() != null;
    }

    private static Object call(Class<?> type, String method) throws ReflectiveOperationException {
        return type.getMethod(method).invoke(null);
    }

    /** The voices to choose from, by id; empty without a voice engine. */
    @SuppressWarnings("unchecked")
    public static List<String> voices() {
        Class<?> type = tts();
        if (type != null) {
            try {
                return (List<String>) call(type, "getAvailableVoiceIds");
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                // Nothing to choose from: the default voice is used.
            }
        }
        return Collections.emptyList();
    }

    public static String voiceName(String id) {
        Class<?> type = tts();
        if (type != null && !id.isEmpty()) {
            try {
                return (String) type.getMethod("getDisplayName", String.class).invoke(null, id);
            } catch (ReflectiveOperationException | RuntimeException | LinkageError ignored) {
                // Its id will do.
            }
        }
        return id.isEmpty() ? "Default voice" : id;
    }

    /** The audio of a line. Blocks, for seconds the first time; never on the client thread. */
    static AudioInputStream synthesize(String text, String voice, BooleanSupplier stopped) throws IOException, InterruptedException {
        Class<?> type = tts();
        if (type == null) {
            throw new IOException("spoken audio needs City Super Mod's Text to Speech module");
        }
        Thread thread = Thread.currentThread();
        ClassLoader before = thread.getContextClassLoader();
        try {
            // The engine finds its voices through the thread that starts it.
            thread.setContextClassLoader(type.getClassLoader());
            call(type, "startInit");
            long deadline = System.currentTimeMillis() + LOAD_TIMEOUT_MS;
            while (Boolean.TRUE.equals(call(type, "isLoading"))) {
                if (stopped.getAsBoolean() || System.currentTimeMillis() > deadline) {
                    throw new IOException("the voice engine was not ready in time");
                }
                Thread.sleep(100L);
            }
            Object audio = type.getMethod(SpeechSupport.METHOD, String.class, String.class).invoke(null, text, voice);
            if (audio == null) {
                throw new IOException("the voice engine returned no audio");
            }
            return (AudioInputStream) audio;
        } catch (ReflectiveOperationException e) {
            throw new IOException("the voice engine failed", e);
        } finally {
            thread.setContextClassLoader(before);
        }
    }
}
