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

import java.util.ArrayList;
import java.util.Collection;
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

    /** One radio another mod keeps tuned. */
    public static final class Entry {
        public final String key;
        public int frequency;
        public float volume;
        public double x;
        public double y;
        public double z;
        public boolean atListener;
        long lastTick;
        public StationProgram program = StationProgram.OFF_AIR;
        public int signal;

        Entry(String key) {
            this.key = key;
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
        if (key.length() > MAX_KEY || Double.isNaN(x) || Double.isNaN(y) || Double.isNaN(z)) {
            return;
        }
        Entry entry = entries.get(key);
        if (entry == null) {
            if (entries.size() >= 64) {
                return;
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
        entry.atListener = atListener;
        entry.lastTick = ticks;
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
        nearest.sort((a, b) -> Double.compare(player.getDistanceSq(a.x, a.y, a.z), player.getDistanceSq(b.x, b.y, b.z)));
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
