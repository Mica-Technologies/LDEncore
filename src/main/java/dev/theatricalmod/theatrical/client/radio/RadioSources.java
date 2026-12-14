/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.radio;

import dev.theatricalmod.theatrical.TheatricalMod;
import net.minecraft.client.Minecraft;
import net.minecraft.client.audio.SoundHandler;
import net.minecraft.client.audio.SoundManager;
import net.minecraftforge.fml.common.ObfuscationReflectionHelper;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.BufferUtils;
import org.lwjgl.openal.AL;
import org.lwjgl.openal.AL10;

import javax.annotation.Nullable;
import java.lang.reflect.Field;
import java.nio.IntBuffer;
import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/**
 * The OpenAL sources the radio plays through, set aside as soon as the game's sound system is up
 * and kept for as long as it lasts.
 *
 * OpenAL has a fixed number of sources (256 with the game's OpenAL). The game's own sound system
 * takes its channels at start-up; with Dynamic Surroundings that is 223 of them. What is left is
 * shared with every other mod that plays sound through OpenAL directly, such as vehicle mods, which
 * take a source per engine or horn as it starts. A radio that asked for a source only when a
 * station came on could find none left near traffic. So the radio reserves its few sources first,
 * while they are free, and reuses them for every track.
 *
 * A failed request is read from the returned buffer, never from {@code alGetError}: the error
 * flag is shared with the sound system's own thread, which clears it, and LWJGL's single-value
 * {@code alGenSources()} returns whatever happened to be on its stack when the request fails,
 * which can be a source somebody else is playing.
 *
 * Client thread only.
 */
@SideOnly(Side.CLIENT)
final class RadioSources {

    /** How long to wait before asking OpenAL again after it had no source to give. */
    private static final long RETRY_MS = 5000L;

    @Nullable
    private static Object context;
    private static int generation;
    private static final Set<Integer> owned = new HashSet<>();
    private static final ArrayDeque<Integer> free = new ArrayDeque<>();
    private static long nextAttempt;
    private static boolean warnedShort;

    @Nullable
    private static Field soundManagerField;
    @Nullable
    private static Field loadedField;
    private static boolean reflectionFailed;

    private RadioSources() {
    }

    /**
     * Once a tick, before any stream plays: forgets the pool when the sound system has been shut
     * down or restarted (the old names then belong to nobody, or to someone else), and tops it up
     * to {@code wanted} sources. Returns false while the sound system is not running.
     */
    static boolean refresh(int wanted) {
        if (!AL.isCreated() || !soundSystemLoaded()) {
            forget();
            return false;
        }
        Object current = AL.getContext();
        if (current != context) {
            forget();
            context = current;
        }
        if (owned.size() < wanted && System.currentTimeMillis() >= nextAttempt) {
            while (owned.size() < wanted) {
                int id = generate();
                if (id == 0) {
                    nextAttempt = System.currentTimeMillis() + RETRY_MS;
                    if (!warnedShort) {
                        warnedShort = true;
                        TheatricalMod.LOGGER.warn("Radio: OpenAL has no free sound source; {} of {} reserved. "
                                + "Other mods are using them all; the radio will keep trying.", owned.size(), wanted);
                    }
                    break;
                }
                owned.add(id);
                free.add(id);
            }
        }
        return true;
    }

    /** A reserved source for a stream to play on, or -1 when all are in use. */
    static int acquire() {
        Integer id = free.poll();
        return id == null ? -1 : id;
    }

    /** Hands a source back. Ignored if it came from a sound system that has since been replaced. */
    static void release(int id, int fromGeneration) {
        if (fromGeneration == generation && owned.contains(id) && !free.contains(id)) {
            free.add(id);
        }
    }

    /** Changes whenever the pool is forgotten; a stream holding an older one must not touch its source. */
    static int generation() {
        return generation;
    }

    private static void forget() {
        if (context == null && owned.isEmpty()) {
            return;
        }
        // The context is gone or replaced, and its source names with it: nothing to delete.
        context = null;
        owned.clear();
        free.clear();
        generation++;
        nextAttempt = 0L;
    }

    /** One new source, or 0 if OpenAL has none to give. */
    private static int generate() {
        IntBuffer names = BufferUtils.createIntBuffer(1);
        names.put(0, 0);
        AL10.alGenSources(names);
        int id = names.get(0);
        if (id == 0) {
            return 0;
        }
        AL10.alSourcef(id, AL10.AL_ROLLOFF_FACTOR, 0F);
        AL10.alSourcei(id, AL10.AL_SOURCE_RELATIVE, AL10.AL_FALSE);
        AL10.alSourcei(id, AL10.AL_LOOPING, AL10.AL_FALSE);
        return id;
    }

    /**
     * Whether the game's sound system has finished starting. OpenAL comes up part way through its
     * start-up, before the game has made its own channels; reserving before then would take
     * sources the game counted on.
     */
    private static boolean soundSystemLoaded() {
        if (reflectionFailed) {
            return true;
        }
        try {
            if (soundManagerField == null) {
                soundManagerField = ObfuscationReflectionHelper.findField(SoundHandler.class, "field_147694_f");
                loadedField = ObfuscationReflectionHelper.findField(SoundManager.class, "field_148617_f");
            }
            Object manager = soundManagerField.get(Minecraft.getMinecraft().getSoundHandler());
            return manager != null && loadedField != null && loadedField.getBoolean(manager);
        } catch (Exception | LinkageError e) {
            // Another mod replaced the sound manager with something else: fall back to OpenAL alone.
            reflectionFailed = true;
            TheatricalMod.LOGGER.warn("Radio: cannot tell whether the sound system has started ({}); assuming it has", e.toString());
            return true;
        }
    }
}
