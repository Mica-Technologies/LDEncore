/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.radio;

import dev.theatricalmod.theatrical.TheatricalConfigHandler;
import dev.theatricalmod.theatrical.TheatricalMod;
import dev.theatricalmod.theatrical.radio.Cart;
import dev.theatricalmod.theatrical.radio.Clip;
import dev.theatricalmod.theatrical.radio.LiveStreams;
import javazoom.jl.decoder.Bitstream;
import javazoom.jl.decoder.BitstreamException;
import javazoom.jl.decoder.Header;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.IResource;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.UnsupportedAudioFileException;
import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

/**
 * Downloaded radio tracks, kept on disk under {@code <game dir>/theatrical/radio-cache} so a
 * track is fetched once rather than every time it comes round on the log. The least recently
 * played files go first when the cache passes its configured size.
 *
 * Called from the decoder threads only, never the client thread: a download can take seconds.
 */
@SideOnly(Side.CLIENT)
public final class RadioCache {

    /** A generic client name; the request carries nothing about the player. */
    private static final String USER_AGENT = "LDEncore-Radio/1.0";
    private static final long RETRY_AFTER_FAILURE_MS = 60_000L;
    private static final Map<String, Long> FAILED = new ConcurrentHashMap<>();
    private static final Object LOCK = new Object();
    private static final Object SPEECH_LOCK = new Object();
    /** Most of a recording at an address someone typed in: an hour at a high bit rate. */
    private static final long MAX_CLIP_BYTES = 150L << 20;

    private RadioCache() {
    }

    private static File dir() {
        File dir = new File(Minecraft.getMinecraft().gameDir, "theatrical/radio-cache");
        if (!dir.isDirectory() && !dir.mkdirs()) {
            TheatricalMod.LOGGER.warn("Could not create the radio cache at {}", dir);
        }
        return dir;
    }

    /**
     * The local file for a track, downloading it first if it is not cached. Throws when it can
     * neither be found nor fetched (and does not try that URL again for a minute).
     */
    public static File fetch(String url, String fileName) throws IOException {
        return fetch(url, fileName, false);
    }

    /** {@code guarded}: an address an operator typed in, opened with {@link LiveNet}'s checks. */
    private static File fetch(String url, String fileName, boolean guarded) throws IOException {
        File file = new File(dir(), fileName.replaceAll("[^A-Za-z0-9._-]", "_"));
        synchronized (LOCK) {
            if (file.isFile() && file.length() > 0) {
                if (looksLikeAudio(file)) {
                    file.setLastModified(System.currentTimeMillis());
                    return file;
                }
                // Not audio (an error page saved by an earlier version, or a damaged file): fetch again.
                TheatricalMod.LOGGER.warn("Radio: {} in the cache is not audio; downloading it again", file.getName());
                file.delete();
            }
            Long failedAt = FAILED.get(url);
            if (failedAt != null && System.currentTimeMillis() - failedAt < RETRY_AFTER_FAILURE_MS) {
                throw new IOException("recently failed: " + url);
            }
            File part = new File(file.getPath() + ".part");
            try {
                download(url, part, guarded);
                if (!looksLikeAudio(part)) {
                    throw new IOException("not an MP3 or OGG: " + url);
                }
                if (file.exists() && !file.delete()) {
                    throw new IOException("could not replace " + file);
                }
                if (!part.renameTo(file)) {
                    throw new IOException("could not move " + part + " into place");
                }
            } catch (IOException e) {
                FAILED.put(url, System.currentTimeMillis());
                part.delete();
                throw e;
            }
            prune(file);
            return file;
        }
    }

    /**
     * The local file for one of a station's own clips: its recording, downloaded, or its spoken
     * line, synthesized once and kept as a WAV so the voice engine need not start every session.
     */
    static File fetchClip(Clip clip, BooleanSupplier stopped) throws IOException, InterruptedException {
        if (!clip.isSpeech()) {
            return LiveStreams.isPackFile(clip.url) ? fromPack(clip) : fetch(clip.url, clipName(clip.audioKey(), ".mp3"), true);
        }
        File file = new File(dir(), clipName(clip.audioKey(), ".wav"));
        synchronized (SPEECH_LOCK) {
            if (file.isFile() && file.length() > 44) {
                file.setLastModified(System.currentTimeMillis());
                return file;
            }
            File part = new File(file.getPath() + ".part");
            try (AudioInputStream audio = SpeechBridge.synthesize(clip.speech, clip.voice, stopped)) {
                AudioSystem.write(audio, AudioFileFormat.Type.WAVE, part);
            } catch (IOException e) {
                part.delete();
                throw e;
            }
            if (file.exists() && !file.delete() || !part.renameTo(file)) {
                throw new IOException("could not move " + part + " into place");
            }
        }
        prune(file);
        return file;
    }

    /**
     * A recording from a resource pack, copied out so the decoder can join it anywhere. A listener
     * without the pack hears nothing.
     */
    private static File fromPack(Clip clip) throws IOException {
        File file = new File(dir(), clipName(clip.audioKey(), ".mp3"));
        synchronized (LOCK) {
            byte[] data = readPack(clip.url, MAX_CLIP_BYTES);
            if (file.isFile() && file.length() == data.length) {
                file.setLastModified(System.currentTimeMillis());
                return file;
            }
            Files.write(file.toPath(), data);
        }
        prune(file);
        return file;
    }

    /** A file from the resource packs this game has on. */
    static byte[] readPack(String name, long most) throws IOException {
        try (IResource resource = Minecraft.getMinecraft().getResourceManager().getResource(new ResourceLocation(name));
             InputStream in = resource.getInputStream()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] part = new byte[16384];
            int n;
            while ((n = in.read(part)) > 0) {
                out.write(part, 0, n);
                if (out.size() > most) {
                    throw new IOException("larger than " + (most >> 20) + " MB");
                }
            }
            return out.toByteArray();
        } catch (FileNotFoundException e) {
            throw new IOException("no file " + name + " in your resource packs");
        }
    }

    /**
     * Downloads a recording an operator is adding, whatever is cached for its address, and returns
     * its length in milliseconds. It is kept under its address and length, so a file replaced at
     * the same address and added again is a new one to every listener.
     */
    static long addRecording(String url) throws IOException {
        File part = File.createTempFile("adding", ".part", dir());
        try {
            if (LiveStreams.isPackFile(url)) {
                Files.write(part.toPath(), readPack(url, MAX_CLIP_BYTES));
            } else {
                download(url, part, true);
            }
            long ms = OggAudio.isOgg(part) ? OggAudio.lengthMs(part) : looksLikeAudio(part) ? mp3Ms(part) : 0L;
            if (ms <= 0L) {
                throw new IOException("that is not an MP3 or OGG file");
            }
            if (ms > Cart.MAX_RECORDING_MS) {
                throw new IOException("longer than an hour");
            }
            File file = new File(dir(), clipName(Clip.recording("", url, ms).audioKey(), ".mp3"));
            synchronized (LOCK) {
                FAILED.remove(url);
                if (!file.exists() && !part.renameTo(file)) {
                    throw new IOException("could not move " + part + " into place");
                }
            }
            return ms;
        } finally {
            part.delete();
        }
    }

    /** The name in the cache. Recordings are all ".mp3" there; what a file is, its first bytes tell. */
    private static String clipName(String key, String extension) {
        return "clip_" + UUID.nameUUIDFromBytes(key.getBytes(StandardCharsets.UTF_8)) + extension;
    }

    /** An MP3's length, from its frame headers; right for variable bit rates too. */
    static long mp3Ms(File file) throws IOException {
        double ms = 0D;
        try (InputStream in = new BufferedInputStream(new FileInputStream(file), 65536)) {
            Bitstream frames = new Bitstream(in);
            Header header;
            while ((header = frames.readFrame()) != null) {
                ms += header.ms_per_frame();
                frames.closeFrame();
            }
        } catch (BitstreamException e) {
            throw new IOException("not a readable MP3", e);
        }
        return Math.round(ms);
    }

    static long wavMs(File file) throws IOException {
        try (AudioInputStream in = AudioSystem.getAudioInputStream(file)) {
            return Math.round(in.getFrameLength() * 1000D / in.getFormat().getFrameRate());
        } catch (UnsupportedAudioFileException e) {
            throw new IOException("not a readable WAV", e);
        }
    }

    private static HttpURLConnection connect(String url) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) new URL(url).openConnection();
        connection.setRequestProperty("User-Agent", USER_AGENT);
        connection.setConnectTimeout(10_000);
        connection.setReadTimeout(20_000);
        connection.setInstanceFollowRedirects(true);
        int status = connection.getResponseCode();
        if (status != HttpURLConnection.HTTP_OK) {
            connection.disconnect();
            throw new IOException("HTTP " + status + " from " + url);
        }
        return connection;
    }

    private static void download(String url, File to, boolean guarded) throws IOException {
        HttpURLConnection connection = guarded ? LiveNet.open(url, false) : connect(url);
        // A login page, a proxy's block page or a CDN challenge can all come back as 200.
        String type = connection.getContentType();
        if (type != null && type.toLowerCase(java.util.Locale.ROOT).startsWith("text/")) {
            connection.disconnect();
            throw new IOException("got " + type + " instead of audio from " + url);
        }
        long expected = connection.getContentLengthLong();
        long written = 0L;
        try (InputStream in = connection.getInputStream(); OutputStream out = new FileOutputStream(to)) {
            byte[] buffer = new byte[16384];
            int n;
            while ((n = in.read(buffer)) > 0) {
                out.write(buffer, 0, n);
                written += n;
                if (guarded && written > MAX_CLIP_BYTES) {
                    throw new IOException("larger than " + (MAX_CLIP_BYTES >> 20) + " MB");
                }
            }
        } finally {
            connection.disconnect();
        }
        if (expected >= 0 && written != expected) {
            throw new IOException("download cut short (" + written + " of " + expected + " bytes) from " + url);
        }
    }

    /** Whether a file starts the way an OGG or an MP3 does: an ID3 tag, or an MPEG audio frame header. */
    static boolean looksLikeAudio(File file) {
        byte[] head = new byte[3];
        try (InputStream in = new FileInputStream(file)) {
            if (in.read(head) != 3) {
                return false;
            }
        } catch (IOException e) {
            return false;
        }
        boolean id3 = head[0] == 'I' && head[1] == 'D' && head[2] == '3';
        boolean frame = (head[0] & 0xFF) == 0xFF && (head[1] & 0xE0) == 0xE0;
        return id3 || frame || head[0] == 'O' && head[1] == 'g' && head[2] == 'g';
    }

    /** Deletes the least recently played files until the cache fits, never the one just fetched. */
    private static void prune(File keep) {
        File[] files = dir().listFiles((d, name) -> name.endsWith(".mp3") || name.endsWith(".wav"));
        if (files == null) {
            return;
        }
        long limit = TheatricalConfigHandler.RADIO.cacheMegabytes * 1024L * 1024L;
        long total = 0L;
        for (File f : files) {
            total += f.length();
        }
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        for (File f : files) {
            if (total <= limit) {
                break;
            }
            if (!f.equals(keep)) {
                long length = f.length();
                if (f.delete()) {
                    total -= length;
                }
            }
        }
    }
}
