/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.tiles.radio;

import dev.theatricalmod.theatrical.radio.RadioCatalog;
import dev.theatricalmod.theatrical.radio.RadioRegistry;
import dev.theatricalmod.theatrical.radio.StationProgram;
import dev.theatricalmod.theatrical.tiles.TileEntityTheatricalBase;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.util.ITickable;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;

/**
 * A radio station's playout workstation: the show log, what is on air, and the controls an
 * operator runs it with.
 *
 * The model follows a broadcast playout system. The log is the list of what plays, in order; the
 * cue is the next item, which Go puts on air. In Auto, the end of each track puts the next one on
 * by itself, and the log loops, so a station runs unattended. Stop After lets the current track
 * finish and then stops. Fade/Stop brings the track down over two seconds. Hot buttons fire a
 * track at once, outside the log, after which the log carries on from its cue.
 *
 * The server owns all of it and works only in world ticks. A track's end is its start plus its
 * length from the catalog, so a station whose chunk was unloaded catches up when it loads again,
 * as if it had kept running.
 */
public class TileEntityPlayoutWorkstation extends TileEntityTheatricalBase implements ITickable {

    public static final int MAX_LOG = 200;
    public static final int HOT_BUTTONS = 8;
    public static final int MIN_FREQUENCY = 879;
    public static final int MAX_FREQUENCY = 1079;
    public static final int MAX_CALL_SIGN = 8;

    private UUID stationId;
    private String callSign = "KALT";
    private int frequency = 1011;
    private final List<Integer> log = new ArrayList<>();
    /** Index in the log of the next item Go plays, or -1 when the log is empty. */
    private int cue = 0;
    /** Index in the log of what is on air, or -1 (a hot button, or nothing). */
    private int onAirLogIndex = -1;
    private int airTrack = -1;
    private long airStart = 0L;
    private long fadeTick = -1L;
    private boolean auto = true;
    private boolean stopAfter = false;
    private final int[] hot = new int[HOT_BUTTONS];
    private boolean initialised = false;

    @Nullable
    private StationProgram program;

    public TileEntityPlayoutWorkstation() {
        Arrays.fill(hot, -1);
    }

    /** A new workstation starts with the whole library in its log and the first eight on hot buttons. */
    private void initialiseIfNew() {
        if (initialised) {
            return;
        }
        initialised = true;
        if (stationId == null) {
            stationId = UUID.randomUUID();
        }
        RadioCatalog catalog = RadioCatalog.get();
        if (log.isEmpty()) {
            for (int i = 0; i < catalog.size() && i < MAX_LOG; i++) {
                log.add(i);
            }
            cue = log.isEmpty() ? -1 : 0;
        }
        for (int i = 0; i < HOT_BUTTONS; i++) {
            if (hot[i] < 0 && i < catalog.size()) {
                hot[i] = i;
            }
        }
    }

    @Override
    public void onLoad() {
        super.onLoad();
        if (!world.isRemote) {
            initialiseIfNew();
        }
        RadioRegistry.add(this);
    }

    @Override
    public void invalidate() {
        super.invalidate();
        RadioRegistry.remove(this);
    }

    @Override
    public void onChunkUnload() {
        super.onChunkUnload();
        RadioRegistry.remove(this);
    }

    @Override
    public void update() {
        if (world.isRemote) {
            return;
        }
        long now = world.getTotalWorldTime();
        boolean changed = false;
        if (fadeTick >= 0 && now >= fadeTick + StationProgram.FADE_TICKS) {
            stopAir();
            changed = true;
        }
        // A loop, so a station that was unloaded for a while catches up through its log.
        int guard = 0;
        while (airTrack >= 0 && guard++ < 1000) {
            RadioCatalog.Track track = RadioCatalog.get().get(airTrack);
            long end = airStart + (track == null ? 0L : track.durationTicks());
            if (now < end) {
                break;
            }
            onTrackEnded(end);
            changed = true;
        }
        if (changed) {
            changed();
        }
    }

    private void onTrackEnded(long end) {
        if (stopAfter) {
            stopAfter = false;
            stopAir();
        } else if (auto) {
            playCue(end);
        } else {
            stopAir();
        }
    }

    private void stopAir() {
        airTrack = -1;
        onAirLogIndex = -1;
        fadeTick = -1L;
    }

    /** Puts the cued log item on air, starting at the given tick, and cues the one after it. */
    private void playCue(long at) {
        if (log.isEmpty()) {
            stopAir();
            cue = -1;
            return;
        }
        if (cue < 0 || cue >= log.size()) {
            cue = 0;
        }
        airTrack = log.get(cue);
        airStart = at;
        fadeTick = -1L;
        onAirLogIndex = cue;
        cue = (cue + 1) % log.size();
    }

    private void changed() {
        program = null;
        sync();
    }

    // --- Operator actions (server side, from StationActionPacket) ---

    public void go() {
        playCue(world.getTotalWorldTime());
        changed();
    }

    public void fadeStop() {
        if (airTrack >= 0 && fadeTick < 0) {
            fadeTick = world.getTotalWorldTime();
            changed();
        }
    }

    public void toggleAuto() {
        auto = !auto;
        changed();
    }

    public void toggleStopAfter() {
        stopAfter = !stopAfter;
        changed();
    }

    public void fireHot(int slot) {
        if (slot < 0 || slot >= HOT_BUTTONS || RadioCatalog.get().get(hot[slot]) == null) {
            return;
        }
        airTrack = hot[slot];
        airStart = world.getTotalWorldTime();
        fadeTick = -1L;
        onAirLogIndex = -1;
        changed();
    }

    public void setHot(int slot, int track) {
        if (slot < 0 || slot >= HOT_BUTTONS || (track != -1 && RadioCatalog.get().get(track) == null)) {
            return;
        }
        hot[slot] = track;
        changed();
    }

    public void addToLog(int track) {
        if (RadioCatalog.get().get(track) == null || log.size() >= MAX_LOG) {
            return;
        }
        log.add(track);
        if (cue < 0) {
            cue = log.size() - 1;
        }
        changed();
    }

    public void removeFromLog(int index) {
        if (index < 0 || index >= log.size()) {
            return;
        }
        log.remove(index);
        if (onAirLogIndex == index) {
            onAirLogIndex = -1;
        } else if (onAirLogIndex > index) {
            onAirLogIndex--;
        }
        if (cue > index) {
            cue--;
        }
        if (log.isEmpty()) {
            cue = -1;
        } else if (cue >= log.size()) {
            cue = 0;
        }
        changed();
    }

    public void moveInLog(int index, int direction) {
        int other = index + (direction < 0 ? -1 : 1);
        if (index < 0 || index >= log.size() || other < 0 || other >= log.size()) {
            return;
        }
        Collections.swap(log, index, other);
        cue = swapIndex(cue, index, other);
        onAirLogIndex = swapIndex(onAirLogIndex, index, other);
        changed();
    }

    private static int swapIndex(int value, int a, int b) {
        return value == a ? b : value == b ? a : value;
    }

    public void setCue(int index) {
        if (index >= 0 && index < log.size()) {
            cue = index;
            changed();
        }
    }

    public void clearLog() {
        log.clear();
        cue = -1;
        onAirLogIndex = -1;
        changed();
    }

    /** Fills the log with the whole library, in order or shuffled. */
    public void fillLog(boolean shuffle) {
        log.clear();
        for (int i = 0; i < RadioCatalog.get().size() && i < MAX_LOG; i++) {
            log.add(i);
        }
        if (shuffle) {
            Collections.shuffle(log, new Random(world.getTotalWorldTime()));
        }
        cue = log.isEmpty() ? -1 : 0;
        onAirLogIndex = -1;
        changed();
    }

    public void setCallSign(String sign) {
        String clean = sign == null ? "" : sign.trim().toUpperCase(java.util.Locale.ROOT).replaceAll("[^A-Z0-9-]", "");
        if (clean.length() > MAX_CALL_SIGN) {
            clean = clean.substring(0, MAX_CALL_SIGN);
        }
        if (!clean.isEmpty()) {
            callSign = clean;
            changed();
        }
    }

    public void setFrequency(int tenths) {
        // FM channels sit on odd tenths in the Americas: 87.9, 88.1 ... 107.9.
        int f = Math.max(MIN_FREQUENCY, Math.min(MAX_FREQUENCY, tenths));
        if ((f & 1) == 0) {
            f++;
        }
        frequency = Math.min(MAX_FREQUENCY, f);
        changed();
    }

    // --- Reading ---

    /** What this station has on air now; the same object until something changes. */
    public StationProgram getProgram() {
        if (program == null) {
            program = stationId == null ? StationProgram.OFF_AIR
                    : new StationProgram(stationId, callSign, frequency, airTrack, airStart, fadeTick);
        }
        return program;
    }

    public String getCallSign() {
        return callSign;
    }

    public int getFrequency() {
        return frequency;
    }

    public List<Integer> getLog() {
        return Collections.unmodifiableList(log);
    }

    public int getCue() {
        return cue;
    }

    public int getOnAirLogIndex() {
        return onAirLogIndex;
    }

    public int getAirTrack() {
        return airTrack;
    }

    public long getAirStart() {
        return airStart;
    }

    public long getFadeTick() {
        return fadeTick;
    }

    public boolean isAuto() {
        return auto;
    }

    public boolean isStopAfter() {
        return stopAfter;
    }

    public int getHot(int slot) {
        return slot >= 0 && slot < HOT_BUTTONS ? hot[slot] : -1;
    }

    /** The track Go would put on air now, or -1. */
    public int getCuedTrack() {
        return cue >= 0 && cue < log.size() ? log.get(cue) : -1;
    }

    // --- Save and sync ---

    @Override
    public void readNBT(NBTTagCompound nbt) {
        if (nbt.hasUniqueId("Station")) {
            stationId = nbt.getUniqueId("Station");
        }
        if (nbt.hasKey("Call")) {
            callSign = nbt.getString("Call");
        }
        if (nbt.hasKey("Freq")) {
            frequency = nbt.getInteger("Freq");
        }
        log.clear();
        for (int t : nbt.getIntArray("Log")) {
            log.add(t);
        }
        cue = nbt.hasKey("Cue") ? nbt.getInteger("Cue") : (log.isEmpty() ? -1 : 0);
        onAirLogIndex = nbt.hasKey("OnAirIndex") ? nbt.getInteger("OnAirIndex") : -1;
        airTrack = nbt.hasKey("AirTrack") ? nbt.getInteger("AirTrack") : -1;
        airStart = nbt.getLong("AirStart");
        fadeTick = nbt.hasKey("Fade") ? nbt.getLong("Fade") : -1L;
        auto = !nbt.hasKey("Auto") || nbt.getBoolean("Auto");
        stopAfter = nbt.getBoolean("StopAfter");
        int[] savedHot = nbt.getIntArray("Hot");
        Arrays.fill(hot, -1);
        System.arraycopy(savedHot, 0, hot, 0, Math.min(savedHot.length, HOT_BUTTONS));
        initialised = nbt.getBoolean("Init");
        program = null;
    }

    @Override
    public NBTTagCompound getNBT(@Nullable NBTTagCompound nbt) {
        NBTTagCompound tag = super.getNBT(nbt);
        if (stationId != null) {
            tag.setUniqueId("Station", stationId);
        }
        tag.setString("Call", callSign);
        tag.setInteger("Freq", frequency);
        int[] logArray = new int[log.size()];
        for (int i = 0; i < logArray.length; i++) {
            logArray[i] = log.get(i);
        }
        tag.setIntArray("Log", logArray);
        tag.setInteger("Cue", cue);
        tag.setInteger("OnAirIndex", onAirLogIndex);
        tag.setInteger("AirTrack", airTrack);
        tag.setLong("AirStart", airStart);
        tag.setLong("Fade", fadeTick);
        tag.setBoolean("Auto", auto);
        tag.setBoolean("StopAfter", stopAfter);
        tag.setIntArray("Hot", hot.clone());
        tag.setBoolean("Init", initialised);
        return tag;
    }
}
