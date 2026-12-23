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
 * Station events rank above the programme. An ad break airs whole, where the log lists it or at
 * set minutes past the hour once the song ends. AutoSweep airs the Legal ID on the hour by the
 * server's real clock, cutting or fading what is playing; an ad finishes first, a live stream comes
 * back afterwards, and the log moves on to its next AutoSweep row if it has one.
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
    public static final int MAX_CARTS = 64;
    public static final int MAX_BREAKS = 16;
    public static final int MAX_IDS = 8;
    public static final String DEFAULT_ID = "You are listening to {call} {freq} FM. Alto.";

    /** How long the interrupted song is still heard under a Legal ID before it is cut, at most. */
    private static final long CUT_TICKS = 40L;
    /** A Legal ID the log aired this shortly before the hour counts as the hour's: ten minutes. */
    private static final long ID_RECENT_TICKS = 12_000L;

    /**
     * One log row: a piece of audio (a library track or one of the station's carts), a live stream
     * for a set number of minutes, an ad break, or the AutoSweep event. Its title and length
     * depend on the station's lists, so ask the station for them.
     */
    public static final class LogItem {
        public enum Kind { AUDIO, LIVE, BREAK, SWEEP }

        public final Kind kind;
        /** AUDIO: a track index or cart ref. BREAK: the break's id. */
        public final int ref;
        public final String liveName;
        public final String liveUrl;
        public final int minutes;

        private LogItem(Kind kind, int ref, String liveName, String liveUrl, int minutes) {
            this.kind = kind;
            this.ref = ref;
            this.liveName = liveName;
            this.liveUrl = liveUrl;
            this.minutes = minutes;
        }

        public static LogItem audio(int ref) {
            return new LogItem(Kind.AUDIO, ref, "", "", 0);
        }

        public static LogItem live(String name, String url, int minutes) {
            return new LogItem(Kind.LIVE, -1, name, url, Math.max(1, Math.min(MAX_LIVE_MINUTES, minutes)));
        }

        public static LogItem adBreak(int id) {
            return new LogItem(Kind.BREAK, id, "", "", 0);
        }

        public static LogItem sweep() {
            return new LogItem(Kind.SWEEP, -1, "", "", 0);
        }

        public boolean isLive() {
            return kind == Kind.LIVE;
        }

        NBTTagCompound write() {
            NBTTagCompound tag = new NBTTagCompound();
            switch (kind) {
                case LIVE:
                    tag.setString("Name", liveName);
                    tag.setString("Url", liveUrl);
                    tag.setInteger("Min", minutes);
                    break;
                case BREAK:
                    tag.setInteger("Break", ref);
                    break;
                case SWEEP:
                    tag.setBoolean("Sweep", true);
                    break;
                default:
                    tag.setInteger("T", ref);
                    break;
            }
            return tag;
        }

        static LogItem read(NBTTagCompound tag) {
            return tag.hasKey("Url") ? live(tag.getString("Name"), tag.getString("Url"), tag.getInteger("Min"))
                    : tag.hasKey("Break") ? adBreak(tag.getInteger("Break"))
                    : tag.getBoolean("Sweep") ? sweep()
                    : audio(tag.getInteger("T"));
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

    /** A live stream a Legal ID interrupted, to go back to. */
    private static final class Resume {
        final String name;
        final String url;
        final long start;
        final long end;
        int logIndex;

        Resume(String name, String url, long start, long end, int logIndex) {
            this.name = name;
            this.url = url;
            this.start = start;
            this.end = end;
            this.logIndex = logIndex;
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

    /** The station's own audio: spots and spoken Legal IDs. */
    private final List<Cart> carts = new ArrayList<>();
    private int nextCart = 1;
    private final List<AdBreak> breaks = new ArrayList<>();
    private int nextBreak = 1;
    /** Legal IDs, as track indices and cart refs; {@link #nextId} is whose turn it is. */
    private final List<Integer> ids = new ArrayList<>();
    private int nextId = 0;
    private boolean sweep = false;
    /** AutoSweep fades what is playing before the ID, rather than cutting it off under the ID. */
    private boolean sweepFade = false;

    /** The cart on air, as clients play it, or null. */
    @Nullable
    private Clip airClip;
    /** The track or cart on air, or -1. */
    private int airRef = -1;
    private boolean airId = false;
    /** The break on air (or interrupted by a Legal ID), or 0; the item it plays next; its log row or -1. */
    private int airBreak = 0;
    private int breakNext = 0;
    private int breakRow = -1;
    /** Breaks whose minute has come, waiting for the song to end. */
    private final List<Integer> pendingBreaks = new ArrayList<>();
    /** The hour has struck during a break: the Legal ID goes after the ad on air. */
    private boolean sweepPending = false;
    /** The fade under way makes room for a Legal ID rather than taking the station off air. */
    private boolean idAfterFade = false;
    @Nullable
    private Resume resume;
    /** What the Legal ID on air interrupted, heard under it until {@link #tailCut}. */
    @Nullable
    private StationProgram tail;
    private long tailCut = -1L;
    private long lastMinute = -1L;
    private long lastIdTick = -1L;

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
        station.addMusic();
        station.cue = station.log.isEmpty() ? -1 : 0;
        for (int i = 0; i < HOT_BUTTONS && i < station.log.size(); i++) {
            station.hot[i] = station.log.get(i).ref;
        }
        station.addDefaultId();
        return station;
    }

    private void addDefaultId() {
        setSpokenId(0, DEFAULT_ID, "");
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

    /**
     * Advances the station to this world tick. {@code localMs} is the server's real clock in its
     * own time zone, which AutoSweep and timed breaks go by. True if the station changed.
     */
    public boolean update(long now, long localMs) {
        boolean changed = checkClock(now, localMs);
        if (fadeTick >= 0 && now >= fadeTick + StationProgram.FADE_TICKS) {
            long at = fadeTick + StationProgram.FADE_TICKS;
            if (!idAfterFade || !beginId(at, true, -1)) {
                halt();
            }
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

    /**
     * Once each minute of the real clock: AutoSweep on the hour, and breaks set for this minute.
     * Minutes that passed unseen (the server was stopped, or a single-player game paused) are not
     * made up for: a Legal ID at twenty past would be worse than none.
     */
    private boolean checkClock(long now, long localMs) {
        long minute = Math.floorDiv(localMs, 60_000L);
        if (minute == lastMinute) {
            return false;
        }
        boolean first = lastMinute < 0;
        lastMinute = minute;
        if (first || !auto || !isOnAirNow() || fadeTick >= 0) {
            return false;
        }
        int minuteOfHour = (int) Math.floorMod(minute, 60L);
        boolean changed = false;
        for (AdBreak b : breaks) {
            // A stream taken live has no end for a break to wait for.
            boolean endless = !airLiveUrl.isEmpty() && airEnd < 0;
            if (b.airsAt(minuteOfHour) && b.id != airBreak && !pendingBreaks.contains(b.id) && !endless) {
                pendingBreaks.add(b.id);
                changed = true;
            }
        }
        if (minuteOfHour == 0 && sweep && !isIdRecent(now)) {
            changed |= startSweep(now);
        }
        return changed;
    }

    /** The AutoSweep event: gets the next Legal ID on air over whatever is playing. */
    private boolean startSweep(long now) {
        if (nextIdSlot() < 0) {
            return false;
        }
        if (airBreak != 0) {
            // The ad on air is paid for: let it finish. The ID goes before the rest of the break.
            sweepPending = true;
            return true;
        }
        if (sweepFade) {
            fadeTick = now;
            idAfterFade = true;
            return true;
        }
        return beginId(now, true, -1);
    }

    /**
     * Puts the next Legal ID on air. {@code interrupts}: over what is playing, which is then heard
     * under the ID until the cut (or has just been faded out). {@code row} is the log's AutoSweep
     * row it came from, or -1 for the clock's sweep, which moves the log on to its next AutoSweep
     * row if it has one. A live stream comes back after the ID instead, and the log stays put.
     */
    private boolean beginId(long at, boolean interrupts, int row) {
        int slot = nextIdSlot();
        if (slot < 0) {
            return false;
        }
        StationProgram under = null;
        long cut = at;
        boolean liveOn = interrupts && !airLiveUrl.isEmpty() && (airEnd < 0 || airEnd > at);
        if (interrupts && isOnAirNow() && (liveOn || !idAfterFade)) {
            under = buildProgram(null, -1L, -1L);
        }
        if (liveOn) {
            resume = new Resume(airLiveName, airLiveUrl, airStart, airEnd, onAirLogIndex);
        } else if (row < 0) {
            row = nextSweepRow();
            if (row >= 0) {
                cue = (row + 1) % log.size();
            }
        }
        boolean faded = idAfterFade;
        int ref = ids.get(slot);
        nextId = (slot + 1) % ids.size();
        stopAir();
        idAfterFade = false;
        if (!playAudio(ref, at)) {
            return false;
        }
        if (!faded) {
            cut = at + Math.min(CUT_TICKS, (currentEnd() - at) / 2L);
        }
        airId = true;
        lastIdTick = at;
        onAirLogIndex = liveOn ? resume.logIndex : row;
        tail = under;
        tailCut = cut;
        return true;
    }

    /** The Legal ID to air next: the first from {@link #nextId} on that can play, or -1. */
    private int nextIdSlot() {
        for (int i = 0; i < ids.size(); i++) {
            int slot = (Math.max(0, nextId) + i) % ids.size();
            if (isPlayable(ids.get(slot))) {
                return slot;
            }
        }
        return -1;
    }

    /** The first AutoSweep row at or after the cue, going round the end of the log; -1 if none. */
    private int nextSweepRow() {
        for (int i = 0; i < log.size(); i++) {
            int index = (Math.max(0, cue) + i) % log.size();
            if (log.get(index).kind == LogItem.Kind.SWEEP) {
                return index;
            }
        }
        return -1;
    }

    private boolean isPlayable(int ref) {
        if (!Cart.isCartRef(ref)) {
            return RadioCatalog.get().get(ref) != null;
        }
        Cart cart = cart(ref);
        return cart != null && (!cart.isSpeech() || SpeechSupport.isAvailable());
    }

    private boolean isOnAirNow() {
        return airTrack >= 0 || airClip != null || !airLiveUrl.isEmpty();
    }

    /** When what is on air ends, or -1 if it runs until stopped. */
    private long currentEnd() {
        if (!airLiveUrl.isEmpty()) {
            return airEnd;
        }
        if (airClip != null) {
            return airStart + airClip.durationTicks();
        }
        RadioCatalog.Track track = RadioCatalog.get().get(airTrack);
        return airStart + (track == null ? 0L : track.durationTicks());
    }

    /** What follows, in order of rank: the Legal ID, the rest of a break, a stream, a timed break, the log. */
    private void onItemEnded(long end) {
        if (idAfterFade) {
            // It ended by itself while it was being faded for the ID.
            if (beginId(end, false, -1)) {
                return;
            }
        } else if (fadeTick >= 0) {
            halt();
            return;
        }
        if (sweepPending) {
            sweepPending = false;
            if (beginId(end, false, -1)) {
                return;
            }
        }
        if (airBreak != 0 && continueBreak(end)) {
            return;
        }
        if (resume != null) {
            Resume back = resume;
            resume = null;
            if (back.end < 0 || back.end > end) {
                stopAir();
                airLiveName = back.name;
                airLiveUrl = back.url;
                airStart = back.start;
                airEnd = back.end;
                onAirLogIndex = back.logIndex;
                return;
            }
        }
        if (stopAfter) {
            stopAfter = false;
            halt();
            return;
        }
        if (!auto) {
            halt();
            return;
        }
        while (!pendingBreaks.isEmpty()) {
            if (startBreak(pendingBreaks.remove(0), end, -1)) {
                return;
            }
        }
        playCue(end);
    }

    private boolean startBreak(int id, long at, int row) {
        airBreak = id;
        breakNext = 0;
        breakRow = row;
        return continueBreak(at);
    }

    /** The break's next item that can play; false, with the break over, when there is none. */
    private boolean continueBreak(long at) {
        AdBreak b = getBreak(airBreak);
        while (b != null && breakNext < b.items.size()) {
            int ref = b.items.get(breakNext++);
            if (isPlayable(ref)) {
                stopAir();
                playAudio(ref, at);
                onAirLogIndex = breakRow;
                return true;
            }
        }
        airBreak = 0;
        breakRow = -1;
        return false;
    }

    private boolean playAudio(int ref, long at) {
        if (!isPlayable(ref)) {
            return false;
        }
        if (Cart.isCartRef(ref)) {
            airClip = cart(ref).toClip(callSign, frequency);
        } else {
            airTrack = ref;
        }
        airRef = ref;
        airStart = at;
        return true;
    }

    /** Clears what is on air, but not a break or stream it interrupted. */
    private void stopAir() {
        airTrack = -1;
        airClip = null;
        airRef = -1;
        airLiveName = "";
        airLiveUrl = "";
        airEnd = -1L;
        onAirLogIndex = -1;
        fadeTick = -1L;
        airId = false;
        tail = null;
        tailCut = -1L;
    }

    /** Forgets everything that was to follow what is on air, for an operator taking over. */
    private void dropFollowUps() {
        airBreak = 0;
        breakRow = -1;
        sweepPending = false;
        idAfterFade = false;
        resume = null;
    }

    /** Off air. */
    private void halt() {
        stopAir();
        dropFollowUps();
        pendingBreaks.clear();
    }

    /**
     * Puts the cued log item on air, starting at the given tick, and cues the one after it. Rows
     * that cannot play (an empty break, an AutoSweep with no Legal ID) are passed over; if none can,
     * the station goes off air.
     */
    private void playCue(long at) {
        for (int tries = log.size(); tries > 0; tries--) {
            if (cue < 0 || cue >= log.size()) {
                cue = 0;
            }
            int row = cue;
            LogItem item = log.get(row);
            cue = (cue + 1) % log.size();
            stopAir();
            boolean ok;
            switch (item.kind) {
                case LIVE:
                    airLiveName = item.liveName;
                    airLiveUrl = item.liveUrl;
                    airStart = at;
                    airEnd = at + item.minutes * 1200L;
                    ok = true;
                    break;
                case BREAK:
                    ok = startBreak(item.ref, at, row);
                    break;
                case SWEEP:
                    ok = beginId(at, false, row);
                    break;
                default:
                    ok = playAudio(item.ref, at);
                    break;
            }
            if (ok) {
                onAirLogIndex = row;
                return;
            }
        }
        halt();
        if (log.isEmpty()) {
            cue = -1;
        }
    }

    private void changed() {
        program = null;
    }

    // --- Operator actions (server side) ---

    public void go(long now) {
        dropFollowUps();
        playCue(now);
        changed();
    }

    public void fadeStop(long now) {
        if (isOnAirNow()) {
            idAfterFade = false;
            if (fadeTick < 0) {
                fadeTick = now;
            }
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
        if (slot < 0 || slot >= HOT_BUTTONS || !isPlayable(hot[slot])) {
            return;
        }
        dropFollowUps();
        stopAir();
        playAudio(hot[slot], now);
        changed();
    }

    /** Puts a live stream on air until Go or Fade/Stop. */
    public void takeLive(LiveSource source, long now) {
        dropFollowUps();
        stopAir();
        airLiveName = source.name;
        airLiveUrl = source.url;
        airEnd = -1L;
        airStart = now;
        changed();
    }

    public void setHot(int slot, int ref) {
        if (slot < 0 || slot >= HOT_BUTTONS || (ref != -1 && !exists(ref))) {
            return;
        }
        hot[slot] = ref;
        changed();
    }

    /** Whether a track index or cart ref names something this station has. */
    private boolean exists(int ref) {
        return Cart.isCartRef(ref) ? cart(ref) != null : RadioCatalog.get().get(ref) != null;
    }

    /** Adds a track or cart after log row {@code after}, or at the end for -1. */
    public void addToLog(int ref, int after) {
        if (exists(ref)) {
            addItem(LogItem.audio(ref), after);
        }
    }

    public void addLiveToLog(LiveSource source, int minutes, int after) {
        addItem(LogItem.live(source.name, source.url, minutes), after);
    }

    public void addBreakToLog(int id, int after) {
        if (getBreak(id) != null) {
            addItem(LogItem.adBreak(id), after);
        }
    }

    public void addSweepToLog(int after) {
        addItem(LogItem.sweep(), after);
    }

    private void addItem(LogItem item, int after) {
        if (log.size() >= MAX_LOG) {
            return;
        }
        int at = after < 0 || after >= log.size() ? log.size() : after + 1;
        log.add(at, item);
        if (cue < 0) {
            cue = at;
        } else if (cue >= at) {
            cue++;
        }
        // Rows put in right after the one on air are next: the cue pointed at the row they pushed down.
        if (onAirLogIndex >= 0 && at == onAirLogIndex + 1 && cue == at + 1) {
            cue = at;
        }
        shiftRows(at, 1);
        changed();
    }

    /** Keeps the remembered rows on their items after rows from {@code from} on moved by {@code by}. */
    private void shiftRows(int from, int by) {
        if (onAirLogIndex >= from) {
            onAirLogIndex += by;
        }
        if (breakRow >= from) {
            breakRow += by;
        }
        if (resume != null && resume.logIndex >= from) {
            resume.logIndex += by;
        }
    }

    public void removeFromLog(int index) {
        if (index < 0 || index >= log.size()) {
            return;
        }
        log.remove(index);
        if (onAirLogIndex == index) {
            onAirLogIndex = -1;
        }
        if (breakRow == index) {
            breakRow = -1;
        }
        if (resume != null && resume.logIndex == index) {
            resume.logIndex = -1;
        }
        shiftRows(index + 1, -1);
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
        breakRow = swapIndex(breakRow, index, other);
        if (resume != null) {
            resume.logIndex = swapIndex(resume.logIndex, index, other);
        }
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
        forgetRows();
        changed();
    }

    private void forgetRows() {
        onAirLogIndex = -1;
        breakRow = -1;
        if (resume != null) {
            resume.logIndex = -1;
        }
    }

    /** Fills the log with all the library's music, in order or shuffled. */
    public void fillLog(boolean shuffle, long seed) {
        log.clear();
        addMusic();
        if (shuffle) {
            Collections.shuffle(log, new Random(seed));
        }
        cue = log.isEmpty() ? -1 : 0;
        forgetRows();
        changed();
    }

    private void addMusic() {
        for (RadioCatalog.Track track : RadioCatalog.get().getTracks()) {
            if (!track.spot && log.size() < MAX_LOG) {
                log.add(LogItem.audio(track.index));
            }
        }
    }

    // --- Spots, breaks and Legal IDs (server side) ---

    /** Adds a recording by address. False when the station has as many as it can hold. */
    public boolean addSpot(LiveSource source, long durationMs) {
        if (carts.size() >= MAX_CARTS) {
            return false;
        }
        carts.add(Cart.recording(nextCart++, source.name, source.url, durationMs));
        changed();
        return true;
    }

    /** Removes a cart and every place it was used. What is on air now is left to finish. */
    public void removeCart(int id) {
        if (!carts.removeIf(c -> c.id == id)) {
            return;
        }
        int ref = Cart.refOf(id);
        for (int i = log.size() - 1; i >= 0; i--) {
            if (log.get(i).kind == LogItem.Kind.AUDIO && log.get(i).ref == ref) {
                removeFromLog(i);
            }
        }
        for (int i = 0; i < HOT_BUTTONS; i++) {
            if (hot[i] == ref) {
                hot[i] = -1;
            }
        }
        for (AdBreak b : breaks) {
            for (int i = b.items.size() - 1; i >= 0; i--) {
                if (b.items.get(i) == ref) {
                    removeBreakItem(b.id, i);
                }
            }
        }
        for (int i = ids.size() - 1; i >= 0; i--) {
            if (ids.get(i) == ref) {
                removeIdSlot(i);
            }
        }
        changed();
    }

    /** A new, empty break named with the lowest free number. */
    public void addBreak() {
        if (breaks.size() >= MAX_BREAKS) {
            return;
        }
        int number = 1;
        while (breakNamed("Break " + number)) {
            number++;
        }
        breaks.add(new AdBreak(nextBreak++, "Break " + number));
        changed();
    }

    private boolean breakNamed(String name) {
        for (AdBreak b : breaks) {
            if (b.getName().equalsIgnoreCase(name)) {
                return true;
            }
        }
        return false;
    }

    public void removeBreak(int id) {
        if (!breaks.removeIf(b -> b.id == id)) {
            return;
        }
        for (int i = log.size() - 1; i >= 0; i--) {
            if (log.get(i).kind == LogItem.Kind.BREAK && log.get(i).ref == id) {
                removeFromLog(i);
            }
        }
        pendingBreaks.remove((Integer) id);
        changed();
    }

    public void editBreak(int id, String name, String minutes) {
        AdBreak b = getBreak(id);
        if (b != null) {
            b.setName(name);
            b.setMinutes(minutes);
            changed();
        }
    }

    public void addToBreak(int id, int ref) {
        AdBreak b = getBreak(id);
        if (b != null && exists(ref) && b.items.size() < AdBreak.MAX_ITEMS) {
            b.items.add(ref);
            changed();
        }
    }

    public void removeBreakItem(int id, int index) {
        AdBreak b = getBreak(id);
        if (b == null || index < 0 || index >= b.items.size()) {
            return;
        }
        b.items.remove(index);
        if (airBreak == id && index < breakNext) {
            breakNext--;
        }
        changed();
    }

    public void moveBreakItem(int id, int index, int direction) {
        AdBreak b = getBreak(id);
        int other = index + (direction < 0 ? -1 : 1);
        if (b == null || index < 0 || other < 0 || index >= b.items.size() || other >= b.items.size()) {
            return;
        }
        Collections.swap(b.items, index, other);
        changed();
    }

    public void toggleSweep() {
        sweep = !sweep;
        changed();
    }

    public void toggleSweepFade() {
        sweepFade = !sweepFade;
        changed();
    }

    /** The operator's own sweep: as on the hour, or simply the Legal ID when the station is off air. */
    public void sweepNow(long now) {
        if (isOnAirNow()) {
            if (fadeTick < 0 && !airId) {
                startSweep(now);
            }
        } else {
            beginId(now, false, -1);
        }
        changed();
    }

    /** Lets a track or spot serve as a Legal ID. Several take turns. */
    public void addId(int ref) {
        if (exists(ref) && ids.size() < MAX_IDS && !ids.contains(ref)) {
            ids.add(ref);
            changed();
        }
    }

    /** Adds a spoken Legal ID, or with the id of one already there, replaces its words and voice. */
    public void setSpokenId(int cartId, String text, String voice) {
        String words = text.trim().replaceAll("\\p{Cntrl}", "");
        if (words.length() > Cart.MAX_TEXT) {
            words = words.substring(0, Cart.MAX_TEXT);
        }
        // Punctuation alone gives a voice nothing to say.
        if (!words.matches(".*[\\p{L}\\p{N}].*") || !voice.matches("[A-Za-z0-9_-]{0,48}")) {
            return;
        }
        for (int i = 0; i < carts.size(); i++) {
            if (carts.get(i).id == cartId && carts.get(i).isSpeech()) {
                carts.set(i, Cart.speech(cartId, words, voice));
                changed();
                return;
            }
        }
        if (cartId == 0 && carts.size() < MAX_CARTS && ids.size() < MAX_IDS) {
            Cart cart = Cart.speech(nextCart++, words, voice);
            carts.add(cart);
            ids.add(cart.ref());
            changed();
        }
    }

    /** Takes a Legal ID out of the list; a spoken one is gone, a track or spot stays where it is. */
    public void removeId(int slot) {
        if (slot < 0 || slot >= ids.size()) {
            return;
        }
        Cart cart = cart(ids.get(slot));
        if (cart != null && cart.isSpeech()) {
            removeCart(cart.id);
        } else {
            removeIdSlot(slot);
        }
        changed();
    }

    private void removeIdSlot(int slot) {
        ids.remove(slot);
        if (nextId > slot) {
            nextId--;
        }
        if (nextId >= ids.size()) {
            nextId = 0;
        }
    }

    /** A client synthesized a spoken ID and says how long it is, for the words with this hash. */
    public void measured(int cartId, long ms, int hash) {
        Cart cart = cart(Cart.refOf(cartId));
        if (cart != null && cart.isSpeech() && cart.speechHash(callSign, frequency) == hash) {
            cart.setMeasured(ms, hash);
            changed();
        }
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
            program = buildProgram(tail, tailCut, fadeTick);
        }
        return program;
    }

    private StationProgram buildProgram(@Nullable StationProgram under, long cut, long fade) {
        return new StationProgram(id, callSign, frequency, airTrack, airStart, fade, airLiveName, airLiveUrl, airClip,
                under, cut, standby());
    }

    /** The next Legal ID, for clients to have ready: a voice takes seconds to start up. */
    @Nullable
    private Clip standby() {
        int slot = sweep || nextSweepRow() >= 0 ? nextIdSlot() : -1;
        if (slot < 0) {
            return null;
        }
        Cart cart = cart(ids.get(slot));
        return cart == null ? Clip.track(ids.get(slot)) : cart.toClip(callSign, frequency);
    }

    @Nullable
    public Cart cart(int ref) {
        if (Cart.isCartRef(ref)) {
            for (Cart cart : carts) {
                if (cart.ref() == ref) {
                    return cart;
                }
            }
        }
        return null;
    }

    public List<Cart> getCarts() {
        return Collections.unmodifiableList(carts);
    }

    @Nullable
    public AdBreak getBreak(int id) {
        for (AdBreak b : breaks) {
            if (b.id == id) {
                return b;
            }
        }
        return null;
    }

    public List<AdBreak> getBreaks() {
        return Collections.unmodifiableList(breaks);
    }

    /** Legal IDs, as track indices and cart refs, in the order they take turns. */
    public List<Integer> getIds() {
        return Collections.unmodifiableList(ids);
    }

    /** Whose turn it is, passing over those that cannot play; -1 for none. */
    public int getNextId() {
        return nextIdSlot();
    }

    /** Whether a Legal ID aired so close before this tick that a sweep then would only repeat it. */
    public boolean isIdRecent(long tick) {
        return lastIdTick >= 0 && tick - lastIdTick < ID_RECENT_TICKS;
    }

    public boolean isSweep() {
        return sweep;
    }

    public boolean isSweepFade() {
        return sweepFade;
    }

    /** The name of a track or cart, for the screen. */
    public String audioTitle(int ref) {
        Cart cart = cart(ref);
        if (cart != null) {
            return cart.isSpeech() ? cart.displayText(callSign, frequency) : cart.name;
        }
        RadioCatalog.Track t = RadioCatalog.get().get(ref);
        return t == null ? "?" : t.title;
    }

    public long audioMs(int ref) {
        Cart cart = cart(ref);
        if (cart != null) {
            return cart.durationMs(callSign, frequency);
        }
        RadioCatalog.Track t = RadioCatalog.get().get(ref);
        return t == null ? 0L : t.durationMs;
    }

    public String itemTitle(LogItem item) {
        switch (item.kind) {
            case LIVE:
                return item.liveName;
            case BREAK: {
                AdBreak b = getBreak(item.ref);
                return b == null ? "?" : b.getName() + " (" + b.items.size() + ")";
            }
            case SWEEP:
                return "AutoSweep: Legal ID";
            default:
                return audioTitle(item.ref);
        }
    }

    /** How long a log row plays, in ticks. */
    public long itemTicks(LogItem item) {
        switch (item.kind) {
            case LIVE:
                return item.minutes * 1200L;
            case BREAK: {
                AdBreak b = getBreak(item.ref);
                return b == null ? 0L : breakTicks(b, 0);
            }
            case SWEEP:
                int slot = nextIdSlot();
                return slot < 0 ? 0L : toTicks(audioMs(ids.get(slot)));
            default:
                return toTicks(audioMs(item.ref));
        }
    }

    private long breakTicks(AdBreak b, int from) {
        long total = 0L;
        for (int i = from; i < b.items.size(); i++) {
            total += toTicks(audioMs(b.items.get(i)));
        }
        return total;
    }

    private static long toTicks(long ms) {
        return (ms + 49L) / 50L;
    }

    /** When the log moves on from what is on air: the end of the whole break during one. -1 as {@link #getAirEnd}. */
    public long getLogResumeTick() {
        long end = getAirEnd();
        AdBreak b = getBreak(airBreak);
        return end < 0 || b == null ? end : end + breakTicks(b, breakNext);
    }

    /** What kind of event is on air: "Break 5, 2 of 6", "Legal ID", or "" for ordinary programme. */
    public String getAirEvent() {
        if (airId) {
            return "Legal ID";
        }
        AdBreak b = getBreak(airBreak);
        return b == null ? "" : b.getName() + ", " + breakNext + " of " + b.items.size();
    }

    public boolean isAirId() {
        return airId;
    }

    /** The track or cart on air, or -1. */
    public int getAirRef() {
        return airRef;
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
        NBTTagList cartList = new NBTTagList();
        for (Cart cart : carts) {
            cartList.appendTag(cart.write());
        }
        tag.setTag("Carts", cartList);
        NBTTagList breakList = new NBTTagList();
        for (AdBreak b : breaks) {
            breakList.appendTag(b.write());
        }
        tag.setTag("Breaks", breakList);
        tag.setIntArray("Ids", toArray(ids));
        tag.setInteger("NextCart", nextCart);
        tag.setInteger("NextBreak", nextBreak);
        tag.setInteger("NextId", nextId);
        tag.setBoolean("Sweep", sweep);
        tag.setBoolean("SweepFade", sweepFade);
        tag.setLong("LastMinute", lastMinute);
        tag.setLong("LastId", lastIdTick);
        if (airClip != null) {
            tag.setTag("AirClip", airClip.write());
        }
        tag.setInteger("AirRef", airRef);
        tag.setBoolean("AirId", airId);
        tag.setInteger("AirBreak", airBreak);
        tag.setInteger("BreakNext", breakNext);
        tag.setInteger("BreakRow", breakRow);
        tag.setIntArray("Pending", toArray(pendingBreaks));
        tag.setBoolean("SweepPending", sweepPending);
        tag.setBoolean("IdAfterFade", idAfterFade);
        if (resume != null) {
            NBTTagCompound r = new NBTTagCompound();
            r.setString("Name", resume.name);
            r.setString("Url", resume.url);
            r.setLong("Start", resume.start);
            r.setLong("End", resume.end);
            r.setInteger("Row", resume.logIndex);
            tag.setTag("Resume", r);
        }
        if (tail != null) {
            tag.setTag("Tail", tail.write());
            tag.setLong("TailCut", tailCut);
        }
        return tag;
    }

    private static int[] toArray(List<Integer> list) {
        return list.stream().mapToInt(Integer::intValue).toArray();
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
                s.log.add(LogItem.audio(t));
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
        if (!tag.hasKey("Ids")) {
            // Saved before station events existed.
            s.addDefaultId();
            return s;
        }
        NBTTagList cartList = tag.getTagList("Carts", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < cartList.tagCount() && i < MAX_CARTS; i++) {
            s.carts.add(Cart.read(cartList.getCompoundTagAt(i)));
        }
        NBTTagList breakList = tag.getTagList("Breaks", Constants.NBT.TAG_COMPOUND);
        for (int i = 0; i < breakList.tagCount() && i < MAX_BREAKS; i++) {
            s.breaks.add(AdBreak.read(breakList.getCompoundTagAt(i)));
        }
        for (int ref : tag.getIntArray("Ids")) {
            s.ids.add(ref);
        }
        s.nextCart = Math.max(1, tag.getInteger("NextCart"));
        s.nextBreak = Math.max(1, tag.getInteger("NextBreak"));
        s.nextId = tag.getInteger("NextId");
        s.sweep = tag.getBoolean("Sweep");
        s.sweepFade = tag.getBoolean("SweepFade");
        s.lastMinute = tag.getLong("LastMinute");
        s.lastIdTick = tag.getLong("LastId");
        s.airClip = tag.hasKey("AirClip") ? Clip.read(tag.getCompoundTag("AirClip")) : null;
        s.airRef = tag.getInteger("AirRef");
        s.airId = tag.getBoolean("AirId");
        s.airBreak = tag.getInteger("AirBreak");
        s.breakNext = tag.getInteger("BreakNext");
        s.breakRow = tag.getInteger("BreakRow");
        for (int b : tag.getIntArray("Pending")) {
            s.pendingBreaks.add(b);
        }
        s.sweepPending = tag.getBoolean("SweepPending");
        s.idAfterFade = tag.getBoolean("IdAfterFade");
        if (tag.hasKey("Resume")) {
            NBTTagCompound r = tag.getCompoundTag("Resume");
            s.resume = new Resume(r.getString("Name"), r.getString("Url"), r.getLong("Start"), r.getLong("End"), r.getInteger("Row"));
        }
        if (tag.hasKey("Tail")) {
            s.tail = StationProgram.read(tag.getCompoundTag("Tail"));
            s.tailCut = tag.getLong("TailCut");
        }
        return s;
    }
}
