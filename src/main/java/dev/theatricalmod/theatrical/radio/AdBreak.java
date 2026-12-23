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
 * six ads. It airs where the log lists it, and, if it has minutes set, at those minutes past every
 * hour of the server's real clock, once the song then playing has ended.
 */
public final class AdBreak {

    public static final int MAX_NAME = 20;
    public static final int MAX_ITEMS = 32;
    public static final int MAX_TIMES = 4;

    public final int id;
    private String name;
    final List<Integer> items = new ArrayList<>();
    private int[] minutes = new int[0];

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

    public boolean airsAt(int minuteOfHour) {
        for (int m : minutes) {
            if (m == minuteOfHour) {
                return true;
            }
        }
        return false;
    }

    public boolean hasTimes() {
        return minutes.length > 0;
    }

    /** The minutes as typed and shown: "20,50". */
    public String minutesText() {
        StringBuilder out = new StringBuilder();
        for (int m : minutes) {
            out.append(out.length() == 0 ? "" : ",").append(String.format("%02d", m));
        }
        return out.toString();
    }

    /** Reads "20,50" or ":20 :50"; anything that is not a minute of the hour is left out. */
    void setMinutes(String text) {
        TreeSet<Integer> found = new TreeSet<>();
        for (String part : text.split("[^0-9]+")) {
            if (!part.isEmpty() && part.length() <= 2 && Integer.parseInt(part) < 60 && found.size() < MAX_TIMES) {
                found.add(Integer.parseInt(part));
            }
        }
        minutes = found.stream().mapToInt(Integer::intValue).toArray();
    }

    NBTTagCompound write() {
        NBTTagCompound tag = new NBTTagCompound();
        tag.setInteger("Id", id);
        tag.setString("Name", name);
        tag.setIntArray("Items", items.stream().mapToInt(Integer::intValue).toArray());
        tag.setIntArray("At", minutes.clone());
        return tag;
    }

    static AdBreak read(NBTTagCompound tag) {
        AdBreak b = new AdBreak(tag.getInteger("Id"), tag.getString("Name"));
        for (int ref : tag.getIntArray("Items")) {
            b.items.add(ref);
        }
        b.minutes = tag.getIntArray("At");
        return b;
    }
}
