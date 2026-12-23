/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.radio;

import net.minecraftforge.fml.common.Loader;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

/**
 * Whether spoken Legal IDs can work here. LDEncore has no voice of its own: it borrows City Super
 * Mod's Text to Speech module when that is installed, and a station without it skips its spoken
 * IDs rather than going silent for them.
 *
 * Safe on a dedicated server, which has to know because it runs the log. CSM's speech class is
 * client-only and must not be loaded there, so an older CSM, whose class cannot hand over audio,
 * is told apart by looking for the method's name in the class file.
 */
public final class SpeechSupport {

    public static final String SPEECH_CLASS = "com.micatechnologies.minecraft.csm.codeutils.CsmTts";
    public static final String METHOD = "synthesize";
    private static final String MODULE = "csm_tts";

    private static Boolean available;

    private SpeechSupport() {
    }

    public static boolean isAvailable() {
        if (available == null) {
            available = Loader.isModLoaded(MODULE) && classMentions(METHOD);
        }
        return available;
    }

    private static boolean classMentions(String word) {
        String path = "/" + SPEECH_CLASS.replace('.', '/') + ".class";
        try (InputStream in = SpeechSupport.class.getResourceAsStream(path)) {
            if (in == null) {
                return false;
            }
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            byte[] buffer = new byte[4096];
            int n;
            while ((n = in.read(buffer)) > 0) {
                bytes.write(buffer, 0, n);
            }
            return new String(bytes.toByteArray(), StandardCharsets.ISO_8859_1).contains(word);
        } catch (java.io.IOException e) {
            return false;
        }
    }
}
