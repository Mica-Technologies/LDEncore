/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.radio;

import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.util.math.BlockPos;
import net.minecraftforge.common.util.Constants;

import javax.annotation.Nullable;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.UUID;

/**
 * A radio station: the show log, what is on air, and the controls an operator runs it with.
 *
 * The model follows a broadcast playout system. The log is the list of what plays, in order; the
 * cue is the next item, which Go puts on air. In Auto, the end of each item puts the next one on
 * by itself, and the log loops, so a station runs unattended. Stop After lets the current item
 * finish and then stops. Fade/Stop brings it down over two seconds. Hot buttons fire a track at
 * once, outside the log, after which the log carries on from its cue. A live stream taken from
 * the Live tab stays on air until Go or Fade/Stop; one in the log plays for its set minutes.
 *
 * The station belongs to the world, not to its workstation's chunk ({@link RadioWorldData} holds
 * and ticks it), so it keeps playing through its log while nobody is near the studio. The
 * workstation block is only its console. Time is world ticks throughout.
 */
public final class RadioStation {

    public static final int MAX_LOG = 200;
    public static final int HOT_BUTTONS = 8;
    public static final int MIN_FREQUENCY = 879;
    public static final int MAX_FREQUENCY = 1079;
    public static final int MAX_CALL_SIGN = 8;
    public static final int MAX_LIVE_SOURCES = 16;
    public static final int MAX_LIVE_MINUTES = 24 * 60;

    /** One log row: a catalog track, or a live stream for a set number of minutes. */
    public static final class LogItem {
        public final int track;
        public final String liveName;
        public final String liveUrl;
        public final int minutes;

        private LogItem(int track, String liveName, String liveUrl, int minutes) {
            this.track = track;
            this.liveName = liveName;
            this.liveUrl = liveUrl;
            this.minutes = minutes;
        }

        public static LogItem track(int track) {
            return new LogItem(track, "", "", 0);
        }

        public static LogItem live(String name, String url, int minutes) {
            return new LogItem(-1, name, url, Math.max(1, Math.min(MAX_LIVE_MINUTES, minutes)));
        }

        public boolean isLive() {
            return !liveUrl.isEmpty();
        }

        /** How long the item plays, in ticks. */
        public long durationTicks() {
            if (isLive()) {
                return minutes * 1200L;
            }
            RadioCatalog.Track t = RadioCatalog.get().get(track);
            return t == null ? 0L : t.durationTicks();
        }

        public String title() {
            if (isLive()) {
                return liveName;
            }
            RadioCatalog.Track t = RadioCatalog.get().get(track);
            return t == null ? "?" : t.title;
        }

        NBTTagCompound write() {
            NBTTagCompound tag = new NBTTagCompound();
            if (isLive()) {
                tag.setString("Name", liveName);
                tag.setString("Url", liveUrl);
                tag.setInteger("Min", minutes);
            } else {
                tag.setInteger("T", track);
            }
            return tag;
        }

        static LogItem read(NBTTagCompound tag) {
            return tag.hasKey("Url") ? live(tag.getString("Name"), tag.getString("Url"), tag.getInteger("Min"))
                    : track(tag.getInteger("T"));
        }
    }

    /** A live stream the station can take: a name and an address. */
    public static final class LiveSource {
        public final String name;
        public final String url;

        public LiveSource(String name, String url) {
            this.name = name;
            this.url = url;
        }
    }

    private UUID id;
    /** Where the station's workstation stands. */
    private BlockPos home;
    private String callSign = "KALT";
    private int frequency = 1011;
    private final List<LogItem> log = new ArrayList<>();
    /** Index in the log of the next item Go plays, or -1 when the log is empty. */
    private int cue = 0;
    /** Index in the log of what is on air, or -1 (a hot button, a live take, or nothing). */
    private int onAirLogIndex = -1;
    private int airTrack = -1;
    private String airLiveName = "";
    private String airLiveUrl = "";
    /** When a live item from the log ends, or -1 for a live take that runs until stopped. */
    private long airEnd = -1L;
    private long airStart = 0L;
    private long fadeTick = -1L;
    private boolean auto = true;
    private boolean stopAfter = false;
    private final int[] hot = new int[HOT_BUTTONS];
    /** Streams an operator added by address; the server's own list comes from the config. */
    private final List<LiveSource> customLive = new ArrayList<>();

    @Nullable
    private StationProgram program;

    public RadioStation(UUID id, BlockPos home) {
        this.id = id;
        this.home = home;
        Arrays.fill(hot, -1);
    }

    /** A new station starts with the whole library in its log and the first eight on hot buttons. */
    public static RadioStation createNew(UUID id, BlockPos home) {
        RadioStation station = new RadioStation(id, home);
        RadioCatalog catalog = RadioCatalog.get();
        for (int i = 0; i < catalog.size() && i < MAX_LOG; i++) {
            station.log.add(LogItem.track(i));
        }
        station.cue = station.log.isEmpty() ? -1 : 0;
        for (int i = 0; i < HOT_BUTTONS && i < catalog.size(); i++) {
            station.hot[i] = i;
        }
        return station;
    }

    /** A copy under a new id, for a workstation that was cloned. */
    public RadioStation copyAs(UUID newId, BlockPos newHome) {
        RadioStation copy = read(write());
        copy.id = newId;
        copy.home = newHome;
        copy.program = null;
        return copy;
    }

    // --- Running ---

    /** Advances the station to this world tick. True if what is on air changed. */
    public boolean update(long now) {
        boolean changed = false;
        if (fadeTick >= 0 && now >= fadeTick + StationProgram.FADE_TICKS) {
            stopAir();
            changed = true;
        }
        // A loop, so a station that fell behind (a server that was stopped) catches up through its log.
        int guard = 0;
        while (isOnAirNow() && guard++ < 1000) {
            long end = currentEnd();
            if (end < 0 || now < end) {
                break;
            }
            onItemEnded(end);
            changed = true;
        }
        if (changed) {
            program = null;
        }
        return changed;
    }

    private boolean isOnAirNow() {
        return airTrack >= 0 || !airLiveUrl.isEmpty();
    }

    /** When what is on air ends, or -1 if it runs until stopped. */
    private long currentEnd() {
        if (!airLiveUrl.isEmpty()) {
            return airEnd;
        }
        RadioCatalog.Track track = RadioCatalog.get().get(airTrack);
        return airStart + (track == null ? 0L : track.durationTicks());
    }

    private void onItemEnded(long end) {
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
        airLiveName = "";
        airLiveUrl = "";
        airEnd = -1L;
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
        LogItem item = log.get(cue);
        stopAir();
        if (item.isLive()) {
            airLiveName = item.liveName;
            airLiveUrl = item.liveUrl;
            airEnd = at + item.durationTicks();
        } else {
            airTrack = item.track;
        }
        airStart = at;
        onAirLogIndex = cue;
        cue = (cue + 1) % log.size();
        if (item.durationTicks() <= 0 && guardEmpty()) {
            // A log of nothing but unknown tracks would spin; stop instead.
            stopAir();
        }
    }

    private boolean guardEmpty() {
        for (LogItem item : log) {
            if (item.durationTicks() > 0) {
                return false;
            }
        }
        return true;
    }

    private void changed() {
        program = null;
    }

    // --- Operator actions (server side) ---

    public void go(long now) {
        playCue(now);
        changed();
    }

    public void fadeStop(long now) {
        if (isOnAirNow() && fadeTick < 0) {
            fadeTick = now;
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

    public void fireHot(int slot, long now) {
        if (slot < 0 || slot >= HOT_BUTTONS || RadioCatalog.get().get(hot[slot]) == null) {
            return;
        }
        stopAir();
        airTrack = hot[slot];
        airStart = now;
        changed();
    }

    /** Puts a live stream on air until Go or Fade/Stop. */
    public void takeLive(LiveSource source, long now) {
        stopAir();
        airLiveName = source.name;
        airLiveUrl = source.url;
        airEnd = -1L;
        airStart = now;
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
        if (RadioCatalog.get().get(track) == null) {
            return;
        }
        addItem(LogItem.track(track));
    }

    public void addLiveToLog(LiveSource source, int minutes) {
        addItem(LogItem.live(source.name, source.url, minutes));
    }

    private void addItem(LogItem item) {
        if (log.size() >= MAX_LOG) {
            return;
        }
        log.add(item);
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
    public void fillLog(boolean shuffle, long seed) {
        log.clear();
        for (int i = 0; i < RadioCatalog.get().size() && i < MAX_LOG; i++) {
            log.add(LogItem.track(i));
        }
        if (shuffle) {
            Collections.shuffle(log, new Random(seed));
        }
        cue = log.isEmpty() ? -1 : 0;
        onAirLogIndex = -1;
        changed();
    }

    public void setCallSign(String sign) {
        String clean = sign == null ? "" : sign.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9-]", "");
        if (clean.length() > MAX_CALL_SIGN) {
            clean = clean.substring(0, MAX_CALL_SIGN);
        }
        if (!clean.isEmpty()) {
            callSign = clean;
            changed();
        }
    }

    public void setFrequency(int tenths) {
        frequency = StationProgram.snapFrequency(tenths);
        changed();
    }

    public boolean addCustomLive(LiveSource source) {
        if (customLive.size() >= MAX_LIVE_SOURCES) {
            return false;
        }
        customLive.add(source);
        changed();
        return true;
    }

    public void removeCustomLive(int index) {
        if (index >= 0 && index < customLive.size()) {
            customLive.remove(index);
            changed();
        }
    }

    void setHome(BlockPos home) {
        this.home = home;
    }

    // --- Reading ---

    public UUID getId() {
        return id;
    }

    public BlockPos getHome() {
        return home;
    }

    /** What this station has on air now; the same object until something changes. */
    public StationProgram getProgram() {
        if (program == null) {
            program = new StationProgram(id, callSign, frequency, airTrack, airStart, fadeTick, airLiveName, airLiveUrl);
        }
        return program;
    }

    public String getCallSign() {
        return callSign;
    }

    public int getFrequency() {
        return frequency;
    }

    public List<LogItem> getLog() {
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

    public String getAirLiveName() {
        return airLiveName;
    }

    public String getAirLiveUrl() {
        return airLiveUrl;
    }

    public boolean isLiveOnAir() {
        return !airLiveUrl.isEmpty();
    }

    /** When what is on air ends, or -1 when it runs until stopped or nothing is on. */
    public long getAirEnd() {
        return isOnAirNow() ? currentEnd() : -1L;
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

    /** The log item Go would put on air now, or null. */
    @Nullable
    public LogItem getCuedItem() {
        return cue >= 0 && cue < log.size() ? log.get(cue) : null;
    }

    public List<LiveSource> getCustomLive() {
        return Collections.unmodifiableList(customLive);
    }

    // --- Save ---

    public NBTTagCompound write() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setUniqueId("Station", id);
        tag.setLong("Home", home.toLong());
        tag.setString("Call", callSign);
        tag.setInteger("Freq", frequency);
        NBTTagList items = new NBTTagList();
        for (LogItem item : log) {
            items.appendTag(item.write());
        }
        tag.setTag("Items", items);
        tag.setInteger("Cue", cue);
        tag.setInteger("OnAirIndex", onAirLogIndex);
        tag.setInteger("AirTrack", airTrack);
        tag.setString("AirLiveName", airLiveName);
        tag.setString("AirLiveUrl", airLiveUrl);
        tag.setLong("AirEnd", airEnd);
        tag.setLong("AirStart", airStart);
        tag.setLong("Fade", fadeTick);
        tag.setBoolean("Auto", auto);
        tag.setBoolean("StopAfter", stopAfter);
        tag.setIntArray("Hot", hot.clone());
        NBTTagList live = new NBTTagList();
        for (LiveSource source : customLive) {
            NBTTagCompound s = new NBTTagCompound();
            s.setString("Name", source.name);
            s.setString("Url", source.url);
            live.appendTag(s);
        }
        tag.setTag("Live", live);
        return tag;
    }

    /**
     * Reads a station. Also reads the state a workstation tile saved before stations belonged to
     * the world (an int array "Log" of track indices and no "Home"), so old studios carry on.
     */
    public static RadioStation read(NBTTagCompound tag) {
        UUID id = tag.hasUniqueId("Station") ? tag.getUniqueId("Station") : UUID.randomUUID();
        BlockPos home = tag.hasKey("Home") ? BlockPos.fromLong(tag.getLong("Home")) : BlockPos.ORIGIN;
        RadioStation s = new RadioStation(id, home);
        if (tag.hasKey("Call")) {
            s.callSign = tag.getString("Call");
        }
        if (tag.hasKey("Freq")) {
            s.frequency = tag.getInteger("Freq");
        }
        if (tag.hasKey("Items")) {
            NBTTagList items = tag.getTagList("Items", Constants.NBT.TAG_COMPOUND);
            for (int i = 0; i < items.tagCount() && i < MAX_LOG; i++) {
                s.log.add(LogItem.read(items.getCompoundTagAt(i)));
            }
        } else {
            for (int t : tag.getIntArray("Log")) {
                s.log.add(LogItem.track(t));
            }
        }
        s.cue = tag.hasKey("Cue") ? tag.getInteger("Cue") : (s.log.isEmpty() ? -1 : 0);
        s.onAirLogIndex = tag.hasKey("OnAirIndex") ? tag.getInteger("OnAirIndex") : -1;
        s.airTrack = tag.hasKey("AirTrack") ? tag.getInteger("AirTrack") : -1;
        s.airLiveName = tag.getString("AirLiveName");
        s.airLiveUrl = tag.getString("AirLiveUrl");
        s.airEnd = tag.hasKey("AirEnd") ? tag.getLong("AirEnd") : -1L;
        s.airStart = tag.getLong("AirStart");
        s.fadeTick = tag.hasKey("Fade") ? tag.getLong("Fade") : -1L;
        s.auto = !tag.hasKey("Auto") || tag.getBoolean("Auto");
        s.stopAfter = tag.getBoolean("StopAfter");
        int[] savedHot = tag.getIntArray("Hot");
        System.arraycopy(savedHot, 0, s.hot, 0, Math.min(savedHot.length, HOT_BUTTONS));
        NBTTagList live = tag.getTagList("Live", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < live.tagCount() && i < MAX_LIVE_SOURCES; i++) {
            NBTTagCompound src = live.getCompoundTagAt(i);
            s.customLive.add(new LiveSource(src.getString("Name"), src.getString("Url")));
        }
        return s;
    }
}
