/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.radio;

import dev.theatricalmod.theatrical.TheatricalConfigHandler;
import dev.theatricalmod.theatrical.TheatricalMod;
import net.minecraft.client.Minecraft;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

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
        File file = new File(dir(), fileName.replaceAll("[^A-Za-z0-9._-]", "_"));
        synchronized (LOCK) {
            if (file.isFile() && file.length() > 0) {
                if (looksLikeMp3(file)) {
                    file.setLastModified(System.currentTimeMillis());
                    return file;
                }
                // Not audio (an error page saved by an earlier version, or a damaged file): fetch again.
                TheatricalMod.LOGGER.warn("Radio: {} in the cache is not an MP3; downloading it again", file.getName());
                file.delete();
            }
            Long failedAt = FAILED.get(url);
            if (failedAt != null && System.currentTimeMillis() - failedAt < RETRY_AFTER_FAILURE_MS) {
                throw new IOException("recently failed: " + url);
            }
            File part = new File(file.getPath() + ".part");
            try {
                download(url, part);
                if (!looksLikeMp3(part)) {
                    throw new IOException("not an MP3: " + url);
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

    private static void download(String url, File to) throws IOException {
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
            }
        } finally {
            connection.disconnect();
        }
        if (expected >= 0 && written != expected) {
            throw new IOException("download cut short (" + written + " of " + expected + " bytes) from " + url);
        }
    }

    /** Whether a file starts the way an MP3 does: an ID3 tag, or an MPEG audio frame header. */
    static boolean looksLikeMp3(File file) {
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
        return id3 || frame;
    }

    /** Deletes the least recently played files until the cache fits, never the one just fetched. */
    private static void prune(File keep) {
        File[] files = dir().listFiles((d, name) -> name.endsWith(".mp3"));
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
