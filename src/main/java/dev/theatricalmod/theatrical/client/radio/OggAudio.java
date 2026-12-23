/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.radio;

import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import paulscode.sound.SoundBuffer;
import paulscode.sound.codecs.CodecJOrbis;

import javax.sound.sampled.AudioFormat;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;

/**
 * Ogg Vorbis recordings, decoded with the decoder Minecraft itself comes with.
 */
@SideOnly(Side.CLIENT)
final class OggAudio {

    /** The longest an Ogg page can be, so the last one starts within this of the end. */
    private static final int MAX_PAGE = 65307;

    /** Takes the audio as it is decoded: 16-bit, both channels as one. False to stop. */
    interface Sink {
        boolean add(int sample, int rate) throws InterruptedException;
    }

    private OggAudio() {
    }

    static boolean isOgg(File file) {
        byte[] head = new byte[4];
        try (InputStream in = new FileInputStream(file)) {
            return in.read(head) == 4 && head[0] == 'O' && head[1] == 'g' && head[2] == 'g' && head[3] == 'S';
        } catch (IOException e) {
            return false;
        }
    }

    /** Its length: the last page says how many samples have gone by, the first how many there are a second. */
    static long lengthMs(File file) throws IOException {
        try (RandomAccessFile in = new RandomAccessFile(file, "r")) {
            byte[] head = new byte[(int) Math.min(256, in.length())];
            in.readFully(head);
            int at = find(head, new byte[]{1, 'v', 'o', 'r', 'b', 'i', 's'}, 0);
            if (at < 0 || at + 16 > head.length) {
                throw new IOException("that OGG file is not Vorbis audio");
            }
            long rate = little(head, at + 12, 4);
            byte[] end = new byte[(int) Math.min(MAX_PAGE, in.length())];
            in.seek(in.length() - end.length);
            in.readFully(end);
            long samples = -1L;
            byte[] page = {'O', 'g', 'g', 'S'};
            for (int i = find(end, page, 0); i >= 0 && i + 14 <= end.length; i = find(end, page, i + 1)) {
                long position = little(end, i + 6, 8);
                samples = Math.max(samples, position);
            }
            if (rate <= 0L || samples <= 0L) {
                throw new IOException("that OGG file is damaged");
            }
            return samples * 1000L / rate;
        }
    }

    private static int find(byte[] in, byte[] what, int from) {
        outer:
        for (int i = from; i + what.length <= in.length; i++) {
            for (int j = 0; j < what.length; j++) {
                if (in[i + j] != what[j]) {
                    continue outer;
                }
            }
            return i;
        }
        return -1;
    }

    private static long little(byte[] in, int at, int bytes) {
        long value = 0L;
        for (int i = bytes - 1; i >= 0; i--) {
            value = value << 8 | in[at + i] & 0xFF;
        }
        return value;
    }

    /** Decodes from {@code skipMs} on until the end, or until the sink has had enough. */
    static void decode(File file, long skipMs, Sink sink) throws Exception {
        CodecJOrbis codec = new CodecJOrbis();
        try {
            if (!codec.initialize(file.toURI().toURL())) {
                throw new IOException("the OGG file could not be read");
            }
            long skip = -1L;
            SoundBuffer buffer;
            while ((buffer = codec.read()) != null && buffer.audioData != null) {
                AudioFormat format = buffer.audioFormat;
                int channels = format.getChannels();
                int rate = (int) format.getSampleRate();
                if (skip < 0L) {
                    skip = skipMs * rate / 1000L;
                }
                byte[] pcm = buffer.audioData;
                int frame = 2 * channels;
                int frames = pcm.length / frame;
                int first = (int) Math.min(skip, frames);
                skip -= first;
                for (int i = first * frame; i + frame <= pcm.length; i += frame) {
                    int sum = 0;
                    for (int c = 0; c < channels; c++) {
                        sum += (short) ((pcm[i + 2 * c] & 0xFF) | (pcm[i + 2 * c + 1] << 8));
                    }
                    if (!sink.add(sum / channels, rate)) {
                        return;
                    }
                }
                if (codec.endOfStream()) {
                    return;
                }
            }
        } finally {
            codec.cleanup();
        }
    }
}
