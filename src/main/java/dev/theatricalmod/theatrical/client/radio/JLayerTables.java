/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.radio;

import dev.theatricalmod.theatrical.TheatricalMod;
import javazoom.jl.decoder.Decoder;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.nio.ByteBuffer;

/**
 * Loads JLayer's synthesis window without Java deserialization.
 *
 * JLayer reads the 512-coefficient window its synthesis filter needs from {@code sfd.ser} with an
 * {@code ObjectInputStream}, the first time a decoder runs. Security mods that filter
 * deserialization (PipeBlocker, in packs such as Alto) reject that {@code float[]}, every decoder
 * then fails, and the station is silent. The file is a serialized float array: a fixed header,
 * the element count, then the values as big-endian floats. This reads them directly and hands
 * the table to JLayer, which skips its own loading when the table is already there.
 */
@SideOnly(Side.CLIENT)
final class JLayerTables {

    private static final int COEFFICIENTS = 512;
    private static final int BLOCK = 16;

    private static boolean done = false;

    private JLayerTables() {
    }

    /** Fills the table once, before the first decoder runs. Safe to call from any thread. */
    static synchronized void install() {
        if (done) {
            return;
        }
        done = true;
        try {
            // SynthesisFilter is package-private; the shaded jar relocates its package with Decoder's.
            Class<?> filter = Class.forName(Decoder.class.getPackage().getName() + ".SynthesisFilter", true,
                    Decoder.class.getClassLoader());
            Field d = filter.getDeclaredField("d");
            Field d16 = filter.getDeclaredField("d16");
            d.setAccessible(true);
            d16.setAccessible(true);
            if (d.get(null) != null) {
                return;
            }
            float[] window = readWindow();
            float[][] blocks = new float[COEFFICIENTS / BLOCK][BLOCK];
            for (int i = 0; i < blocks.length; i++) {
                System.arraycopy(window, i * BLOCK, blocks[i], 0, BLOCK);
            }
            // d16 first: the filter only checks d, and must never see d without d16.
            d16.set(null, blocks);
            d.set(null, window);
        } catch (Exception | LinkageError e) {
            TheatricalMod.LOGGER.warn("Radio: could not preload the MP3 decoder's tables, leaving it to load them itself: {}",
                    e.toString());
        }
    }

    private static float[] readWindow() throws IOException {
        byte[] bytes;
        try (InputStream in = Decoder.class.getResourceAsStream("sfd.ser")) {
            if (in == null) {
                throw new IOException("sfd.ser is missing");
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream(2200);
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) > 0) {
                out.write(buffer, 0, read);
            }
            bytes = out.toByteArray();
        }
        int data = bytes.length - COEFFICIENTS * 4;
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        if (data < 4 || (bytes[0] & 0xFF) != 0xAC || (bytes[1] & 0xFF) != 0xED || buffer.getInt(data - 4) != COEFFICIENTS) {
            throw new IOException("sfd.ser is not the 512-value table this expects");
        }
        float[] window = new float[COEFFICIENTS];
        for (int i = 0; i < COEFFICIENTS; i++) {
            window[i] = buffer.getFloat(data + i * 4);
        }
        return window;
    }
}
