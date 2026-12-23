/*
 * LDEncore -- Mica Technologies' fork of Theatrical, ported to Forge 1.12.2.
 *
 * Fork-authored file, Apache License 2.0.
 */
package dev.theatricalmod.theatrical.radio;

import dev.theatricalmod.theatrical.TheatricalMod;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.World;
import net.minecraft.world.biome.Biome;
import net.minecraftforge.fml.common.Loader;

import javax.annotation.Nullable;
import java.lang.reflect.Method;

/**
 * The temperature outside the studio, as a station would read it on air: from the biome, the
 * height, the time of day and the weather, kept to what a real place could have. Minecraft's own
 * number is not a temperature; read as one, a desert is far hotter than anywhere on Earth.
 *
 * With City Super Mod installed it is that mod's number instead, so a station agrees with its
 * thermostats. It is asked by reflection, for the air outside: heating and cooling do not count.
 */
public final class OutsideTemperature {

    /** The hottest part of the day: three in the afternoon. */
    private static final double WARMEST_TICK = 9000D;

    @Nullable
    private static Method csm;
    private static boolean csmChecked;

    private OutsideTemperature() {
    }

    /** "72\u00B0F", or "" when the station does not show it. */
    public static String text(World world, BlockPos pos, RadioStation.TemperatureUnit unit) {
        if (unit == RadioStation.TemperatureUnit.HIDDEN) {
            return "";
        }
        double f = fahrenheit(world, pos);
        return unit == RadioStation.TemperatureUnit.CELSIUS ? Math.round((f - 32D) / 1.8D) + "\u00B0C" : Math.round(f) + "\u00B0F";
    }

    static double fahrenheit(World world, BlockPos pos) {
        Double theirs = fromCitySuperMod(world, pos);
        return theirs != null ? theirs : estimate(world, pos);
    }

    @Nullable
    private static Double fromCitySuperMod(World world, BlockPos pos) {
        if (!csmChecked) {
            csmChecked = true;
            if (Loader.isModLoaded("csm")) {
                try {
                    csm = Class.forName("com.micatechnologies.minecraft.csm.codeutils.CsmEnvironment")
                            .getMethod("getBaselineTemperatureAt", World.class, BlockPos.class);
                } catch (ReflectiveOperationException | LinkageError e) {
                    TheatricalMod.LOGGER.warn("Radio: City Super Mod's temperature could not be used: {}", e.toString());
                }
            }
        }
        if (csm == null) {
            return null;
        }
        try {
            return ((Number) csm.invoke(null, world, pos)).doubleValue();
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            TheatricalMod.LOGGER.warn("Radio: City Super Mod's temperature could not be read: {}", e.toString());
            csm = null;
            return null;
        }
    }

    private static double estimate(World world, BlockPos pos) {
        Biome biome = world.getBiome(pos);
        double t = biome.getTemperature(pos);
        // The day's high: about 5 where it snows (0), 40 in a forest (0.5), 68 on plains (0.8) and
        // 105 in a desert (2).
        double high = t <= 0.8D ? 68D - (0.8D - t) * 85D : 68D + (t - 0.8D) * 31D;
        // Dry air cools further at night.
        double swing = biome.canRain() || biome.getEnableSnow() ? 14D : 30D;
        double phase = (world.getWorldTime() - WARMEST_TICK) / 24000D * 2D * Math.PI;
        double f = high - swing * (1D - Math.cos(phase)) / 2D;
        if (world.isRaining() && (biome.canRain() || biome.getEnableSnow())) {
            f -= world.isThundering() ? 9D : 6D;
        }
        return Math.max(-40D, Math.min(120D, f));
    }
}
