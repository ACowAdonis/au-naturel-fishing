package com.dafishingmod.fishing;

import com.dafishingmod.DaFishingModConfig;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Holder;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BiomeTags;
import net.minecraft.world.level.biome.Biome;
import net.minecraftforge.common.Tags;

public class FishingValidator {

    private static final ResourceLocation STONY_SHORE = new ResourceLocation("minecraft", "stony_shore");

    public static boolean isValidBiome(ServerLevel level, BlockPos pos) {
        if (!DaFishingModConfig.enableBiomeRestriction.get()) return true;
        Holder<Biome> biome = level.getBiome(pos);

        if (biome.is(BiomeTags.IS_OCEAN) || biome.is(BiomeTags.IS_RIVER)) return true;
        if (DaFishingModConfig.allowBeach.get() && biome.is(BiomeTags.IS_BEACH)) return true;
        if (DaFishingModConfig.allowSwamp.get() && biome.is(Tags.Biomes.IS_SWAMP)) return true;
        if (DaFishingModConfig.allowStonyShore.get()
                && biome.unwrapKey().map(k -> k.location().equals(STONY_SHORE)).orElse(false)) return true;

        return false;
    }

    public static boolean isBelowSeaLevel(BlockPos pos) {
        return pos.getY() <= DaFishingModConfig.seaLevel.get() + DaFishingModConfig.seaLevelTolerance.get();
    }
}
