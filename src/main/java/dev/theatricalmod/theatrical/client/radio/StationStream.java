/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.radio;

import dev.theatricalmod.theatrical.TheatricalMod;
import dev.theatricalmod.theatrical.radio.Clip;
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

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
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
 * The source is one of the radio's reserved ones ({@link RadioSources}), handed back when the
 * stream closes. It is never touched once the sound system has been restarted under it: OpenAL
 * reuses source names, so the old name may by then be one of the game's own sources.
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
    @javax.annotation.Nullable
    private volatile LiveInput live;
    private int source;
    private final int sourceGeneration;
    private boolean paused = false;
    private ShortBuffer upload = BufferUtils.createShortBuffer(CHUNK_SAMPLES);

    StationStream(StationProgram program, LongSupplier worldTime, int source) {
        this.key = program.streamKey();
        this.program = program;
        this.source = source;
        this.sourceGeneration = RadioSources.generation();
        this.decoder = new Thread(() -> decode(worldTime), "LDEncore radio " + program.callSign);
        this.decoder.setDaemon(true);
        this.decoder.setPriority(Thread.NORM_PRIORITY - 1);
        this.decoder.start();
    }

    /** Mixes decoded PCM to mono and hands it over in chunks. Decoder thread only. */
    private final class Mono {
        private short[] out = new short[CHUNK_SAMPLES];
        private int filled = 0;
        private int rate = 44100;
        private double sumSquares = 0D;

        /** False once the stream has been stopped. */
        boolean add(int sample, int sampleRate) throws InterruptedException {
            if (sampleRate != rate && filled > 0 && !flush()) {
                return false;
            }
            rate = sampleRate;
            out[filled++] = (short) sample;
            sumSquares += (double) sample * sample;
            return filled < CHUNK_SAMPLES || flush();
        }

        boolean flush() throws InterruptedException {
            if (filled == 0) {
                return !stopped;
            }
            float level = (float) Math.sqrt(sumSquares / filled) / 32768F;
            boolean ok = offer(new Chunk(out, filled, rate, level));
            out = new short[CHUNK_SAMPLES];
            filled = 0;
            sumSquares = 0D;
            return ok;
        }
    }

    private void decode(LongSupplier worldTime) {
        try {
            if (program.isLive()) {
                decodeLive();
            } else if (program.clip != null) {
                decodeClip(program.clip, worldTime);
            } else {
                decodeTrack(worldTime);
            }
        } catch (Exception | LinkageError e) {
            if (!stopped) {
                TheatricalMod.LOGGER.warn("Radio: could not play {} on {}: {}", program.title(), program.callSign, e.toString());
            }
        } finally {
            finished = true;
        }
    }

    private void decodeTrack(LongSupplier worldTime) throws Exception {
        RadioCatalog.Track track = program.getTrack();
        if (track == null) {
            return;
        }
        File file = RadioCache.fetch(RadioCatalog.get().urlFor(track), track.file);
        if (stopped) {
            return;
        }
        try (InputStream in = new BufferedInputStream(new FileInputStream(file), 65536)) {
            // Join the station where it is now, worked out after the download, not before.
            decodeMp3(in, program.positionMs(worldTime.getAsLong(), 0F));
        }
    }

    /** One of the station's own recordings, or a spoken line. */
    private void decodeClip(Clip clip, LongSupplier worldTime) throws Exception {
        if (clip.isSpeech() && !SpeechBridge.isAvailable()) {
            // No voice in this game: the radio shows the words and stays quiet for them.
            return;
        }
        File file = RadioCache.fetchClip(clip, () -> stopped);
        if (stopped) {
            return;
        }
        long position = program.positionMs(worldTime.getAsLong(), 0F);
        if (clip.isSpeech()) {
            try (AudioInputStream in = AudioSystem.getAudioInputStream(file)) {
                decodeWav(in, position);
            }
            return;
        }
        if (OggAudio.isOgg(file)) {
            Mono mono = new Mono();
            OggAudio.decode(file, position, (sample, rate) -> !stopped && mono.add(sample, rate));
            if (!stopped) {
                mono.flush();
            }
            return;
        }
        try (InputStream in = new BufferedInputStream(new FileInputStream(file), 65536)) {
            decodeMp3(in, position);
        }
    }

    /** 16-bit PCM, as the voice engine makes it; its rate differs from voice to voice. */
    private void decodeWav(AudioInputStream in, long skipMs) throws Exception {
        AudioFormat format = in.getFormat();
        if (format.getSampleSizeInBits() != 16) {
            throw new java.io.IOException("unexpected speech format " + format);
        }
        int rate = Math.round(format.getSampleRate());
        int frame = format.getFrameSize();
        int low = format.isBigEndian() ? 1 : 0;
        long skip = skipMs * rate / 1000L * frame;
        long n;
        while (skip > 0 && (n = in.skip(skip)) > 0) {
            skip -= n;
        }
        Mono mono = new Mono();
        byte[] pcm = new byte[frame * 1024];
        int read;
        while (!stopped && (read = in.read(pcm)) > 0) {
            for (int i = 0; i + frame <= read; i += frame) {
                if (!mono.add((short) ((pcm[i + low] & 0xFF) | (pcm[i + 1 - low] << 8)), rate)) {
                    return;
                }
            }
        }
        if (!stopped) {
            mono.flush();
        }
    }

    /** A live stream: no position to join at, and it ends only when the station leaves it. */
    private void decodeLive() throws Exception {
        LiveInput input = LiveInput.open(program.liveUrl, () -> stopped);
        live = input;
        try {
            BufferedInputStream in = new BufferedInputStream(input.audio, 65536);
            if (isAdts(in)) {
                decodeAac(in);
            } else {
                decodeMp3(in, 0L);
            }
        } finally {
            input.close();
        }
    }

    /** Whether the stream's first audio frame is AAC in ADTS framing (else it is taken as MP3). */
    private static boolean isAdts(BufferedInputStream in) throws java.io.IOException {
        in.mark(65536);
        try {
            // HLS packed-audio segments open with an ID3 tag (the segment's timestamp); step over
            // it by its own size, so nothing inside it can be taken for a frame header.
            byte[] id3 = new byte[10];
            int read = 0;
            int got = in.read(id3, 0, 10);
            if (got == 10 && id3[0] == 'I' && id3[1] == 'D' && id3[2] == '3') {
                int size = ((id3[6] & 0x7F) << 21) | ((id3[7] & 0x7F) << 14) | ((id3[8] & 0x7F) << 7) | (id3[9] & 0x7F);
                if (size > 60000) {
                    return false;
                }
                read = 10 + (int) in.skip(size);
            } else {
                in.reset();
                in.mark(65536);
            }
            int b0 = in.read();
            read++;
            while (b0 >= 0 && read < 65000) {
                int b1 = in.read();
                read++;
                if (b1 < 0) {
                    return false;
                }
                if (b0 == 0xFF && (b1 & 0xE0) == 0xE0) {
                    // Layer bits 00 are ADTS; anything else is an MPEG audio frame.
                    return (b1 & 0x06) == 0;
                }
                b0 = b1;
            }
            return false;
        } finally {
            in.reset();
        }
    }

    private void decodeMp3(InputStream in, long skipMs) throws Exception {
        JLayerTables.install();
        Bitstream bitstream = new Bitstream(in);
        Decoder mp3 = new Decoder();
        double skipped = 0D;
        Header header;
        while (!stopped && skipped < skipMs && (header = bitstream.readFrame()) != null) {
            skipped += header.ms_per_frame();
            bitstream.closeFrame();
        }
        Mono mono = new Mono();
        while (!stopped && (header = bitstream.readFrame()) != null) {
            SampleBuffer decoded;
            try {
                decoded = (SampleBuffer) mp3.decodeFrame(header, bitstream);
            } catch (Exception e) {
                // A damaged frame: skip it rather than end the track.
                bitstream.closeFrame();
                continue;
            }
            int rate = decoded.getSampleFrequency();
            int channels = decoded.getChannelCount();
            short[] pcm = decoded.getBuffer();
            int length = decoded.getBufferLength();
            for (int i = 0; i + channels - 1 < length; i += channels) {
                if (!mono.add(channels == 2 ? (pcm[i] + pcm[i + 1]) / 2 : pcm[i], rate)) {
                    return;
                }
            }
            bitstream.closeFrame();
        }
        if (!stopped) {
            mono.flush();
        }
        bitstream.close();
    }

    private void decodeAac(InputStream in) throws Exception {
        AdtsReader reader = new AdtsReader(in);
        Mono mono = new Mono();
        byte[] pcm;
        while (!stopped && (pcm = reader.next()) != null) {
            int channels = reader.channels;
            int frameBytes = 2 * channels;
            for (int i = 0; i + frameBytes - 1 < pcm.length; i += frameBytes) {
                int left = (short) ((pcm[i] & 0xFF) | (pcm[i + 1] << 8));
                int sample = left;
                if (channels >= 2) {
                    int right = (short) ((pcm[i + 2] & 0xFF) | (pcm[i + 3] << 8));
                    sample = (left + right) / 2;
                }
                if (!mono.add(sample, reader.rate)) {
                    return;
                }
            }
        }
        if (!stopped) {
            mono.flush();
        }
    }

    /** The live stream's "now playing" text, or "" (a track, or a stream that sends none). */
    String streamTitle() {
        LiveInput input = live;
        return input == null ? "" : input.title;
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

    /** The gain of the last tick, for the engine to ease from. Client thread. */
    float lastGain;

    /**
     * Client thread, once a tick: hands decoded audio to OpenAL and places and levels the source.
     * Returns false when the stream can no longer play (the sound system was restarted under it).
     */
    boolean update(double x, double y, double z, float gain, boolean gamePaused) {
        if (!ownsSource()) {
            source = -1;
            return false;
        }
        try {
            int processed = AL10.alGetSourcei(source, AL10.AL_BUFFERS_PROCESSED);
            while (processed-- > 0 && !queuedBuffers.isEmpty()) {
                int buffer = AL10.alSourceUnqueueBuffers(source);
                if (buffer != 0) {
                    AL10.alDeleteBuffers(buffer);
                }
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

    /** Whether it has audio to play, rather than still fetching it. */
    boolean isSounding() {
        return !queuedBuffers.isEmpty();
    }

    /** Whether the track has played to its end. */
    boolean isDone() {
        return finished && chunks.isEmpty() && queuedBuffers.isEmpty();
    }

    /** Whether the source is still the one this stream was given, in the sound system it came from. */
    private boolean ownsSource() {
        return source >= 0 && sourceGeneration == RadioSources.generation();
    }

    /**
     * Client thread: stops the decoder, frees the buffers and hands the source back for the next
     * stream. The source itself is kept, not deleted, so it cannot be lost to another mod.
     */
    void close() {
        stopped = true;
        decoder.interrupt();
        LiveInput input = live;
        if (input != null) {
            // Unblocks a decoder waiting on the network.
            input.close();
        }
        if (ownsSource()) {
            try {
                AL10.alSourceStop(source);
                // Detaching the queue works in every state, including a source that never started
                // (stopping one of those leaves its buffers queued and unprocessed).
                AL10.alSourcei(source, AL10.AL_BUFFER, 0);
                for (int buffer : queuedBuffers) {
                    AL10.alDeleteBuffers(buffer);
                }
                RadioSources.release(source, sourceGeneration);
            } catch (RuntimeException ignored) {
                // The context went away mid-call; the pool forgets it on the next tick.
            }
        }
        source = -1;
        queuedBuffers.clear();
        queuedLevels.clear();
        chunks.clear();
    }
}
