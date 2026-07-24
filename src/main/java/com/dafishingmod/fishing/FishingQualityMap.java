package com.dafishingmod.fishing;

import com.dafishingmod.DaFishingModConfig;

/**
 * Deterministic, spatially-smooth fishing quality map.
 * Quality values are computed on a configurable grid (default 256 blocks) and
 * bilinearly interpolated between grid points. This produces smooth regional
 * gradients seeded by the world seed -- invisible to players, discoverable only
 * by empirical observation.
 */
public class FishingQualityMap {

    private static final long SALT = 0xDA_F150_0000_0001L;

    /**
     * Returns the interpolated fishing quality at the given block position.
     * Result is in [qualityMinimum, 1.0].
     */
    public static double getQuality(long worldSeed, int blockX, int blockZ) {
        int regionSize = DaFishingModConfig.qualityRegionSize.get();

        int gridX = Math.floorDiv(blockX, regionSize);
        int gridZ = Math.floorDiv(blockZ, regionSize);

        double fracX = (double) Math.floorMod(blockX, regionSize) / regionSize;
        double fracZ = (double) Math.floorMod(blockZ, regionSize) / regionSize;

        double q00 = gridQuality(worldSeed, gridX, gridZ);
        double q10 = gridQuality(worldSeed, gridX + 1, gridZ);
        double q01 = gridQuality(worldSeed, gridX, gridZ + 1);
        double q11 = gridQuality(worldSeed, gridX + 1, gridZ + 1);

        double top = q00 + (q10 - q00) * fracX;
        double bottom = q01 + (q11 - q01) * fracX;
        return top + (bottom - top) * fracZ;
    }

    /**
     * Returns the raw quality value for a single grid point.
     * Result is in [qualityMinimum, 1.0].
     */
    private static double gridQuality(long worldSeed, int gridX, int gridZ) {
        long hash = mixHash(worldSeed ^ SALT, gridX, gridZ);
        double raw = (double) (hash & 0x7FFFFFFFFFFFFFFFL) / (double) Long.MAX_VALUE;
        double minQuality = DaFishingModConfig.qualityMinimum.get();
        return minQuality + raw * (1.0 - minQuality);
    }

    /**
     * MurmurHash3 64-bit finalizer (Stafford variant 13) with spatial mixing.
     */
    private static long mixHash(long seed, int x, int z) {
        long h = seed ^ ((long) x * 0x9E3779B97F4A7C15L) ^ ((long) z * 0x6C62272E07BB0142L);
        h = (h ^ (h >>> 30)) * 0xBF58476D1CE4E5B9L;
        h = (h ^ (h >>> 27)) * 0x94D049BB133111EBL;
        h = h ^ (h >>> 31);
        return h;
    }
}
