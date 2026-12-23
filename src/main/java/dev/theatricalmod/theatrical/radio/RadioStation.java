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
 * the Special Events tab stays on air until Go or Fade/Stop; one in the log plays for its set time.
 *
 * Station events rank above the programme. An ad break airs whole, where the log lists it or at
 * set times past the hour once the song ends. AutoSweep airs the Legal ID so that it ends on the
 * hour by the server's real clock, cutting or fading what is playing; an ad finishes first, a live
 * stream comes back afterwards, and the log moves on to its next AutoSweep row if it has one. After
 * a Legal ID the station always goes on, whatever Auto and Stop After say: they are about the
 * programme, and an ID is not part of it.
 *
 * Any row can be given a set length, and fades out to end on it. A music row picks songs from the
 * library until a time past the hour, or until the Legal ID is due, so that an hour comes out even.
 * It is measured against the real clock as it runs, since a busy server's ticks are not.
 *
 * The studio's microphone goes over all of this and changes none of it.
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
    public static final int MAX_ROW_SECONDS = 24 * 3600;
    public static final int MIN_ROW_SECONDS = 5;
    public static final int MAX_CARTS = 64;
    public static final int MAX_BREAKS = 16;
    public static final int MAX_IDS = 8;
    public static final String DEFAULT_ID = "You are listening to {call} {freq} FM. Alto.";

    /** How long the interrupted song is still heard under a Legal ID before it is cut, at most. */
    private static final long CUT_TICKS = 40L;
    /** A Legal ID the log aired this shortly before the hour counts as the hour's: ten minutes. */
    private static final long ID_RECENT_TICKS = 12_000L;
    private static final long HOUR_MS = 3_600_000L;
    /** A clock that jumped further than this (a server stopped, a paused game) is not made up for. */
    private static final long MAX_CLOCK_GAP_MS = 30_000L;
    /** An ID longer than this does not start any earlier before the hour. */
    private static final long MAX_LEAD_MS = 300_000L;
    /** A gap shorter than this, before the time a music row plays to, is not worth a song. */
    private static final long MIN_MUSIC_TICKS = 100L;
    /** The microphone closes when nothing has come from it for this long. */
    private static final long MIC_TIMEOUT_TICKS = 100L;

    /**
     * One log row: a piece of audio (a library track or one of the station's carts), a live stream,
     * an ad break, the AutoSweep event, or music from the library until a set time. Its title and
     * length depend on the station's lists, so ask the station for them.
     */
    public static final class LogItem {
        public enum Kind { AUDIO, LIVE, BREAK, SWEEP, MUSIC }

        /** For {@link #seconds} of a MUSIC row: until the Legal ID is due. */
        public static final int UNTIL_ID = -1;

        public final Kind kind;
        /** AUDIO: a track index or cart ref. BREAK: the break's id. SWEEP: its Legal ID, or -1 for the next in turn. */
        public final int ref;
        public final String liveName;
        public final String liveUrl;
        /**
         * LIVE: how long it plays. AUDIO, BREAK: the length it is held to, or 0 for its own.
         * MUSIC: the second of the hour it plays until, 1 to 3600, or {@link #UNTIL_ID}.
         */
        public final int seconds;

        private LogItem(Kind kind, int ref, String liveName, String liveUrl, int seconds) {
            this.kind = kind;
            this.ref = ref;
            this.liveName = liveName;
            this.liveUrl = liveUrl;
            this.seconds = seconds;
        }

        public static LogItem audio(int ref) {
            return new LogItem(Kind.AUDIO, ref, "", "", 0);
        }

        public static LogItem live(String name, String url, int seconds) {
            return new LogItem(Kind.LIVE, -1, name, url, clampLength(seconds));
        }

        public static LogItem adBreak(int id) {
            return new LogItem(Kind.BREAK, id, "", "", 0);
        }

        public static LogItem sweep(int ref) {
            return new LogItem(Kind.SWEEP, ref, "", "", 0);
        }

        public static LogItem music(int until) {
            return new LogItem(Kind.MUSIC, -1, "", "", until < 0 || until > HourTime.HOUR ? UNTIL_ID
                    : until == 0 ? HourTime.HOUR : until);
        }

        private static int clampLength(int seconds) {
            return Math.max(MIN_ROW_SECONDS, Math.min(MAX_ROW_SECONDS, seconds));
        }

        /** The same row with another {@link #seconds}; an AutoSweep row has none. */
        LogItem withSeconds(int value) {
            switch (kind) {
                case MUSIC:
                    return music(value);
                case SWEEP:
                    return this;
                default:
                    return new LogItem(kind, ref, liveName, liveUrl,
                            value <= 0 && kind != Kind.LIVE ? 0 : clampLength(value));
            }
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
                    break;
                case BREAK:
                    tag.setInteger("Break", ref);
                    break;
                case SWEEP:
                    tag.setBoolean("Sweep", true);
                    tag.setInteger("Id", ref);
                    break;
                case MUSIC:
                    tag.setBoolean("Music", true);
                    break;
                default:
                    tag.setInteger("T", ref);
                    break;
            }
            if (seconds != 0) {
                tag.setInteger("Sec", seconds);
            }
            return tag;
        }

        static LogItem read(NBTTagCompound tag) {
            int seconds = tag.getInteger("Sec");
            if (tag.hasKey("Url")) {
                // "Min" is from before a stream could be set to the second.
                return live(tag.getString("Name"), tag.getString("Url"), tag.hasKey("Min") ? tag.getInteger("Min") * 60 : seconds);
            }
            if (tag.getBoolean("Sweep")) {
                return sweep(tag.hasKey("Id") ? tag.getInteger("Id") : -1);
            }
            if (tag.getBoolean("Music")) {
                return music(seconds);
            }
            return (tag.hasKey("Break") ? adBreak(tag.getInteger("Break")) : audio(tag.getInteger("T"))).withSeconds(seconds);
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

    private final Random random = new Random();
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
    /** When what is on air has to end, if that is before its own end, or -1. */
    private long airLimit = -1L;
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
    /** The Legal ID on air was the next in turn, so the turn passes when it ends. */
    private boolean airIdTurn = false;
    /** What is on air was picked by a music row. */
    private boolean airMusic = false;
    /** The break on air (or interrupted by a Legal ID), or 0; the item it plays next; its log row or -1. */
    private int airBreak = 0;
    private int breakNext = 0;
    private int breakRow = -1;
    /** When the break on air has to end, or -1. */
    private long breakEnd = -1L;
    /** The real time a music row under way plays until, or -1 when none is; that as a tick; its log row or -1. */
    private long musicUntil = -1L;
    private long musicEnd = -1L;
    private int musicRow = -1;
    /** The song it plays after this one, chosen early so that clients can fetch it, or -1. */
    private int musicNext = -1;
    /** Songs the music rows have played since they last went through the whole library. */
    private final List<Integer> musicPlayed = new ArrayList<>();
    /** Breaks whose time has come, waiting for the song to end. */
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
    /** The server's real clock, in its own time zone, and the tick it was read at. */
    private long clockMs = -1L;
    private long clockTick = 0L;
    private long lastIdTick = -1L;

    /** The studio's two microphones: the main one, and the guest's. */
    public static final int MAIN_MIC = 0;
    public static final int GUEST_MIC = 1;
    public static final int MICS = 2;
    /** Who has each microphone open, or null; their name; when it was last heard from. */
    private final UUID[] micPlayer = new UUID[MICS];
    private final String[] micName = {"", ""};
    private final long[] micHeard = new long[MICS];
    /** Whether the guest's microphone may be used, by anyone at the desk. */
    private boolean guestMode;
    /** The station's logo, a small PNG, or empty. */
    private byte[] logo = new byte[0];
    private TemperatureUnit temperatureUnit = TemperatureUnit.FAHRENHEIT;

    @Nullable
    private StationProgram program;

    public enum TemperatureUnit { FAHRENHEIT, CELSIUS, HIDDEN }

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
        copy.closeMics();
        copy.program = null;
        return copy;
    }

    // --- Running ---

    /**
     * Advances the station to this world tick. {@code localMs} is the server's real clock in its
     * own time zone, which AutoSweep and timed breaks go by. True if the station changed.
     */
    public boolean update(long now, long localMs) {
        boolean changed = checkClock(now, localMs) | trackMusic();
        for (int mic = 0; mic < MICS; mic++) {
            if (micPlayer[mic] != null && now - micHeard[mic] > MIC_TIMEOUT_TICKS) {
                closeMic(mic);
                changed = true;
            }
        }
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
     * What the real clock brings since the last tick: AutoSweep, timed so the Legal ID ends on the
     * hour, and breaks set for this moment. Time that passed unseen (the server was stopped, or a
     * single-player game paused) is not made up for: a Legal ID at twenty past would be worse than none.
     */
    private boolean checkClock(long now, long localMs) {
        long last = clockMs;
        clockMs = localMs;
        clockTick = now;
        if (last < 0 || localMs <= last || localMs - last > MAX_CLOCK_GAP_MS || !auto || !isOnAirNow() || fadeTick >= 0) {
            return false;
        }
        boolean changed = false;
        for (AdBreak b : breaks) {
            // A stream taken live has no end for a break to wait for.
            boolean endless = !airLiveUrl.isEmpty() && airEnd < 0;
            if (b.airsBetween(last, localMs) && b.id != airBreak && !pendingBreaks.contains(b.id) && !endless) {
                pendingBreaks.add(b.id);
                changed = true;
            }
        }
        if (sweep && !isIdRecent(now)) {
            // Where the hour less the ID's length lies between the last tick and this one.
            long lead = sweepLeadMs();
            if (Math.floorDiv(localMs + lead, HOUR_MS) != Math.floorDiv(last + lead, HOUR_MS)) {
                changed |= startSweep(now);
            }
        }
        return changed;
    }

    /** How long before the hour AutoSweep starts, for the Legal ID to end on it. */
    private long sweepLeadMs() {
        return idLeadMs(sweepRef()) + (sweepFade && airBreak == 0 ? StationProgram.FADE_TICKS * 50L : 0L);
    }

    private long idLeadMs(int ref) {
        return ref == -1 ? 0L : Math.min(MAX_LEAD_MS, toTicks(audioMs(ref)) * 50L);
    }

    /** The real time at a tick near now. */
    private long localAt(long tick) {
        return clockMs + (tick - clockTick) * 50L;
    }

    /** The AutoSweep event: gets the next Legal ID on air over whatever is playing. */
    private boolean startSweep(long now) {
        if (sweepRef() == -1) {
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
     * Puts a Legal ID on air. {@code interrupts}: over what is playing, which is then heard
     * under the ID until the cut (or has just been faded out). {@code row} is the log's AutoSweep
     * row it came from, or -1 for the clock's sweep, which moves the log on to its next AutoSweep
     * row if it has one. The row says which ID it is, or leaves it to whose turn it is. A live
     * stream comes back after the ID instead, and the log stays put.
     */
    private boolean beginId(long at, boolean interrupts, int row) {
        boolean liveOn = interrupts && isLiveUnfinished(at);
        int target = row >= 0 || liveOn ? row : nextSweepRow();
        int ref = idOf(target);
        if (ref == -1) {
            return false;
        }
        boolean turn = target < 0 || log.get(target).ref != ref;
        StationProgram under = null;
        long cut = at;
        if (interrupts && isOnAirNow() && (liveOn || !idAfterFade)) {
            under = buildProgram(null, -1L, -1L, false);
        }
        if (liveOn) {
            resume = new Resume(airLiveName, airLiveUrl, airStart, airEnd, onAirLogIndex);
        } else if (row < 0) {
            endMusic();
            if (target >= 0) {
                cue = (target + 1) % log.size();
            }
        }
        boolean faded = idAfterFade;
        stopAir();
        idAfterFade = false;
        playAudio(ref, at);
        if (!faded) {
            cut = at + Math.min(CUT_TICKS, (currentEnd() - at) / 2L);
        }
        airId = true;
        airIdTurn = turn;
        lastIdTick = at;
        onAirLogIndex = liveOn ? resume.logIndex : target;
        tail = under;
        tailCut = cut;
        return true;
    }

    private boolean isLiveUnfinished(long at) {
        return !airLiveUrl.isEmpty() && (airEnd < 0 || airEnd > at);
    }

    /** The Legal ID an AutoSweep row airs, or for row -1 the next in turn; -1 when none can play. */
    private int idOf(int row) {
        int own = row < 0 ? -1 : log.get(row).ref;
        if (own != -1 && ids.contains(own) && isPlayable(own)) {
            return own;
        }
        int slot = nextIdSlot();
        return slot < 0 ? -1 : ids.get(slot);
    }

    /** The Legal ID a sweep would air now, or -1. */
    private int sweepRef() {
        return idOf(isLiveUnfinished(clockTick) ? -1 : nextSweepRow());
    }

    /** The Legal ID whose turn it is: the first from {@link #nextId} on that can play, or -1. */
    private int nextIdSlot() {
        for (int i = 0; i < ids.size(); i++) {
            int slot = (Math.max(0, nextId) + i) % ids.size();
            if (isPlayable(ids.get(slot))) {
                return slot;
            }
        }
        return -1;
    }

    /** The turn passes once an ID has been heard to its end, so one that was stopped comes again. */
    private void passTurn() {
        int slot = ids.indexOf(airRef);
        if (slot >= 0) {
            nextId = (slot + 1) % ids.size();
        }
    }

    /** The first AutoSweep row at or after the cue, going round the end of the log; -1 if none. */
    private int nextSweepRow() {
        return nextSweepRow(Math.max(0, cue));
    }

    private int nextSweepRow(int from) {
        for (int i = 0; i < log.size(); i++) {
            int index = (from + i) % log.size();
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
        long end = ownEnd();
        return airLimit < 0 ? end : Math.min(end, Math.max(airStart, airLimit));
    }

    /** When a track or clip ends if nothing cuts it short. */
    private long ownEnd() {
        if (airClip != null) {
            return airStart + airClip.durationTicks();
        }
        RadioCatalog.Track track = RadioCatalog.get().get(airTrack);
        return airStart + (track == null ? 0L : track.durationTicks());
    }

    /** When an item that ends before its own end starts fading out, or -1. */
    private long lengthFade() {
        boolean shortened = airLiveUrl.isEmpty() ? isOnAirNow() && currentEnd() < ownEnd() : airEnd >= 0;
        return shortened ? Math.max(airStart, currentEnd() - StationProgram.FADE_TICKS) : -1L;
    }

    /**
     * What follows, in order of rank: the Legal ID, the rest of a break, a stream, a timed break,
     * a music row's next song, the log.
     */
    private void onItemEnded(long end) {
        boolean wasId = airId;
        if (wasId && airIdTurn) {
            passTurn();
        }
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
        // A Legal ID is no reason to stop: the programme it came before, or cut into, goes on.
        if (!wasId && (stopAfter || !auto && musicUntil < 0)) {
            halt();
            return;
        }
        while (!pendingBreaks.isEmpty()) {
            if (startBreak(pendingBreaks.remove(0), end, -1, 0)) {
                return;
            }
        }
        if (continueMusic(end)) {
            return;
        }
        playCue(end);
    }

    /** {@code seconds}: the length it is held to, or 0. */
    private boolean startBreak(int id, long at, int row, int seconds) {
        airBreak = id;
        breakNext = 0;
        breakRow = row;
        breakEnd = seconds > 0 ? at + seconds * 20L : -1L;
        return continueBreak(at);
    }

    /** The break's next item that can play; false, with the break over, when there is none. */
    private boolean continueBreak(long at) {
        AdBreak b = getBreak(airBreak);
        while (b != null && breakNext < b.items.size() && (breakEnd < 0 || at < breakEnd)) {
            int ref = b.items.get(breakNext++);
            if (isPlayable(ref)) {
                stopAir();
                playAudio(ref, at);
                airLimit = breakEnd;
                onAirLogIndex = breakRow;
                return true;
            }
        }
        endBreak();
        return false;
    }

    private void endBreak() {
        airBreak = 0;
        breakRow = -1;
        breakEnd = -1L;
    }

    // --- Music until a set time ---

    /**
     * The real time a music row reached at {@code from} plays until, or -1 when that has already
     * passed this hour. {@code wrap}: then take the next hour's instead.
     */
    private long musicTarget(int row, long from, boolean wrap) {
        LogItem item = log.get(row);
        // A few seconds before the hour is as good as the hour: an ID that ran a little early.
        long hour = Math.floorDiv(from + 5000L, HOUR_MS) * HOUR_MS;
        if (item.seconds != LogItem.UNTIL_ID) {
            long target = hour + item.seconds * 1000L;
            return target > from + 5000L ? target : wrap ? target + HOUR_MS : -1L;
        }
        long target = hour + HOUR_MS - idLeadMs(idOf(nextSweepRow(row + 1)));
        long tick = clockTick + (target - clockMs) / 50L;
        // The ID is due now, or has just been heard: the one after it, then.
        return target < from + 5000L || isIdRecent(tick) ? target + HOUR_MS : target;
    }

    private boolean startMusic(int row, long at, boolean wrap) {
        long until = musicTarget(row, localAt(at), wrap);
        if (until < 0) {
            return false;
        }
        musicUntil = until;
        musicEnd = clockTick + (until - clockMs) / 50L;
        musicRow = row;
        musicNext = -1;
        return continueMusic(at);
    }

    /** The music row's next song; false, with the row over, when its time has come. */
    private boolean continueMusic(long at) {
        long left = musicEnd - at;
        int track = musicUntil < 0 || left < MIN_MUSIC_TICKS ? -1 : isPlayable(musicNext) ? musicNext : pickMusic(left, airTrack);
        if (track < 0) {
            endMusic();
            return false;
        }
        stopAir();
        playAudio(track, at);
        airMusic = true;
        airLimit = musicEnd;
        onAirLogIndex = musicRow;
        musicPlayed.add(track);
        long after = musicEnd - ownEnd();
        musicNext = after < MIN_MUSIC_TICKS ? -1 : pickMusic(after, track);
        return true;
    }

    private void endMusic() {
        musicUntil = -1L;
        musicEnd = -1L;
        musicRow = -1;
        musicNext = -1;
    }

    /**
     * A song for the next {@code left} ticks, at random among those not heard since the library was
     * last gone through. One that would end just before the time leaves a gap nothing fits in, so
     * near the end it takes one that runs a little over, to be faded.
     */
    private int pickMusic(long left, int previous) {
        List<RadioCatalog.Track> fresh = freshMusic(previous);
        if (fresh.isEmpty()) {
            musicPlayed.clear();
            fresh = freshMusic(previous);
        }
        if (fresh.isEmpty()) {
            return -1;
        }
        List<RadioCatalog.Track> close = new ArrayList<>();
        List<RadioCatalog.Track> roomy = new ArrayList<>();
        List<RadioCatalog.Track> over = new ArrayList<>();
        for (RadioCatalog.Track t : fresh) {
            long d = t.durationTicks();
            if (d >= left) {
                over.add(t);
                if (d < left + 900L) {
                    close.add(t);
                }
            } else if (left - d >= 2400L) {
                roomy.add(t);
            }
        }
        List<RadioCatalog.Track> from = !close.isEmpty() ? close : !roomy.isEmpty() ? roomy : !over.isEmpty() ? over : fresh;
        return from.get(random.nextInt(from.size())).index;
    }

    private List<RadioCatalog.Track> freshMusic(int previous) {
        List<RadioCatalog.Track> fresh = new ArrayList<>();
        for (RadioCatalog.Track t : RadioCatalog.get().getTracks()) {
            if (!t.spot && t.index != previous && !musicPlayed.contains(t.index)) {
                fresh.add(t);
            }
        }
        return fresh;
    }

    /**
     * Keeps a music row's end on the real clock: at less than twenty ticks a second, an hour of
     * ticks is longer than an hour. Small differences are left alone, more closely near the end.
     */
    private boolean trackMusic() {
        if (musicUntil < 0) {
            return false;
        }
        long end = clockTick + Math.max(0L, musicUntil - clockMs) / 50L;
        if (Math.abs(end - musicEnd) <= (end - clockTick < 400L ? 4L : 20L)) {
            return false;
        }
        musicEnd = end;
        if (!airMusic) {
            return false;
        }
        long before = currentEnd();
        airLimit = end;
        return currentEnd() != before;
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
        airLimit = -1L;
        airId = false;
        airIdTurn = false;
        airMusic = false;
        tail = null;
        tailCut = -1L;
    }

    /** Forgets everything that was to follow what is on air, for an operator taking over. */
    private void dropFollowUps() {
        endBreak();
        endMusic();
        sweepPending = false;
        idAfterFade = false;
        resume = null;
    }

    /** Off air. */
    private void halt() {
        stopAir();
        dropFollowUps();
        pendingBreaks.clear();
        // Asked of the item that has now ended, however it ended.
        stopAfter = false;
    }

    /**
     * Puts the cued log item on air, starting at the given tick, and cues the one after it. Rows
     * that cannot play (an empty break, an AutoSweep with no Legal ID, music until a time already
     * past) are passed over; if none can, the station goes off air.
     */
    private void playCue(long at) {
        // Twice round: with nothing else to play, a music row plays on to its time in the next hour.
        for (int tries = 2 * log.size(); tries > 0; tries--) {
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
                    airEnd = at + item.seconds * 20L;
                    ok = true;
                    break;
                case BREAK:
                    ok = startBreak(item.ref, at, row, item.seconds);
                    break;
                case SWEEP:
                    ok = beginId(at, false, row);
                    break;
                case MUSIC:
                    ok = startMusic(row, at, tries <= log.size());
                    break;
                default:
                    ok = playAudio(item.ref, at);
                    airLimit = ok && item.seconds > 0 ? at + item.seconds * 20L : -1L;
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
        stopAfter = false;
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
        // A music row carries on after the button; anything else gives way to the log.
        long until = musicUntil;
        long end = musicEnd;
        int row = musicRow;
        dropFollowUps();
        musicUntil = until;
        musicEnd = end;
        musicRow = row;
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

    public void addLiveToLog(LiveSource source, int seconds, int after) {
        addItem(LogItem.live(source.name, source.url, seconds), after);
    }

    /** Adds a music row that plays until the Legal ID is due. */
    public void addMusicToLog(int after) {
        addItem(LogItem.music(LogItem.UNTIL_ID), after);
    }

    public void addBreakToLog(int id, int after) {
        if (getBreak(id) != null) {
            addItem(LogItem.adBreak(id), after);
        }
    }

    /** {@code ref}: the Legal ID the row is for, or -1 to take whichever is next in turn. */
    public void addSweepToLog(int ref, int after) {
        addItem(LogItem.sweep(ids.contains(ref) ? ref : -1), after);
    }

    /** Sets which Legal ID an AutoSweep row airs, or -1 for the next in turn. */
    public void setRowId(int index, int ref) {
        if (index >= 0 && index < log.size() && log.get(index).kind == LogItem.Kind.SWEEP && (ref == -1 || ids.contains(ref))) {
            log.set(index, LogItem.sweep(ref));
            changed();
        }
    }

    /** Sets a row's {@link LogItem#seconds}. The row on air takes it on at once. */
    public void setRowSeconds(int index, int seconds) {
        if (index < 0 || index >= log.size()) {
            return;
        }
        LogItem item = log.get(index).withSeconds(seconds);
        log.set(index, item);
        // No sooner than it can fade.
        long soonest = clockTick + StationProgram.FADE_TICKS;
        boolean playing = isOnAirNow() && onAirLogIndex == index && !airId && fadeTick < 0;
        long end = item.seconds > 0 ? Math.max(soonest, airStart + item.seconds * 20L) : -1L;
        if (index == musicRow && musicUntil >= 0) {
            musicUntil = musicTarget(index, clockMs, true);
            musicEnd = clockTick + (musicUntil - clockMs) / 50L;
            musicNext = -1;
            if (airMusic) {
                airLimit = musicEnd;
            }
        } else if (playing && item.kind == LogItem.Kind.LIVE) {
            airEnd = end;
        } else if (playing && item.kind == LogItem.Kind.AUDIO) {
            airLimit = end;
        }
        changed();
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
        if (musicRow >= from) {
            musicRow += by;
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
        if (musicRow == index) {
            // The row is gone, so what follows its song is the log.
            endMusic();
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
        musicRow = swapIndex(musicRow, index, other);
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
        endMusic();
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

    public void editBreak(int id, String name, String times) {
        AdBreak b = getBreak(id);
        if (b != null) {
            b.setName(name);
            b.setTimes(times);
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
        int ref = ids.remove(slot);
        for (int i = 0; i < log.size(); i++) {
            if (log.get(i).kind == LogItem.Kind.SWEEP && log.get(i).ref == ref) {
                log.set(i, LogItem.sweep(-1));
            }
        }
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

    // --- Microphone, logo, temperature ---

    /** Opens a microphone for a player. False when someone else has it. */
    public boolean openMic(int mic, UUID player, String name, long now) {
        if (micPlayer[mic] != null && !micPlayer[mic].equals(player) || mic == GUEST_MIC && !guestMode) {
            return false;
        }
        int other = micOf(player);
        if (other >= 0 && other != mic) {
            closeMic(other);
        }
        micPlayer[mic] = player;
        micName[mic] = name;
        micHeard[mic] = now;
        changed();
        return true;
    }

    public void closeMic(int mic) {
        micPlayer[mic] = null;
        micName[mic] = "";
        changed();
    }

    public void closeMics() {
        for (int mic = 0; mic < MICS; mic++) {
            closeMic(mic);
        }
    }

    /** Voice has come in from a microphone. */
    void micHeard(int mic, long now) {
        micHeard[mic] = now;
    }

    public boolean isMicOpen() {
        return micPlayer[MAIN_MIC] != null || micPlayer[GUEST_MIC] != null;
    }

    /** The microphone a player has open, or -1. */
    public int micOf(UUID player) {
        for (int mic = 0; mic < MICS; mic++) {
            if (player.equals(micPlayer[mic])) {
                return mic;
            }
        }
        return -1;
    }

    @Nullable
    public UUID getMicPlayer(int mic) {
        return micPlayer[mic];
    }

    public String getMicName(int mic) {
        return micName[mic];
    }

    /** Everyone who is talking, for a display; "" when nobody is. */
    public String micNames() {
        String main = micName[MAIN_MIC];
        String guest = micName[GUEST_MIC];
        return main.isEmpty() ? guest : guest.isEmpty() ? main : main + " & " + guest;
    }

    public boolean isGuestMode() {
        return guestMode;
    }

    /** The guest's microphone itself is closed by {@link VoiceRelay}, which tells the guest. */
    public void toggleGuestMode() {
        guestMode = !guestMode;
        changed();
    }

    /** Sets the logo; anything {@link StationLogo} does not accept is ignored. Empty takes it away. */
    public void setLogo(byte[] png) {
        if (png.length == 0 || StationLogo.isAcceptable(png)) {
            logo = png.clone();
            changed();
        }
    }

    /** The logo as a PNG, or empty. Not a copy: do not write to it. */
    public byte[] getLogo() {
        return logo;
    }

    public TemperatureUnit getTemperatureUnit() {
        return temperatureUnit;
    }

    public void nextTemperatureUnit() {
        TemperatureUnit[] all = TemperatureUnit.values();
        temperatureUnit = all[(temperatureUnit.ordinal() + 1) % all.length];
        changed();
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
            program = buildProgram(tail, tailCut, fadeTick >= 0 ? fadeTick : lengthFade(), true);
        }
        return program;
    }

    private StationProgram buildProgram(@Nullable StationProgram under, long cut, long fade, boolean ahead) {
        return new StationProgram(id, callSign, frequency, airTrack, airStart, fade, airLiveName, airLiveUrl, airClip,
                under, cut, ahead ? standby() : null, ahead ? clipOf(upNextRef()) : null, micNames());
    }

    /** The next Legal ID, for clients to have ready: a voice takes seconds to start up. */
    @Nullable
    private Clip standby() {
        return sweep || nextSweepRow() >= 0 ? clipOf(sweepRef()) : null;
    }

    /** What plays after this, as far as it is known, so a song is not silent while it downloads; or -1. */
    private int upNextRef() {
        AdBreak b = getBreak(airBreak);
        if (b != null && breakNext < b.items.size()) {
            return b.items.get(breakNext);
        }
        if (musicUntil >= 0) {
            return musicNext;
        }
        LogItem next = getCuedItem();
        if (next != null && next.kind == LogItem.Kind.BREAK) {
            b = getBreak(next.ref);
            return b == null || b.items.isEmpty() ? -1 : b.items.get(0);
        }
        return next != null && next.kind == LogItem.Kind.AUDIO ? next.ref : -1;
    }

    @Nullable
    private Clip clipOf(int ref) {
        Cart cart = cart(ref);
        return cart != null ? cart.toClip(callSign, frequency) : ref >= 0 ? Clip.track(ref) : null;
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

    /** Whose turn it is, as a place in {@link #getIds}, passing over those that cannot play; -1 for none. */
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
                return "AutoSweep: " + (item.ref == -1 ? "next Legal ID" : audioTitle(item.ref));
            case MUSIC:
                return "Music until " + (item.seconds == LogItem.UNTIL_ID ? "the Legal ID" : HourTime.formatPast(item.seconds));
            default:
                return audioTitle(item.ref);
        }
    }

    /** How long a log row plays, in ticks. A music row's depends on when it starts: see {@link #schedule}. */
    public long itemTicks(LogItem item) {
        switch (item.kind) {
            case LIVE:
                return item.seconds * 20L;
            case SWEEP: {
                int ref = item.ref != -1 && ids.contains(item.ref) && isPlayable(item.ref) ? item.ref : idOf(-1);
                return ref == -1 ? 0L : toTicks(audioMs(ref));
            }
            case MUSIC:
                return 0L;
            default: {
                AdBreak b = item.kind == LogItem.Kind.BREAK ? getBreak(item.ref) : null;
                long own = item.kind == LogItem.Kind.AUDIO ? toTicks(audioMs(item.ref)) : b == null ? 0L : breakTicks(b, 0);
                return item.seconds > 0 ? Math.min(own, item.seconds * 20L) : own;
            }
        }
    }

    /** When each log row is to start and how long it plays, as things stand. */
    public static final class Schedule {
        /** World ticks; -1 for a row that is on air, or whose start cannot be known. */
        public final long[] starts;
        public final long[] ticks;
        /**
         * How far past the hour the next AutoSweep row's ID ends, in milliseconds: above 0 the hour
         * is too long, below it too short. {@link #UNKNOWN} with no such row to come.
         */
        public long overMs = UNKNOWN;
        public static final long UNKNOWN = Long.MIN_VALUE;

        Schedule(int rows) {
            starts = new long[rows];
            ticks = new long[rows];
            Arrays.fill(starts, -1L);
        }
    }

    public Schedule schedule(long now) {
        Schedule out = new Schedule(log.size());
        for (int i = 0; i < log.size(); i++) {
            out.ticks[i] = itemTicks(log.get(i));
        }
        long at = isOnAirNow() ? getLogResumeTick() : now;
        if (at < 0) {
            return out;
        }
        // With an ID on air the hour is as good as over: what follows it belongs to the next.
        long hourEnd = (Math.floorDiv(airId ? localAt(at) + 5000L : localAt(now), HOUR_MS) + 1L) * HOUR_MS;
        for (int i = 0; i < log.size(); i++) {
            int row = (Math.max(0, cue) + i) % log.size();
            LogItem item = log.get(row);
            if (item.kind == LogItem.Kind.MUSIC) {
                long until = musicTarget(row, localAt(at), false);
                out.ticks[row] = until < 0 ? 0L : Math.max(0L, (until - localAt(at)) / 50L);
            }
            if (row == onAirLogIndex) {
                continue;
            }
            out.starts[row] = at;
            at += out.ticks[row];
            if (item.kind == LogItem.Kind.SWEEP && out.overMs == Schedule.UNKNOWN) {
                out.overMs = localAt(at) - hourEnd;
            }
        }
        return out;
    }

    /** The real time at a world tick, by the server's clock in its own time zone, in milliseconds. */
    public long localTime(long tick) {
        return localAt(tick);
    }

    /** Client: sets the clock from its own, corrected by what the server's read when it was sent. */
    public void setClock(long tick, long localMs) {
        clockTick = tick;
        clockMs = localMs;
    }

    public long getClockMs() {
        return clockMs;
    }

    /** How long until the next sweep starts, in milliseconds. */
    public long untilSweepMs(long now) {
        long lead = sweepLeadMs();
        long local = localAt(now) + lead;
        return HOUR_MS - Math.floorMod(local, HOUR_MS);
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

    /** When the log moves on from what is on air: the end of the whole break or music row during one. -1 as {@link #getAirEnd}. */
    public long getLogResumeTick() {
        long end = getAirEnd();
        AdBreak b = getBreak(airBreak);
        if (end >= 0 && b != null) {
            end += breakTicks(b, breakNext);
            end = breakEnd < 0 ? end : Math.min(end, breakEnd);
        }
        if (resume != null) {
            return resume.end < 0 ? -1L : Math.max(end, resume.end);
        }
        return end < 0 || musicUntil < 0 ? end : Math.max(end, musicEnd);
    }

    /** What kind of event is on air: "Break 5, 2 of 6", "Legal ID", or "" for ordinary programme. */
    public String getAirEvent() {
        if (airId) {
            return "Legal ID";
        }
        AdBreak b = getBreak(airBreak);
        if (b != null) {
            return b.getName() + ", " + breakNext + " of " + b.items.size();
        }
        return airMusic ? "Music until " + HourTime.formatPast((int) Math.floorMod(musicUntil / 1000L, 3600L)) : "";
    }

    /** Whether a break or a Legal ID is on air, rather than programme. */
    public boolean isAirEvent() {
        return airId || airBreak != 0;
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

    /** Whether what is on air is being faded out at this tick. */
    public boolean isFading(long now) {
        long fade = getProgram().fadeTick;
        return fade >= 0 && now >= fade;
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
        tag.setLong("Clock", clockMs);
        tag.setLong("ClockTick", clockTick);
        tag.setLong("LastId", lastIdTick);
        if (airClip != null) {
            tag.setTag("AirClip", airClip.write());
        }
        tag.setInteger("AirRef", airRef);
        tag.setBoolean("AirId", airId);
        tag.setBoolean("AirIdTurn", airIdTurn);
        tag.setLong("AirLimit", airLimit);
        tag.setLong("BreakEnd", breakEnd);
        if (musicUntil >= 0) {
            tag.setLong("MusicUntil", musicUntil);
            tag.setLong("MusicEnd", musicEnd);
            tag.setInteger("MusicRow", musicRow);
            tag.setInteger("MusicNext", musicNext);
            tag.setBoolean("AirMusic", airMusic);
        }
        tag.setIntArray("MusicPlayed", toArray(musicPlayed));
        for (int mic = 0; mic < MICS; mic++) {
            if (micPlayer[mic] != null) {
                tag.setUniqueId("Mic" + mic, micPlayer[mic]);
                tag.setString("MicName" + mic, micName[mic]);
            }
        }
        tag.setBoolean("GuestMode", guestMode);
        tag.setByteArray("Logo", logo);
        tag.setInteger("Temp", temperatureUnit.ordinal());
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
        s.clockMs = tag.hasKey("Clock") ? tag.getLong("Clock") : -1L;
        s.clockTick = tag.getLong("ClockTick");
        s.lastIdTick = tag.getLong("LastId");
        s.airClip = tag.hasKey("AirClip") ? Clip.read(tag.getCompoundTag("AirClip")) : null;
        s.airRef = tag.getInteger("AirRef");
        s.airId = tag.getBoolean("AirId");
        s.airIdTurn = tag.getBoolean("AirIdTurn");
        s.airLimit = tag.hasKey("AirLimit") ? tag.getLong("AirLimit") : -1L;
        s.breakEnd = tag.hasKey("BreakEnd") ? tag.getLong("BreakEnd") : -1L;
        if (tag.hasKey("MusicUntil")) {
            s.musicUntil = tag.getLong("MusicUntil");
            s.musicEnd = tag.getLong("MusicEnd");
            s.musicRow = tag.getInteger("MusicRow");
            s.musicNext = tag.getInteger("MusicNext");
            s.airMusic = tag.getBoolean("AirMusic");
        }
        for (int played : tag.getIntArray("MusicPlayed")) {
            s.musicPlayed.add(played);
        }
        for (int mic = 0; mic < MICS; mic++) {
            if (tag.hasUniqueId("Mic" + mic)) {
                s.micPlayer[mic] = tag.getUniqueId("Mic" + mic);
                s.micName[mic] = tag.getString("MicName" + mic);
            }
        }
        s.guestMode = tag.getBoolean("GuestMode");
        s.logo = tag.getByteArray("Logo");
        TemperatureUnit[] units = TemperatureUnit.values();
        s.temperatureUnit = units[Math.floorMod(tag.getInteger("Temp"), units.length)];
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
