/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.client.radio;

import dev.theatricalmod.theatrical.api.radio.PortableRadio;
import dev.theatricalmod.theatrical.network.PortableTunePacket;
import dev.theatricalmod.theatrical.network.TheatricalNetworkHandler;
import dev.theatricalmod.theatrical.radio.StationProgram;
import net.minecraft.client.Minecraft;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraftforge.fml.relauncher.Side;
import net.minecraftforge.fml.relauncher.SideOnly;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * The client side of {@link PortableRadio}: other mods' radios, as LDEncore hears them.
 *
 * Each radio is a key refreshed every tick by its mod. Twice a second the radios' positions and
 * frequencies go to the server, which answers with what reaches each of them; the audio engine
 * plays those programs alongside LDEncore's own radios. Client thread only.
 */
@SideOnly(Side.CLIENT)
public final class PortableRadios implements PortableRadio.Backend {

    public static final PortableRadios INSTANCE = new PortableRadios();

    /** Ticks a key lives without a refresh. */
    private static final int EXPIRE_TICKS = 20;
    /** Ticks between queries to the server. */
    private static final int QUERY_TICKS = 10;
    /** Ticks a scan position is kept asking after the last receivable() call. */
    private static final int SCAN_TICKS = 40;
    private static final int SCAN_QUERY_TICKS = 20;
    public static final int MAX_RADIOS = 16;
    public static final int MAX_KEY = 64;
    private static final int MAX_SPEAKERS = 512;
    private static final float MIN_SPEAKER_RANGE = 2F;
    private static final float MAX_SPEAKER_RANGE = 64F;

    /** One radio another mod keeps tuned. */
    public static final class Entry {
        public final String key;
        public int frequency;
        public float volume;
        public double x;
        public double y;
        public double z;
        public boolean atListener;
        /** x, y, z of each speaker of a tuneSpeakers() radio; null for one heard where it is. */
        @Nullable
        public double[] speakers;
        /** How far a speaker carries, in blocks. */
        public float range;
        long lastTick;
        public StationProgram program = StationProgram.OFF_AIR;
        public int signal;

        Entry(String key) {
            this.key = key;
        }

        /** Squared distance from a point to where this radio is heard: its nearest speaker, or itself. */
        double soundDistanceSq(double px, double py, double pz) {
            if (speakers == null) {
                return distanceSq(x, y, z, px, py, pz);
            }
            double best = Double.MAX_VALUE;
            for (int i = 0; i < speakers.length; i += 3) {
                best = Math.min(best, distanceSq(speakers[i], speakers[i + 1], speakers[i + 2], px, py, pz));
            }
            return best;
        }

        /**
         * Where a speaker radio is heard from at a point: the average of the speakers in range,
         * weighted by closeness, so it moves smoothly; the nearest speaker when none is in range.
         */
        double[] soundPosition(double px, double py, double pz) {
            double sx = 0D;
            double sy = 0D;
            double sz = 0D;
            double total = 0D;
            int nearest = 0;
            double best = Double.MAX_VALUE;
            for (int i = 0; i < speakers.length; i += 3) {
                double d = distanceSq(speakers[i], speakers[i + 1], speakers[i + 2], px, py, pz);
                if (d < best) {
                    best = d;
                    nearest = i;
                }
                double closeness = Math.max(0D, 1D - Math.sqrt(d) / range);
                double weight = closeness * closeness;
                sx += speakers[i] * weight;
                sy += speakers[i + 1] * weight;
                sz += speakers[i + 2] * weight;
                total += weight;
            }
            if (total < 1.0E-6D) {
                return new double[]{speakers[nearest], speakers[nearest + 1], speakers[nearest + 2]};
            }
            return new double[]{sx / total, sy / total, sz / total};
        }

        private static double distanceSq(double ax, double ay, double az, double bx, double by, double bz) {
            double dx = ax - bx;
            double dy = ay - by;
            double dz = az - bz;
            return dx * dx + dy * dy + dz * dz;
        }
    }

    private final Map<String, Entry> entries = new HashMap<>();
    /** The keys of the last query, in the order the server answers. */
    private List<String> asked = new ArrayList<>();
    private long ticks;
    private long lastQuery = -1000L;
    private long lastScanQuery = -1000L;
    private boolean scanWanted;
    private double scanX;
    private double scanY;
    private double scanZ;
    private long scanAskedAt = -1000L;
    private int[] receivable = new int[0];

    private PortableRadios() {
    }

    // --- PortableRadio.Backend ---

    @Override
    public void tune(String key, int frequencyTenths, float volume01, double x, double y, double z, boolean atListener) {
        Entry entry = refresh(key, frequencyTenths, volume01, x, y, z);
        if (entry != null) {
            entry.atListener = atListener;
            entry.speakers = null;
        }
    }

    @Override
    public void tuneSpeakers(String key, int frequencyTenths, float volume01, double rxX, double rxY, double rxZ, double[] speakersXyz, float range) {
        if (speakersXyz.length == 0 || speakersXyz.length % 3 != 0 || Float.isNaN(range)) {
            return;
        }
        for (double coordinate : speakersXyz) {
            if (Double.isNaN(coordinate) || Double.isInfinite(coordinate)) {
                return;
            }
        }
        Entry entry = refresh(key, frequencyTenths, volume01, rxX, rxY, rxZ);
        if (entry != null) {
            entry.atListener = false;
            entry.speakers = Arrays.copyOf(speakersXyz, Math.min(speakersXyz.length, MAX_SPEAKERS * 3));
            entry.range = Math.max(MIN_SPEAKER_RANGE, Math.min(MAX_SPEAKER_RANGE, range));
        }
    }

    /** Creates or refreshes a radio; null when the call is not usable or there are too many. */
    @Nullable
    private Entry refresh(String key, int frequencyTenths, float volume01, double x, double y, double z) {
        if (key.length() > MAX_KEY || Double.isNaN(x) || Double.isNaN(y) || Double.isNaN(z)) {
            return null;
        }
        Entry entry = entries.get(key);
        if (entry == null) {
            if (entries.size() >= 64) {
                return null;
            }
            entry = new Entry(key);
            entries.put(key, entry);
        }
        int frequency = StationProgram.snapFrequency(frequencyTenths);
        if (frequency != entry.frequency) {
            // Retuned: the old station's answer no longer applies; ask again soon.
            entry.program = StationProgram.OFF_AIR;
            entry.signal = 0;
            lastQuery = Math.min(lastQuery, ticks - QUERY_TICKS + 2);
        }
        entry.frequency = frequency;
        entry.volume = Float.isNaN(volume01) ? 0F : Math.max(0F, Math.min(1F, volume01));
        entry.x = x;
        entry.y = y;
        entry.z = z;
        entry.lastTick = ticks;
        return entry;
    }

    @Override
    public void release(String key) {
        entries.remove(key);
    }

    @Override
    public String[] nowPlaying(String key) {
        Entry entry = entries.get(key);
        if (entry == null || entry.signal <= 0 || !entry.program.isOnAir()) {
            return null;
        }
        StationProgram program = entry.program;
        if (program.isLive()) {
            // A stream's "now playing" text is usually "Artist - Title".
            String text = RadioAudioEngine.streamTitle(program.stationId);
            int dash = text.indexOf(" - ");
            if (dash > 0) {
                return new String[]{program.callSign, text.substring(dash + 3), text.substring(0, dash)};
            }
            return new String[]{program.callSign, text.isEmpty() ? program.liveName : text, ""};
        }
        return new String[]{program.callSign, program.title(), ""};
    }

    @Override
    public int signal(String key) {
        Entry entry = entries.get(key);
        return entry == null ? 0 : entry.signal;
    }

    @Override
    public int[] receivable(double x, double y, double z) {
        scanWanted = true;
        scanX = x;
        scanY = y;
        scanZ = z;
        scanAskedAt = ticks;
        return receivable.clone();
    }

    // --- Engine side ---

    /** The radios still being refreshed. */
    public Collection<Entry> entries() {
        return entries.values();
    }

    /** Once a client tick, from the audio engine: expires keys and asks the server. */
    void tick() {
        ticks++;
        Iterator<Entry> it = entries.values().iterator();
        while (it.hasNext()) {
            if (ticks - it.next().lastTick > EXPIRE_TICKS) {
                it.remove();
            }
        }
        if (ticks - scanAskedAt > SCAN_TICKS) {
            scanWanted = false;
        }
        Minecraft mc = Minecraft.getMinecraft();
        EntityPlayer player = mc.player;
        if (player == null || mc.getConnection() == null || TheatricalNetworkHandler.MAIN == null) {
            return;
        }
        boolean radiosDue = !entries.isEmpty() && ticks - lastQuery >= QUERY_TICKS;
        boolean scanDue = scanWanted && ticks - lastScanQuery >= SCAN_QUERY_TICKS;
        if (!radiosDue && !scanDue) {
            return;
        }
        List<Entry> nearest = new ArrayList<>(entries.values());
        nearest.sort(Comparator.comparingDouble(e -> e.soundDistanceSq(player.posX, player.posY, player.posZ)));
        List<String> keys = new ArrayList<>();
        PortableTunePacket packet = new PortableTunePacket();
        for (int i = 0; i < nearest.size() && i < MAX_RADIOS; i++) {
            Entry e = nearest.get(i);
            keys.add(e.key);
            packet.add(e.x, e.y, e.z, e.frequency);
        }
        if (scanDue) {
            packet.scan(scanX, scanY, scanZ);
            lastScanQuery = ticks;
        }
        asked = keys;
        lastQuery = ticks;
        TheatricalNetworkHandler.MAIN.sendToServer(packet);
    }

    /** The server's answer to the last query. */
    public void onReception(List<StationProgram> programs, int[] signals, int[] scan) {
        for (int i = 0; i < programs.size() && i < asked.size(); i++) {
            Entry entry = entries.get(asked.get(i));
            if (entry != null) {
                StationProgram program = programs.get(i);
                // An answer for the frequency the radio had when asked; a retune since waits for the next.
                if (program.stationId == null || program.frequency == entry.frequency) {
                    entry.program = program;
                    entry.signal = signals[i];
                }
            }
        }
        if (scan != null) {
            receivable = scan;
        }
    }

    /** Leaving a world: forget everything. */
    void clear() {
        entries.clear();
        asked = new ArrayList<>();
        receivable = new int[0];
    }
}
