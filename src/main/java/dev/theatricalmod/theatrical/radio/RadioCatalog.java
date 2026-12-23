/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.radio;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import dev.theatricalmod.theatrical.TheatricalConfigHandler;
import dev.theatricalmod.theatrical.TheatricalMod;

import javax.annotation.Nullable;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * The library a playout workstation can put on air: the Alto Radio soundtrack, listed in
 * {@code assets/theatrical/radio/alto_radio.json} with each track's length.
 *
 * The lengths live in the jar, not in the audio, because the server runs the show log and never
 * touches the audio: it has to know when a track ends to start the next one in Auto. Only the
 * client fetches the files.
 *
 * Stations save tracks by their place in the list, so new ones go at its end.
 */
public final class RadioCatalog {

    public static final class Track {
        public final int index;
        public final String title;
        public final String file;
        public final long durationMs;
        /** An ad, news report or Legal ID ("spot": true in the list): never part of Fill or Shuffle. */
        public final boolean spot;

        Track(int index, String title, String file, long durationMs, boolean spot) {
            this.spot = spot;
            this.index = index;
            this.title = title;
            this.file = file;
            this.durationMs = durationMs;
        }

        /** The track's length in world ticks, rounded up. */
        public long durationTicks() {
            return (durationMs + 49L) / 50L;
        }
    }

    private static RadioCatalog instance;

    private final String name;
    private final String baseUrl;
    private final List<Track> tracks;

    private RadioCatalog(String name, String baseUrl, List<Track> tracks) {
        this.name = name;
        this.baseUrl = baseUrl;
        this.tracks = Collections.unmodifiableList(tracks);
    }

    public static RadioCatalog get() {
        if (instance == null) {
            instance = load();
        }
        return instance;
    }

    private static RadioCatalog load() {
        List<Track> tracks = new ArrayList<>();
        String name = "Alto Radio";
        String baseUrl = "";
        try (InputStream in = RadioCatalog.class.getResourceAsStream("/assets/theatrical/radio/alto_radio.json")) {
            if (in == null) {
                TheatricalMod.LOGGER.error("Radio catalog is missing from the jar; stations will have nothing to play");
                return new RadioCatalog(name, baseUrl, tracks);
            }
            JsonObject root = new JsonParser().parse(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
            name = root.get("name").getAsString();
            baseUrl = root.get("baseUrl").getAsString();
            JsonArray list = root.getAsJsonArray("tracks");
            for (JsonElement element : list) {
                JsonObject track = element.getAsJsonObject();
                tracks.add(new Track(tracks.size(), track.get("title").getAsString(), track.get("file").getAsString(),
                        track.get("durationMs").getAsLong(), track.has("spot") && track.get("spot").getAsBoolean()));
            }
        } catch (Exception e) {
            TheatricalMod.LOGGER.error("Could not read the radio catalog", e);
        }
        return new RadioCatalog(name, baseUrl, tracks);
    }

    public String getName() {
        return name;
    }

    public List<Track> getTracks() {
        return tracks;
    }

    public int size() {
        return tracks.size();
    }

    @Nullable
    public Track get(int index) {
        return index >= 0 && index < tracks.size() ? tracks.get(index) : null;
    }

    /** Where the client fetches a track from: the configured base address, else the catalog's. */
    public String urlFor(Track track) {
        String base = TheatricalConfigHandler.RADIO.libraryUrl;
        if (base == null || base.trim().isEmpty()) {
            base = baseUrl;
        }
        base = base.trim();
        if (!base.endsWith("/")) {
            base = base + "/";
        }
        return base + track.file;
    }
}
