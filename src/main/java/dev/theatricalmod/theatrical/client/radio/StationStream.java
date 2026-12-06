/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.radio;

import dev.theatricalmod.theatrical.TheatricalMod;
import dev.theatricalmod.theatrical.radio.RadioCatalog;
import dev.theatricalmod.theatrical.radio.StationProgram;
import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.Decoder;
import javazoom.jl.decoder.Header;
import javazoom.jl.decoder.SampleBuffer;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import org.lwjgl.BufferUtils;
import org.lwjgl.openal.AL10;

import java.io.BufferedInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.ShortBuffer;
import java.util.ArrayDeque;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.function.LongSupplier;

/**
 * One station's audio on this client: a decoder thread turning the track into mono PCM, and an
 * OpenAL source on the client thread playing it from wherever the station is heard.
 *
 * The decoder fetches the track (from the cache, or the network), skips to where the station is
 * now, and keeps a short queue of 100 ms chunks filled. The client thread moves chunks from that
 * queue into OpenAL buffers once a tick. Only the client thread makes OpenAL calls; Minecraft's
 * own sound system runs on its own thread against the same context, which OpenAL allows.
 *
 * Audio is mixed to mono so OpenAL places it in the world: a stereo buffer plays straight into
 * both ears wherever its source is.
 */
@SideOnly(Side.CLIENT)
final class StationStream {

    /** Samples per chunk: about a tenth of a second at 44.1 kHz. */
    private static final int CHUNK_SAMPLES = 4410;
    /** Chunks waiting between the decoder and OpenAL: about a second and a half. */
    private static final int QUEUE_CHUNKS = 15;
    /** Buffers queued on the source at most: about eight-tenths of a second of headroom. */
    private static final int MAX_QUEUED = 8;

    private static final class Chunk {
        final short[] samples;
        final int length;
        final int rate;
        final float level;

        Chunk(short[] samples, int length, int rate, float level) {
            this.samples = samples;
            this.length = length;
            this.rate = rate;
            this.level = level;
        }
    }

    final String key;
    final StationProgram program;
    private final BlockingQueue<Chunk> chunks = new ArrayBlockingQueue<>(QUEUE_CHUNKS);
    private final ArrayDeque<Integer> queuedBuffers = new ArrayDeque<>();
    private final ArrayDeque<Float> queuedLevels = new ArrayDeque<>();
    private final Thread decoder;
    private volatile boolean stopped = false;
    private volatile boolean finished = false;
    private int source = -1;
    private boolean paused = false;
    private ShortBuffer upload = BufferUtils.createShortBuffer(CHUNK_SAMPLES);

    StationStream(StationProgram program, LongSupplier worldTime) {
        this.key = program.streamKey();
        this.program = program;
        this.decoder = new Thread(() -> decode(worldTime), "LDEncore radio " + program.callSign);
        this.decoder.setDaemon(true);
        this.decoder.setPriority(Thread.NORM_PRIORITY - 1);
        this.decoder.start();
    }

    private void decode(LongSupplier worldTime) {
        RadioCatalog.Track track = program.getTrack();
        if (track == null) {
            finished = true;
            return;
        }
        try {
            File file = RadioCache.fetch(RadioCatalog.get().urlFor(track), track.file);
            if (stopped) {
                return;
            }
            try (InputStream in = new BufferedInputStream(new FileInputStream(file), 65536)) {
                Bitstream bitstream = new Bitstream(in);
                Decoder mp3 = new Decoder();
                // Join the station where it is now, worked out after the download, not before.
                long skipMs = program.positionMs(worldTime.getAsLong(), 0F);
                double skipped = 0D;
                Header header;
                while (!stopped && skipped < skipMs && (header = bitstream.readFrame()) != null) {
                    skipped += header.ms_per_frame();
                    bitstream.closeFrame();
                }
                short[] out = new short[CHUNK_SAMPLES];
                int filled = 0;
                int rate = 44100;
                double sumSquares = 0D;
                while (!stopped && (header = bitstream.readFrame()) != null) {
                    SampleBuffer decoded;
                    try {
                        decoded = (SampleBuffer) mp3.decodeFrame(header, bitstream);
                    } catch (Exception e) {
                        // A damaged frame: skip it rather than end the track.
                        bitstream.closeFrame();
                        continue;
                    }
                    rate = decoded.getSampleFrequency();
                    int channels = decoded.getChannelCount();
                    short[] pcm = decoded.getBuffer();
                    int length = decoded.getBufferLength();
                    for (int i = 0; i + channels - 1 < length; i += channels) {
                        int mono = channels == 2 ? (pcm[i] + pcm[i + 1]) / 2 : pcm[i];
                        out[filled++] = (short) mono;
                        sumSquares += (double) mono * mono;
                        if (filled == CHUNK_SAMPLES) {
                            float level = (float) Math.sqrt(sumSquares / filled) / 32768F;
                            if (!offer(new Chunk(out, filled, rate, level))) {
                                return;
                            }
                            out = new short[CHUNK_SAMPLES];
                            filled = 0;
                            sumSquares = 0D;
                        }
                    }
                    bitstream.closeFrame();
                }
                if (filled > 0 && !stopped) {
                    offer(new Chunk(out, filled, rate, (float) Math.sqrt(sumSquares / filled) / 32768F));
                }
                bitstream.close();
            }
        } catch (Exception e) {
            if (!stopped) {
                TheatricalMod.LOGGER.warn("Radio: could not play {} on {}: {}", track.title, program.callSign, e.toString());
            }
        } finally {
            finished = true;
        }
    }

    /** Waits for room in the queue; false if the stream was stopped meanwhile. */
    private boolean offer(Chunk chunk) throws InterruptedException {
        while (!stopped) {
            if (chunks.offer(chunk, 200, TimeUnit.MILLISECONDS)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Client thread, once a tick: hands decoded audio to OpenAL and places and levels the source.
     * Returns false when the stream can no longer play (OpenAL went away under it).
     */
    boolean update(double x, double y, double z, float gain, boolean gamePaused) {
        try {
            if (source < 0) {
                source = AL10.alGenSources();
                if (AL10.alGetError() != AL10.AL_NO_ERROR) {
                    source = -1;
                    return false;
                }
                AL10.alSourcef(source, AL10.AL_ROLLOFF_FACTOR, 0F);
                AL10.alSourcei(source, AL10.AL_SOURCE_RELATIVE, AL10.AL_FALSE);
                AL10.alSourcei(source, AL10.AL_LOOPING, AL10.AL_FALSE);
            } else if (!AL10.alIsSource(source)) {
                // The sound system was reloaded and took the source with it.
                source = -1;
                return false;
            }
            int processed = AL10.alGetSourcei(source, AL10.AL_BUFFERS_PROCESSED);
            while (processed-- > 0 && !queuedBuffers.isEmpty()) {
                int buffer = AL10.alSourceUnqueueBuffers(source);
                AL10.alDeleteBuffers(buffer);
                queuedBuffers.pollFirst();
                queuedLevels.pollFirst();
            }
            while (queuedBuffers.size() < MAX_QUEUED) {
                Chunk chunk = chunks.poll();
                if (chunk == null) {
                    break;
                }
                int buffer = AL10.alGenBuffers();
                if (upload.capacity() < chunk.length) {
                    upload = BufferUtils.createShortBuffer(chunk.length);
                }
                upload.clear();
                upload.put(chunk.samples, 0, chunk.length).flip();
                AL10.alBufferData(buffer, AL10.AL_FORMAT_MONO16, upload, chunk.rate);
                AL10.alSourceQueueBuffers(source, buffer);
                queuedBuffers.addLast(buffer);
                queuedLevels.addLast(chunk.level);
            }
            AL10.alSource3f(source, AL10.AL_POSITION, (float) x, (float) y, (float) z);
            AL10.alSourcef(source, AL10.AL_GAIN, Math.max(0F, Math.min(1F, gain)));
            int state = AL10.alGetSourcei(source, AL10.AL_SOURCE_STATE);
            if (gamePaused) {
                if (state == AL10.AL_PLAYING) {
                    AL10.alSourcePause(source);
                }
                paused = true;
            } else if (state != AL10.AL_PLAYING && !queuedBuffers.isEmpty()) {
                // Starting, resuming from a pause, or recovering from running dry.
                AL10.alSourcePlay(source);
                paused = false;
            }
            // Clear any error flag so the next stream's checks start clean; a lost source is
            // caught by alIsSource on the next tick.
            AL10.alGetError();
            return true;
        } catch (RuntimeException e) {
            TheatricalMod.LOGGER.warn("Radio: OpenAL error on {}: {}", program.callSign, e.toString());
            return false;
        }
    }

    /** How loud the audio playing right now is, 0 to about 1. Zero when nothing is playing. */
    float level() {
        if (paused || source < 0) {
            return 0F;
        }
        Float level = queuedLevels.peekFirst();
        return level == null ? 0F : level;
    }

    /** Whether the track has played to its end. */
    boolean isDone() {
        return finished && chunks.isEmpty() && queuedBuffers.isEmpty();
    }

    /** Client thread: stops the decoder and frees the OpenAL source and buffers. */
    void close() {
        stopped = true;
        decoder.interrupt();
        if (source >= 0) {
            try {
                if (AL10.alIsSource(source)) {
                    AL10.alSourceStop(source);
                    int processed = AL10.alGetSourcei(source, AL10.AL_BUFFERS_PROCESSED);
                    while (processed-- > 0) {
                        AL10.alDeleteBuffers(AL10.alSourceUnqueueBuffers(source));
                    }
                    AL10.alDeleteSources(source);
                }
            } catch (RuntimeException ignored) {
                // The context is already gone; there is nothing left to free.
            }
            AL10.alGetError();
            source = -1;
        }
        queuedBuffers.clear();
        queuedLevels.clear();
        chunks.clear();
    }
}
