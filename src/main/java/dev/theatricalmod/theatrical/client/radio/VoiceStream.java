/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.radio;

import dev.theatricalmod.theatrical.radio.VoiceCodec;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.BufferUtils;
import org.lwjgl.openal.AL10;

import java.nio.ShortBuffer;
import java.util.ArrayDeque;

/**
 * The voice from a station's microphone on this client, on a source of its own over the programme.
 *
 * Frames arrive as the network brings them, so a few are gathered before it starts, and again
 * whenever it runs dry; when too many have piled up, new ones are dropped to stay close to live.
 * Client thread only.
 */
@SideOnly(Side.CLIENT)
final class VoiceStream {

    /** Frames of 50 ms gathered before it starts. */
    private static final int START_FRAMES = 4;
    private static final int MAX_FRAMES = 14;

    private static final class Frame {
        final short[] samples;
        final float level;

        Frame(short[] samples) {
            this.samples = samples;
            double sum = 0D;
            for (short s : samples) {
                sum += (double) s * s;
            }
            this.level = (float) Math.sqrt(sum / samples.length) / 32768F;
        }
    }

    private final ArrayDeque<Frame> waiting = new ArrayDeque<>();
    private final ArrayDeque<Integer> buffers = new ArrayDeque<>();
    private final ArrayDeque<Float> levels = new ArrayDeque<>();
    private final ShortBuffer upload = BufferUtils.createShortBuffer(VoiceCodec.FRAME_SAMPLES);
    private final int source;
    private final int generation = RadioSources.generation();
    private int waited;

    VoiceStream(int source) {
        this.source = source;
    }

    void add(byte[] frame) {
        if (VoiceCodec.isFrame(frame) && waiting.size() + buffers.size() < MAX_FRAMES) {
            waiting.add(new Frame(VoiceCodec.decode(frame)));
        }
    }

    /** Once a tick. False when the sound system has been restarted under it. */
    boolean update(double x, double y, double z, float gain) {
        if (generation != RadioSources.generation()) {
            return false;
        }
        int processed = AL10.alGetSourcei(source, AL10.AL_BUFFERS_PROCESSED);
        while (processed-- > 0 && !buffers.isEmpty()) {
            int buffer = AL10.alSourceUnqueueBuffers(source);
            if (buffer != 0) {
                AL10.alDeleteBuffers(buffer);
            }
            buffers.pollFirst();
            levels.pollFirst();
        }
        AL10.alSource3f(source, AL10.AL_POSITION, (float) x, (float) y, (float) z);
        AL10.alSourcef(source, AL10.AL_GAIN, Math.max(0F, Math.min(1F, gain)));
        waited = waiting.isEmpty() ? 0 : waited + 1;
        // The last words are fewer than a start needs, so do not wait for more for ever.
        if (!buffers.isEmpty() || waiting.size() >= START_FRAMES || waited > 2 * START_FRAMES) {
            Frame frame;
            while ((frame = waiting.poll()) != null) {
                int buffer = AL10.alGenBuffers();
                upload.clear();
                upload.put(frame.samples).flip();
                AL10.alBufferData(buffer, AL10.AL_FORMAT_MONO16, upload, VoiceCodec.SAMPLE_RATE);
                AL10.alSourceQueueBuffers(source, buffer);
                buffers.addLast(buffer);
                levels.addLast(frame.level);
            }
            if (!buffers.isEmpty() && AL10.alGetSourcei(source, AL10.AL_SOURCE_STATE) != AL10.AL_PLAYING) {
                AL10.alSourcePlay(source);
            }
        }
        return true;
    }

    /** Whether there is still voice to be heard. */
    boolean isBusy() {
        return !waiting.isEmpty() || !buffers.isEmpty();
    }

    float level() {
        Float level = levels.peekFirst();
        return level == null ? 0F : level;
    }

    void close() {
        if (generation == RadioSources.generation()) {
            AL10.alSourceStop(source);
            AL10.alSourcei(source, AL10.AL_BUFFER, 0);
            for (int buffer : buffers) {
                AL10.alDeleteBuffers(buffer);
            }
            RadioSources.release(source, generation);
        }
        buffers.clear();
        waiting.clear();
        levels.clear();
    }
}
