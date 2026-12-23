/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.radio;

import dev.theatricalmod.theatrical.TheatricalConfigHandler;

import javax.annotation.Nullable;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The live streams a station may take: the server's list from the config, then the ones an
 * operator added by address. Both sides use the same order, so a screen names a stream by index.
 */
public final class LiveStreams {

    public static final int MAX_NAME = 32;
    public static final int MAX_URL = 512;

    private LiveStreams() {
    }

    /** The server's configured list, parsed; lines that are not Name|http(s) address are skipped. */
    public static List<RadioStation.LiveSource> presets() {
        List<RadioStation.LiveSource> out = new ArrayList<>();
        for (String line : TheatricalConfigHandler.RADIO.liveStreams) {
            if (line == null) {
                continue;
            }
            int bar = line.indexOf('|');
            if (bar <= 0) {
                continue;
            }
            RadioStation.LiveSource source = clean(line.substring(0, bar), line.substring(bar + 1));
            if (source != null) {
                out.add(source);
            }
        }
        return out;
    }

    /** Presets first, then the station's own. */
    public static List<RadioStation.LiveSource> available(List<RadioStation.LiveSource> presets, RadioStation station) {
        List<RadioStation.LiveSource> all = new ArrayList<>(presets);
        all.addAll(station.getCustomLive());
        return all;
    }

    @Nullable
    public static RadioStation.LiveSource at(List<RadioStation.LiveSource> presets, RadioStation station, int index) {
        List<RadioStation.LiveSource> all = available(presets, station);
        return index >= 0 && index < all.size() ? all.get(index) : null;
    }

    /** A source with a trimmed name and an http or https address, or null if the address is not one. */
    @Nullable
    public static RadioStation.LiveSource clean(String name, String url) {
        String n = name == null ? "" : name.trim().replaceAll("\\p{Cntrl}", "");
        String u = url == null ? "" : url.trim();
        if (u.length() > MAX_URL || !isHttpUrl(u)) {
            return null;
        }
        if (n.isEmpty()) {
            n = hostOf(u);
        }
        if (n.length() > MAX_NAME) {
            n = n.substring(0, MAX_NAME);
        }
        return new RadioStation.LiveSource(n, u);
    }

    /**
     * As {@link #clean}, for a recording rather than a stream: a web address, or a file in a
     * resource pack ({@code mypack:radio/ad.ogg}, which is assets/mypack/radio/ad.ogg).
     */
    @Nullable
    public static RadioStation.LiveSource cleanAudio(String name, String from) {
        String file = from == null ? "" : from.trim().toLowerCase(Locale.ROOT);
        if (!isPackFile(file) || file.length() > MAX_URL) {
            return clean(name, from);
        }
        String n = name == null ? "" : name.trim().replaceAll("\\p{Cntrl}", "");
        if (n.isEmpty()) {
            n = file.substring(file.lastIndexOf('/') + 1 > 0 ? file.lastIndexOf('/') + 1 : file.indexOf(':') + 1);
        }
        return new RadioStation.LiveSource(n.length() > MAX_NAME ? n.substring(0, MAX_NAME) : n, file);
    }

    /** Whether this names a file in a resource pack, in lower case as those must be. */
    public static boolean isPackFile(String from) {
        return from.matches("[a-z0-9_.-]+:[a-z0-9_.-][a-z0-9_./-]*") && !from.contains("..");
    }

    public static boolean isHttpUrl(String url) {
        try {
            URI uri = new URI(url);
            String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
            return (scheme.equals("http") || scheme.equals("https")) && uri.getHost() != null && !uri.getHost().isEmpty();
        } catch (Exception e) {
            return false;
        }
    }

    private static String hostOf(String url) {
        try {
            return new URI(url).getHost();
        } catch (Exception e) {
            return "Stream";
        }
    }
}
