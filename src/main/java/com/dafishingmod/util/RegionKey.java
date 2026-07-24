package com.dafishingmod.util;

import net.minecraft.resources.ResourceKey;
import net.minecraft.world.level.Level;

/**
 * Spatial index key for the depletion tracker.
 * Represents a 64x64 block grid cell in a specific dimension.
 */
public record RegionKey(int x, int z, ResourceKey<Level> dimension) {

    public static RegionKey fromBlockPos(int blockX, int blockZ, ResourceKey<Level> dimension) {
        return new RegionKey(blockX >> 6, blockZ >> 6, dimension);
    }
}
