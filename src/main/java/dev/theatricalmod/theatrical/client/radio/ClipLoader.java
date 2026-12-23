/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.radio;

import dev.theatricalmod.theatrical.TheatricalMod;
import dev.theatricalmod.theatrical.radio.Cart;
import dev.theatricalmod.theatrical.radio.Clip;
import dev.theatricalmod.theatrical.radio.RadioCatalog;
import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.io.File;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/**
 * Background work on a station's clips: fetching the next Legal ID before the hour strikes, and
 * measuring a new recording or spoken line, since the server runs the log but never touches audio.
 * One thread, so it never competes with what is playing. Called from the client thread.
 */
@SideOnly(Side.CLIENT)
public final class ClipLoader {

    private static final long RETRY_MS = 120_000L;

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "LDEncore radio clips");
        thread.setDaemon(true);
        thread.setPriority(Thread.MIN_PRIORITY);
        return thread;
    });
    /** When each clip was last asked for; client thread only. */
    private static final Map<String, Long> ASKED = new HashMap<>();

    private ClipLoader() {
    }

    private static boolean askedLately(String key) {
        long now = System.currentTimeMillis();
        Long at = ASKED.get(key);
        if (at != null && now - at < RETRY_MS) {
            return true;
        }
        if (ASKED.size() > 256) {
            ASKED.clear();
        }
        ASKED.put(key, now);
        return false;
    }

    /** Gets a clip onto this disk if it is not there. Cheap to call every tick. */
    static void prepare(Clip clip) {
        if ((clip.isSpeech() && !SpeechBridge.isAvailable()) || askedLately("prepare/" + clip.audioKey())) {
            return;
        }
        WORKER.execute(() -> {
            try {
                if (clip.track >= 0) {
                    RadioCatalog.Track track = RadioCatalog.get().get(clip.track);
                    if (track != null) {
                        RadioCache.fetch(RadioCatalog.get().urlFor(track), track.file);
                    }
                } else {
                    RadioCache.fetchClip(clip, () -> false);
                }
            } catch (Exception | LinkageError e) {
                TheatricalMod.LOGGER.warn("Radio: could not get the next Legal ID ready: {}", e.toString());
            }
        });
    }

    /** Downloads a recording and tells the client thread its length, or what went wrong. */
    public static void measureRecording(String url, LongConsumer done, Consumer<String> failed) {
        WORKER.execute(() -> {
            try {
                long ms = RadioCache.addRecording(url);
                onClient(() -> done.accept(ms));
            } catch (Exception | LinkageError e) {
                TheatricalMod.LOGGER.warn("Radio: could not add {}: {}", url, e.toString());
                String why = e.getMessage() == null ? e.toString() : e.getMessage();
                onClient(() -> failed.accept(why));
            }
        });
    }

    /** Synthesizes a spoken line the server has only guessed the length of, and reports the length. */
    public static void measureSpeech(Cart cart, String callSign, int frequency, LongConsumer done) {
        Clip clip = cart.toClip(callSign, frequency);
        if (!SpeechBridge.isAvailable() || askedLately("measure/" + clip.audioKey())) {
            return;
        }
        WORKER.execute(() -> {
            try {
                File file = RadioCache.fetchClip(clip, () -> false);
                long ms = RadioCache.wavMs(file);
                onClient(() -> done.accept(ms));
            } catch (Exception | LinkageError e) {
                TheatricalMod.LOGGER.warn("Radio: could not measure a spoken Legal ID: {}", e.toString());
            }
        });
    }

    private static void onClient(Runnable task) {
        Minecraft.getMinecraft().addScheduledTask(task);
    }
}
