/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.radio;

import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;

/**
 * A live stream's audio, whatever it is wrapped in: a plain Shoutcast/Icecast stream (with the
 * in-stream "now playing" titles taken out), an .m3u or .pls playlist pointing at one, or an HLS
 * (.m3u8) playlist of segments, MPEG-TS or packed audio. What comes out of {@link #audio} is the
 * bare MP3 or AAC (ADTS) frames, back to back, for the decoder to sniff.
 *
 * Runs on a stream's decoder thread; everything here blocks.
 */
@SideOnly(Side.CLIENT)
final class LiveInput implements Closeable {

    private static final int MAX_TEXT = 256 * 1024;
    private static final int MAX_SEGMENT = 16 * 1024 * 1024;

    final InputStream audio;
    private final Closeable onClose;
    /** The stream's latest "now playing" text, or "". */
    volatile String title = "";

    private LiveInput(InputStream audio, Closeable onClose) {
        this.audio = audio;
        this.onClose = onClose;
    }

    @Override
    public void close() {
        try {
            onClose.close();
        } catch (IOException ignored) {
            // Closing a stream that is already gone.
        }
    }

    static LiveInput open(String address, BooleanSupplier stopped) throws IOException {
        return open(new URL(address), stopped, 0);
    }

    private static LiveInput open(URL url, BooleanSupplier stopped, int depth) throws IOException {
        if (depth > 3) {
            throw new IOException("playlists nested too deep");
        }
        HttpURLConnection connection = LiveNet.open(url.toString(), true);
        URL at = connection.getURL();
        String type = lower(connection.getContentType());
        String path = lower(at.getPath());
        if (type.contains("mpegurl") || path.endsWith(".m3u8") || path.endsWith(".m3u")) {
            String text = readText(connection);
            if (text.contains("#EXT-X-")) {
                HlsStream hls = new HlsStream(at, text, stopped);
                return new LiveInput(hls, hls);
            }
            return open(firstEntry(at, text, false), stopped, depth + 1);
        }
        if (type.contains("scpls") || path.endsWith(".pls")) {
            return open(firstEntry(at, readText(connection), true), stopped, depth + 1);
        }
        if (type.startsWith("text/") || type.contains("html") || type.contains("xml") || type.contains("json")) {
            connection.disconnect();
            throw new IOException("got " + type + " instead of audio");
        }
        InputStream body = connection.getInputStream();
        int metaInt = parseInt(connection.getHeaderField("icy-metaint"));
        if (metaInt > 0) {
            IcyStream icy = new IcyStream(body, metaInt);
            LiveInput input = new LiveInput(icy, connection::disconnect);
            icy.owner = input;
            return input;
        }
        return new LiveInput(body, connection::disconnect);
    }

    // --- Playlists ---

    private static URL firstEntry(URL base, String text, boolean pls) throws IOException {
        for (String raw : text.split("\r?\n")) {
            String line = raw.trim();
            if (pls) {
                int eq = line.indexOf('=');
                if (eq > 0 && lower(line.substring(0, eq)).startsWith("file")) {
                    return new URL(base, line.substring(eq + 1).trim());
                }
            } else if (!line.isEmpty() && !line.startsWith("#")) {
                return new URL(base, line);
            }
        }
        throw new IOException("the playlist lists no stream");
    }

    private static String readText(HttpURLConnection connection) throws IOException {
        try (InputStream in = connection.getInputStream()) {
            return new String(readAll(in, MAX_TEXT), StandardCharsets.UTF_8);
        } finally {
            connection.disconnect();
        }
    }

    private static byte[] readAll(InputStream in, int limit) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[16384];
        int n;
        while ((n = in.read(buffer)) > 0) {
            out.write(buffer, 0, n);
            if (out.size() > limit) {
                throw new IOException("response too large");
            }
        }
        return out.toByteArray();
    }

    private static byte[] fetch(URL url, int limit) throws IOException {
        HttpURLConnection connection = LiveNet.open(url.toString(), false);
        try (InputStream in = connection.getInputStream()) {
            return readAll(in, limit);
        } finally {
            connection.disconnect();
        }
    }

    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT);
    }

    private static int parseInt(String s) {
        try {
            return s == null ? 0 : Integer.parseInt(s.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // --- Shoutcast/Icecast in-stream titles ---

    /** Takes the metadata blocks out of an ICY stream, keeping the StreamTitle. */
    private static final class IcyStream extends InputStream {
        private final InputStream in;
        private final int metaInt;
        private int untilMeta;
        LiveInput owner;

        IcyStream(InputStream in, int metaInt) {
            this.in = in;
            this.metaInt = metaInt;
            this.untilMeta = metaInt;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) <= 0 ? -1 : one[0] & 0xFF;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            if (untilMeta == 0) {
                readMeta();
            }
            int n = in.read(b, off, Math.min(len, untilMeta));
            if (n > 0) {
                untilMeta -= n;
            }
            return n;
        }

        private void readMeta() throws IOException {
            int length = in.read();
            if (length < 0) {
                return;
            }
            byte[] meta = new byte[length * 16];
            int got = 0;
            while (got < meta.length) {
                int n = in.read(meta, got, meta.length - got);
                if (n < 0) {
                    break;
                }
                got += n;
            }
            untilMeta = metaInt;
            if (length > 0 && owner != null) {
                String text = new String(meta, 0, got, StandardCharsets.UTF_8);
                int start = text.indexOf("StreamTitle='");
                if (start >= 0) {
                    int end = text.indexOf("';", start + 13);
                    owner.title = clean(text.substring(start + 13, end < 0 ? text.length() : end));
                }
            }
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }

    static String clean(String text) {
        String t = text.replaceAll("[\\p{Cntrl}\u0000]", "").trim();
        return t.length() > 120 ? t.substring(0, 120) : t;
    }

    // --- HLS ---

    /** Plays an HLS playlist: follows the live edge, segment by segment, as one stream of audio frames. */
    private static final class HlsStream extends InputStream implements Closeable {
        private final BooleanSupplier stopped;
        private URL playlist;
        private final Deque<URL> queue = new ArrayDeque<>();
        private long nextSequence = -1L;
        private double targetSeconds = 6D;
        private boolean ended;
        private long lastRefresh;
        private InputStream current = new ByteArrayInputStream(new byte[0]);
        private final TsDemux ts = new TsDemux();
        private volatile boolean closed;

        HlsStream(URL url, String text, BooleanSupplier stopped) throws IOException {
            this.stopped = stopped;
            this.playlist = url;
            if (text.contains("#EXT-X-STREAM-INF") || text.contains("#EXT-X-MEDIA:")) {
                this.playlist = pickVariant(url, text);
                text = new String(fetch(playlist, MAX_TEXT), StandardCharsets.UTF_8);
            }
            readMedia(text, true);
            lastRefresh = System.currentTimeMillis();
        }

        /** An audio-only rendition if the master lists one, else the lowest-bandwidth variant. */
        private static URL pickVariant(URL base, String text) throws IOException {
            String[] lines = text.split("\r?\n");
            for (String line : lines) {
                if (line.startsWith("#EXT-X-MEDIA:") && line.contains("TYPE=AUDIO")) {
                    String uri = attribute(line, "URI");
                    if (uri != null) {
                        return new URL(base, uri);
                    }
                }
            }
            URL best = null;
            long bestBandwidth = Long.MAX_VALUE;
            for (int i = 0; i < lines.length; i++) {
                if (lines[i].startsWith("#EXT-X-STREAM-INF")) {
                    String bw = attribute(lines[i], "BANDWIDTH");
                    long bandwidth = bw == null ? Long.MAX_VALUE - 1 : parseLong(bw);
                    for (int j = i + 1; j < lines.length; j++) {
                        String next = lines[j].trim();
                        if (!next.isEmpty() && !next.startsWith("#")) {
                            if (bandwidth < bestBandwidth) {
                                bestBandwidth = bandwidth;
                                best = new URL(base, next);
                            }
                            break;
                        }
                    }
                }
            }
            if (best == null) {
                throw new IOException("the HLS playlist lists no variant");
            }
            return best;
        }

        private static String attribute(String line, String name) {
            int at = line.indexOf(name + "=");
            if (at < 0) {
                return null;
            }
            int start = at + name.length() + 1;
            if (start < line.length() && line.charAt(start) == '"') {
                int end = line.indexOf('"', start + 1);
                return end < 0 ? null : line.substring(start + 1, end);
            }
            int end = line.indexOf(',', start);
            return line.substring(start, end < 0 ? line.length() : end);
        }

        private static long parseLong(String s) {
            try {
                return Long.parseLong(s.trim());
            } catch (NumberFormatException e) {
                return Long.MAX_VALUE - 1;
            }
        }

        private void readMedia(String text, boolean first) throws IOException {
            long sequence = 0L;
            List<URL> segments = new ArrayList<>();
            for (String raw : text.split("\r?\n")) {
                String line = raw.trim();
                if (line.startsWith("#EXT-X-TARGETDURATION:")) {
                    targetSeconds = Math.max(1D, parseLong(line.substring(22)) == Long.MAX_VALUE - 1 ? 6D : parseLong(line.substring(22)));
                } else if (line.startsWith("#EXT-X-MEDIA-SEQUENCE:")) {
                    sequence = parseLong(line.substring(22));
                } else if (line.startsWith("#EXT-X-KEY:") && !line.contains("METHOD=NONE")) {
                    throw new IOException("encrypted HLS streams are not supported");
                } else if (line.startsWith("#EXT-X-MAP:")) {
                    throw new IOException("fragmented-MP4 HLS streams are not supported");
                } else if (line.startsWith("#EXT-X-ENDLIST")) {
                    ended = true;
                } else if (!line.isEmpty() && !line.startsWith("#")) {
                    segments.add(new URL(playlist, line));
                }
            }
            if (first && !ended) {
                // Join near the live edge, as players do: three segments back.
                nextSequence = sequence + Math.max(0, segments.size() - 3);
            } else if (nextSequence < 0) {
                nextSequence = sequence;
            }
            for (int i = 0; i < segments.size(); i++) {
                long s = sequence + i;
                if (s >= nextSequence) {
                    queue.add(segments.get(i));
                    nextSequence = s + 1;
                }
            }
        }

        private boolean nextSegment() throws IOException {
            while (queue.isEmpty()) {
                if (ended || closed || stopped.getAsBoolean()) {
                    return false;
                }
                long wait = (long) (targetSeconds * 500D) - (System.currentTimeMillis() - lastRefresh);
                if (wait > 0) {
                    try {
                        Thread.sleep(Math.min(wait, 10_000L));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        return false;
                    }
                }
                lastRefresh = System.currentTimeMillis();
                readMedia(new String(fetch(playlist, MAX_TEXT), StandardCharsets.UTF_8), false);
            }
            byte[] segment = fetch(queue.poll(), MAX_SEGMENT);
            byte[] audio = segment.length > 0 && segment[0] == 0x47 ? ts.extract(segment) : segment;
            current = new ByteArrayInputStream(audio);
            return true;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) <= 0 ? -1 : one[0] & 0xFF;
        }

        @Override
        public int read(byte[] b, int off, int len) throws IOException {
            while (true) {
                int n = current.read(b, off, len);
                if (n > 0) {
                    return n;
                }
                if (!nextSegment()) {
                    return -1;
                }
            }
        }

        @Override
        public void close() {
            closed = true;
        }
    }

    /** Pulls the first audio stream (AAC or MP3) out of MPEG-TS packets. */
    static final class TsDemux {
        private int pmtPid = -1;
        private int audioPid = -1;

        byte[] extract(byte[] data) {
            ByteArrayOutputStream out = new ByteArrayOutputStream(data.length);
            for (int at = 0; at + 188 <= data.length; at += 188) {
                if (data[at] != 0x47) {
                    // Lost sync: find the next packet start.
                    int next = at + 1;
                    while (next < data.length && data[next] != 0x47) {
                        next++;
                    }
                    at = next - 188;
                    continue;
                }
                boolean start = (data[at + 1] & 0x40) != 0;
                int pid = ((data[at + 1] & 0x1F) << 8) | (data[at + 2] & 0xFF);
                int adaptation = (data[at + 3] >> 4) & 0x3;
                int payload = at + 4;
                if (adaptation == 2 || adaptation == 0) {
                    continue;
                }
                if (adaptation == 3) {
                    payload += 1 + (data[at + 4] & 0xFF);
                }
                int end = at + 188;
                if (payload >= end) {
                    continue;
                }
                if (pid == 0) {
                    readPat(data, payload, end, start);
                } else if (pid == pmtPid) {
                    readPmt(data, payload, end, start);
                } else if (pid == audioPid) {
                    if (start) {
                        // Skip the PES header.
                        if (payload + 9 > end || data[payload] != 0 || data[payload + 1] != 0 || data[payload + 2] != 1) {
                            continue;
                        }
                        payload += 9 + (data[payload + 8] & 0xFF);
                    }
                    if (payload < end) {
                        out.write(data, payload, end - payload);
                    }
                }
            }
            return out.toByteArray();
        }

        private void readPat(byte[] d, int p, int end, boolean start) {
            if (start) {
                p += 1 + (d[p] & 0xFF);
            }
            int sectionLength = ((d[p + 1] & 0x0F) << 8) | (d[p + 2] & 0xFF);
            int entries = p + 8;
            int last = Math.min(end - 4, p + 3 + sectionLength - 4);
            for (int i = entries; i + 4 <= last; i += 4) {
                int program = ((d[i] & 0xFF) << 8) | (d[i + 1] & 0xFF);
                if (program != 0) {
                    pmtPid = ((d[i + 2] & 0x1F) << 8) | (d[i + 3] & 0xFF);
                    return;
                }
            }
        }

        private void readPmt(byte[] d, int p, int end, boolean start) {
            if (start) {
                p += 1 + (d[p] & 0xFF);
            }
            int sectionLength = ((d[p + 1] & 0x0F) << 8) | (d[p + 2] & 0xFF);
            int infoLength = ((d[p + 10] & 0x0F) << 8) | (d[p + 11] & 0xFF);
            int i = p + 12 + infoLength;
            int last = Math.min(end - 4, p + 3 + sectionLength - 4);
            while (i + 5 <= last) {
                int type = d[i] & 0xFF;
                int pid = ((d[i + 1] & 0x1F) << 8) | (d[i + 2] & 0xFF);
                int esInfo = ((d[i + 3] & 0x0F) << 8) | (d[i + 4] & 0xFF);
                // 0x0F ADTS AAC, 0x11 LATM AAC (not handled), 0x03/0x04 MPEG audio.
                if (type == 0x0F || type == 0x03 || type == 0x04) {
                    audioPid = pid;
                    return;
                }
                i += 5 + esInfo;
            }
        }
    }
}
