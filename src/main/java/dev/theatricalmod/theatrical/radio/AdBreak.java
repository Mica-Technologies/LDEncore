/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.radio;

import net.minecraft.nbt.NBTTagCompound;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.TreeSet;

/**
 * A named set of audio that airs as one block, from its first item to its last: "Break 5" and its
 * six ads. It airs where the log lists it, and, if it has times set, at those times past every
 * hour of the server's real clock, once the song then playing has ended.
 */
public final class AdBreak {

    public static final int MAX_NAME = 20;
    public static final int MAX_ITEMS = 32;
    public static final int MAX_TIMES = 4;

    public final int id;
    private String name;
    final List<Integer> items = new ArrayList<>();
    /** Seconds past the hour, lowest first. */
    private int[] times = new int[0];

    AdBreak(int id, String name) {
        this.id = id;
        this.name = name;
    }

    public String getName() {
        return name;
    }

    void setName(String text) {
        String clean = text.trim().replaceAll("\\p{Cntrl}", "");
        if (!clean.isEmpty()) {
            name = clean.length() > MAX_NAME ? clean.substring(0, MAX_NAME) : clean;
        }
    }

    /** What it plays, in order: library track indices and cart refs (see {@link Cart}). */
    public List<Integer> getItems() {
        return Collections.unmodifiableList(items);
    }

    /** Whether one of its times falls after {@code fromMs} and by {@code toMs}, on the same clock. */
    boolean airsBetween(long fromMs, long toMs) {
        long hour = HourTime.HOUR * 1000L;
        for (long start = Math.floorDiv(fromMs, hour) * hour; start <= toMs; start += hour) {
            for (int t : times) {
                long at = start + t * 1000L;
                if (at > fromMs && at <= toMs) {
                    return true;
                }
            }
        }
        return false;
    }

    public boolean hasTimes() {
        return times.length > 0;
    }

    /** The times as typed and shown: "20:00,52:30". */
    public String timesText() {
        StringBuilder out = new StringBuilder();
        for (int t : times) {
            out.append(out.length() == 0 ? "" : ",").append(HourTime.formatPast(t));
        }
        return out.toString();
    }

    /** Reads "20,52:30" or ":20 :50"; anything that is not a time within the hour is left out. */
    void setTimes(String text) {
        TreeSet<Integer> found = new TreeSet<>();
        for (String part : text.split("[^0-9:]+")) {
            int t = part.isEmpty() ? -1 : HourTime.parse(part);
            if (t >= 0 && t < HourTime.HOUR && found.size() < MAX_TIMES) {
                found.add(t);
            }
        }
        times = found.stream().mapToInt(Integer::intValue).toArray();
    }

    NBTTagCompound write() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("Id", id);
        tag.setString("Name", name);
        tag.setIntArray("Items", items.stream().mapToInt(Integer::intValue).toArray());
        tag.setIntArray("AtSec", times.clone());
        return tag;
    }

    static AdBreak read(NBTTagCompound tag) {
        AdBreak b = new AdBreak(tag.getInteger("Id"), tag.getString("Name"));
        for (int ref : tag.getIntArray("Items")) {
            b.items.add(ref);
        }
        b.times = tag.getIntArray("AtSec");
        if (tag.hasKey("At")) {
            // Whole minutes, before breaks could be set to the second.
            b.times = java.util.Arrays.stream(tag.getIntArray("At")).map(m -> m * 60).toArray();
        }
        return b;
    }
}
