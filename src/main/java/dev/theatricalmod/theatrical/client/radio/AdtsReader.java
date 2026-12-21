/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.radio;

import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;
import net.sourceforge.jaad.aac.Decoder;
import net.sourceforge.jaad.aac.SampleBuffer;

import javax.annotation.Nullable;
import java.io.IOException;
import java.io.InputStream;

/**
 * Reads AAC frames in ADTS framing from a stream and decodes them with JAAD into 16-bit PCM.
 *
 * Written here rather than using JAAD's own ADTS reader because live streams are not tidy: an HLS
 * segment boundary can leave an ID3 tag or half a frame between two good ones. This reader looks
 * for the next frame header whenever it loses its place, and starts a new decoder whenever the
 * stream's format changes.
 */
@SideOnly(Side.CLIENT)
final class AdtsReader {

    private static final int[] RATES = {96000, 88200, 64000, 48000, 44100, 32000, 24000, 22050, 16000, 12000, 11025, 8000, 7350};

    private final InputStream in;
    private final byte[] header = new byte[7];
    @Nullable
    private Decoder decoder;
    private int config = -1;
    private final SampleBuffer buffer = new SampleBuffer();

    int rate = 44100;
    int channels = 2;

    AdtsReader(InputStream in) {
        this.in = in;
        buffer.setBigEndian(false);
    }

    /**
     * Decodes the next frame; returns its little-endian 16-bit PCM bytes (interleaved), an empty
     * array for a frame that would not decode, or null at the end of the stream.
     */
    @Nullable
    byte[] next() throws IOException {
        if (!sync()) {
            return null;
        }
        boolean crc = (header[1] & 0x01) == 0;
        int profile = (header[2] >> 6) & 0x03;
        int rateIndex = (header[2] >> 2) & 0x0F;
        int channelConfig = ((header[2] & 0x01) << 2) | ((header[3] >> 6) & 0x03);
        int length = ((header[3] & 0x03) << 11) | ((header[4] & 0xFF) << 3) | ((header[5] >> 5) & 0x07);
        int headerLength = crc ? 9 : 7;
        if (crc && !skip(2)) {
            return null;
        }
        byte[] payload = new byte[length - headerLength];
        if (!readFully(payload)) {
            return null;
        }
        int newConfig = (profile << 8) | (rateIndex << 4) | channelConfig;
        if (decoder == null || newConfig != config) {
            // AudioSpecificConfig: object type (profile + 1), sampling index, channel configuration.
            int objectType = profile + 1;
            byte[] asc = {(byte) ((objectType << 3) | (rateIndex >> 1)), (byte) (((rateIndex & 1) << 7) | (channelConfig << 3))};
            decoder = new Decoder(asc);
            config = newConfig;
        }
        try {
            decoder.decodeFrame(payload, buffer);
        } catch (Exception e) {
            return new byte[0];
        }
        rate = buffer.getSampleRate() > 0 ? buffer.getSampleRate() : RATES[Math.min(rateIndex, RATES.length - 1)];
        channels = Math.max(1, buffer.getChannels());
        return buffer.getData();
    }

    /** Reads up to and including the next plausible frame header into {@link #header}. */
    private boolean sync() throws IOException {
        int b0 = in.read();
        while (b0 >= 0) {
            int b1 = in.read();
            if (b1 < 0) {
                return false;
            }
            // 12 sync bits, then layer 00.
            if (b0 == 0xFF && (b1 & 0xF6) == 0xF0) {
                header[0] = (byte) b0;
                header[1] = (byte) b1;
                byte[] rest = new byte[5];
                if (!readFully(rest)) {
                    return false;
                }
                System.arraycopy(rest, 0, header, 2, 5);
                int rateIndex = (header[2] >> 2) & 0x0F;
                int length = ((header[3] & 0x03) << 11) | ((header[4] & 0xFF) << 3) | ((header[5] >> 5) & 0x07);
                if (rateIndex < RATES.length && length > 9) {
                    return true;
                }
                // Not a header after all: carry on looking after these two bytes.
                b0 = rest[4] & 0xFF;
                continue;
            }
            b0 = b1;
        }
        return false;
    }

    private boolean skip(int n) throws IOException {
        for (int i = 0; i < n; i++) {
            if (in.read() < 0) {
                return false;
            }
        }
        return true;
    }

    private boolean readFully(byte[] b) throws IOException {
        int got = 0;
        while (got < b.length) {
            int n = in.read(b, got, b.length - got);
            if (n < 0) {
                return false;
            }
            got += n;
        }
        return true;
    }
}
