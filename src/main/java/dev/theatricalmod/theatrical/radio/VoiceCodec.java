/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.radio;

/**
 * How voice travels from a studio's microphone: 16 kHz mono in IMA ADPCM, four bits a sample.
 *
 * A frame is 50 ms and stands alone: it opens with the first sample and the step it was coded at,
 * so a lost frame costs its own 50 ms and nothing after it.
 */
public final class VoiceCodec {

    public static final int SAMPLE_RATE = 16_000;
    public static final int FRAME_SAMPLES = SAMPLE_RATE / 20;
    private static final int HEADER = 3;
    public static final int FRAME_BYTES = HEADER + FRAME_SAMPLES / 2;

    private static final int[] INDEX_STEP = {-1, -1, -1, -1, 2, 4, 6, 8};
    private static final int[] STEPS = {
            7, 8, 9, 10, 11, 12, 13, 14, 16, 17, 19, 21, 23, 25, 28, 31, 34, 37, 41, 45, 50, 55, 60, 66, 73, 80, 88, 97, 107,
            118, 130, 143, 157, 173, 190, 209, 230, 253, 279, 307, 337, 371, 408, 449, 494, 544, 598, 658, 724, 796, 876, 963,
            1060, 1166, 1282, 1411, 1552, 1707, 1878, 2066, 2272, 2499, 2749, 3024, 3327, 3660, 4026, 4428, 4871, 5358, 5894,
            6484, 7132, 7845, 8630, 9493, 10442, 11487, 12635, 13899, 15289, 16818, 18500, 20350, 22385, 24623, 27086, 29794,
            32767};

    /** The encoder's step, carried from one frame to the next. */
    private int index;

    public static boolean isFrame(byte[] data) {
        return data.length == FRAME_BYTES;
    }

    /** Encodes {@link #FRAME_SAMPLES} samples. */
    public byte[] encode(short[] samples) {
        byte[] out = new byte[FRAME_BYTES];
        int value = samples[0];
        out[0] = (byte) value;
        out[1] = (byte) (value >> 8);
        out[2] = (byte) index;
        for (int i = 0; i < FRAME_SAMPLES; i++) {
            int step = STEPS[index];
            int difference = samples[i] - value;
            int code = difference < 0 ? 8 : 0;
            int left = Math.abs(difference);
            for (int bit = 4, s = step; bit > 0; bit >>= 1, s >>= 1) {
                if (left >= s) {
                    code |= bit;
                    left -= s;
                }
            }
            value = next(value, step, code);
            index = nextIndex(index, code);
            out[HEADER + i / 2] |= (byte) (code << (i % 2 * 4));
        }
        return out;
    }

    /** Decodes one frame; {@link #isFrame} must hold. */
    public static short[] decode(byte[] data) {
        short[] out = new short[FRAME_SAMPLES];
        int value = (short) ((data[0] & 0xFF) | (data[1] << 8));
        int index = Math.max(0, Math.min(STEPS.length - 1, data[2]));
        for (int i = 0; i < FRAME_SAMPLES; i++) {
            int code = (data[HEADER + i / 2] >> (i % 2 * 4)) & 0xF;
            value = next(value, STEPS[index], code);
            index = nextIndex(index, code);
            out[i] = (short) value;
        }
        return out;
    }

    private static int next(int value, int step, int code) {
        int change = step >> 3;
        if ((code & 4) != 0) {
            change += step;
        }
        if ((code & 2) != 0) {
            change += step >> 1;
        }
        if ((code & 1) != 0) {
            change += step >> 2;
        }
        return Math.max(-32768, Math.min(32767, (code & 8) != 0 ? value - change : value + change));
    }

    private static int nextIndex(int index, int code) {
        return Math.max(0, Math.min(STEPS.length - 1, index + INDEX_STEP[code & 7]));
    }
}
